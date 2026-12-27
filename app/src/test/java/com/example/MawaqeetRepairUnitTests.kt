package com.example

import com.example.data.local.*
import com.example.platform.AppLockHelper
import com.example.platform.LocalBackupManager
import com.example.platform.ReminderReconciler
import com.example.platform.SakinahUsageMonitor
import com.example.ui.screens.tasks.TaskTreeHelper
import org.junit.Assert.*
import org.junit.Test
import java.time.ZonedDateTime
import java.time.ZoneId

class MawaqeetRepairUnitTests {

    @Test
    fun `arabic normalizer handles hamza ta marbuta diacritics and ranking`() {
        val normCairoA = ArabicSearchNormalizer.normalize("القاهرة")
        val normCairoB = ArabicSearchNormalizer.normalize("القاهره")
        val normCairoDiac = ArabicSearchNormalizer.normalize("الْقَاهِرَةُ")
        assertEquals(normCairoA, normCairoB)
        assertEquals(normCairoA, normCairoDiac)

        val normAlexA = ArabicSearchNormalizer.normalize("الإسكندرية")
        val normAlexB = ArabicSearchNormalizer.normalize("الاسكندريه")
        assertEquals(normAlexA, normAlexB)

        val variants = ArabicSearchNormalizer.buildQueryVariants("الرياض")
        assertTrue(variants.any { it.contains("رياض") })

        val riyadhExact = GeoPlaceEntity(
            geoNameId = 1, name = "Riyadh", asciiName = "Riyadh", alternateNames = "الرياض,ar-Riyad",
            countryIso = "SA", countryName = "Saudi Arabia", admin1 = "10", admin2 = "",
            featureClass = "P", featureCode = "PPLC", latitude = 24.7, longitude = 46.7,
            population = 7_000_000, timeZoneId = "Asia/Riyadh"
        )
        val riyadhPartial = GeoPlaceEntity(
            geoNameId = 2, name = "Al Riyadh District", asciiName = "Al Riyadh District", alternateNames = "حي الرياض",
            countryIso = "SA", countryName = "Saudi Arabia", admin1 = "10", admin2 = "",
            featureClass = "P", featureCode = "PPL", latitude = 24.7, longitude = 46.7,
            population = 50_000, timeZoneId = "Asia/Riyadh"
        )
        val qNorm = ArabicSearchNormalizer.normalize("الرياض")
        assertTrue(
            "Exact match must outrank contains match",
            ArabicSearchNormalizer.rankScore(riyadhExact, qNorm) > ArabicSearchNormalizer.rankScore(riyadhPartial, qNorm)
        )
    }

    @Test
    fun arabicIndexedSearchNormalizationUnifiesCommonSpellings() {
        assertEquals(ArabicSearchNormalizer.normalize("القاهرة"), ArabicSearchNormalizer.normalize("القاهره"))
        assertEquals(ArabicSearchNormalizer.normalize("الإسكندرية"), ArabicSearchNormalizer.normalize("الاسكندريه"))
        assertEquals(ArabicSearchNormalizer.normalize("القاهرة"), ArabicSearchNormalizer.normalize("الْقَاهِرَةُ"))
    }

    @Test
    fun arabicLocalNameIsPreferredForGeoPlaceDisplay() {
        val place = GeoPlaceEntity(
            geoNameId = 10, name = "Cairo", asciiName = "Cairo",
            countryName = "مصر", countryIso = "EG", admin1 = "Cairo Governorate", admin2 = "",
            latitude = 30.0444, longitude = 31.2357, featureClass = "P", featureCode = "PPLC",
            population = 10_000_000, timeZoneId = "Africa/Cairo",
            alternateNames = "القاهرة", arabicName = "القاهرة"
        )
        assertTrue(place.displayLabel().startsWith("القاهرة"))
        assertEquals(1000, ArabicSearchNormalizer.rankScore(place, ArabicSearchNormalizer.normalize("القاهرة")))
    }

    @Test
    fun `reminder reconciler ids never collide across domains`() {
        val ids = mutableSetOf<Int>()
        for (id in listOf(1L, 2L, 100L, 999L)) {
            assertTrue(ids.add(ReminderReconciler.eventRequestCode(id)))
            for (slot in 0 until 8) {
                assertTrue(ids.add(ReminderReconciler.occasionRequestCode(id, slot)))
            }
            for (slot in 0 until 12) {
                assertTrue(ids.add(ReminderReconciler.medicationRequestCode(id, slot)))
            }
            assertTrue(ids.add(ReminderReconciler.tripReminderRequestCode(id)))
            assertTrue(ids.add(ReminderReconciler.studyRequestCode(id)))
        }
    }

