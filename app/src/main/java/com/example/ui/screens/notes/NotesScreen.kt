package com.example.ui.screens.notes

import android.content.Intent
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.example.data.local.*
import com.example.platform.LocalCrypto
import com.example.platform.LocalMediaStorage
import com.example.platform.PdfExporter
import com.example.ui.components.MawaqeetCard
import com.example.ui.components.MawaqeetEmptyState
import com.example.ui.components.MawaqeetSearchField
import com.example.ui.components.mawaqeetBottomClearance
import com.example.ui.theme.LocalMawaqeetTokens
import java.io.File

private const val NOTE_LOCK_REQUIRED_WARNING =
    "تنبيه مهم: لا يمكن استعادة كلمة المرور إذا نسيتها. لن تتمكن من فتح الملاحظة مجددًا دون كلمة المرور الصحيحة. تأكد من حفظها في مكان آمن."

/**
 * Full offline Notes workspace (Google Keep-inspired inside MAWAQEET identity):
 * - Scoped search (Folders / Labels / Content / All)
 * - Nested folders (multi-folder membership + 2-option delete), labels, pins, archive, 30-day Trash
 * - Grid / List toggle, manual/created/modified ordering, multi-select bulk actions, floating + FAB
 * - Rich text controls, editable table, freehand drawing pad (no OCR), local audio recording (no STT)
 * - Local images / video / documents with storage warning & individual delete
 * - Independent per-note AES-256-GCM lock (no recovery + required warning + 3 visibility modes)
 * - NO note reminders!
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
    onDeleteAttachment: (NoteAttachmentEntity) -> Unit
) {
    val context = LocalContext.current
    val tokens = LocalMawaqeetTokens.current

    var sectionFilter by remember { mutableStateOf("ACTIVE") } // ACTIVE | ARCHIVED | TRASH
    var selectedFolderId by remember { mutableStateOf<Long?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    var searchScope by remember { mutableStateOf("ALL") } // ALL | CONTENT | FOLDERS | LABELS
    var multiSelectIds by remember { mutableStateOf(setOf<Long>()) }
    var editingNote by remember { mutableStateOf<NoteEntity?>(null) }
    var isCreating by remember { mutableStateOf(false) }
    var unlockPromptNote by remember { mutableStateOf<NoteEntity?>(null) }
    var unlockPassword by remember { mutableStateOf("") }
    var unlockError by remember { mutableStateOf<String?>(null) }
    var unlockedTempNote by remember { mutableStateOf<NoteEntity?>(null) }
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
            // Locked HIDDEN notes only match by title when actively searching
            if (n.isLocked && n.lockVisibilityMode == "HIDDEN" && q.isBlank()) return@filter false
            if (q.isBlank()) return@filter true
            val matchContent = n.title.contains(q, true) || (!n.isLocked && n.content.contains(q, true))
            val matchFolder = folderNamesByNote[n.id].orEmpty().any { it.contains(q, true) }
            val matchLabel = labelNamesByNote[n.id].orEmpty().any { it.contains(q, true) }
            when (searchScope) {
                "CONTENT" -> matchContent
                "FOLDERS" -> matchFolder
                "LABELS" -> matchLabel
                else -> matchContent || matchFolder || matchLabel
            }
        }.let { list ->
            val sorted = when (settings.notesSortMode) {
                "CREATED" -> list.sortedByDescending { it.createdAtMillis }
                "MANUAL" -> list.sortedBy { it.sortOrder }
                else -> list.sortedByDescending { it.updatedAtMillis }
            }
            sorted.sortedByDescending { it.isPinned }
        }
    }

    // Unlock locked note prompt
    if (unlockPromptNote != null) {
        val locked = unlockPromptNote!!
        AlertDialog(
            onDismissRequest = { unlockPromptNote = null; unlockPassword = ""; unlockError = null },
            title = { Text("ملاحظة محمية بكلمة مرور") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = unlockPassword,
                        onValueChange = { unlockPassword = it; unlockError = null },
                        label = { Text("أدخل كلمة المرور") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (unlockError != null) Text(unlockError!!, color = tokens.errorColor, style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (LocalCrypto.verifyPassword(unlockPassword, locked.passwordSalt, locked.passwordHash)) {
                        val plain = locked.lockedCipherText?.let {
                            LocalCrypto.decryptText(it, unlockPassword, locked.passwordSalt.orEmpty())
                        } ?: locked.content
                        unlockedTempNote = locked.copy(content = plain)
                        editingNote = unlockedTempNote
                        unlockPromptNote = null; unlockPassword = ""; unlockError = null
                    } else {
                        unlockError = "كلمة المرور غير صحيحة"
                    }
                }) { Text("فتح") }
            },
            dismissButton = { TextButton(onClick = { unlockPromptNote = null; unlockPassword = ""; unlockError = null }) { Text("إلغاء") } }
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
                    Text("حذف المجلد ونقل ملاحظاته للسلة")
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { onDeleteFolder(f, false); deletingFolder = null }) { Text("حذف المجلد فقط") }
            }
        )
    }

    if (isCreating || editingNote != null) {
        NoteRichEditorScreen(
            existing = editingNote,
            attachments = editingNote?.let { n -> attachments.filter { it.noteId == n.id } }.orEmpty(),
            folders = folders,
            labels = labels,
            selectedFolderIds = editingNote?.let { n -> folderRefs.filter { it.noteId == n.id }.map { it.folderId }.toSet() }.orEmpty(),
            selectedLabelIds = editingNote?.let { n -> labelRefs.filter { it.noteId == n.id }.map { it.labelId }.toSet() }.orEmpty(),
            storageWarnAlreadyShown = storageWarnShown,
            onMarkStorageWarnShown = { storageWarnShown = true },
            onSave = { saved, closeEditor ->
                onUpsertNote(saved)
                if (closeEditor) {
                    isCreating = false; editingNote = null; unlockedTempNote = null
                }
            },
            onCancel = { isCreating = false; editingNote = null; unlockedTempNote = null },
            onToggleFolder = { fId, add -> editingNote?.id?.takeIf { it > 0 }?.let { onToggleNoteFolder(it, fId, add) } },
            onToggleLabel = { lId, add -> editingNote?.id?.takeIf { it > 0 }?.let { onToggleNoteLabel(it, lId, add) } },
            onUpsertAttachment = onUpsertAttachment,
            onDeleteAttachment = { att ->
                LocalMediaStorage.deleteLocalFile(att.localPath)
                onDeleteAttachment(att)
            },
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

    Scaffold(
        containerColor = Color.Transparent,
        floatingActionButton = {
            FloatingActionButton(
                onClick = { isCreating = true },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.navigationBarsPadding().padding(bottom = 78.dp).testTag("notes_add_fab")
            ) { Icon(Icons.Rounded.Add, contentDescription = "ملاحظة جديدة") }
        }
    ) { innerPad ->
        Column(modifier = Modifier.fillMaxSize().padding(innerPad).padding(horizontal = tokens.spacing.screenPadding)) {
            // Unified search bar + view toggle & folders button
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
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
                        IconButton(onClick = {
                            onUpdateSettings { it.copy(notesViewMode = if (it.notesViewMode == "GRID") "LIST" else "GRID") }
                        }) {
                            Icon(if (settings.notesViewMode == "GRID") Icons.Rounded.ViewList else Icons.Rounded.GridView, contentDescription = "تبديل العرض", tint = tokens.goldText)
                        }
                        IconButton(onClick = { showFolderManager = true }) {
                            Icon(Icons.Rounded.FolderOpen, contentDescription = "المجلدات والوسوم", tint = tokens.goldText)
                        }
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(listOf("ALL" to "الكل", "CONTENT" to "المحتوى", "FOLDERS" to "المجلدات", "LABELS" to "الوسوم")) { (k, lbl) ->
                    FilterChip(selected = searchScope == k, onClick = { searchScope = k }, label = { Text(lbl) }, modifier = Modifier.heightIn(min = 48.dp))
                }
                items(listOf("ACTIVE" to "نشطة", "ARCHIVED" to "الأرشيف", "TRASH" to "السلة (30 يوماً)")) { (k, lbl) ->
                    FilterChip(selected = sectionFilter == k, onClick = { sectionFilter = k; multiSelectIds = emptySet() }, label = { Text(lbl) }, modifier = Modifier.heightIn(min = 48.dp))
                }
            }
            if (multiSelectIds.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    if (sectionFilter == "TRASH") {
                        Button(onClick = { onRestoreNotes(multiSelectIds.toList()); multiSelectIds = emptySet() }, modifier = Modifier.weight(1f)) { Text("استعادة (${multiSelectIds.size})") }
                    } else {
                        Button(onClick = { onTrashNotes(multiSelectIds.toList()); multiSelectIds = emptySet() }, colors = ButtonDefaults.buttonColors(containerColor = tokens.errorColor), modifier = Modifier.weight(1f)) {
                            Text("نقل للسلة (${multiSelectIds.size})")
                        }
                    }
                    OutlinedButton(onClick = { multiSelectIds = emptySet() }) { Text("إلغاء") }
                }
            }
            Spacer(Modifier.height(6.dp))

            if (displayedNotes.isEmpty()) {
                MawaqeetEmptyState(
                    icon = Icons.Rounded.EditNote,
                    title = "لا توجد ملاحظات في هذا القسم",
                    subtitle = "أضف ملاحظة نصية أو جدولية أو رسماً حراً أو تسجيلاً صوتياً (بدون تذكيرات).",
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
                    items(displayedNotes, key = { it.id }) { note ->
                        NoteSummaryCard(
                            note = note,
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
                    items(displayedNotes, key = { it.id }) { note ->
                        NoteSummaryCard(
                            note = note,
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
    }
}

@Composable
private fun NoteSummaryCard(
    note: NoteEntity,
    selected: Boolean,
    onClick: () -> Unit,
    onToggleSelect: () -> Unit
) {
    val tokens = LocalMawaqeetTokens.current
    val displayTitle = when {
        note.isLocked && note.lockVisibilityMode == "ANONYMOUS" -> "ملاحظة مقفلة"
        else -> note.title.ifBlank { "بدون عنوان" }
    }
    MawaqeetCard(
        onClick = onClick,
        borderColor = if (selected) tokens.gold else null,
        contentPadding = 12.dp
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            Text(displayTitle, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Row {
                if (note.isPinned) Icon(Icons.Rounded.PushPin, contentDescription = "مثبتة", tint = tokens.goldText, modifier = Modifier.size(16.dp))
                if (note.isLocked) Icon(Icons.Rounded.Lock, contentDescription = "مقفلة", tint = tokens.goldText, modifier = Modifier.size(16.dp))
                IconButton(onClick = onToggleSelect, modifier = Modifier.size(48.dp)) {
                    Icon(if (selected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked, contentDescription = "تحديد", modifier = Modifier.size(18.dp))
                }
            }
        }
        if (!note.isLocked && note.content.isNotBlank()) {
            Text(note.content, style = MaterialTheme.typography.bodySmall, color = tokens.secondaryText, maxLines = 3, overflow = TextOverflow.Ellipsis)
        } else if (note.isLocked) {
            Text("محتوى مشفر محلياً", style = MaterialTheme.typography.bodySmall, color = tokens.secondaryText)
        }
    }
}

