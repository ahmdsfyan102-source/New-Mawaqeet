package com.example

import com.example.data.local.CalendarEventEntity
import com.example.domain.calendar.TimeBlockLayoutEngine
import com.example.domain.calendar.TimeBlockTimeMath
import com.example.domain.recurrence.RecurrenceEngine
import com.example.domain.recurrence.RecurrenceRule
import com.example.ui.screens.calendar.BlockGestureMath
import com.example.ui.screens.calendar.BlockTimeDateHelpers
import com.example.ui.screens.calendar.CalendarPanelGestureLogic
import com.example.ui.screens.calendar.resolveTimeBlockColors
import com.example.ui.theme.AppBackgroundPresets
import com.example.ui.theme.ApprovedAccentColors
import com.example.ui.theme.ContrastUtils
import com.example.ui.theme.MawaqeetTokens
import com.example.ui.theme.NightBackground
import com.example.ui.theme.NightCardElevated
import com.example.ui.theme.WarmIvory
import com.example.ui.theme.WarmIvoryCard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

class RegressionRepairUnitTest {

    // -------------------------------------------------------------------------
    // 1. Calendar Collapsible Panel Gesture Direction (UP=collapse, DOWN=expand)
    // -------------------------------------------------------------------------

    @Test
    fun calendarPanelDragUpCollapsesAndDragDownExpandsWithSingleToggleGuard() {
        val threshold = 48f

        // Small upward jitter does not toggle
        val jitterUp = CalendarPanelGestureLogic.resolveVerticalDrag(true, -20f, threshold, false)
        assertTrue(jitterUp.expanded)
        assertFalse(jitterUp.toggled)

        // Upward drag past threshold collapses expanded panel
        val collapse = CalendarPanelGestureLogic.resolveVerticalDrag(true, -55f, threshold, false)
        assertFalse(collapse.expanded)
        assertTrue(collapse.toggled)

        // Further drag in SAME gesture must NOT toggle back
        val reTrigger = CalendarPanelGestureLogic.resolveVerticalDrag(false, 120f, threshold, alreadyToggledInGesture = true)
        assertFalse(reTrigger.expanded)
        assertFalse(reTrigger.toggled)

        // Downward drag on expanded panel does nothing
        val wrongDirExpanded = CalendarPanelGestureLogic.resolveVerticalDrag(true, 90f, threshold, false)
        assertTrue(wrongDirExpanded.expanded)
        assertFalse(wrongDirExpanded.toggled)

        // Downward drag past threshold expands collapsed panel
        val expand = CalendarPanelGestureLogic.resolveVerticalDrag(false, 52f, threshold, false)
        assertTrue(expand.expanded)
        assertTrue(expand.toggled)

        // Visual handle offset clamps safely
        assertEquals(-28f, CalendarPanelGestureLogic.visualOffsetPx(-100f, 28f), 0.001f)
        assertEquals(28f, CalendarPanelGestureLogic.visualOffsetPx(100f, 28f), 0.001f)
    }

    // -------------------------------------------------------------------------
    // 2. Time Block Gesture Math (Create, Move, Resize, Cross-Day)
    // -------------------------------------------------------------------------

    @Test
    fun blockGestureMathHandlesBidirectionalCreateMoveResizeAndCrossDay() {
        // Drag downward to create 09:00 -> 10:30
        assertEquals(540 to 630, BlockGestureMath.resolveCreateRange(540, 630, 0, 1440))
        // Drag upward to create 08:15 -> 09:00
        assertEquals(495 to 540, BlockGestureMath.resolveCreateRange(540, 495, 0, 1440))
        // Zero-length tap expands to minimum 15m slot
        assertEquals(540 to 555, BlockGestureMath.resolveCreateRange(540, 540, 0, 1440))

        // Move preserves duration and snaps to 15m
        val (mvStart, mvEnd) = BlockGestureMath.resolveMove(
            originalStartMin = 600,
            durationMin = 90,
            deltaMinutes = 22f,
            minMinute = 0,
            maxMinute = 1440
        )
        assertEquals(615, mvStart)
        assertEquals(705, mvEnd)

        // Move clamps cleanly to end of day
        assertEquals(1350 to 1440, BlockGestureMath.resolveMove(1320, 90, 200f, 0, 1440))

        // Bottom resize keeps start fixed and prevents <= 0 duration
        assertEquals(675, BlockGestureMath.resolveBottomResize(600, 660, 18f, 1440))
        assertEquals(615, BlockGestureMath.resolveBottomResize(600, 660, -200f, 1440))

        // Cross-day shift clamps within 0..6
        assertEquals(4, BlockGestureMath.resolveTargetDayIndex(2, 210f, 100f, 7))
        assertEquals(0, BlockGestureMath.resolveTargetDayIndex(1, -500f, 100f, 7))
        assertEquals(6, BlockGestureMath.resolveTargetDayIndex(5, 500f, 100f, 7))
    }

