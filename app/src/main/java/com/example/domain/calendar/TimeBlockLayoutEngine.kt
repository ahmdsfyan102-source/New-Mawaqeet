package com.example.domain.calendar

import com.example.data.local.CalendarEventEntity
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

/**
 * Timezone- and DST-aware helpers for Time Block layout and gesture calculations.
 * Strictly avoids assuming every day has 86,400,000 ms so spring-forward (23h)
 * and fall-back (25h) days in zones such as Africa/Cairo or America/New_York
 * preserve wall-clock times and real elapsed durations accurately.
 */
object TimeBlockTimeMath {
    fun resolveLocalDateTimeMillis(date: LocalDate, hour: Int, minute: Int, zoneId: ZoneId): Long {
        val h = hour.coerceIn(0, 23)
        val m = minute.coerceIn(0, 59)
        // ZonedDateTime.of(LocalDateTime, ZoneId) deterministically resolves DST gaps forward
        // and DST overlaps to the earlier valid offset.
        return ZonedDateTime.of(LocalDateTime.of(date, LocalTime.of(h, m)), zoneId)
            .toInstant()
            .toEpochMilli()
    }

    fun resolveLocalDateTimeMillis(date: LocalDate, time: LocalTime, zoneId: ZoneId): Long =
        resolveLocalDateTimeMillis(date, time.hour, time.minute, zoneId)

    fun resolveMinuteOfDayMillis(date: LocalDate, minuteOfDay: Int, zoneId: ZoneId): Long {
        if (minuteOfDay >= 1440) {
            val extraDays = minuteOfDay / 1440
            val rem = minuteOfDay % 1440
            return resolveLocalDateTimeMillis(date.plusDays(extraDays.toLong()), rem / 60, rem % 60, zoneId)
        }
        val clamped = minuteOfDay.coerceIn(0, 1439)
        return resolveLocalDateTimeMillis(date, clamped / 60, clamped % 60, zoneId)
    }

    fun dayStartMillis(date: LocalDate, zoneId: ZoneId): Long =
        date.atStartOfDay(zoneId).toInstant().toEpochMilli()

    fun nextDayStartMillis(date: LocalDate, zoneId: ZoneId): Long =
        date.plusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli()

    fun nextDayStartMillis(dayStartMillis: Long, zoneId: ZoneId): Long {
        val localDate = Instant.ofEpochMilli(dayStartMillis).atZone(zoneId).toLocalDate()
        return nextDayStartMillis(localDate, zoneId)
    }

    fun localMinuteOfDay(epochMillis: Long, date: LocalDate, zoneId: ZoneId): Int {
        val zdt = Instant.ofEpochMilli(epochMillis).atZone(zoneId)
        return when {
            zdt.toLocalDate().isBefore(date) -> 0
            zdt.toLocalDate().isAfter(date) -> 1440
            else -> (zdt.hour * 60 + zdt.minute).coerceIn(0, 1439)
        }
    }

    fun formatDurationAr(minutes: Int): String {
        val safe = minutes.coerceAtLeast(1)
        val h = safe / 60
        val m = safe % 60
        return when {
            h > 0 && m > 0 -> "$h س $m د"
            h > 0 -> "$h س"
            else -> "$m د"
        }
    }
}

data class PositionedTimeBlock(
    val event: CalendarEventEntity,
    val startMinutesOfDay: Int,
    val endMinutesOfDay: Int,
    val columnIndex: Int,
    val totalColumns: Int
)

/**
 * Computes side-by-side column layouts for overlapping, partially overlapping,
 * and simultaneous Time Blocks so no event is ever hidden behind another.
 * Uses DST-aware wall-clock minutes of day when [zoneId] is supplied.
 */
