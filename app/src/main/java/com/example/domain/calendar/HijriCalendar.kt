package com.example.domain.calendar

import java.time.DayOfWeek
import java.time.LocalDate
import java.util.Calendar
import java.util.TimeZone
import kotlin.math.floor

data class HijriDate(val year: Int, val month: Int, val day: Int) {
    val monthNameAr: String get() = HijriCalendar.monthNamesAr.getOrElse(month - 1) { "" }
    fun formattedAr(): String = "$day $monthNameAr $year هـ"
}

data class CalendarGridCell(
    val date: LocalDate,
    val displayDay: Int,
    val isInDisplayedMonth: Boolean,
    val hijriDate: HijriDate
)

/**
 * Offline algorithmic Hijri (Islamic) calendar conversion using the civil/tabular algorithm
 * with a user-configurable global offset (-1 / 0 / +1).
 * Calculated date only — never claimed to be confirmed by moon sighting.
 */
object HijriCalendar {
    val monthNamesAr = listOf(
        "محرم", "صفر", "ربيع الأول", "ربيع الآخر",
        "جمادى الأولى", "جمادى الآخرة", "رجب", "شعبان",
        "رمضان", "شوال", "ذو القعدة", "ذو الحجة"
    )

    val gregorianMonthNamesAr = listOf(
        "يناير", "فبراير", "مارس", "أبريل", "مايو", "يونيو",
        "يوليو", "أغسطس", "سبتمبر", "أكتوبر", "نوفمبر", "ديسمبر"
    )

    val weekdayNamesShortAr = listOf(
        "إث", "ثل", "أر", "خم", "جم", "سب", "أح"
    )

    fun weekdayShortAr(javaTimeDayOfWeek: Int): String {
        // 1=Mon..7=Sun
        return weekdayNamesShortAr.getOrElse(javaTimeDayOfWeek - 1) { "" }
    }

    /** Returns the ordered list of 7 DayOfWeek headers starting at [weekStartDay] (1=Mon..7=Sun, 6=Sat default). */
    fun orderedWeekDays(weekStartDay: Int): List<DayOfWeek> {
        val start = weekStartDay.coerceIn(1, 7)
        return (0 until 7).map { offset ->
            val dow = ((start - 1 + offset) % 7) + 1
            DayOfWeek.of(dow)
        }
    }

    /**
     * Standard 30-year tabular Islamic leap year rule (Kuwaiti/tabular):
     * Leap years have 355 days (Dhu al-Hijjah has 30 days instead of 29).
     */
    fun isHijriLeapYear(hYear: Int): Boolean {
        val mod = ((hYear % 30) + 30) % 30
        return ((11 * mod + 14) % 30) < 11
    }

    /**
     * Returns the exact length (29 or 30 days) of a Hijri month consistent with [hijriToJulian].
     * Odd months (1,3,5,7,9,11) have 30 days; even months (2,4,6,8,10) have 29 days;
     * month 12 (ذو الحجة) has 30 days in leap years and 29 in common years.
     */
    fun daysInHijriMonth(hYear: Int, hMonth: Int): Int {
        val m = hMonth.coerceIn(1, 12)
        val startJd = hijriToJulian(hYear, m, 1)
        val nextYear = if (m == 12) hYear + 1 else hYear
        val nextMonth = if (m == 12) 1 else m + 1
        val nextJd = hijriToJulian(nextYear, nextMonth, 1)
        val diff = (nextJd - startJd).toInt()
        return if (diff in 29..30) diff else if (m % 2 == 1 || (m == 12 && isHijriLeapYear(hYear))) 30 else 29
    }

