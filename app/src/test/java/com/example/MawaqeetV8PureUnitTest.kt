package com.example

import com.example.data.local.*
import com.example.domain.calendar.HijriCalendar
import com.example.ui.screens.home.HomeAndNavRegistry
import com.example.platform.AudioUsageCategory
import com.example.platform.BuiltInSounds
import com.example.platform.DhikrShuffleCycle
import com.example.platform.ReminderReconciler
import com.example.ui.screens.tasbeeh.BeadsSwipeTracker
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

class MawaqeetV8PureUnitTest {

    // ===== Part 1: Bottom Nav Prayer destination =====
    @Test
    fun `resolveBottomNav normalizes legacy obligatory_prayers to prayer_hub`() {
        val items = HomeAndNavRegistry.resolveBottomNav("home,obligatory_prayers,adhkar_hub,calendar,settings")
        val routes = items.map { it.route }
        assertTrue("Expected prayer_hub in bottom nav", "prayer_hub" in routes)
        assertFalse("Legacy obligatory_prayers should be replaced", "obligatory_prayers" in routes)
    }

    // ===== Part 3 & Supplementary 1: Audio Library & Usage Category =====
    @Test
    fun `AudioUsageCategory classifies sections accurately without using MEDIA for alerts`() {
        assertEquals(AudioUsageCategory.ALARM, AudioUsageCategory.forSection("PRAYER"))
        assertEquals(AudioUsageCategory.ALARM, AudioUsageCategory.forSection("MEDICATION"))
        assertEquals(AudioUsageCategory.NOTIFICATION, AudioUsageCategory.forSection("TASK"))
        assertEquals(AudioUsageCategory.NOTIFICATION, AudioUsageCategory.forSection("FINANCIAL"))
        assertEquals(AudioUsageCategory.NOTIFICATION, AudioUsageCategory.forSection("TRAVEL"))
        assertEquals(AudioUsageCategory.NOTIFICATION, AudioUsageCategory.forSection("NOTE"))
        assertEquals(AudioUsageCategory.NOTIFICATION, AudioUsageCategory.forSection("DHIKR"))
        assertNotEquals(AudioUsageCategory.MEDIA, AudioUsageCategory.forSection("PRAYER"))
        assertNotEquals(AudioUsageCategory.MEDIA, AudioUsageCategory.forSection("TASK"))
    }

    @Test
    fun `BuiltInSounds unified library preserves bundled adhan Mohammed Al-Qassas`() {
        val keys = BuiltInSounds.allBuiltInSounds.map { it.key }
        assertTrue(BuiltInSounds.KEY_ADHAN_MOHAMMED_ALQASSAS in keys)
        val label = BuiltInSounds.displayLabel(BuiltInSounds.KEY_ADHAN_MOHAMMED_ALQASSAS, null, true)
        assertTrue("Expected أذان محمد القصاص label, got: $label", label.contains("القصاص"))
    }

    // ===== Part 4: DhikrShuffleCycle =====
    @Test
    fun `DhikrShuffleCycle visits every id once before repeating`() {
        val cycle = DhikrShuffleCycle()
        val ids = listOf(10L, 20L, 30L, 40L, 50L)
        val firstRound = (1..ids.size).mapNotNull { cycle.next(ids) { id -> id } }
        assertEquals(ids.toSet(), firstRound.toSet())
        assertEquals(ids.size, firstRound.distinct().size)

        // Adapts dynamically when an item is removed
        val reduced = listOf(10L, 30L, 50L)
        val nextIds = (1..3).mapNotNull { cycle.next(reduced) { id -> id } }
        assertTrue(nextIds.all { it in reduced })
    }

    // ===== Part 7: Genuine Tabular Hijri Calendar =====
    @Test
    fun `HijriCalendar month lengths alternate 30 and 29 with leap year Dhu al-Hijjah 30`() {
        assertEquals(30, HijriCalendar.daysInHijriMonth(1446, 1))
        assertEquals(29, HijriCalendar.daysInHijriMonth(1446, 2))
        assertEquals(30, HijriCalendar.daysInHijriMonth(1446, 9)) // Ramadan
        val leapYear = (1440..1455).first { HijriCalendar.isHijriLeapYear(it) }
        val nonLeapYear = (1440..1455).first { !HijriCalendar.isHijriLeapYear(it) }
        assertEquals(30, HijriCalendar.daysInHijriMonth(leapYear, 12))
        assertEquals(29, HijriCalendar.daysInHijriMonth(nonLeapYear, 12))
    }

    @Test
    fun `HijriCalendar round-trips Gregorian date accurately and builds aligned grid`() {
        val today = LocalDate.of(2026, 5, 15)
        val hijri = HijriCalendar.localDateToHijri(today, offsetDays = 0)
        val back = HijriCalendar.hijriToLocalDate(hijri.year, hijri.month, hijri.day, offsetDays = 0)
        assertEquals(today, back)

        val grid = HijriCalendar.buildHijriMonthGrid(hijri.year, hijri.month, weekStartDay = 6, offsetDays = 0)
        assertTrue("Grid size must be multiple of 7", grid.size % 7 == 0)
        val inMonthCells = grid.filter { it.isInDisplayedMonth }
        assertEquals(HijriCalendar.daysInHijriMonth(hijri.year, hijri.month), inMonthCells.size)
        assertEquals(6, grid.first().date.dayOfWeek.value) // Saturday start
    }

