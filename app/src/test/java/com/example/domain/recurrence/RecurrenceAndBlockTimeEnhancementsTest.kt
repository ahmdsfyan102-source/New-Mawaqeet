package com.example.domain.recurrence

import com.example.data.local.CalendarEventEntity
import com.example.data.local.FinancialObligationEntity
import com.example.data.local.OccasionEntity
import com.example.data.local.StudyItemEntity
import com.example.data.local.TaskEntity
import com.example.domain.calendar.TimeBlockLayoutEngine
import com.example.platform.ReminderReconciler
import com.example.ui.screens.calendar.BlockTimeDateHelpers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZonedDateTime

class RecurrenceAndBlockTimeEnhancementsTest {

    @Test
    fun `daily recurrence respects start and end bounds without duplicates`() {
        val rule = RecurrenceRule(
            type = RecurrenceType.DAILY.id,
            interval = 1,
            startDateIso = "2026-05-01",
            endDateIso = "2026-05-05"
        )
        val dates = RecurrenceEngine.generateDatesInRange(
            rule = rule,
            anchorDate = LocalDate.of(2026, 5, 1),
            rangeStart = LocalDate.of(2026, 4, 28),
            rangeEnd = LocalDate.of(2026, 5, 10)
        )
        assertEquals(
            listOf(
                LocalDate.of(2026, 5, 1),
                LocalDate.of(2026, 5, 2),
                LocalDate.of(2026, 5, 3),
                LocalDate.of(2026, 5, 4),
                LocalDate.of(2026, 5, 5)
            ),
            dates
        )
        assertEquals(dates.size, dates.toSet().size)
    }

