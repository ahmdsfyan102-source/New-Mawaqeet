package com.example.domain.recurrence

import com.example.data.local.CalendarEventEntity
import java.util.Calendar
import java.util.TimeZone

enum class RecurrenceType(val id: String, val labelAr: String) {
    NONE("NONE", "مرة واحدة"),
    DAILY("DAILY", "يومياً"),
    EVERY_N_DAYS("EVERY_N_DAYS", "كل عدد من الأيام"),
    WEEKLY("WEEKLY", "أسبوعياً"),
    EVERY_N_WEEKS("EVERY_N_WEEKS", "كل عدد من الأسابيع"),
    MONTHLY_DATE("MONTHLY_DATE", "يوم محدد من كل شهر"),
    EVERY_N_MONTHS("EVERY_N_MONTHS", "كل عدد من الأشهر"),
    YEARLY("YEARLY", "سنوياً"),
    ORDINAL_WEEKDAY("ORDINAL_WEEKDAY", "يوم ترتيب شهري (مثل أول اثنين)");

    companion object {
        fun fromId(id: String): RecurrenceType = entries.firstOrNull { it.id == id } ?: NONE
    }
}

enum class MissingDayPolicy(val id: String, val labelAr: String) {
    LAST_DAY("LAST_DAY", "آخر يوم في الشهر الحالي"),
    FIRST_NEXT_MONTH("FIRST_NEXT_MONTH", "أول يوم في الشهر التالي");

    companion object {
        fun fromId(id: String): MissingDayPolicy = entries.firstOrNull { it.id == id } ?: LAST_DAY
    }
}

/**
 * Expands calendar events and appointments while clearly distinguishing:
 * - Interval recurrence (e.g., every 31 days strictly adds 31 days)
 * - Calendar-date recurrence (e.g., day 31 of every month applying missing-day policy)
 */
object RecurrenceEngine {

    fun expandEventsInRange(
        events: List<CalendarEventEntity>,
        rangeStartMillis: Long,
        rangeEndMillis: Long,
        timeZoneId: String
    ): List<CalendarEventEntity> {
        val tz = TimeZone.getTimeZone(timeZoneId)
        val out = mutableListOf<CalendarEventEntity>()
        val deletedKeys = events.filter { it.isDeletedOccurrence }
            .mapNotNull { ev -> ev.recurrenceSeriesId?.let { "$it|${ev.exceptionOriginalDateIso}" } }
            .toSet()

        for (event in events) {
            if (event.isDeletedOccurrence) continue
            val type = RecurrenceType.fromId(event.recurrenceType)
            if (type == RecurrenceType.NONE || event.isExceptionOverride) {
                if (event.endEpochMillis >= rangeStartMillis && event.startEpochMillis <= rangeEndMillis) {
                    out.add(event)
                }
                continue
            }

            val duration = (event.endEpochMillis - event.startEpochMillis).coerceAtLeast(15 * 60_000L)
            val baseCal = Calendar.getInstance(tz).apply { timeInMillis = event.startEpochMillis }
            val originalDayOfMonth = baseCal.get(Calendar.DAY_OF_MONTH)
            val hour = baseCal.get(Calendar.HOUR_OF_DAY)
            val minute = baseCal.get(Calendar.MINUTE)
            val interval = event.recurrenceInterval.coerceAtLeast(1)
            val maxOccurrences = event.recurrenceCount ?: 400
            val seriesEnd = event.recurrenceEndEpochMillis ?: rangeEndMillis
            val policy = MissingDayPolicy.fromId(event.recurrenceMissingDayPolicy)

            var step = 0
            var produced = 0
            while (produced < maxOccurrences && step < 1500) {
                val occStart = computeOccurrenceStart(
                    baseCal = baseCal,
                    type = type,
                    interval = interval,
                    step = step,
                    originalDayOfMonth = originalDayOfMonth,
                    hour = hour,
                    minute = minute,
                    ordinal = event.recurrenceOrdinal,
                    weekdaysCsv = event.recurrenceWeekdaysCsv,
                    policy = policy,
                    tz = tz
                ) ?: break

                if (occStart > rangeEndMillis || occStart > seriesEnd) break
                val occEnd = occStart + duration
                if (occEnd >= rangeStartMillis) {
                    val dateIso = isoFromMillis(occStart, tz)
                    val key = event.recurrenceSeriesId?.let { "$it|$dateIso" }
                    if (key == null || key !in deletedKeys) {
                        out.add(
                            event.copy(
                                startEpochMillis = occStart,
                                endEpochMillis = occEnd
                            )
                        )
                    }
                }
                produced++
                step++
            }
        }
        return out.sortedBy { it.startEpochMillis }
    }

