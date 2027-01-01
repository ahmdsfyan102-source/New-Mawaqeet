package com.example.ui.screens.study

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.example.data.local.*
import com.example.domain.format.FormatUtils
import com.example.domain.recurrence.RecurrenceRule
import com.example.platform.PdfExporter
import com.example.platform.PdfTableColumn
import com.example.platform.PdfValidationSummary
import com.example.ui.components.CircularTimePickerDialog
import com.example.ui.components.CompactDatePickerField
import com.example.ui.components.MawaqeetCard
import com.example.ui.components.mawaqeetBottomClearance
import com.example.ui.components.MawaqeetEmptyState
import com.example.ui.components.MawaqeetSearchField
import com.example.ui.components.NearestEventCard
import com.example.ui.components.PdfExportPreviewDialog
import com.example.ui.components.RecurrenceConfigSection
import com.example.ui.components.SoundPickerField
import com.example.ui.theme.*
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Calendar
import java.util.TimeZone

private val studyIconOptions = listOf(
    "BOOK" to Icons.Rounded.MenuBook,
    "MATH" to Icons.Rounded.Calculate,
    "SCIENCE" to Icons.Rounded.Science,
    "CODE" to Icons.Rounded.Code,
    "LANG" to Icons.Rounded.Translate,
    "ART" to Icons.Rounded.Palette,
    "HISTORY" to Icons.Rounded.HistoryEdu,
    "SCHOOL" to Icons.Rounded.School
)

private fun studyIcon(key: String) = studyIconOptions.firstOrNull { it.first == key }?.second ?: Icons.Rounded.MenuBook

/**
 * Complete Study section (6 subsections ONLY — NO timetable, NO independent lessons page, NO attachments):
 * - 5-page swipeable summary carousel (auto-advances every 10s, loops 5->1, manual swipe permanently stops auto-rotation for this session)
 * - Unified chronological subject search across Calendar lessons & study items with Arabic type badge
 * - Subjects (unlimited, icon+emoji+color, 2-option delete)
 * - Exams / Assignments / Study Sessions / Projects (bidirectional Calendar sync + local Arabic RTL PDF export)
 * - Selectable Statistics with 5 date filters & delete-history option
 */
