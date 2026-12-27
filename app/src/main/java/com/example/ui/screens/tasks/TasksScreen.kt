package com.example.ui.screens.tasks

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.example.data.local.*
import com.example.domain.format.FormatUtils
import com.example.domain.recurrence.RecurrenceRule
import com.example.ui.components.MawaqeetCard
import com.example.ui.components.MawaqeetEmptyState
import com.example.ui.components.NearestEventCard
import com.example.ui.components.RecurrenceConfigSection
import com.example.ui.components.SoundPickerField
import com.example.ui.theme.LocalMawaqeetTokens

private val taskPriorities = listOf(
    "LOW" to "منخفضة",
    "MEDIUM" to "متوسطة",
    "HIGH" to "عالية",
    "URGENT" to "عاجلة"
)

private val taskStatuses = listOf(
    Triple("NOT_STARTED", "لم تبدأ", Icons.Rounded.RadioButtonUnchecked),
    Triple("IN_PROGRESS", "قيد التنفيذ", Icons.Rounded.Pending),
    Triple("COMPLETED", "مكتملة", Icons.Rounded.CheckCircle),
    Triple("POSTPONED", "مؤجلة", Icons.Rounded.Schedule),
    Triple("CANCELLED", "ملغاة", Icons.Rounded.Cancel)
)

/**
 * Complete local Task Manager (Prompt 2):
 * - NO media/attachments on Tasks
 * - Unlimited nested subtasks with real completion %
 * - 4 priorities + 5 statuses (label + icon + color, never color-only)
 * - 4 display modes: Chronological list, Cards, Kanban, Task Calendar
 * - Dedicated Overdue section respecting user policy (Keep overdue vs Auto-move)
 * - 3-option parent deletion (Promote, Independent, Delete Descendants) + Trash restore
 * - Dedicated Tasks Settings dialog inside Tasks
 */
