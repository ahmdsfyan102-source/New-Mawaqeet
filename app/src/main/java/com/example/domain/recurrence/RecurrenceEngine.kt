package com.example.domain.recurrence

import com.example.data.local.CalendarEventEntity
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

enum class RecurrenceType(val id: String, val labelAr: String) {
    NONE("NONE", "مرة واحدة"),
    DAILY("DAILY", "يومياً"),
    WEEKLY("WEEKLY", "أسبوعياً"),
    MONTHLY_DATE("MONTHLY_DATE", "شهرياً"),
    YEARLY("YEARLY", "سنوياً"),
    CUSTOM("CUSTOM", "مخصّص"),
    // Backward-compatible legacy IDs preserved for existing rows
    EVERY_N_DAYS("EVERY_N_DAYS", "كل عدد من الأيام"),
    EVERY_N_WEEKS("EVERY_N_WEEKS", "كل عدد من الأسابيع"),
    EVERY_N_MONTHS("EVERY_N_MONTHS", "كل عدد من الأشهر"),
    ORDINAL_WEEKDAY("ORDINAL_WEEKDAY", "يوم ترتيب شهري (مثل أول اثنين)");

    companion object {
        fun fromId(id: String): RecurrenceType = when (id) {
            "MONTHLY" -> MONTHLY_DATE
            "ANNUAL" -> YEARLY
            else -> entries.firstOrNull { it.id == id } ?: NONE
        }

        val selectableTypes: List<RecurrenceType> = listOf(
            NONE, DAILY, WEEKLY, MONTHLY_DATE, YEARLY, CUSTOM
        )
    }
}

enum class RecurrenceUnit(val id: String, val labelAr: String, val singularAr: String) {
    DAY("DAY", "أيام", "يوم"),
    WEEK("WEEK", "أسابيع", "أسبوع"),
    MONTH("MONTH", "أشهر", "شهر"),
    YEAR("YEAR", "سنوات", "سنة");

    companion object {
        fun fromId(id: String): RecurrenceUnit = entries.firstOrNull { it.id == id } ?: DAY
    }
}

enum class MissingDayPolicy(val id: String, val labelAr: String) {
    LAST_DAY("LAST_DAY", "آخر يوم في الشهر الحالي"),
    FIRST_NEXT_MONTH("FIRST_NEXT_MONTH", "أول يوم في الشهر التالي");

    companion object {
        fun fromId(id: String): MissingDayPolicy = entries.firstOrNull { it.id == id } ?: LAST_DAY
    }
}

enum class RecurrenceScope(val labelAr: String) {
    THIS_ONLY("هذا التكرار فقط"),
    THIS_AND_FUTURE("هذا التكرار والتكرارات القادمة"),
    ENTIRE_SERIES("السلسلة كاملة")
}