@Composable
fun StudyScreen(
    settings: AppSettingsEntity,
    subjects: List<StudySubjectEntity>,
    studyItems: List<StudyItemEntity>,
    crossRefs: List<StudySubjectCrossRef>,
    statHistory: List<StudyStatHistoryEntity>,
    calendarEvents: List<CalendarEventEntity>,
    sakinahPresets: List<SakinahPresetEntity>,
    nowMillis: Long,
    customSounds: List<CustomSoundEntity> = emptyList(),
    onUpsertSubject: (StudySubjectEntity) -> Unit,
    onDeleteSubject: (StudySubjectEntity, Boolean) -> Unit,
    onUpsertItem: (StudyItemEntity, List<Long>) -> Unit,
    onDeleteItem: (StudyItemEntity, Boolean) -> Unit,
    onNavigateToCalendar: () -> Unit = {},
    onAddCustomSound: (CustomSoundEntity) -> Unit = {},
    onRemoveCustomSound: (CustomSoundEntity) -> Unit = {}
) {
    val context = LocalContext.current
    val tokens = LocalMawaqeetTokens.current
    val tz = remember(settings.timeZoneId) { TimeZone.getTimeZone(settings.timeZoneId) }

    var activeTab by remember { mutableIntStateOf(0) } // 0=Home/Search, 1=Subjects, 2=Exams, 3=Assignments, 4=Sessions, 5=Projects, 6=Stats
    var searchQuery by remember { mutableStateOf("") }
    var showSubjectDialog by remember { mutableStateOf(false) }
    var editingSubject by remember { mutableStateOf<StudySubjectEntity?>(null) }
    var deletingSubject by remember { mutableStateOf<StudySubjectEntity?>(null) }
    var editingItemType by remember { mutableStateOf<String?>(null) }
    var editingItem by remember { mutableStateOf<StudyItemEntity?>(null) }
    var deletingItem by remember { mutableStateOf<StudyItemEntity?>(null) }
    var statsCategory by remember { mutableStateOf("GENERAL") }
    var statsFilter by remember { mutableStateOf("MONTH") } // DAY | WEEK | MONTH | YEAR | ALL

    val linksByItem = remember(crossRefs) { crossRefs.groupBy({ it.studyItemId }, { it.subjectId }) }
    val subjectsById = remember(subjects) { subjects.associateBy { it.id } }

    // 5-page carousel data sources
    val nearestLesson = remember(calendarEvents, studyItems, nowMillis) {
        val calLesson = calendarEvents
            .filter { it.sourceType == "LESSON" && it.startEpochMillis >= nowMillis }
            .minByOrNull { it.startEpochMillis }
        calLesson?.let { it.title to it.startEpochMillis }
            ?: studyItems.filter { it.itemType == "LESSON" && it.startEpochMillis >= nowMillis }
                .minByOrNull { it.startEpochMillis }?.let { it.title to it.startEpochMillis }
    }
    val nearestExam = remember(studyItems, nowMillis) {
        studyItems.filter { it.itemType == "EXAM" && it.startEpochMillis >= nowMillis }.minByOrNull { it.startEpochMillis }
    }
    val nearestAssignment = remember(studyItems, nowMillis) {
        studyItems.filter { it.itemType == "ASSIGNMENT" && it.startEpochMillis >= nowMillis && it.status != "COMPLETED" }
            .minByOrNull { it.startEpochMillis }
    }
    val nearestSession = remember(studyItems, nowMillis) {
        studyItems.firstOrNull { it.itemType == "SESSION" && it.status == "IN_PROGRESS" }
            ?: studyItems.filter { it.itemType == "SESSION" && it.startEpochMillis >= nowMillis }.minByOrNull { it.startEpochMillis }
    }
    val nearestProject = remember(studyItems, nowMillis) {
        studyItems.filter { it.itemType == "PROJECT" && it.startEpochMillis >= nowMillis && it.status != "COMPLETED" }
            .minByOrNull { it.startEpochMillis }
    }

    val pagerState = rememberPagerState(pageCount = { 5 })
    val isDragged by pagerState.interactionSource.collectIsDraggedAsState()
    var autoRotateEnabled by remember { mutableStateOf(true) }

    // Manual swipe permanently stops auto-rotation for this page session
    LaunchedEffect(isDragged) {
        if (isDragged) autoRotateEnabled = false
    }
    LaunchedEffect(autoRotateEnabled, pagerState.currentPage) {
        if (autoRotateEnabled) {
            delay(10_000L)
            if (autoRotateEnabled) {
                pagerState.animateScrollToPage((pagerState.currentPage + 1) % 5)
            }
        }
    }

    // Subject dialogs
    if (showSubjectDialog || editingSubject != null) {
        SubjectEditorDialog(
            existing = editingSubject,
            isDark = tokens.isDark,
            onDismiss = { showSubjectDialog = false; editingSubject = null },
            onSave = {
                onUpsertSubject(it)
                showSubjectDialog = false
                editingSubject = null
            }
        )
    }

    if (deletingSubject != null) {
        val sub = deletingSubject!!
        val linkedCount = crossRefs.count { it.subjectId == sub.id }
        AlertDialog(
            onDismissRequest = { deletingSubject = null },
            title = { Text("حذف المادة: ${sub.name}") },
            text = { Text("ترتبط بهذه المادة $linkedCount أنشطة دراسية. اختر طريقة الحذف:") },
            confirmButton = {
                Button(
                    onClick = { onDeleteSubject(sub, true); deletingSubject = null },
                    colors = ButtonDefaults.buttonColors(containerColor = tokens.errorColor)
                ) { Text("حذف المادة والأنشطة المرتبطة") }
            },
            dismissButton = {
                OutlinedButton(onClick = { onDeleteSubject(sub, false); deletingSubject = null }) {
                    Text("حذف المادة فقط")
                }
            }
        )
    }

    if (editingItemType != null || editingItem != null) {
        val type = editingItem?.itemType ?: editingItemType ?: "EXAM"
        StudyItemEditorDialog(
            itemType = type,
            existing = editingItem,
            existingSubjectIds = editingItem?.let { linksByItem[it.id].orEmpty() }.orEmpty(),
            subjects = subjects,
            sakinahPresets = sakinahPresets,
            use24Hour = settings.use24Hour,
            isDark = tokens.isDark,
            tz = tz,
            primaryCalendarSystem = settings.primaryCalendarSystem,
            hijriOffsetDays = settings.hijriOffset,
            weekStartDay = settings.weekStartDay,
            customSounds = customSounds,
            onAddCustomSound = onAddCustomSound,
            onRemoveCustomSound = onRemoveCustomSound,
            onDismiss = { editingItemType = null; editingItem = null },
            onSave = { item, sIds ->
                onUpsertItem(item, sIds)
                editingItemType = null
                editingItem = null
            }
        )
    }

    if (deletingItem != null) {
        val item = deletingItem!!
        AlertDialog(
            onDismissRequest = { deletingItem = null },
            title = { Text("حذف «${item.title}»") },
            text = { Text("هل تريد حذف سجل الإحصائيات التاريخي لهذا النشاط أيضاً أم الاحتفاظ به؟") },
            confirmButton = {
                Button(
                    onClick = { onDeleteItem(item, true); deletingItem = null },
                    colors = ButtonDefaults.buttonColors(containerColor = tokens.errorColor)
                ) { Text("حذف مع الإحصائيات") }
            },
            dismissButton = {
                OutlinedButton(onClick = { onDeleteItem(item, false); deletingItem = null }) {
                    Text("حذف والاحتفاظ بالإحصائيات")
                }
            }
        )
    }

    var pendingPdfExport by remember { mutableStateOf<Pair<String, List<StudyItemEntity>>?>(null) }

    pendingPdfExport?.let { (titleAr, list) ->
        val columns = listOf(
            PdfTableColumn("م", 0.45f),
            PdfTableColumn("العنوان", 1.7f),
            PdfTableColumn("التاريخ والوقت", 1.3f),
            PdfTableColumn("المواد", 1.2f),
            PdfTableColumn("الحالة", 0.9f),
            PdfTableColumn("الدرجة", 0.85f)
        )
        val rows = list.mapIndexed { idx, it ->
            val subNames = linksByItem[it.id].orEmpty().mapNotNull { id -> subjectsById[id]?.name }.joinToString("، ").ifBlank { "—" }
            val dt = "${FormatUtils.formatDateShortAr(it.startEpochMillis, tz.id)}\n${FormatUtils.formatTime(it.startEpochMillis, tz.id, settings.use24Hour)}"
            val statusAr = when (it.status.uppercase()) {
                "COMPLETED", "DONE" -> "مكتمل"
                "CANCELLED" -> "ملغي"
                "IN_PROGRESS" -> "جارٍ"
                else -> "قادم"
            }
            listOf("${idx + 1}", it.title, dt, subNames, statusAr, it.scoreText.ifBlank { "—" })
        }
        PdfExportPreviewDialog(
            summary = PdfValidationSummary(
                title = "مواقيت — $titleAr (${list.size} سجل)",
                estimatedPages = kotlin.math.max(1, (list.size + 11) / 12),
                tableCount = 1,
                imageCount = 0,
                missingImageCount = 0,
                checklistCount = 0,
                drawingCount = 0,
                warnings = emptyList()
            ),
            suggestedFileName = "mawaqeet_study_${System.currentTimeMillis()}.pdf",
            onGeneratePdf = { mode ->
                PdfExporter.exportStructuredTablePdf(
                    context = context,
                    title = "مواقيت — $titleAr",
                    subtitle = "تقرير دراسي منظم بجدول عربي متعدد الأعمدة (RTL)",
                    columns = columns,
                    rows = rows,
                    fontKey = settings.fontKey,
                    appearanceMode = mode,
                    fileName = "study_${System.currentTimeMillis()}.pdf"
                )
            },
            onDismiss = { pendingPdfExport = null }
        )
    }

    fun exportListPdf(titleAr: String, list: List<StudyItemEntity>) {
        pendingPdfExport = titleAr to list
    }

    val tabs = listOf("الملخص", "المواد", "الاختبارات", "الواجبات", "المذاكرة", "المشاريع", "الإحصائيات")

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = tokens.spacing.screenPadding),
        contentPadding = PaddingValues(top = 6.dp, bottom = mawaqeetBottomClearance(extra = 12.dp)),
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.itemGap)
    ) {
        // 5-Page Swipeable Carousel
        item {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                HorizontalPager(state = pagerState, modifier = Modifier.fillMaxWidth().testTag("study_carousel")) { page ->
                    when (page) {
                        0 -> NearestEventCard(
                            badgeLabel = "أقرب درس (من التقويم)",
                            eventTitle = nearestLesson?.first,
                            eventDateTime = nearestLesson?.let { FormatUtils.formatDateShortAr(it.second, tz.id) },
                            countdownText = nearestLesson?.let { FormatUtils.formatCountdown(it.second - nowMillis) },
                            emptyMessage = "لا توجد دروس مجدولة في التقويم",
                            icon = Icons.Rounded.Class,
                            onClick = onNavigateToCalendar
                        )
                        1 -> NearestEventCard(
                            badgeLabel = "أقرب اختبار قادم",
                            eventTitle = nearestExam?.title,
                            eventDateTime = nearestExam?.let { FormatUtils.formatDateShortAr(it.startEpochMillis, tz.id) },
                            countdownText = nearestExam?.let { FormatUtils.formatDetailedCountdown(it.startEpochMillis - nowMillis) },
                            emptyMessage = "لا توجد اختبارات قادمة",
                            icon = Icons.Rounded.Quiz,
                            onClick = { activeTab = 2 }
                        )
                        2 -> NearestEventCard(
                            badgeLabel = "أقرب واجب وتكليف",
                            eventTitle = nearestAssignment?.title,
                            eventDateTime = nearestAssignment?.let { FormatUtils.formatDateShortAr(it.startEpochMillis, tz.id) },
                            countdownText = nearestAssignment?.let { FormatUtils.formatCountdown(it.startEpochMillis - nowMillis) },
                            emptyMessage = "لا توجد واجبات قادمة",
                            icon = Icons.Rounded.Assignment,
                            onClick = { activeTab = 3 }
                        )
                        3 -> NearestEventCard(
                            badgeLabel = if (nearestSession?.status == "IN_PROGRESS") "جلسة مذاكرة نشطة" else "أقرب جلسة مذاكرة",
                            eventTitle = nearestSession?.title,
                            eventDateTime = nearestSession?.let { FormatUtils.formatTime(it.startEpochMillis, tz.id, settings.use24Hour) },
                            countdownText = nearestSession?.let {
                                if (it.status == "IN_PROGRESS") "جارية الآن" else FormatUtils.formatCountdown(it.startEpochMillis - nowMillis)
                            },
                            emptyMessage = "لا توجد جلسات مذاكرة مجدولة",
                            icon = Icons.Rounded.Timer,
                            onClick = { activeTab = 4 }
                        )
                        else -> NearestEventCard(
                            badgeLabel = "أقرب مشروع دراسي",
                            eventTitle = nearestProject?.title,
                            eventDateTime = nearestProject?.let { FormatUtils.formatDateShortAr(it.startEpochMillis, tz.id) },
                            countdownText = nearestProject?.let { FormatUtils.formatCountdown(it.startEpochMillis - nowMillis) },
                            emptyMessage = "لا توجد مشاريع قادمة",
                            icon = Icons.Rounded.Workspaces,
                            onClick = { activeTab = 5 }
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    repeat(5) { idx ->
                        val active = pagerState.currentPage == idx
                        Box(
                            modifier = Modifier
                                .size(if (active) 10.dp else 7.dp)
                                .clip(CircleShape)
                                .background(if (active) tokens.gold else MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
                        )
                    }
                    if (!autoRotateEnabled) {
                        Spacer(Modifier.width(8.dp))
                        Text("تم إيقاف التبديل التلقائي", style = MaterialTheme.typography.labelSmall, color = tokens.secondaryText)
                    }
                }
            }
        }

        // 6 Subsection Navigation Chips + Summary
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(tabs.indices.toList()) { idx ->
                    FilterChip(
                        selected = activeTab == idx,
                        onClick = { activeTab = idx },
                        label = { Text(tabs[idx]) },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("study_tab_$idx")
                    )
                }
            }
        }

        when (activeTab) {
            0 -> {
                // Unified Chronological Subject Search
                item {
                    MawaqeetSearchField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = "بحث موحّد بالمادة أو العنوان...",
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                val q = searchQuery.trim()
                val matches = studyItems.filter { item ->
                    if (q.isEmpty()) true
                    else {
                        val subNames = linksByItem[item.id].orEmpty().mapNotNull { subjectsById[it]?.name }
                        item.title.contains(q, true) || subNames.any { it.contains(q, true) }
                    }
                }.sortedBy { it.startEpochMillis }
                if (matches.isEmpty()) {
                    item {
                        MawaqeetEmptyState(
                            icon = Icons.Rounded.School,
                            title = "لا توجد أنشطة دراسية بعد",
                            subtitle = "ابدأ بإضافة مادة دراسية أو اختبار أو واجب (بدون مرفقات وبدون جدول دراسي مستقل)."
                        )
                    }
                } else {
                    items(matches, key = { it.id }) { item ->
                        val badge = when (item.itemType) {
                            "LESSON" -> "درس"
                            "EXAM" -> "اختبار"
                            "ASSIGNMENT" -> "واجب"
                            "SESSION" -> "جلسة مذاكرة"
                            else -> "مشروع"
                        }
                        val subText = linksByItem[item.id].orEmpty().mapNotNull { subjectsById[it]?.name }.joinToString("، ")
                        StudyItemCard(
                            item = item,
                            badge = badge,
                            subjectNames = subText,
                            tz = tz,
                            use24Hour = settings.use24Hour,
                            onEdit = { editingItem = item },
                            onToggleDone = {
                                val next = if (item.status == "COMPLETED") "UPCOMING" else "COMPLETED"
                                onUpsertItem(item.copy(status = next), linksByItem[item.id].orEmpty())
                            },
                            onDelete = { deletingItem = item }
                        )
                    }
                }
            }
            1 -> {
                item {
                    Button(
                        onClick = { showSubjectDialog = true },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("study_add_subject_btn")
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("إضافة مادة دراسية")
                    }
                }
                if (subjects.isEmpty()) {
                    item { MawaqeetEmptyState(Icons.Rounded.MenuBook, "لا توجد مواد مسجلة", "أضف موادك مع لون وأيقونة أو رمز تعبيري.") }
                } else {
                    items(subjects, key = { it.id }) { sub ->
                        val col = accentColorByKey(sub.colorKey).resolve(tokens.isDark)
                        MawaqeetCard(contentPadding = 12.dp) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(col),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (sub.emoji.isNotBlank()) Text(sub.emoji, style = MaterialTheme.typography.titleLarge)
                                    else Icon(studyIcon(sub.iconKey), contentDescription = sub.name, tint = ContrastUtils.onColor(col))
                                }
                                Spacer(Modifier.width(12.dp))
                                Text(sub.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                                IconButton(onClick = { editingSubject = sub }) { Icon(Icons.Rounded.Edit, contentDescription = "تعديل") }
                                IconButton(onClick = { deletingSubject = sub }) { Icon(Icons.Rounded.DeleteOutline, contentDescription = "حذف", tint = tokens.errorColor) }
                            }
                        }
                    }
                }
            }
            2, 3, 4, 5 -> {
                val (typeKey, labelAr, badge) = when (activeTab) {
                    2 -> Triple("EXAM", "الاختبارات", "اختبار")
                    3 -> Triple("ASSIGNMENT", "الواجبات والتكاليف", "واجب")
                    4 -> Triple("SESSION", "المذاكرة والمراجعة", "جلسة مذاكرة")
                    else -> Triple("PROJECT", "المشاريع الدراسية", "مشروع")
                }
                val filtered = studyItems.filter { it.itemType == typeKey }.sortedBy { it.startEpochMillis }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = { editingItemType = typeKey },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("إضافة $badge")
                        }
                        if (typeKey != "SESSION" && filtered.isNotEmpty()) {
                            OutlinedButton(
                                onClick = { exportListPdf(labelAr, filtered) },
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Icon(Icons.Rounded.PictureAsPdf, contentDescription = "تصدير PDF")
                                Spacer(Modifier.width(4.dp))
                                Text("PDF")
                            }
                        }
                    }
                }
                if (filtered.isEmpty()) {
                    item { MawaqeetEmptyState(Icons.Rounded.School, "لا توجد عناصر في $labelAr", "أضف أول سجل وسيتم ربطه بالتقويم تلقائياً.") }
                } else {
                    items(filtered, key = { it.id }) { item ->
                        StudyItemCard(
                            item = item,
                            badge = badge,
                            subjectNames = linksByItem[item.id].orEmpty().mapNotNull { subjectsById[it]?.name }.joinToString("، "),
                            tz = tz,
                            use24Hour = settings.use24Hour,
                            onEdit = { editingItem = item },
                            onToggleDone = {
                                val next = if (item.status == "COMPLETED") "UPCOMING" else "COMPLETED"
                                onUpsertItem(item.copy(status = next), linksByItem[item.id].orEmpty())
                            },
                            onDelete = { deletingItem = item }
                        )
                    }
                }
            }
            else -> {
                // Statistics with selectable category & date filter
                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(
                            "GENERAL" to "عام", "SUBJECT" to "حسب المادة",
                            "EXAM" to "الاختبارات", "ASSIGNMENT" to "الواجبات",
                            "SESSION" to "الجلسات", "PROJECT" to "المشاريع"
                        ).forEach { (k, lbl) ->
                            item {
                                FilterChip(
                                    selected = statsCategory == k,
                                    onClick = { statsCategory = k },
                                    label = { Text(lbl) },
                                    modifier = Modifier.heightIn(min = 48.dp)
                                )
                            }
                        }
                    }
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        listOf("DAY" to "يومي", "WEEK" to "أسبوعي", "MONTH" to "شهري", "YEAR" to "سنوي", "ALL" to "الكل").forEach { (k, lbl) ->
                            FilterChip(
                                selected = statsFilter == k,
                                onClick = { statsFilter = k },
                                label = { Text(lbl, maxLines = 1) },
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                            )
                        }
                    }
                }
                val cutoff = when (statsFilter) {
                    "DAY" -> nowMillis - 86_400_000L
                    "WEEK" -> nowMillis - 7L * 86_400_000L
                    "MONTH" -> nowMillis - 30L * 86_400_000L
                    "YEAR" -> nowMillis - 365L * 86_400_000L
                    else -> 0L
                }
                val scopedStats = statHistory.filter {
                    it.recordedAtMillis >= cutoff && (statsCategory == "GENERAL" || statsCategory == "SUBJECT" || it.itemType == statsCategory)
                }
                item {
                    MawaqeetCard(tintColor = tokens.goldContainer) {
                        Text("ملخص الإحصائيات", style = MaterialTheme.typography.titleMedium, color = tokens.onGoldContainer)
                        Spacer(Modifier.height(6.dp))
                        Text("عدد الأنشطة المكتملة: ${scopedStats.size}", style = MaterialTheme.typography.bodyLarge, color = tokens.onGoldContainer)
                        Text("إجمالي دقائق الدراسة: ${scopedStats.sumOf { it.durationMinutes }} دقيقة", style = MaterialTheme.typography.bodyMedium, color = tokens.onGoldContainer)
                        Text("عدد المواد الحالية: ${subjects.size}", style = MaterialTheme.typography.bodyMedium, color = tokens.onGoldContainer)
                    }
                }
            }
        }
    }
}

