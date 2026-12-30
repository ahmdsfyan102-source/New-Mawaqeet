package com.example

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppSettingsEntity
import com.example.data.local.MawaqeetDatabase
import com.example.data.local.SakinahActiveSessionEntity
import com.example.data.local.SakinahAppListEntity
import com.example.data.local.SakinahScheduleEntity
import com.example.platform.InteractiveWindowDescriptor
import com.example.platform.SakinahBlockActivity
import com.example.platform.SakinahMultiWindowLockGuard
import com.example.platform.SakinahScheduleAlarmManager
import com.example.platform.SakinahScheduleReceiver
import com.example.platform.SakinahSoundEffects
import com.example.platform.SakinahUsageMonitor
import com.example.ui.screens.sakinah.DurationDialMath
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26])
// Retry-build trigger: keeps the Sakinah alarm regression coverage in this build.
class SakinahRedesignRegressionTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        SakinahMultiWindowLockGuard.reset(context)
    }

    @Test
    fun durationDialMath_supportsExactMinutesWrapAroundAndExpectedEnd() {
        assertEquals(90, DurationDialMath.totalMinutes(1, 30))
        assertEquals(165, DurationDialMath.totalMinutes(2, 45))
        assertEquals(195, DurationDialMath.totalMinutes(3, 15))
        assertEquals(23, DurationDialMath.wrapValue(-1, DurationDialMath.HOURS_COUNT))
        assertEquals(0, DurationDialMath.wrapValue(24, DurationDialMath.HOURS_COUNT))
        assertEquals(59, DurationDialMath.wrapValue(-1, DurationDialMath.MINUTES_COUNT))
        assertEquals(0, DurationDialMath.wrapValue(60, DurationDialMath.MINUTES_COUNT))

        val zone = ZoneId.of("UTC")
        val now = LocalDateTime.of(2026, 6, 10, 23, 0).atZone(zone).toInstant().toEpochMilli()
        val endStr = DurationDialMath.formatExpectedEndTime(now, 2, 15, "UTC", use24Hour = true)
        assertTrue("Expected next-day indicator for midnight crossover, got: $endStr", endStr.contains("غداً"))
        assertTrue("Expected 01:15 in end string, got: $endStr", endStr.contains("01:15"))
    }

    @Test
    fun formatSakinahHms_alwaysUsesStrictHoursMinutesSeconds() {
        val ms1 = (1 * 3600 + 24 * 60 + 36) * 1000L
        val ms2 = (15 * 60 + 9) * 1000L
        assertTrue(SakinahBlockActivity.formatSakinahHms(ms1).contains("01:24:36"))
        assertTrue(SakinahBlockActivity.formatSakinahHms(ms2).contains("00:15:09"))
        assertTrue(SakinahBlockActivity.formatSakinahHms(0L).contains("00:00:00"))
    }

    @Test
    fun scheduledLock_handlesOvernightRepeatAndAdvanceTrigger() {
        val zone = ZoneId.of("UTC")
        val overnight = SakinahScheduleEntity(
            id = 7L,
            title = "تركيز الليل",
            startMinutesOfDay = 23 * 60, // 23:00
            endMinutesOfDay = 6 * 60,    // 06:00 next day
            weekdaysCsv = "1,2,3,4,5,6,7",
            repeatEnabled = true,
            advanceNotifyMinutes = 15,
            isPaused = false
        )
        assertEquals(420, SakinahScheduleAlarmManager.durationMinutes(23 * 60, 6 * 60))

        // Inside overnight window at 02:30
        val insideMs = LocalDateTime.of(2026, 6, 11, 2, 30).atZone(zone).toInstant().toEpochMilli()
        val activeWin = SakinahScheduleAlarmManager.currentActiveWindow(overnight, insideMs, "UTC")
        assertNotNull("Expected active overnight window at 02:30", activeWin)

        // Advance notification at 22:45 before 23:00 start
        val beforeMs = LocalDateTime.of(2026, 6, 10, 22, 0).atZone(zone).toInstant().toEpochMilli()
        val advPair = SakinahScheduleAlarmManager.computeNextAdvanceTrigger(overnight, beforeMs, "UTC")
        assertNotNull(advPair)
        val expectedAdvMs = LocalDateTime.of(2026, 6, 10, 22, 45).atZone(zone).toInstant().toEpochMilli()
        assertEquals(expectedAdvMs, advPair!!.second)

        // Paused schedule never returns active window or next trigger
        val paused = overnight.copy(isPaused = true)
        assertNull(SakinahScheduleAlarmManager.currentActiveWindow(paused, insideMs, "UTC"))
        assertNull(SakinahScheduleAlarmManager.computeNextStartWindow(paused, beforeMs, "UTC"))
    }

    @Test
    fun schedulingNextRecurrence_doesNotCancelCurrentSessionEndAlarm() {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val scheduleId = 731L
        val endIntent = Intent(context, SakinahScheduleReceiver::class.java).apply {
            action = SakinahScheduleAlarmManager.ACTION_SCHEDULE_END
        }
        val endPendingIntent = PendingIntent.getBroadcast(
            context,
            SakinahScheduleAlarmManager.endReqCode(scheduleId),
            endIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val endAt = System.currentTimeMillis() + 60 * 60 * 1000L
        SakinahScheduleAlarmManager.scheduleSessionEndAlarm(context, scheduleId, endAt)

        val now = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        val nextStart = java.time.Instant.ofEpochMilli(now).atZone(zone).plusMinutes(10)
        val schedule = SakinahScheduleEntity(
            id = scheduleId,
            title = "اختبار التكرار",
            startMinutesOfDay = nextStart.hour * 60 + nextStart.minute,
            endMinutesOfDay = (nextStart.hour * 60 + nextStart.minute + 30) % 1440,
            weekdaysCsv = "1,2,3,4,5,6,7",
            repeatEnabled = true,
            isPaused = false
        )

        SakinahScheduleAlarmManager.scheduleOne(context, schedule, zone.id, now)

        val retainedEndPendingIntent = PendingIntent.getBroadcast(
            context,
            SakinahScheduleAlarmManager.endReqCode(scheduleId),
            endIntent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        assertNotNull("Scheduling the next recurrence must preserve the active session end PendingIntent", retainedEndPendingIntent)

        // Pausing/deleting the parent schedule must also leave the already-started session's
        // end alarm intact; only future start and advance alarms are removed.
        SakinahScheduleAlarmManager.cancelOne(context, scheduleId)
        val retainedAfterScheduleRemoval = PendingIntent.getBroadcast(
            context,
            SakinahScheduleAlarmManager.endReqCode(scheduleId),
            endIntent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        assertNotNull("Removing a schedule must not cancel its running session end PendingIntent", retainedAfterScheduleRemoval)

        retainedAfterScheduleRemoval?.cancel()
        endPendingIntent.cancel()
        alarmManager.cancel(endPendingIntent)
    }

    @Test
    fun singleVisibleAppPolicy_enforcesOneWindowAndExemptsSystem() {
        val mawaqeetPkg = "com.mawaqeet.app"
        val session = SakinahActiveSessionEntity(
            id = 42L,
            title = "جلسة تركيز",
            sourceType = "IMMEDIATE",
            mode = "STRICT",
            restrictionScope = SakinahUsageMonitor.SCOPE_FULL_PHONE,
            startEpochMillis = 1_000L,
            endEpochMillis = 9_000_000L,
            allowedPackagesCsv = "com.whatsapp,com.google.android.youtube",
            activeAuthorizedPackage = "com.whatsapp"
        )
        val allowedSet = setOf("com.whatsapp", "com.google.android.youtube")

        // 1. Authorized single app visible -> ALLOWED (internal activities allowed)
        val singleOk = listOf(
            InteractiveWindowDescriptor(1, "com.whatsapp", isFocused = true, isActive = true, windowType = 1),
            InteractiveWindowDescriptor(2, "com.google.android.inputmethod.latin", windowType = 2) // IME ignored
        )
        assertNull(SakinahUsageMonitor.evaluateSingleVisibleAppPolicy(singleOk, mawaqeetPkg, session, allowedSet, "msg"))

        // 2. Two individually allowed apps visible simultaneously -> VIOLATION!
        val twoAllowed = listOf(
            InteractiveWindowDescriptor(1, "com.whatsapp", isFocused = true, windowType = 1),
            InteractiveWindowDescriptor(2, "com.google.android.youtube", windowType = 1)
        )
        val dualDecision = SakinahUsageMonitor.evaluateSingleVisibleAppPolicy(twoAllowed, mawaqeetPkg, session, allowedSet, "msg")
        assertNotNull(dualDecision)
        assertEquals("MULTI_WINDOW_BLOCK", dualDecision!!.reasonType)

        // 3. Picture-in-Picture window -> VIOLATION!
        val pip = listOf(
            InteractiveWindowDescriptor(1, "com.whatsapp", isFocused = true, windowType = 1),
            InteractiveWindowDescriptor(2, "com.google.android.youtube", isInPictureInPicture = true, windowType = 1)
        )
        assertEquals("PIP_BLOCK", SakinahUsageMonitor.evaluateSingleVisibleAppPolicy(pip, mawaqeetPkg, session, allowedSet, "msg")!!.reasonType)

        // 4. Switching directly to another allowed app without authorization -> redirect to Sakinah
        val unauthorizedSwitch = listOf(
            InteractiveWindowDescriptor(1, "com.google.android.youtube", isFocused = true, windowType = 1)
        )
        val switchDecision = SakinahUsageMonitor.evaluateSingleVisibleAppPolicy(unauthorizedSwitch, mawaqeetPkg, session, allowedSet, "msg")
        assertNotNull(switchDecision)
        assertEquals("REQUIRES_AUTHORIZATION", switchDecision!!.reasonType)

        // 5. Critical safety window (emergency dialer) -> EXEMPT
        val dialerOnly = listOf(
            InteractiveWindowDescriptor(1, "com.android.dialer", isFocused = true, isCriticalSafety = true, windowType = 1)
        )
        assertNull(SakinahUsageMonitor.evaluateSingleVisibleAppPolicy(dialerOnly, mawaqeetPkg, session, allowedSet, "msg"))
    }

    @Test
    fun individualBlockedAppRuleToggle_respectsPausedState() {
        val settings = AppSettingsEntity(sakinahEnabled = true)
        val session = SakinahActiveSessionEntity(
            id = 1L,
            title = "مخصص",
            sourceType = "IMMEDIATE",
            mode = "NORMAL",
            restrictionScope = SakinahUsageMonitor.SCOPE_SELECTED_APPS,
            startEpochMillis = 0L,
            endEpochMillis = 10_000_000L,
            enableAppBlocking = true,
            blockedPackagesCsv = ""
        )
        val pausedRule = SakinahAppListEntity("com.example.social", "Social", "GENERAL_BLOCKED", isAllowed = true)
        val activeRule = SakinahAppListEntity("com.example.games", "Games", "GENERAL_BLOCKED", isAllowed = false)

        val pausedDecision = SakinahUsageMonitor.evaluatePackage(
            foregroundPkg = "com.example.social",
            settings = settings,
            appLists = listOf(pausedRule, activeRule),
            activeSessions = listOf(session),
            schedules = emptyList(),
            dailyLimits = emptyList(),
            nowMillis = 5_000L,
            timeZoneId = "UTC"
        )
        assertFalse("Paused blocked-app rule should not block", pausedDecision.shouldBlock)

        val activeDecision = SakinahUsageMonitor.evaluatePackage(
            foregroundPkg = "com.example.games",
            settings = settings,
            appLists = listOf(pausedRule, activeRule),
            activeSessions = listOf(session),
            schedules = emptyList(),
            dailyLimits = emptyList(),
            nowMillis = 5_000L,
            timeZoneId = "UTC"
        )
        assertTrue("Active blocked-app rule should block", activeDecision.shouldBlock)
    }

    @Test
    fun violationGuard_isOneShotAndRespectsCooldown() {
        assertTrue(SakinahMultiWindowLockGuard.tryAcquire(99L, 1_000L, "com.bad.app", context))
        assertFalse("Second acquire for same violation must be rejected", SakinahMultiWindowLockGuard.tryAcquire(99L, 1_200L, "com.bad.app", context))
        // Too soon to clear
        SakinahMultiWindowLockGuard.onConditionCleared(2_000L, context)
        assertTrue(SakinahMultiWindowLockGuard.isCurrentlyLatched())
        // Genuine clear after cooldown allows next violation
        SakinahMultiWindowLockGuard.onConditionCleared(4_500L, context)
        assertFalse(SakinahMultiWindowLockGuard.isCurrentlyLatched())
        assertTrue(SakinahMultiWindowLockGuard.tryAcquire(99L, 5_000L, "com.bad.app", context))
    }

    @Test
    fun soundEffects_generateDistinctNonEmptyPcmAndRespectSilent() {
        val startPcm = SakinahSoundEffects.synthesizePcm16(SakinahSoundEffects.startPresets.first(), 0.45f)
        val completePcm = SakinahSoundEffects.synthesizePcm16(SakinahSoundEffects.completePresets.first(), 0.50f)
        val silentPcm = SakinahSoundEffects.synthesizePcm16(SakinahSoundEffects.startPresets.last(), 0.50f)
        assertTrue(startPcm.isNotEmpty())
        assertTrue(completePcm.isNotEmpty())
        assertTrue(startPcm.size != completePcm.size)
        assertEquals(0, silentPcm.size)
    }

    @Test
    fun migration12To13_preservesExistingDataAndPopulatesDefaults() {
        val dbName = "test_mig_12_13.db"
        context.deleteDatabase(dbName)
        val callback = object : SupportSQLiteOpenHelper.Callback(12) {
            override fun onCreate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE app_settings (id INTEGER NOT NULL PRIMARY KEY)")
                db.execSQL("INSERT INTO app_settings (id) VALUES (1)")
                db.execSQL("CREATE TABLE sakinah_schedules (id INTEGER NOT NULL PRIMARY KEY AUTOINCREMENT, title TEXT NOT NULL)")
                db.execSQL("INSERT INTO sakinah_schedules (title) VALUES ('جدول قديم')")
                db.execSQL("CREATE TABLE sakinah_active_sessions (id INTEGER NOT NULL PRIMARY KEY AUTOINCREMENT, title TEXT NOT NULL)")
                db.execSQL("INSERT INTO sakinah_active_sessions (title) VALUES ('جلسة قديمة')")
            }
            override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context).name(dbName).callback(callback).build()
        )
        val db = helper.writableDatabase
        MawaqeetDatabase.MIGRATION_12_13.migrate(db)

        db.query("SELECT sakinahLockName, sakinahCountdownNotifEnabled, sakinahSingleAppPolicyEnabled FROM app_settings WHERE id = 1").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("جلسة سكينة", c.getString(0))
            assertEquals(0, c.getInt(1))
            assertEquals(1, c.getInt(2))
        }
        db.query("SELECT title, repeatEnabled, advanceNotifyMinutes FROM sakinah_schedules").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("جدول قديم", c.getString(0))
            assertEquals(1, c.getInt(1))
            assertEquals(0, c.getInt(2))
        }
        db.query("SELECT title, startSoundPlayed, completionSoundPlayed, completionAnimationShown FROM sakinah_active_sessions").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("جلسة قديمة", c.getString(0))
            assertEquals(0, c.getInt(1))
            assertEquals(0, c.getInt(2))
            assertEquals(0, c.getInt(3))
        }
        helper.close()
        context.deleteDatabase(dbName)
    }
}
