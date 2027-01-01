package com.example.ui.screens.calendar

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.example.data.local.*
import com.example.domain.calendar.HijriCalendar
import com.example.domain.calendar.ReligiousOccasions
import com.example.domain.calendar.TimeBlockLayoutEngine
import com.example.domain.format.FormatUtils
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntOffset
import com.example.domain.calendar.TimeBlockTimeMath
import com.example.domain.recurrence.RecurrenceEngine
import com.example.domain.recurrence.RecurrenceRule
import com.example.domain.recurrence.RecurrenceScope
import com.example.platform.HapticsHelper
import com.example.ui.components.CircularTimePickerDialog
import com.example.ui.components.MawaqeetCard
import com.example.ui.components.MawaqeetSearchField
import com.example.ui.components.RecurrenceConfigSection
import com.example.ui.components.SoundPickerField
import com.example.ui.components.mawaqeetBottomClearance
import com.example.ui.components.mawaqeetFabBottomOffset
import com.example.ui.theme.*
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Calendar
import java.util.TimeZone
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * Pure, testable gesture rules for the collapsible calendar controls panel.
 * Drag UPWARD (negative dy) collapses; drag DOWNWARD (positive dy) expands.
 */
object CalendarPanelGestureLogic {
    data class DragResolution(
        val expanded: Boolean,
        val toggled: Boolean
    )

    fun resolveVerticalDrag(
        currentExpanded: Boolean,
        accumulatedDyPx: Float,
        thresholdPx: Float,
        alreadyToggledInGesture: Boolean
    ): DragResolution {
        if (alreadyToggledInGesture || thresholdPx <= 0f) {
            return DragResolution(expanded = currentExpanded, toggled = false)
        }
        return when {
            currentExpanded && accumulatedDyPx <= -thresholdPx ->
                DragResolution(expanded = false, toggled = true)
            !currentExpanded && accumulatedDyPx >= thresholdPx ->
                DragResolution(expanded = true, toggled = true)
            else ->
                DragResolution(expanded = currentExpanded, toggled = false)
        }
    }

    fun visualOffsetPx(accumulatedDyPx: Float, maxOffsetPx: Float): Float =
        accumulatedDyPx.coerceIn(-maxOffsetPx, maxOffsetPx)
}

