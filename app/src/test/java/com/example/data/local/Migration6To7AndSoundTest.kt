package com.example.data.local

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.R
import com.example.domain.recurrence.RecurrenceEngine
import com.example.domain.recurrence.RecurrenceScope
import com.example.platform.AudioPreviewPlayer
import com.example.platform.BuiltInSounds
import com.example.platform.PlaybackStatus
import com.example.platform.ReminderScheduler
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Migration6To7AndSoundTest {

    @Test
    fun `MIGRATION_6_7 preserves all existing v6 data and creates custom_sounds and new columns`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbFile = context.getDatabasePath("test_migration_6_7.db")
        if (dbFile.exists()) dbFile.delete()

        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(dbFile.name)
            .callback(object : SupportSQLiteOpenHelper.Callback(6) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL("CREATE TABLE app_settings (id INTEGER NOT NULL PRIMARY KEY, cityNameAr TEXT NOT NULL, calendarSplitRatio REAL NOT NULL, calendarSplitMode TEXT NOT NULL)")
                    db.execSQL("CREATE TABLE prayer_configs (prayerKey TEXT NOT NULL PRIMARY KEY, adhanSoundKey TEXT NOT NULL)")
                    db.execSQL("CREATE TABLE calendar_events (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, title TEXT NOT NULL, recurrenceType TEXT NOT NULL)")
                    db.execSQL("CREATE TABLE tasks (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, title TEXT NOT NULL, recurrenceType TEXT NOT NULL)")
                    db.execSQL("CREATE TABLE occasions (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, name TEXT NOT NULL, recurrenceType TEXT NOT NULL)")
                    db.execSQL("CREATE TABLE medications (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, name TEXT NOT NULL, alertSoundKey TEXT NOT NULL)")
                    db.execSQL("CREATE TABLE financial_obligations (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, title TEXT NOT NULL, recurrenceType TEXT NOT NULL)")
                    db.execSQL("CREATE TABLE study_items (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, title TEXT NOT NULL)")
                    db.execSQL("CREATE TABLE trip_reminders (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, tripId INTEGER NOT NULL, minutesBefore INTEGER NOT NULL)")
                    db.execSQL("CREATE TABLE dhikr_items (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, text TEXT NOT NULL)")

                    db.execSQL("INSERT INTO app_settings (id, cityNameAr, calendarSplitRatio, calendarSplitMode) VALUES (1, 'مكة المكرمة', 0.55, 'BOTH')")
                    db.execSQL("INSERT INTO prayer_configs (prayerKey, adhanSoundKey) VALUES ('FAJR', 'DEFAULT_ADHAN')")
                    db.execSQL("INSERT INTO calendar_events (title, recurrenceType) VALUES ('موعد قديم', 'DAILY')")
                    db.execSQL("INSERT INTO tasks (title, recurrenceType) VALUES ('مهمة قديمة', 'NONE')")
                    db.execSQL("INSERT INTO occasions (name, recurrenceType) VALUES ('مناسبة قديمة', 'ANNUAL')")
                    db.execSQL("INSERT INTO medications (name, alertSoundKey) VALUES ('دواء قديم', 'SOFT_BELL')")
                    db.execSQL("INSERT INTO financial_obligations (title, recurrenceType) VALUES ('فاتورة قديمة', 'NONE')")
                    db.execSQL("INSERT INTO study_items (title) VALUES ('درس قديم')")
                    db.execSQL("INSERT INTO trip_reminders (tripId, minutesBefore) VALUES (1, 1440)")
                    db.execSQL("INSERT INTO dhikr_items (text) VALUES ('سبحان الله')")
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            })
            .build()

        val helper = FrameworkSQLiteOpenHelperFactory().create(config)
        MawaqeetDatabase.MIGRATION_6_7.migrate(helper.writableDatabase)
        helper.close()

        val verify = SQLiteDatabase.openDatabase(dbFile.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
        verify.rawQuery("SELECT cityNameAr, calendarSplitRatio, calendarSplitMode FROM app_settings WHERE id = 1", null).use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("مكة المكرمة", c.getString(0))
            assertEquals(0.55, c.getDouble(1), 0.001)
            assertEquals("BOTH", c.getString(2))
        }
        verify.rawQuery("SELECT adhanSoundKey, adhanSoundUri, preReminderSoundUri, postReminderSoundUri FROM prayer_configs WHERE prayerKey = 'FAJR'", null).use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("DEFAULT_ADHAN", c.getString(0))
            assertTrue(c.isNull(1))
        }
        verify.rawQuery("SELECT title, recurrenceUnit, alertSoundKey FROM calendar_events", null).use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("موعد قديم", c.getString(0))
            assertEquals("DAY", c.getString(1))
            assertEquals("DEFAULT", c.getString(2))
        }
        verify.rawQuery("SELECT title, reminderEnabled, alertSoundKey FROM tasks", null).use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("مهمة قديمة", c.getString(0))
            assertEquals(0, c.getInt(1))
            assertEquals("DEFAULT", c.getString(2))
        }
        verify.rawQuery("SELECT title, recurrenceType, alertMode, alertSoundKey FROM study_items", null).use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("درس قديم", c.getString(0))
            assertEquals("NONE", c.getString(1))
            assertEquals("POPUP", c.getString(2))
            assertEquals("DEFAULT", c.getString(3))
        }
        verify.rawQuery("SELECT name FROM sqlite_master WHERE type='table' AND name='custom_sounds'", null).use { c ->
            assertTrue(c.moveToFirst())
        }
        verify.rawQuery("SELECT text FROM dhikr_items", null).use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("سبحان الله", c.getString(0))
        }
        verify.close()
        dbFile.delete()
    }

    @Test
    fun `bundled adhan Mohammed Alqassas exists with exact Arabic name and exact attached MP3 bytes`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val entry = BuiltInSounds.adhanSounds.firstOrNull { it.key == BuiltInSounds.KEY_ADHAN_MOHAMMED_ALQASSAS }
        assertNotNull("Expected أذان محمد القصاص entry", entry)
        assertEquals("أذان محمد القصاص", entry!!.labelAr)
        assertEquals(R.raw.adhan_mohammed_alqassas, entry.rawResId)
        assertTrue(entry.isAdhan)

        // Stream the bundled audio instead of allocating the entire MP3 and temporary
        // copies in Robolectric's shared test heap.
        val byteCount = context.resources.openRawResource(R.raw.adhan_mohammed_alqassas).use { input ->
            val buffer = ByteArray(8 * 1024)
            var total = 0L
            while (true) {
                val count = input.read(buffer)
                if (count == -1) break
                total += count
            }
            total
        }
        assertEquals(3_703_114L, byteCount)

        val (resolvedUri, usedFallback) = BuiltInSounds.resolveAudioUri(
            context = context,
            soundKey = BuiltInSounds.KEY_ADHAN_MOHAMMED_ALQASSAS,
            customUri = null,
            isAdhan = true
        )
        assertNotNull(resolvedUri)
        assertEquals(false, usedFallback)
        assertTrue(resolvedUri.toString().contains("android.resource://"))
    }

    @Test
    fun `unavailable custom URI falls back gracefully and SILENT stops playback`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val (_, usedFallback) = BuiltInSounds.resolveAudioUri(
            context = context,
            soundKey = BuiltInSounds.KEY_CUSTOM,
            customUri = "content://com.nonexistent.provider/deleted_audio.mp3",
            isAdhan = false
        )
        assertTrue("Expected graceful fallback for inaccessible URI", usedFallback)

        val player = AudioPreviewPlayer(context)
        val silentRes = player.playPreview(BuiltInSounds.KEY_SILENT, 0.8f)
        assertEquals(PlaybackStatus.SILENT, silentRes.status)
        assertNull(silentRes.resolvedUri)
        player.stop()
    }

    @Test
    fun `custom_sounds persists across database reopen and removing row preserves scope independence`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "test_custom_sounds_persist.db"
        context.getDatabasePath(dbName).delete()

        val db1 = Room.databaseBuilder(context, MawaqeetDatabase::class.java, dbName).allowMainThreadQueries().build()
        val idAdhan = db1.customSoundDao().upsert(CustomSoundEntity(displayName = "أذان مخصص", uriString = "content://audio/1", scope = "ADHAN"))
        db1.customSoundDao().upsert(CustomSoundEntity(displayName = "نغمة تنبيه", uriString = "content://audio/2", scope = "ALERT"))
        db1.close()

        val db2 = Room.databaseBuilder(context, MawaqeetDatabase::class.java, dbName).allowMainThreadQueries().build()
        val all = db2.customSoundDao().getAllOnce()
        assertEquals(2, all.size)
        assertEquals(1, all.count { it.scope == "ADHAN" })
        assertEquals(1, all.count { it.scope == "ALERT" })

        val toRemove = all.first { it.id == idAdhan }
        db2.customSoundDao().delete(toRemove)
        val after = db2.customSoundDao().getAllOnce()
        assertEquals(1, after.size)
        assertEquals("ALERT", after.first().scope)
        db2.close()
        context.getDatabasePath(dbName).delete()
    }

    @Test
    fun `three-scope recurring edit and delete preserve history and series integrity`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, MawaqeetDatabase::class.java).allowMainThreadQueries().build()
        val repo = MawaqeetRepository(db)
        val tz = "Asia/Riyadh"
        val zone = ZoneId.of(tz)

        val day1Start = ZonedDateTime.of(LocalDate.of(2026, 9, 1), LocalTime.of(8, 0), zone).toInstant().toEpochMilli()
        val master = CalendarEventEntity(
            title = "قراءة يومية",
            startEpochMillis = day1Start,
            endEpochMillis = day1Start + 3_600_000L,
            isTimeBlock = true,
            recurrenceType = "DAILY",
            recurrenceSeriesId = "series-read",
            recurrenceStartDateIso = "2026-09-01"
        )
        repo.upsertEvent(master)

        val rangeStart = ZonedDateTime.of(LocalDate.of(2026, 9, 1), LocalTime.MIDNIGHT, zone).toInstant().toEpochMilli()
        val rangeEnd = ZonedDateTime.of(LocalDate.of(2026, 9, 5), LocalTime.of(23, 59), zone).toInstant().toEpochMilli()

        // 1. THIS_ONLY edit on Sep 2
        val occSep2 = RecurrenceEngine.expandEventsInRange(db.calendarDao().getAllEventsOnce(), rangeStart, rangeEnd, tz)
            .first { Instant.ofEpochMilli(it.startEpochMillis).atZone(zone).toLocalDate() == LocalDate.of(2026, 9, 2) }
        repo.applyRecurringEdit(occSep2, occSep2.copy(title = "قراءة استثنائية"), RecurrenceScope.THIS_ONLY, tz)
        val afterThisOnly = RecurrenceEngine.expandEventsInRange(db.calendarDao().getAllEventsOnce(), rangeStart, rangeEnd, tz)
        assertEquals("قراءة استثنائية", afterThisOnly.first { Instant.ofEpochMilli(it.startEpochMillis).atZone(zone).toLocalDate() == LocalDate.of(2026, 9, 2) }.title)
        assertEquals("قراءة يومية", afterThisOnly.first { Instant.ofEpochMilli(it.startEpochMillis).atZone(zone).toLocalDate() == LocalDate.of(2026, 9, 1) }.title)

        // 2. THIS_AND_FUTURE edit on Sep 4
        val occSep4 = afterThisOnly.first { Instant.ofEpochMilli(it.startEpochMillis).atZone(zone).toLocalDate() == LocalDate.of(2026, 9, 4) }
        repo.applyRecurringEdit(occSep4, occSep4.copy(title = "قراءة مطوّرة"), RecurrenceScope.THIS_AND_FUTURE, tz)
        val afterFutureEdit = RecurrenceEngine.expandEventsInRange(db.calendarDao().getAllEventsOnce(), rangeStart, rangeEnd, tz)
        assertEquals("قراءة يومية", afterFutureEdit.first { Instant.ofEpochMilli(it.startEpochMillis).atZone(zone).toLocalDate() == LocalDate.of(2026, 9, 3) }.title)
        assertEquals("قراءة مطوّرة", afterFutureEdit.first { Instant.ofEpochMilli(it.startEpochMillis).atZone(zone).toLocalDate() == LocalDate.of(2026, 9, 4) }.title)
        assertEquals("قراءة مطوّرة", afterFutureEdit.first { Instant.ofEpochMilli(it.startEpochMillis).atZone(zone).toLocalDate() == LocalDate.of(2026, 9, 5) }.title)

        // 3. ENTIRE_SERIES edit on Sep 3 preserves Sep 1 start date
        val occSep3 = afterFutureEdit.first { Instant.ofEpochMilli(it.startEpochMillis).atZone(zone).toLocalDate() == LocalDate.of(2026, 9, 3) }
        repo.applyRecurringEdit(occSep3, occSep3.copy(title = "قراءة الصباح"), RecurrenceScope.ENTIRE_SERIES, tz)
        val afterSeriesEdit = RecurrenceEngine.expandEventsInRange(db.calendarDao().getAllEventsOnce(), rangeStart, rangeEnd, tz)
        assertEquals("قراءة الصباح", afterSeriesEdit.first { Instant.ofEpochMilli(it.startEpochMillis).atZone(zone).toLocalDate() == LocalDate.of(2026, 9, 1) }.title)
        assertEquals("قراءة الصباح", afterSeriesEdit.first { Instant.ofEpochMilli(it.startEpochMillis).atZone(zone).toLocalDate() == LocalDate.of(2026, 9, 3) }.title)

        // 4. THIS_AND_FUTURE delete on Sep 5 (keeps Sep 4 intact!)
        val occSep5 = afterSeriesEdit.first { Instant.ofEpochMilli(it.startEpochMillis).atZone(zone).toLocalDate() == LocalDate.of(2026, 9, 5) }
        repo.applyRecurringDelete(occSep5, RecurrenceScope.THIS_AND_FUTURE, tz)
        val afterFutureDel = RecurrenceEngine.expandEventsInRange(db.calendarDao().getAllEventsOnce(), rangeStart, rangeEnd, tz)
        assertTrue(afterFutureDel.any { Instant.ofEpochMilli(it.startEpochMillis).atZone(zone).toLocalDate() == LocalDate.of(2026, 9, 4) })
        assertTrue(afterFutureDel.none { Instant.ofEpochMilli(it.startEpochMillis).atZone(zone).toLocalDate() == LocalDate.of(2026, 9, 5) })

        // 5. ENTIRE_SERIES delete removes remaining first series
        val occSep1 = afterFutureDel.first { Instant.ofEpochMilli(it.startEpochMillis).atZone(zone).toLocalDate() == LocalDate.of(2026, 9, 1) }
        repo.applyRecurringDelete(occSep1, RecurrenceScope.ENTIRE_SERIES, tz)
        val afterAllDel = RecurrenceEngine.expandEventsInRange(db.calendarDao().getAllEventsOnce(), rangeStart, rangeEnd, tz)
        assertTrue(afterAllDel.none { Instant.ofEpochMilli(it.startEpochMillis).atZone(zone).toLocalDate() == LocalDate.of(2026, 9, 1) })
        assertTrue(afterAllDel.any { Instant.ofEpochMilli(it.startEpochMillis).atZone(zone).toLocalDate() == LocalDate.of(2026, 9, 4) })

        db.close()
    }

    @Test
    fun `ReminderScheduler checkPermissions returns honest status object`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val status = ReminderScheduler(context).checkPermissions()
        assertEquals(status.notificationsGranted && status.exactAlarmsGranted, status.fullyReady)
    }

    @Test
    fun `per-alert sound selections remain independent across prayer and calendar entities`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, MawaqeetDatabase::class.java).allowMainThreadQueries().build()

        db.settingsDao().upsertPrayerConfig(
            PrayerConfigEntity(
                prayerKey = "FAJR",
                adhanSoundKey = BuiltInSounds.KEY_ADHAN_MOHAMMED_ALQASSAS,
                preReminderSoundKey = "SOFT_BELL",
                preReminderSoundUri = "content://audio/pre_fajr",
                postReminderSoundKey = "SOFT_CHIME",
                postReminderSoundUri = "content://audio/post_fajr"
            )
        )
        db.settingsDao().upsertPrayerConfig(
            PrayerConfigEntity(prayerKey = "DHUHR", adhanSoundKey = BuiltInSounds.KEY_CUSTOM, adhanSoundUri = "content://audio/dhuhr_custom")
        )
        db.calendarDao().upsertEvent(
            CalendarEventEntity(
                title = "اجتماع", startEpochMillis = 1000L, endEpochMillis = 2000L,
                alertSoundKey = "GENTLE_PING", alertSoundUri = "content://audio/meeting"
            )
        )

        val cfgs = db.settingsDao().getAllPrayerConfigsOnce().associateBy { it.prayerKey }
        assertEquals(BuiltInSounds.KEY_ADHAN_MOHAMMED_ALQASSAS, cfgs["FAJR"]?.adhanSoundKey)
        assertEquals("content://audio/pre_fajr", cfgs["FAJR"]?.preReminderSoundUri)
        assertEquals("content://audio/post_fajr", cfgs["FAJR"]?.postReminderSoundUri)
        assertEquals("content://audio/dhuhr_custom", cfgs["DHUHR"]?.adhanSoundUri)
        assertEquals("content://audio/meeting", db.calendarDao().getAllEventsOnce().first().alertSoundUri)

        db.close()
    }
}
