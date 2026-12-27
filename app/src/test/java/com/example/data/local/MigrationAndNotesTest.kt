package com.example.data.local

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.domain.home.CarouselCategory
import com.example.domain.home.UpcomingCarouselBuilder
import com.example.domain.prayer.PrayerCalculator
import com.example.ui.screens.notes.NoteListHelper
import com.example.ui.screens.notes.NoteRichImageMeta
import com.example.ui.screens.notes.NoteRichMetadata
import com.example.ui.theme.CornerTokens
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.ZoneId
import java.time.ZonedDateTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MigrationAndNotesTest {

    @Test
    fun `MIGRATION_4_5 preserves existing app_settings and ballighoo_items rows while adding defaults`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbFile = context.getDatabasePath("test_migration_4_5.db")
        if (dbFile.exists()) dbFile.delete()

        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(dbFile.name)
            .callback(object : SupportSQLiteOpenHelper.Callback(4) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL("CREATE TABLE app_settings (id INTEGER NOT NULL PRIMARY KEY, cityNameAr TEXT NOT NULL, isDarkMode INTEGER NOT NULL)")
                    db.execSQL("CREATE TABLE ballighoo_items (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, text TEXT NOT NULL, sourceLabel TEXT NOT NULL)")
                    db.execSQL("INSERT INTO app_settings (id, cityNameAr, isDarkMode) VALUES (1, 'المدينة المنورة', 1)")
                    db.execSQL("INSERT INTO ballighoo_items (text, sourceLabel) VALUES ('نص محفوظ', 'مصدر')")
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            })
            .build()

        val helper = FrameworkSQLiteOpenHelperFactory().create(config)
        val supportDb = helper.writableDatabase
        MawaqeetDatabase.MIGRATION_4_5.migrate(supportDb)
        helper.close()

        val verify = SQLiteDatabase.openDatabase(dbFile.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
        verify.rawQuery(
            "SELECT cityNameAr, isDarkMode, cornerRadiusDp, appBgMode, persistentPrayerNotifEnabled, alarmShakeToDismissEnabled, homeCarouselEnabled, calendarSplitRatio, calendarSplitMode, dhikrCardStepIndex FROM app_settings WHERE id = 1",
            null
        ).use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("المدينة المنورة", c.getString(0))
            assertEquals(1, c.getInt(1))
            assertEquals(18.0, c.getDouble(2), 0.001)
            assertEquals("DEFAULT", c.getString(3))
            assertEquals(1, c.getInt(4))
            assertEquals(0, c.getInt(5))
            assertEquals(1, c.getInt(6))
            assertEquals(0.48, c.getDouble(7), 0.001)
            assertEquals("BOTH", c.getString(8))
            assertEquals(0, c.getInt(9))
        }

        // Verify ballighoo_items table and rows were preserved intact
        verify.rawQuery("SELECT COUNT(*) FROM ballighoo_items", null).use { c ->
            assertTrue(c.moveToFirst())
            assertEquals(1, c.getInt(0))
        }
        verify.close()
        dbFile.delete()
    }

    @Test
    fun `NoteRichMetadata round trips formatting and inline image metadata cleanly`() {
        val original = NoteRichMetadata(
            isBold = true,
            isItalic = true,
            isUnderline = true,
            isStrike = false,
            fontSizeSp = 20f,
            fontKey = "AMIRI",
            textColorHex = "FF3C1810",
            highlightHex = "FFF2E4C8",
            alignment = "CENTER",
            heading = "H2",
            paragraphSpacingSp = 10f,
            images = listOf(
                NoteRichImageMeta(attachmentId = 7L, localPath = "/files/b.jpg", widthPercent = 0.7f, rotationDegrees = 90, cropToFill = true, orderIndex = 1),
                NoteRichImageMeta(attachmentId = 3L, localPath = "/files/a.jpg", widthPercent = 1.0f, rotationDegrees = 0, cropToFill = false, orderIndex = 0)
            )
        )
        val parsed = NoteRichMetadata.fromJson(original.toJson())
        assertEquals(original.isBold, parsed.isBold)
        assertEquals(original.isItalic, parsed.isItalic)
        assertEquals(original.isUnderline, parsed.isUnderline)
        assertEquals(original.fontSizeSp, parsed.fontSizeSp, 0.01f)
        assertEquals(original.fontKey, parsed.fontKey)
        assertEquals(original.alignment, parsed.alignment)
        assertEquals(original.heading, parsed.heading)
        assertEquals(2, parsed.images.size)
        assertEquals("/files/a.jpg", parsed.images[0].localPath)
        assertEquals(90, parsed.images[1].rotationDegrees)
        assertEquals(true, parsed.images[1].cropToFill)
    }

    @Test
    fun `NoteListHelper inserts bullet numbered and checklist markers cleanly`() {
        assertEquals("• ", NoteListHelper.appendListItem("", "BULLET"))
        assertEquals("سطر\n• ", NoteListHelper.appendListItem("سطر", "BULLET"))
        assertEquals("1. أول\n2. ", NoteListHelper.appendListItem("1. أول", "NUMBERED"))
        assertEquals("سطر\n☐ ", NoteListHelper.appendListItem("سطر", "CHECKLIST"))
    }

    @Test
    fun `hot path calculation and carousel assembly remain fast on JVM`() {
        val now = ZonedDateTime.of(2026, 5, 10, 12, 0, 0, 0, ZoneId.of("Asia/Riyadh")).toInstant().toEpochMilli()
        val tasks = (1..40).map {
            TaskEntity(id = it.toLong(), title = "مهمة $it", dueEpochMillis = now + it * 3_600_000L)
        }
        val startNs = System.nanoTime()
        repeat(50) {
            PrayerCalculator.calculateDay(now, 21.4225, 39.8262, "Asia/Riyadh", "UMM_AL_QURA", "SHAFI", "MIDDLE_OF_THE_NIGHT", emptyList())
            UpcomingCarouselBuilder.build(now, "Asia/Riyadh", CarouselCategory.defaultCsv, 6, tasks, emptyList(), emptyList(), emptyList(), emptyList(), emptyList())
            CornerTokens.fromBase(18f)
        }
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
        println("JVM_HOT_PATH_50_ITERS_MS=$elapsedMs")
        assertTrue("Expected 50 hot-path iterations < 5000ms, took ${elapsedMs}ms", elapsedMs < 5_000L)
    }
}