@Composable
fun CalendarScreen(
    settings: AppSettingsEntity,
    events: List<CalendarEventEntity>,
    categories: List<TimeBlockCategoryEntity>,
    tasks: List<TaskEntity>,
    customSounds: List<CustomSoundEntity> = emptyList(),
    onUpdateSettings: ((AppSettingsEntity) -> AppSettingsEntity) -> Unit,
    onUpsertEvent: (CalendarEventEntity) -> Unit,
    onDeleteEvent: (CalendarEventEntity) -> Unit,
    onRecurringEdit: (original: CalendarEventEntity, updated: CalendarEventEntity, scope: RecurrenceScope) -> Unit = { _, ev, _ -> onUpsertEvent(ev) },
    onRecurringDelete: (occurrence: CalendarEventEntity, scope: RecurrenceScope) -> Unit = { ev, _ -> onDeleteEvent(ev) },
    onUpsertCategory: (TimeBlockCategoryEntity) -> Unit,
    onDeleteCategory: (TimeBlockCategoryEntity) -> Unit,
    onChangeBlockColorSingle: (CalendarEventEntity, String) -> Unit,
    onChangeCategoryAndAllBlocksColor: (Long, String) -> Unit,
    onToggleTask: (TaskEntity) -> Unit,
    onAddCustomSound: (CustomSoundEntity) -> Unit = {},
    onRemoveCustomSound: (CustomSoundEntity) -> Unit = {},
    initialSelectedDateMillis: Long? = null
) {
    val tokens = LocalMawaqeetTokens.current
    val tz = remember(settings.timeZoneId) { TimeZone.getTimeZone(settings.timeZoneId) }
    val zoneId = remember(settings.timeZoneId) { ZoneId.of(settings.timeZoneId) }

    // 0 = Ordinary Calendar, 1 = Block Time (split calendar removed; single active calendar at a time)
    var activeType by remember(settings.lastCalendarType) { mutableIntStateOf(settings.lastCalendarType.coerceIn(0, 1)) }
    val activeViewMode = if (activeType == 0) settings.traditionalCalendarView else settings.timeBlockCalendarView

    // Draggable collapsible controls panel (shared behavior for both Ordinary Calendar & Block Time)
    var controlsExpanded by remember { mutableStateOf(true) }
    var dragAccumulatedPx by remember { mutableFloatStateOf(0f) }
    var didToggleThisGesture by remember { mutableStateOf(false) }

    var anchorMillis by remember { mutableLongStateOf(startOfDay(System.currentTimeMillis(), tz)) }
    var selectedDayMillis by remember { mutableStateOf<Long?>(startOfDay(System.currentTimeMillis(), tz)) }
    LaunchedEffect(initialSelectedDateMillis, tz.id) {
        initialSelectedDateMillis?.let { requestedMillis ->
            val requestedDay = startOfDay(requestedMillis, tz)
            anchorMillis = requestedDay
            selectedDayMillis = requestedDay
        }
    }
    val effectiveSelectedDayMillis = selectedDayMillis ?: anchorMillis
    var showAddBlockDialog by remember { mutableStateOf(false) }
    var showCategoriesDialog by remember { mutableStateOf(false) }
    var showCalendarSettings by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var sourceFilter by remember { mutableStateOf("ALL") }
    var editingBlock by remember { mutableStateOf<CalendarEventEntity?>(null) }
    var prefilledCreateRange by remember { mutableStateOf<Pair<Long, Long>?>(null) }
    var colorScopePending by remember { mutableStateOf<Pair<CalendarEventEntity, String>?>(null) }
    var editScopePending by remember { mutableStateOf<Pair<CalendarEventEntity, CalendarEventEntity>?>(null) }
    var deleteScopePending by remember { mutableStateOf<CalendarEventEntity?>(null) }

    val anchorDate = remember(anchorMillis, tz.id) { BlockTimeDateHelpers.localDateFromMillis(anchorMillis, tz) }
    val (expandedRangeStart, expandedRangeEnd) = remember(anchorDate, activeViewMode, zoneId) {
        if (activeViewMode == "YEAR") {
            val safeYear = anchorDate.year.coerceIn(1900, 2200)
            val s = LocalDate.of(safeYear, 1, 1).atStartOfDay(zoneId).toInstant().toEpochMilli()
            val e = LocalDate.of(safeYear, 12, 31).atTime(23, 59, 59).atZone(zoneId).toInstant().toEpochMilli()
            s to e
        } else {
            val s = anchorDate.minusDays(45).atStartOfDay(zoneId).toInstant().toEpochMilli()
            val e = anchorDate.plusDays(45).atTime(23, 59, 59).atZone(zoneId).toInstant().toEpochMilli()
            s to e
        }
    }

    // Recurrence expansion can traverse many series and exceptions. Keep it off the
    // Compose/UI thread and retain the last completed result while a new range is computed.
    var expandedEvents by remember { mutableStateOf(emptyList<CalendarEventEntity>()) }
    LaunchedEffect(events, expandedRangeStart, expandedRangeEnd, settings.timeZoneId, searchQuery, sourceFilter) {
        val sourceEvents = events
        val rangeStart = expandedRangeStart
        val rangeEnd = expandedRangeEnd
        val timeZoneId = settings.timeZoneId
        val query = searchQuery
        val filter = sourceFilter
        expandedEvents = withContext(Dispatchers.Default) {
            RecurrenceEngine.expandEventsInRange(sourceEvents, rangeStart, rangeEnd, timeZoneId)
                .asSequence()
                .filter { !it.isHiddenFromCalendar }
                .filter { filter == "ALL" || it.sourceType == filter }
                .filter {
                    query.isBlank() ||
                        it.title.contains(query, ignoreCase = true) ||
                        it.description.contains(query, ignoreCase = true)
                }
                .toList()
        }
    }

    val anchorCal = remember(anchorMillis, tz) { Calendar.getInstance(tz).apply { timeInMillis = anchorMillis } }
    val monthHeaderText = remember(anchorMillis, settings.timeZoneId, settings.hijriOffset, settings.primaryCalendarSystem, activeViewMode) {
        val gMonth = HijriCalendar.gregorianMonthNamesAr[anchorCal.get(Calendar.MONTH)]
        val gYear = anchorCal.get(Calendar.YEAR)
        val hijri = HijriCalendar.fromEpochMillis(anchorMillis, settings.timeZoneId, settings.hijriOffset)
        if (activeViewMode == "YEAR") {
            if (settings.primaryCalendarSystem == "HIJRI") "${hijri.year} هـ • $gYear م" else "$gYear م • ${hijri.year} هـ"
        } else if (settings.primaryCalendarSystem == "HIJRI") {
            "${hijri.monthNameAr} ${hijri.year} هـ • $gMonth $gYear"
        } else {
            "$gMonth $gYear • ${hijri.monthNameAr} ${hijri.year} هـ"
        }
    }

    if (showCategoriesDialog) {
        TimeBlockCategoriesDialog(
            categories = categories,
            isDark = tokens.isDark,
            onDismiss = { showCategoriesDialog = false },
            onAdd = { name, colKey -> onUpsertCategory(TimeBlockCategoryEntity(name = name, colorKey = colKey)) },
            onDelete = onDeleteCategory
        )
    }

    if (showAddBlockDialog || editingBlock != null) {
        val currentEdit = editingBlock
        TimeBlockEditorDialog(
            initialDayMillis = effectiveSelectedDayMillis,
            existing = currentEdit,
            prefilledRangeMillis = prefilledCreateRange,
            categories = categories,
            customSounds = customSounds,
            use24Hour = settings.use24Hour,
            isDark = tokens.isDark,
            tz = tz,
            onAddCustomSound = onAddCustomSound,
            onRemoveCustomSound = onRemoveCustomSound,
            onDismiss = { showAddBlockDialog = false; editingBlock = null; prefilledCreateRange = null },
            onSave = { ev, chosenColorKey, colorChangedFromCategory ->
                val isRecurringExisting = currentEdit != null && !currentEdit.recurrenceSeriesId.isNullOrBlank()
                if (isRecurringExisting) {
                    editScopePending = currentEdit to ev
                } else if (colorChangedFromCategory && currentEdit != null && currentEdit.categoryId != null) {
                    colorScopePending = ev to chosenColorKey
                } else {
                    onUpsertEvent(ev)
                }
                showAddBlockDialog = false
                editingBlock = null
                prefilledCreateRange = null
            },
            onDelete = if (currentEdit != null) {
                {
                    if (!currentEdit.recurrenceSeriesId.isNullOrBlank()) {
                        deleteScopePending = currentEdit
                    } else {
                        onDeleteEvent(currentEdit)
                    }
                    editingBlock = null
                    prefilledCreateRange = null
                }
            } else null
        )
    }

    if (editScopePending != null) {
        val (orig, updated) = editScopePending!!
        RecurringScopeDialog(
            title = "تعديل الكتلة المتكررة",
            subtitle = "اختر نطاق تطبيق التعديلات على هذه السلسلة:",
            isDelete = false,
            onSelectScope = { scope ->
                onRecurringEdit(orig, updated, scope)
                editScopePending = null
            },
            onDismiss = { editScopePending = null }
        )
    }

    if (deleteScopePending != null) {
        val target = deleteScopePending!!
        RecurringScopeDialog(
            title = "حذف الكتلة المتكررة",
            subtitle = "اختر نطاق الحذف من هذه السلسلة:",
            isDelete = true,
            onSelectScope = { scope ->
                onRecurringDelete(target, scope)
                deleteScopePending = null
            },
            onDismiss = { deleteScopePending = null }
        )
    }

    if (colorScopePending != null) {
        val (pendingEvent, newColor) = colorScopePending!!
        AlertDialog(
            onDismissRequest = { colorScopePending = null },
            title = { Text("نطاق تغيير اللون") },
            text = { Text("هل تريد تطبيق اللون الجديد على هذه الكتلة فقط أم على جميع الكتل في هذا التصنيف؟") },
            confirmButton = {
                Button(onClick = {
                    pendingEvent.categoryId?.let { cid ->
                        onChangeCategoryAndAllBlocksColor(cid, newColor)
                    }
                    colorScopePending = null
                }) { Text("جميع الكتل في التصنيف") }
            },
            dismissButton = {
                OutlinedButton(onClick = {
                    onChangeBlockColorSingle(pendingEvent, newColor)
                    colorScopePending = null
                }) { Text("هذه الكتلة فقط") }
            }
        )
    }

    if (showCalendarSettings) {
        CalendarSettingsDialog(
            settings = settings,
            onDismiss = { showCalendarSettings = false },
            onUpdateSettings = onUpdateSettings
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = tokens.spacing.screenPadding)
    ) {
        // Two clean modes: Ordinary Calendar | Block Time (no split calendar)
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = activeType == 0,
                onClick = {
                    activeType = 0
                    onUpdateSettings { it.copy(lastCalendarType = 0) }
                },
                leadingIcon = { Icon(Icons.Rounded.CalendarMonth, contentDescription = null, modifier = Modifier.size(18.dp)) },
                label = { Text("التقويم", maxLines = 1) },
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("calendar_type_traditional")
            )
            FilterChip(
                selected = activeType == 1,
                onClick = {
                    activeType = 1
                    onUpdateSettings { it.copy(lastCalendarType = 1) }
                },
                leadingIcon = { Icon(Icons.Rounded.ViewWeek, contentDescription = null, modifier = Modifier.size(18.dp)) },
                label = { Text("الكتل الزمنية", maxLines = 1) },
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("calendar_type_timeblocks")
            )
        }

        // Unified single-line search bar + calendar settings icon
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            MawaqeetSearchField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = "بحث في المواعيد والكتل...",
                modifier = Modifier.weight(1f)
            )
            Surface(
                shape = RoundedCornerShape(tokens.corners.medium),
                color = tokens.cardSurfaceColor,
                border = androidx.compose.foundation.BorderStroke(1.dp, tokens.cardBorderColor)
            ) {
                IconButton(onClick = { showCalendarSettings = true }) {
                    Icon(Icons.Rounded.Tune, contentDescription = "إعدادات التقويم", tint = tokens.goldText)
                }
            }
        }

        // Vertically Draggable Collapsible Controls Panel (below search bar, above calendar content)
        val density = LocalDensity.current
        val collapseThresholdPx = with(density) { 28.dp.toPx() }
        Surface(
            shape = RoundedCornerShape(tokens.corners.medium),
            color = tokens.cardSurfaceColor.copy(alpha = 0.65f),
            border = androidx.compose.foundation.BorderStroke(1.dp, tokens.cardBorderColor),
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 4.dp)
                .testTag("calendar_collapsible_controls_panel")
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                AnimatedVisibility(
                    visible = controlsExpanded,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 8.dp, end = 8.dp, top = 6.dp)
                    ) {
                        // Source Filters
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            val filters = listOf(
                                "ALL" to "الكل",
                                "MANUAL" to "يدوي",
                                "LESSON" to "دروس",
                                "EXAM" to "اختبارات",
                                "STUDY_SESSION" to "مذاكرة",
                                "TRIP" to "سفر"
                            )
                            items(filters) { (key, lbl) ->
                                FilterChip(
                                    selected = sourceFilter == key,
                                    onClick = { sourceFilter = key },
                                    label = { Text(lbl) },
                                    modifier = Modifier.heightIn(min = 48.dp)
                                )
                            }
                        }

                        // Year / Month / Week / Day View Mode selector (horizontally scrollable, never wraps mid-word)
                        LazyRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            items(
                                listOf("YEAR" to "سنوي", "MONTH" to "شهري", "WEEK" to "أسبوعي", "DAY" to "يومي")
                            ) { (key, lbl) ->
                                FilterChip(
                                    selected = activeViewMode == key,
                                    onClick = {
                                        onUpdateSettings {
                                            if (activeType == 0) it.copy(traditionalCalendarView = key)
                                            else it.copy(timeBlockCalendarView = key)
                                        }
                                    },
                                    label = { Text(lbl, maxLines = 1, softWrap = false) },
                                    modifier = Modifier.heightIn(min = 48.dp).testTag("calendar_view_$key")
                                )
                            }
                        }

                        // Dedicated Today + Categories control row
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FilledTonalButton(
                                onClick = {
                                    val today = startOfDay(System.currentTimeMillis(), tz)
                                    anchorMillis = today
                                    selectedDayMillis = today
                                },
                                modifier = Modifier.heightIn(min = 48.dp).testTag("calendar_today_btn")
                            ) {
                                Text("اليوم", maxLines = 1, softWrap = false)
                            }
                            if (activeType == 1) {
                                IconButton(
                                    onClick = { showCategoriesDialog = true },
                                    modifier = Modifier.testTag("calendar_categories_btn")
                                ) {
                                    Icon(Icons.Rounded.Category, contentDescription = "تصنيفات الكتل")
                                }
                            }
                        }

                        // Period Navigation
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = {
                                    anchorMillis = shiftAnchor(anchorMillis, activeViewMode, -1, tz)
                                    if (activeViewMode == "DAY") {
                                        selectedDayMillis = anchorMillis
                                    } else if (activeType == 0 && activeViewMode == "MONTH") {
                                        selectedDayMillis = null
                                    }
                                },
                                modifier = Modifier.testTag("calendar_prev_btn")
                            ) { Icon(Icons.Rounded.ChevronRight, contentDescription = "السابق") }
                            Text(
                                monthHeaderText,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = {
                                    anchorMillis = shiftAnchor(anchorMillis, activeViewMode, +1, tz)
                                    if (activeViewMode == "DAY") {
                                        selectedDayMillis = anchorMillis
                                    } else if (activeType == 0 && activeViewMode == "MONTH") {
                                        selectedDayMillis = null
                                    }
                                },
                                modifier = Modifier.testTag("calendar_next_btn")
                            ) { Icon(Icons.Rounded.ChevronLeft, contentDescription = "التالي") }
                        }
                    }
                }

                // Dedicated Draggable Handle Bar: drag UP to collapse, drag DOWN to expand (or tap to toggle)
                val maxDragVisualPx = with(density) { 18.dp.toPx() }
                val handleOffsetDp by animateDpAsState(
                    targetValue = with(density) {
                        CalendarPanelGestureLogic.visualOffsetPx(dragAccumulatedPx, maxDragVisualPx).toDp()
                    },
                    label = "panel_handle_offset"
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 38.dp)
                        .offset { IntOffset(0, handleOffsetDp.roundToPx()) }
                        .clickable { controlsExpanded = !controlsExpanded }
                        .pointerInput(collapseThresholdPx) {
                            detectVerticalDragGestures(
                                onDragStart = {
                                    dragAccumulatedPx = 0f
                                    didToggleThisGesture = false
                                },
                                onDragEnd = {
                                    dragAccumulatedPx = 0f
                                    didToggleThisGesture = false
                                },
                                onDragCancel = {
                                    dragAccumulatedPx = 0f
                                    didToggleThisGesture = false
                                },
                                onVerticalDrag = { change, dragAmount ->
                                    change.consume()
                                    dragAccumulatedPx += dragAmount
                                    val resolution = CalendarPanelGestureLogic.resolveVerticalDrag(
                                        currentExpanded = controlsExpanded,
                                        accumulatedDyPx = dragAccumulatedPx,
                                        thresholdPx = collapseThresholdPx,
                                        alreadyToggledInGesture = didToggleThisGesture
                                    )
                                    if (resolution.toggled) {
                                        controlsExpanded = resolution.expanded
                                        didToggleThisGesture = true
                                        dragAccumulatedPx = 0f
                                    }
                                }
                            )
                        }
                        .padding(horizontal = 12.dp, vertical = 4.dp)
                        .testTag("calendar_collapsible_handle"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = if (controlsExpanded) "اسحب للأعلى لطي الأدوات" else "$monthHeaderText • اسحب للأسفل للإظهار",
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.secondaryText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Box(
                        modifier = Modifier
                            .width(42.dp)
                            .height(5.dp)
                            .clip(CircleShape)
                            .background(tokens.gold.copy(alpha = 0.78f))
                    )
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                        Icon(
                            imageVector = if (controlsExpanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                            contentDescription = if (controlsExpanded) "اسحب للأعلى أو اضغط لطي الأدوات" else "اسحب للأسفل أو اضغط لإظهار الأدوات",
                            tint = tokens.goldText,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }

        // Main Single Calendar Content Area
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            if (activeType == 0) {
                if (activeViewMode == "YEAR") {
                    YearOverviewBody(
                        anchorMillis = anchorMillis,
                        tz = tz,
                        onPickMonth = { monthIdx ->
                            val c = Calendar.getInstance(tz).apply {
                                timeInMillis = anchorMillis
                                set(Calendar.MONTH, monthIdx)
                                set(Calendar.DAY_OF_MONTH, 1)
                            }
                            anchorMillis = startOfDay(c.timeInMillis, tz)
                            selectedDayMillis = null
                            onUpdateSettings { it.copy(traditionalCalendarView = "MONTH") }
                        },
                        modifier = Modifier.fillMaxSize().padding(bottom = mawaqeetBottomClearance(extra = 4.dp))
                    )
                } else {
                    TraditionalCalendarBody(
                        viewMode = activeViewMode,
                        primaryCalendarSystem = settings.primaryCalendarSystem,
                        anchorMillis = anchorMillis,
                        selectedDayMillis = selectedDayMillis,
                        weekStartDay = settings.weekStartDay,
                        hijriOffset = settings.hijriOffset,
                        showReligiousOccasions = settings.showReligiousOccasions,
                        events = expandedEvents,
                        tasks = tasks,
                        tz = tz,
                        use24Hour = settings.use24Hour,
                        isDark = tokens.isDark,
                        onSelectDay = { selectedDayMillis = it },
                        onShiftPeriod = { delta ->
                            anchorMillis = shiftAnchor(anchorMillis, activeViewMode, delta, tz)
                            if (activeViewMode == "DAY") {
                                selectedDayMillis = anchorMillis
                            } else if (activeViewMode == "MONTH") {
                                selectedDayMillis = null
                            }
                        },
                        onClickEvent = { editingBlock = it },
                        onToggleTask = onToggleTask,
                        onAddBlock = { prefilledCreateRange = null; showAddBlockDialog = true },
                        modifier = Modifier.fillMaxSize()
                    )
                }
            } else {
                // Block Time Views: Redesigned YEAR, MONTH, WEEK, and interactive DAY timeline
                when (activeViewMode) {
                    "YEAR" -> BlockTimeYearlyView(
                        year = anchorDate.year,
                        weekStartDay = settings.weekStartDay,
                        events = expandedEvents,
                        tz = tz,
                        isDark = tokens.isDark,
                        onPickMonth = { monthIdx ->
                            val target = LocalDate.of(anchorDate.year, monthIdx + 1, 1)
                            anchorMillis = target.atStartOfDay(zoneId).toInstant().toEpochMilli()
                            selectedDayMillis = anchorMillis
                            onUpdateSettings { it.copy(timeBlockCalendarView = "MONTH") }
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                    "MONTH" -> Box(modifier = Modifier.fillMaxSize()) {
                        BlockTimeMonthlyView(
                            anchorMillis = anchorMillis,
                            selectedDayMillis = effectiveSelectedDayMillis,
                            weekStartDay = settings.weekStartDay,
                            events = expandedEvents,
                            tz = tz,
                            use24Hour = settings.use24Hour,
                            isDark = tokens.isDark,
                            onSelectDay = { selectedDayMillis = it },
                            onClickEvent = { editingBlock = it },
                            onAddBlockForDay = { dayMs ->
                                selectedDayMillis = dayMs
                                val d = BlockTimeDateHelpers.localDateFromMillis(dayMs, tz)
                                prefilledCreateRange = TimeBlockTimeMath.resolveLocalDateTimeMillis(d, 9, 0, zoneId) to
                                    TimeBlockTimeMath.resolveLocalDateTimeMillis(d, 10, 0, zoneId)
                                showAddBlockDialog = true
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                        FloatingActionButton(
                            onClick = { prefilledCreateRange = null; showAddBlockDialog = true },
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(start = 16.dp, bottom = mawaqeetFabBottomOffset(gap = 10.dp, insideScaffold = false))
                                .testTag("timeblock_add_fab")
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = "إضافة كتلة زمنية")
                        }
                    }
                    "WEEK" -> Box(modifier = Modifier.fillMaxSize()) {
                        BlockTimeWeeklyView(
                            anchorMillis = anchorMillis,
                            selectedDayMillis = effectiveSelectedDayMillis,
                            weekStartDay = settings.weekStartDay,
                            startHour = settings.timeBlockStartHour.coerceIn(0, 22),
                            endHour = settings.timeBlockEndHour.coerceIn(1, 24),
                            events = expandedEvents,
                            tz = tz,
                            use24Hour = settings.use24Hour,
                            isDark = tokens.isDark,
                            hapticsEnabled = settings.hapticsEnabled,
                            onSelectDay = { selectedDayMillis = it },
                            onClickEvent = { editingBlock = it },
                            onCreateAtSlot = { sMs, eMs ->
                                prefilledCreateRange = sMs to eMs
                                editingBlock = null
                                showAddBlockDialog = true
                            },
                            onUpdateEventTimes = { ev, newStartMs, newEndMs ->
                                if (!ev.recurrenceSeriesId.isNullOrBlank()) {
                                    editScopePending = ev to ev.copy(startEpochMillis = newStartMs, endEpochMillis = newEndMs)
                                } else {
                                    onUpsertEvent(ev.copy(startEpochMillis = newStartMs, endEpochMillis = newEndMs))
                                }
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                        FloatingActionButton(
                            onClick = { prefilledCreateRange = null; showAddBlockDialog = true },
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(start = 16.dp, bottom = mawaqeetFabBottomOffset(gap = 10.dp, insideScaffold = false))
                                .testTag("timeblock_add_fab")
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = "إضافة كتلة زمنية")
                        }
                    }
                    else -> TimeBlocksDayBody(
                        selectedDayMillis = effectiveSelectedDayMillis,
                        startHour = settings.timeBlockStartHour.coerceIn(0, 22),
                        endHour = settings.timeBlockEndHour.coerceIn(1, 24),
                        events = expandedEvents,
                        tz = tz,
                        use24Hour = settings.use24Hour,
                        isDark = tokens.isDark,
                        hapticsEnabled = settings.hapticsEnabled,
                        onClickEvent = { editingBlock = it },
                        onAddBlock = { prefilledCreateRange = null; showAddBlockDialog = true },
                        onCreateBlockRange = { sMs, eMs ->
                            prefilledCreateRange = sMs to eMs
                            editingBlock = null
                            showAddBlockDialog = true
                        },
                        onUpdateEventTimes = { ev, newStartMs, newEndMs ->
                            if (!ev.recurrenceSeriesId.isNullOrBlank()) {
                                editScopePending = ev to ev.copy(startEpochMillis = newStartMs, endEpochMillis = newEndMs)
                            } else {
                                onUpsertEvent(ev.copy(startEpochMillis = newStartMs, endEpochMillis = newEndMs))
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
    }
}

@Composable
private fun RecurringScopeDialog(
    title: String,
    subtitle: String,
    isDelete: Boolean,
    onSelectScope: (RecurrenceScope) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(subtitle, style = MaterialTheme.typography.bodyMedium)
                RecurrenceScope.entries.forEach { scope ->
                    OutlinedButton(
                        onClick = { onSelectScope(scope) },
                        colors = if (isDelete && scope == RecurrenceScope.ENTIRE_SERIES) {
                            ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
                        } else ButtonDefaults.outlinedButtonColors(),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("recurrence_scope_${scope.name}")
                    ) {
                        Text(scope.labelAr, fontWeight = FontWeight.Medium)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } }
    )
}

@Composable
private fun TraditionalCalendarBody(
    viewMode: String,
    primaryCalendarSystem: String = "GREGORIAN",
    anchorMillis: Long,
    selectedDayMillis: Long?,
    weekStartDay: Int,
    hijriOffset: Int,
    showReligiousOccasions: Boolean,
    events: List<CalendarEventEntity>,
    tasks: List<TaskEntity>,
    tz: TimeZone,
    use24Hour: Boolean,
    isDark: Boolean,
    onSelectDay: (Long) -> Unit,
    onShiftPeriod: (Int) -> Unit = {},
    onClickEvent: (CalendarEventEntity) -> Unit,
    onToggleTask: (TaskEntity) -> Unit,
    onAddBlock: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalMawaqeetTokens.current
    val dayOrder = remember(weekStartDay) { BlockTimeDateHelpers.weekDayOrder(weekStartDay) }
    val zoneId = remember(tz.id) { ZoneId.of(tz.id) }
    val isHijriPrimary = primaryCalendarSystem.equals("HIJRI", ignoreCase = true)
    val navReferenceMillis = selectedDayMillis ?: anchorMillis

    val displayedDays = remember(anchorMillis, selectedDayMillis, viewMode, weekStartDay, tz, hijriOffset, isHijriPrimary) {
        when (viewMode) {
            "DAY" -> listOf(startOfDay(navReferenceMillis, tz))
            "WEEK" -> {
                val c = Calendar.getInstance(tz).apply { timeInMillis = navReferenceMillis }
                val javaTimeDow = calendarDowToJavaTime(c.get(Calendar.DAY_OF_WEEK))
                val offset = dayOrder.indexOf(javaTimeDow).coerceAtLeast(0)
                c.add(Calendar.DAY_OF_MONTH, -offset)
                (0 until 7).map { i ->
                    val cc = (c.clone() as Calendar).apply { add(Calendar.DAY_OF_MONTH, i) }
                    startOfDay(cc.timeInMillis, tz)
                }
            }
            else -> if (isHijriPrimary) {
                val anchorHijri = HijriCalendar.fromEpochMillis(anchorMillis, tz.id, hijriOffset)
                HijriCalendar.buildHijriMonthGrid(anchorHijri.year, anchorHijri.month, weekStartDay, hijriOffset)
                    .map { cell -> cell.date.atStartOfDay(zoneId).toInstant().toEpochMilli() }
            } else {
                buildMonthGridDays(anchorMillis, weekStartDay, tz)
            }
        }
    }

    val selectedIso = selectedDayMillis?.let { FormatUtils.formatIsoDate(it, tz.id) }
    val dayEvents = remember(events, selectedDayMillis, zoneId) {
        if (selectedDayMillis == null) emptyList()
        else {
            val dEnd = TimeBlockTimeMath.nextDayStartMillis(selectedDayMillis, zoneId)
            events.filter { it.endEpochMillis > selectedDayMillis && it.startEpochMillis < dEnd }
                .sortedBy { it.startEpochMillis }
        }
    }
    val dayTasks = remember(tasks, selectedIso) {
        if (selectedIso == null) emptyList()
        else tasks.filter { it.dueDateIso == selectedIso }
            .sortedWith(compareBy({ it.isCompleted }, { !it.hasTime }, { it.dueTimeHour ?: 99 }, { it.id }))
    }

    // SINGLE unified LazyColumn so calendar grid and day content scroll smoothly together (Part 13)
    LazyColumn(
        modifier = modifier.testTag("calendar_unified_scroll"),
        contentPadding = PaddingValues(top = 4.dp, bottom = mawaqeetBottomClearance(extra = 12.dp)),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (viewMode != "DAY") {
            item(key = "calendar_weekday_header") {
                Row(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                    dayOrder.forEach { jtDow ->
                        Text(
                            text = HijriCalendar.weekdayShortAr(jtDow),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            item(key = "calendar_month_grid") {
                val anchorHijri = remember(anchorMillis, tz.id, hijriOffset) {
                    HijriCalendar.fromEpochMillis(anchorMillis, tz.id, hijriOffset)
                }
                val rows = displayedDays.chunked(7)
                var swipeTotalDx by remember { mutableFloatStateOf(0f) }
                val swipeThresholdPx = with(LocalDensity.current) { 56.dp.toPx() }
                MawaqeetCard(
                    contentPadding = 6.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .pointerInput(viewMode, swipeThresholdPx) {
                            detectHorizontalDragGestures(
                                onDragStart = { swipeTotalDx = 0f },
                                onDragCancel = { swipeTotalDx = 0f },
                                onDragEnd = {
                                    // RTL convention: drag right (dx > 0) advances to next month (+1),
                                    // drag left (dx < 0) returns to previous month (-1), matching chevrons.
                                    if (swipeTotalDx >= swipeThresholdPx) {
                                        onShiftPeriod(+1)
                                    } else if (swipeTotalDx <= -swipeThresholdPx) {
                                        onShiftPeriod(-1)
                                    }
                                    swipeTotalDx = 0f
                                },
                                onHorizontalDrag = { _, dragAmount ->
                                    swipeTotalDx += dragAmount
                                }
                            )
                        }
                        .testTag("calendar_month_swipe_grid")
                ) {
                    rows.forEach { week ->
                        Row(modifier = Modifier.fillMaxWidth()) {
                            week.forEach { dayMs ->
                                val c = Calendar.getInstance(tz).apply { timeInMillis = dayMs }
                                val dayHijri = HijriCalendar.fromEpochMillis(dayMs, tz.id, hijriOffset)
                                val dayNum = if (isHijriPrimary) dayHijri.day else c.get(Calendar.DAY_OF_MONTH)
                                val inCurrentMonth = if (isHijriPrimary) {
                                    dayHijri.year == anchorHijri.year && dayHijri.month == anchorHijri.month
                                } else {
                                    val ac = Calendar.getInstance(tz).apply { timeInMillis = anchorMillis }
                                    c.get(Calendar.MONTH) == ac.get(Calendar.MONTH) && c.get(Calendar.YEAR) == ac.get(Calendar.YEAR)
                                }
                                val isSel = dayMs == selectedDayMillis
                                val dEnd = TimeBlockTimeMath.nextDayStartMillis(dayMs, zoneId)
                                val evsForDay = events.filter { it.endEpochMillis > dayMs && it.startEpochMillis < dEnd }
                                val relOccasions = if (showReligiousOccasions) ReligiousOccasions.forDay(dayMs, tz.id, hijriOffset) else emptyList()
                                val totalCount = evsForDay.size + relOccasions.size
                                val showOverflow = totalCount > 3
                                val dotColors = evsForDay.take(if (showOverflow) 2 else 3).map { accentColorByKey(it.effectiveColorKey).resolve(isDark) }
                                val overflow = (totalCount - dotColors.size).coerceAtLeast(0)

                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (isSel) tokens.gold.copy(alpha = 0.22f) else Color.Transparent)
                                        .border(if (isSel) 1.dp else 0.dp, if (isSel) tokens.gold else Color.Transparent, RoundedCornerShape(10.dp))
                                        .clickable { onSelectDay(dayMs) }
                                        .padding(vertical = 4.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center
                                ) {
                                    Text(
                                        text = FormatUtils.ltr(dayNum.toString()),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (inCurrentMonth || viewMode == "WEEK") MaterialTheme.colorScheme.onSurface else tokens.secondaryText.copy(alpha = 0.45f),
                                        fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium
                                    )
                                    if (dotColors.isNotEmpty() || relOccasions.isNotEmpty()) {
                                        Spacer(Modifier.height(2.dp))
                                        Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                                            dotColors.forEach { col ->
                                                Box(modifier = Modifier.size(5.dp).clip(CircleShape).background(col))
                                            }
                                            if (relOccasions.isNotEmpty() && dotColors.size < (if (showOverflow) 2 else 3)) {
                                                Box(modifier = Modifier.size(5.dp).clip(CircleShape).background(tokens.goldText))
                                            }
                                            if (showOverflow && overflow > 0) {
                                                Text(
                                                    text = FormatUtils.ltr("+$overflow"),
                                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = MaterialTheme.typography.labelSmall.fontSize * 0.72f),
                                                    color = tokens.goldText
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
        if (selectedDayMillis == null) {
            item(key = "calendar_no_selection_prompt") {
                MawaqeetCard(
                    contentPadding = 14.dp,
                    modifier = Modifier.fillMaxWidth().testTag("calendar_select_day_prompt")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            Icons.Rounded.TouchApp,
                            contentDescription = null,
                            tint = tokens.goldText,
                            modifier = Modifier.size(22.dp)
                        )
                        Text(
                            "اختر يوماً من التقويم لعرض تفاصيله ومواعيده",
                            style = MaterialTheme.typography.bodyMedium,
                            color = tokens.secondaryText
                        )
                    }
                }
            }
        } else {
            item(key = "calendar_selected_day_summary") {
                val selCal = remember(selectedDayMillis, tz) {
                    Calendar.getInstance(tz).apply { timeInMillis = selectedDayMillis }
                }
                val dayNameAr = remember(selCal) {
                    when (selCal.get(Calendar.DAY_OF_WEEK)) {
                        Calendar.SATURDAY -> "السبت"
                        Calendar.SUNDAY -> "الأحد"
                        Calendar.MONDAY -> "الاثنين"
                        Calendar.TUESDAY -> "الثلاثاء"
                        Calendar.WEDNESDAY -> "الأربعاء"
                        Calendar.THURSDAY -> "الخميس"
                        Calendar.FRIDAY -> "الجمعة"
                        else -> ""
                    }
                }
                val gregFull = remember(selCal) {
                    val d = selCal.get(Calendar.DAY_OF_MONTH)
                    val m = HijriCalendar.gregorianMonthNamesAr[selCal.get(Calendar.MONTH)]
                    val y = selCal.get(Calendar.YEAR)
                    "$d $m $y م"
                }
                val hijriFull = remember(selectedDayMillis, tz.id, hijriOffset) {
                    HijriCalendar.fromEpochMillis(selectedDayMillis, tz.id, hijriOffset).formattedAr()
                }
                MawaqeetCard(
                    tintColor = tokens.goldContainer.copy(alpha = if (tokens.isDark) 0.4f else 0.65f),
                    borderColor = tokens.gold.copy(alpha = 0.45f),
                    contentPadding = 12.dp,
                    modifier = Modifier.fillMaxWidth().testTag("calendar_selected_day_card")
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = dayNameAr,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = tokens.onGoldContainer
                            )
                            Text(
                                text = gregFull,
                                style = MaterialTheme.typography.bodyMedium,
                                color = tokens.primaryText
                            )
                            Text(
                                text = hijriFull,
                                style = MaterialTheme.typography.bodySmall,
                                color = tokens.goldText
                            )
                        }
                        TextButton(onClick = onAddBlock) { Text("+ إضافة") }
                    }
                }
            }
            val selectedRelOcc = if (showReligiousOccasions) ReligiousOccasions.forDay(selectedDayMillis, tz.id, hijriOffset) else emptyList()
            if (selectedRelOcc.isNotEmpty()) {
                item {
                    selectedRelOcc.forEach { occ ->
                        MawaqeetCard(tintColor = tokens.goldContainer, borderColor = tokens.gold.copy(alpha = 0.45f), contentPadding = 10.dp) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = tokens.goldText, modifier = Modifier.size(18.dp))
                                Text(occ.titleAr, style = MaterialTheme.typography.titleSmall, color = tokens.onGoldContainer)
                            }
                        }
                    }
                }
            }
            if (dayEvents.isEmpty()) {
                item {
                    Text("لا توجد مواعيد أو كتل زمنية في هذا اليوم.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                items(dayEvents, key = { "${it.id}_${it.startEpochMillis}" }) { ev ->
                    val col = accentColorByKey(ev.effectiveColorKey).resolve(isDark)
                    MawaqeetCard(onClick = { onClickEvent(ev) }, contentPadding = 12.dp) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(modifier = Modifier.width(4.dp).height(34.dp).clip(CircleShape).background(col))
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(ev.title, style = MaterialTheme.typography.titleSmall)
                                    if (!ev.recurrenceSeriesId.isNullOrBlank() || ev.recurrenceType != "NONE") {
                                        Icon(Icons.Rounded.Repeat, contentDescription = "متكرر", tint = tokens.goldText, modifier = Modifier.size(14.dp))
                                    }
                                }
                                Text(
                                    "${FormatUtils.formatTime(ev.startEpochMillis, tz.id, use24Hour)} - ${FormatUtils.formatTime(ev.endEpochMillis, tz.id, use24Hour)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            item {
                Spacer(Modifier.height(6.dp))
                Text("المهام", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            }
            if (dayTasks.isEmpty()) {
                item {
                    Text("لا توجد مهام مرتبطة بهذا اليوم.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                items(dayTasks, key = { it.id }) { task ->
                    MawaqeetCard(onClick = { onToggleTask(task) }, contentPadding = 10.dp) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = if (task.isCompleted) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                                contentDescription = if (task.isCompleted) "مكتملة" else "غير مكتملة",
                                tint = if (task.isCompleted) tokens.successColor else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = task.title,
                                style = MaterialTheme.typography.bodyMedium,
                                textDecoration = if (task.isCompleted) TextDecoration.LineThrough else TextDecoration.None,
                                color = if (task.isCompleted) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f) else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TimeBlocksDayBody(
    selectedDayMillis: Long,
    startHour: Int,
    endHour: Int,
    events: List<CalendarEventEntity>,
    tz: TimeZone,
    use24Hour: Boolean,
    isDark: Boolean,
    hapticsEnabled: Boolean,
    onClickEvent: (CalendarEventEntity) -> Unit,
    onAddBlock: () -> Unit,
    onCreateBlockRange: (Long, Long) -> Unit,
    onUpdateEventTimes: (CalendarEventEntity, Long, Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val tokens = LocalMawaqeetTokens.current
    val density = LocalDensity.current
    val zoneId = remember(tz.id) { ZoneId.of(tz.id) }
    val selectedDate = remember(selectedDayMillis, zoneId) {
        Instant.ofEpochMilli(selectedDayMillis).atZone(zoneId).toLocalDate()
    }
    val hourHeight = 56.dp
    val hourHeightPx = with(density) { hourHeight.toPx() }
    val snapStepMinutes = BlockGestureMath.SNAP_MINUTES

    val positioned = remember(events, selectedDayMillis, zoneId) {
        TimeBlockLayoutEngine.layoutDay(events, selectedDayMillis, zoneId)
    }

    var createStartMin by remember { mutableStateOf<Int?>(null) }
    var createEndMin by remember { mutableStateOf<Int?>(null) }
    var draggingBlockKey by remember { mutableStateOf<String?>(null) }
    var dragPreviewStartMin by remember { mutableIntStateOf(0) }
    var dragPreviewEndMin by remember { mutableIntStateOf(0) }
    var dragAccumulatedPx by remember { mutableFloatStateOf(0f) }

    Column(modifier = modifier) {
        Text(
            text = "اضغط مطولاً واسحب على الفراغ لإنشاء كتلة • أو على الكتلة لتحريكها • أو اسحب الحافة السفلية لتغيير المدة",
            style = MaterialTheme.typography.labelSmall,
            color = tokens.secondaryText,
            modifier = Modifier.padding(bottom = 4.dp)
        )

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState(), enabled = createStartMin == null && draggingBlockKey == null)
                    .padding(bottom = mawaqeetBottomClearance(extra = 12.dp))
            ) {
                val safeStart = startHour.coerceIn(0, 22)
                val safeEnd = endHour.coerceIn(safeStart + 1, 24)
                val visibleHours = safeEnd - safeStart
                val minMinute = safeStart * 60
                val maxMinute = safeEnd * 60
                val timelineWidth = (maxWidth - 58.dp).coerceAtLeast(180.dp)
                val dividerColor = tokens.cardBorderColor

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(hourHeight * visibleHours)
                        .testTag("timeblock_timeline")
                        .drawBehind {
                            // Vertical-only divider separating time axis from blocks area (NO horizontal hour lines)
                            val xLine = size.width - 55.dp.toPx()
                            drawLine(
                                color = dividerColor.copy(alpha = 0.72f),
                                start = Offset(xLine, 0f),
                                end = Offset(xLine, size.height),
                                strokeWidth = 0.75.dp.toPx()
                            )
                        }
                        .pointerInput(safeStart, safeEnd, hourHeightPx, selectedDate, zoneId) {
                            detectDragGesturesAfterLongPress(
                                onDragStart = { offset ->
                                    HapticsHelper.lightTap(context, hapticsEnabled)
                                    val touchedMin = minMinute + (offset.y / hourHeightPx) * 60f
                                    val snappedStart = BlockGestureMath.snapMinutes(
                                        touchedMin, minMinute, (maxMinute - snapStepMinutes).coerceAtLeast(minMinute)
                                    )
                                    createStartMin = snappedStart
                                    createEndMin = (snappedStart + 60).coerceAtMost(maxMinute)
                                },
                                onDragCancel = {
                                    createStartMin = null
                                    createEndMin = null
                                },
                                onDragEnd = {
                                    val s = createStartMin
                                    val e = createEndMin
                                    createStartMin = null
                                    createEndMin = null
                                    if (s != null && e != null) {
                                        val (low, high) = BlockGestureMath.resolveCreateRange(s, e, minMinute, maxMinute)
                                        onCreateBlockRange(
                                            TimeBlockTimeMath.resolveMinuteOfDayMillis(selectedDate, low, zoneId),
                                            TimeBlockTimeMath.resolveMinuteOfDayMillis(selectedDate, high, zoneId)
                                        )
                                    }
                                },
                                onDrag = { change, _ ->
                                    change.consume()
                                    val pointerMin = minMinute + (change.position.y / hourHeightPx) * 60f
                                    createEndMin = BlockGestureMath.snapMinutes(pointerMin, minMinute, maxMinute)
                                }
                            )
                        }
                ) {
                    // Hour labels only — zero horizontal dividers or slot borders
                    for (h in safeStart until safeEnd) {
                        val y = hourHeight * (h - safeStart)
                        Row(
                            modifier = Modifier.fillMaxWidth().offset(y = y),
                            verticalAlignment = Alignment.Top
                        ) {
                            Text(
                                text = FormatUtils.formatHourMinute(h, 0, use24Hour),
                                style = MaterialTheme.typography.labelSmall,
                                color = tokens.secondaryText,
                                modifier = Modifier.width(54.dp)
                            )
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }

                    val cStart = createStartMin
                    val cEnd = createEndMin
                    if (cStart != null && cEnd != null) {
                        val (low, high) = BlockGestureMath.resolveCreateRange(cStart, cEnd, minMinute, maxMinute)
                        val topDp = hourHeight * ((low - minMinute) / 60f)
                        val heightDp = (hourHeight * ((high - low) / 60f)).coerceAtLeast(32.dp)
                        Box(
                            modifier = Modifier
                                .zIndex(10f)
                                .offset(x = 56.dp, y = topDp)
                                .width(timelineWidth - 4.dp)
                                .height(heightDp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(tokens.gold.copy(alpha = 0.28f))
                                .border(1.5.dp, tokens.gold, RoundedCornerShape(10.dp))
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                                .testTag("daily_create_preview")
                        ) {
                            Text(
                                text = "${FormatUtils.formatHourMinute(low / 60, low % 60, use24Hour)} - ${FormatUtils.formatHourMinute(high / 60, high % 60, use24Hour)} (${TimeBlockTimeMath.formatDurationAr(high - low)})",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = tokens.goldText
                            )
                        }
                    }

                    positioned.forEach { block ->
                        val blockEvent = block.event
                        val bKey = "${blockEvent.id}_${blockEvent.startEpochMillis}"
                        val isBeingManipulated = draggingBlockKey == bKey
                        val rawStart = if (isBeingManipulated) dragPreviewStartMin else block.startMinutesOfDay
                        val rawEnd = if (isBeingManipulated) dragPreviewEndMin else block.endMinutesOfDay

                        val startMin = (rawStart - minMinute).coerceAtLeast(0)
                        val endMin = (rawEnd - minMinute).coerceAtMost(visibleHours * 60)
                        if (endMin <= 0 || startMin >= visibleHours * 60) return@forEach

                        val colW = timelineWidth / block.totalColumns
                        val topDp = hourHeight * (startMin / 60f)
                        val heightDp = (hourHeight * ((endMin - startMin) / 60f)).coerceAtLeast(36.dp)
                        val xOffset = 56.dp + colW * block.columnIndex
                        val (bg, fg) = resolveTimeBlockColors(blockEvent.effectiveColorKey, isDark)
                        val durationMin = (block.endMinutesOfDay - block.startMinutesOfDay).coerceAtLeast(snapStepMinutes)
                        val liveDurationMin = (rawEnd - rawStart).coerceAtLeast(snapStepMinutes)

                        Box(
                            modifier = Modifier
                                .zIndex(if (isBeingManipulated) 8f else 2f)
                                .offset(x = xOffset, y = topDp)
                                .width((colW - 3.dp).coerceAtLeast(32.dp))
                                .height(heightDp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (isBeingManipulated) bg.copy(alpha = 0.88f) else bg)
                                .border(
                                    width = if (isBeingManipulated) 2.dp else 0.dp,
                                    color = if (isBeingManipulated) tokens.gold else Color.Transparent,
                                    shape = RoundedCornerShape(10.dp)
                                )
                                .clickable { onClickEvent(blockEvent) }
                                .pointerInput(bKey, safeStart, safeEnd, hourHeightPx, selectedDate, zoneId) {
                                    detectDragGesturesAfterLongPress(
                                        onDragStart = {
                                            HapticsHelper.lightTap(context, hapticsEnabled)
                                            draggingBlockKey = bKey
                                            dragPreviewStartMin = block.startMinutesOfDay
                                            dragPreviewEndMin = block.endMinutesOfDay
                                            dragAccumulatedPx = 0f
                                        },
                                        onDragCancel = {
                                            draggingBlockKey = null
                                            dragAccumulatedPx = 0f
                                        },
                                        onDragEnd = {
                                            val newS = dragPreviewStartMin
                                            val newE = dragPreviewEndMin
                                            draggingBlockKey = null
                                            dragAccumulatedPx = 0f
                                            if (newS != block.startMinutesOfDay || newE != block.endMinutesOfDay) {
                                                onUpdateEventTimes(
                                                    blockEvent,
                                                    TimeBlockTimeMath.resolveMinuteOfDayMillis(selectedDate, newS, zoneId),
                                                    TimeBlockTimeMath.resolveMinuteOfDayMillis(selectedDate, newE, zoneId)
                                                )
                                            }
                                        },
                                        onDrag = { change, dragAmount ->
                                            change.consume()
                                            dragAccumulatedPx += dragAmount.y
                                            val deltaMinutes = (dragAccumulatedPx / hourHeightPx) * 60f
                                            val (ns, ne) = BlockGestureMath.resolveMove(
                                                block.startMinutesOfDay, durationMin, deltaMinutes, minMinute, maxMinute
                                            )
                                            dragPreviewStartMin = ns
                                            dragPreviewEndMin = ne
                                        }
                                    )
                                }
                                .testTag("daily_block_${blockEvent.id}")
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(start = 6.dp, end = 6.dp, top = 4.dp, bottom = 10.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                    if (!blockEvent.recurrenceSeriesId.isNullOrBlank() || blockEvent.recurrenceType != "NONE") {
                                        Icon(Icons.Rounded.Repeat, contentDescription = "متكرر", tint = fg.copy(alpha = 0.9f), modifier = Modifier.size(12.dp))
                                    }
                                    Text(
                                        text = blockEvent.title,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = fg,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (heightDp >= 46.dp) {
                                    Text(
                                        text = if (isBeingManipulated) {
                                            "${FormatUtils.formatHourMinute(dragPreviewStartMin / 60, dragPreviewStartMin % 60, use24Hour)} - ${FormatUtils.formatHourMinute(dragPreviewEndMin / 60, dragPreviewEndMin % 60, use24Hour)} (${TimeBlockTimeMath.formatDurationAr(liveDurationMin)})"
                                        } else {
                                            FormatUtils.formatTime(blockEvent.startEpochMillis, tz.id, use24Hour)
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = fg.copy(alpha = 0.9f),
                                        maxLines = 1
                                    )
                                }
                            }

                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .fillMaxWidth()
                                    .height(14.dp)
                                    .pointerInput(bKey, safeEnd, hourHeightPx, selectedDate, zoneId) {
                                        detectVerticalDragGestures(
                                            onDragStart = {
                                                HapticsHelper.lightTap(context, hapticsEnabled)
                                                draggingBlockKey = bKey
                                                dragPreviewStartMin = block.startMinutesOfDay
                                                dragPreviewEndMin = block.endMinutesOfDay
                                                dragAccumulatedPx = 0f
                                            },
                                            onDragCancel = {
                                                draggingBlockKey = null
                                                dragAccumulatedPx = 0f
                                            },
                                            onDragEnd = {
                                                val newS = dragPreviewStartMin
                                                val newE = dragPreviewEndMin
                                                draggingBlockKey = null
                                                dragAccumulatedPx = 0f
                                                if (newE != block.endMinutesOfDay) {
                                                    onUpdateEventTimes(
                                                        blockEvent,
                                                        TimeBlockTimeMath.resolveMinuteOfDayMillis(selectedDate, newS, zoneId),
                                                        TimeBlockTimeMath.resolveMinuteOfDayMillis(selectedDate, newE, zoneId)
                                                    )
                                                }
                                            },
                                            onVerticalDrag = { change, dragAmount ->
                                                change.consume()
                                                dragAccumulatedPx += dragAmount
                                                val deltaMinutes = (dragAccumulatedPx / hourHeightPx) * 60f
                                                dragPreviewEndMin = BlockGestureMath.resolveBottomResize(
                                                    block.startMinutesOfDay,
                                                    block.endMinutesOfDay,
                                                    deltaMinutes,
                                                    maxMinute
                                                )
                                            }
                                        )
                                    }
                                    .testTag("daily_block_resize_${blockEvent.id}"),
                                contentAlignment = Alignment.Center
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(24.dp)
                                        .height(3.dp)
                                        .clip(CircleShape)
                                        .background(fg.copy(alpha = 0.55f))
                                )
                            }
                        }
                    }
                }
            }

            FloatingActionButton(
                onClick = onAddBlock,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 16.dp, bottom = mawaqeetFabBottomOffset(gap = 10.dp, insideScaffold = false))
                    .testTag("timeblock_add_fab")
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "إضافة كتلة زمنية")
            }
        }
    }
}

@Composable
private fun TimeBlockCategoriesDialog(
    categories: List<TimeBlockCategoryEntity>,
    isDark: Boolean,
    onDismiss: () -> Unit,
    onAdd: (String, String) -> Unit,
    onDelete: (TimeBlockCategoryEntity) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var colorKey by remember { mutableStateOf(ApprovedAccentColors.first().key) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("تصنيفات الكتل الزمنية") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("اسم التصنيف") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(ApprovedAccentColors) { c ->
                        val sel = c.key == colorKey
                        Box(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(c.resolve(isDark))
                                .border(if (sel) 2.dp else 0.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                                .clickable { colorKey = c.key }
                        )
                    }
                }
                Button(
                    onClick = { onAdd(name.trim(), colorKey); name = "" },
                    enabled = name.isNotBlank(),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                ) { Text("إضافة التصنيف") }
                HorizontalDivider()
                categories.forEach { cat ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Box(modifier = Modifier.size(12.dp).clip(CircleShape).background(accentColorByKey(cat.colorKey).resolve(isDark)))
                        Spacer(Modifier.width(8.dp))
                        Text(cat.name, modifier = Modifier.weight(1f))
                        IconButton(onClick = { onDelete(cat) }) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "حذف التصنيف")
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("إغلاق") } }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimeBlockEditorDialog(
    initialDayMillis: Long,
    existing: CalendarEventEntity?,
    prefilledRangeMillis: Pair<Long, Long>? = null,
    categories: List<TimeBlockCategoryEntity>,
    customSounds: List<CustomSoundEntity>,
    use24Hour: Boolean,
    isDark: Boolean,
    tz: TimeZone,
    onAddCustomSound: (CustomSoundEntity) -> Unit,
    onRemoveCustomSound: (CustomSoundEntity) -> Unit,
    onDismiss: () -> Unit,
    onSave: (CalendarEventEntity, String, Boolean) -> Unit,
    onDelete: (() -> Unit)?
) {
    val zoneId = remember(tz.id) { ZoneId.of(tz.id) }
    var title by remember { mutableStateOf(existing?.title ?: "") }
    var selectedCatId by remember { mutableStateOf(existing?.categoryId) }
    var colorKey by remember { mutableStateOf(existing?.effectiveColorKey ?: ApprovedAccentColors.first().key) }
    val initialDate = remember(initialDayMillis, zoneId) { Instant.ofEpochMilli(initialDayMillis).atZone(zoneId).toLocalDate() }
    val defaultStart = existing?.startEpochMillis ?: prefilledRangeMillis?.first ?: TimeBlockTimeMath.resolveLocalDateTimeMillis(initialDate, 9, 0, zoneId)
    val defaultEnd = existing?.endEpochMillis ?: prefilledRangeMillis?.second ?: TimeBlockTimeMath.resolveLocalDateTimeMillis(initialDate, 10, 0, zoneId)
    val initStartCal = remember(defaultStart) { Calendar.getInstance(tz).apply { timeInMillis = defaultStart } }
    val initEndCal = remember(defaultEnd) { Calendar.getInstance(tz).apply { timeInMillis = defaultEnd } }
    var startDateIso by remember {
        mutableStateOf(
            Instant.ofEpochMilli(defaultStart).atZone(zoneId).toLocalDate().toString()
        )
    }
    var startHour by remember { mutableIntStateOf(initStartCal.get(Calendar.HOUR_OF_DAY)) }
    var startMin by remember { mutableIntStateOf(initStartCal.get(Calendar.MINUTE)) }
    var endHour by remember { mutableIntStateOf(initEndCal.get(Calendar.HOUR_OF_DAY)) }
    var endMin by remember { mutableIntStateOf(initEndCal.get(Calendar.MINUTE)) }
    var reminderEnabled by remember { mutableStateOf(existing?.reminderEnabled ?: true) }
    var reminderSoundKey by remember { mutableStateOf(existing?.alertSoundKey ?: "DEFAULT") }
    var reminderSoundUri by remember { mutableStateOf(existing?.alertSoundUri) }
    var shakeOnlyMode by remember { mutableStateOf(existing?.shakeOnlyMode ?: com.example.platform.ShakePolicy.MODE_INHERIT) }
    var recRule by remember {
        mutableStateOf(
            RecurrenceRule(
                type = existing?.recurrenceType ?: "NONE",
                interval = existing?.recurrenceInterval ?: 1,
                unit = existing?.recurrenceUnit ?: "DAY",
                weekdaysCsv = existing?.recurrenceWeekdaysCsv ?: "",
                startDateIso = existing?.recurrenceStartDateIso ?: startDateIso,
                endDateIso = existing?.recurrenceEndDateIso,
                missingDayPolicy = existing?.recurrenceMissingDayPolicy ?: "LAST_DAY"
            )
        )
    }
    var pickDate by remember { mutableStateOf(false) }
    var pickStart by remember { mutableStateOf(false) }
    var pickEnd by remember { mutableStateOf(false) }

    if (pickDate) {
        val initMs = runCatching {
            LocalDate.parse(startDateIso).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()
        }.getOrDefault(defaultStart)
        val datePickerState = rememberDatePickerState(initialSelectedDateMillis = initMs)
        DatePickerDialog(
            onDismissRequest = { pickDate = false },
            confirmButton = {
                TextButton(onClick = {
                    datePickerState.selectedDateMillis?.let { ms ->
                        val iso = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate().toString()
                        startDateIso = iso
                        if (!recRule.isRecurring) recRule = recRule.copy(startDateIso = iso)
                    }
                    pickDate = false
                }) { Text("اختيار") }
            },
            dismissButton = { TextButton(onClick = { pickDate = false }) { Text("إلغاء") } }
        ) {
            DatePicker(state = datePickerState)
        }
    }
    if (pickStart) {
        CircularTimePickerDialog(
            initialHour24 = startHour,
            initialMinute = startMin,
            use24Hour = use24Hour,
            title = "وقت البداية",
            onDismiss = { pickStart = false },
            onConfirm = { h, m -> startHour = h; startMin = m; pickStart = false }
        )
    }
    if (pickEnd) {
        CircularTimePickerDialog(
            initialHour24 = endHour,
            initialMinute = endMin,
            use24Hour = use24Hour,
            title = "وقت النهاية",
            onDismiss = { pickEnd = false },
            onConfirm = { h, m -> endHour = h; endMin = m; pickEnd = false }
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "إضافة كتلة زمنية" else "تعديل الكتلة") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("العنوان") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("block_editor_title")
                )
                OutlinedButton(onClick = { pickDate = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Icon(Icons.Rounded.CalendarToday, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("التاريخ: $startDateIso")
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(onClick = { pickStart = true }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                        Text("من: ${FormatUtils.formatHourMinute(startHour, startMin, use24Hour)}")
                    }
                    OutlinedButton(onClick = { pickEnd = true }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                        Text("إلى: ${FormatUtils.formatHourMinute(endHour, endMin, use24Hour)}")
                    }
                }
                if (categories.isNotEmpty()) {
                    Text("التصنيف", style = MaterialTheme.typography.labelMedium)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        item {
                            FilterChip(
                                selected = selectedCatId == null,
                                onClick = { selectedCatId = null },
                                label = { Text("بدون") },
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                        }
                        items(categories) { cat ->
                            FilterChip(
                                selected = selectedCatId == cat.id,
                                onClick = { selectedCatId = cat.id; colorKey = cat.colorKey },
                                label = { Text(cat.name) },
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                        }
                    }
                }
                Text("اللون (من الألوان العشرة المعتمدة)", style = MaterialTheme.typography.labelMedium)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(ApprovedAccentColors) { c ->
                        val sel = c.key == colorKey
                        Box(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(c.resolve(isDark))
                                .border(if (sel) 2.5.dp else 0.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                                .clickable { colorKey = c.key }
                        )
                    }
                }

                // Advanced Calendar-Date Recurrence Controls
                RecurrenceConfigSection(
                    rule = recRule,
                    defaultStartDateIso = startDateIso,
                    onRuleChange = { recRule = it }
                )

                // Independent Reminder & Sound Picker
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("تنبيه لهذه الكتلة", style = MaterialTheme.typography.labelLarge)
                    Switch(checked = reminderEnabled, onCheckedChange = { reminderEnabled = it })
                }
                if (reminderEnabled) {
                    SoundPickerField(
                        label = "نغمة تنبيه الكتلة",
                        selectedSoundKey = reminderSoundKey,
                        selectedSoundUri = reminderSoundUri,
                        isAdhan = false,
                        customSounds = customSounds,
                        onSelect = { k, u -> reminderSoundKey = k; reminderSoundUri = u },
                        onAddCustomSound = onAddCustomSound,
                        onRemoveCustomSound = onRemoveCustomSound,
                        testTag = "block_sound_picker"
                    )
                    Text("الإيقاف بالهز فقط", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        listOf(
                            com.example.platform.ShakePolicy.MODE_INHERIT to "الإعداد العام",
                            com.example.platform.ShakePolicy.MODE_ON to "مفعّل",
                            com.example.platform.ShakePolicy.MODE_OFF to "غير مفعّل"
                        ).forEach { (modeKey, modeLabel) ->
                            FilterChip(
                                selected = shakeOnlyMode.equals(modeKey, ignoreCase = true),
                                onClick = { shakeOnlyMode = modeKey },
                                label = { Text(modeLabel, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center) },
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                                    .testTag("block_shake_only_$modeKey")
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val chosenDate = runCatching { LocalDate.parse(startDateIso) }
                        .getOrDefault(Instant.ofEpochMilli(initialDayMillis).atZone(zoneId).toLocalDate())
                    val sMs = chosenDate.atTime(startHour, startMin).atZone(zoneId).toInstant().toEpochMilli()
                    val rawEnd = chosenDate.atTime(endHour, endMin).atZone(zoneId).toInstant().toEpochMilli()
                    val eMs = if (rawEnd > sMs) rawEnd else sMs + 30 * 60_000L
                    val catChanged = existing != null && existing.categoryId != null && existing.effectiveColorKey != colorKey
                    val seriesId = if (recRule.isRecurring) existing?.recurrenceSeriesId ?: UUID.randomUUID().toString() else existing?.recurrenceSeriesId
                    val recEndMs = recRule.endDateIso?.takeIf { it.isNotBlank() }?.let {
                        runCatching { LocalDate.parse(it).atTime(23, 59, 59).atZone(zoneId).toInstant().toEpochMilli() }.getOrNull()
                    }
                    val ev = (existing ?: CalendarEventEntity(
                        title = title.trim(),
                        startEpochMillis = sMs,
                        endEpochMillis = eMs,
                        isTimeBlock = true
                    )).copy(
                        title = title.trim(),
                        startEpochMillis = sMs,
                        endEpochMillis = eMs,
                        categoryId = selectedCatId,
                        effectiveColorKey = colorKey,
                        recurrenceType = recRule.type,
                        recurrenceInterval = recRule.interval.coerceAtLeast(1),
                        recurrenceUnit = recRule.unit,
                        recurrenceWeekdaysCsv = recRule.weekdaysCsv,
                        recurrenceStartDateIso = if (recRule.isRecurring) (recRule.startDateIso ?: startDateIso) else null,
                        recurrenceEndDateIso = if (recRule.isRecurring) recRule.endDateIso else null,
                        recurrenceEndEpochMillis = if (recRule.isRecurring) recEndMs else null,
                        recurrenceMissingDayPolicy = recRule.missingDayPolicy,
                        recurrenceSeriesId = if (recRule.isRecurring) seriesId else null,
                        reminderEnabled = reminderEnabled,
                        alertSoundKey = reminderSoundKey,
                        alertSoundUri = reminderSoundUri,
                        shakeOnlyMode = shakeOnlyMode
                    )
                    onSave(ev, colorKey, catChanged)
                },
                enabled = title.isNotBlank(),
                modifier = Modifier.testTag("block_editor_save")
            ) { Text("حفظ") }
        },
        dismissButton = {
            Row {
                if (onDelete != null) {
                    TextButton(onClick = onDelete) { Text("حذف", color = MaterialTheme.colorScheme.error) }
                }
                TextButton(onClick = onDismiss) { Text("إلغاء") }
            }
        }
    )
}

private fun startOfDay(millis: Long, tz: TimeZone): Long {
    return Calendar.getInstance(tz).apply {
        timeInMillis = millis
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis
}

@Composable
private fun YearOverviewBody(
    anchorMillis: Long,
    tz: TimeZone,
    onPickMonth: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val months = remember { HijriCalendar.gregorianMonthNamesAr.mapIndexed { idx, name -> idx to name } }
    val yearLabel = remember(anchorMillis, tz.id) {
        runCatching {
            val c = Calendar.getInstance(tz).apply { timeInMillis = anchorMillis }
            c.get(Calendar.YEAR).toString()
        }.getOrDefault("")
    }
    LazyColumn(
        modifier = modifier.testTag("traditional_yearly_view"),
        contentPadding = PaddingValues(bottom = mawaqeetBottomClearance(extra = 12.dp)),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(months.chunked(3), key = { row -> row.first().first }) { row ->
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { (idx, mName) ->
                    MawaqeetCard(
                        onClick = { onPickMonth(idx) },
                        contentPadding = 14.dp,
                        modifier = Modifier.weight(1f).testTag("trad_year_month_$idx")
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                            Text(mName, style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center)
                            if (yearLabel.isNotBlank()) {
                                Text(
                                    FormatUtils.ltr(yearLabel),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = LocalMawaqeetTokens.current.secondaryText
                                )
                            }
                        }
                    }
                }
                repeat(3 - row.size) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun CalendarSettingsDialog(
    settings: AppSettingsEntity,
    onDismiss: () -> Unit,
    onUpdateSettings: ((AppSettingsEntity) -> AppSettingsEntity) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("إعدادات التقويم") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text("إظهار المناسبات الدينية المحسوبة", modifier = Modifier.weight(1f))
                    Switch(checked = settings.showReligiousOccasions, onCheckedChange = { onUpdateSettings { s -> s.copy(showReligiousOccasions = it) } })
                }
                Text("الاحتفاظ بالمواعيد الماضية", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                    listOf("RETAIN_ALL" to "الاحتفاظ", "AUTO_DELETE" to "حذف تلقائي", "MANUAL" to "يدوي").forEach { (k, l) ->
                        FilterChip(
                            selected = settings.calendarPastRetentionMode == k,
                            onClick = { onUpdateSettings { s -> s.copy(calendarPastRetentionMode = k) } },
                            label = { Text(l, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center) },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        )
                    }
                }
                Text("نطاق ساعات الكتل الزمنية (${settings.timeBlockStartHour}:00 - ${settings.timeBlockEndHour}:00)", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { onUpdateSettings { s -> s.copy(timeBlockStartHour = (s.timeBlockStartHour + 1).coerceAtMost(12)) } }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text("بدء +1") }
                    OutlinedButton(onClick = { onUpdateSettings { s -> s.copy(timeBlockStartHour = (s.timeBlockStartHour - 1).coerceAtLeast(0)) } }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text("بدء -1") }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("إغلاق") } }
    )
}

private fun shiftAnchor(anchor: Long, mode: String, dir: Int, tz: TimeZone): Long {
    val c = Calendar.getInstance(tz).apply { timeInMillis = anchor }
    when (mode) {
        "DAY" -> c.add(Calendar.DAY_OF_MONTH, dir)
        "WEEK" -> c.add(Calendar.WEEK_OF_YEAR, dir)
        "YEAR" -> c.add(Calendar.YEAR, dir)
        else -> c.add(Calendar.MONTH, dir)
    }
    return startOfDay(c.timeInMillis, tz)
}

private fun calendarDowToJavaTime(calDow: Int): Int = when (calDow) {
    Calendar.MONDAY -> 1
    Calendar.TUESDAY -> 2
    Calendar.WEDNESDAY -> 3
    Calendar.THURSDAY -> 4
    Calendar.FRIDAY -> 5
    Calendar.SATURDAY -> 6
    else -> 7
}

private fun buildMonthGridDays(anchorMillis: Long, weekStartDay: Int, tz: TimeZone): List<Long> {
    val order = BlockTimeDateHelpers.weekDayOrder(weekStartDay)
    val c = Calendar.getInstance(tz).apply {
        timeInMillis = anchorMillis
        set(Calendar.DAY_OF_MONTH, 1)
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }
    val leadOffset = order.indexOf(calendarDowToJavaTime(c.get(Calendar.DAY_OF_WEEK))).coerceAtLeast(0)
    c.add(Calendar.DAY_OF_MONTH, -leadOffset)
    return (0 until 42).map { i ->
        val cc = (c.clone() as Calendar).apply { add(Calendar.DAY_OF_MONTH, i) }
        startOfDay(cc.timeInMillis, tz)
    }
}
