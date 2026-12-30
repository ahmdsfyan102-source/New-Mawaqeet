package com.example.platform

import com.example.data.local.QuietHoursPeriodEntity
import java.time.Instant
import java.time.ZoneId

/**
 * Pure time-boundary evaluator for multiple user-customizable Quiet Hours periods.
 * Correctly handles:
 * - Normal same-day periods (e.g. 13:00–15:00)
 * - Overnight periods crossing midnight (e.g. 22:00–06:00)
 * - Overlapping and adjacent periods (merged into continuous [start, end) ranges on [0, 1440))
 * - Full-day periods where start == end
 * - Time-zone changes cleanly via [timeZoneId]
 */
object QuietHoursEvaluator {

    data class MinuteRange(val startMin: Int, val endMinExclusive: Int)

    fun parseMinutes(hhmm: String): Int? {
        val parts = hhmm.trim().split(':')
        if (parts.size < 2) return null
        val h = parts[0].toIntOrNull() ?: return null
        val m = parts[1].toIntOrNull() ?: return null
        return if (h in 0..23 && m in 0..59) h * 60 + m else null
    }

    /** Expands a single HH:mm..HH:mm period into 1 or 2 normalized half-open intervals in [0, 1440]. */
    fun expandPeriod(startStr: String, endStr: String): List<MinuteRange> {
        val s = parseMinutes(startStr) ?: return emptyList()
        val e = parseMinutes(endStr) ?: return emptyList()
        return when {
            s == e -> listOf(MinuteRange(0, 1440)) // full 24h quiet window
            s < e -> listOf(MinuteRange(s, e))
            else -> buildList {
                if (s < 1440) add(MinuteRange(s, 1440))
                if (e > 0) add(MinuteRange(0, e))
            }
        }
    }

    /** Merges all enabled periods into sorted, non-overlapping effective daily intervals. */
    fun mergeEffectiveRanges(periods: List<QuietHoursPeriodEntity>): List<MinuteRange> {
        val raw = periods
            .filter { it.isEnabled }
            .flatMap { expandPeriod(it.startTime, it.endTime) }
            .sortedWith(compareBy({ it.startMin }, { it.endMinExclusive }))
        if (raw.isEmpty()) return emptyList()

        val merged = mutableListOf<MinuteRange>()
        var current = raw.first()
        for (i in 1 until raw.size) {
            val next = raw[i]
            if (next.startMin <= current.endMinExclusive) {
                current = MinuteRange(current.startMin, maxOf(current.endMinExclusive, next.endMinExclusive))
            } else {
                merged += current
                current = next
            }
        }
        merged += current
        return merged
    }

    /** Returns true if [nowInstant] falls inside any enabled period in [timeZoneId]. */
    fun isInQuietHours(
        periods: List<QuietHoursPeriodEntity>,
        timeZoneId: String,
        nowInstant: Instant = Instant.now()
    ): Boolean {
        val merged = mergeEffectiveRanges(periods)
        if (merged.isEmpty()) return false
        val zone = runCatching { ZoneId.of(timeZoneId) }.getOrDefault(ZoneId.systemDefault())
        val zoned = nowInstant.atZone(zone)
        val cur = zoned.hour * 60 + zoned.minute
        return merged.any { cur in it.startMin until it.endMinExclusive }
    }

    fun isOvernight(startStr: String, endStr: String): Boolean {
        val s = parseMinutes(startStr) ?: return false
        val e = parseMinutes(endStr) ?: return false
        return s > e
    }
}
