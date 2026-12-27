package com.example.domain.adhkar

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.MawaqeetDatabase
import com.example.data.local.MawaqeetRepository
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AdhkarComprehensiveTest {

    private lateinit var db: MawaqeetDatabase
    private lateinit var repo: MawaqeetRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, MawaqeetDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repo = MawaqeetRepository(db)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `catalog has exact section counts, unique stable keys, sequential numbers, and verbatim long texts`() {
        assertEquals(25, DefaultAdhkarCatalog.morningItems.size)
        assertEquals(22, DefaultAdhkarCatalog.eveningItems.size)
        assertEquals(14, DefaultAdhkarCatalog.sleepItems.size)
        assertEquals(4, DefaultAdhkarCatalog.wakeupItems.size)
        assertEquals(11, DefaultAdhkarCatalog.afterPrayerItems.size)
        assertEquals(4, DefaultAdhkarCatalog.travelItems.size)
        assertEquals(1, DefaultAdhkarCatalog.mosqueGoingItems.size)
        assertEquals(3, DefaultAdhkarCatalog.mosqueEnteringItems.size)
        assertEquals(1, DefaultAdhkarCatalog.mosqueLeavingItems.size)

        // Total 85 items across 7 main sections (with Mosque split into 3 independent subsections)
        val all = DefaultAdhkarCatalog.allDefaultItems()
        assertEquals(85, all.size)

        // Every stableKey is globally unique
        assertEquals(all.size, all.map { it.stableKey }.toSet().size)

        // Sequential originalNumber 1..N per category
        all.groupBy { it.categoryKey }.forEach { (cat, items) ->
            assertEquals("Expected sequential numbering for $cat", (1..items.size).toList(), items.map { it.originalNumber })
        }

        // Exact Morning repeat counts
        val expectedMorningCounts = listOf(1, 3, 3, 3, 1, 1, 1, 4, 1, 3, 7, 1, 1, 3, 3, 3, 1, 1, 100, 10, 100, 3, 1, 100, 10)
        assertEquals(expectedMorningCounts, DefaultAdhkarCatalog.morningItems.map { it.targetCount })
        assertTrue(DefaultAdhkarCatalog.morningItems.all { it.hasRepeatCount })

        // Exact Evening repeat counts
        val expectedEveningCounts = listOf(1, 3, 3, 3, 1, 1, 1, 4, 1, 3, 7, 1, 1, 3, 3, 3, 1, 1, 100, 10, 3, 10)
        assertEquals(expectedEveningCounts, DefaultAdhkarCatalog.eveningItems.map { it.targetCount })
        assertTrue(DefaultAdhkarCatalog.eveningItems.all { it.hasRepeatCount })

        // Sections without explicit counts MUST NOT have invented repeat counts
        val uncountedSections = DefaultAdhkarCatalog.sleepItems +
            DefaultAdhkarCatalog.wakeupItems +
            DefaultAdhkarCatalog.afterPrayerItems +
            DefaultAdhkarCatalog.travelItems +
            DefaultAdhkarCatalog.mosqueGoingItems +
            DefaultAdhkarCatalog.mosqueEnteringItems +
            DefaultAdhkarCatalog.mosqueLeavingItems
        assertTrue(uncountedSections.all { !it.hasRepeatCount })

        // Mosque instructions are separate non-numbered metadata
        assertEquals("يبدأ برجله اليمنى.", DefaultAdhkarCatalog.instructionForCategory(DefaultAdhkarCatalog.KEY_MOSQUE_ENTERING))
        assertEquals("يبدأ برجله اليسرى.", DefaultAdhkarCatalog.instructionForCategory(DefaultAdhkarCatalog.KEY_MOSQUE_LEAVING))
        assertTrue(DefaultAdhkarCatalog.mosqueEnteringItems.none { it.text.contains("يبدأ برجله") })
        assertTrue(DefaultAdhkarCatalog.mosqueLeavingItems.none { it.text.contains("يبدأ برجله") })

        // Verify Surah As-Sajdah (#12) complete (30 ayahs)
        val sajdah = DefaultAdhkarCatalog.sleepItems[11]
        assertEquals(12, sajdah.originalNumber)
        assertEquals("سورة السجدة.", sajdah.sectionTitleLabel)
        for (ayah in 1..30) {
            assertTrue("Missing ayah ($ayah) in Surah As-Sajdah", sajdah.text.contains("($ayah)"))
        }

        // Verify Surah Al-Mulk (#13) complete (30 ayahs)
        val mulk = DefaultAdhkarCatalog.sleepItems[12]
        assertEquals(13, mulk.originalNumber)
        assertEquals("سورة الملك.", mulk.sectionTitleLabel)
        for (ayah in 1..30) {
            assertTrue("Missing ayah ($ayah) in Surah Al-Mulk", mulk.text.contains("($ayah)"))
        }

        // Verify Wakeup #4 full Aal-Imran passage
        val wakeup4 = DefaultAdhkarCatalog.wakeupItems[3]
        assertTrue(wakeup4.text.contains("إِنَّ فِي خَلْقِ السَّمَوَاتِ وَالأَرْضِ"))
        assertTrue(wakeup4.text.contains("لَعَلَّكُمْ تُفْلِحُونَ"))
    }

    @Test
    fun `counters work for 1, 3, 7, 10, 100 and uncounted items with auto completion and section reset`() = runTest {
        repo.ensureInitialized()

        suspend fun verifyCounted(number: Int, expectedTarget: Int) {
            val item = repo.getDhikrsByCategoryOnce(DefaultAdhkarCatalog.KEY_MORNING)
                .first { it.originalNumber == number }
            assertEquals(expectedTarget, item.targetCount)
            assertFalse(item.isCompleted)

            repeat(expectedTarget) {
                repo.advanceDhikr(item)
            }
            val done = repo.getDhikrsByCategoryOnce(DefaultAdhkarCatalog.KEY_MORNING)
                .first { it.originalNumber == number }
            assertTrue("Expected #$number to be completed", done.isCompleted)
            assertEquals(expectedTarget, done.completedCount)
            assertEquals(0, done.remainingCount)

            // Extra tap guard does not overflow
            repo.advanceDhikr(done)
            val afterExtra = repo.getDhikrsByCategoryOnce(DefaultAdhkarCatalog.KEY_MORNING)
                .first { it.originalNumber == number }
            assertEquals(expectedTarget, afterExtra.completedCount)
            assertTrue(afterExtra.isCompleted)
        }

        verifyCounted(1, 1)
        verifyCounted(2, 3)
        verifyCounted(11, 7)
        verifyCounted(20, 10)
        verifyCounted(19, 100)

        // Uncounted item marks complete on a single confirmation
        val sleepFirst = repo.getDhikrsByCategoryOnce(DefaultAdhkarCatalog.KEY_SLEEP).first()
        assertFalse(sleepFirst.hasRepeatCount)
        repo.advanceDhikr(sleepFirst)
        val sleepAfter = repo.getDhikrsByCategoryOnce(DefaultAdhkarCatalog.KEY_SLEEP).first()
        assertTrue(sleepAfter.isCompleted)
        assertEquals(0, sleepAfter.remainingCount)

        // Complete all travel items -> active queue becomes empty (triggers completion card)
        val travel = repo.getDhikrsByCategoryOnce(DefaultAdhkarCatalog.KEY_TRAVEL)
        travel.forEach { repo.advanceDhikr(it) }
        assertTrue(repo.getDhikrsByCategoryOnce(DefaultAdhkarCatalog.KEY_TRAVEL).none { !it.isCompleted })

        // Reset Travel -> all restored to incomplete
        repo.resetDhikrCategory(DefaultAdhkarCatalog.KEY_TRAVEL)
        assertEquals(4, repo.getDhikrsByCategoryOnce(DefaultAdhkarCatalog.KEY_TRAVEL).count { !it.isCompleted })
    }

    @Test
    fun `sections and Mosque subsections are strictly independent`() = runTest {
        repo.ensureInitialized()

        val morning1 = repo.getDhikrsByCategoryOnce(DefaultAdhkarCatalog.KEY_MORNING).first()
        val evening1 = repo.getDhikrsByCategoryOnce(DefaultAdhkarCatalog.KEY_EVENING).first()
        val travel1 = repo.getDhikrsByCategoryOnce(DefaultAdhkarCatalog.KEY_TRAVEL).first()
        val sleep1 = repo.getDhikrsByCategoryOnce(DefaultAdhkarCatalog.KEY_SLEEP).first()

        // Complete & modify Morning #1; Evening #1 must remain untouched
        repo.advanceDhikr(morning1)
        repo.editDhikrItem(morning1.id, "نص معدل للصباح فقط", true, 2, "ملاحظة")

        val eveningCheck = repo.getDhikrsByCategoryOnce(DefaultAdhkarCatalog.KEY_EVENING).first()
        assertFalse(eveningCheck.isCompleted)
        assertFalse(eveningCheck.isModifiedByUser)
        assertEquals(evening1.text, eveningCheck.text)

        // Reset Morning; Evening progress stays intact
        repo.advanceDhikr(evening1)
        repo.resetDhikrCategory(DefaultAdhkarCatalog.KEY_MORNING)
        assertFalse(repo.getDhikrsByCategoryOnce(DefaultAdhkarCatalog.KEY_MORNING).first().isCompleted)
        assertTrue(repo.getDhikrsByCategoryOnce(DefaultAdhkarCatalog.KEY_EVENING).first().isCompleted)

        // Delete Travel #1; Sleep #1 untouched
        repo.deleteDhikr(travel1)
        assertEquals(3, repo.getDhikrsByCategoryOnce(DefaultAdhkarCatalog.KEY_TRAVEL).size)
        assertEquals(14, repo.getDhikrsByCategoryOnce(DefaultAdhkarCatalog.KEY_SLEEP).size)
        assertEquals(sleep1.text, repo.getDhikrsByCategoryOnce(DefaultAdhkarCatalog.KEY_SLEEP).first().text)

        // Mosque subsections independence
        val going = repo.getDhikrsByCategoryOnce(DefaultAdhkarCatalog.KEY_MOSQUE_GOING).first()
        repo.advanceDhikr(going)
        repo.addUserDhikr(DefaultAdhkarCatalog.KEY_MOSQUE_ENTERING, "ذكر مضاف للدخول", false, 1)
        assertTrue(repo.getDhikrsByCategoryOnce(DefaultAdhkarCatalog.KEY_MOSQUE_GOING).first().isCompleted)
        assertEquals(4, repo.getDhikrsByCategoryOnce(DefaultAdhkarCatalog.KEY_MOSQUE_ENTERING).size)
        assertEquals(1, repo.getDhikrsByCategoryOnce(DefaultAdhkarCatalog.KEY_MOSQUE_LEAVING).size)
    }

    @Test
    fun `CRUD, reorder, and repeated re-seeding preserve edits, additions, and tombstoned deletions without duplicates`() = runTest {
        repo.ensureInitialized()

        // 1. Add user dhikr (uncounted)
        repo.addUserDhikr(DefaultAdhkarCatalog.KEY_TRAVEL, "دعاء سفر مضاف", false, 1, "شخصي")
        var travel = repo.getDhikrsByCategoryOnce(DefaultAdhkarCatalog.KEY_TRAVEL)
        assertEquals(5, travel.size)
        val added = travel.first { it.isUserAdded }
        assertEquals(5, added.originalNumber)
        assertFalse(added.hasRepeatCount)

        // 2. Edit a default dhikr
        val defaultItem = travel.first { it.originalNumber == 1 }
        repo.editDhikrItem(defaultItem.id, "تكبير مخصص", true, 3, "")

        // 3. Delete a default dhikr (tombstone)
        val deletedDefault = travel.first { it.originalNumber == 2 }
        repo.deleteDhikr(deletedDefault)

        // 4. Reorder remaining items
        val movedItem = travel.first { it.originalNumber == 3 }
        repo.moveDhikr(DefaultAdhkarCatalog.KEY_TRAVEL, movedItem.id, moveUp = true)

        // 5. Re-run seeding multiple times (simulating app restarts / updates)
        repo.seedDefaultAdhkarIfMissing()
        repo.seedDefaultAdhkarIfMissing()
        repo.ensureInitialized()

        // Verify NO duplicates, edits preserved, deleted default stays gone, user item intact
        assertEquals(25, repo.getDhikrsByCategoryOnce(DefaultAdhkarCatalog.KEY_MORNING).size)
        assertEquals(22, repo.getDhikrsByCategoryOnce(DefaultAdhkarCatalog.KEY_EVENING).size)
        assertEquals(14, repo.getDhikrsByCategoryOnce(DefaultAdhkarCatalog.KEY_SLEEP).size)
        travel = repo.getDhikrsByCategoryOnce(DefaultAdhkarCatalog.KEY_TRAVEL)
        assertEquals(4, travel.size) // 4 original - 1 tombstoned + 1 user-added = 4
        val editedCheck = travel.firstOrNull { it.id == defaultItem.id }
        assertNotNull(editedCheck)
        assertEquals("تكبير مخصص", editedCheck!!.text)
        assertTrue(editedCheck.isModifiedByUser)
        assertTrue(travel.none { it.stableKey == deletedDefault.stableKey })
        assertTrue(travel.any { it.isUserAdded && it.text == "دعاء سفر مضاف" })

        // Reset section preserves edits and additions
        repo.resetDhikrCategory(DefaultAdhkarCatalog.KEY_TRAVEL)
        val afterReset = repo.getDhikrsByCategoryOnce(DefaultAdhkarCatalog.KEY_TRAVEL)
        assertEquals(4, afterReset.size)
        assertEquals("تكبير مخصص", afterReset.first { it.id == defaultItem.id }.text)
        assertEquals(3, afterReset.first { it.id == defaultItem.id }.targetCount)
        assertEquals(3, afterReset.first { it.id == defaultItem.id }.remainingCount)
    }

    @Test
    fun `MIGRATION_5_6 preserves existing WADHKURU rows and adds new columns cleanly`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbFile = context.getDatabasePath("test_migration_5_6.db")
        if (dbFile.exists()) dbFile.delete()

        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(dbFile.name)
            .callback(object : SupportSQLiteOpenHelper.Callback(5) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        """CREATE TABLE dhikr_items (
                            id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                            categoryKey TEXT NOT NULL,
                            text TEXT NOT NULL,
                            source TEXT NOT NULL,
                            reference TEXT NOT NULL,
                            targetCount INTEGER NOT NULL,
                            remainingCount INTEGER NOT NULL,
                            isEnabled INTEGER NOT NULL,
                            sortOrder INTEGER NOT NULL,
                            isUserAdded INTEGER NOT NULL
                        )"""
                    )
                    db.execSQL(
                        "INSERT INTO dhikr_items (categoryKey, text, source, reference, targetCount, remainingCount, isEnabled, sortOrder, isUserAdded) VALUES ('WADHKURU', 'سبحان الله', '', '', 1, 1, 1, 0, 0)"
                    )
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            })
            .build()

        val helper = FrameworkSQLiteOpenHelperFactory().create(config)
        MawaqeetDatabase.MIGRATION_5_6.migrate(helper.writableDatabase)
        helper.close()

        val verify = SQLiteDatabase.openDatabase(dbFile.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
        verify.rawQuery(
            "SELECT categoryKey, text, stableKey, originalNumber, hasRepeatCount, completedCount, isCompleted, isModifiedByUser, isDeleted FROM dhikr_items",
            null
        ).use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("WADHKURU", c.getString(0))
            assertEquals("سبحان الله", c.getString(1))
            assertEquals("", c.getString(2))
            assertEquals(0, c.getInt(3))
            assertEquals(1, c.getInt(4))
            assertEquals(0, c.getInt(5))
            assertEquals(0, c.getInt(6))
            assertEquals(0, c.getInt(7))
            assertEquals(0, c.getInt(8))
        }
        verify.close()
        dbFile.delete()
    }
}
