package com.example.ui.screens.notes

import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.example.data.local.*
import com.example.domain.format.FormatUtils
import com.example.platform.LocalCrypto
import com.example.platform.LocalMediaStorage
import com.example.platform.PdfExporter
import com.example.ui.components.MawaqeetCard
import com.example.ui.components.MawaqeetEmptyState
import com.example.ui.components.MawaqeetSearchField
import com.example.ui.components.mawaqeetBottomClearance
import com.example.ui.theme.LocalMawaqeetTokens

/**
 * Full offline Google Keep-style Notes workspace inside MAWAQEET:
 * - Quick create bar (note / checklist), Grid/List toggle, Pinned vs Others sections
 * - Scoped search, folders, labels, colors, archive, 30-day Trash (restore/permanent delete)
 * - Optional note reminders with independent local sounds
 * - Real AES-256-GCM + PBKDF2 lock/unlock via [NoteSecurity] protecting full payload in DB
 */
@Composable
fun NotesScreen(
    settings: AppSettingsEntity,
    notes: List<NoteEntity>,
    folders: List<NoteFolderEntity>,
    folderRefs: List<NoteFolderCrossRef>,
    labels: List<NoteLabelEntity>,
    labelRefs: List<NoteLabelCrossRef>,
    attachments: List<NoteAttachmentEntity>,
    customSounds: List<CustomSoundEntity> = emptyList(),
    onUpdateSettings: ((AppSettingsEntity) -> AppSettingsEntity) -> Unit,
    onUpsertNote: (NoteEntity) -> Unit,
    onDeleteNotePermanent: (NoteEntity) -> Unit,
    onTrashNotes: (List<Long>) -> Unit,
    onRestoreNotes: (List<Long>) -> Unit,
    onUpsertFolder: (NoteFolderEntity) -> Unit,
    onDeleteFolder: (NoteFolderEntity, Boolean) -> Unit,
    onToggleNoteFolder: (Long, Long, Boolean) -> Unit,
    onUpsertLabel: (NoteLabelEntity) -> Unit,
    onDeleteLabel: (NoteLabelEntity) -> Unit,
    onToggleNoteLabel: (Long, Long, Boolean) -> Unit,
    onUpsertAttachment: (NoteAttachmentEntity) -> Unit,
    onDeleteAttachment: (NoteAttachmentEntity) -> Unit,
    onAddCustomSound: (CustomSoundEntity) -> Unit = {},
    onRemoveCustomSound: (CustomSoundEntity) -> Unit = {},
    onRenameCustomSound: ((CustomSoundEntity, String) -> Unit)? = null,
    onCheckSoundUsages: (suspend (String) -> List<String>)? = null
) {
    val context = LocalContext.current
    val tokens = LocalMawaqeetTokens.current

    var sectionFilter by remember { mutableStateOf("ACTIVE") } // ACTIVE | ARCHIVED | TRASH
    var selectedFolderId by remember { mutableStateOf<Long?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    var searchScope by remember { mutableStateOf("ALL") } // ALL | CONTENT | FOLDERS | LABELS
    var multiSelectIds by remember { mutableStateOf(setOf<Long>()) }
    var editingNote by remember { mutableStateOf<NoteEntity?>(null) }
    var sessionUnlockSecret by remember { mutableStateOf<String?>(null) }
    var isCreating by remember { mutableStateOf(false) }
    var createAsChecklist by remember { mutableStateOf(false) }
    var unlockPromptNote by remember { mutableStateOf<NoteEntity?>(null) }
    var unlockPassword by remember { mutableStateOf("") }
    var unlockError by remember { mutableStateOf<String?>(null) }
    var showFolderManager by remember { mutableStateOf(false) }
    var deletingFolder by remember { mutableStateOf<NoteFolderEntity?>(null) }
    var storageWarnShown by remember { mutableStateOf(false) }

    val folderNamesByNote = remember(folderRefs, folders) {
        val fMap = folders.associateBy { it.id }
        folderRefs.groupBy({ it.noteId }, { fMap[it.folderId]?.name.orEmpty() })
    }
    val labelNamesByNote = remember(labelRefs, labels) {
        val lMap = labels.associateBy { it.id }
        labelRefs.groupBy({ it.noteId }, { lMap[it.labelId]?.name.orEmpty() })
    }

    val displayedNotes = remember(notes, sectionFilter, selectedFolderId, searchQuery, searchScope, settings.notesSortMode, folderRefs, labelRefs) {
        val q = searchQuery.trim()
        notes.filter { n ->
            val inSec = when (sectionFilter) {
                "TRASH" -> n.trashDeletedAtMillis != null
                "ARCHIVED" -> n.trashDeletedAtMillis == null && n.isArchived
                else -> n.trashDeletedAtMillis == null && !n.isArchived
            }
            if (!inSec) return@filter false
            if (selectedFolderId != null && folderRefs.none { it.noteId == n.id && it.folderId == selectedFolderId }) return@filter false
            if (n.isLocked && n.lockVisibilityMode == "HIDDEN" && q.isBlank()) return@filter false
            if (q.isBlank()) return@filter true
            val matchContent = (!n.isLocked || n.lockVisibilityMode == "TITLE_ONLY") && n.title.contains(q, true) ||
                (!n.isLocked && (n.content.contains(q, true) || n.checklistJson.contains(q, true)))
            val matchFolder = folderNamesByNote[n.id].orEmpty().any { it.contains(q, true) }
            val matchLabel = labelNamesByNote[n.id].orEmpty().any { it.contains(q, true) }
            when (searchScope) {
                "CONTENT" -> matchContent
                "FOLDERS" -> matchFolder
                "LABELS" -> matchLabel
                else -> matchContent || matchFolder || matchLabel
            }
        }.let { list ->
            when (settings.notesSortMode) {
                "CREATED" -> list.sortedByDescending { it.createdAtMillis }
                "MANUAL" -> list.sortedBy { it.sortOrder }
                else -> list.sortedByDescending { it.updatedAtMillis }
            }
        }
    }

    val pinnedNotes = remember(displayedNotes) { displayedNotes.filter { it.isPinned } }
    val otherNotes = remember(displayedNotes) { displayedNotes.filterNot { it.isPinned } }

    if (unlockPromptNote != null) {
        val locked = unlockPromptNote!!
        val isPinMethod = locked.lockMethod == "BIOMETRIC_PIN"
        AlertDialog(
            onDismissRequest = { unlockPromptNote = null; unlockPassword = ""; unlockError = null },
            title = { Text(if (isPinMethod) "ملاحظة مقفلة برمز التطبيق" else "ملاحظة محمية بكلمة مرور") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = unlockPassword,
                        onValueChange = { unlockPassword = it; unlockError = null },
                        label = { Text(if (isPinMethod) "أدخل رمز قفل التطبيق (PIN)" else "أدخل كلمة المرور") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("note_unlock_input")
                    )
                    if (unlockError != null) Text(unlockError!!, color = tokens.errorColor, style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val unlocked = NoteSecurity.unlockNote(locked, unlockPassword)
                        if (unlocked != null) {
                            sessionUnlockSecret = unlockPassword
                            editingNote = unlocked
                            unlockPromptNote = null; unlockPassword = ""; unlockError = null
                        } else {
                            unlockError = "كلمة المرور / الرمز غير صحيح"
                        }
                    },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("note_unlock_confirm_btn")
                ) { Text("فتح") }
            },
            dismissButton = {
                TextButton(
                    onClick = { unlockPromptNote = null; unlockPassword = ""; unlockError = null },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text("إلغاء") }
            }
        )
    }

    if (showFolderManager) {
        var fName by remember { mutableStateOf("") }
        var lName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showFolderManager = false },
            title = { Text("المجلدات والوسوم") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(value = fName, onValueChange = { fName = it }, label = { Text("مجلد جديد") }, singleLine = true, modifier = Modifier.weight(1f))
                        Button(onClick = { onUpsertFolder(NoteFolderEntity(name = fName.trim())); fName = "" }, enabled = fName.isNotBlank()) { Text("إضافة") }
                    }
                    folders.forEach { f ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(f.name, modifier = Modifier.weight(1f))
                            IconButton(onClick = { deletingFolder = f }) { Icon(Icons.Rounded.DeleteOutline, contentDescription = "حذف المجلد", tint = tokens.errorColor) }
                        }
                    }
                    HorizontalDivider()
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(value = lName, onValueChange = { lName = it }, label = { Text("وسم جديد") }, singleLine = true, modifier = Modifier.weight(1f))
                        Button(onClick = { onUpsertLabel(NoteLabelEntity(name = lName.trim())); lName = "" }, enabled = lName.isNotBlank()) { Text("إضافة") }
                    }
                    labels.forEach { l ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("#${l.name}", modifier = Modifier.weight(1f))
                            IconButton(onClick = { onDeleteLabel(l) }) { Icon(Icons.Rounded.Close, contentDescription = "حذف الوسم") }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showFolderManager = false }) { Text("إغلاق") } }
        )
    }

    if (deletingFolder != null) {
        val f = deletingFolder!!
        AlertDialog(
            onDismissRequest = { deletingFolder = null },
            title = { Text("حذف المجلد «${f.name}»") },
            text = { Text("اختر مصير الملاحظات الموجودة داخل هذا المجلد:") },
            confirmButton = {
                Button(onClick = { onDeleteFolder(f, true); deletingFolder = null }, colors = ButtonDefaults.buttonColors(containerColor = tokens.errorColor)) {
                    Text("حذف ونقل للسلة")
                }
            },
            dismissButton = { OutlinedButton(onClick = { onDeleteFolder(f, false); deletingFolder = null }) { Text("حذف المجلد فقط") } }
        )
    }

    if (isCreating || editingNote != null) {
        val startNote = editingNote ?: if (createAsChecklist) NoteEntity(title = "", content = "", noteType = "CHECKLIST") else null
        NoteRichEditorScreen(
            existing = startNote,
            initialSessionSecret = sessionUnlockSecret,
            settings = settings,
            attachments = editingNote?.let { n -> attachments.filter { it.noteId == n.id } }.orEmpty(),
            folders = folders,
            labels = labels,
            selectedFolderIds = editingNote?.let { n -> folderRefs.filter { it.noteId == n.id }.map { it.folderId }.toSet() }.orEmpty(),
            selectedLabelIds = editingNote?.let { n -> labelRefs.filter { it.noteId == n.id }.map { it.labelId }.toSet() }.orEmpty(),
            customSounds = customSounds,
            storageWarnAlreadyShown = storageWarnShown,
            onMarkStorageWarnShown = { storageWarnShown = true },
            onSave = { saved, closeEditor ->
                onUpsertNote(saved)
                if (closeEditor) {
                    isCreating = false; createAsChecklist = false; editingNote = null; sessionUnlockSecret = null
                }
            },
            onCancel = { isCreating = false; createAsChecklist = false; editingNote = null; sessionUnlockSecret = null },
            onToggleFolder = { fId, add -> editingNote?.id?.takeIf { it > 0 }?.let { onToggleNoteFolder(it, fId, add) } },
            onToggleLabel = { lId, add -> editingNote?.id?.takeIf { it > 0 }?.let { onToggleNoteLabel(it, lId, add) } },
            onUpsertAttachment = onUpsertAttachment,
            onDeleteAttachment = { att -> LocalMediaStorage.deleteLocalFile(att.localPath); onDeleteAttachment(att) },
            onAddCustomSound = onAddCustomSound,
            onRemoveCustomSound = onRemoveCustomSound,
            onRenameCustomSound = onRenameCustomSound,
            onCheckSoundUsages = onCheckSoundUsages,
            onShareText = { title, body ->
                val share = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, title)
                    putExtra(Intent.EXTRA_TEXT, "$title\n\n$body")
                }
                context.startActivity(Intent.createChooser(share, "مشاركة نص الملاحظة"))
            },
            onExportPdf = { title, body ->
                val file = PdfExporter.exportArabicTextPdf(context, title.ifBlank { "ملاحظة" }, body.split('\n'), "note_${System.currentTimeMillis()}.pdf")
                if (file != null) {
                    runCatching {
                        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = "application/pdf"; putExtra(Intent.EXTRA_STREAM, uri); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        context.startActivity(Intent.createChooser(intent, "تصدير PDF"))
                    }
                }
            }
        )
        return
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize().padding(horizontal = tokens.spacing.screenPadding)) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                MawaqeetSearchField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = "ابحث في الملاحظات...",
                    modifier = Modifier.weight(1f)
                )
                Surface(
                    shape = RoundedCornerShape(tokens.corners.medium),
                    color = tokens.cardSurfaceColor,
                    border = androidx.compose.foundation.BorderStroke(1.dp, tokens.cardBorderColor)
                ) {
                    Row {
                        IconButton(onClick = { onUpdateSettings { it.copy(notesViewMode = if (it.notesViewMode == "GRID") "LIST" else "GRID") } }) {
                            Icon(if (settings.notesViewMode == "GRID") Icons.Rounded.ViewList else Icons.Rounded.GridView, contentDescription = "تبديل العرض", tint = tokens.goldText)
                        }
                        IconButton(onClick = { showFolderManager = true }) {
                            Icon(Icons.Rounded.FolderOpen, contentDescription = "المجلدات والوسوم", tint = tokens.goldText)
                        }
                    }
                }
            }
            Spacer(Modifier.height(6.dp))

            // Google Keep Quick Create Bar
            if (sectionFilter == "ACTIVE") {
                MawaqeetCard(contentPadding = 6.dp, modifier = Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            "تدوين ملاحظة سريعة...",
                            style = MaterialTheme.typography.bodyMedium,
                            color = tokens.secondaryText,
                            modifier = Modifier.weight(1f).clickable { createAsChecklist = false; isCreating = true }.padding(horizontal = 8.dp, vertical = 10.dp)
                        )
                        IconButton(onClick = { createAsChecklist = true; isCreating = true }, modifier = Modifier.testTag("notes_quick_checklist_btn")) {
                            Icon(Icons.Rounded.CheckBox, contentDescription = "قائمة مهام جديدة", tint = tokens.goldText)
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
            }

            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(listOf("ACTIVE" to "نشطة", "ARCHIVED" to "الأرشيف", "TRASH" to "السلة")) { (k, lbl) ->
                    FilterChip(selected = sectionFilter == k, onClick = { sectionFilter = k; multiSelectIds = emptySet() }, label = { Text(lbl) }, modifier = Modifier.heightIn(min = 48.dp))
                }
                items(listOf("ALL" to "الكل", "CONTENT" to "المحتوى", "FOLDERS" to "المجلدات", "LABELS" to "الوسوم")) { (k, lbl) ->
                    FilterChip(selected = searchScope == k, onClick = { searchScope = k }, label = { Text(lbl) }, modifier = Modifier.heightIn(min = 48.dp))
                }
            }

            if (multiSelectIds.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    if (sectionFilter == "TRASH") {
                        Button(onClick = { onRestoreNotes(multiSelectIds.toList()); multiSelectIds = emptySet() }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text("استعادة (${multiSelectIds.size})") }
                        Button(
                            onClick = {
                                multiSelectIds.forEach { id -> notes.firstOrNull { it.id == id }?.let(onDeleteNotePermanent) }
                                multiSelectIds = emptySet()
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = tokens.errorColor),
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        ) { Text("حذف نهائي") }
                    } else {
                        Button(
                            onClick = { onTrashNotes(multiSelectIds.toList()); multiSelectIds = emptySet() },
                            colors = ButtonDefaults.buttonColors(containerColor = tokens.errorColor),
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        ) { Text("نقل للسلة (${multiSelectIds.size})") }
                    }
                    OutlinedButton(onClick = { multiSelectIds = emptySet() }, modifier = Modifier.heightIn(min = 48.dp)) { Text("إلغاء") }
                }
            }
            Spacer(Modifier.height(6.dp))

            if (displayedNotes.isEmpty()) {
                MawaqeetEmptyState(
                    icon = Icons.Rounded.EditNote,
                    title = "لا توجد ملاحظات في هذا القسم",
                    subtitle = "دوّن ملاحظة نصية أو قائمة مهام ملونة مع خيار القفل المشفر أو التذكير.",
                    actionLabel = if (sectionFilter == "ACTIVE") "ملاحظة جديدة" else null,
                    onAction = if (sectionFilter == "ACTIVE") { { isCreating = true } } else null
                )
            } else if (settings.notesViewMode == "GRID") {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = mawaqeetBottomClearance(extra = 12.dp)),
                    modifier = Modifier.weight(1f)
                ) {
                    if (pinnedNotes.isNotEmpty()) {
                        item(span = { GridItemSpan(2) }) {
                            Text("المثبتة", style = MaterialTheme.typography.labelMedium, color = tokens.goldText, fontWeight = FontWeight.Bold)
                        }
                        items(pinnedNotes, key = { it.id }) { note ->
                            NoteSummaryCard(
                                note = note,
                                isDark = settings.isDarkMode,
                                timeZoneId = settings.timeZoneId,
                                selected = note.id in multiSelectIds,
                                onClick = {
                                    if (multiSelectIds.isNotEmpty()) multiSelectIds = if (note.id in multiSelectIds) multiSelectIds - note.id else multiSelectIds + note.id
                                    else if (note.isLocked) unlockPromptNote = note
                                    else editingNote = note
                                },
                                onToggleSelect = { multiSelectIds = if (note.id in multiSelectIds) multiSelectIds - note.id else multiSelectIds + note.id }
                            )
                        }
                        if (otherNotes.isNotEmpty()) {
                            item(span = { GridItemSpan(2) }) {
                                Text("الأخرى", style = MaterialTheme.typography.labelMedium, color = tokens.secondaryText, modifier = Modifier.padding(top = 6.dp))
                            }
                        }
                    }
                    items(otherNotes, key = { it.id }) { note ->
                        NoteSummaryCard(
                            note = note,
                            isDark = settings.isDarkMode,
                            timeZoneId = settings.timeZoneId,
                            selected = note.id in multiSelectIds,
                            onClick = {
                                if (multiSelectIds.isNotEmpty()) multiSelectIds = if (note.id in multiSelectIds) multiSelectIds - note.id else multiSelectIds + note.id
                                else if (note.isLocked) unlockPromptNote = note
                                else editingNote = note
                            },
                            onToggleSelect = { multiSelectIds = if (note.id in multiSelectIds) multiSelectIds - note.id else multiSelectIds + note.id }
                        )
                    }
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = mawaqeetBottomClearance(extra = 12.dp)),
                    modifier = Modifier.weight(1f)
                ) {
                    if (pinnedNotes.isNotEmpty()) {
                        item { Text("المثبتة", style = MaterialTheme.typography.labelMedium, color = tokens.goldText, fontWeight = FontWeight.Bold) }
                        items(pinnedNotes, key = { it.id }) { note ->
                            NoteSummaryCard(
                                note = note,
                                isDark = settings.isDarkMode,
                                timeZoneId = settings.timeZoneId,
                                selected = note.id in multiSelectIds,
                                onClick = {
                                    if (multiSelectIds.isNotEmpty()) multiSelectIds = if (note.id in multiSelectIds) multiSelectIds - note.id else multiSelectIds + note.id
                                    else if (note.isLocked) unlockPromptNote = note
                                    else editingNote = note
                                },
                                onToggleSelect = { multiSelectIds = if (note.id in multiSelectIds) multiSelectIds - note.id else multiSelectIds + note.id }
                            )
                        }
                        if (otherNotes.isNotEmpty()) {
                            item { Text("الأخرى", style = MaterialTheme.typography.labelMedium, color = tokens.secondaryText, modifier = Modifier.padding(top = 6.dp)) }
                        }
                    }
                    items(otherNotes, key = { it.id }) { note ->
                        NoteSummaryCard(
                            note = note,
                            isDark = settings.isDarkMode,
                            timeZoneId = settings.timeZoneId,
                            selected = note.id in multiSelectIds,
                            onClick = {
                                if (multiSelectIds.isNotEmpty()) multiSelectIds = if (note.id in multiSelectIds) multiSelectIds - note.id else multiSelectIds + note.id
                                else if (note.isLocked) unlockPromptNote = note
                                else editingNote = note
                            },
                            onToggleSelect = { multiSelectIds = if (note.id in multiSelectIds) multiSelectIds - note.id else multiSelectIds + note.id }
                        )
                    }
                }
            }
        }

        FloatingActionButton(
            onClick = { createAsChecklist = false; isCreating = true },
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 20.dp, bottom = mawaqeetBottomClearance(extra = 0.dp))
                .testTag("notes_add_fab")
        ) { Icon(Icons.Rounded.Add, contentDescription = "ملاحظة جديدة") }
    }
}

