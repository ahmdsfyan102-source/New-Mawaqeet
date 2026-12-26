package com.example.domain.calendar

import com.example.data.local.CalendarEventEntity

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
 */
object TimeBlockLayoutEngine {
    fun layoutDay(events: List<CalendarEventEntity>, dayStartMillis: Long): List<PositionedTimeBlock> {
        if (events.isEmpty()) return emptyList()
        val dayEndMillis = dayStartMillis + 86_400_000L

        data class Span(
            val event: CalendarEventEntity,
            val startMin: Int,
            val endMin: Int,
            var col: Int = 0
        )

        val spans = events.mapNotNull { ev ->
            if (ev.endEpochMillis <= dayStartMillis || ev.startEpochMillis >= dayEndMillis) return@mapNotNull null
            val startMin = (((ev.startEpochMillis.coerceAtLeast(dayStartMillis) - dayStartMillis) / 60_000L).toInt()).coerceIn(0, 1439)
            val endMin = (((ev.endEpochMillis.coerceAtMost(dayEndMillis) - dayStartMillis) / 60_000L).toInt()).coerceIn(startMin + 15, 1440)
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