@Composable
fun TasksScreen(
    settings: AppSettingsEntity,
    tasks: List<TaskEntity>,
    folders: List<TaskFolderEntity>,
    categories: List<TaskCategoryEntity>,
    projects: List<TaskProjectEntity>,
    history: List<TaskHistoryEntity>,
    customSounds: List<CustomSoundEntity> = emptyList(),
    onUpdateSettings: ((AppSettingsEntity) -> AppSettingsEntity) -> Unit,
    onUpsertTask: (TaskEntity) -> Unit,
    onDeleteParentTask: (TaskEntity, String, Boolean) -> Unit,
    onRestoreTask: (TaskEntity) -> Unit,
    onDeleteTaskPermanent: (TaskEntity) -> Unit,
    onUpsertFolder: (TaskFolderEntity) -> Unit,
    onUpsertProject: (TaskProjectEntity) -> Unit,
    onAddCustomSound: (CustomSoundEntity) -> Unit = {},
    onRemoveCustomSound: (CustomSoundEntity) -> Unit = {}
) {
    val tokens = LocalMawaqeetTokens.current
    val todayIso = remember(settings.timeZoneId) { MawaqeetRepository.todayIso(settings.timeZoneId) }

    var showCreate by remember { mutableStateOf(false) }
    var editingTask by remember { mutableStateOf<TaskEntity?>(null) }
    var parentForNewSubtask by remember { mutableStateOf<TaskEntity?>(null) }
    var deletingParent by remember { mutableStateOf<TaskEntity?>(null) }
    var showTrash by remember { mutableStateOf(false) }
    var showStats by remember { mutableStateOf(false) }
    var showTasksSettings by remember { mutableStateOf(false) }
    var statusFilter by remember { mutableStateOf("ALL") }

    val activeTasks = remember(tasks) { tasks.filter { it.trashDeletedAtMillis == null } }
    val trashedTasks = remember(tasks) { tasks.filter { it.trashDeletedAtMillis != null } }
    val childrenByParent = remember(activeTasks) { activeTasks.groupBy { it.parentTaskId } }
    val overdueTasks = remember(activeTasks, todayIso) {
        activeTasks.filter { !it.isCompleted && it.status != "CANCELLED" && it.dueDateIso != null && it.dueDateIso < todayIso }
    }
    val nearestTask = remember(activeTasks, todayIso) {
        activeTasks.filter { !it.isCompleted && it.dueDateIso != null && it.dueDateIso >= todayIso }.minByOrNull { it.dueDateIso!! }
    }
    val flattened = remember(activeTasks, statusFilter) {
        TaskTreeHelper.flattenTaskTree(activeTasks, statusFilter)
    }

    fun directChildCount(parentId: Long): Int = childrenByParent[parentId]?.size ?: 0
    fun completionPercent(parentId: Long): Int = TaskTreeHelper.descendantCompletionPercent(parentId, childrenByParent)
    fun descendantCount(parentId: Long): Int = TaskTreeHelper.countDescendants(parentId, childrenByParent)

    if (showTasksSettings) {
        AlertDialog(
            onDismissRequest = { showTasksSettings = false },
            title = { Text("إعدادات المهام") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("سياسة المهام المتأخرة:", style = MaterialTheme.typography.labelLarge)
                    listOf(
                        "KEEP_OVERDUE" to "إبقاؤها في قسم المتأخرات",
                        "AUTO_MOVE_NEXT_DAY" to "نقلها تلقائياً لليوم التالي"
                    ).forEach { (k, lbl) ->
                        FilterChip(
                            selected = settings.tasksOverduePolicy == k,
                            onClick = { onUpdateSettings { it.copy(tasksOverduePolicy = k) } },
                            label = { Text(lbl) },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showTasksSettings = false }) { Text("إغلاق") } }
        )
    }

    if (showCreate || editingTask != null || parentForNewSubtask != null) {
        TaskEditorDialog(
            existing = editingTask,
            parentTask = parentForNewSubtask,
            allActiveTasks = activeTasks,
            defaultDateIso = todayIso,
            folders = folders,
            projects = projects,
            customSounds = customSounds,
            onAddCustomSound = onAddCustomSound,
            onRemoveCustomSound = onRemoveCustomSound,
            onDismiss = { showCreate = false; editingTask = null; parentForNewSubtask = null },
            onSave = { onUpsertTask(it); showCreate = false; editingTask = null; parentForNewSubtask = null }
        )
    }

    if (deletingParent != null) {
        val parent = deletingParent!!
        val kids = directChildCount(parent.id)
        val totalDesc = descendantCount(parent.id)
        AlertDialog(
            onDismissRequest = { deletingParent = null },
            title = { Text("حذف المهمة «${parent.title}»") },
            text = { Text("تحتوي على $kids مهمة فرعية مباشرة ($totalDesc إجمالياً). اختر طريقة التعامل مع المهام الفرعية:") },
            confirmButton = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(onClick = { onDeleteParentTask(parent, "PROMOTE", true); deletingParent = null }, modifier = Modifier.fillMaxWidth()) { Text("رفع الفرعيات مستوى واحداً") }
                    OutlinedButton(onClick = { onDeleteParentTask(parent, "INDEPENDENT", true); deletingParent = null }, modifier = Modifier.fillMaxWidth()) { Text("إبقاء الفرعيات كمهام مستقلة") }
                    Button(onClick = { onDeleteParentTask(parent, "DELETE_ALL", true); deletingParent = null }, colors = ButtonDefaults.buttonColors(containerColor = tokens.errorColor), modifier = Modifier.fillMaxWidth()) { Text("حذف المهمة وجميع فرعياتها") }
                }
            },
            dismissButton = { TextButton(onClick = { deletingParent = null }) { Text("إلغاء") } }
        )
    }

    Scaffold(
        containerColor = Color.Transparent,
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showCreate = true },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.navigationBarsPadding().padding(bottom = 78.dp).testTag("tasks_add_fab")
            ) { Icon(Icons.Rounded.Add, contentDescription = "إضافة مهمة") }
        }
    ) { innerPad ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPad).padding(horizontal = tokens.spacing.screenPadding),
            contentPadding = PaddingValues(top = 6.dp, bottom = 104.dp),
            verticalArrangement = Arrangement.spacedBy(tokens.spacing.itemGap)
        ) {
            item {
                NearestEventCard(
                    badgeLabel = "أقرب مهمة قادمة",
                    eventTitle = nearestTask?.title,
                    eventDateTime = nearestTask?.dueDateIso,
                    countdownText = nearestTask?.let { if (it.dueDateIso == todayIso) "اليوم" else it.dueDateIso },
                    emptyMessage = "لا توجد مهام قادمة",
                    icon = Icons.Rounded.TaskAlt,
                    onClick = { nearestTask?.let { editingTask = it } }
                )
            }
            // View Modes + Toolbar
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    items(listOf("LIST" to "قائمة", "CARDS" to "بطاقات", "KANBAN" to "كانبان", "CALENDAR" to "تقويم")) { (k, lbl) ->
                        FilterChip(
                            selected = settings.tasksDefaultView == k,
                            onClick = { onUpdateSettings { it.copy(tasksDefaultView = k) } },
                            label = { Text(lbl) },
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                    }
                    item { AssistChip(onClick = { showStats = !showStats }, label = { Text("إحصائيات") }, modifier = Modifier.heightIn(min = 48.dp)) }
                    item { AssistChip(onClick = { showTrash = !showTrash }, label = { Text("السلة (${trashedTasks.size})") }, modifier = Modifier.heightIn(min = 48.dp)) }
                    item { IconButton(onClick = { showTasksSettings = true }) { Icon(Icons.Rounded.Settings, contentDescription = "إعدادات المهام") } }
                }
            }
            if (showStats) {
                item {
                    val done = activeTasks.count { it.isCompleted || it.status == "COMPLETED" }
                    MawaqeetCard(tintColor = tokens.goldContainer) {
                        Text("إحصائيات المهام", style = MaterialTheme.typography.titleSmall, color = tokens.onGoldContainer)
                        Text("الإجمالي: ${activeTasks.size} • المكتملة: $done • المتأخرة: ${overdueTasks.size} • السجل: ${history.size}", style = MaterialTheme.typography.bodySmall, color = tokens.onGoldContainer)
                    }
                }
            }
            if (showTrash && trashedTasks.isNotEmpty()) {
                items(trashedTasks, key = { "tr_${it.id}" }) { tr ->
                    MawaqeetCard(contentPadding = 10.dp) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(tr.title, modifier = Modifier.weight(1f))
                            TextButton(onClick = { onRestoreTask(tr) }) { Text("استعادة") }
                            TextButton(onClick = { onDeleteTaskPermanent(tr) }) { Text("حذف نهائي", color = tokens.errorColor) }
                        }
                    }
                }
            }
            // Dedicated Overdue Section
            if (overdueTasks.isNotEmpty() && !showTrash) {
                item {
                    Text("مهام متأخرة (${overdueTasks.size})", style = MaterialTheme.typography.titleSmall, color = tokens.errorColor, fontWeight = FontWeight.Bold)
                }
                items(overdueTasks, key = { "ov_${it.id}" }) { t ->
                    TaskRowCard(
                        task = t,
                        depth = 0,
                        subtaskPct = if (descendantCount(t.id) > 0) completionPercent(t.id) else null,
                        onEdit = { editingTask = t },
                        onToggleDone = { onUpsertTask(t.copy(isCompleted = !t.isCompleted, status = if (!t.isCompleted) "COMPLETED" else "NOT_STARTED")) },
                        onAddSubtask = { parentForNewSubtask = t },
                        onDelete = { if (directChildCount(t.id) > 0) deletingParent = t else onDeleteParentTask(t, "INDEPENDENT", true) }
                    )
                }
            }
            // Kanban / List / Cards / Calendar views
            when (settings.tasksDefaultView) {
                "KANBAN" -> {
                    item {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(taskStatuses) { (stKey, stLabel, _) ->
                                val colTasks = activeTasks.filter { it.status == stKey }
                                MawaqeetCard(modifier = Modifier.width(240.dp), contentPadding = 10.dp) {
                                    Text("$stLabel (${colTasks.size})", style = MaterialTheme.typography.titleSmall, color = tokens.goldText)
                                    Spacer(Modifier.height(6.dp))
                                    colTasks.forEach { t ->
                                        Text(t.title, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 4.dp))
                                    }
                                }
                            }
                        }
                    }
                }
                "CALENDAR" -> {
                    val grouped = activeTasks.groupBy { it.dueDateIso ?: "بدون تاريخ" }.toSortedMap()
                    grouped.forEach { (dateIso, list) ->
                        item { Text(dateIso, style = MaterialTheme.typography.titleSmall, color = tokens.goldText) }
                        items(list, key = { "cal_${it.id}" }) { t ->
                            TaskRowCard(t, 0, if (descendantCount(t.id) > 0) completionPercent(t.id) else null, { editingTask = t },
                                { onUpsertTask(t.copy(isCompleted = !t.isCompleted, status = if (!t.isCompleted) "COMPLETED" else "NOT_STARTED")) },
                                { parentForNewSubtask = t },
                                { if (directChildCount(t.id) > 0) deletingParent = t else onDeleteParentTask(t, "INDEPENDENT", true) }
                            )
                        }
                    }
                }
                else -> {
                    if (flattened.isEmpty()) {
                        item { MawaqeetEmptyState(Icons.Rounded.TaskAlt, "لا توجد مهام", "أضف مهمة رئيسية أو فرعية متداخلة بأي عمق (بدون مرفقات).") }
                    } else {
                        items(flattened, key = { "tree_${it.task.id}" }) { node ->
                            val t = node.task
                            TaskRowCard(
                                task = t,
                                depth = node.depth,
                                subtaskPct = if (descendantCount(t.id) > 0) completionPercent(t.id) else null,
                                onEdit = { editingTask = t },
                                onToggleDone = { onUpsertTask(t.copy(isCompleted = !t.isCompleted, status = if (!t.isCompleted) "COMPLETED" else "NOT_STARTED")) },
                                onAddSubtask = { parentForNewSubtask = t },
                                onDelete = { if (directChildCount(t.id) > 0) deletingParent = t else onDeleteParentTask(t, "INDEPENDENT", true) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TaskRowCard(
    task: TaskEntity,
    depth: Int,
    subtaskPct: Int?,
    onEdit: () -> Unit,
    onToggleDone: () -> Unit,
    onAddSubtask: () -> Unit,
    onDelete: () -> Unit
) {
    val tokens = LocalMawaqeetTokens.current
    val stMeta = taskStatuses.firstOrNull { it.first == task.status } ?: taskStatuses.first()
    val priLabel = taskPriorities.firstOrNull { it.first == task.priority }?.second ?: "متوسطة"
    val statusColor = when (task.status) {
        "COMPLETED" -> tokens.successColor
        "CANCELLED" -> tokens.errorColor
        "POSTPONED" -> tokens.warningColor
        "IN_PROGRESS" -> tokens.infoColor
        else -> tokens.secondaryText
    }
    val visualIndent = (minOf(depth, 6) * 16).dp
    val depthLabel = if (depth >= 2) "م${depth + 1} • " else ""
    MawaqeetCard(
        onClick = onEdit,
        contentPadding = 10.dp,
        modifier = Modifier.fillMaxWidth().padding(start = visualIndent)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onToggleDone) {
                Icon(stMeta.third, contentDescription = stMeta.second, tint = statusColor)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    task.title,
                    style = MaterialTheme.typography.titleSmall,
                    textDecoration = if (task.isCompleted) TextDecoration.LineThrough else TextDecoration.None,
                    color = if (task.isCompleted) tokens.secondaryText else tokens.primaryText
                )
                Text(
                    "${depthLabel}${stMeta.second} • أولوية: $priLabel" + (task.dueDateIso?.let { " • $it" } ?: "") + (subtaskPct?.let { " • إنجاز الفرعيات: $it%" } ?: ""),
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.secondaryText
                )
            }
            IconButton(onClick = onAddSubtask) { Icon(Icons.Rounded.SubdirectoryArrowLeft, contentDescription = "إضافة مهمة فرعية", tint = tokens.goldText) }
            IconButton(onClick = onDelete) { Icon(Icons.Rounded.DeleteOutline, contentDescription = "حذف المهمة", tint = tokens.errorColor) }
        }
    }
}

@Composable
private fun TaskEditorDialog(
    existing: TaskEntity?,
    parentTask: TaskEntity?,
    allActiveTasks: List<TaskEntity>,
    defaultDateIso: String,
    folders: List<TaskFolderEntity>,
    projects: List<TaskProjectEntity>,
    customSounds: List<CustomSoundEntity>,
    onAddCustomSound: (CustomSoundEntity) -> Unit,
    onRemoveCustomSound: (CustomSoundEntity) -> Unit,
    onDismiss: () -> Unit,
    onSave: (TaskEntity) -> Unit
) {
    var title by remember { mutableStateOf(existing?.title ?: "") }
    var notes by remember { mutableStateOf(existing?.notes ?: "") }
    var dueDate by remember { mutableStateOf(existing?.dueDateIso ?: defaultDateIso) }
    var priority by remember { mutableStateOf(existing?.priority ?: "MEDIUM") }
    var status by remember { mutableStateOf(existing?.status ?: "NOT_STARTED") }
    var selectedParentId by remember { mutableStateOf(parentTask?.id ?: existing?.parentTaskId) }
    var reminderEnabled by remember { mutableStateOf(existing?.reminderEnabled ?: false) }
    var soundKey by remember { mutableStateOf(existing?.alertSoundKey ?: "DEFAULT") }
    var soundUri by remember { mutableStateOf(existing?.alertSoundUri) }
    var recRule by remember {
        mutableStateOf(
            RecurrenceRule(
                type = existing?.recurrenceType ?: "NONE",
                interval = existing?.recurrenceInterval ?: 1,
                unit = existing?.recurrenceUnit ?: "DAY",
                weekdaysCsv = existing?.recurrenceWeekdaysCsv ?: "",
                startDateIso = existing?.recurrenceStartDateIso ?: dueDate.ifBlank { defaultDateIso },
                endDateIso = existing?.recurrenceEndDateIso
            )
        )
    }

    val validParents = remember(allActiveTasks, existing?.id) {
        val currentId = existing?.id ?: 0L
        allActiveTasks.filter { candidate ->
            if (currentId == 0L) true
            else candidate.id != currentId && !MawaqeetExtendedRepository.wouldCreateTaskCycle(allActiveTasks, currentId, candidate.id)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (parentTask != null) "مهمة فرعية تحت: ${parentTask.title}" else if (existing == null) "مهمة جديدة" else "تعديل المهمة") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("عنوان المهمة") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("ملاحظات (اختياري)") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = dueDate, onValueChange = { dueDate = it }, label = { Text("تاريخ الاستحقاق (yyyy-MM-dd)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Text("المهمة الأب (تداخل غير محدود)", style = MaterialTheme.typography.labelMedium)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item {
                        FilterChip(
                            selected = selectedParentId == null,
                            onClick = { selectedParentId = null },
                            label = { Text("رئيسية") },
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                    }
                    items(validParents, key = { it.id }) { cand ->
                        FilterChip(
                            selected = selectedParentId == cand.id,
                            onClick = { selectedParentId = cand.id },
                            label = { Text(cand.title, maxLines = 1) },
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                    }
                }
                Text("الأولوية", style = MaterialTheme.typography.labelMedium)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(taskPriorities) { (k, lbl) ->
                        FilterChip(selected = priority == k, onClick = { priority = k }, label = { Text(lbl) }, modifier = Modifier.heightIn(min = 48.dp))
                    }
                }
                Text("الحالة", style = MaterialTheme.typography.labelMedium)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(taskStatuses) { (k, lbl, _) ->
                        FilterChip(selected = status == k, onClick = { status = k }, label = { Text(lbl) }, modifier = Modifier.heightIn(min = 48.dp))
                    }
                }
                RecurrenceConfigSection(
                    rule = recRule,
                    defaultStartDateIso = dueDate.ifBlank { defaultDateIso },
                    onRuleChange = { recRule = it }
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("تفعيل تنبيه المهمة", style = MaterialTheme.typography.labelLarge)
                    Switch(checked = reminderEnabled, onCheckedChange = { reminderEnabled = it })
                }
                if (reminderEnabled) {
                    SoundPickerField(
                        label = "نغمة تنبيه المهمة",
                        selectedSoundKey = soundKey,
                        selectedSoundUri = soundUri,
                        isAdhan = false,
                        customSounds = customSounds,
                        onSelect = { k, u -> soundKey = k; soundUri = u },
                        onAddCustomSound = onAddCustomSound,
                        onRemoveCustomSound = onRemoveCustomSound,
                        testTag = "task_sound_picker"
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val done = status == "COMPLETED"
                    onSave(
                        (existing ?: TaskEntity(title = title.trim(), parentTaskId = selectedParentId)).copy(
                            title = title.trim(),
                            notes = notes.trim(),
                            parentTaskId = selectedParentId,
                            dueDateIso = dueDate.ifBlank { null },
                            priority = priority,
                            status = status,
                            recurrenceType = recRule.type,
                            recurrenceInterval = recRule.interval.coerceAtLeast(1),
                            recurrenceUnit = recRule.unit,
                            recurrenceWeekdaysCsv = recRule.weekdaysCsv,
                            recurrenceStartDateIso = if (recRule.isRecurring) recRule.startDateIso ?: dueDate.ifBlank { defaultDateIso } else null,
                            recurrenceEndDateIso = if (recRule.isRecurring) recRule.endDateIso else null,
                            reminderEnabled = reminderEnabled,
                            alertSoundKey = soundKey,
                            alertSoundUri = soundUri,
                            isCompleted = done,
                            completedAtMillis = if (done) System.currentTimeMillis() else null
                        )
                    )
                },
                enabled = title.isNotBlank()
            ) { Text("حفظ") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } }
    )
}

data class FlattenedTaskNode(
    val task: TaskEntity,
    val depth: Int
)

/**
 * Pure O(N) recursive tree traversal utilities for unlimited-depth tasks.
 * Protects against orphaned parents and pre-existing cycles.
 */
object TaskTreeHelper {
    fun flattenTaskTree(activeTasks: List<TaskEntity>, statusFilter: String = "ALL"): List<FlattenedTaskNode> {
        val byId = activeTasks.associateBy { it.id }
        val childrenByParent = activeTasks.groupBy { it.parentTaskId }
        val result = mutableListOf<FlattenedTaskNode>()
        val visited = mutableSetOf<Long>()

        fun dfs(node: TaskEntity, depth: Int) {
            if (!visited.add(node.id)) return
            if (statusFilter == "ALL" || node.status == statusFilter) {
                result.add(FlattenedTaskNode(node, depth))
            }
            childrenByParent[node.id].orEmpty()
                .sortedWith(compareBy({ it.sortOrder }, { it.id }))
                .forEach { child -> dfs(child, depth + 1) }
        }

        // True roots + orphaned nodes whose parent no longer exists in active list
        val roots = activeTasks
            .filter { it.parentTaskId == null || it.parentTaskId !in byId }
            .sortedWith(compareBy({ it.sortOrder }, { it.id }))
        roots.forEach { dfs(it, 0) }

        // Recover any disconnected cycle nodes gracefully
        activeTasks.forEach { if (it.id !in visited) dfs(it, 0) }
        return result
    }

    fun countDescendants(parentId: Long, childrenByParent: Map<Long?, List<TaskEntity>>): Int {
        val visited = mutableSetOf(parentId)
        var count = 0
        val stack = ArrayDeque<Long>()
        stack.addLast(parentId)
        while (stack.isNotEmpty()) {
            val cur = stack.removeLast()
            for (child in childrenByParent[cur].orEmpty()) {
                if (visited.add(child.id)) {
                    count++
                    stack.addLast(child.id)
                }
            }
        }
        return count
    }

    fun descendantCompletionPercent(parentId: Long, childrenByParent: Map<Long?, List<TaskEntity>>): Int {
        val visited = mutableSetOf(parentId)
        var total = 0
        var done = 0
        val stack = ArrayDeque<Long>()
        stack.addLast(parentId)
        while (stack.isNotEmpty()) {
            val cur = stack.removeLast()
            for (child in childrenByParent[cur].orEmpty()) {
                if (visited.add(child.id)) {
                    total++
                    if (child.isCompleted || child.status == "COMPLETED") done++
                    stack.addLast(child.id)
                }
            }
        }
        return if (total == 0) 0 else (done * 100) / total
    }
}