@Composable
private fun NoteSummaryCard(
    note: NoteEntity,
    isDark: Boolean,
    timeZoneId: String,
    selected: Boolean,
    onClick: () -> Unit,
    onToggleSelect: () -> Unit
) {
    val tokens = LocalMawaqeetTokens.current
    val tint = noteCardTint(note.colorKey, isDark)
    val displayTitle = when {
        note.isLocked && note.lockVisibilityMode == "ANONYMOUS" -> "ملاحظة مقفلة"
        else -> note.title.ifBlank { if (note.isLocked) "ملاحظة مقفلة" else "بدون عنوان" }
    }
    MawaqeetCard(
        onClick = onClick,
        tintColor = tint,
        borderColor = if (selected) tokens.gold else null,
        contentPadding = 12.dp
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            Text(displayTitle, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (note.isPinned) Icon(Icons.Rounded.PushPin, contentDescription = "مثبتة", tint = tokens.goldText, modifier = Modifier.size(16.dp))
                if (note.isLocked) Icon(Icons.Rounded.Lock, contentDescription = "مقفلة", tint = tokens.goldText, modifier = Modifier.size(16.dp))
                IconButton(onClick = onToggleSelect, modifier = Modifier.size(48.dp)) {
                    Icon(if (selected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked, contentDescription = "تحديد", modifier = Modifier.size(18.dp))
                }
            }
        }
        if (note.isLocked) {
            Text("محتوى مشفر محلياً", style = MaterialTheme.typography.bodySmall, color = tokens.secondaryText)
        } else if (note.noteType == "CHECKLIST") {
            val items = NoteSecurity.parseChecklist(note.checklistJson)
            items.take(3).forEach { line ->
                Text(
                    (if (line.checked) "☑ " else "☐ ") + line.text,
                    style = MaterialTheme.typography.bodySmall,
                    textDecoration = if (line.checked) TextDecoration.LineThrough else TextDecoration.None,
                    color = if (line.checked) tokens.secondaryText else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (items.size > 3) Text("+ ${items.size - 3} عناصر أخرى", style = MaterialTheme.typography.labelSmall, color = tokens.secondaryText)
        } else if (note.content.isNotBlank()) {
            Text(note.content, style = MaterialTheme.typography.bodySmall, color = tokens.secondaryText, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
        if (note.reminderEnabled && note.reminderEpochMillis != null) {
            Spacer(Modifier.height(4.dp))
            Text(
                "🔔 ${FormatUtils.formatDateShortAr(note.reminderEpochMillis, timeZoneId)}",
                style = MaterialTheme.typography.labelSmall,
                color = tokens.goldText
            )
        }
    }
}