data class RecurrenceRule(
    val type: String = "NONE",
    val interval: Int = 1,
    val unit: String = "DAY", // DAY | WEEK | MONTH | YEAR (used with CUSTOM)
    val weekdaysCsv: String = "", // java.time DayOfWeek 1=Mon..7=Sun
    val startDateIso: String? = null,
    val endDateIso: String? = null,
    val missingDayPolicy: String = "LAST_DAY",
    val ordinal: Int = 1
) {
    val isRecurring: Boolean
        get() = RecurrenceType.fromId(type) != RecurrenceType.NONE

    fun parsedWeekdays(): Set<Int> =
        weekdaysCsv.split(',').mapNotNull { it.trim().toIntOrNull() }.filter { it in 1..7 }.toSet()

    fun summaryAr(): String {
        val rt = RecurrenceType.fromId(type)
        val n = interval.coerceAtLeast(1)
        val base = when (rt) {
            RecurrenceType.NONE -> "مرة واحدة"
            RecurrenceType.DAILY -> if (n == 1) "يومياً" else "كل $n أيام"
            RecurrenceType.EVERY_N_DAYS -> if (n == 1) "يومياً" else "كل $n أيام"
            RecurrenceType.WEEKLY -> if (n == 1) "أسبوعياً" else "كل $n أسابيع"
            RecurrenceType.EVERY_N_WEEKS -> if (n == 1) "أسبوعياً" else "كل $n أسابيع"
            RecurrenceType.MONTHLY_DATE -> if (n == 1) "شهرياً" else "كل $n أشهر"
            RecurrenceType.EVERY_N_MONTHS -> if (n == 1) "شهرياً" else "كل $n أشهر"
            RecurrenceType.YEARLY -> if (n == 1) "سنوياً" else "كل $n سنوات"
            RecurrenceType.ORDINAL_WEEKDAY -> "يوم ترتيب شهري"
            RecurrenceType.CUSTOM -> {
                val u = RecurrenceUnit.fromId(unit)
                if (n == 1) "كل ${u.singularAr}" else "كل $n ${u.labelAr}"
            }
        }
        val days = parsedWeekdays()
        val daysLabel = if (days.isNotEmpty() && usesWeekdays()) {
            val names = days.sorted().joinToString("، ") { weekdayShortAr(it) }
            " ($names)"
        } else ""
        val endLabel = if (!endDateIso.isNullOrBlank()) " • حتى $endDateIso" else ""
        return "$base$daysLabel$endLabel"
    }

    private fun usesWeekdays(): Boolean {
        val rt = RecurrenceType.fromId(type)
        return rt == RecurrenceType.WEEKLY || rt == RecurrenceType.EVERY_N_WEEKS ||
            (rt == RecurrenceType.CUSTOM && RecurrenceUnit.fromId(unit) == RecurrenceUnit.WEEK)
    }

    companion object {
        fun weekdayShortAr(javaTimeDow: Int): String = when (javaTimeDow) {
            1 -> "ن"
            2 -> "ث"
            3 -> "ر"
            4 -> "خ"
            5 -> "ج"
            6 -> "س"
            else -> "ح"
        }

        fun weekdayFullAr(javaTimeDow: Int): String = when (javaTimeDow) {
            1 -> "الاثنين"
            2 -> "الثلاثاء"
            3 -> "الأربعاء"
            4 -> "الخميس"
            5 -> "الجمعة"
            6 -> "السبت"
            else -> "الأحد"
        }
    }
}

/**
 * Pure calendar-date recurrence engine using java.time (LocalDate/LocalTime/ZoneId/ZonedDateTime).
 * Strictly avoids fixed-millisecond math so DST transitions, leap years, and month boundaries
 * are always handled accurately.
 */
object RecurrenceEngine {

    /**
     * Normalizes legacy weekday tokens (e.g., Calendar.MONDAY=2 vs java.time 1..7)
     * — our app stores java.time DayOfWeek values (1=Monday .. 7=Sunday).
     */
    fun parseWeekdays(csv: String): Set<DayOfWeek> =
        csv.split(',')
            .mapNotNull { it.trim().toIntOrNull() }
            .filter { it in 1..7 }
            .map { DayOfWeek.of(it) }
            .toSet()

    fun resolveEffectiveUnit(rule: RecurrenceRule): RecurrenceUnit = when (RecurrenceType.fromId(rule.type)) {
        RecurrenceType.DAILY, RecurrenceType.EVERY_N_DAYS -> RecurrenceUnit.DAY
        RecurrenceType.WEEKLY, RecurrenceType.EVERY_N_WEEKS -> RecurrenceUnit.WEEK
        RecurrenceType.MONTHLY_DATE, RecurrenceType.EVERY_N_MONTHS -> RecurrenceUnit.MONTH
        RecurrenceType.YEARLY -> RecurrenceUnit.YEAR
        RecurrenceType.CUSTOM -> RecurrenceUnit.fromId(rule.unit)
        else -> RecurrenceUnit.DAY
    }