    // ===== Part 15: Beads Swipe Single Count =====
    @Test
    fun `BeadsSwipeTracker triggers strictly once per completed swipe regardless of distance or speed`() {
        val tracker = BeadsSwipeTracker(thresholdPx = 42f)
        tracker.onStart()
        // Long fast drag with many intermediate events
        assertEquals(0, tracker.onDrag(20f))
        assertEquals(1, tracker.onDrag(30f)) // Crosses 42 -> fires +1
        assertEquals(0, tracker.onDrag(120f)) // Must NOT double count
        assertEquals(0, tracker.onDrag(500f)) // Must NOT double count
        assertEquals(0, tracker.onDrag(-400f)) // Must NOT reverse mid-gesture
        tracker.onEnd()

        // Second deliberate swipe backwards fires exactly -1
        tracker.onStart()
        assertEquals(-1, tracker.onDrag(-80f))
        assertEquals(0, tracker.onDrag(-200f))
        tracker.onEnd()
    }

    // ===== Part 9: Financial Flexible Recurrence, Short Months & Leap Year =====
    @Test
    fun `generateFinancialOccurrenceDates clamps day 31 in short months and leap Feb 29`() {
        val obClamp = FinancialObligationEntity(
            title = "إيجار شهري",
            totalAmount = 12000.0,
            dueDateEpochMillis = 0L,
            recurrenceType = "MONTHLY",
            recurrenceStartDateIso = "2024-01-31",
            recurrenceEndDateIso = "2024-04-30",
            recurrenceDaysOfMonthCsv = "31",
            recurrenceMonthsCsv = "1,2,3,4",
            missingDayPolicy = "LAST_DAY"
        )
        val clampedDates = ReminderReconciler.generateFinancialOccurrenceDates(
            obClamp,
            fromDate = LocalDate.of(2024, 1, 1),
            toDate = LocalDate.of(2024, 4, 30)
        )
        assertEquals(
            listOf(
                LocalDate.of(2024, 1, 31),
                LocalDate.of(2024, 2, 29), // 2024 is leap year
                LocalDate.of(2024, 3, 31),
                LocalDate.of(2024, 4, 30)
            ),
            clampedDates
        )

        val obSkip = obClamp.copy(missingDayPolicy = "SKIP")
        val skippedDates = ReminderReconciler.generateFinancialOccurrenceDates(
            obSkip,
            fromDate = LocalDate.of(2024, 1, 1),
            toDate = LocalDate.of(2024, 4, 30)
        )
        assertEquals(
            listOf(LocalDate.of(2024, 1, 31), LocalDate.of(2024, 3, 31)),
            skippedDates
        )
    }

    // ===== Part 12: Task optional time =====
    @Test
    fun `computeNextTaskTrigger honors optional time and falls back to 09_00 when hasTime is false`() {
        val zone = ZoneId.of("UTC")
        val nowMs = LocalDate.of(2026, 1, 1).atStartOfDay(zone).toInstant().toEpochMilli()

        val taskWithTime = TaskEntity(
            title = "مهمة بوقت",
            dueDateIso = "2026-01-05",
            hasTime = true,
            dueTimeHour = 14,
            dueTimeMinute = 35
        )
        val trigWithTime = ReminderReconciler.computeNextTaskTrigger(taskWithTime, nowMs, "UTC")
        assertNotNull(trigWithTime)
        val expectedWithTime = LocalDate.of(2026, 1, 5).atTime(LocalTime.of(14, 35)).atZone(zone).toInstant().toEpochMilli()
        assertEquals(expectedWithTime, trigWithTime)

        val taskNoTime = taskWithTime.copy(hasTime = false, dueTimeHour = null, dueTimeMinute = null)
        val trigNoTime = ReminderReconciler.computeNextTaskTrigger(taskNoTime, nowMs, "UTC")
        assertNotNull(trigNoTime)
        val expectedNoTime = LocalDate.of(2026, 1, 5).atTime(LocalTime.of(9, 0)).atZone(zone).toInstant().toEpochMilli()
        assertEquals(expectedNoTime, trigNoTime)
    }

    // ===== Part 8: Medication multi-reminder trigger =====
    @Test
    fun `computeNextMedicationReminderTrigger computes valid future trigger respecting endDate`() {
        val zone = ZoneId.of("UTC")
        val nowMs = LocalDate.of(2026, 6, 10).atTime(10, 0).atZone(zone).toInstant().toEpochMilli()
        val rem = MedicationReminderEntity(
            medicationId = 1L,
            hour24 = 8,
            minute = 30,
            recurrenceType = "DAILY",
            startDateIso = "2026-06-01",
            endDateIso = "2026-06-15"
        )
        val trig = ReminderReconciler.computeNextMedicationReminderTrigger(rem, nowMs, "UTC")
        assertNotNull(trig)
        val expected = LocalDate.of(2026, 6, 11).atTime(8, 30).atZone(zone).toInstant().toEpochMilli()
        assertEquals(expected, trig)

        val expired = rem.copy(endDateIso = "2026-06-09")
        assertNull(ReminderReconciler.computeNextMedicationReminderTrigger(expired, nowMs, "UTC"))
    }
}