    // -------------------------------------------------------------------------
    // 3. DST & Timezone Safety (Cairo & New York transitions, Leap Year)
    // -------------------------------------------------------------------------

    @Test
    fun timeBlockTimeMathHandlesDstTransitionsAndMidnightCrossing() {
        val nyZone = ZoneId.of("America/New_York")
        // Spring forward 2026-03-08 (23-hour day in NY)
        val springDay = LocalDate.of(2026, 3, 8)
        val springStart = TimeBlockTimeMath.dayStartMillis(springDay, nyZone)
        val springNext = TimeBlockTimeMath.nextDayStartMillis(springDay, nyZone)
        assertEquals(23L * 3_600_000L, springNext - springStart)

        // Fall back 2026-11-01 (25-hour day in NY)
        val fallDay = LocalDate.of(2026, 11, 1)
        val fallStart = TimeBlockTimeMath.dayStartMillis(fallDay, nyZone)
        val fallNext = TimeBlockTimeMath.nextDayStartMillis(fallDay, nyZone)
        assertEquals(25L * 3_600_000L, fallNext - fallStart)

        // Overnight event crossing midnight appears on BOTH days in layout & helpers
        val cairoZone = ZoneId.of("Africa/Cairo")
        val d1 = LocalDate.of(2026, 4, 24)
        val d2 = d1.plusDays(1)
        val ev = CalendarEventEntity(
            id = 42L,
            title = "Night Shift",
            startEpochMillis = TimeBlockTimeMath.resolveLocalDateTimeMillis(d1, LocalTime.of(23, 0), cairoZone),
            endEpochMillis = TimeBlockTimeMath.resolveLocalDateTimeMillis(d2, LocalTime.of(2, 0), cairoZone),
            isTimeBlock = true
        )
        assertEquals(1, BlockTimeDateHelpers.eventsForDate(listOf(ev), d1, cairoZone).size)
        assertEquals(1, BlockTimeDateHelpers.eventsForDate(listOf(ev), d2, cairoZone).size)

        val layoutD1 = TimeBlockLayoutEngine.layoutDay(listOf(ev), TimeBlockTimeMath.dayStartMillis(d1, cairoZone), cairoZone)
        val layoutD2 = TimeBlockLayoutEngine.layoutDay(listOf(ev), TimeBlockTimeMath.dayStartMillis(d2, cairoZone), cairoZone)
        assertEquals(1, layoutD1.size)
        assertEquals(1, layoutD2.size)
        assertTrue(layoutD1.first().startMinutesOfDay == 23 * 60)
        assertTrue(layoutD2.first().endMinutesOfDay == 2 * 60)
    }

    // -------------------------------------------------------------------------
    // 4. Unlimited Recurrence Engine (No 2000-count or 10-year caps!)
    // -------------------------------------------------------------------------

