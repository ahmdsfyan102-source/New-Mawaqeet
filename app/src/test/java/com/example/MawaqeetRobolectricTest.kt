package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MawaqeetRobolectricTest {
    private lateinit var db: MawaqeetDatabase
    private lateinit var repo: MawaqeetRepository

    @Before
    fun setup() {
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
    fun `app name matches mawaqeet`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("مواقيت", context.getString(R.string.app_name))
    }

    @Test
    fun `onboarding persistence survives re-reads and defaults incomplete`() = runTest {
        repo.ensureInitialized()
        assertFalse(repo.getSettingsOnce().onboardingCompleted)
        repo.updateSettings { it.copy(cityNameAr = "مكة المكرمة", locationSelected = true, onboardingCompleted = true) }
        val reloaded = repo.getSettingsOnce()
        assertTrue(reloaded.onboardingCompleted)
        assertEquals("مكة المكرمة", reloaded.cityNameAr)
    }

    @Test
    fun `tasbeeh increments and rolls over completed rounds automatically`() = runTest {
        val id = repo.upsertTasbeeh(TasbeehEntity(name = "تست", dhikrText = "سبحان الله", currentCount = 2, targetCount = 3, completedRounds = 0))
        repo.incrementTasbeeh(id, +1)
        val after = db.tasbeehDao().getById(id)!!
        assertEquals(0, after.currentCount)
        assertEquals(1, after.completedRounds)
    }

    @Test
    fun `financial partial payments update balance and settle when zero`() = runTest {
        val id = repo.saveObligationWithInstallments(
            FinancialObligationEntity(
                title = "إيجار", totalAmount = 1000.0, paidAmount = 0.0, dueDateEpochMillis = System.currentTimeMillis()
            ),
            emptyList()
        )
        repo.recordPartialPayment(id, 400.0, "تحويل", "")
        var ob = db.lifeModulesDao().getObligationOnce(id)!!
        assertEquals(400.0, ob.paidAmount, 0.01)
        assertFalse(ob.isSettled)

        repo.recordPartialPayment(id, 600.0, "تحويل", "")
        ob = db.lifeModulesDao().getObligationOnce(id)!!
        assertEquals(1000.0, ob.paidAmount, 0.01)
        assertTrue(ob.isSettled)
    }

    @Test
    fun `sunnah rawatib reaching twelve rakahs marks day completed once`() = runTest {
        repo.ensureInitialized()
        val tz = "Asia/Riyadh"
        repo.tapSunnahCell("FAJR_BEFORE", tz)    // 2
        repo.tapSunnahCell("DHUHR_BEFORE", tz)   // 4
        repo.tapSunnahCell("DHUHR_BEFORE", tz)   // 6
        repo.tapSunnahCell("DHUHR_AFTER", tz)    // 8
        repo.tapSunnahCell("MAGHRIB_AFTER", tz)  // 10
        repo.tapSunnahCell("ISHA_AFTER", tz)     // 12

        val p = db.settingsDao().getSunnahProgressOnce()!!
        assertEquals(12, p.dailyTotal)
        assertEquals(1, p.totalCompletedDays)
        assertEquals(1, p.consecutiveCompletedDays)
    }

    @Test
    fun `local crypto hashes verifies and encrypts note and backup payloads`() {
        val salt = com.example.platform.LocalCrypto.generateSaltBase64()
        val hash = com.example.platform.LocalCrypto.hashPassword("123456", salt)
        assertTrue(com.example.platform.LocalCrypto.verifyPassword("123456", salt, hash))
        assertFalse(com.example.platform.LocalCrypto.verifyPassword("654321", salt, hash))

        val secretNote = "ملاحظة سرية جداً — اختبار"
        val cipher = com.example.platform.LocalCrypto.encryptText(secretNote, "Pass#99", salt)
        assertNotEquals(secretNote, cipher)
        assertEquals(secretNote, com.example.platform.LocalCrypto.decryptText(cipher, "Pass#99", salt))
        assertNull(com.example.platform.LocalCrypto.decryptText(cipher, "WrongPass", salt))

        val rawBackup = "{\"tables\":{\"notes\":[]}}".toByteArray(Charsets.UTF_8)
        val encBackup = com.example.platform.LocalCrypto.encryptBytes(rawBackup, "BkPass#1")
        assertTrue(com.example.platform.LocalCrypto.isEncryptedBackup(encBackup))
        assertArrayEquals(rawBackup, com.example.platform.LocalCrypto.decryptBytes(encBackup, "BkPass#1"))
        assertNull(com.example.platform.LocalCrypto.decryptBytes(encBackup, "Wrong"))
    }

    @Test
    fun `geonames room search supports non-capitals arabic aliases and nearest lookup`() = runTest {
        val ext = MawaqeetExtendedRepository(db)
        db.geoPlaceDao().insertAllIgnore(
            listOf(
                GeoPlaceEntity(101, "Jeddah", "Jeddah", "Saudi Arabia", "SA", "Makkah", "", 21.4858, 39.1925, "P", "PPLA", 4697000, "Asia/Riyadh", "جدة"),
                GeoPlaceEntity(102, "Buraidah", "Buraidah", "Saudi Arabia", "SA", "Al-Qassim", "", 26.3260, 43.9750, "P", "PPLA", 614093, "Asia/Riyadh", "بريدة"),
                GeoPlaceEntity(103, "Tanta", "Tanta", "Egypt", "EG", "Gharbia", "", 30.7865, 31.0004, "P", "PPLA", 500000, "Africa/Cairo", "طنطا")
            )
        )
        assertEquals(3, ext.geoPlaceCount())
        assertEquals(3, ext.geoNonCapitalCount())
        val byArabic = ext.searchGeoPlaces("بريدة")
        assertTrue(byArabic.any { it.asciiName == "Buraidah" })
        val nearest = ext.findNearestGeoPlace(21.5, 39.2)
        assertEquals("Jeddah", nearest?.asciiName)
    }

    @Test
    fun `study subject deletion honors linked-items retention vs deletion`() = runTest {
        val ext = MawaqeetExtendedRepository(db)
        val subId = ext.upsertSubject(StudySubjectEntity(name = "الفقه"))
        val now = System.currentTimeMillis()
        val itemId = ext.upsertStudyItemWithCalendar(
            StudyItemEntity(itemType = "EXAM", title = "اختبار الفقه", startEpochMillis = now, endEpochMillis = now + 3_600_000L),
            listOf(subId)
        )
        assertEquals(1, db.studyDao().getItemsOnce().size)
        assertEquals(1, db.calendarDao().getAllEventsOnce().size)

        // Delete subject keeping linked items
        ext.deleteSubject(StudySubjectEntity(id = subId, name = "الفقه"), deleteLinkedItems = false)
        assertEquals(1, db.studyDao().getItemsOnce().size)

        // Re-link and delete WITH linked items -> removes both study item & calendar event
        val sub2 = ext.upsertSubject(StudySubjectEntity(name = "التوحيد"))
        db.studyDao().insertCrossRefs(listOf(StudySubjectCrossRef(itemId, sub2)))
        ext.deleteSubject(StudySubjectEntity(id = sub2, name = "التوحيد"), deleteLinkedItems = true)
        assertEquals(0, db.studyDao().getItemsOnce().size)
        assertEquals(0, db.calendarDao().getAllEventsOnce().size)
    }

    @Test
    fun `tasks three-option parent deletion promotes detaches or removes descendants`() = runTest {
        val ext = MawaqeetExtendedRepository(db)
        // PROMOTE test
        val grandId = repo.upsertTask(TaskEntity(title = "Grand"))
        val parentId = repo.upsertTask(TaskEntity(title = "Parent", parentTaskId = grandId))
        val childId = repo.upsertTask(TaskEntity(title = "Child", parentTaskId = parentId))
        ext.deleteParentTask(db.tasksExtendedDao().getTaskByIdOnce(parentId)!!, "PROMOTE", softTrash = true)
        assertEquals(grandId, db.tasksExtendedDao().getTaskByIdOnce(childId)?.parentTaskId)

        // INDEPENDENT test
        val p2 = repo.upsertTask(TaskEntity(title = "P2"))
        val c2 = repo.upsertTask(TaskEntity(title = "C2", parentTaskId = p2))
        ext.deleteParentTask(db.tasksExtendedDao().getTaskByIdOnce(p2)!!, "INDEPENDENT", softTrash = true)
        assertNull(db.tasksExtendedDao().getTaskByIdOnce(c2)?.parentTaskId)

        // DELETE_ALL test
        val p3 = repo.upsertTask(TaskEntity(title = "P3"))
        val c3 = repo.upsertTask(TaskEntity(title = "C3", parentTaskId = p3))
        ext.deleteParentTask(db.tasksExtendedDao().getTaskByIdOnce(p3)!!, "DELETE_ALL", softTrash = true)
        assertNotNull(db.tasksExtendedDao().getTaskByIdOnce(c3)?.trashDeletedAtMillis)
    }

    @Test
    fun `sakinah daily limits reset cleanly on new day rollover`() = runTest {
        val ext = MawaqeetExtendedRepository(db)
        ext.upsertDailyLimit(
            SakinahDailyLimitEntity(
                targetKey = "GENERAL_PHONE",
                displayLabel = "عام",
                limitMinutes = 60,
                usedMinutesToday = 55,
                isLockedToday = true,
                lastResetDateIso = "2020-01-01"
            )
        )
        ext.runDailyMaintenance("Asia/Riyadh")
        val after = db.sakinahDao().observeDailyLimits().first().first()
        assertEquals(0, after.usedMinutesToday)
        assertFalse(after.isLockedToday)
    }
}