@Composable
private fun StudyItemCard(
    item: StudyItemEntity,
    badge: String,
    subjectNames: String,
    tz: TimeZone,
    use24Hour: Boolean,
    onEdit: () -> Unit,
    onToggleDone: () -> Unit,
    onDelete: () -> Unit
) {
    val tokens = LocalMawaqeetTokens.current
    val accent = accentColorByKey(item.colorKey)
    val accentCol = accent.resolve(tokens.isDark)
    val onAccent = ContrastUtils.onColor(accentCol)
    MawaqeetCard(onClick = onEdit, contentPadding = 12.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onToggleDone) {
                Icon(
                    if (item.status == "COMPLETED") Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                    contentDescription = if (item.status == "COMPLETED") "مكتمل" else "غير مكتمل",
                    tint = if (item.status == "COMPLETED") tokens.successColor else tokens.secondaryText
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(
                        modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(accentCol).padding(horizontal = 6.dp, vertical = 2.dp)
                    ) { Text(badge, style = MaterialTheme.typography.labelSmall, color = onAccent, fontWeight = FontWeight.Bold) }
                    Text(item.title, style = MaterialTheme.typography.titleSmall)
                }
                Text(
                    "${FormatUtils.formatDateShortAr(item.startEpochMillis, tz.id)} • ${FormatUtils.formatTime(item.startEpochMillis, tz.id, use24Hour)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.secondaryText
                )
                if (subjectNames.isNotBlank()) Text("المواد: $subjectNames", style = MaterialTheme.typography.bodySmall, color = tokens.goldText)
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Rounded.DeleteOutline, contentDescription = "حذف", tint = tokens.errorColor)
            }
        }
    }
}

