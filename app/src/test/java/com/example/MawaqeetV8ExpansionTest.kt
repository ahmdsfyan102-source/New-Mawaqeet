package com.example

import android.content.Context
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.*
import com.example.ui.screens.notes.NoteSecurity
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MawaqeetV8ExpansionTest {

    @Test
    fun `NoteSecurity AES-256-GCM encrypts full payload clears plaintext and restores identically`() {
        val original = NoteEntity(
            id = 42L,
            title = "ملاحظة سرية",
            content = "هذا محتوى خاص جداً",
            noteType = "CHECKLIST",
            checklistJson = "0|شراء كتاب\n1|مراجعة الملاحظة",
            tableJson = "عمود1|عمود2\nقيمة1|قيمة2",
            richSpansJson = "{\"isBold\":true}"
        )
        val locked = NoteSecurity.lockNote(
            note = original,
            secret = "Str0ngPass!",
            method = "PASSWORD",
            visibilityMode = "ANONYMOUS"
        )
        assertTrue(locked.isLocked)
        assertEquals("PASSWORD", locked.lockMethod)
        assertEquals("", locked.title)
        assertEquals("", locked.content)
        assertEquals("", locked.checklistJson)
        assertEquals("", locked.tableJson)
        assertEquals("", locked.richSpansJson)
        assertFalse(locked.lockedCipherText.isNullOrBlank())

        // Wrong password must fail
        assertNull(NoteSecurity.unlockNote(locked, "WrongPass"))

        // Correct password restores every single field
        val unlocked = NoteSecurity.unlockNote(locked, "Str0ngPass!")
        assertNotNull(unlocked)
        assertEquals(original.title, unlocked!!.title)
        assertEquals(original.content, unlocked.content)
        assertEquals(original.noteType, unlocked.noteType)
        assertEquals(original.checklistJson, unlocked.checklistJson)
        assertEquals(original.tableJson, unlocked.tableJson)
        assertEquals(original.richSpansJson, unlocked.richSpansJson)

        val removed = NoteSecurity.removeLock(unlocked)
        assertFalse(removed.isLocked)
        assertEquals("NONE", removed.lockMethod)
        assertNull(removed.lockedCipherText)
        assertNull(removed.passwordSalt)
        assertNull(removed.passwordHash)
    }

    @Test
    fun `MIGRATION_7_8 preserves existing data seeds prayer notifications migrates meds and normalizes views`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbFile = context.getDatabasePath("test_migration_7_8.db")
        if (dbFile.exists()) dbFile.delete()

        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(dbFile.name)
            .callback(object : SupportSQLiteOpenHelper.Callback(7) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        "CREATE TABLE app_settings (id INTEGER NOT NULL PRIMARY KEY, " +
                            "bottomNavCsv TEXT NOT NULL, appointmentViewStyle TEXT NOT NULL, " +
                            "tasksDefaultView TEXT NOT NULL, overlayOrderMode TEXT NOT NULL)"
                    )
                    db.execSQL(
                        "CREATE TABLE prayer_configs (prayerKey TEXT NOT NULL PRIMARY KEY, " +
                            "adhanEnabled INTEGER NOT NULL, adhanSoundKey TEXT NOT NULL, adhanSoundUri TEXT, " +
                            "adhanVolume REAL NOT NULL, preReminderEnabled INTEGER NOT NULL, preReminderMinutes INTEGER NOT NULL, " +
                            "preReminderSoundKey TEXT NOT NULL, preReminderSoundUri TEXT, " +
                            "postReminderEnabled INTEGER NOT NULL, postReminderMinutes INTEGER NOT NULL, " +
                            "postReminderSoundKey TEXT NOT NULL, postReminderSoundUri TEXT, " +
                            "alertMode TEXT NOT NULL, shakeToDismiss INTEGER NOT NULL, autoVibrate INTEGER NOT NULL)"
                    )
                    db.execSQL(
                        "CREATE TABLE medications (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                            "name TEXT NOT NULL, exactTimesCsv TEXT NOT NULL, weekdaysCsv TEXT NOT NULL, " +
                            "startDateIso TEXT NOT NULL, endDateIso TEXT, isOngoing INTEGER NOT NULL, " +
                            "alertSoundKey TEXT NOT NULL, alertSoundUri TEXT, " +
                            "alertMode TEXT NOT NULL, alertVolume REAL NOT NULL)"
                    )
                    db.execSQL("CREATE TABLE tasks (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, title TEXT NOT NULL)")
                    db.execSQL("CREATE TABLE notes (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, title TEXT NOT NULL, content TEXT NOT NULL, isLocked INTEGER NOT NULL DEFAULT 0)")
                    db.execSQL("CREATE TABLE financial_obligations (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, title TEXT NOT NULL)")
                    db.execSQL("CREATE TABLE financial_installments (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, obligationId INTEGER NOT NULL, installmentNumber INTEGER NOT NULL, amount REAL NOT NULL, dueDateEpochMillis INTEGER NOT NULL, isPaid INTEGER NOT NULL)")
                    db.execSQL("CREATE TABLE trip_reminders (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, tripId INTEGER NOT NULL, minutesBefore INTEGER NOT NULL)")

                    db.execSQL(
                        "INSERT INTO app_settings (id, bottomNavCsv, appointmentViewStyle, tasksDefaultView, overlayOrderMode) " +
                            "VALUES (1, 'home,obligatory_prayers,adhkar_hub,calendar,settings', 'CARDS', 'KANBAN', 'USER_ORDER')"
                    )
                    db.execSQL(
                        "INSERT INTO prayer_configs VALUES ('FAJR', 1, 'DEFAULT_ADHAN', NULL, 0.85, 1, 15, 'SOFT_BELL', NULL, 0, 10, 'SOFT_CHIME', NULL, 'FULLSCREEN', 0, 1)"
                    )
                    db.execSQL(
                        "INSERT INTO medications (name, exactTimesCsv, weekdaysCsv, startDateIso, endDateIso, isOngoing, alertSoundKey, alertSoundUri, alertMode, alertVolume) " +
                            "VALUES ('فيتامين د', '08:00,20:30', '', '2026-01-01', NULL, 1, 'SOFT_BELL', NULL, 'FULLSCREEN', 0.9)"
                    )
                    db.execSQL("INSERT INTO notes (title, content, isLocked) VALUES ('ملاحظة قديمة', 'نص محفوظ', 0)")
                    db.execSQL("INSERT INTO notes (title, content, isLocked) VALUES ('', '', 1)")
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            })
            .build()

        val helper = FrameworkSQLiteOpenHelperFactory().create(config)
        val db = helper.writableDatabase
        MawaqeetDatabase.MIGRATION_7_8.migrate(db)

        // Normalized settings
        db.query("SELECT bottomNavCsv, appointmentViewStyle, tasksDefaultView, overlayOrderMode FROM app_settings WHERE id = 1").use { c ->
            assertTrue(c.moveToFirst())
            assertTrue(c.getString(0).contains("prayer_hub"))
            assertFalse(c.getString(0).contains("obligatory_prayers"))
            assertEquals("TIMELINE", c.getString(1))
            assertEquals("STATISTICS", c.getString(2))
            assertEquals("APP_ORDER", c.getString(3))
        }

        // Seeded prayer_notifications (AT_TIME + BEFORE)
        db.query("SELECT triggerType, offsetMinutes FROM prayer_notifications WHERE prayerKey = 'FAJR'").use { c ->
            assertEquals(2, c.count)
        }

        // Migrated medications.exactTimesCsv -> medication_reminders
        db.query("SELECT hour24, minute FROM medication_reminders ORDER BY hour24").use { c ->
            assertEquals(2, c.count)
            c.moveToFirst()
            assertEquals(8, c.getInt(0))
            assertEquals(0, c.getInt(1))
            c.moveToNext()
            assertEquals(20, c.getInt(0))
            assertEquals(30, c.getInt(1))
        }

        // Existing note data preserved intact & locked note upgraded to PASSWORD lockMethod
        db.query("SELECT title, content, lockMethod FROM notes WHERE title = 'ملاحظة قديمة'").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("نص محفوظ", c.getString(1))
            assertEquals("NONE", c.getString(2))
        }
        db.query("SELECT lockMethod FROM notes WHERE isLocked = 1").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("PASSWORD", c.getString(0))
        }

        db.close()
        helper.close()
        dbFile.delete()
    }
}
