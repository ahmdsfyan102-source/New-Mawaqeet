package com.example.ui.screens.calendar

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.example.data.local.CalendarEventEntity
import com.example.domain.calendar.HijriCalendar
import com.example.domain.calendar.TimeBlockLayoutEngine
import com.example.domain.format.FormatUtils
import com.example.ui.components.MawaqeetCard
import com.example.ui.theme.ContrastUtils
import com.example.ui.theme.LocalMawaqeetTokens
import com.example.ui.theme.accentColorByKey
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.util.TimeZone

/**
 * Pure calendar-grid date helpers for Block Time Weekly, Monthly, and Yearly views.
 */
object BlockTimeDateHelpers {
    fun weekDayOrder(weekStartDay: Int): List<Int> {
        val base = listOf(1, 2, 3, 4, 5, 6, 7) // java.time 1=Mon..7=Sun
        val startIdx = base.indexOf(weekStartDay).coerceAtLeast(0)
        return base.drop(startIdx) + base.take(startIdx)
    }

    fun weekDatesFor(anchorDate: LocalDate, weekStartDay: Int): List<LocalDate> {
        val order = weekDayOrder(weekStartDay)
        val offset = order.indexOf(anchorDate.dayOfWeek.value).coerceAtLeast(0)
        val startOfWeek = anchorDate.minusDays(offset.toLong())
        return (0L until 7L).map { startOfWeek.plusDays(it) }
    }

    fun monthGridDates(yearMonth: YearMonth, weekStartDay: Int): List<LocalDate> {
        val order = weekDayOrder(weekStartDay)
        val firstOfMonth = yearMonth.atDay(1)
        val leadOffset = order.indexOf(firstOfMonth.dayOfWeek.value).coerceAtLeast(0)
        val gridStart = firstOfMonth.minusDays(leadOffset.toLong())
        val neededCells = leadOffset + yearMonth.lengthOfMonth()
        val rows = ((neededCells + 6) / 7).coerceIn(4, 6)
        return (0L until (rows * 7).toLong()).map { gridStart.plusDays(it) }
    }

    fun eventsForDate(events: List<CalendarEventEntity>, date: LocalDate, zoneId: ZoneId): List<CalendarEventEntity> {
        val dayStart = date.atStartOfDay(zoneId).toInstant().toEpochMilli()
        val dayEnd = date.plusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli()
        return events
            .filter { it.endEpochMillis > dayStart && it.startEpochMillis < dayEnd }
            .sortedBy { it.startEpochMillis }
    }

    fun localDateFromMillis(millis: Long, tz: TimeZone): LocalDate =
        Instant.ofEpochMilli(millis).atZone(ZoneId.of(tz.id)).toLocalDate()
}

/**
 * Redesigned Google-Calendar-inspired Block Time Weekly View:
 * - Real 7 day columns with aligned date headers & Today highlight
 * - Clear vertical hour axis
 * - Blocks positioned proportionally by start time and duration
 * - Overlapping blocks laid out side-by-side without hiding each other
 * - Tap a block to view/edit; tap an empty day/hour cell to create a new block at that slot
 */