@Composable
private fun SubjectEditorDialog(
    existing: StudySubjectEntity?,
    isDark: Boolean,
    onDismiss: () -> Unit,
    onSave: (StudySubjectEntity) -> Unit
) {
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var colorKey by remember { mutableStateOf(existing?.colorKey ?: ApprovedAccentColors.first().key) }
    var iconKey by remember { mutableStateOf(existing?.iconKey ?: "BOOK") }
    var emoji by remember { mutableStateOf(existing?.emoji ?: "") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "مادة جديدة" else "تعديل المادة") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("اسم المادة") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = emoji, onValueChange = { emoji = it.take(2) }, label = { Text("رمز تعبيري اختياري (إيموجي)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Text("الأيقونة", style = MaterialTheme.typography.labelMedium)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(studyIconOptions) { (k, ic) ->
                        FilterChip(
                            selected = iconKey == k,
                            onClick = { iconKey = k },
                            label = { Icon(ic, contentDescription = k, modifier = Modifier.size(18.dp)) },
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                    }
                }
                Text("اللون", style = MaterialTheme.typography.labelMedium)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(ApprovedAccentColors) { c ->
                        val col = c.resolve(isDark)
                        Box(
                            modifier = Modifier.minimumInteractiveComponentSize().size(32.dp).clip(CircleShape).background(col)
                                .border(if (colorKey == c.key) 2.5.dp else 0.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                                .clickable { colorKey = c.key }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(existing?.copy(name = name.trim(), colorKey = colorKey, iconKey = iconKey, emoji = emoji.trim())
                        ?: StudySubjectEntity(name = name.trim(), colorKey = colorKey, iconKey = iconKey, emoji = emoji.trim()))
                },
                enabled = name.isNotBlank()
            ) { Text("حفظ") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } }
    )
}