    /**
     * Generates all matching calendar dates in [rangeStart, rangeEnd] for a [RecurrenceRule],
     * starting from [anchorDate]. Never produces duplicates, handles month-end clamping,
     * leap-year Feb 29, multi-weekday weekly recurrence, and optional start/end bounds.
     */
    fun generateDatesInRange(
        rule: RecurrenceRule,
        anchorDate: LocalDate,
        rangeStart: LocalDate,
        rangeEnd: LocalDate,
        maxOccurrences: Int? = null
    ): List<LocalDate> {
        if (rangeEnd.isBefore(rangeStart)) return emptyList()
        val startBound = rule.startDateIso?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: anchorDate
        val endBound = rule.endDateIso?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        val effectiveEnd = if (endBound != null && endBound.isBefore(rangeEnd)) endBound else rangeEnd
        if (effectiveEnd.isBefore(startBound)) return emptyList()

        val type = RecurrenceType.fromId(rule.type)
        if (type == RecurrenceType.NONE) {
            return if (!startBound.isBefore(rangeStart) && !startBound.isAfter(effectiveEnd)) {
                listOf(startBound)
            } else emptyList()
        }

        val interval = rule.interval.coerceAtLeast(1).toLong()
        val unit = resolveEffectiveUnit(rule)
        val policy = MissingDayPolicy.fromId(rule.missingDayPolicy)
        val limit = (maxOccurrences ?: 2000).coerceAtLeast(1)
        val results = LinkedHashSet<LocalDate>()
        var emittedCount = 0

        if (type == RecurrenceType.ORDINAL_WEEKDAY) {
            val targetDow = parseWeekdays(rule.weekdaysCsv).firstOrNull() ?: startBound.dayOfWeek
            var ym = YearMonth.from(startBound)
            var guard = 0
            while (guard < 2400 && emittedCount < limit) {
                val firstDay = ym.atDay(1)
                if (firstDay.isAfter(effectiveEnd)) break
                val matching = (1..ym.lengthOfMonth())
                    .map { ym.atDay(it) }
                    .filter { it.dayOfWeek == targetDow }
                val picked = if (rule.ordinal == -1) matching.lastOrNull()
                else matching.getOrNull((rule.ordinal - 1).coerceAtLeast(0))
                if (picked != null && !picked.isBefore(startBound) && !picked.isAfter(effectiveEnd)) {
                    emittedCount++
                    if (!picked.isBefore(rangeStart)) results.add(picked)
                }
                ym = ym.plusMonths(interval)
                guard++
            }
            return results.toList().sorted()
        }

        when (unit) {
            RecurrenceUnit.DAY -> {
                var date = startBound
                if (date.isBefore(rangeStart)) {
                    val daysBetween = ChronoUnit.DAYS.between(date, rangeStart)
                    val skips = (daysBetween / interval).coerceAtLeast(0)
                    date = date.plusDays(skips * interval)
                    emittedCount += skips.toInt()
                    if (date.isBefore(rangeStart)) {
                        date = date.plusDays(interval)
                        emittedCount++
                    }
                }
                while (!date.isAfter(effectiveEnd) && emittedCount < limit) {
                    if (!date.isBefore(rangeStart)) results.add(date)
                    emittedCount++
                    date = date.plusDays(interval)
                }
            }

            RecurrenceUnit.WEEK -> {
                val selectedDays = parseWeekdays(rule.weekdaysCsv).ifEmpty { setOf(startBound.dayOfWeek) }
                    .sortedBy { it.value }
                // Anchor week starts on Monday of startBound's ISO week for deterministic step math
                val baseWeekMonday = startBound.minusDays((startBound.dayOfWeek.value - 1).toLong())
                var weekIndex = 0L
                if (baseWeekMonday.plusDays(6).isBefore(rangeStart)) {
                    val weeksBetween = ChronoUnit.WEEKS.between(baseWeekMonday, rangeStart)
                    weekIndex = ((weeksBetween / interval) - 1).coerceAtLeast(0)
                    // Only count exact limit if maxOccurrences explicitly specified
                    if (maxOccurrences != null) {
                        var approx = 0L
                        for (w in 0L until weekIndex) {
                            val mon = baseWeekMonday.plusWeeks(w * interval)
                            for (dow in selectedDays) {
                                val cand = mon.plusDays((dow.value - 1).toLong())
                                if (!cand.isBefore(startBound)) approx++
                            }
                        }
                        emittedCount = approx.toInt()
                    }
                }
                var guard = 0
                while (guard < 2500 && emittedCount < limit) {
                    val weekMonday = baseWeekMonday.plusWeeks(weekIndex * interval)
                    if (weekMonday.isAfter(effectiveEnd)) break
                    for (dow in selectedDays) {
                        val cand = weekMonday.plusDays((dow.value - 1).toLong())
                        if (cand.isBefore(startBound)) continue
                        if (cand.isAfter(effectiveEnd)) break
                        emittedCount++
                        if (!cand.isBefore(rangeStart)) results.add(cand)
                        if (emittedCount >= limit) break
                    }
                    weekIndex++
                    guard++
                }
            }

            RecurrenceUnit.MONTH -> {
                val targetDom = startBound.dayOfMonth
                var step = 0L
                var guard = 0
                while (guard < 1200 && emittedCount < limit) {
                    val ym = YearMonth.from(startBound.withDayOfMonth(1)).plusMonths(step * interval)
                    val firstOfYm = ym.atDay(1)
                    if (firstOfYm.isAfter(effectiveEnd)) break
                    val cand = if (targetDom <= ym.lengthOfMonth()) {
                        ym.atDay(targetDom)
                    } else {
                        when (policy) {
                            MissingDayPolicy.LAST_DAY -> ym.atEndOfMonth()
                            MissingDayPolicy.FIRST_NEXT_MONTH -> ym.plusMonths(1).atDay(1)
                        }
                    }
                    if (!cand.isBefore(startBound) && !cand.isAfter(effectiveEnd)) {
                        emittedCount++
                        if (!cand.isBefore(rangeStart)) results.add(cand)
                    }
                    step++
                    guard++
                }
            }

            RecurrenceUnit.YEAR -> {
                val targetMonth = startBound.monthValue
                val targetDom = startBound.dayOfMonth
                var step = 0L
                var guard = 0
                while (guard < 250 && emittedCount < limit) {
                    val year = startBound.year + (step * interval).toInt()
                    val ym = YearMonth.of(year, targetMonth)
                    val cand = if (targetDom <= ym.lengthOfMonth()) {
                        ym.atDay(targetDom)
                    } else {
                        when (policy) {
                            MissingDayPolicy.LAST_DAY -> ym.atEndOfMonth()
                            MissingDayPolicy.FIRST_NEXT_MONTH -> ym.plusMonths(1).atDay(1)
                        }
                    }
                    if (cand.isAfter(effectiveEnd)) break
                    if (!cand.isBefore(startBound)) {
                        emittedCount++
                        if (!cand.isBefore(rangeStart)) results.add(cand)
                    }
                    step++
                    guard++
                }
            }
        }
        return results.toList().sorted()
    }

