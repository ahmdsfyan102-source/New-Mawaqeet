package com.example.domain.calendar

import java.util.Calendar
import java.util.TimeZone
import kotlin.math.floor

data class HijriDate(val year: Int, val month: Int, val day: Int) {
    val monthNameAr: String get() = HijriCalendar.monthNamesAr.getOrElse(month - 1) { "" }
    fun formattedAr(): String = "$day $monthNameAr $year هـ"
}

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

    fun gregorianToHijri(year: Int, month: Int, day: Int): HijriDate {
        val jd = gregorianToJulian(year, month, day)
        return julianToHijri(jd)
    }

    fun hijriToGregorianEpoch(hYear: Int, hMonth: Int, hDay: Int, timeZoneId: String): Long {
        val jd = hijriToJulian(hYear, hMonth, hDay)
        val (gY, gM, gD) = julianToGregorian(jd)
        return Calendar.getInstance(TimeZone.getTimeZone(timeZoneId)).apply {
            set(gY, gM - 1, gD, 0, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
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
