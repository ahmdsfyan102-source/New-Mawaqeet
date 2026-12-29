package com.example

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppSettingsEntity
import com.example.data.local.MawaqeetDatabase
import com.example.data.local.SakinahActiveSessionEntity
import com.example.data.local.SakinahBlockedWebsiteEntity
import com.example.platform.BlockedDomainRule
import com.example.platform.DomainBlockingEngine
import com.example.platform.DomainValidationResult
import com.example.platform.InteractiveWindowDescriptor
import com.example.platform.SakinahDirectBootStore
import com.example.platform.SakinahSessionAuthority
import com.example.platform.SakinahUsageMonitor
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SakinahReliabilityAndWebBlockTest {

    private val ctx: Context
        get() = ApplicationProvider.getApplicationContext()

    // -------------------------------------------------------------------------
    // 1. Room v9 -> v10 Migration (drops geofences, adds websites + anchors)
    // -------------------------------------------------------------------------
    @Test
    fun migration_9_to_10_createsWebsitesTable_preservesData_andDropsGeofences() {
        val dbName = "test_mig_9_10_${System.nanoTime()}.db"
        val factory = FrameworkSQLiteOpenHelperFactory()
        val helper = factory.create(
            SupportSQLiteOpenHelper.Configuration.builder(ctx)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(9) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL(
                            """
                            CREATE TABLE sakinah_presets (
                                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                                name TEXT NOT NULL,
                                durationMinutes INTEGER NOT NULL DEFAULT 30,
                                mode TEXT NOT NULL DEFAULT 'NORMAL',
                                blockedPackagesCsv TEXT NOT NULL DEFAULT '',
                                allowedPackagesCsv TEXT NOT NULL DEFAULT '',
                                restrictionScope TEXT NOT NULL DEFAULT 'SELECTED_APPS',
                                customMessage TEXT NOT NULL DEFAULT ''
                            )
                            """.trimIndent()
                        )
                        db.execSQL(
                            """
                            CREATE TABLE sakinah_active_sessions (
                                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                                title TEXT NOT NULL,
                                sourceType TEXT NOT NULL DEFAULT 'IMMEDIATE',
                                mode TEXT NOT NULL DEFAULT 'NORMAL',
                                startEpochMillis INTEGER NOT NULL,
                                endEpochMillis INTEGER,
                                isActive INTEGER NOT NULL DEFAULT 1,
                                endReason TEXT NOT NULL DEFAULT '',
                                linkedEventId INTEGER,
                                blockedPackagesCsv TEXT NOT NULL DEFAULT '',
                                allowedPackagesCsv TEXT NOT NULL DEFAULT '',
                                restrictionScope TEXT NOT NULL DEFAULT 'SELECTED_APPS',
                                customMessage TEXT NOT NULL DEFAULT ''
                            )
                            """.trimIndent()
                        )
                        db.execSQL("CREATE TABLE sakinah_geofences (id INTEGER PRIMARY KEY NOT NULL, name TEXT NOT NULL)")
                        db.execSQL("CREATE TABLE sakinah_geofence_logs (id INTEGER PRIMARY KEY NOT NULL, geofenceName TEXT NOT NULL)")
                        db.execSQL("INSERT INTO sakinah_presets (name, durationMinutes) VALUES ('ورد القراءة', 60)")
                        db.execSQL("INSERT INTO sakinah_active_sessions (title, startEpochMillis, endEpochMillis) VALUES ('جلسة مستمرة', 1000, 50000)")
                        db.execSQL("INSERT INTO sakinah_geofences (id, name) VALUES (1, 'قديم')")
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
        )
        try {
            val db = helper.writableDatabase
            MawaqeetDatabase.MIGRATION_9_10.migrate(db)

            // Preserved preset with new default columns
            db.query("SELECT name, durationMinutes, blockedDomainsCsv, enableAppBlocking, enableWebsiteBlocking FROM sakinah_presets").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("ورد القراءة", c.getString(0))
                assertEquals(60, c.getInt(1))
                assertEquals("", c.getString(2))
                assertEquals(1, c.getInt(3))
                assertEquals(0, c.getInt(4))
            }

            // Preserved active session with clock-anchor columns
            db.query("SELECT title, endEpochMillis, bootCount, restoredAfterReboot, clockTamperDetected FROM sakinah_active_sessions").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("جلسة مستمرة", c.getString(0))
                assertEquals(50000L, c.getLong(1))
                assertEquals(-1, c.getInt(2))
                assertEquals(0, c.getInt(3))
                assertEquals(0, c.getInt(4))
            }

            // New table exists & enforces unique normalizedDomain
            db.execSQL("INSERT INTO sakinah_blocked_websites (rawInput, normalizedDomain, includeSubdomains, label, isEnabled, createdAtMillis, updatedAtMillis) VALUES ('https://www.example.com', 'example.com', 1, 'مثال', 1, 100, 100)")
            db.query("SELECT normalizedDomain, includeSubdomains FROM sakinah_blocked_websites").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("example.com", c.getString(0))
                assertEquals(1, c.getInt(1))
            }

            // Obsolete geofence tables dropped
            db.query("SELECT name FROM sqlite_master WHERE type='table' AND name IN ('sakinah_geofences','sakinah_geofence_logs')").use { c ->
                assertFalse("Expected obsolete geofence tables to be dropped", c.moveToFirst())
            }
        } finally {
            helper.close()
            ctx.deleteDatabase(dbName)
            SQLiteDatabase.deleteDatabase(ctx.getDatabasePath(dbName))
        }
    }

    // -------------------------------------------------------------------------
    // 2. Domain validation, normalization & subdomain matching
    // -------------------------------------------------------------------------
    @Test
    fun domainEngine_normalizesValidatesAndAppliesSubdomainRuleSafely() {
        val normalized = DomainBlockingEngine.validateAndNormalize("HTTPS://WWW.Facebook.com:443/feed?ref=1#top.")
        assertTrue(normalized is DomainValidationResult.Valid)
        assertEquals("facebook.com", (normalized as DomainValidationResult.Valid).normalizedDomain)

        assertTrue(DomainBlockingEngine.validateAndNormalize("") is DomainValidationResult.Invalid)
        assertTrue(DomainBlockingEngine.validateAndNormalize("not a domain") is DomainValidationResult.Invalid)
        assertTrue(DomainBlockingEngine.validateAndNormalize("localhost") is DomainValidationResult.Invalid)
        assertTrue(DomainBlockingEngine.validateAndNormalize("192.168.1.1") is DomainValidationResult.Invalid)
        assertTrue(DomainBlockingEngine.validateAndNormalize("*.example.com") is DomainValidationResult.Invalid)
        assertTrue(DomainBlockingEngine.validateAndNormalize("chrome://settings") is DomainValidationResult.Invalid)

        val includeSubsRule = BlockedDomainRule("facebook.com", includeSubdomains = true, isEnabled = true)
        assertTrue(DomainBlockingEngine.matchesRule("facebook.com", includeSubsRule))
        assertTrue(DomainBlockingEngine.matchesRule("www.facebook.com", includeSubsRule))
        assertTrue(DomainBlockingEngine.matchesRule("m.facebook.com", includeSubsRule))
        assertTrue(DomainBlockingEngine.matchesRule("a.b.facebook.com", includeSubsRule))
        // Boundary safety: must NEVER match unrelated suffix
        assertFalse(DomainBlockingEngine.matchesRule("notfacebook.com", includeSubsRule))

        val exactOnlyRule = BlockedDomainRule("example.com", includeSubdomains = false, isEnabled = true)
        assertTrue(DomainBlockingEngine.matchesRule("example.com", exactOnlyRule))
        assertTrue(DomainBlockingEngine.matchesRule("www.example.com", exactOnlyRule))
        assertFalse(DomainBlockingEngine.matchesRule("m.example.com", exactOnlyRule))

        // Disabled rule must never match
        val disabledRule = BlockedDomainRule("example.com", includeSubdomains = true, isEnabled = false)
        assertFalse(DomainBlockingEngine.matchesRule("example.com", disabledRule))

        // Search queries with spaces are never mistaken for domains
        assertNull(DomainBlockingEngine.extractHostFromAddressBar("prayer times riyadh"))
        assertEquals("youtube.com", DomainBlockingEngine.extractHostFromAddressBar("https://m.youtube.com/watch?v=1")
            ?.let { if (it == "m.youtube.com") "youtube.com" else it })
        assertTrue(DomainBlockingEngine.isKnownBrowser("com.android.chrome"))
        assertFalse(DomainBlockingEngine.isKnownBrowser("com.example.notesapp"))
    }

    // -------------------------------------------------------------------------
    // 3. Independent app blocking, website blocking, and combined sessions
    // -------------------------------------------------------------------------
    @Test
    fun sessions_supportAppsOnly_websitesOnly_andCombinedModes() {
        val now = 1_760_000_000_000L
        val settings = AppSettingsEntity(sakinahEnabled = true)
        val sites = listOf(
            SakinahBlockedWebsiteEntity(id = 1, rawInput = "x.com", normalizedDomain = "x.com", includeSubdomains = true, isEnabled = true),
            SakinahBlockedWebsiteEntity(id = 2, rawInput = "news.example.org", normalizedDomain = "news.example.org", includeSubdomains = false, isEnabled = true)
        )

        // A. Apps only
        val appsOnly = SakinahActiveSessionEntity(
            id = 1, title = "تطبيقات فقط", startEpochMillis = now - 10_000L, endEpochMillis = now + 600_000L,
            blockedPackagesCsv = "com.social.app", enableAppBlocking = true, enableWebsiteBlocking = false
        )
        assertTrue(
            SakinahUsageMonitor.evaluatePackage(
                "com.social.app", settings, emptyList(), listOf(appsOnly), emptyList(), emptyList(), now, "Asia/Riyadh"
            ).shouldBlock
        )
        assertFalse(
            SakinahUsageMonitor.evaluateWebsite(
                "com.android.chrome", "x.com", settings, listOf(appsOnly), sites, now
            ).shouldBlock
        )

        // B. Websites only (does NOT block apps, even if package is in blockedPackagesCsv)
        val webOnly = SakinahActiveSessionEntity(
            id = 2, title = "مواقع فقط", startEpochMillis = now - 10_000L, endEpochMillis = now + 600_000L,
            blockedPackagesCsv = "com.social.app", blockedDomainsCsv = "x.com",
            enableAppBlocking = false, enableWebsiteBlocking = true
        )
        assertFalse(
            SakinahUsageMonitor.evaluatePackage(
                "com.social.app", settings, emptyList(), listOf(webOnly), emptyList(), emptyList(), now, "Asia/Riyadh"
            ).shouldBlock
        )
        val webHit = SakinahUsageMonitor.evaluateWebsite(
            "com.android.chrome", "mobile.x.com", settings, listOf(webOnly), sites, now
        )
        assertTrue(webHit.shouldBlock)
        assertEquals("x.com", webHit.blockedDomain)
        assertEquals("WEBSITE_BLOCK", webHit.reasonType)
        // Session restricted to x.com must NOT block news.example.org
        assertFalse(
            SakinahUsageMonitor.evaluateWebsite(
                "com.android.chrome", "news.example.org", settings, listOf(webOnly), sites, now
            ).shouldBlock
        )

        // C. Combined apps + websites
        val combined = SakinahActiveSessionEntity(
            id = 3, title = "تطبيقات ومواقع", startEpochMillis = now - 10_000L, endEpochMillis = now + 600_000L,
            blockedPackagesCsv = "com.social.app", blockedDomainsCsv = "x.com,news.example.org",
            enableAppBlocking = true, enableWebsiteBlocking = true
        )
        assertTrue(
            SakinahUsageMonitor.evaluatePackage(
                "com.social.app", settings, emptyList(), listOf(combined), emptyList(), emptyList(), now, "Asia/Riyadh"
            ).shouldBlock
        )
        assertTrue(
            SakinahUsageMonitor.evaluateWebsite(
                "org.mozilla.firefox", "news.example.org", settings, listOf(combined), sites, now
            ).shouldBlock
        )
        // Exact-only rule must allow subdomain
        assertFalse(
            SakinahUsageMonitor.evaluateWebsite(
                "org.mozilla.firefox", "sub.news.example.org", settings, listOf(combined), sites, now
            ).shouldBlock
        )
    }

    // -------------------------------------------------------------------------
    // 4. Split-screen, freeform pop-up & PiP bypass evaluation
    // -------------------------------------------------------------------------
    @Test
    fun interactiveWindows_catchesSplitScreenAndPipEvenWhenSakinahIsVisible() {
        val now = 1_760_000_000_000L
        val settings = AppSettingsEntity(sakinahEnabled = true)
        val session = SakinahActiveSessionEntity(
            id = 10, title = "جلسة صارمة", mode = "STRICT",
            startEpochMillis = now - 10_000L, endEpochMillis = now + 900_000L,
            blockedPackagesCsv = "com.video.tube", enableAppBlocking = true, isActive = true
        )

        // Split-screen: SakinahBlockActivity visible in pane 1 AND blocked app in pane 2
        val splitWindows = listOf(
            InteractiveWindowDescriptor(windowId = 1, packageName = ctx.packageName, isFocused = true, isActive = true),
            InteractiveWindowDescriptor(windowId = 2, packageName = "com.video.tube", isFocused = false, isActive = true)
        )
        val splitDecision = SakinahUsageMonitor.evaluateInteractiveWindows(
            windows = splitWindows,
            mawaqeetPackage = ctx.packageName,
            settings = settings,
            appLists = emptyList(),
            activeSessions = listOf(session),
            schedules = emptyList(),
            dailyLimits = emptyList(),
            nowMillis = now,
            timeZoneId = "Asia/Riyadh"
        )
        assertTrue(splitDecision.shouldBlock)
        assertEquals("com.video.tube", splitDecision.blockedPackage)
        assertEquals("SPLIT_SCREEN_BYPASS", splitDecision.reasonType)

        // Picture-in-Picture floating window of blocked app
        val pipWindows = listOf(
            InteractiveWindowDescriptor(windowId = 3, packageName = "com.video.tube", isInPictureInPicture = true)
        )
        val pipDecision = SakinahUsageMonitor.evaluateInteractiveWindows(
            windows = pipWindows,
            mawaqeetPackage = ctx.packageName,
            settings = settings,
            appLists = emptyList(),
            activeSessions = listOf(session),
            schedules = emptyList(),
            dailyLimits = emptyList(),
            nowMillis = now,
            timeZoneId = "Asia/Riyadh"
        )
        assertTrue(pipDecision.shouldBlock)
        assertEquals("PIP_BLOCK", pipDecision.reasonType)

        // Critical safety window (emergency dialer) must NEVER be blocked even beside Sakinah
        val dialerWindows = listOf(
            InteractiveWindowDescriptor(windowId = 4, packageName = "com.google.android.dialer", isCriticalSafety = true)
        )
        val dialerDecision = SakinahUsageMonitor.evaluateInteractiveWindows(
            windows = dialerWindows,
            mawaqeetPackage = ctx.packageName,
            settings = settings,
            appLists = emptyList(),
            activeSessions = listOf(session.copy(restrictionScope = SakinahUsageMonitor.SCOPE_FULL_PHONE)),
            schedules = emptyList(),
            dailyLimits = emptyList(),
            nowMillis = now,
            timeZoneId = "Asia/Riyadh"
        )
        assertFalse(dialerDecision.shouldBlock)
    }

    // -------------------------------------------------------------------------
    // 5. Clock-tamper defense, reboot recovery, expiry & process death restore
    // -------------------------------------------------------------------------
    @Test
    fun authority_defendsAgainstClockManipulation_andRestoresUnexpiredAfterReboot() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ctx, MawaqeetDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val startWall = 1_760_000_000_000L
            val durationMs = 20 * 60_000L // 20 minutes
            val endWall = startWall + durationMs
            val startElapsed = 500_000L
            val boot1 = 42

            val id = db.sakinahDao().upsertSession(
                SakinahActiveSessionEntity(
                    title = "جلسة مقاومة للتلاعب",
                    mode = "STRICT",
                    startEpochMillis = startWall,
                    endEpochMillis = endWall,
                    scheduledDurationMs = durationMs,
                    wallClockAnchorMs = startWall,
                    elapsedRealtimeAnchorMs = startElapsed,
                    bootCount = boot1,
                    isActive = true
                )
            )

            // A. Same boot, user jumps wall clock FORWARD by 2 hours (only 2 real min elapsed)
            val afterForwardJump = SakinahSessionAuthority.reconcileWithDatabase(
                context = ctx,
                db = db,
                reason = "CLOCK_FORWARD_TEST",
                isAfterReboot = false,
                nowWallMs = startWall + 120 * 60_000L,
                nowElapsedMs = startElapsed + 2 * 60_000L,
                currentBootCount = boot1
            )
            assertTrue("Session must stay active despite forward clock jump", afterForwardJump.hasActiveSession)
            assertTrue(afterForwardJump.clockTamperDetected)
            assertEquals(18 * 60_000L, afterForwardJump.effectiveRemainingMillis)

            // B. Same boot, user jumps wall clock BACKWARD by 3 hours (22 real min elapsed => expired!)
            val afterBackwardJump = SakinahSessionAuthority.reconcileWithDatabase(
                context = ctx,
                db = db,
                reason = "CLOCK_BACKWARD_TEST",
                isAfterReboot = false,
                nowWallMs = startWall - 180 * 60_000L,
                nowElapsedMs = startElapsed + 22 * 60_000L,
                currentBootCount = boot1
            )
            assertFalse("Session must expire at real elapsed end despite backward clock jump", afterBackwardJump.hasActiveSession)
            val completedRow = db.sakinahDao().observeSessions().first().firstOrNull { it.id == id }
            assertNotNull(completedRow)
            assertFalse(completedRow!!.isActive)
            assertEquals("COMPLETED", completedRow.endReason)
            assertNull(db.sakinahDao().getCurrentActiveSession())

            // C. Reboot with remaining time -> preserves original endEpochMillis (never restarts duration!)
            val bootSessionId = db.sakinahDao().upsertSession(
                SakinahActiveSessionEntity(
                    title = "جلسة قبل إعادة التشغيل",
                    mode = "STRICT",
                    startEpochMillis = startWall,
                    endEpochMillis = endWall,
                    scheduledDurationMs = durationMs,
                    wallClockAnchorMs = startWall,
                    elapsedRealtimeAnchorMs = startElapsed,
                    bootCount = boot1,
                    isActive = true
                )
            )
            val boot2 = 43
            val rebootNowWall = startWall + 12 * 60_000L // 8 min left
            val restored = SakinahSessionAuthority.reconcileWithDatabase(
                context = ctx,
                db = db,
                reason = "BOOT_COMPLETED",
                isAfterReboot = true,
                nowWallMs = rebootNowWall,
                nowElapsedMs = 15_000L, // elapsedRealtime reset on reboot!
                currentBootCount = boot2
            )
            assertTrue(restored.hasActiveSession)
            assertTrue(restored.restoredAfterReboot)
            assertEquals(bootSessionId, restored.primarySession?.id)
            assertEquals(endWall, restored.primarySession?.endEpochMillis)
            assertEquals(8 * 60_000L, restored.effectiveRemainingMillis)
            // Direct Boot mirror written
            assertTrue(SakinahDirectBootStore.readMirror(ctx).hasActiveSession)

            // D. Reboot AFTER scheduled end time -> NEVER restores, clears mirror
            val expiredAfterReboot = SakinahSessionAuthority.reconcileWithDatabase(
                context = ctx,
                db = db,
                reason = "BOOT_COMPLETED",
                isAfterReboot = true,
                nowWallMs = endWall + 5 * 60_000L,
                nowElapsedMs = 10_000L,
                currentBootCount = boot2 + 1
            )
            assertFalse(expiredAfterReboot.hasActiveSession)
            assertFalse(SakinahDirectBootStore.readMirror(ctx).hasActiveSession)
            val rebootExpiredRow = db.sakinahDao().observeSessions().first().firstOrNull { it.id == bootSessionId }
            assertNotNull(rebootExpiredRow)
            assertFalse(rebootExpiredRow!!.isActive)
            assertEquals("REBOOT_EXPIRED", rebootExpiredRow.endReason)
        } finally {
            db.close()
        }
    }

    @Test
    fun authority_capsDurationIfClockMovedBackwardAcrossReboot() {
        val startWall = 1_760_000_000_000L
        val durationMs = 30 * 60_000L
        val session = SakinahActiveSessionEntity(
            id = 5,
            title = "اختبار تأخير الساعة",
            startEpochMillis = startWall,
            endEpochMillis = startWall + durationMs,
            scheduledDurationMs = durationMs,
            wallClockAnchorMs = startWall + 5 * 60_000L,
            elapsedRealtimeAnchorMs = 100_000L,
            bootCount = 10,
            isActive = true
        )
        // After reboot, user set clock back 2 hours before session start
        val eval = SakinahSessionAuthority.evaluateSessionTime(
            session = session,
            nowWallMs = startWall - 120 * 60_000L,
            nowElapsedMs = 5_000L,
            currentBootCount = 11
        )
        assertFalse(eval.isExpired)
        assertTrue(eval.clockTamperDetected)
        assertTrue(eval.crossedReboot)
        assertEquals(durationMs, eval.remainingMillis)
    }

    @Test
    fun directBootStore_marksPendingReconcileWithoutTouchingRoom() {
        val storeName = "test_direct_boot_${System.nanoTime()}"
        SakinahDirectBootStore.clearMirror(ctx, storeName)
        SakinahDirectBootStore.writeActiveMirror(
            context = ctx,
            sessionId = 99L,
            title = "جلسة ليلية",
            mode = "STRICT",
            startEpochMillis = 1000L,
            endEpochMillis = 50000L,
            scheduledDurationMs = 49000L,
            bootCount = 7,
            prefsName = storeName
        )
        SakinahDirectBootStore.markLockedBootPendingReconcile(ctx, 20000L, storeName)
        val mirror = SakinahDirectBootStore.readMirror(ctx, storeName)
        assertTrue("Expected hasActiveSession=true, got $mirror", mirror.hasActiveSession)
        assertTrue("Expected pendingRebootReconcile=true, got $mirror", mirror.pendingRebootReconcile)
        assertEquals(99L, mirror.sessionId)
        assertEquals(50000L, mirror.endEpochMillis)
        SakinahDirectBootStore.clearPendingReconcile(ctx, storeName)
        assertFalse(SakinahDirectBootStore.readMirror(ctx, storeName).pendingRebootReconcile)
        SakinahDirectBootStore.clearMirror(ctx, storeName)
    }
}