    @Test
    fun `reminder reconciler computes recurring event and multi offset occasions`() {
        val zone = ZoneId.of("Asia/Riyadh")
        val start = ZonedDateTime.of(2026, 5, 1, 10, 0, 0, 0, zone).toInstant().toEpochMilli()
        val now = ZonedDateTime.of(2026, 5, 2, 12, 0, 0, 0, zone).toInstant().toEpochMilli()

        val recurring = CalendarEventEntity(
            id = 5,
            title = "درس يومي",
            startEpochMillis = start,
            endEpochMillis = start + 3_600_000L,
            recurrenceType = "DAILY",
            recurrenceInterval = 1,
            reminderMinutesBefore = 15,
            reminderEnabled = true
        )
        val nextTrigger = ReminderReconciler.computeNextEventTrigger(recurring, now, "Asia/Riyadh")
        assertNotNull(nextTrigger)
        val expected = ZonedDateTime.of(2026, 5, 3, 9, 45, 0, 0, zone).toInstant().toEpochMilli()
        assertEquals(expected, nextTrigger)

        val occ = OccasionEntity(
            id = 3,
            name = "مناسبة عائلية",
            category = "عائلية",
            dateIso = "2026-06-10",
            timeText = "18:00",
            recurrenceType = "NONE",
            reminderOffsetsCsv = "1440,60,0"
        )
        val occTriggers = ReminderReconciler.computeNextOccasionTriggers(occ, now, "Asia/Riyadh")
        assertEquals(3, occTriggers.size)
        assertEquals(listOf(1440, 60, 0), occTriggers.map { it.first })
        assertTrue(occTriggers[0].second < occTriggers[1].second && occTriggers[1].second < occTriggers[2].second)
    }

    @Test
    fun `reminder reconciler handles medication patterns and paused or expired guards`() {
        val zone = ZoneId.of("Asia/Riyadh")
        val now = ZonedDateTime.of(2026, 5, 10, 8, 0, 0, 0, zone).toInstant().toEpochMilli()

        val exact = MedicationEntity(
            id = 1, name = "فيتامين", doseText = "قرص", startDateIso = "2026-05-01",
            schedulePattern = "EXACT_TIMES", exactTimesCsv = "09:00,21:00"
        )
        val exactTriggers = ReminderReconciler.computeNextMedicationTriggers(exact, now, "Asia/Riyadh")
        assertTrue(exactTriggers.isNotEmpty())

        val interval = MedicationEntity(
            id = 2, name = "مضاد", doseText = "كبسولة", startDateIso = "2026-05-10",
            schedulePattern = "FIXED_INTERVAL", intervalHours = 8
        )
        val intervalTriggers = ReminderReconciler.computeNextMedicationTriggers(interval, now, "Asia/Riyadh")
        assertTrue(intervalTriggers.isNotEmpty())

        val perDay = MedicationEntity(
            id = 3, name = "دواء", doseText = "5 مل", startDateIso = "2026-05-10",
            schedulePattern = "TIMES_PER_DAY", timesPerDay = 3
        )
        val perDayTriggers = ReminderReconciler.computeNextMedicationTriggers(perDay, now, "Asia/Riyadh")
        assertTrue(perDayTriggers.size >= 2)

        val paused = exact.copy(pausedUntilEpochMillis = now + 7L * 86_400_000L)
        assertTrue(ReminderReconciler.computeNextMedicationTriggers(paused, now, "Asia/Riyadh").isEmpty())

        val expired = exact.copy(isOngoing = false, endDateIso = "2026-05-05")
        assertTrue(ReminderReconciler.computeNextMedicationTriggers(expired, now, "Asia/Riyadh").isEmpty())
    }

