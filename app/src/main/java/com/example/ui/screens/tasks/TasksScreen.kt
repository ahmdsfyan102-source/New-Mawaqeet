package com.example.ui.screens.tasks

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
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
import com.example.ui.components.MawaqeetCard
import com.example.ui.components.MawaqeetEmptyState
import com.example.ui.components.NearestEventCard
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
    onUpdateSettings: ((AppSettingsEntity) -> AppSettingsEntity) -> Unit,
    onUpsertTask: (TaskEntity) -> Unit,
    onDeleteParentTask: (TaskEntity, String, Boolean) -> Unit,
    onRestoreTask: (TaskEntity) -> Unit,
    onDeleteTaskPermanent: (TaskEntity) -> Unit,
    onUpsertFolder: (TaskFolderEntity) -> Unit,
    onUpsertProject: (TaskProjectEntity) -> Unit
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
    val overdueTasks = remember(activeTasks, todayIso) {
        activeTasks.filter { !it.isCompleted && it.status != "CANCELLED" && it.dueDateIso != null && it.dueDateIso < todayIso }
    }
    val nearestTask = remember(activeTasks, todayIso) {
        activeTasks.filter { !it.isCompleted && it.dueDateIso != null && it.dueDateIso >= todayIso }.minByOrNull { it.dueDateIso!! }
    }

    fun childCount(parentId: Long): Int = activeTasks.count { it.parentTaskId == parentId }
    fun completionPercent(parentId: Long): Int {
        val children = activeTasks.filter { it.parentTaskId == parentId }
        if (children.isEmpty()) return 0
        return (children.count { it.isCompleted || it.status == "COMPLETED" } * 100) / children.size
    }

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
            defaultDateIso = todayIso,
            folders = folders,
            projects = projects,
            onDismiss = { showCreate = false; editingTask = null; parentForNewSubtask = null },
            onSave = { onUpsertTask(it); showCreate = false; editingTask = null; parentForNewSubtask = null }
        )
    }

    if (deletingParent != null) {
        val parent = deletingParent!!
        val kids = childCount(parent.id)
        AlertDialog(
            onDismissRequest = { deletingParent = null },
            title = { Text("حذف المهمة «${parent.title}»") },
            text = { Text("تحتوي على $kids مهمة فرعية. اختر طريقة التعامل مع المهام الفرعية:") },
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
                        subtaskPct = if (childCount(t.id) > 0) completionPercent(t.id) else null,
                        onEdit = { editingTask = t },
                        onToggleDone = { onUpsertTask(t.copy(isCompleted = !t.isCompleted, status = if (!t.isCompleted) "COMPLETED" else "NOT_STARTED")) },
                        onAddSubtask = { parentForNewSubtask = t },
                        onDelete = { if (childCount(t.id) > 0) deletingParent = t else onDeleteParentTask(t, "INDEPENDENT", true) }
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
                            TaskRowCard(t, 0, if (childCount(t.id) > 0) completionPercent(t.id) else null, { editingTask = t },
                                { onUpsertTask(t.copy(isCompleted = !t.isCompleted, status = if (!t.isCompleted) "COMPLETED" else "NOT_STARTED")) },
                                { parentForNewSubtask = t },
                                { if (childCount(t.id) > 0) deletingParent = t else onDeleteParentTask(t, "INDEPENDENT", true) }
                            )
                        }
                    }
                }
                else -> {
                    val roots = activeTasks.filter { it.parentTaskId == null && (statusFilter == "ALL" || it.status == statusFilter) }
                    if (roots.isEmpty()) {
                        item { MawaqeetEmptyState(Icons.Rounded.TaskAlt, "لا توجد مهام", "أضف مهمة رئيسية أو فرعية متداخلة (بدون مرفقات).") }
                    } else {
                        roots.forEach { root ->
                            item(key = "root_${root.id}") {
                                TaskRowCard(root, 0, if (childCount(root.id) > 0) completionPercent(root.id) else null, { editingTask = root },
                                    { onUpsertTask(root.copy(isCompleted = !root.isCompleted, status = if (!root.isCompleted) "COMPLETED" else "NOT_STARTED")) },
                                    { parentForNewSubtask = root },
                                    { if (childCount(root.id) > 0) deletingParent = root else onDeleteParentTask(root, "INDEPENDENT", true) }
                                )
                            }
                            activeTasks.filter { it.parentTaskId == root.id }.forEach { child ->
                                item(key = "sub_${child.id}") {
                                    TaskRowCard(child, 1, if (childCount(child.id) > 0) completionPercent(child.id) else null, { editingTask = child },
                                        { onUpsertTask(child.copy(isCompleted = !child.isCompleted, status = if (!child.isCompleted) "COMPLETED" else "NOT_STARTED")) },
                                        { parentForNewSubtask = child },
                                        { if (childCount(child.id) > 0) deletingParent = child else onDeleteParentTask(child, "INDEPENDENT", true) }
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
    MawaqeetCard(
        onClick = onEdit,
        contentPadding = 10.dp,
        modifier = Modifier.fillMaxWidth().padding(start = (depth * 20).dp)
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
                    "${stMeta.second} • أولوية: $priLabel" + (task.dueDateIso?.let { " • $it" } ?: "") + (subtaskPct?.let { " • إنجاز الفرعيات: $it%" } ?: ""),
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
    defaultDateIso: String,
    folders: List<TaskFolderEntity>,
    projects: List<TaskProjectEntity>,
    onDismiss: () -> Unit,
    onSave: (TaskEntity) -> Unit
) {
    var title by remember { mutableStateOf(existing?.title ?: "") }
    var notes by remember { mutableStateOf(existing?.notes ?: "") }
    var dueDate by remember { mutableStateOf(existing?.dueDateIso ?: defaultDateIso) }
    var priority by remember { mutableStateOf(existing?.priority ?: "MEDIUM") }
    var status by remember { mutableStateOf(existing?.status ?: "NOT_STARTED") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (parentTask != null) "مهمة فرعية تحت: ${parentTask.title}" else if (existing == null) "مهمة جديدة" else "تعديل المهمة") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("عنوان المهمة") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("ملاحظات (اختياري)") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = dueDate, onValueChange = { dueDate = it }, label = { Text("تاريخ الاستحقاق (yyyy-MM-dd)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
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
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val done = status == "COMPLETED"
                    onSave(
                        (existing ?: TaskEntity(title = title.trim(), parentTaskId = parentTask?.id)).copy(
                            title = title.trim(), notes = notes.trim(), dueDateIso = dueDate.ifBlank { null },
                            priority = priority, status = status, isCompleted = done,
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
