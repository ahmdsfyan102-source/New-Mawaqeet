package com.example.ui.screens.calendar

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.example.data.local.CalendarEventEntity
import com.example.domain.calendar.HijriCalendar
import com.example.domain.calendar.TimeBlockLayoutEngine
import com.example.domain.calendar.TimeBlockTimeMath
import com.example.domain.format.FormatUtils
import com.example.platform.HapticsHelper
import com.example.ui.components.MawaqeetCard
import com.example.ui.components.mawaqeetBottomClearance
import com.example.ui.theme.ContrastUtils
import com.example.ui.theme.LocalMawaqeetTokens
import com.example.ui.theme.accentColorByKey
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.util.TimeZone
import kotlin.math.roundToInt

/** Pure, unit-testable math for Time Block direct-manipulation gestures. */
object BlockGestureMath {
    const val SNAP_MINUTES = 15

    fun snapMinutes(raw: Float, minVal: Int, maxVal: Int, step: Int = SNAP_MINUTES): Int {
        val snapped = (raw / step).roundToInt() * step
        return snapped.coerceIn(minVal, maxVal)
    }

    /** Bidirectional drag-to-create range, never zero-length or negative. */
    fun resolveCreateRange(
        anchorMin: Int,
        pointerMin: Int,
        minMinute: Int,
        maxMinute: Int,
        step: Int = SNAP_MINUTES
    ): Pair<Int, Int> {
        val low = minOf(anchorMin, pointerMin).coerceIn(minMinute, (maxMinute - step).coerceAtLeast(minMinute))
        val high = maxOf(anchorMin, pointerMin).coerceAtLeast(low + step).coerceAtMost(maxMinute)
        return low to high
    }

    /** Move preserves original duration and clamps within visible day bounds. */
    fun resolveMove(
        originalStartMin: Int,
        durationMin: Int,
        deltaMinutes: Float,
        minMinute: Int,
        maxMinute: Int,
        step: Int = SNAP_MINUTES
    ): Pair<Int, Int> {
        val safeDur = durationMin.coerceAtLeast(step).coerceAtMost((maxMinute - minMinute).coerceAtLeast(step))
        val maxStart = (maxMinute - safeDur).coerceAtLeast(minMinute)
        val newStart = snapMinutes(originalStartMin + deltaMinutes, minMinute, maxStart, step)
        return newStart to (newStart + safeDur).coerceAtMost(maxMinute)
    }

    /** Bottom-edge resize keeps start time fixed and prevents invalid durations. */
    fun resolveBottomResize(
        originalStartMin: Int,
        originalEndMin: Int,
        deltaMinutes: Float,
        maxMinute: Int,
        step: Int = SNAP_MINUTES
    ): Int {
        val minEnd = (originalStartMin + step).coerceAtMost(maxMinute)
        return snapMinutes(originalEndMin + deltaMinutes, minEnd, maxMinute, step)
    }

    /** Cross-day column shift clamped to [0, dayCount - 1]. */
    fun resolveTargetDayIndex(
        originDayIndex: Int,
        deltaXPx: Float,
        columnWidthPx: Float,
        dayCount: Int = 7
    ): Int {
        if (columnWidthPx <= 1f || dayCount <= 1) return originDayIndex.coerceIn(0, (dayCount - 1).coerceAtLeast(0))
        val colShift = (deltaXPx / columnWidthPx).roundToInt()
        return (originDayIndex + colShift).coerceIn(0, dayCount - 1)
    }
}

/** Resolves a high-contrast background/foreground pair for colored Time Blocks in light & dark mode. */
fun resolveTimeBlockColors(colorKey: String, isDark: Boolean): Pair<Color, Color> {
    val raw = accentColorByKey(colorKey).resolve(isDark)
    // In dark mode, soften overly bright pastel fills so blocks stay harmonious with dark chrome,
    // while guaranteeing WCAG AA >= 4.5:1 contrast with the selected foreground.
    var bg = if (isDark && ContrastUtils.relativeLuminance(raw) > 0.42) {
        lerp(raw, Color(0xFF241B17), 0.38f)
    } else raw
    var fg = ContrastUtils.onColor(bg)
    if (ContrastUtils.contrastRatio(fg, bg) < 4.5) {
        val darkFillTarget = Color(0xFF1F1613)
        var step = 0.12f
        while (step <= 1f && ContrastUtils.contrastRatio(fg, bg) < 4.6) {
            bg = lerp(bg, darkFillTarget, step)
            fg = ContrastUtils.onColor(bg)
            step += 0.10f
        }
    }
    return bg to fg
}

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
        val dayStart = TimeBlockTimeMath.dayStartMillis(date, zoneId)
        val dayEnd = TimeBlockTimeMath.nextDayStartMillis(date, zoneId)
        return events
            .filter { it.endEpochMillis > dayStart && it.startEpochMillis < dayEnd }
            .sortedBy { it.startEpochMillis }
    }

    fun localDateFromMillis(millis: Long, tz: TimeZone): LocalDate =
        Instant.ofEpochMilli(millis).atZone(ZoneId.of(tz.id)).toLocalDate()
}

