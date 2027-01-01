package com.example

import android.app.AlarmManager
import android.content.Context
import android.graphics.Color
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.CalendarEventEntity
import com.example.data.local.MawaqeetDatabase
import com.example.data.local.NoteEntity
import com.example.data.local.TaskEntity
import com.example.domain.recurrence.MissingDayPolicy
import com.example.domain.recurrence.RecurrenceEngine
import com.example.domain.recurrence.RecurrenceRule
import com.example.domain.recurrence.RecurrenceType
import com.example.domain.recurrence.RecurrenceUnit
import com.example.platform.ActiveAlarmState
import com.example.platform.MawaqeetTasksWidget
import com.example.platform.ReminderReconciler
import com.example.platform.ReminderScheduler
import com.example.platform.ShakePolicy
import com.example.platform.WidgetTableBitmapRenderer
import com.example.ui.screens.notes.NoteBlock
import com.example.ui.screens.notes.NoteDocument
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26])
class OverhaulRegressionTest {

    // ==================== 1. Room v16 -> v17 API 26 Migration ====================

    @Test
    fun migration16To17_dropsFloatingBallCols_preservesUserData_andAddsAlarmOverrides() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "test_migration_16_17_api26.db"
        context.deleteDatabase(dbName)

        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(16) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL(
                            """CREATE TABLE app_settings (
                                id INTEGER PRIMARY KEY NOT NULL,
                                isDarkMode INTEGER NOT NULL DEFAULT 0,
                                cornerRadiusDp REAL NOT NULL DEFAULT 22.0,
                                fontKey TEXT NOT NULL DEFAULT 'THMANYAH',
                                floatingBallEnabled INTEGER NOT NULL DEFAULT 1,
                                floatingBallSizeDp REAL NOT NULL DEFAULT 64.0,
                                floatingBallScope TEXT NOT NULL DEFAULT 'OUTSIDE_APP',
                                alarmShakeToDismissEnabled INTEGER NOT NULL DEFAULT 1,
                                alarmShakeCountRequired INTEGER NOT NULL DEFAULT 14
                            )"""
                        )
                        db.execSQL(
                            "INSERT INTO app_settings (id, isDarkMode, cornerRadiusDp, fontKey, floatingBallEnabled, floatingBallSizeDp, floatingBallScope, alarmShakeToDismissEnabled, alarmShakeCountRequired) " +
                                "VALUES (1, 1, 18.0, 'CAIRO', 1, 68.0, 'OUTSIDE_APP', 1, 14)"
                        )
                        db.execSQL(
                            """CREATE TABLE calendar_events (
                                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                                title TEXT NOT NULL DEFAULT '',
                                shakeOnlyMode TEXT NOT NULL DEFAULT 'INHERIT'
                            )"""
                        )
                        db.execSQL("INSERT INTO calendar_events (id, title, shakeOnlyMode) VALUES (1, 'موعد محفوظ', 'ON')")
                        db.execSQL("CREATE TABLE occasions (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, name TEXT NOT NULL DEFAULT '')")
                        db.execSQL("CREATE TABLE medications (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, name TEXT NOT NULL DEFAULT '')")
                        db.execSQL("CREATE TABLE medication_reminders (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, label TEXT NOT NULL DEFAULT '')")
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
        )

        val sqlDb = helper.writableDatabase
        MawaqeetDatabase.MIGRATION_16_17.migrate(sqlDb)

        val appCols = mutableSetOf<String>()
        sqlDb.query("PRAGMA table_info(app_settings)").use { c ->
            val idx = c.getColumnIndex("name")
            while (c.moveToNext()) if (idx >= 0) appCols += c.getString(idx)
        }
        assertFalse("floatingBallEnabled must be removed", "floatingBallEnabled" in appCols)
        assertFalse("floatingBallSizeDp must be removed", "floatingBallSizeDp" in appCols)
        assertFalse("floatingBallScope must be removed", "floatingBallScope" in appCols)
        assertTrue("alarmRepeatDurationMinutes" in appCols)
        assertTrue("alarmRepeatCount" in appCols)
        assertTrue("alarmSnoozeMinutes" in appCols)
        assertTrue("alarmSnoozeMaxCount" in appCols)
        assertTrue("alarmVolumeButtonSnoozeEnabled" in appCols)
        assertTrue("alarmVolumeButtonSnoozeMinutes" in appCols)
        assertTrue("alarmDefaultPresentationMode" in appCols)
        assertTrue("alarmDefaultVibrateEnabled" in appCols)

        sqlDb.query(
            "SELECT isDarkMode, cornerRadiusDp, fontKey, alarmShakeToDismissEnabled, alarmShakeCountRequired, " +
                "alarmSnoozeMinutes, alarmRepeatDurationMinutes FROM app_settings WHERE id = 1"
        ).use { c ->
            assertTrue(c.moveToFirst())
            assertEquals(1, c.getInt(0))
            assertEquals(18.0f, c.getFloat(1), 0.01f)
            assertEquals("CAIRO", c.getString(2))
            assertEquals(1, c.getInt(3))
            assertEquals(14, c.getInt(4))
            assertTrue(c.getInt(5) > 0)
            assertTrue(c.getInt(6) > 0)
        }

        val eventCols = mutableSetOf<String>()
        sqlDb.query("PRAGMA table_info(calendar_events)").use { c ->
            val idx = c.getColumnIndex("name")
            while (c.moveToNext()) if (idx >= 0) eventCols += c.getString(idx)
        }
        assertTrue("repeatDurationMinutes" in eventCols)
        assertTrue("repeatCount" in eventCols)
        assertTrue("snoozeMinutes" in eventCols)
        assertTrue("snoozeMaxCount" in eventCols)

        sqlDb.query("SELECT title, shakeOnlyMode FROM calendar_events WHERE id = 1").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("موعد محفوظ", c.getString(0))
            assertEquals("ON", c.getString(1))
        }

        listOf("occasions", "medications", "medication_reminders").forEach { table ->
            val cols = mutableSetOf<String>()
            sqlDb.query("PRAGMA table_info($table)").use { c ->
                val idx = c.getColumnIndex("name")
                while (c.moveToNext()) if (idx >= 0) cols += c.getString(idx)
            }
            assertTrue("shakeOnlyMode missing in $table", "shakeOnlyMode" in cols)
        }

        helper.close()
        context.deleteDatabase(dbName)
    }

    // ==================== 2. Normal Appointment Immediate Reminder ====================

    @Test
    fun normalAppointment_zeroMinutesBeforeAndFullscreen_schedulesExactAlarm() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val scheduler = ReminderScheduler(context)
        val zone = ZoneId.of("Asia/Riyadh")
        val target = ZonedDateTime.of(2028, 5, 10, 14, 30, 0, 0, zone)
        val nowMillis = target.minusMinutes(15).toInstant().toEpochMilli()

        val event = CalendarEventEntity(
            id = 77L,
            title = "اجتماع مهم",
            startEpochMillis = target.toInstant().toEpochMilli(),
            endEpochMillis = target.plusMinutes(30).toInstant().toEpochMilli(),
            isTimeBlock = false,
            reminderEnabled = true,
            reminderMinutesBefore = 0,
            alertMode = "FULLSCREEN",
            autoVibrate = true,
            alertSoundKey = "SOFT_BELL"
        )

        val scheduledCode = ReminderReconciler.scheduleEvent(
            scheduler = scheduler,
            event = event,
            timeZoneId = zone.id,
            nowMillis = nowMillis
        )
        assertNotNull("Expected normal appointment with 0m offset to schedule", scheduledCode)

        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val shadowAlarm = Shadows.shadowOf(alarmManager)
        assertTrue("Expected at least one scheduled alarm", shadowAlarm.scheduledAlarms.isNotEmpty())
        val expectedMs = target.toInstant().toEpochMilli()
        assertEquals(expectedMs, shadowAlarm.scheduledAlarms.last().triggerAtMs)
    }

    // ==================== 3. Unbounded Monthly Recurrence (Leap Year & Year Boundary) ====================

    @Test
    fun monthlyRecurrence_unboundedSpansYearsLeapYearsAndClampsEndOfMonth() {
        val rule = RecurrenceRule(
            type = RecurrenceType.MONTHLY_DATE.id,
            interval = 1,
            unit = RecurrenceUnit.MONTH.id,
            startDateIso = "2024-01-31",
            endDateIso = null,
            missingDayPolicy = MissingDayPolicy.LAST_DAY.id
        )
        val dates = RecurrenceEngine.generateDatesInRange(
            rule = rule,
            anchorDate = LocalDate.of(2024, 1, 31),
            rangeStart = LocalDate.of(2024, 1, 1),
            rangeEnd = LocalDate.of(2026, 3, 31),
            maxOccurrences = null
        )
        assertEquals(27, dates.size)
        assertTrue(dates.contains(LocalDate.of(2024, 2, 29))) // leap year 2024
        assertTrue(dates.contains(LocalDate.of(2024, 4, 30))) // 30-day month
        assertTrue(dates.contains(LocalDate.of(2025, 1, 31))) // year boundary
        assertTrue(dates.contains(LocalDate.of(2025, 2, 28))) // non-leap year 2025
        assertTrue(dates.contains(LocalDate.of(2026, 2, 28))) // 2026 unbounded continuation
        assertTrue(dates.contains(LocalDate.of(2026, 3, 31)))
    }

    // ==================== 4. Notes Cursor Image Insertion & No Auto-Filename ====================

    @Test
    fun noteDocument_insertImageAtCursor_splitsTextAndOmitsAutoFilenameInPlainText() {
        val initial = NoteDocument(
            blocks = listOf(NoteBlock.TextBlock(id = "t1", text = "قبل الصورة بعد الصورة"))
        )
        val (withImage, imgBlock) = initial.insertImageAtCursor(
            targetBlockId = "t1",
            cursorOffset = "قبل الصورة".length,
            localPath = "/data/user/0/com.mawaqeet.app/files/secret_uuid_12345.jpg",
            attachmentId = 9L,
            caption = ""
        )
        assertEquals(3, withImage.blocks.size)
        assertEquals("قبل الصورة", (withImage.blocks[0] as NoteBlock.TextBlock).text)
        assertEquals(imgBlock.id, (withImage.blocks[1] as NoteBlock.ImageBlock).id)
        assertEquals(" بعد الصورة", (withImage.blocks[2] as NoteBlock.TextBlock).text)

        // Plain-text projection (used for sharing/search/PDF text) must NOT print filename/path
        val plain = withImage.toPlainTextProjection()
        assertFalse(plain.contains("secret_uuid_12345"))
        assertFalse(plain.contains(".jpg"))
        assertTrue(plain.contains("قبل الصورة"))
        assertTrue(plain.contains("بعد الصورة"))

        // JSON round-trip preserves exact block order and image caption
        val json = withImage.toJson()
        val restored = NoteDocument.fromNoteEntity(NoteEntity(id = 5L, title = "تجربة", content = "", richSpansJson = json))
        assertEquals(3, restored.blocks.size)
        assertTrue(restored.blocks[1] is NoteBlock.ImageBlock)
        assertEquals("", (restored.blocks[1] as NoteBlock.ImageBlock).caption)
    }

    // ==================== 5. Widgets (No 5-Task Cap & Table Bitmap) ====================

    @Test
    fun widgets_tasksFilterHasNoFiveItemCap_andTableBitmapRenders() {
        val tasks = (1..12).map { i ->
            TaskEntity(
                id = i.toLong(),
                title = "مهمة $i",
                dueDateIso = "2027-01-01",
                isCompleted = i > 10
            )
        }
        val filtered = MawaqeetTasksWidget.filterTodayTasks(tasks, "2027-01-01")
        assertEquals("Tasks widget filter must NOT cap at 5", 12, filtered.size)

        val context = ApplicationProvider.getApplicationContext<Context>()
        val bmp = WidgetTableBitmapRenderer.render(
            context = context,
            rows = listOf(listOf("المادة", "الحالة"), listOf("الفقه", "مكتمل")),
            primaryText = Color.BLACK,
            accentColor = Color.rgb(160, 120, 60),
            isDark = false
        )
        assertNotNull(bmp)
        assertTrue(bmp!!.width > 0 && bmp.height > 0)
    }

    // ==================== 6. ActiveAlarmState Snooze Cap & Shake-Only ====================

    @Test
    fun activeAlarmState_respectsSnoozeCapAndShakeOnlyOverride() {
        val normalState = ActiveAlarmState(
            reqCode = 1,
            section = "APPOINTMENT",
            title = "اختبار",
            subtitle = "",
            alertMode = "FULLSCREEN",
            soundKey = "SOFT_BELL",
            soundUri = null,
            volume = 0.8f,
            autoVibrate = true,
            snoozeAllowed = true,
            snoozeMinutes = 10,
            snoozeMaxCount = 2,
            snoozeAttempt = 1,
            volumeButtonSnoozeEnabled = true,
            volumeButtonSnoozeMinutes = 5,
            repeatDurationMinutes = 5,
            repeatCount = 3,
            shakeEnabled = true,
            shakeOnlyActive = false,
            shakeOnlyMode = ShakePolicy.MODE_OFF,
            prayerShakeOnlyMode = ShakePolicy.MODE_INHERIT,
            accelerometerMissingForShakeOnly = false,
            shakeCount = 0,
            shakeTarget = 10
        )
        assertTrue(normalState.canSnoozeMore)
        assertEquals(1, normalState.remainingSnoozes)

        val exhausted = normalState.copy(snoozeAttempt = 2)
        assertFalse(exhausted.canSnoozeMore)
        assertEquals(0, exhausted.remainingSnoozes)

        val shakeOnly = normalState.copy(shakeOnlyActive = true)
        assertFalse(shakeOnly.canSnoozeMore)

        assertFalse(ShakePolicy.resolveShakeOnly(globalEnabled = true, prayerMode = ShakePolicy.MODE_INHERIT, itemMode = ShakePolicy.MODE_OFF))
        assertTrue(ShakePolicy.resolveShakeOnly(globalEnabled = false, prayerMode = ShakePolicy.MODE_INHERIT, itemMode = ShakePolicy.MODE_ON))
    }
}