object TimeBlockLayoutEngine {
    fun layoutDay(
        events: List<CalendarEventEntity>,
        dayStartMillis: Long,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): List<PositionedTimeBlock> {
        if (events.isEmpty()) return emptyList()
        val date = Instant.ofEpochMilli(dayStartMillis).atZone(zoneId).toLocalDate()
        val zoneMidnight = TimeBlockTimeMath.dayStartMillis(date, zoneId)
        val isAlignedToZoneMidnight = dayStartMillis == zoneMidnight
        val actualDayStart = if (isAlignedToZoneMidnight) zoneMidnight else dayStartMillis
        val actualDayEnd = if (isAlignedToZoneMidnight) {
            TimeBlockTimeMath.nextDayStartMillis(date, zoneId)
        } else {
            dayStartMillis + 86_400_000L
        }

        data class Span(
            val event: CalendarEventEntity,
            val startMin: Int,
            val endMin: Int,
            var col: Int = 0
        )

        val spans = events.mapNotNull { ev ->
            if (ev.endEpochMillis <= actualDayStart || ev.startEpochMillis >= actualDayEnd) return@mapNotNull null
            if (!isAlignedToZoneMidnight) {
                val startMin = (((ev.startEpochMillis - actualDayStart) / 60_000L).toInt()).coerceIn(0, 1439)
                val endMin = (((ev.endEpochMillis - actualDayStart) / 60_000L).toInt()).coerceIn(startMin + 15, 1440)
                return@mapNotNull Span(ev, startMin, endMin)
            }
            val startMin = TimeBlockTimeMath.localMinuteOfDay(ev.startEpochMillis, date, zoneId).coerceIn(0, 1439)
            val rawEndMin = TimeBlockTimeMath.localMinuteOfDay(ev.endEpochMillis, date, zoneId)
            val endMin = if (ev.endEpochMillis >= actualDayEnd) {
                1440
            } else {
                val wallEnd = if (rawEndMin <= startMin) {
                    val elapsedMin = ChronoUnit.MINUTES.between(
                        Instant.ofEpochMilli(ev.startEpochMillis.coerceAtLeast(actualDayStart)),
                        Instant.ofEpochMilli(ev.endEpochMillis.coerceAtMost(actualDayEnd))
                    ).toInt().coerceAtLeast(15)
                    startMin + elapsedMin
                } else rawEndMin
                wallEnd.coerceIn(startMin + 15, 1440)
            }
            Span(ev, startMin, endMin)
        }.sortedWith(compareBy({ it.startMin }, { -(it.endMin - it.startMin) }))

        if (spans.isEmpty()) return emptyList()

        // Group into connected overlapping clusters
        val result = mutableListOf<PositionedTimeBlock>()
        var cluster = mutableListOf<Span>()
        var clusterMaxEnd = -1

        fun flushCluster(items: List<Span>) {
            val colEndTimes = mutableListOf<Int>()
            for (item in items) {
                val freeCol = colEndTimes.indexOfFirst { it <= item.startMin }
                if (freeCol >= 0) {
                    item.col = freeCol
                    colEndTimes[freeCol] = item.endMin
                } else {
                    item.col = colEndTimes.size
                    colEndTimes.add(item.endMin)
                }
            }
            val totalCols = colEndTimes.size.coerceAtLeast(1)
            for (item in items) {
                result.add(
                    PositionedTimeBlock(
                        event = item.event,
                        startMinutesOfDay = item.startMin,
                        endMinutesOfDay = item.endMin,
                        columnIndex = item.col,
                        totalColumns = totalCols
                    )
                )
            }
        }

        for (span in spans) {
            if (cluster.isEmpty() || span.startMin < clusterMaxEnd) {
                cluster.add(span)
                if (span.endMin > clusterMaxEnd) clusterMaxEnd = span.endMin
            } else {
                flushCluster(cluster)
                cluster = mutableListOf(span)
                clusterMaxEnd = span.endMin
            }
        }
        if (cluster.isNotEmpty()) flushCluster(cluster)
        return result
    }
}