    fun fromEpochMillis(epochMillis: Long, timeZoneId: String, offsetDays: Int): HijriDate {
        val cal = Calendar.getInstance(TimeZone.getTimeZone(timeZoneId)).apply {
            timeInMillis = epochMillis
            add(Calendar.DAY_OF_MONTH, offsetDays)
        }
        return gregorianToHijri(
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH) + 1,
            cal.get(Calendar.DAY_OF_MONTH)
        )
    }

    fun localDateToHijri(date: LocalDate, offsetDays: Int = 0): HijriDate {
        val adjusted = date.plusDays(offsetDays.toLong())
        return gregorianToHijri(adjusted.year, adjusted.monthValue, adjusted.dayOfMonth)
    }

    fun hijriToLocalDate(hYear: Int, hMonth: Int, hDay: Int, offsetDays: Int = 0): LocalDate {
        val maxDay = daysInHijriMonth(hYear, hMonth)
        val safeDay = hDay.coerceIn(1, maxDay)
        val jd = hijriToJulian(hYear, hMonth.coerceIn(1, 12), safeDay)
        val (gY, gM, gD) = julianToGregorian(jd)
        return LocalDate.of(gY, gM, gD).minusDays(offsetDays.toLong())
    }

    fun gregorianToHijri(year: Int, month: Int, day: Int): HijriDate {
        val jd = gregorianToJulian(year, month, day)
        return julianToHijri(jd)
    }

    fun hijriToGregorianEpoch(hYear: Int, hMonth: Int, hDay: Int, timeZoneId: String, offsetDays: Int = 0): Long {
        val localDate = hijriToLocalDate(hYear, hMonth, hDay, offsetDays)
        return Calendar.getInstance(TimeZone.getTimeZone(timeZoneId)).apply {
            set(localDate.year, localDate.monthValue - 1, localDate.dayOfMonth, 0, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    fun stepHijriMonth(hYear: Int, hMonth: Int, deltaMonths: Int): Pair<Int, Int> {
        val total = hYear * 12 + (hMonth - 1) + deltaMonths
        val newYear = floor(total / 12.0).toInt()
        val newMonth = total - newYear * 12 + 1
        return newYear to newMonth
    }

    /**
     * Builds a genuine weekday-aligned Hijri monthly grid (always multiples of 7 cells),
     * pairing every Hijri day accurately with its Gregorian [LocalDate] respecting [offsetDays].
     */
    fun buildHijriMonthGrid(
        hYear: Int,
        hMonth: Int,
        weekStartDay: Int = 6,
        offsetDays: Int = 0
    ): List<CalendarGridCell> {
        val safeMonth = hMonth.coerceIn(1, 12)
        val daysInMonth = daysInHijriMonth(hYear, safeMonth)
        val firstGregorian = hijriToLocalDate(hYear, safeMonth, 1, offsetDays)
        val startCol = ((firstGregorian.dayOfWeek.value - weekStartDay.coerceIn(1, 7)) + 7) % 7
        val totalCells = (((startCol + daysInMonth) + 6) / 7) * 7
        return (0 until totalCells).map { idx ->
            val date = firstGregorian.plusDays((idx - startCol).toLong())
            val hd = localDateToHijri(date, offsetDays)
            CalendarGridCell(
                date = date,
                displayDay = hd.day,
                isInDisplayedMonth = hd.year == hYear && hd.month == safeMonth,
                hijriDate = hd
            )
        }
    }

    /**
     * Builds a weekday-aligned Gregorian monthly grid (always multiples of 7 cells).
     */
    fun buildGregorianMonthGrid(
        gYear: Int,
        gMonth: Int,
        weekStartDay: Int = 6,
        offsetDays: Int = 0
    ): List<CalendarGridCell> {
        val first = LocalDate.of(gYear, gMonth.coerceIn(1, 12), 1)
        val daysInMonth = first.lengthOfMonth()
        val startCol = ((first.dayOfWeek.value - weekStartDay.coerceIn(1, 7)) + 7) % 7
        val totalCells = (((startCol + daysInMonth) + 6) / 7) * 7
        return (0 until totalCells).map { idx ->
            val date = first.plusDays((idx - startCol).toLong())
            CalendarGridCell(
                date = date,
                displayDay = date.dayOfMonth,
                isInDisplayedMonth = date.year == gYear && date.monthValue == gMonth,
                hijriDate = localDateToHijri(date, offsetDays)
            )
        }
    }

    private fun gregorianToJulian(year: Int, month: Int, day: Int): Long {
        val m = month
        val y = year
        return ((1461L * (y + 4800L + (m - 14L) / 12L)) / 4L +
            (367L * (m - 2L - 12L * ((m - 14L) / 12L))) / 12L -
            (3L * ((y + 4900L + (m - 14L) / 12L) / 100L)) / 4L +
            day - 32075L)
    }

    private fun julianToHijri(jd: Long): HijriDate {
        var l = jd - 1948440L + 10632L
        val n = (l - 1L) / 10631L
        l = l - 10631L * n + 354L
        val j = ((10985L - l) / 5316L) * ((50L * l) / 17719L) +
            (l / 5670L) * ((43L * l) / 15238L)
        l = l - ((30L - j) / 15L) * ((17719L * j) / 50L) -
            (j / 16L) * ((15238L * j) / 43L) + 29L
        val hMonth = ((24L * l) / 709L).toInt()
        val hDay = (l - (709L * hMonth) / 24L).toInt()
        val hYear = (30L * n + j - 30L).toInt()
        return HijriDate(hYear, hMonth.coerceIn(1, 12), hDay.coerceIn(1, 30))
    }

    private fun hijriToJulian(year: Int, month: Int, day: Int): Long {
        return floor((11.0 * year + 3.0) / 30.0).toLong() +
            354L * year + 30L * month -
            floor((month - 1.0) / 2.0).toLong() +
            day + 1948440L - 385L
    }

    private fun julianToGregorian(jd: Long): Triple<Int, Int, Int> {
        var l = jd + 68569L
        val n = (4L * l) / 146097L
        l -= (146097L * n + 3L) / 4L
        val i = (4000L * (l + 1L)) / 1461001L
        l = l - (1461L * i) / 4L + 31L
        val j = (80L * l) / 2447L
        val day = (l - (2447L * j) / 80L).toInt()
        l = j / 11L
        val month = (j + 2L - 12L * l).toInt()
        val year = (100L * (n - 49L) + i + l).toInt()
        return Triple(year, month, day)
    }
}
