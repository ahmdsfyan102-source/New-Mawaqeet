package com.example.domain.format

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

object FormatUtils {
    /** Wraps LTR tokens (times, countdowns, numbers, currency codes) so RTL text never flips them. */
    fun ltr(value: String): String = "\u2066$value\u2069"

    fun formatTime(epochMillis: Long, timeZoneId: String, use24Hour: Boolean): String {
        val tz = TimeZone.getTimeZone(timeZoneId)
        val cal = Calendar.getInstance(tz).apply { timeInMillis = epochMillis }
        val hour24 = cal.get(Calendar.HOUR_OF_DAY)
        val min = cal.get(Calendar.MINUTE)
        return if (use24Hour) {
            ltr("%02d:%02d".format(Locale.US, hour24, min))
        } else {
            val suffix = if (hour24 < 12) "ص" else "م"
            val h12 = when {
                hour24 == 0 -> 12
                hour24 > 12 -> hour24 - 12
                else -> hour24
            }
            "${ltr("%d:%02d".format(Locale.US, h12, min))} $suffix"
        }
    }

    fun formatHourMinute(hour24: Int, minute: Int, use24Hour: Boolean): String {
        return if (use24Hour) {
            val displayHour = if (hour24 == 0) 24 else hour24
            ltr("%02d:%02d".format(Locale.US, displayHour, minute))
        } else {
            val suffix = if (hour24 < 12) "ص" else "م"
            val h12 = when {
                hour24 == 0 -> 12
                hour24 > 12 -> hour24 - 12
                else -> hour24
            }
            "${ltr("%d:%02d".format(Locale.US, h12, minute))} $suffix"
        }
    }

    fun formatCountdown(diffMillis: Long): String {
        if (diffMillis <= 0L) return ltr("00:00:00")
        val totalSec = diffMillis / 1000L
        val days = totalSec / 86_400L
        val hours = (totalSec % 86_400L) / 3600L
        val mins = (totalSec % 3600L) / 60L
        val secs = totalSec % 60L

        return when {
            days >= 30 -> {
                val months = days / 30
                val remDays = days % 30
                "$months شهر و $remDays يوم"
            }
            days >= 1 -> "$days يوم و $hours س"
            hours >= 1 -> ltr("%02d:%02d:%02d".format(Locale.US, hours, mins, secs))
            else -> ltr("%02d:%02d".format(Locale.US, mins, secs))
        }
    }

    fun formatDetailedCountdown(diffMillis: Long): String {
        if (diffMillis <= 0L) return "الآن"
        val totalSec = diffMillis / 1000L
        val days = totalSec / 86_400L
        val hours = (totalSec % 86_400L) / 3600L
        val mins = (totalSec % 3600L) / 60L
        val secs = totalSec % 60L
        return "$days ي : $hours س : $mins د : $secs ث"
    }

    fun formatDateShortAr(epochMillis: Long, timeZoneId: String): String {
        val sdf = SimpleDateFormat("yyyy/MM/dd", Locale.US)
        sdf.timeZone = TimeZone.getTimeZone(timeZoneId)
        return ltr(sdf.format(Date(epochMillis)))
    }

    fun formatIsoDate(epochMillis: Long, timeZoneId: String): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        sdf.timeZone = TimeZone.getTimeZone(timeZoneId)
        return sdf.format(Date(epochMillis))
    }

    fun currencyLabelAr(code: String): String = when (code) {
        "SAR" -> "ر.س"
        "EGP" -> "ج.م"
        "USD" -> "$"
        "AED" -> "د.إ"
        "KWD" -> "د.ك"
        "QAR" -> "ر.ق"
        "EUR" -> "€"
        else -> code
    }

    fun formatAmount(amount: Double, currencyCode: String): String {
        val formatted = if (amount % 1.0 == 0.0) {
            String.format(Locale.US, "%.0f", amount)
        } else {
            String.format(Locale.US, "%.2f", amount)
        }
        return "${ltr(formatted)} ${currencyLabelAr(currencyCode)}"
    }
}