@Composable
private fun StudyItemEditorDialog(
    itemType: String,
    existing: StudyItemEntity?,
    existingSubjectIds: List<Long>,
    subjects: List<StudySubjectEntity>,
    sakinahPresets: List<SakinahPresetEntity>,
    use24Hour: Boolean,
    isDark: Boolean,
    tz: TimeZone,
    primaryCalendarSystem: String,
    hijriOffsetDays: Int,
    weekStartDay: Int,
    customSounds: List<CustomSoundEntity>,
    onAddCustomSound: (CustomSoundEntity) -> Unit,
    onRemoveCustomSound: (CustomSoundEntity) -> Unit,
    onDismiss: () -> Unit,
    onSave: (StudyItemEntity, List<Long>) -> Unit
) {
    var title by remember { mutableStateOf(existing?.title ?: "") }
    var desc by remember { mutableStateOf(existing?.description ?: "") }
    var score by remember { mutableStateOf(existing?.scoreText ?: "") }
    var colorKey by remember { mutableStateOf(existing?.colorKey ?: ApprovedAccentColors[1].key) }
    var selectedSubIds by remember { mutableStateOf(existingSubjectIds.toSet()) }
    var selectedSakinahId by remember { mutableStateOf(existing?.sakinahPresetId) }
    val initMillis = remember { existing?.startEpochMillis ?: (System.currentTimeMillis() + 3_600_000L) }
    val initCal = remember { Calendar.getInstance(tz).apply { timeInMillis = initMillis } }
    var selectedDate by remember {
        mutableStateOf(
            Instant.ofEpochMilli(initMillis).atZone(ZoneId.of(tz.id)).toLocalDate()
        )
    }
    var hour by remember { mutableIntStateOf(initCal.get(Calendar.HOUR_OF_DAY)) }
    var minute by remember { mutableIntStateOf(initCal.get(Calendar.MINUTE)) }
    var pickTime by remember { mutableStateOf(false) }
    val defaultDateIso = remember(selectedDate) { selectedDate.toString() }
    var recRule by remember {
        mutableStateOf(
            RecurrenceRule(
                type = existing?.recurrenceType ?: "NONE",
                interval = existing?.recurrenceInterval ?: 1,
                unit = existing?.recurrenceUnit ?: "WEEK",
                weekdaysCsv = existing?.recurrenceWeekdaysCsv ?: "",
                startDateIso = existing?.recurrenceStartDateIso ?: defaultDateIso,
                endDateIso = existing?.recurrenceEndDateIso
            )
        )
    }
    var soundKey by remember { mutableStateOf(existing?.alertSoundKey ?: "DEFAULT") }
    var soundUri by remember { mutableStateOf(existing?.alertSoundUri) }

    if (pickTime) {
        CircularTimePickerDialog(hour, minute, use24Hour, onDismiss = { pickTime = false }, onConfirm = { h, m -> hour = h; minute = m; pickTime = false })
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "إضافة نشاط دراسي" else "تعديل النشاط") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("العنوان") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = desc, onValueChange = { desc = it }, label = { Text("الوصف (اختياري)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (itemType == "EXAM" || itemType == "ASSIGNMENT" || itemType == "PROJECT") {
                    OutlinedTextField(value = score, onValueChange = { score = it }, label = { Text("الدرجة (اختياري)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
                CompactDatePickerField(
                    label = "التاريخ",
                    selectedDate = selectedDate,
                    primaryCalendarSystem = primaryCalendarSystem,
                    hijriOffsetDays = hijriOffsetDays,
                    weekStartDay = weekStartDay,
                    onSelect = { selectedDate = it },
                    testTag = "study_item_date"
                )
                OutlinedButton(onClick = { pickTime = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text("الوقت: ${FormatUtils.formatHourMinute(hour, minute, use24Hour)}")
                }
                RecurrenceConfigSection(
                    rule = recRule,
                    defaultStartDateIso = defaultDateIso,
                    onRuleChange = { recRule = it }
                )
                SoundPickerField(
                    label = "نغمة تنبيه النشاط الدراسي",
                    selectedSoundKey = soundKey,
                    selectedSoundUri = soundUri,
                    isAdhan = false,
                    customSounds = customSounds,
                    onSelect = { k, u -> soundKey = k; soundUri = u },
                    onAddCustomSound = onAddCustomSound,
                    onRemoveCustomSound = onRemoveCustomSound,
                    testTag = "study_sound_picker"
                )
                if (subjects.isNotEmpty()) {
                    Text("ربط بمواد (اختياري)", style = MaterialTheme.typography.labelMedium)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(subjects) { s ->
                            val sel = s.id in selectedSubIds
                            FilterChip(
                                selected = sel,
                                onClick = { selectedSubIds = if (sel) selectedSubIds - s.id else selectedSubIds + s.id },
                                label = { Text(s.name) },
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                        }
                    }
                }
                if (sakinahPresets.isNotEmpty()) {
                    Text("ربط بجلسة سكينة (اختياري)", style = MaterialTheme.typography.labelMedium)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        item { FilterChip(selected = selectedSakinahId == null, onClick = { selectedSakinahId = null }, label = { Text("بدون") }, modifier = Modifier.heightIn(min = 48.dp)) }
                        items(sakinahPresets) { p ->
                            FilterChip(selected = selectedSakinahId == p.id, onClick = { selectedSakinahId = p.id }, label = { Text(p.name) }, modifier = Modifier.heightIn(min = 48.dp))
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val cal = Calendar.getInstance(tz).apply {
                        set(selectedDate.year, selectedDate.monthValue - 1, selectedDate.dayOfMonth, hour, minute, 0)
                        set(Calendar.MILLISECOND, 0)
                    }
                    val item = existing?.copy(
                        title = title.trim(), description = desc.trim(), scoreText = score.trim(),
                        startEpochMillis = cal.timeInMillis, endEpochMillis = cal.timeInMillis + 3_600_000L,
                        colorKey = colorKey, sakinahPresetId = selectedSakinahId,
                        recurrenceType = recRule.type,
                        recurrenceInterval = recRule.interval.coerceAtLeast(1),
                        recurrenceUnit = recRule.unit,
                        recurrenceWeekdaysCsv = recRule.weekdaysCsv,
                        recurrenceStartDateIso = if (recRule.isRecurring) recRule.startDateIso ?: defaultDateIso else null,
                        recurrenceEndDateIso = if (recRule.isRecurring) recRule.endDateIso else null,
                        alertSoundKey = soundKey,
                        alertSoundUri = soundUri
                    ) ?: StudyItemEntity(
                        itemType = itemType, title = title.trim(), description = desc.trim(), scoreText = score.trim(),
                        startEpochMillis = cal.timeInMillis, endEpochMillis = cal.timeInMillis + 3_600_000L,
                        colorKey = colorKey, sakinahPresetId = selectedSakinahId,
                        recurrenceType = recRule.type,
                        recurrenceInterval = recRule.interval.coerceAtLeast(1),
                        recurrenceUnit = recRule.unit,
                        recurrenceWeekdaysCsv = recRule.weekdaysCsv,
                        recurrenceStartDateIso = if (recRule.isRecurring) recRule.startDateIso ?: defaultDateIso else null,
                        recurrenceEndDateIso = if (recRule.isRecurring) recRule.endDateIso else null,
                        alertSoundKey = soundKey,
                        alertSoundUri = soundUri
                    )
                    onSave(item, selectedSubIds.toList())
                },
                enabled = title.isNotBlank()
            ) { Text("حفظ") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } }
    )
}