/**
 * Redesigned Block Time Weekly View with restored direct-manipulation gestures:
 * - Vertical-only day column separators (no horizontal hour grid lines or rectangular slot borders)
 * - Long-press & drag vertically on empty space to create a block (live start/end/duration preview)
 * - Long-press & drag an existing block to move it vertically across hours AND horizontally between days
 * - Bottom-edge resize handle on every block to adjust duration while keeping start time fixed
 * - Side-by-side overlap layout using DST-aware TimeBlockLayoutEngine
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
    hapticsEnabled: Boolean = true,
    onSelectDay: (Long) -> Unit,
    onClickEvent: (CalendarEventEntity) -> Unit,
    onCreateAtSlot: (startMillis: Long, endMillis: Long) -> Unit,
    onUpdateEventTimes: (CalendarEventEntity, Long, Long) -> Unit = { _, _, _ -> },
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val tokens = LocalMawaqeetTokens.current
    val density = LocalDensity.current
    val zoneId = remember(tz.id) { ZoneId.of(tz.id) }
    val today = remember(tz.id) { LocalDate.now(zoneId) }
    val anchorDate = remember(anchorMillis, tz.id) { BlockTimeDateHelpers.localDateFromMillis(anchorMillis, tz) }
    val selectedDate = remember(selectedDayMillis, tz.id) { BlockTimeDateHelpers.localDateFromMillis(selectedDayMillis, tz) }
    val weekDates = remember(anchorDate, weekStartDay) { BlockTimeDateHelpers.weekDatesFor(anchorDate, weekStartDay) }

    val safeStart = startHour.coerceIn(0, 22)
    val safeEnd = endHour.coerceIn(safeStart + 1, 24)
    val visibleHours = safeEnd - safeStart
    val minMinute = safeStart * 60
    val maxMinute = safeEnd * 60
    val hourHeight = 56.dp
    val hourHeightPx = with(density) { hourHeight.toPx() }
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val timeAxisWidth = 48.dp
    val minColWidth = 88.dp

    val horizontalScroll = rememberScrollState()
    val verticalScroll = rememberScrollState()

    // Active direct-manipulation states (suspend scrolling only while actively dragging)
    var createDayIndex by remember { mutableStateOf<Int?>(null) }
    var createAnchorMin by remember { mutableIntStateOf(0) }
    var createCurrentMin by remember { mutableIntStateOf(0) }

    var activeBlockKey by remember { mutableStateOf<String?>(null) }
    var activeBlockOriginDay by remember { mutableIntStateOf(0) }
    var activeBlockTargetDay by remember { mutableIntStateOf(0) }
    var activeBlockStartMin by remember { mutableIntStateOf(0) }
    var activeBlockEndMin by remember { mutableIntStateOf(0) }
    var activeDragX by remember { mutableFloatStateOf(0f) }
    var activeDragY by remember { mutableFloatStateOf(0f) }

    val gestureActive = createDayIndex != null || activeBlockKey != null

    Column(modifier = modifier.testTag("blocktime_weekly_view")) {
        Text(
            text = "اضغط مطولاً واسحب على الفراغ للإنشاء • اسحب الكتلة لنقلها بين الأوقات والأيام • اسحب الحافة السفلية لتغيير المدة",
            style = MaterialTheme.typography.labelSmall,
            color = tokens.secondaryText,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(bottom = 4.dp)
        )

        BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxWidth()) {
            val availableForDays = (maxWidth - timeAxisWidth).coerceAtLeast(minColWidth * 3)
            val colWidth = maxOf(minColWidth, availableForDays / 7f)
            val colWidthPx = with(density) { colWidth.toPx() }
            val dividerColor = tokens.cardBorderColor

            Column(modifier = Modifier.fillMaxSize()) {
                // Sticky day column headers synced horizontally with timeline
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surface)
                        .border(1.dp, dividerColor, RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp))
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Spacer(modifier = Modifier.width(timeAxisWidth))
                    Row(modifier = Modifier.horizontalScroll(horizontalScroll, enabled = !gestureActive)) {
                        weekDates.forEach { date ->
                            val isToday = date == today
                            val isSelected = date == selectedDate
                            val dayMs = TimeBlockTimeMath.dayStartMillis(date, zoneId)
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

                // Scrollable time grid (vertical-only column dividers; NO horizontal hour lines)
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(verticalScroll, enabled = !gestureActive)
                        .padding(bottom = mawaqeetBottomClearance(extra = 12.dp))
                ) {
                    // Fixed Time Axis (separated vertically from day columns)
                    Column(
                        modifier = Modifier
                            .width(timeAxisWidth)
                            .drawBehind {
                                drawLine(
                                    color = dividerColor,
                                    start = Offset(0f, 0f),
                                    end = Offset(0f, size.height),
                                    strokeWidth = 1.dp.toPx()
                                )
                            }
                    ) {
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

                    // 7 Horizontally scrollable day columns with vertical-only dividers
                    Row(modifier = Modifier.horizontalScroll(horizontalScroll, enabled = !gestureActive)) {
                        weekDates.forEachIndexed { dayIndex, date ->
                            val dayStartMs = TimeBlockTimeMath.dayStartMillis(date, zoneId)
                            val dayEvents = remember(events, dayStartMs, zoneId) {
                                BlockTimeDateHelpers.eventsForDate(events, date, zoneId)
                            }
                            val positioned = remember(dayEvents, dayStartMs, zoneId) {
                                TimeBlockLayoutEngine.layoutDay(dayEvents, dayStartMs, zoneId)
                            }
                            val isToday = date == today

                            Box(
                                modifier = Modifier
                                    .width(colWidth)
                                    .height(hourHeight * visibleHours)
                                    .background(if (isToday) tokens.gold.copy(alpha = 0.05f) else Color.Transparent)
                                    .drawBehind {
                                        // Vertical-only column edge divider (NO horizontal lines)
                                        drawLine(
                                            color = dividerColor.copy(alpha = 0.72f),
                                            start = Offset(size.width, 0f),
                                            end = Offset(size.width, size.height),
                                            strokeWidth = 0.75.dp.toPx()
                                        )
                                        drawLine(
                                            color = dividerColor.copy(alpha = 0.72f),
                                            start = Offset(0f, 0f),
                                            end = Offset(0f, size.height),
                                            strokeWidth = 0.75.dp.toPx()
                                        )
                                    }
                                    .pointerInput(dayIndex, dayStartMs, safeStart, safeEnd, hourHeightPx, zoneId) {
                                        detectDragGesturesAfterLongPress(
                                            onDragStart = { offset ->
                                                HapticsHelper.lightTap(context, hapticsEnabled)
                                                val rawMin = minMinute + (offset.y / hourHeightPx) * 60f
                                                val snappedStart = BlockGestureMath.snapMinutes(
                                                    rawMin, minMinute, (maxMinute - BlockGestureMath.SNAP_MINUTES).coerceAtLeast(minMinute)
                                                )
                                                createDayIndex = dayIndex
                                                createAnchorMin = snappedStart
                                                createCurrentMin = (snappedStart + 60).coerceAtMost(maxMinute)
                                            },
                                            onDragCancel = {
                                                createDayIndex = null
                                            },
                                            onDragEnd = {
                                                val activeIdx = createDayIndex
                                                val aMin = createAnchorMin
                                                val cMin = createCurrentMin
                                                createDayIndex = null
                                                if (activeIdx == dayIndex) {
                                                    val (low, high) = BlockGestureMath.resolveCreateRange(aMin, cMin, minMinute, maxMinute)
                                                    val sMs = TimeBlockTimeMath.resolveMinuteOfDayMillis(date, low, zoneId)
                                                    val eMs = TimeBlockTimeMath.resolveMinuteOfDayMillis(date, high, zoneId)
                                                    onSelectDay(dayStartMs)
                                                    onCreateAtSlot(sMs, eMs)
                                                }
                                            },
                                            onDrag = { change, _ ->
                                                change.consume()
                                                val pointerMin = minMinute + (change.position.y / hourHeightPx) * 60f
                                                createCurrentMin = BlockGestureMath.snapMinutes(pointerMin, minMinute, maxMinute)
                                            }
                                        )
                                    }
                                    .testTag("weekly_col_$dayIndex")
                            ) {
                                // Invisible hour hit targets for quick tap-to-create (no visible horizontal borders)
                                Column(modifier = Modifier.fillMaxSize()) {
                                    for (h in safeStart until safeEnd) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(hourHeight)
                                                .clickable {
                                                    val sMs = TimeBlockTimeMath.resolveLocalDateTimeMillis(date, h, 0, zoneId)
                                                    val eMs = TimeBlockTimeMath.resolveLocalDateTimeMillis(date, (h + 1).coerceAtMost(23), if (h >= 23) 59 else 0, zoneId)
                                                    onSelectDay(dayStartMs)
                                                    onCreateAtSlot(sMs, eMs)
                                                }
                                        )
                                    }
                                }

                                // Live drag-to-create preview block with start, end, and duration
                                if (createDayIndex == dayIndex) {
                                    val (low, high) = BlockGestureMath.resolveCreateRange(createAnchorMin, createCurrentMin, minMinute, maxMinute)
                                    val topDp = hourHeight * ((low - minMinute) / 60f)
                                    val heightDp = (hourHeight * ((high - low) / 60f)).coerceAtLeast(30.dp)
                                    Box(
                                        modifier = Modifier
                                            .zIndex(12f)
                                            .offset(x = 2.dp, y = topDp)
                                            .width((colWidth - 4.dp).coerceAtLeast(28.dp))
                                            .height(heightDp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(tokens.gold.copy(alpha = 0.30f))
                                            .border(1.5.dp, tokens.gold, RoundedCornerShape(8.dp))
                                            .padding(horizontal = 4.dp, vertical = 2.dp)
                                            .testTag("weekly_create_preview")
                                    ) {
                                        Column {
                                            Text(
                                                text = "${FormatUtils.formatHourMinute(low / 60, low % 60, use24Hour)}–${FormatUtils.formatHourMinute(high / 60, high % 60, use24Hour)}",
                                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                                fontWeight = FontWeight.Bold,
                                                color = tokens.goldText,
                                                maxLines = 1
                                            )
                                            if (heightDp >= 38.dp) {
                                                Text(
                                                    text = TimeBlockTimeMath.formatDurationAr(high - low),
                                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp),
                                                    color = tokens.goldText,
                                                    maxLines = 1
                                                )
                                            }
                                        }
                                    }
                                }

                                // Positioned blocks inside day column
                                positioned.forEach { block ->
                                    val bKey = "${block.event.id}_${block.event.startEpochMillis}"
                                    val isManipulated = activeBlockKey == bKey
                                    val previewStart = if (isManipulated) activeBlockStartMin else block.startMinutesOfDay
                                    val previewEnd = if (isManipulated) activeBlockEndMin else block.endMinutesOfDay

                                    val sMin = (previewStart - minMinute).coerceAtLeast(0)
                                    val eMin = (previewEnd - minMinute).coerceAtMost(visibleHours * 60)
                                    if (eMin <= 0 || sMin >= visibleHours * 60) return@forEach

                                    val dayShiftCols = if (isManipulated) (activeBlockTargetDay - activeBlockOriginDay) else 0
                                    val laneWidth = (colWidth - 2.dp) / block.totalColumns.coerceAtLeast(1)
                                    val topDp = hourHeight * (sMin / 60f)
                                    val heightDp = (hourHeight * ((eMin - sMin) / 60f)).coerceAtLeast(34.dp)
                                    val (bg, fg) = resolveTimeBlockColors(block.event.effectiveColorKey, isDark)
                                    val isRecurring = block.event.recurrenceType != "NONE" || !block.event.recurrenceSeriesId.isNullOrBlank()
                                    val origDurationMin = (block.endMinutesOfDay - block.startMinutesOfDay).coerceAtLeast(BlockGestureMath.SNAP_MINUTES)
                                    val liveDurationMin = (previewEnd - previewStart).coerceAtLeast(BlockGestureMath.SNAP_MINUTES)

                                    Box(
                                        modifier = Modifier
                                            .zIndex(if (isManipulated) 14f else 2f)
                                            .offset(
                                                x = laneWidth * block.columnIndex + 1.dp + colWidth * dayShiftCols,
                                                y = topDp
                                            )
                                            .width((laneWidth - 2.dp).coerceAtLeast(28.dp))
                                            .height(heightDp)
                                            .clip(RoundedCornerShape(7.dp))
                                            .background(if (isManipulated) bg.copy(alpha = 0.90f) else bg)
                                            .border(
                                                width = if (isManipulated) 2.dp else 0.dp,
                                                color = if (isManipulated) tokens.gold else Color.Transparent,
                                                shape = RoundedCornerShape(7.dp)
                                            )
                                            .clickable { onClickEvent(block.event) }
                                            .pointerInput(bKey, dayIndex, colWidthPx, hourHeightPx, safeStart, safeEnd, zoneId) {
                                                detectDragGesturesAfterLongPress(
                                                    onDragStart = {
                                                        HapticsHelper.lightTap(context, hapticsEnabled)
                                                        activeBlockKey = bKey
                                                        activeBlockOriginDay = dayIndex
                                                        activeBlockTargetDay = dayIndex
                                                        activeBlockStartMin = block.startMinutesOfDay
                                                        activeBlockEndMin = block.endMinutesOfDay
                                                        activeDragX = 0f
                                                        activeDragY = 0f
                                                    },
                                                    onDragCancel = {
                                                        activeBlockKey = null
                                                        activeDragX = 0f
                                                        activeDragY = 0f
                                                    },
                                                    onDragEnd = {
                                                        val tDayIdx = activeBlockTargetDay
                                                        val nStart = activeBlockStartMin
                                                        val nEnd = activeBlockEndMin
                                                        activeBlockKey = null
                                                        activeDragX = 0f
                                                        activeDragY = 0f
                                                        if (tDayIdx != dayIndex || nStart != block.startMinutesOfDay || nEnd != block.endMinutesOfDay) {
                                                            val targetDate = weekDates[tDayIdx.coerceIn(0, 6)]
                                                            val newStartMs = TimeBlockTimeMath.resolveMinuteOfDayMillis(targetDate, nStart, zoneId)
                                                            val newEndMs = TimeBlockTimeMath.resolveMinuteOfDayMillis(targetDate, nEnd, zoneId)
                                                            onUpdateEventTimes(block.event, newStartMs, newEndMs)
                                                        }
                                                    },
                                                    onDrag = { change, dragAmount ->
                                                        change.consume()
                                                        // Map physical drag delta into layout direction so dragging visually moves the block under the finger
                                                        activeDragX += if (isRtl) -dragAmount.x else dragAmount.x
                                                        activeDragY += dragAmount.y
                                                        val deltaMin = (activeDragY / hourHeightPx) * 60f
                                                        val (ns, ne) = BlockGestureMath.resolveMove(
                                                            block.startMinutesOfDay, origDurationMin, deltaMin, minMinute, maxMinute
                                                        )
                                                        activeBlockStartMin = ns
                                                        activeBlockEndMin = ne
                                                        activeBlockTargetDay = BlockGestureMath.resolveTargetDayIndex(
                                                            dayIndex, activeDragX, colWidthPx, weekDates.size
                                                        )
                                                    }
                                                )
                                            }
                                            .testTag("weekly_block_${block.event.id}")
                                    ) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .padding(start = 4.dp, end = 4.dp, top = 2.dp, bottom = 10.dp)
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                                            ) {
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
                                            if (heightDp >= 38.dp) {
                                                val timeLabel = if (isManipulated) {
                                                    "${FormatUtils.formatHourMinute(previewStart / 60, previewStart % 60, use24Hour)}–${FormatUtils.formatHourMinute(previewEnd / 60, previewEnd % 60, use24Hour)} (${TimeBlockTimeMath.formatDurationAr(liveDurationMin)})"
                                                } else {
                                                    FormatUtils.formatTime(block.event.startEpochMillis, tz.id, use24Hour)
                                                }
                                                Text(
                                                    text = timeLabel,
                                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp),
                                                    color = fg.copy(alpha = 0.9f),
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }

                                        // Accessible bottom-edge resize handle (fixed start time, live duration & snapping)
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.BottomCenter)
                                                .fillMaxWidth()
                                                .height(14.dp)
                                                .pointerInput(bKey, dayIndex, hourHeightPx, safeEnd, zoneId) {
                                                    detectVerticalDragGestures(
                                                        onDragStart = {
                                                            HapticsHelper.lightTap(context, hapticsEnabled)
                                                            activeBlockKey = bKey
                                                            activeBlockOriginDay = dayIndex
                                                            activeBlockTargetDay = dayIndex
                                                            activeBlockStartMin = block.startMinutesOfDay
                                                            activeBlockEndMin = block.endMinutesOfDay
                                                            activeDragY = 0f
                                                        },
                                                        onDragCancel = {
                                                            activeBlockKey = null
                                                            activeDragY = 0f
                                                        },
                                                        onDragEnd = {
                                                            val nStart = activeBlockStartMin
                                                            val nEnd = activeBlockEndMin
                                                            activeBlockKey = null
                                                            activeDragY = 0f
                                                            if (nEnd != block.endMinutesOfDay) {
                                                                val newStartMs = TimeBlockTimeMath.resolveMinuteOfDayMillis(date, nStart, zoneId)
                                                                val newEndMs = TimeBlockTimeMath.resolveMinuteOfDayMillis(date, nEnd, zoneId)
                                                                onUpdateEventTimes(block.event, newStartMs, newEndMs)
                                                            }
                                                        },
                                                        onVerticalDrag = { change, dragAmount ->
                                                            change.consume()
                                                            activeDragY += dragAmount
                                                            val deltaMin = (activeDragY / hourHeightPx) * 60f
                                                            activeBlockEndMin = BlockGestureMath.resolveBottomResize(
                                                                block.startMinutesOfDay,
                                                                block.endMinutesOfDay,
                                                                deltaMin,
                                                                maxMinute
                                                            )
                                                        }
                                                    )
                                                }
                                                .testTag("weekly_block_resize_${block.event.id}"),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .width(22.dp)
                                                    .height(3.dp)
                                                    .clip(CircleShape)
                                                    .background(fg.copy(alpha = 0.65f))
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
                        itemsIndexed(dayEvs, key = { idx, it -> "${it.id}_${it.startEpochMillis}_$idx" }) { _, ev ->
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

        // Month grid rows (events indexed once per month outside cell loop)
        val eventsByDate = remember(events, gridDates, zoneId) {
            val map = HashMap<LocalDate, MutableList<CalendarEventEntity>>()
            gridDates.forEach { d ->
                val list = BlockTimeDateHelpers.eventsForDate(events, d, zoneId)
                if (list.isNotEmpty()) map[d] = list.toMutableList()
            }
            map
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(bottom = mawaqeetBottomClearance(extra = 12.dp))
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
                        val dayMs = TimeBlockTimeMath.dayStartMillis(date, zoneId)
                        val dayEvs = eventsByDate[date].orEmpty()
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
                                .testTag("blocktime_month_cell_$date")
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
                                val (bg, fg) = resolveTimeBlockColors(ev.effectiveColorKey, isDark)
                                // Deliberately non-clickable so tapping anywhere inside the cell opens the day dialog
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(bg)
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
                                    modifier = Modifier.fillMaxWidth()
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
    val safeYear = year.coerceIn(1900, 2200)
    val zoneId = remember(tz.id) { ZoneId.of(tz.id) }
    val today = remember(tz.id) { LocalDate.now(zoneId) }
    val dayOrder = remember(weekStartDay) { BlockTimeDateHelpers.weekDayOrder(weekStartDay) }
    val density = LocalDensity.current

    // Compute per-date accent map off the UI thread to prevent jank or crashes in large years
    val datesWithBlocks by produceState<Map<LocalDate, String>>(
        initialValue = emptyMap(),
        events,
        safeYear,
        zoneId
    ) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            val map = HashMap<LocalDate, String>(256)
            for (ev in events) {
                val s = runCatching { Instant.ofEpochMilli(ev.startEpochMillis).atZone(zoneId).toLocalDate() }.getOrNull() ?: continue
                val endMs = (ev.endEpochMillis - 1L).coerceAtLeast(ev.startEpochMillis)
                val e = runCatching { Instant.ofEpochMilli(endMs).atZone(zoneId).toLocalDate() }.getOrNull() ?: s
                var d = s
                var guard = 0
                while (!d.isAfter(e) && guard < 31) {
                    if (d.year == safeYear && !map.containsKey(d)) {
                        map[d] = ev.effectiveColorKey
                    }
                    d = d.plusDays(1)
                    guard++
                }
            }
            map
        }
    }

    val goldColor = tokens.gold
    val goldOnColor = ContrastUtils.onColor(goldColor)
    val onSurfaceColor = MaterialTheme.colorScheme.onSurface
    val secondaryTextColor = tokens.secondaryText
    val dayLabelChars = remember(dayOrder) {
        dayOrder.map { HijriCalendar.weekdayShortAr(it).take(1) }
    }
    val monthGrids = remember(safeYear, weekStartDay) {
        (0..11).map { m ->
            val ym = YearMonth.of(safeYear, m + 1)
            ym to BlockTimeDateHelpers.monthGridDates(ym, weekStartDay)
        }
    }

    BoxWithConstraints(modifier = modifier.testTag("blocktime_yearly_view")) {
        val columns = if (maxWidth >= 600.dp) 3 else 2
        val monthIndices = remember { (0..11).toList() }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = mawaqeetBottomClearance(extra = 12.dp)),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(monthIndices.chunked(columns)) { rowMonths ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    rowMonths.forEach { monthIdx ->
                        val (ym, grid) = monthGrids[monthIdx]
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
                                    color = if (today.year == safeYear && today.monthValue == monthIdx + 1) tokens.goldText else onSurfaceColor
                                )
                                if (monthBlockCount > 0) {
                                    Text(
                                        text = FormatUtils.ltr("$monthBlockCount"),
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                        color = tokens.goldText,
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(goldColor.copy(alpha = 0.18f))
                                            .padding(horizontal = 6.dp, vertical = 1.dp)
                                    )
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            androidx.compose.foundation.Canvas(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(112.dp)
                            ) {
                                val cols = 7
                                val cellW = size.width / cols
                                val headerH = 14.dp.toPx()
                                val rowH = ((size.height - headerH) / 6f).coerceAtLeast(10f)

                                val headerPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                                    color = android.graphics.Color.argb(
                                        (secondaryTextColor.alpha * 255).toInt(),
                                        (secondaryTextColor.red * 255).toInt(),
                                        (secondaryTextColor.green * 255).toInt(),
                                        (secondaryTextColor.blue * 255).toInt()
                                    )
                                    textSize = with(density) { 8.5.sp.toPx() }
                                    textAlign = android.graphics.Paint.Align.CENTER
                                }
                                val dayPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                                    textSize = with(density) { 8.5.sp.toPx() }
                                    textAlign = android.graphics.Paint.Align.CENTER
                                }
                                val headerBaseline = headerH * 0.72f
                                for (c in 0 until cols) {
                                    val cx = size.width - (c + 0.5f) * cellW
                                    drawContext.canvas.nativeCanvas.drawText(dayLabelChars[c], cx, headerBaseline, headerPaint)
                                }

                                val circleRadius = (minOf(cellW, rowH) * 0.42f).coerceAtLeast(5f)
                                val textOffsetY = (dayPaint.descent() + dayPaint.ascent()) / 2f

                                for (i in 0 until minOf(grid.size, 42)) {
                                    val date = grid[i]
                                    if (date.month != ym.month) continue
                                    val r = i / 7
                                    val c = i % 7
                                    val cx = size.width - (c + 0.5f) * cellW
                                    val cy = headerH + (r + 0.5f) * rowH
                                    val isToday = date == today
                                    val colorKey = datesWithBlocks[date]

                                    if (isToday) {
                                        drawCircle(color = goldColor, radius = circleRadius, center = Offset(cx, cy))
                                    } else if (colorKey != null) {
                                        val tint = resolveTimeBlockColors(colorKey, isDark).first.copy(alpha = 0.34f)
                                        drawCircle(color = tint, radius = circleRadius, center = Offset(cx, cy))
                                    }

                                    val fg = if (isToday) goldOnColor else onSurfaceColor
                                    dayPaint.color = android.graphics.Color.argb(
                                        (fg.alpha * 255).toInt(),
                                        (fg.red * 255).toInt(),
                                        (fg.green * 255).toInt(),
                                        (fg.blue * 255).toInt()
                                    )
                                    dayPaint.isFakeBoldText = isToday || colorKey != null
                                    drawContext.canvas.nativeCanvas.drawText(
                                        date.dayOfMonth.toString(),
                                        cx,
                                        cy - textOffsetY,
                                        dayPaint
                                    )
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