    private fun computeOccurrenceStart(
        baseCal: Calendar,
        type: RecurrenceType,
        interval: Int,
        step: Int,
        originalDayOfMonth: Int,
        hour: Int,
        minute: Int,
        ordinal: Int,
        weekdaysCsv: String,
        policy: MissingDayPolicy,
        tz: TimeZone
    ): Long? {
        val c = Calendar.getInstance(tz).apply { timeInMillis = baseCal.timeInMillis }
        return when (type) {
            RecurrenceType.NONE -> if (step == 0) c.timeInMillis else null
            RecurrenceType.DAILY -> {
                c.add(Calendar.DAY_OF_YEAR, step)
                c.timeInMillis
            }
            RecurrenceType.EVERY_N_DAYS -> {
                // Strict interval recurrence (e.g., every 31 days adds exactly 31 days)
                c.add(Calendar.DAY_OF_YEAR, step * interval)
                c.timeInMillis
            }
            RecurrenceType.WEEKLY -> {
                c.add(Calendar.WEEK_OF_YEAR, step)
                c.timeInMillis
            }
            RecurrenceType.EVERY_N_WEEKS -> {
                c.add(Calendar.WEEK_OF_YEAR, step * interval)
                c.timeInMillis
            }
            RecurrenceType.MONTHLY_DATE, RecurrenceType.EVERY_N_MONTHS -> {
                val monthsToAdd = if (type == RecurrenceType.MONTHLY_DATE) step else step * interval
                c.set(Calendar.DAY_OF_MONTH, 1)
                c.add(Calendar.MONTH, monthsToAdd)
                val maxDay = c.getActualMaximum(Calendar.DAY_OF_MONTH)
                if (originalDayOfMonth <= maxDay) {
                    c.set(Calendar.DAY_OF_MONTH, originalDayOfMonth)
                } else {
                    when (policy) {
                        MissingDayPolicy.LAST_DAY -> c.set(Calendar.DAY_OF_MONTH, maxDay)
                        MissingDayPolicy.FIRST_NEXT_MONTH -> {
                            c.add(Calendar.MONTH, 1)
                            c.set(Calendar.DAY_OF_MONTH, 1)
                        }
                    }
                }
                c.set(Calendar.HOUR_OF_DAY, hour)
                c.set(Calendar.MINUTE, minute)
                c.set(Calendar.SECOND, 0)
                c.set(Calendar.MILLISECOND, 0)
                c.timeInMillis
            }
            RecurrenceType.YEARLY -> {
                c.add(Calendar.YEAR, step)
                c.timeInMillis
            }
            RecurrenceType.ORDINAL_WEEKDAY -> {
                val targetWeekday = weekdaysCsv.split(",").firstOrNull()?.toIntOrNull() ?: Calendar.MONDAY
                c.set(Calendar.DAY_OF_MONTH, 1)
                c.add(Calendar.MONTH, step * interval)
                val maxDay = c.getActualMaximum(Calendar.DAY_OF_MONTH)
                val matchingDays = (1..maxDay).filter { d ->
                    c.set(Calendar.DAY_OF_MONTH, d)
                    c.get(Calendar.DAY_OF_WEEK) == targetWeekday
                }
                val chosenDay = if (ordinal == -1) matchingDays.lastOrNull() else matchingDays.getOrNull((ordinal - 1).coerceAtLeast(0))
                chosenDay ?: return null
                c.set(Calendar.DAY_OF_MONTH, chosenDay)
                c.set(Calendar.HOUR_OF_DAY, hour)
                c.set(Calendar.MINUTE, minute)
                c.set(Calendar.SECOND, 0)
                c.set(Calendar.MILLISECOND, 0)
                c.timeInMillis
            }
        }
    }

    private fun isoFromMillis(millis: Long, tz: TimeZone): String {
        val c = Calendar.getInstance(tz).apply { timeInMillis = millis }
        val y = c.get(Calendar.YEAR)
        val m = c.get(Calendar.MONTH) + 1
        val d = c.get(Calendar.DAY_OF_MONTH)
        return "%04d-%02d-%02d".format(y, m, d)
    }
}
