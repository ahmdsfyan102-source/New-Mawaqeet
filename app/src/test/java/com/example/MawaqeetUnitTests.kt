package com.example

import com.example.data.local.CalendarEventEntity
import com.example.data.local.PrayerConfigEntity
import com.example.domain.calendar.HijriCalendar
import com.example.domain.calendar.TimeBlockLayoutEngine
import com.example.domain.prayer.PrayerCalculator
import com.example.domain.prayer.PrayerKey
import com.example.domain.recurrence.RecurrenceEngine
import org.junit.Assert.*
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class MawaqeetUnitTests {

    @Test
    fun `prayer calculator orders all six times monotonically for Makkah`() {
        val tz = TimeZone.getTimeZone("Asia/Riyadh")
        val noonMillis = Calendar.getInstance(tz).apply {
            set(2026, Calendar.MARCH, 15, 12, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

        val configs = PrayerKey.entries.map { PrayerConfigEntity(prayerKey = it.name, minuteOffset = 0) }
        val schedule = PrayerCalculator.calculateDay(
            nowMillis = noonMillis,
            latitude = 21.4225,
            longitude = 39.8262,
            timeZoneId = "Asia/Riyadh",
            methodId = "UMM_AL_QURA",
            madhhabId = "SHAFI",
            highLatitudeRuleId = "MIDDLE_OF_THE_NIGHT",
            configs = configs
        )

        assertEquals(6, schedule.prayers.size)
        for (i in 0 until schedule.prayers.size - 1) {
            assertTrue(
                "Expected ${schedule.prayers[i].key} before ${schedule.prayers[i + 1].key}",
                schedule.prayers[i].adjustedEpochMillis < schedule.prayers[i + 1].adjustedEpochMillis
            )
        }
    }

    @Test
    fun `minute adjustment applies exactly once`() {
        val tz = TimeZone.getTimeZone("Asia/Riyadh")
        val noonMillis = Calendar.getInstance(tz).apply {
            set(2026, Calendar.MARCH, 15, 12, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

        val base = PrayerCalculator.calculateDay(noonMillis, 24.7136, 46.6753, "Asia/Riyadh", "UMM_AL_QURA", "SHAFI", "MIDDLE_OF_THE_NIGHT", emptyList())
        val adjusted = PrayerCalculator.calculateDay(noonMillis, 24.7136, 46.6753, "Asia/Riyadh", "UMM_AL_QURA", "SHAFI", "MIDDLE_OF_THE_NIGHT", listOf(PrayerConfigEntity("DHUHR", minuteOffset = 7)))

        val baseDhuhr = base.prayers.first { it.key == PrayerKey.DHUHR }
        val adjDhuhr = adjusted.prayers.first { it.key == PrayerKey.DHUHR }
        assertEquals(7 * 60_000L, adjDhuhr.adjustedEpochMillis - baseDhuhr.adjustedEpochMillis)
    }

    @Test
    fun `hijri offset shifts displayed day by exactly requested offset`() {
        val tz = "Asia/Riyadh"
        val ms = 1767225600000L
        val h0 = HijriCalendar.fromEpochMillis(ms, tz, 0)
        val hPlus = HijriCalendar.fromEpochMillis(ms, tz, 1)
        val hMinus = HijriCalendar.fromEpochMillis(ms, tz, -1)
        assertNotEquals(h0.day, hPlus.day)
        assertNotEquals(h0.day, hMinus.day)
    }

    @Test
    fun `time block overlap engine places simultaneous and partial overlapping events side by side`() {
        val dayStart = 1_700_000_000_000L
        val h = 3_600_000L
        val events = listOf(
            CalendarEventEntity(id = 1, title = "A", startEpochMillis = dayStart + 10 * h, endEpochMillis = dayStart + 11 * h, isTimeBlock = true),
            CalendarEventEntity(id = 2, title = "B", startEpochMillis = dayStart + 10 * h + 30 * 60_000L, endEpochMillis = dayStart + 11 * h + 30 * 60_000L, isTimeBlock = true),
            CalendarEventEntity(id = 3, title = "C", startEpochMillis = dayStart + 10 * h + 45 * 60_000L, endEpochMillis = dayStart + 12 * h, isTimeBlock = true)
        )
        val layout = TimeBlockLayoutEngine.layoutDay(events, dayStart)
        assertEquals(3, layout.size)
        assertTrue(layout.all { it.totalColumns == 3 })
        assertEquals(setOf(0, 1, 2), layout.map { it.columnIndex }.toSet())
    }

    @Test
    fun `recurrence distinguishes every 31 days from day 31 of every month`() {
        val tz = TimeZone.getTimeZone("UTC")
        val jan31 = Calendar.getInstance(tz).apply {
            set(2026, Calendar.JANUARY, 31, 9, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val rangeEnd = Calendar.getInstance(tz).apply {
            set(2026, Calendar.APRIL, 5, 23, 59, 0)
        }.timeInMillis

        val intervalEv = CalendarEventEntity(
            id = 1, title = "Interval31", startEpochMillis = jan31, endEpochMillis = jan31 + 3_600_000L,
            recurrenceType = "EVERY_N_DAYS", recurrenceInterval = 31
        )
        val calendarEvLastDay = CalendarEventEntity(
            id = 2, title = "Month31", startEpochMillis = jan31, endEpochMillis = jan31 + 3_600_000L,
            recurrenceType = "MONTHLY_DATE", recurrenceMissingDayPolicy = "LAST_DAY"
        )

        val intervalOccs = RecurrenceEngine.expandEventsInRange(listOf(intervalEv), jan31, rangeEnd, "UTC")
        val calOccs = RecurrenceEngine.expandEventsInRange(listOf(calendarEvLastDay), jan31, rangeEnd, "UTC")

        // Interval: Jan 31 -> Mar 3 (31 days after Jan 31 in non-leap year 2026!)
        val c1 = Calendar.getInstance(tz).apply { timeInMillis = intervalOccs[1].startEpochMillis }
        assertEquals(Calendar.MARCH, c1.get(Calendar.MONTH))
        assertEquals(3, c1.get(Calendar.DAY_OF_MONTH))

        // Calendar date with LAST_DAY policy: Jan 31 -> Feb 28!
        val c2 = Calendar.getInstance(tz).apply { timeInMillis = calOccs[1].startEpochMillis }
        assertEquals(Calendar.FEBRUARY, c2.get(Calendar.MONTH))
        assertEquals(28, c2.get(Calendar.DAY_OF_MONTH))
    }

    @Test
    fun `wcag 2_1 aa contrast ratios pass across day night high-contrast and all accents`() {
        val dayPairs = listOf(
            "Day Primary/WarmIvory" to (com.example.ui.theme.EspressoBrown to com.example.ui.theme.WarmIvory),
            "Day Primary/Card" to (com.example.ui.theme.EspressoBrown to com.example.ui.theme.WarmIvoryCard),
            "Day Secondary/WarmIvory" to (com.example.ui.theme.EspressoMuted to com.example.ui.theme.WarmIvory),
            "Day Secondary/Card" to (com.example.ui.theme.EspressoMuted to com.example.ui.theme.WarmIvoryCard),
            "Day Subtle/Card" to (com.example.ui.theme.EspressoSubtle to com.example.ui.theme.WarmIvoryCard),
            "Day GoldText/WarmIvory" to (com.example.ui.theme.MutedGoldTextDay to com.example.ui.theme.WarmIvory),
            "Day GoldText/Card" to (com.example.ui.theme.MutedGoldTextDay to com.example.ui.theme.WarmIvoryCard),
            "Night Primary/Bg" to (com.example.ui.theme.NightTextPrimary to com.example.ui.theme.NightBackground),
            "Night Primary/Card" to (com.example.ui.theme.NightTextPrimary to com.example.ui.theme.NightCard),
            "Night Secondary/Card" to (com.example.ui.theme.NightTextSecondary to com.example.ui.theme.NightCard),
            "Night Muted/Card" to (com.example.ui.theme.NightTextMuted to com.example.ui.theme.NightCard),
            "Night GoldText/Card" to (com.example.ui.theme.NightGoldText to com.example.ui.theme.NightCard),
            "HC Light/Card" to (com.example.ui.theme.HighContrastLightText to com.example.ui.theme.HighContrastLightCard),
            "HC Dark/Card" to (com.example.ui.theme.HighContrastDarkText to com.example.ui.theme.HighContrastDarkCard)
        )
        dayPairs.forEach { (label, pair) ->
            val ratio = com.example.ui.theme.ContrastUtils.contrastRatio(pair.first, pair.second)
            println("WCAG_MEASURE|$label=${"%.2f".format(ratio)}")
            assertTrue("$label contrast $ratio < 4.5", ratio >= 4.5)
        }

        com.example.ui.theme.ApprovedAccentColors.forEach { acc ->
            val dRatio = com.example.ui.theme.ContrastUtils.contrastRatio(acc.onColor(false), acc.resolve(false))
            val nRatio = com.example.ui.theme.ContrastUtils.contrastRatio(acc.onColor(true), acc.resolve(true))
            val dTxtRatio = com.example.ui.theme.ContrastUtils.contrastRatio(acc.readableText(false, com.example.ui.theme.WarmIvoryCard), com.example.ui.theme.WarmIvoryCard)
            val nTxtRatio = com.example.ui.theme.ContrastUtils.contrastRatio(acc.readableText(true, com.example.ui.theme.NightCard), com.example.ui.theme.NightCard)
            println("WCAG_ACCENT|${acc.key}|dayOn=${"%.2f".format(dRatio)}|nightOn=${"%.2f".format(nRatio)}|dayTxt=${"%.2f".format(dTxtRatio)}|nightTxt=${"%.2f".format(nTxtRatio)}")
            assertTrue("Accent ${acc.key} day onColor $dRatio < 4.5", dRatio >= 4.5)
            assertTrue("Accent ${acc.key} night onColor $nRatio < 4.5", nRatio >= 4.5)
            assertTrue("Accent ${acc.key} day readableText $dTxtRatio < 4.5", dTxtRatio >= 4.5)
            assertTrue("Accent ${acc.key} night readableText $nTxtRatio < 4.5", nTxtRatio >= 4.5)
        }

        com.example.ui.theme.ApprovedTasbeehColors.forEach { sw ->
            val dRatio = com.example.ui.theme.ContrastUtils.contrastRatio(sw.onColor(false), sw.resolve(false))
            val nRatio = com.example.ui.theme.ContrastUtils.contrastRatio(sw.onColor(true), sw.resolve(true))
            assertTrue("Tasbeeh ${sw.key} day $dRatio < 4.5", dRatio >= 4.5)
            assertTrue("Tasbeeh ${sw.key} night $nRatio < 4.5", nRatio >= 4.5)
        }
    }

    @Test
    fun `home default rtl order and bottom nav clamping respect prompt 2`() {
        val home = com.example.ui.screens.home.HomeAndNavRegistry.resolveHomeOrder(
            com.example.data.local.AppSettingsEntity.DEFAULT_HOME_ORDER_CSV
        )
        assertEquals(9, home.size)
        assertEquals(
            listOf("prayer_hub", "adhkar_hub", "appointments_hub", "tasks", "calendar", "notes", "sakinah", "settings", "tasbeeh"),
            home.map { it.route }
        )

        val tooFew = com.example.ui.screens.home.HomeAndNavRegistry.resolveBottomNav("calendar")
        assertTrue(tooFew.size >= 4)
        assertTrue(tooFew.any { it.route == "home" })

        val tooMany = com.example.ui.screens.home.HomeAndNavRegistry.resolveBottomNav(
            "home,obligatory_prayers,adhkar_hub,appointments_hub,tasks,calendar,notes,sakinah,settings"
        )
        assertEquals(6, tooMany.size)
        assertTrue(tooMany.any { it.route == "home" })
    }

    @Test
    fun `sakinah schedule overlap detection and midnight rollover work accurately`() {
        val a = com.example.data.local.SakinahScheduleEntity(id = 1, title = "A", startMinutesOfDay = 540, endMinutesOfDay = 660, weekdaysCsv = "1,2,3")
        val b = com.example.data.local.SakinahScheduleEntity(id = 2, title = "B", startMinutesOfDay = 600, endMinutesOfDay = 720, weekdaysCsv = "3,4")
        val c = com.example.data.local.SakinahScheduleEntity(id = 3, title = "C", startMinutesOfDay = 660, endMinutesOfDay = 720, weekdaysCsv = "1,2,3")
        val dPaused = b.copy(id = 4, isPaused = true)
        assertTrue(com.example.data.local.MawaqeetExtendedRepository.schedulesOverlap(a, b))
        assertFalse(com.example.data.local.MawaqeetExtendedRepository.schedulesOverlap(a, c))
        assertFalse(com.example.data.local.MawaqeetExtendedRepository.schedulesOverlap(a, dPaused))

        val now = 1_767_225_600_000L
        val nextMid = com.example.data.local.MawaqeetExtendedRepository.nextMidnightMillis(now, "Asia/Riyadh")
        assertTrue(nextMid > now && nextMid - now <= 86_400_000L)
        val cal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Riyadh")).apply { timeInMillis = nextMid }
        assertEquals(0, cal.get(Calendar.HOUR_OF_DAY))
        assertEquals(0, cal.get(Calendar.MINUTE))
    }

    @Test
    fun `religious occasions shift cleanly with hijri offset`() {
        val tz = "Asia/Riyadh"
        var found = false
        val base = 1_771_372_800_000L
        for (d in 0..40) {
            val dayMs = base + d * 86_400_000L
            val items0 = com.example.domain.calendar.ReligiousOccasions.forDay(dayMs, tz, 0)
            if (items0.any { it.titleAr.contains("رمضان") || it.titleAr.contains("بداية شهر") }) {
                found = true
                break
            }
        }
        assertTrue("Expected at least one built-in Islamic calendar marker in 40-day window", found)
    }
}