@Composable
fun BlockTimeWeeklyView(
    anchorMillis: Long,
    selectedDayMillis: Long,
    weekStartDay: Int,
    startHour: Int,
    endHour: Int,
    events: List<CalendarEventEntity>,
    tz: TimeZone,
    use24Hour: Boolean,
    isDark: Boolean,
    onSelectDay: (Long) -> Unit,
    onClickEvent: (CalendarEventEntity) -> Unit,
    onCreateAtSlot: (startMillis: Long, endMillis: Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalMawaqeetTokens.current
    val zoneId = remember(tz.id) { ZoneId.of(tz.id) }
    val today = remember(tz.id) { LocalDate.now(zoneId) }
    val anchorDate = remember(anchorMillis, tz.id) { BlockTimeDateHelpers.localDateFromMillis(anchorMillis, tz) }
    val selectedDate = remember(selectedDayMillis, tz.id) { BlockTimeDateHelpers.localDateFromMillis(selectedDayMillis, tz) }
    val weekDates = remember(anchorDate, weekStartDay) { BlockTimeDateHelpers.weekDatesFor(anchorDate, weekStartDay) }

    val safeStart = startHour.coerceIn(0, 22)
    val safeEnd = endHour.coerceIn(safeStart + 1, 24)
    val visibleHours = safeEnd - safeStart
    val hourHeight = 52.dp
    val timeAxisWidth = 46.dp
    val minColWidth = 86.dp

    val horizontalScroll = rememberScrollState()
    val verticalScroll = rememberScrollState()

    Column(modifier = modifier.testTag("blocktime_weekly_view")) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val availableForDays = (maxWidth - timeAxisWidth).coerceAtLeast(minColWidth * 3)
            val colWidth = maxOf(minColWidth, availableForDays / 7f)

            Column(modifier = Modifier.fillMaxSize()) {
                // Sticky day column headers synced horizontally with timeline
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surface)
                        .border(1.dp, tokens.cardBorderColor, RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp))
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Spacer(modifier = Modifier.width(timeAxisWidth))
                    Row(modifier = Modifier.horizontalScroll(horizontalScroll)) {
                        weekDates.forEach { date ->
                            val isToday = date == today
                            val isSelected = date == selectedDate
                            val dayMs = date.atStartOfDay(zoneId).toInstant().toEpochMilli()
                            Column(
                                modifier = Modifier
                                    .width(colWidth)
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(
                                        when {
                                            isToday -> tokens.gold.copy(alpha = 0.22f)
                                            isSelected -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                                            else -> Color.Transparent
                                        }
                                    )
                                    .clickable { onSelectDay(dayMs) }
                                    .padding(vertical = 4.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                Text(
                                    text = HijriCalendar.weekdayShortAr(date.dayOfWeek.value),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isToday) tokens.goldText else tokens.secondaryText
                                )
                                Box(
                                    modifier = Modifier
                                        .size(24.dp)
                                        .clip(CircleShape)
                                        .background(if (isToday) tokens.gold else Color.Transparent),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = FormatUtils.ltr(date.dayOfMonth.toString()),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (isToday || isSelected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (isToday) ContrastUtils.onColor(tokens.gold) else MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }
                }

                // Scrollable time grid
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(verticalScroll)
                        .padding(bottom = 96.dp)
                ) {
                    // Fixed Time Axis
                    Column(modifier = Modifier.width(timeAxisWidth)) {
                        for (h in safeStart until safeEnd) {
                            Box(
                                modifier = Modifier
                                    .height(hourHeight)
                                    .fillMaxWidth(),
                                contentAlignment = Alignment.TopCenter
                            ) {
                                Text(
                                    text = FormatUtils.formatHourMinute(h, 0, use24Hour),
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    color = tokens.secondaryText,
                                    maxLines = 1,
                                    modifier = Modifier.padding(top = 2.dp)
                                )
                            }
                        }
                    }

                    // 7 Horizontally scrollable day columns
                    Row(modifier = Modifier.horizontalScroll(horizontalScroll)) {
                        weekDates.forEach { date ->
                            val dayStartMs = date.atStartOfDay(zoneId).toInstant().toEpochMilli()
                            val dayEvents = remember(events, dayStartMs) {
                                BlockTimeDateHelpers.eventsForDate(events, date, zoneId)
                            }
                            val positioned = remember(dayEvents, dayStartMs) {
                                TimeBlockLayoutEngine.layoutDay(dayEvents, dayStartMs)
                            }
                            val isToday = date == today

                            Box(
                                modifier = Modifier
                                    .width(colWidth)
                                    .height(hourHeight * visibleHours)
                                    .background(if (isToday) tokens.gold.copy(alpha = 0.04f) else Color.Transparent)
                                    .border(width = 0.5.dp, color = tokens.cardBorderColor)
                            ) {
                                // Clickable empty hour slots
                                Column(modifier = Modifier.fillMaxSize()) {
                                    for (h in safeStart until safeEnd) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(hourHeight)
                                                .border(0.5.dp, tokens.cardBorderColor.copy(alpha = 0.55f))
                                                .clickable {
                                                    val sMs = date.atTime(h, 0).atZone(zoneId).toInstant().toEpochMilli()
                                                    val eMs = sMs + 3_600_000L
                                                    onSelectDay(dayStartMs)
                                                    onCreateAtSlot(sMs, eMs)
                                                }
                                        )
                                    }
                                }

                                // Positioned blocks inside day column
                                val minMinute = safeStart * 60
                                positioned.forEach { block ->
                                    val sMin = (block.startMinutesOfDay - minMinute).coerceAtLeast(0)
                                    val eMin = (block.endMinutesOfDay - minMinute).coerceAtMost(visibleHours * 60)
                                    if (eMin <= 0 || sMin >= visibleHours * 60) return@forEach

                                    val laneWidth = (colWidth - 2.dp) / block.totalColumns.coerceAtLeast(1)
                                    val topDp = hourHeight * (sMin / 60f)
                                    val heightDp = (hourHeight * ((eMin - sMin) / 60f)).coerceAtLeast(24.dp)
                                    val bg = accentColorByKey(block.event.effectiveColorKey).resolve(isDark)
                                    val fg = ContrastUtils.onColor(bg)
                                    val isRecurring = block.event.recurrenceType != "NONE" || !block.event.recurrenceSeriesId.isNullOrBlank()

                                    Box(
                                        modifier = Modifier
                                            .zIndex(2f)
                                            .offset(x = laneWidth * block.columnIndex + 1.dp, y = topDp)
                                            .width((laneWidth - 2.dp).coerceAtLeast(24.dp))
                                            .height(heightDp)
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(bg)
                                            .clickable { onClickEvent(block.event) }
                                            .padding(horizontal = 4.dp, vertical = 2.dp)
                                            .testTag("weekly_block_${block.event.id}")
                                    ) {
                                        Column {
                                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                                if (isRecurring) {
                                                    Icon(
                                                        Icons.Rounded.Repeat,
                                                        contentDescription = "متكرر",
                                                        tint = fg.copy(alpha = 0.9f),
                                                        modifier = Modifier.size(10.dp)
                                                    )
                                                }
                                                Text(
                                                    text = block.event.title,
                                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                                    fontWeight = FontWeight.Bold,
                                                    color = fg,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            if (heightDp >= 36.dp) {
                                                Text(
                                                    text = FormatUtils.formatTime(block.event.startEpochMillis, tz.id, use24Hour),
                                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                                    color = fg.copy(alpha = 0.88f),
                                                    maxLines = 1
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Redesigned Google-Calendar-inspired Block Time Monthly View:
 * - 7 properly aligned weekday columns
 * - Blocks shown directly inside date cells with inherited/overridden category colors
 * - Overflow "+N" badge opening a full day-blocks modal dialog
 * - Tap date to select/open day details or add a block
 */
@Composable
fun BlockTimeMonthlyView(
    anchorMillis: Long,
    selectedDayMillis: Long,
    weekStartDay: Int,
    events: List<CalendarEventEntity>,
    tz: TimeZone,
    use24Hour: Boolean,
    isDark: Boolean,
    onSelectDay: (Long) -> Unit,
    onClickEvent: (CalendarEventEntity) -> Unit,
    onAddBlockForDay: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalMawaqeetTokens.current
    val zoneId = remember(tz.id) { ZoneId.of(tz.id) }
    val today = remember(tz.id) { LocalDate.now(zoneId) }
    val anchorDate = remember(anchorMillis, tz.id) { BlockTimeDateHelpers.localDateFromMillis(anchorMillis, tz) }
    val selectedDate = remember(selectedDayMillis, tz.id) { BlockTimeDateHelpers.localDateFromMillis(selectedDayMillis, tz) }
    val yearMonth = remember(anchorDate) { YearMonth.from(anchorDate) }
    val gridDates = remember(yearMonth, weekStartDay) { BlockTimeDateHelpers.monthGridDates(yearMonth, weekStartDay) }
    val dayOrder = remember(weekStartDay) { BlockTimeDateHelpers.weekDayOrder(weekStartDay) }
    val weeks = remember(gridDates) { gridDates.chunked(7) }

    var overflowDate by remember { mutableStateOf<LocalDate?>(null) }

    if (overflowDate != null) {
        val d = overflowDate!!
        val dStart = d.atStartOfDay(zoneId).toInstant().toEpochMilli()
        val dayEvs = BlockTimeDateHelpers.eventsForDate(events, d, zoneId)
        AlertDialog(
            onDismissRequest = { overflowDate = null },
            title = { Text("كتل يوم ${FormatUtils.formatDateShortAr(dStart, tz.id)}") },
            text = {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (dayEvs.isEmpty()) {
                        item {
                            Text("لا توجد كتل زمنية في هذا اليوم.", style = MaterialTheme.typography.bodySmall, color = tokens.secondaryText)
                        }
                    } else {
                        items(dayEvs, key = { "${it.id}_${it.startEpochMillis}" }) { ev ->
                            val col = accentColorByKey(ev.effectiveColorKey).resolve(isDark)
                            MawaqeetCard(
                                onClick = {
                                    overflowDate = null
                                    onClickEvent(ev)
                                },
                                contentPadding = 10.dp
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Box(modifier = Modifier.width(4.dp).height(32.dp).clip(CircleShape).background(col))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(ev.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(
                                            "${FormatUtils.formatTime(ev.startEpochMillis, tz.id, use24Hour)} - ${FormatUtils.formatTime(ev.endEpochMillis, tz.id, use24Hour)}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = tokens.secondaryText
                                        )
                                    }
                                    if (ev.recurrenceType != "NONE" || !ev.recurrenceSeriesId.isNullOrBlank()) {
                                        Icon(Icons.Rounded.Repeat, contentDescription = "متكرر", tint = tokens.goldText, modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        overflowDate = null
                        onSelectDay(dStart)
                        onAddBlockForDay(dStart)
                    },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("إضافة كتلة")
                }
            },
            dismissButton = {
                TextButton(onClick = { overflowDate = null }, modifier = Modifier.heightIn(min = 48.dp)) { Text("إغلاق") }
            }
        )
    }

    Column(modifier = modifier.testTag("blocktime_monthly_view")) {
        // Weekday header row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp)
        ) {
            dayOrder.forEach { jtDow ->
                Text(
                    text = HijriCalendar.weekdayShortAr(jtDow),
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.secondaryText,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Month grid rows
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 96.dp)
                .clip(RoundedCornerShape(tokens.corners.medium))
                .border(1.dp, tokens.cardBorderColor, RoundedCornerShape(tokens.corners.medium))
        ) {
            weeks.forEach { week ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 84.dp)
                ) {
                    week.forEach { date ->
                        val inCurrentMonth = date.month == yearMonth.month
                        val isToday = date == today
                        val isSelected = date == selectedDate
                        val dayMs = date.atStartOfDay(zoneId).toInstant().toEpochMilli()
                        val dayEvs = remember(events, dayMs) { BlockTimeDateHelpers.eventsForDate(events, date, zoneId) }
                        val maxVisibleChips = 2
                        val overflowCount = (dayEvs.size - maxVisibleChips).coerceAtLeast(0)

                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .heightIn(min = 84.dp)
                                .background(
                                    when {
                                        isSelected -> tokens.gold.copy(alpha = 0.12f)
                                        !inCurrentMonth -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f)
                                        else -> MaterialTheme.colorScheme.surface
                                    }
                                )
                                .border(0.5.dp, tokens.cardBorderColor)
                                .clickable {
                                    onSelectDay(dayMs)
                                    overflowDate = date
                                }
                                .padding(horizontal = 2.dp, vertical = 3.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.CenterHorizontally)
                                    .size(22.dp)
                                    .clip(CircleShape)
                                    .background(if (isToday) tokens.gold else Color.Transparent),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = FormatUtils.ltr(date.dayOfMonth.toString()),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (isToday || isSelected) FontWeight.Bold else FontWeight.Medium,
                                    color = when {
                                        isToday -> ContrastUtils.onColor(tokens.gold)
                                        !inCurrentMonth -> tokens.secondaryText.copy(alpha = 0.55f)
                                        else -> MaterialTheme.colorScheme.onSurface
                                    }
                                )
                            }

                            dayEvs.take(maxVisibleChips).forEach { ev ->
                                val bg = accentColorByKey(ev.effectiveColorKey).resolve(isDark)
                                val fg = ContrastUtils.onColor(bg)
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(bg)
                                        .clickable { onClickEvent(ev) }
                                        .padding(horizontal = 3.dp, vertical = 1.dp)
                                ) {
                                    Text(
                                        text = ev.title,
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, lineHeight = 11.sp),
                                        color = fg,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            if (overflowCount > 0) {
                                Text(
                                    text = FormatUtils.ltr("+$overflowCount"),
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                    color = tokens.goldText,
                                    fontWeight = FontWeight.Bold,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { overflowDate = date }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Redesigned Google-Calendar-inspired Block Time Yearly View:
 * - All 12 mini-calendar months arranged in a responsive grid
 * - Dates with blocks clearly highlighted with indicator dots/badges
 * - Tap any month card to open its full Monthly view
 */
@Composable
fun BlockTimeYearlyView(
    year: Int,
    weekStartDay: Int,
    events: List<CalendarEventEntity>,
    tz: TimeZone,
    isDark: Boolean,
    onPickMonth: (Int) -> Unit, // 0-indexed month (0..11)
    modifier: Modifier = Modifier
) {
    val tokens = LocalMawaqeetTokens.current
    val zoneId = remember(tz.id) { ZoneId.of(tz.id) }
    val today = remember(tz.id) { LocalDate.now(zoneId) }
    val dayOrder = remember(weekStartDay) { BlockTimeDateHelpers.weekDayOrder(weekStartDay) }

    // Precompute map of LocalDate -> first event accent color for fast rendering of 365+ cells
    val datesWithBlocks = remember(events, year, zoneId) {
        val map = mutableMapOf<LocalDate, MutableList<String>>()
        for (ev in events) {
            val s = Instant.ofEpochMilli(ev.startEpochMillis).atZone(zoneId).toLocalDate()
            val e = Instant.ofEpochMilli((ev.endEpochMillis - 1L).coerceAtLeast(ev.startEpochMillis)).atZone(zoneId).toLocalDate()
            var d = s
            var guard = 0
            while (!d.isAfter(e) && guard < 60) {
                if (d.year == year) {
                    map.getOrPut(d) { mutableListOf() }.add(ev.effectiveColorKey)
                }
                d = d.plusDays(1)
                guard++
            }
        }
        map
    }

    BoxWithConstraints(modifier = modifier.testTag("blocktime_yearly_view")) {
        val columns = if (maxWidth >= 600.dp) 3 else 2
        val monthIndices = (0..11).toList()

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 100.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(monthIndices.chunked(columns)) { rowMonths ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    rowMonths.forEach { monthIdx ->
                        val ym = YearMonth.of(year, monthIdx + 1)
                        val grid = remember(ym, weekStartDay) { BlockTimeDateHelpers.monthGridDates(ym, weekStartDay) }
                        val monthBlockCount = remember(datesWithBlocks, ym) {
                            (1..ym.lengthOfMonth()).count { datesWithBlocks.containsKey(ym.atDay(it)) }
                        }
                        val monthName = HijriCalendar.gregorianMonthNamesAr[monthIdx]

                        MawaqeetCard(
                            onClick = { onPickMonth(monthIdx) },
                            contentPadding = 8.dp,
                            modifier = Modifier.weight(1f).testTag("yearly_month_$monthIdx")
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = monthName,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = if (today.year == year && today.monthValue == monthIdx + 1) tokens.goldText else MaterialTheme.colorScheme.onSurface
                                )
                                if (monthBlockCount > 0) {
                                    Text(
                                        text = FormatUtils.ltr("$monthBlockCount"),
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                        color = tokens.goldText,
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(tokens.gold.copy(alpha = 0.18f))
                                            .padding(horizontal = 6.dp, vertical = 1.dp)
                                    )
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            Row(modifier = Modifier.fillMaxWidth()) {
                                dayOrder.forEach { jtDow ->
                                    Text(
                                        text = HijriCalendar.weekdayShortAr(jtDow).take(1),
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                        color = tokens.secondaryText,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                            Spacer(Modifier.height(2.dp))
                            grid.chunked(7).forEach { week ->
                                Row(modifier = Modifier.fillMaxWidth()) {
                                    week.forEach { date ->
                                        val inMonth = date.month == ym.month
                                        val isToday = date == today
                                        val blockColors = if (inMonth) datesWithBlocks[date] else null
                                        Box(
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(18.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            if (inMonth) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(16.dp)
                                                        .clip(CircleShape)
                                                        .background(
                                                            when {
                                                                isToday -> tokens.gold
                                                                blockColors != null -> accentColorByKey(blockColors.first()).resolve(isDark).copy(alpha = 0.25f)
                                                                else -> Color.Transparent
                                                            }
                                                        ),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Text(
                                                        text = FormatUtils.ltr(date.dayOfMonth.toString()),
                                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp),
                                                        fontWeight = if (isToday || blockColors != null) FontWeight.Bold else FontWeight.Normal,
                                                        color = if (isToday) ContrastUtils.onColor(tokens.gold) else MaterialTheme.colorScheme.onSurface
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    repeat(columns - rowMonths.size) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}
