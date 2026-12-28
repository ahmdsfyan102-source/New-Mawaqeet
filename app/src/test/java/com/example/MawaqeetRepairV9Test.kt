package com.example

import android.app.Notification
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.view.View
import android.widget.Chronometer
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.compose.ui.graphics.Color
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppSettingsEntity
import com.example.data.local.MawaqeetDatabase
import com.example.data.local.SakinahActiveSessionEntity
import com.example.data.local.SakinahGeofenceEntity
import com.example.platform.GeoLocationStateEngine
import com.example.platform.GeofenceEvalOutcome
import com.example.platform.MawaqeetWidgetRenderer
import com.example.platform.PrayerCountdownNotifier
import com.example.platform.SakinahUsageMonitor
import com.example.platform.StartupAppearanceCache
import com.example.ui.screens.sakinah.WebMercatorMath
import com.example.ui.screens.sakinah.resolveSakinahCardVisuals
import com.example.ui.theme.CardStyleMode
import com.example.ui.theme.ContrastUtils
import com.example.ui.theme.HighContrastDarkBg
import com.example.ui.theme.HighContrastLightBg
import com.example.ui.theme.MawaqeetTokens
import com.example.ui.theme.NightBackground
import com.example.ui.theme.WarmIvory
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MawaqeetRepairV9Test {

    private val ctx: Context
        get() = ApplicationProvider.getApplicationContext()

    // -------------------------------------------------------------------------
    // Room v8 -> v9 non-destructive migration
    // -------------------------------------------------------------------------
    @Test
    fun migration_8_to_9_preservesRowsAndAddsColumns() {
        val dbName = "test_mig_8_9_${System.nanoTime()}.db"
        val factory = FrameworkSQLiteOpenHelperFactory()
        val helper = factory.create(
            SupportSQLiteOpenHelper.Configuration.builder(ctx)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(8) {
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
                                blockedPackagesCsv TEXT NOT NULL DEFAULT '',
                                allowedPackagesCsv TEXT NOT NULL DEFAULT '',
                                customMessage TEXT NOT NULL DEFAULT '',
                                isActive INTEGER NOT NULL DEFAULT 1,
                                stopReason TEXT NOT NULL DEFAULT '',
                                stoppedAtMillis INTEGER
                            )
                            """.trimIndent()
                        )
                        db.execSQL(
                            """
                            CREATE TABLE sakinah_geofences (
                                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                                name TEXT NOT NULL,
                                iconKey TEXT NOT NULL DEFAULT 'LOCATION',
                                colorKey TEXT NOT NULL DEFAULT 'PETROL_BLUE',
                                latitude REAL NOT NULL,
                                longitude REAL NOT NULL,
                                radiusMeters REAL NOT NULL DEFAULT 200.0,
                                triggerType TEXT NOT NULL DEFAULT 'ENTER',
                                extensionMinutes INTEGER NOT NULL DEFAULT 0,
                                extensionAnchor TEXT NOT NULL DEFAULT 'ON_ENTER',
                                mode TEXT NOT NULL DEFAULT 'NORMAL',
                                blockedPackagesCsv TEXT NOT NULL DEFAULT '',
                                allowedPackagesCsv TEXT NOT NULL DEFAULT '',
                                isEnabled INTEGER NOT NULL DEFAULT 1,
                                lastConfirmedInside INTEGER NOT NULL DEFAULT 0
                            )
                            """.trimIndent()
                        )
                        db.execSQL("INSERT INTO sakinah_presets (name, durationMinutes) VALUES ('ورد الفجر', 45)")
                        db.execSQL("INSERT INTO sakinah_active_sessions (title, startEpochMillis) VALUES ('جلسة قائمة', 1700000000000)")
                        db.execSQL("INSERT INTO sakinah_geofences (name, latitude, longitude, radiusMeters) VALUES ('المسجد الحرام', 21.4225, 39.8262, 350.0)")
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
        )
        try {
            val db = helper.writableDatabase
            MawaqeetDatabase.MIGRATION_8_9.migrate(db)

            db.query("SELECT name, durationMinutes, restrictionScope FROM sakinah_presets").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("ورد الفجر", c.getString(0))
                assertEquals(45, c.getInt(1))
                assertEquals("SELECTED_APPS", c.getString(2))
            }
            db.query("SELECT title, restrictionScope FROM sakinah_active_sessions").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("جلسة قائمة", c.getString(0))
                assertEquals("SELECTED_APPS", c.getString(1))
            }
            db.query("SELECT name, latitude, longitude, radiusMeters, addressLabel, pendingState, pendingCount, lastFixMillis FROM sakinah_geofences").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("المسجد الحرام", c.getString(0))
                assertEquals(21.4225, c.getDouble(1), 1e-6)
                assertEquals(39.8262, c.getDouble(2), 1e-6)
                assertEquals(350.0, c.getDouble(3), 1e-6)
                assertEquals("", c.getString(4))
                assertEquals("UNKNOWN", c.getString(5))
                assertEquals(0, c.getInt(6))
                assertTrue(c.isNull(7))
            }
        } finally {
            helper.close()
            ctx.deleteDatabase(dbName)
            SQLiteDatabase.deleteDatabase(ctx.getDatabasePath(dbName))
        }
    }

    // -------------------------------------------------------------------------
    // Part 1: Sakinah FULL_PHONE restriction & safety invariants
    // -------------------------------------------------------------------------
    @Test
    fun sakinah_fullPhone_blocksHomeAndOrdinaryApps_allowsAllowlistAndCriticalSafety() {
        val now = 1_760_000_000_000L
        val settings = AppSettingsEntity(sakinahEnabled = true)
        val fullSession = SakinahActiveSessionEntity(
            id = 10L,
            title = "تركيز كامل",
            mode = "STRICT",
            restrictionScope = SakinahUsageMonitor.SCOPE_FULL_PHONE,
            startEpochMillis = now - 60_000L,
            endEpochMillis = now + 30 * 60_000L,
            allowedPackagesCsv = "com.example.allowednote",
            isActive = true
        )

        val homeDecision = SakinahUsageMonitor.evaluatePackage(
            foregroundPkg = "com.google.android.apps.nexuslauncher",
            settings = settings,
            appLists = emptyList(),
            activeSessions = listOf(fullSession),
            schedules = emptyList(),
            geofences = emptyList(),
            dailyLimits = emptyList(),
            nowMillis = now,
            timeZoneId = "Asia/Riyadh",
            isLauncherOrHome = true
        )
        assertTrue(homeDecision.shouldBlock)
        assertTrue(homeDecision.fullPhone)
        assertTrue(homeDecision.strict)

        val otherAppDecision = SakinahUsageMonitor.evaluatePackage(
            foregroundPkg = "com.social.distraction",
            settings = settings,
            appLists = emptyList(),
            activeSessions = listOf(fullSession),
            schedules = emptyList(),
            geofences = emptyList(),
            dailyLimits = emptyList(),
            nowMillis = now,
            timeZoneId = "Asia/Riyadh",
            isLauncherOrHome = false
        )
        assertTrue(otherAppDecision.shouldBlock)
        assertTrue(otherAppDecision.fullPhone)

        val allowedDecision = SakinahUsageMonitor.evaluatePackage(
            foregroundPkg = "com.example.allowednote",
            settings = settings,
            appLists = emptyList(),
            activeSessions = listOf(fullSession),
            schedules = emptyList(),
            geofences = emptyList(),
            dailyLimits = emptyList(),
            nowMillis = now,
            timeZoneId = "Asia/Riyadh",
            isLauncherOrHome = false
        )
        assertFalse(allowedDecision.shouldBlock)

        // Critical safety packages must NEVER be blocked
        assertTrue(SakinahUsageMonitor.isCriticalSafetyPackage(ctx, ctx.packageName))
        assertTrue(SakinahUsageMonitor.isCriticalSafetyPackage(ctx, "com.android.settings"))
        assertTrue(SakinahUsageMonitor.isCriticalSafetyPackage(ctx, "com.google.android.dialer"))
        assertTrue(SakinahUsageMonitor.isCriticalSafetyPackage(ctx, "com.android.emergency"))
        assertTrue(SakinahUsageMonitor.isCriticalSafetyPackage(ctx, "com.android.server.telecom"))
        assertFalse(SakinahUsageMonitor.isCriticalSafetyPackage(ctx, "com.social.distraction"))
    }

    @Test
    fun sakinah_selectedApps_doesNotBlockHome_andPrioritizesFullPhoneStrictSession() {
        val now = 1_760_000_000_000L
        val settings = AppSettingsEntity(sakinahEnabled = true)
        val selectedSession = SakinahActiveSessionEntity(
            id = 1L,
            title = "تطبيقات محددة",
            mode = "NORMAL",
            restrictionScope = SakinahUsageMonitor.SCOPE_SELECTED_APPS,
            startEpochMillis = now - 60_000L,
            endEpochMillis = now + 20 * 60_000L,
            blockedPackagesCsv = "com.social.distraction",
            isActive = true
        )
        val fullStrictSession = SakinahActiveSessionEntity(
            id = 2L,
            title = "هاتف كامل صارم",
            mode = "STRICT",
            restrictionScope = SakinahUsageMonitor.SCOPE_FULL_PHONE,
            startEpochMillis = now - 60_000L,
            endEpochMillis = now + 10 * 60_000L,
            isActive = true
        )

        val homeSelected = SakinahUsageMonitor.evaluatePackage(
            foregroundPkg = "com.android.launcher3",
            settings = settings,
            appLists = emptyList(),
            activeSessions = listOf(selectedSession),
            schedules = emptyList(),
            geofences = emptyList(),
            dailyLimits = emptyList(),
            nowMillis = now,
            timeZoneId = "Asia/Riyadh",
            isLauncherOrHome = true
        )
        assertFalse(homeSelected.shouldBlock)

        val primary = SakinahUsageMonitor.primaryActiveSession(listOf(selectedSession, fullStrictSession), now)
        assertEquals(2L, primary?.id)

        // Anti-loop cooldown check
        assertFalse(SakinahUsageMonitor.shouldLaunchBlockScreen("com.a", "com.a", now - 200L, true, now))
        assertFalse(SakinahUsageMonitor.shouldLaunchBlockScreen("com.a", "com.a", now - 700L, false, now))
        assertTrue(SakinahUsageMonitor.shouldLaunchBlockScreen("com.a", "com.a", now - 1_200L, false, now))
        assertTrue(SakinahUsageMonitor.shouldLaunchBlockScreen("com.b", "com.a", now - 400L, false, now))
    }

    // -------------------------------------------------------------------------
    // Part 2: Sakinah Card Distinction across all theme modes
    // -------------------------------------------------------------------------
    @Test
    fun sakinahCardVisuals_guaranteeLuminanceSeparationAcrossThemes() {
        val cases = listOf(
            "light" to (MawaqeetTokens(isDark = false) to WarmIvory),
            "dark" to (MawaqeetTokens(isDark = true) to NightBackground),
            "hc_light" to (MawaqeetTokens(isDark = false, highContrast = true) to HighContrastLightBg),
            "hc_dark" to (MawaqeetTokens(isDark = true, highContrast = true) to HighContrastDarkBg),
            "glass_light" to (MawaqeetTokens(isDark = false, cardStyle = CardStyleMode.GLASSMORPHISM) to WarmIvory),
            "custom_cream" to (MawaqeetTokens(isDark = false) to Color(0xFFFFFDF9))
        )

        for ((label, pair) in cases) {
            val (tokens, bg) = pair
            val visuals = resolveSakinahCardVisuals(tokens, bg)
            val effectiveFill = if (visuals.fillColor.alpha < 1f) {
                ContrastUtils.blendOver(visuals.fillColor, bg)
            } else {
                visuals.fillColor
            }
            val lumDelta = abs(ContrastUtils.relativeLuminance(effectiveFill) - ContrastUtils.relativeLuminance(bg))
            val ratio = ContrastUtils.contrastRatio(effectiveFill, bg)
            val clearlySeparated = if (tokens.isDark) ratio >= 1.25 && lumDelta >= 0.01 else lumDelta >= 0.085 && ratio >= 1.10
            assertTrue("Expected clear card separation for $label, got ratio=$ratio lumDelta=$lumDelta", clearlySeparated)
            assertTrue("Expected visible border alpha for $label", visuals.borderColor.alpha >= 0.2f)
        }
    }

    // -------------------------------------------------------------------------
    // Part 3: GeoLocationStateEngine & WebMercatorMath
    // -------------------------------------------------------------------------
    @Test
    fun geoEngine_distinguishesUnavailableUncertainConfirmedEntryAndExit() {
        val now = 1_760_000_000_000L
        val gf = SakinahGeofenceEntity(
            id = 1L,
            name = "المسجد",
            latitude = 24.7136,
            longitude = 46.6753,
            radiusMeters = 200.0,
            lastConfirmedInside = false
        )

        // Missing permission -> UNAVAILABLE
        val noPerm = GeoLocationStateEngine.evaluate(gf, 24.7136, 46.6753, 10f, now, now, permissionGranted = false)
        assertEquals(GeofenceEvalOutcome.UNAVAILABLE_LOCATION, noPerm.outcome)

        // Null / stale fix -> UNAVAILABLE
        val nullFix = GeoLocationStateEngine.evaluate(gf, null, null, null, null, now)
        assertEquals(GeofenceEvalOutcome.UNAVAILABLE_LOCATION, nullFix.outcome)
        val staleFix = GeoLocationStateEngine.evaluate(gf, 24.7136, 46.6753, 10f, now - 4 * 60_000L, now)
        assertEquals(GeofenceEvalOutcome.UNAVAILABLE_LOCATION, staleFix.outcome)

        // Poor accuracy (>120m) -> UNCERTAIN (state unchanged)
        val poorAcc = GeoLocationStateEngine.evaluate(gf, 24.7136, 46.6753, 180f, now, now)
        assertEquals(GeofenceEvalOutcome.UNCERTAIN_LOCATION, poorAcc.outcome)
        assertFalse(poorAcc.updatedGeofence.lastConfirmedInside)

        // Hysteresis band (~215m from center with radius=200m & acc=20m) -> UNCERTAIN
        val hysteresisLat = 24.7136 + (218.0 / 111_320.0)
        val hystRes = GeoLocationStateEngine.evaluate(gf, hysteresisLat, 46.6753, 20f, now, now)
        assertEquals(GeofenceEvalOutcome.UNCERTAIN_LOCATION, hystRes.outcome)

        // 1st valid reading inside -> UNCERTAIN (awaiting 2nd confirmation)
        val entry1 = GeoLocationStateEngine.evaluate(gf, 24.7136, 46.6753, 15f, now, now)
        assertEquals(GeofenceEvalOutcome.UNCERTAIN_LOCATION, entry1.outcome)
        assertFalse(entry1.updatedGeofence.lastConfirmedInside)
        assertEquals(1, entry1.updatedGeofence.pendingCount)

        // 2nd consecutive valid reading inside -> CONFIRMED_ENTRY
        val entry2 = GeoLocationStateEngine.evaluate(entry1.updatedGeofence, 24.7136, 46.6753, 15f, now + 5_000L, now + 5_000L)
        assertEquals(GeofenceEvalOutcome.CONFIRMED_ENTRY, entry2.outcome)
        assertTrue(entry2.updatedGeofence.lastConfirmedInside)

        // 1st reading far outside -> UNCERTAIN
        val outsideLat = 24.7136 + (500.0 / 111_320.0)
        val exit1 = GeoLocationStateEngine.evaluate(entry2.updatedGeofence, outsideLat, 46.6753, 15f, now + 10_000L, now + 10_000L)
        assertEquals(GeofenceEvalOutcome.UNCERTAIN_LOCATION, exit1.outcome)
        assertTrue(exit1.updatedGeofence.lastConfirmedInside)

        // 2nd consecutive reading far outside -> CONFIRMED_EXIT
        val exit2 = GeoLocationStateEngine.evaluate(exit1.updatedGeofence, outsideLat, 46.6753, 15f, now + 15_000L, now + 15_000L)
        assertEquals(GeofenceEvalOutcome.CONFIRMED_EXIT, exit2.outcome)
        assertFalse(exit2.updatedGeofence.lastConfirmedInside)
    }

    @Test
    fun webMercatorMath_roundTripsAndFormatsRadiusAr() {
        val lat = 21.4225
        val lon = 39.8262
        val zoom = 15
        val wx = WebMercatorMath.lonToWorldX(lon, zoom)
        val wy = WebMercatorMath.latToWorldY(lat, zoom)
        assertEquals(lon, WebMercatorMath.worldXToLon(wx, zoom), 1e-6)
        assertEquals(lat, WebMercatorMath.worldYToLat(wy, zoom), 1e-6)
        assertEquals("250 م", WebMercatorMath.formatRadiusAr(250.0))
        assertEquals("1 كم", WebMercatorMath.formatRadiusAr(1000.0))
        assertEquals("2.5 كم", WebMercatorMath.formatRadiusAr(2500.0))
    }

    // -------------------------------------------------------------------------
    // Part 4: Widget Font & Theme Sync (all 6 fonts x 3 styles)
    // -------------------------------------------------------------------------
    @Test
    fun widgets_resolveAndInflateAll6FontsBy3StylesAcrossThemes() {
        val fonts = listOf("THMANYAH", "CAIRO", "TAJAWAL", "IBM_PLEX", "ALMARAI", "AMIRI")
        val fontResIds = fonts.map { MawaqeetWidgetRenderer.resolveFontResId(it) }.toSet()
        assertEquals(6, fontResIds.size)

        val now = 1_760_000_000_000L
        val themes = listOf(
            "LIGHT" to false,
            "DARK" to false,
            "LIGHT" to true,
            "DARK" to true
        )
        for (font in fonts) {
            for (style in MawaqeetWidgetRenderer.Style.entries) {
                val (themeMode, highContrast) = themes[(fonts.indexOf(font) + style.ordinal) % themes.size]
                val s = AppSettingsEntity(
                    fontKey = font,
                    themeMode = themeMode,
                    isDarkMode = themeMode == "DARK",
                    highContrast = highContrast,
                    appBgMode = if (highContrast) "CUSTOM" else "DEFAULT",
                    appBgColorHex = if (highContrast) "#FF00FF" else "",
                    cityNameAr = "الرياض",
                    latitude = 24.7136,
                    longitude = 46.6753,
                    timeZoneId = "Asia/Riyadh",
                    locationSelected = true
                )
                val rv = MawaqeetWidgetRenderer.buildRemoteViews(ctx, s, emptyList(), style, now)
                val inflated = rv.apply(ctx, FrameLayout(ctx))
                assertNotNull("Failed inflating $style / $font", inflated)
            }
        }
    }

    // -------------------------------------------------------------------------
    // Part 5: Persistent Prayer Notification Redesign
    // -------------------------------------------------------------------------
    @Test
    fun prayerNotification_buildsOngoingSilentCustomLayoutsWithThreeShortcuts() {
        val settings = AppSettingsEntity(
            cityNameAr = "المدينة المنورة",
            latitude = 24.4672,
            longitude = 39.6024,
            timeZoneId = "Asia/Riyadh",
            locationSelected = true,
            persistentPrayerNotifEnabled = true
        )
        val (notif, nextTrigger) = PrayerCountdownNotifier.buildNotification(ctx, settings, emptyList(), 1_760_000_000_000L)
        assertTrue(nextTrigger > 1_760_000_000_000L)
        assertEquals(Notification.FLAG_ONGOING_EVENT, notif.flags and Notification.FLAG_ONGOING_EVENT)
        assertEquals(Notification.FLAG_ONLY_ALERT_ONCE, notif.flags and Notification.FLAG_ONLY_ALERT_ONCE)
        assertEquals(R.drawable.ic_notif_mawaqeet, notif.smallIcon.resId)
        assertEquals(7701, PrayerCountdownNotifier.NOTIFICATION_ID)

        @Suppress("DEPRECATION")
        val collapsedRv = notif.contentView
        assertNotNull(collapsedRv)
        val collapsedView = collapsedRv!!.apply(ctx, FrameLayout(ctx))
        assertNotNull(collapsedView.findViewById<TextView>(R.id.notif_collapsed_prayer))
        assertNotNull(collapsedView.findViewById<Chronometer>(R.id.notif_collapsed_chronometer))

        @Suppress("DEPRECATION")
        val expandedRv = notif.bigContentView
        assertNotNull(expandedRv)
        val expandedView = expandedRv!!.apply(ctx, FrameLayout(ctx))
        assertNotNull(expandedView.findViewById<ImageView>(R.id.notif_logo))
        assertNotNull(expandedView.findViewById<Chronometer>(R.id.notif_expanded_chronometer))
        val sakinahBtn = expandedView.findViewById<View>(R.id.notif_shortcut_sakinah)
        val adhkarBtn = expandedView.findViewById<View>(R.id.notif_shortcut_adhkar)
        val calendarBtn = expandedView.findViewById<View>(R.id.notif_shortcut_calendar)
        assertNotNull(sakinahBtn)
        assertNotNull(adhkarBtn)
        assertNotNull(calendarBtn)
    }

    // -------------------------------------------------------------------------
    // Part 8: Branded Startup Appearance Cache
    // -------------------------------------------------------------------------
    @Test
    fun startupAppearanceCache_roundTripsVisualPreferencesSynchronously() {
        val saved = AppSettingsEntity(
            fontKey = "AMIRI",
            themeMode = "DARK",
            isDarkMode = true,
            highContrast = true,
            appBgMode = "PRESET",
            appBgColorHex = "#2A201B"
        )
        StartupAppearanceCache.save(ctx, saved)
        val restored = StartupAppearanceCache.applyTo(ctx, AppSettingsEntity())
        assertEquals("AMIRI", restored.fontKey)
        assertEquals("DARK", restored.themeMode)
        assertTrue(restored.isDarkMode)
        assertTrue(restored.highContrast)
        assertEquals("PRESET", restored.appBgMode)
        assertEquals("#2A201B", restored.appBgColorHex)
    }
}