    @Test
    fun `sakinah haversine overlapping geofences and daily limits work correctly`() {
        // Makkah to Jeddah ~70km-85km
        val dist = SakinahUsageMonitor.distanceMeters(21.4225, 39.8262, 21.4858, 39.1925)
        assertTrue("Expected ~66km between Makkah and Jeddah, got $dist", dist in 60_000.0..75_000.0)

        val geo1 = SakinahGeofenceEntity(
            id = 1, name = "المسجد", latitude = 21.4, longitude = 39.8,
            isEnabled = true, lastConfirmedInside = true, blockedPackagesCsv = "com.social.a"
        )
        val geo2 = SakinahGeofenceEntity(
            id = 2, name = "العمل", latitude = 21.4, longitude = 39.8,
            isEnabled = true, lastConfirmedInside = true, blockedPackagesCsv = "com.video.b"
        )
        val d1 = SakinahUsageMonitor.evaluatePackage(
            foregroundPkg = "com.social.a", settings = AppSettingsEntity(), appLists = emptyList(),
            activeSessions = emptyList(), schedules = emptyList(), geofences = listOf(geo1, geo2),
            dailyLimits = emptyList(), nowMillis = System.currentTimeMillis(), timeZoneId = "Asia/Riyadh"
        )
        val d2 = SakinahUsageMonitor.evaluatePackage(
            foregroundPkg = "com.video.b", settings = AppSettingsEntity(), appLists = emptyList(),
            activeSessions = emptyList(), schedules = emptyList(), geofences = listOf(geo1, geo2),
            dailyLimits = emptyList(), nowMillis = System.currentTimeMillis(), timeZoneId = "Asia/Riyadh"
        )
        assertTrue(d1.shouldBlock)
        assertTrue(d2.shouldBlock)

        val limit = SakinahDailyLimitEntity(
            targetKey = "com.game.x", displayLabel = "لعبة", limitMinutes = 30,
            usedMinutesToday = 35, isEnabled = true, isLockedToday = true
        )
        val dLimit = SakinahUsageMonitor.evaluatePackage(
            foregroundPkg = "com.game.x", settings = AppSettingsEntity(), appLists = emptyList(),
            activeSessions = emptyList(), schedules = emptyList(), geofences = emptyList(),
            dailyLimits = listOf(limit), nowMillis = System.currentTimeMillis(), timeZoneId = "Asia/Riyadh"
        )
        assertTrue(dLimit.shouldBlock)
        assertEquals("DAILY_LIMIT", dLimit.reasonType)
    }

    @Test
    fun `tasks support unlimited nesting recursive completion percent and cycle guard`() {
        val tasks = listOf(
            TaskEntity(id = 1, title = "L1", parentTaskId = null),
            TaskEntity(id = 2, title = "L2", parentTaskId = 1),
            TaskEntity(id = 3, title = "L3", parentTaskId = 2),
            TaskEntity(id = 4, title = "L4", parentTaskId = 3, isCompleted = true, status = "COMPLETED"),
            TaskEntity(id = 5, title = "L5", parentTaskId = 4, isCompleted = true, status = "COMPLETED")
        )
        val flat = TaskTreeHelper.flattenTaskTree(tasks)
        assertEquals(listOf(0, 1, 2, 3, 4), flat.map { it.depth })
        assertEquals(listOf(1L, 2L, 3L, 4L, 5L), flat.map { it.task.id })

        val byParent = tasks.groupBy { it.parentTaskId }
        assertEquals(4, TaskTreeHelper.countDescendants(1, byParent))
        // 2 of 4 descendants of task 1 are completed => 50%
        assertEquals(50, TaskTreeHelper.descendantCompletionPercent(1, byParent))

        // Cycle prevention checks
        assertTrue(MawaqeetExtendedRepository.wouldCreateTaskCycle(tasks, 1, 1))
        assertTrue(MawaqeetExtendedRepository.wouldCreateTaskCycle(tasks, 1, 5))
        assertTrue(MawaqeetExtendedRepository.wouldCreateTaskCycle(tasks, 2, 4))
        assertFalse(MawaqeetExtendedRepository.wouldCreateTaskCycle(tasks, 5, 1))
        assertFalse(MawaqeetExtendedRepository.wouldCreateTaskCycle(tasks, 0, 5))
    }

    @Test
    fun `app lock pattern serialization and timeout enforcement work properly`() {
        assertEquals("0-1-2-5-8", AppLockHelper.serializePattern(listOf(0, 1, 2, 5, 8)))
        assertTrue(AppLockHelper.shouldRelock(lastBackgroundedMillis = 10_000L, nowMillis = 10_001L, timeoutSeconds = 0))
        assertFalse(AppLockHelper.shouldRelock(lastBackgroundedMillis = 10_000L, nowMillis = 25_000L, timeoutSeconds = 30))
        assertTrue(AppLockHelper.shouldRelock(lastBackgroundedMillis = 10_000L, nowMillis = 45_000L, timeoutSeconds = 30))
        assertFalse(AppLockHelper.shouldRelock(lastBackgroundedMillis = 0L, nowMillis = 99_000L, timeoutSeconds = 0))
    }

    @Test
    fun `backup archive rejects unsafe zip entry paths`() {
        val unsafe = listOf("../evil.txt", "files/../../escape.db", "/etc/passwd", "\\windows\\sys", "a\u0000b")
        unsafe.forEach { bad ->
            try {
                LocalBackupManager.validateZipEntryName(bad)
                fail("Expected SecurityException for unsafe entry: $bad")
            } catch (_: SecurityException) {
                // expected
            }
        }
        LocalBackupManager.validateZipEntryName("manifest.json")
        LocalBackupManager.validateZipEntryName("database.json")
        LocalBackupManager.validateZipEntryName("files/1_sample.jpg")
    }
}