    @Test
    fun recurrenceEngineHasNoHidden2000OccurrenceOr10YearCaps() {
        val anchor = LocalDate.of(2020, 1, 1)
        val dailyRule = RecurrenceRule(
            type = "DAILY",
            interval = 1,
            startDateIso = anchor.toString()
        )
        // Query a date > 2,500 days after anchor (2027-01-01 is 2,557 days later)
        val farDay = LocalDate.of(2027, 1, 1)
        val farStart = TimeBlockTimeMath.dayStartMillis(farDay, ZoneId.of("Asia/Riyadh"))
        val farEnd = TimeBlockTimeMath.nextDayStartMillis(farDay, ZoneId.of("Asia/Riyadh"))
        val ev = CalendarEventEntity(
            id = 10L,
            title = "Unlimited Daily",
            startEpochMillis = TimeBlockTimeMath.resolveLocalDateTimeMillis(anchor, LocalTime.of(9, 0), ZoneId.of("Asia/Riyadh")),
            endEpochMillis = TimeBlockTimeMath.resolveLocalDateTimeMillis(anchor, LocalTime.of(9, 30), ZoneId.of("Asia/Riyadh")),
            recurrenceType = "DAILY",
            recurrenceStartDateIso = anchor.toString(),
            recurrenceSeriesId = "unlimited_daily"
        )
        val expanded = RecurrenceEngine.expandEventsInRange(listOf(ev), farStart, farEnd, "Asia/Riyadh")
        assertEquals("Daily recurrence > 2,500 days out MUST still expand (no 2,000 cap)", 1, expanded.size)

        // Custom interval > 10 years (EVERY 25 YEARS) must still compute next trigger!
        val quarterCentury = RecurrenceRule(
            type = "CUSTOM",
            interval = 25,
            unit = "YEAR",
            startDateIso = "2020-01-01"
        )
        val next25 = RecurrenceEngine.computeNextOccurrenceDateAndTrigger(
            rule = quarterCentury,
            baseDate = LocalDate.of(2020, 1, 1),
            baseTime = LocalTime.of(10, 0),
            reminderOffsetMinutes = 0,
            nowMillis = Instant.parse("2026-06-01T00:00:00Z").toEpochMilli(),
            timeZoneId = "Asia/Riyadh"
        )
        assertNotNull("EVERY 25 YEARS must NOT be capped by a 10-year limit", next25)
        assertEquals(LocalDate.of(2045, 1, 1), next25!!.first)

        // Large custom day interval (EVERY 500 DAYS)
        val every500 = RecurrenceRule(
            type = "CUSTOM",
            interval = 500,
            unit = "DAY",
            startDateIso = "2020-01-01"
        )
        val next500 = RecurrenceEngine.computeNextOccurrenceDateAndTrigger(
            rule = every500,
            baseDate = LocalDate.of(2020, 1, 1),
            baseTime = LocalTime.of(8, 0),
            reminderOffsetMinutes = 0,
            nowMillis = Instant.parse("2035-01-01T00:00:00Z").toEpochMilli(),
            timeZoneId = "UTC"
        )
        assertNotNull("EVERY 500 DAYS > 15 years out must compute cleanly in O(1)", next500)
        assertTrue(next500!!.first.isAfter(LocalDate.of(2035, 1, 1)))
    }

    // -------------------------------------------------------------------------
    // 5. Dark Mode, Light Mode, High Contrast & Time Block Color Contrast
    // -------------------------------------------------------------------------

    @Test
    fun tokensAndTimeBlockAccentsMeetWcagContrastInLightDarkAndHighContrast() {
        val configs = listOf(
            MawaqeetTokens(isDark = false, highContrast = false) to Pair(WarmIvory, WarmIvoryCard),
            MawaqeetTokens(isDark = true, highContrast = false) to Pair(NightBackground, NightCardElevated),
            MawaqeetTokens(isDark = true, highContrast = true) to Pair(NightBackground, NightCardElevated)
        )
        for ((tokens, surfaces) in configs) {
            val (bg, card) = surfaces
            assertTrue("primaryText on bg >= 4.5", ContrastUtils.contrastRatio(tokens.primaryText, bg) >= 4.5)
            assertTrue("primaryText on card >= 4.5", ContrastUtils.contrastRatio(tokens.primaryText, card) >= 4.5)
            assertTrue("secondaryText on card >= 4.5", ContrastUtils.contrastRatio(tokens.secondaryText, card) >= 4.5)
            assertTrue("goldText on card >= 4.5", ContrastUtils.contrastRatio(tokens.goldText, card) >= 4.5)
        }

        // All 10 Time Block accents in both light & dark modes
        for (accent in ApprovedAccentColors) {
            for (isDark in listOf(false, true)) {
                val (bg, fg) = resolveTimeBlockColors(accent.key, isDark)
                val ratio = ContrastUtils.contrastRatio(fg, bg)
                assertTrue(
                    "Time block ${accent.key} (dark=$isDark) contrast was $ratio (<4.5)",
                    ratio >= 4.5
                )
            }
        }

        // Custom light & dark backgrounds produce readable onColor
        for (preset in AppBackgroundPresets.lightPresets + AppBackgroundPresets.darkPresets) {
            val fg = ContrastUtils.onColor(preset.color)
            assertTrue(
                "Custom bg ${preset.key} must have >=4.5:1 onColor contrast",
                ContrastUtils.contrastRatio(fg, preset.color) >= 4.5
            )
        }
    }
}