    @Test
    fun `weekly recurrence supports multiple selected weekdays`() {
        // java.time: 1=Mon, 3=Wed, 6=Sat
        val rule = RecurrenceRule(
            type = RecurrenceType.WEEKLY.id,
            interval = 1,
            unit = "WEEK",
            weekdaysCsv = "1,3,6",
            startDateIso = "2026-06-01", // Monday
            endDateIso = "2026-06-14"
        )
        val dates = RecurrenceEngine.generateDatesInRange(
            rule = rule,
            anchorDate = LocalDate.of(2026, 6, 1),
            rangeStart = LocalDate.of(2026, 6, 1),
            rangeEnd = LocalDate.of(2026, 6, 30)
        )
        assertEquals(6, dates.size)
        assertTrue(dates.all { it.dayOfWeek in setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.SATURDAY) })
        assertEquals(dates.size, dates.toSet().size)
    }

    @Test
    fun `monthly day 31 clamps cleanly under LAST_DAY and FIRST_NEXT_MONTH policies`() {
        val anchor = LocalDate.of(2026, 1, 31)
        val lastDayDates = RecurrenceEngine.generateDatesInRange(
            rule = RecurrenceRule(
                type = RecurrenceType.MONTHLY_DATE.id,
                startDateIso = "2026-01-31",
                endDateIso = "2026-05-31",
                missingDayPolicy = MissingDayPolicy.LAST_DAY.id
            ),
            anchorDate = anchor,
            rangeStart = LocalDate.of(2026, 1, 1),
            rangeEnd = LocalDate.of(2026, 6, 1)
        )
        assertEquals(
            listOf(
                LocalDate.of(2026, 1, 31),
                LocalDate.of(2026, 2, 28),
                LocalDate.of(2026, 3, 31),
                LocalDate.of(2026, 4, 30),
                LocalDate.of(2026, 5, 31)
            ),
            lastDayDates
        )

        val nextMonthDates = RecurrenceEngine.generateDatesInRange(
            rule = RecurrenceRule(
                type = RecurrenceType.MONTHLY_DATE.id,
                startDateIso = "2026-01-31",
                endDateIso = "2026-05-31",
                missingDayPolicy = MissingDayPolicy.FIRST_NEXT_MONTH.id
            ),
            anchorDate = anchor,
            rangeStart = LocalDate.of(2026, 1, 1),
            rangeEnd = LocalDate.of(2026, 6, 1)
        )
        assertEquals(
            listOf(
                LocalDate.of(2026, 1, 31),
                LocalDate.of(2026, 3, 1),
                LocalDate.of(2026, 3, 31),
                LocalDate.of(2026, 5, 1),
                LocalDate.of(2026, 5, 31)
            ),
            nextMonthDates
        )
    }

    @Test
    fun `yearly leap day Feb 29 handles non-leap and leap years accurately`() {
        val dates = RecurrenceEngine.generateDatesInRange(
            rule = RecurrenceRule(
                type = RecurrenceType.YEARLY.id,
                unit = "YEAR",
                startDateIso = "2024-02-29",
                endDateIso = "2028-12-31",
                missingDayPolicy = MissingDayPolicy.LAST_DAY.id
            ),
            anchorDate = LocalDate.of(2024, 2, 29),
            rangeStart = LocalDate.of(2024, 1, 1),
            rangeEnd = LocalDate.of(2028, 12, 31)
        )
        assertEquals(
            listOf(
                LocalDate.of(2024, 2, 29),
                LocalDate.of(2025, 2, 28),
                LocalDate.of(2026, 2, 28),
                LocalDate.of(2027, 2, 28),
                LocalDate.of(2028, 2, 29)
            ),
            dates
        )
    }

    @Test
    fun `custom recurrence handles every N days, weeks, months, and years`() {
        val every3Days = RecurrenceEngine.generateDatesInRange(
            rule = RecurrenceRule(type = "CUSTOM", interval = 3, unit = "DAY", startDateIso = "2026-01-01", endDateIso = "2026-01-10"),
            anchorDate = LocalDate.of(2026, 1, 1),
            rangeStart = LocalDate.of(2026, 1, 1),
            rangeEnd = LocalDate.of(2026, 1, 15)
        )
        assertEquals(
            listOf(
                LocalDate.of(2026, 1, 1),
                LocalDate.of(2026, 1, 4),
                LocalDate.of(2026, 1, 7),
                LocalDate.of(2026, 1, 10)
            ),
            every3Days
        )

        val every2Weeks = RecurrenceEngine.generateDatesInRange(
            rule = RecurrenceRule(type = "CUSTOM", interval = 2, unit = "WEEK", weekdaysCsv = "1,4", startDateIso = "2026-06-01", endDateIso = "2026-06-30"),
            anchorDate = LocalDate.of(2026, 6, 1),
            rangeStart = LocalDate.of(2026, 6, 1),
            rangeEnd = LocalDate.of(2026, 6, 30)
        )
        assertEquals(
            listOf(
                LocalDate.of(2026, 6, 1),
                LocalDate.of(2026, 6, 4),
                LocalDate.of(2026, 6, 15),
                LocalDate.of(2026, 6, 18),
                LocalDate.of(2026, 6, 29)
            ),
            every2Weeks
        )

        val every2MonthsNoEnd = RecurrenceEngine.generateDatesInRange(
            rule = RecurrenceRule(type = "CUSTOM", interval = 2, unit = "MONTH", startDateIso = "2026-01-15", endDateIso = null),
            anchorDate = LocalDate.of(2026, 1, 15),
            rangeStart = LocalDate.of(2026, 1, 1),
            rangeEnd = LocalDate.of(2026, 8, 1)
        )
        assertEquals(
            listOf(
                LocalDate.of(2026, 1, 15),
                LocalDate.of(2026, 3, 15),
                LocalDate.of(2026, 5, 15),
                LocalDate.of(2026, 7, 15)
            ),
            every2MonthsNoEnd
        )
    }

    @Test
    fun `DST transitions preserve local wall-clock time without 1 hour drift`() {
        val nyZone = ZoneId.of("America/New_York")
        // Spring forward on 2026-03-08 (02:00 -> 03:00)
        val anchorStart = ZonedDateTime.of(LocalDate.of(2026, 3, 7), LocalTime.of(9, 0), nyZone).toInstant().toEpochMilli()
        val master = CalendarEventEntity(
            id = 1L,
            title = "كتلة صباحية",
            startEpochMillis = anchorStart,
            endEpochMillis = anchorStart + 60 * 60_000L,
            isTimeBlock = true,
            recurrenceType = RecurrenceType.DAILY.id,
            recurrenceSeriesId = "dst-series",
            recurrenceStartDateIso = "2026-03-07"
        )
        val expanded = RecurrenceEngine.expandEventsInRange(
            events = listOf(master),
            rangeStartMillis = ZonedDateTime.of(LocalDate.of(2026, 3, 7), LocalTime.MIDNIGHT, nyZone).toInstant().toEpochMilli(),
            rangeEndMillis = ZonedDateTime.of(LocalDate.of(2026, 3, 10), LocalTime.of(23, 59), nyZone).toInstant().toEpochMilli(),
            timeZoneId = "America/New_York"
        )
        assertEquals(4, expanded.size)
        expanded.forEach { occ ->
            val zdt = Instant.ofEpochMilli(occ.startEpochMillis).atZone(nyZone)
            assertEquals(9, zdt.hour)
            assertEquals(0, zdt.minute)
        }
    }

    @Test
    fun `expandEventsInRange honors exception overrides and tombstones with zero duplicates`() {
        val zone = ZoneId.of("Asia/Riyadh")
        val day1Start = ZonedDateTime.of(LocalDate.of(2026, 7, 1), LocalTime.of(10, 0), zone).toInstant().toEpochMilli()
        val day2OverrideStart = ZonedDateTime.of(LocalDate.of(2026, 7, 2), LocalTime.of(14, 0), zone).toInstant().toEpochMilli()
        val day3TombStart = ZonedDateTime.of(LocalDate.of(2026, 7, 3), LocalTime.of(10, 0), zone).toInstant().toEpochMilli()

        val master = CalendarEventEntity(
            id = 10L, title = "مذاكرة", startEpochMillis = day1Start, endEpochMillis = day1Start + 3_600_000L,
            isTimeBlock = true, recurrenceType = "DAILY", recurrenceSeriesId = "s-10", recurrenceStartDateIso = "2026-07-01"
        )
        val overrideDay2 = master.copy(
            id = 11L, title = "مذاكرة (معدّل)", startEpochMillis = day2OverrideStart, endEpochMillis = day2OverrideStart + 3_600_000L,
            recurrenceType = "NONE", isExceptionOverride = true, exceptionOriginalDateIso = "2026-07-02"
        )
        val tombstoneDay3 = master.copy(
            id = 12L, startEpochMillis = day3TombStart, endEpochMillis = day3TombStart + 3_600_000L,
            recurrenceType = "NONE", isDeletedOccurrence = true, exceptionOriginalDateIso = "2026-07-03"
        )

        val expanded = RecurrenceEngine.expandEventsInRange(
            events = listOf(master, overrideDay2, tombstoneDay3),
            rangeStartMillis = ZonedDateTime.of(LocalDate.of(2026, 7, 1), LocalTime.MIDNIGHT, zone).toInstant().toEpochMilli(),
            rangeEndMillis = ZonedDateTime.of(LocalDate.of(2026, 7, 4), LocalTime.of(23, 59), zone).toInstant().toEpochMilli(),
            timeZoneId = "Asia/Riyadh"
        )
        assertEquals(3, expanded.size)
        assertEquals(listOf("مذاكرة", "مذاكرة (معدّل)", "مذاكرة"), expanded.map { it.title })
        val days = expanded.map { Instant.ofEpochMilli(it.startEpochMillis).atZone(zone).toLocalDate() }
        assertEquals(
            listOf(LocalDate.of(2026, 7, 1), LocalDate.of(2026, 7, 2), LocalDate.of(2026, 7, 4)),
            days
        )
    }

    @Test
    fun `ReminderReconciler computes next future triggers for Events, Tasks, Occasions, Financial, and Study items`() {
        val tz = "Asia/Riyadh"
        val zone = ZoneId.of(tz)
        val now = ZonedDateTime.of(LocalDate.of(2026, 8, 10), LocalTime.of(12, 0), zone).toInstant().toEpochMilli()

        val pastEvent = CalendarEventEntity(
            id = 1L, title = "موعد يومي",
            startEpochMillis = ZonedDateTime.of(LocalDate.of(2026, 8, 1), LocalTime.of(10, 0), zone).toInstant().toEpochMilli(),
            endEpochMillis = ZonedDateTime.of(LocalDate.of(2026, 8, 1), LocalTime.of(11, 0), zone).toInstant().toEpochMilli(),
            recurrenceType = "DAILY", reminderMinutesBefore = 15, reminderEnabled = true
        )
        val nextEv = ReminderReconciler.computeNextEventTrigger(pastEvent, now, tz)
        assertNotNull(nextEv)
        assertEquals(
            ZonedDateTime.of(LocalDate.of(2026, 8, 11), LocalTime.of(9, 45), zone).toInstant().toEpochMilli(),
            nextEv
        )

        val task = TaskEntity(
            id = 2L, title = "تقرير أسبوعي",
            dueDateIso = "2026-08-03", // Monday
            recurrenceType = "WEEKLY", recurrenceWeekdaysCsv = "1,3", // Mon, Wed
            reminderEnabled = true
        )
        val nextTask = ReminderReconciler.computeNextTaskTrigger(task, now, tz)
        assertNotNull(nextTask)
        // Next after 2026-08-10 12:00 is Wednesday 2026-08-12 09:00
        assertEquals(
            ZonedDateTime.of(LocalDate.of(2026, 8, 12), LocalTime.of(9, 0), zone).toInstant().toEpochMilli(),
            nextTask
        )

        val occ = OccasionEntity(
            id = 3L, name = "ذكرى", category = "عائلية", dateIso = "2025-08-15",
            timeText = "10:00", recurrenceType = "ANNUAL", reminderOffsetsCsv = "1440,0"
        )
        val occTriggers = ReminderReconciler.computeNextOccasionTriggers(occ, now, tz)
        assertEquals(2, occTriggers.size)
        assertTrue(occTriggers.all { it.second > now })

        val fin = FinancialObligationEntity(
            id = 4L, title = "إيجار", totalAmount = 2000.0,
            dueDateEpochMillis = ZonedDateTime.of(LocalDate.of(2026, 1, 31), LocalTime.of(9, 0), zone).toInstant().toEpochMilli(),
            recurrenceType = "CUSTOM", recurrenceInterval = 1, recurrenceUnit = "MONTH",
            missingDayPolicy = "LAST_DAY", reminderOffsetsCsv = "0"
        )
        val finTriggers = ReminderReconciler.computeNextFinancialTriggers(fin, now, tz)
        assertEquals(1, finTriggers.size)
        assertEquals(LocalDate.of(2026, 8, 31), Instant.ofEpochMilli(finTriggers.first().second).atZone(zone).toLocalDate())

        val study = StudyItemEntity(
            id = 5L, itemType = "SESSION", title = "مراجعة",
            startEpochMillis = ZonedDateTime.of(LocalDate.of(2026, 8, 1), LocalTime.of(18, 0), zone).toInstant().toEpochMilli(),
            endEpochMillis = ZonedDateTime.of(LocalDate.of(2026, 8, 1), LocalTime.of(19, 0), zone).toInstant().toEpochMilli(),
            recurrenceType = "CUSTOM", recurrenceInterval = 2, recurrenceUnit = "DAY"
        )
        val nextStudy = ReminderReconciler.computeNextStudyTrigger(study, now, tz)
        assertNotNull(nextStudy)
        assertTrue(nextStudy!! > now)
    }

    @Test
    fun `BlockTimeDateHelpers align week and month grids accurately and layout overlapping blocks side by side`() {
        val anchor = LocalDate.of(2026, 5, 13) // Wednesday
        val satWeek = BlockTimeDateHelpers.weekDatesFor(anchor, weekStartDay = 6) // Saturday start
        assertEquals(7, satWeek.size)
        assertEquals(DayOfWeek.SATURDAY, satWeek.first().dayOfWeek)
        assertEquals(DayOfWeek.FRIDAY, satWeek.last().dayOfWeek)
        assertTrue(anchor in satWeek)

        val monthGrid = BlockTimeDateHelpers.monthGridDates(YearMonth.of(2026, 5), weekStartDay = 6)
        assertTrue(monthGrid.size % 7 == 0)
        assertEquals(DayOfWeek.SATURDAY, monthGrid.first().dayOfWeek)
        assertTrue(LocalDate.of(2026, 5, 1) in monthGrid)
        assertTrue(LocalDate.of(2026, 5, 31) in monthGrid)

        val zone = ZoneId.of("Asia/Riyadh")
        val s1 = ZonedDateTime.of(anchor, LocalTime.of(9, 0), zone).toInstant().toEpochMilli()
        val s2 = ZonedDateTime.of(anchor, LocalTime.of(9, 30), zone).toInstant().toEpochMilli()
        val b1 = CalendarEventEntity(id = 1L, title = "أ", startEpochMillis = s1, endEpochMillis = s1 + 3_600_000L, isTimeBlock = true)
        val b2 = CalendarEventEntity(id = 2L, title = "ب", startEpochMillis = s2, endEpochMillis = s2 + 3_600_000L, isTimeBlock = true)

        val dayEvents = BlockTimeDateHelpers.eventsForDate(listOf(b1, b2), anchor, zone)
        assertEquals(2, dayEvents.size)

        val positioned = TimeBlockLayoutEngine.layoutDay(dayEvents, dayStartMillis = anchor.atStartOfDay(zone).toInstant().toEpochMilli())
        assertEquals(2, positioned.size)
        assertEquals(2, positioned.first().totalColumns)
        assertTrue(positioned[0].columnIndex != positioned[1].columnIndex)
    }
}