    /**
     * Computes the next valid trigger epoch millis strictly after [nowMillis] for any alert/event
     * using calendar-date math in [timeZoneId] (DST-safe!).
     */
    fun computeNextOccurrenceTrigger(
        rule: RecurrenceRule,
        baseDate: LocalDate,
        baseTime: LocalTime,
        reminderOffsetMinutes: Int,
        nowMillis: Long,
        timeZoneId: String
    ): Long? {
        val zone = runCatching { ZoneId.of(timeZoneId) }.getOrDefault(ZoneId.systemDefault())
        val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
        val searchStart = if (baseDate.isAfter(today.minusDays(2))) baseDate else today.minusDays(2)
        val searchEnd = searchStart.plusYears(10)
        val offsetMs = reminderOffsetMinutes.coerceAtLeast(0).toLong() * 60_000L

        val dates = generateDatesInRange(
            rule = rule,
            anchorDate = baseDate,
            rangeStart = searchStart,
            rangeEnd = searchEnd
        )
        for (d in dates) {
            val eventMs = ZonedDateTime.of(d, baseTime, zone).toInstant().toEpochMilli()
            val triggerMs = eventMs - offsetMs
            if (triggerMs > nowMillis) return triggerMs
        }
        return null
    }

    /**
     * Expands calendar events and Block Time entries into visible occurrences within
     * [rangeStartMillis, rangeEndMillis] with zero duplicates and full exception/tombstone support.
     */
    fun expandEventsInRange(
        events: List<CalendarEventEntity>,
        rangeStartMillis: Long,
        rangeEndMillis: Long,
        timeZoneId: String
    ): List<CalendarEventEntity> {
        val zone = runCatching { ZoneId.of(timeZoneId) }.getOrDefault(ZoneId.systemDefault())
        val rangeStartDate = Instant.ofEpochMilli(rangeStartMillis).atZone(zone).toLocalDate()
        val rangeEndDate = Instant.ofEpochMilli(rangeEndMillis).atZone(zone).toLocalDate()

        val deletedKeys = events
            .filter { it.isDeletedOccurrence }
            .mapNotNull { ev -> ev.recurrenceSeriesId?.let { sid -> ev.exceptionOriginalDateIso?.let { iso -> "$sid|$iso" } } }
            .toSet()

        val overrideKeys = events
            .filter { it.isExceptionOverride && !it.isDeletedOccurrence }
            .mapNotNull { ev -> ev.recurrenceSeriesId?.let { sid -> ev.exceptionOriginalDateIso?.let { iso -> "$sid|$iso" } } }
            .toSet()

        val out = mutableListOf<CalendarEventEntity>()
        val seenKeys = mutableSetOf<String>()

        for (event in events) {
            if (event.isDeletedOccurrence) continue
            val type = RecurrenceType.fromId(event.recurrenceType)
            if (type == RecurrenceType.NONE || event.isExceptionOverride) {
                if (event.endEpochMillis >= rangeStartMillis && event.startEpochMillis <= rangeEndMillis) {
                    val dateIso = Instant.ofEpochMilli(event.startEpochMillis).atZone(zone).toLocalDate().toString()
                    val dedupKey = "single|${event.id}|$dateIso|${event.startEpochMillis}"
                    if (seenKeys.add(dedupKey)) out.add(event)
                }
                continue
            }

            val startZdt = Instant.ofEpochMilli(event.startEpochMillis).atZone(zone)
            val anchorDate = event.recurrenceStartDateIso
                ?.takeIf { it.isNotBlank() }
                ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
                ?: startZdt.toLocalDate()
            val startTime = startZdt.toLocalTime()
            val durationMinutes = ChronoUnit.MINUTES.between(
                Instant.ofEpochMilli(event.startEpochMillis),
                Instant.ofEpochMilli(event.endEpochMillis)
            ).coerceAtLeast(15L)

            val endDateIso = event.recurrenceEndDateIso?.takeIf { it.isNotBlank() }
                ?: event.recurrenceEndEpochMillis?.let {
                    Instant.ofEpochMilli(it).atZone(zone).toLocalDate().toString()
                }

            val rule = RecurrenceRule(
                type = event.recurrenceType,
                interval = event.recurrenceInterval.coerceAtLeast(1),
                unit = event.recurrenceUnit.ifBlank { "DAY" },
                weekdaysCsv = event.recurrenceWeekdaysCsv,
                startDateIso = anchorDate.toString(),
                endDateIso = endDateIso,
                missingDayPolicy = event.recurrenceMissingDayPolicy,
                ordinal = event.recurrenceOrdinal
            )

            // Search starting 1 day earlier so overnight blocks crossing midnight appear properly
            val dates = generateDatesInRange(
                rule = rule,
                anchorDate = anchorDate,
                rangeStart = rangeStartDate.minusDays(1),
                rangeEnd = rangeEndDate,
                maxOccurrences = event.recurrenceCount
            )

            for (date in dates) {
                val dateIso = date.toString()
                val seriesKey = event.recurrenceSeriesId?.let { "$it|$dateIso" }
                if (seriesKey != null && (seriesKey in deletedKeys || seriesKey in overrideKeys)) continue

                val occStartZdt = ZonedDateTime.of(date, startTime, zone)
                val occStart = occStartZdt.toInstant().toEpochMilli()
                val occEnd = occStartZdt.plusMinutes(durationMinutes).toInstant().toEpochMilli()
                if (occEnd < rangeStartMillis || occStart > rangeEndMillis) continue

                val dedupKey = seriesKey ?: "series|${event.id}|$dateIso"
                if (seenKeys.add(dedupKey)) {
                    out.add(
                        event.copy(
                            startEpochMillis = occStart,
                            endEpochMillis = occEnd,
                            exceptionOriginalDateIso = if (event.recurrenceSeriesId != null) dateIso else event.exceptionOriginalDateIso
                        )
                    )
                }
            }
        }
        return out.sortedBy { it.startEpochMillis }
    }

    fun dateIsoFromMillis(millis: Long, timeZoneId: String): String {
        val zone = runCatching { ZoneId.of(timeZoneId) }.getOrDefault(ZoneId.systemDefault())
        return Instant.ofEpochMilli(millis).atZone(zone).toLocalDate().toString()
    }
}
