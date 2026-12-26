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
        NoteEditorScreen(
            existing = editingNote,
            attachments = editingNote?.let { n -> attachments.filter { it.noteId == n.id } }.orEmpty(),
            folders = folders,
            labels = labels,
            selectedFolderIds = editingNote?.let { n -> folderRefs.filter { it.noteId == n.id }.map { it.folderId }.toSet() }.orEmpty(),
            selectedLabelIds = editingNote?.let { n -> labelRefs.filter { it.noteId == n.id }.map { it.labelId }.toSet() }.orEmpty(),
            storageWarnAlreadyShown = storageWarnShown,
            onMarkStorageWarnShown = { storageWarnShown = true },
            onSave = { saved ->
                onUpsertNote(saved)
                isCreating = false; editingNote = null; unlockedTempNote = null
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
            // Search + Scope
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                label = { Text("ابحث في الملاحظات") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = {
                    Row {
                        IconButton(onClick = {
                            onUpdateSettings { it.copy(notesViewMode = if (it.notesViewMode == "GRID") "LIST" else "GRID") }
                        }) {
                            Icon(if (settings.notesViewMode == "GRID") Icons.Rounded.ViewList else Icons.Rounded.GridView, contentDescription = "تبديل العرض")
                        }
                        IconButton(onClick = { showFolderManager = true }) {
                            Icon(Icons.Rounded.FolderOpen, contentDescription = "المجلدات والوسوم")
                        }
                    }
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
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
                    contentPadding = PaddingValues(bottom = 104.dp),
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
                    contentPadding = PaddingValues(bottom = 104.dp),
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

@Composable
private fun NoteEditorScreen(
    existing: NoteEntity?,
    attachments: List<NoteAttachmentEntity>,
    folders: List<NoteFolderEntity>,
    labels: List<NoteLabelEntity>,
    selectedFolderIds: Set<Long>,
    selectedLabelIds: Set<Long>,
    storageWarnAlreadyShown: Boolean,
    onMarkStorageWarnShown: () -> Unit,
    onSave: (NoteEntity) -> Unit,
    onCancel: () -> Unit,
    onToggleFolder: (Long, Boolean) -> Unit,
    onToggleLabel: (Long, Boolean) -> Unit,
    onUpsertAttachment: (NoteAttachmentEntity) -> Unit,
    onDeleteAttachment: (NoteAttachmentEntity) -> Unit,
    onShareText: (String, String) -> Unit,
    onExportPdf: (String, String) -> Unit
) {
    val context = LocalContext.current
    val tokens = LocalMawaqeetTokens.current
    var title by remember { mutableStateOf(existing?.title ?: "") }
    var content by remember { mutableStateOf(existing?.content ?: "") }
    var isPinned by remember { mutableStateOf(existing?.isPinned ?: false) }
    var isArchived by remember { mutableStateOf(existing?.isArchived ?: false) }
    var isBold by remember { mutableStateOf(false) }
    var isUnderline by remember { mutableStateOf(false) }
    var isStrike by remember { mutableStateOf(false) }
    var tableRows by remember { mutableStateOf(if (existing?.tableJson.isNullOrBlank()) listOf<List<String>>() else existing!!.tableJson.split("\n").map { it.split("|") }) }
    var showDrawingPad by remember { mutableStateOf(false) }
    var showLockDialog by remember { mutableStateOf(false) }
    var lockPassword by remember { mutableStateOf("") }
    var lockVisibility by remember { mutableStateOf(existing?.lockVisibilityMode ?: "TITLE_ONLY") }
    var pendingLockSalt by remember { mutableStateOf(existing?.passwordSalt) }
    var pendingLockHash by remember { mutableStateOf(existing?.passwordHash) }
    var isLockedState by remember { mutableStateOf(existing?.isLocked ?: false) }
    var isRecording by remember { mutableStateOf(false) }
    var recorder by remember { mutableStateOf<MediaRecorder?>(null) }
    var recordingPath by remember { mutableStateOf<String?>(null) }
    var showStorageWarn by remember { mutableStateOf(false) }
    var pendingPickKind by remember { mutableStateOf<String?>(null) }

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        val nid = existing?.id ?: 0L
        if (uri != null && nid > 0L) {
            LocalMediaStorage.copyUriToPrivateDir(context, uri, "notes", "img_${System.currentTimeMillis()}")?.let { path ->
                onUpsertAttachment(NoteAttachmentEntity(noteId = nid, attachmentType = "IMAGE", displayName = File(path).name, localPath = path, sizeBytes = File(path).length()))
            }
        }
    }
    val docPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        val nid = existing?.id ?: 0L
        if (uri != null && nid > 0L) {
            LocalMediaStorage.copyUriToPrivateDir(context, uri, "notes", "doc_${System.currentTimeMillis()}")?.let { path ->
                onUpsertAttachment(NoteAttachmentEntity(noteId = nid, attachmentType = "DOCUMENT", displayName = uri.lastPathSegment ?: File(path).name, localPath = path, sizeBytes = File(path).length()))
            }
        }
    }

    if (showStorageWarn) {
        AlertDialog(
            onDismissRequest = { showStorageWarn = false },
            title = { Text("تنبيه التخزين المحلي") },
            text = { Text("تُحفظ الصور والتسجيلات والمستندات محلياً فقط داخل مساحة التطبيق الخاصة دون رفعها إلى الإنترنت.") },
            confirmButton = {
                Button(onClick = {
                    onMarkStorageWarnShown(); showStorageWarn = false
                    if (pendingPickKind == "IMG") imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
                    else docPicker.launch(arrayOf("*/*"))
                }) { Text("متابعة") }
            },
            dismissButton = { TextButton(onClick = { showStorageWarn = false }) { Text("إلغاء") } }
        )
    }

    if (showLockDialog) {
        AlertDialog(
            onDismissRequest = { showLockDialog = false },
            title = { Text("قفل الملاحظة بكلمة مرور") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    MawaqeetCard(tintColor = tokens.goldContainer, contentPadding = 10.dp) {
                        Text(NOTE_LOCK_REQUIRED_WARNING, style = MaterialTheme.typography.bodySmall, color = tokens.onGoldContainer, fontWeight = FontWeight.Bold)
                    }
                    OutlinedTextField(
                        value = lockPassword,
                        onValueChange = { lockPassword = it },
                        label = { Text("كلمة المرور الجديدة") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text("نمط الظهور في القائمة:", style = MaterialTheme.typography.labelMedium)
                    listOf("HIDDEN" to "مخفية كلياً (تظهر عند البحث بالعنوان)", "TITLE_ONLY" to "العنوان وأيقونة قفل فقط", "ANONYMOUS" to "بطاقة مجهولة").forEach { (k, lbl) ->
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { lockVisibility = k }) {
                            RadioButton(selected = lockVisibility == k, onClick = null)
                            Text(lbl, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val salt = LocalCrypto.generateSaltBase64()
                        pendingLockSalt = salt
                        pendingLockHash = LocalCrypto.hashPassword(lockPassword, salt)
                        isLockedState = true
                        showLockDialog = false
                    },
                    enabled = lockPassword.length >= 4
                ) { Text("تفعيل القفل") }
            },
            dismissButton = { TextButton(onClick = { showLockDialog = false }) { Text("إلغاء") } }
        )
    }

    if (showDrawingPad) {
        var drawPath by remember { mutableStateOf(Path()) }
        var version by remember { mutableIntStateOf(0) }
        AlertDialog(
            onDismissRequest = { showDrawingPad = false },
            title = { Text("لوحة الرسم الحر") },
            text = {
                Column {
                    Box(modifier = Modifier.fillMaxWidth().height(220.dp).clip(RoundedCornerShape(12.dp)).background(Color.White).border(1.dp, tokens.cardBorderColor, RoundedCornerShape(12.dp))
                        .pointerInput(Unit) {
                            detectDragGestures(
                                onDragStart = { offset -> drawPath.moveTo(offset.x, offset.y); version++ },
                                onDrag = { change, _ -> drawPath.lineTo(change.position.x, change.position.y); version++ }
                            )
                        }) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            version.let { drawPath(drawPath, color = Color(0xFF3C1810), style = Stroke(width = 6f)) }
                        }
                    }
                    TextButton(onClick = { drawPath = Path(); version++ }) { Text("مسح اللوحة") }
                }
            },
            confirmButton = { Button(onClick = { showDrawingPad = false }) { Text("تم") } }
        )
    }

    Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = tokens.spacing.screenPadding).padding(bottom = 110.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onCancel) { Text("إلغاء") }
            Row {
                IconButton(onClick = { isPinned = !isPinned }) { Icon(Icons.Rounded.PushPin, contentDescription = "تثبيت", tint = if (isPinned) tokens.goldText else tokens.secondaryText) }
                IconButton(onClick = { isArchived = !isArchived }) { Icon(Icons.Rounded.Archive, contentDescription = "أرشفة", tint = if (isArchived) tokens.goldText else tokens.secondaryText) }
                IconButton(onClick = { showLockDialog = true }) { Icon(Icons.Rounded.Lock, contentDescription = "قفل بكلمة مرور", tint = if (isLockedState) tokens.goldText else tokens.secondaryText) }
                IconButton(onClick = { onShareText(title, content) }) { Icon(Icons.Rounded.Share, contentDescription = "مشاركة نص فقط") }
                IconButton(onClick = { onExportPdf(title, content) }) { Icon(Icons.Rounded.PictureAsPdf, contentDescription = "تصدير PDF") }
            }
        }
        OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("عنوان الملاحظة") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        // Rich formatting toolbar
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            item { FilterChip(selected = isBold, onClick = { isBold = !isBold }, label = { Text("عريض B") }, modifier = Modifier.heightIn(min = 48.dp)) }
            item { FilterChip(selected = isUnderline, onClick = { isUnderline = !isUnderline }, label = { Text("تسطير U") }, modifier = Modifier.heightIn(min = 48.dp)) }
            item { FilterChip(selected = isStrike, onClick = { isStrike = !isStrike }, label = { Text("شطب S") }, modifier = Modifier.heightIn(min = 48.dp)) }
            item { AssistChip(onClick = { tableRows = tableRows + listOf(listOf("", "")) }, label = { Text("+ جدول") }, modifier = Modifier.heightIn(min = 48.dp)) }
            item { AssistChip(onClick = { showDrawingPad = true }, label = { Text("رسم حر") }, modifier = Modifier.heightIn(min = 48.dp)) }
            item {
                AssistChip(onClick = {
                    if (!isRecording) {
                        runCatching {
                            val dir = File(context.filesDir, "notes_audio").apply { mkdirs() }
                            val f = File(dir, "rec_${System.currentTimeMillis()}.m4a")
                            val r = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) MediaRecorder(context) else @Suppress("DEPRECATION") MediaRecorder()
                            r.setAudioSource(MediaRecorder.AudioSource.MIC)
                            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                            r.setOutputFile(f.absolutePath)
                            r.prepare(); r.start()
                            recorder = r; recordingPath = f.absolutePath; isRecording = true
                        }
                    } else {
                        runCatching { recorder?.stop(); recorder?.release() }
                        recorder = null; isRecording = false
                        val nid = existing?.id ?: 0L
                        val path = recordingPath
                        if (nid > 0L && path != null && File(path).exists()) {
                            onUpsertAttachment(NoteAttachmentEntity(noteId = nid, attachmentType = "AUDIO", displayName = "تسجيل صوتي", localPath = path, sizeBytes = File(path).length()))
                        }
                    }
                }, label = { Text(if (isRecording) "إيقاف التسجيل" else "تسجيل صوتي") }, modifier = Modifier.heightIn(min = 48.dp))
            }
            if ((existing?.id ?: 0L) > 0L) {
                item { AssistChip(onClick = { pendingPickKind = "IMG"; if (!storageWarnAlreadyShown) showStorageWarn = true else imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) }, label = { Text("صورة/فيديو") }, modifier = Modifier.heightIn(min = 48.dp)) }
                item { AssistChip(onClick = { pendingPickKind = "DOC"; if (!storageWarnAlreadyShown) showStorageWarn = true else docPicker.launch(arrayOf("*/*")) }, label = { Text("مستند") }, modifier = Modifier.heightIn(min = 48.dp)) }
            }
        }
        OutlinedTextField(
            value = content,
            onValueChange = { content = it },
            label = { Text("محتوى الملاحظة (بدون تذكيرات)") },
            textStyle = LocalTextStyle.current.copy(
                fontWeight = if (isBold) FontWeight.Bold else FontWeight.Normal,
                textDecoration = when {
                    isUnderline && isStrike -> TextDecoration.combine(listOf(TextDecoration.Underline, TextDecoration.LineThrough))
                    isUnderline -> TextDecoration.Underline
                    isStrike -> TextDecoration.LineThrough
                    else -> TextDecoration.None
                }
            ),
            minLines = 6,
            modifier = Modifier.fillMaxWidth()
        )
        // Editable Table
        if (tableRows.isNotEmpty()) {
            MawaqeetCard(contentPadding = 10.dp) {
                Text("جدول قابل للتعديل", style = MaterialTheme.typography.labelLarge)
                tableRows.forEachIndexed { rIdx, row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(vertical = 2.dp)) {
                        row.forEachIndexed { cIdx, cell ->
                            OutlinedTextField(
                                value = cell,
                                onValueChange = { nv ->
                                    tableRows = tableRows.mapIndexed { ri, rw ->
                                        if (ri == rIdx) rw.mapIndexed { ci, cv -> if (ci == cIdx) nv else cv } else rw
                                    }
                                },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = { tableRows = tableRows + listOf(List(tableRows.first().size) { "" }) }) { Text("+ صف") }
                    TextButton(onClick = { tableRows = tableRows.map { it + "" } }) { Text("+ عمود") }
                    if (tableRows.size > 1) TextButton(onClick = { tableRows = tableRows.dropLast(1) }) { Text("- صف") }
                }
            }
        }
        // Attachments
        if (attachments.isNotEmpty()) {
            MawaqeetCard(contentPadding = 10.dp) {
                Text("المرفقات (${attachments.size})", style = MaterialTheme.typography.labelLarge)
                attachments.forEach { a ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${a.attachmentType}: ${a.displayName}", modifier = Modifier.weight(1f), maxLines = 1)
                        if (a.attachmentType == "AUDIO") {
                            IconButton(onClick = { runCatching { MediaPlayer().apply { setDataSource(a.localPath); prepare(); start() } } }) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = "تشغيل")
                            }
                        }
                        IconButton(onClick = { onDeleteAttachment(a) }) { Icon(Icons.Rounded.DeleteOutline, contentDescription = "حذف", tint = tokens.errorColor) }
                    }
                }
            }
        }
        if ((existing?.id ?: 0L) > 0L && (folders.isNotEmpty() || labels.isNotEmpty())) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(folders) { f ->
                    val inF = f.id in selectedFolderIds
                    FilterChip(selected = inF, onClick = { onToggleFolder(f.id, !inF) }, label = { Text("📁 ${f.name}") }, modifier = Modifier.heightIn(min = 48.dp))
                }
                items(labels) { l ->
                    val inL = l.id in selectedLabelIds
                    FilterChip(selected = inL, onClick = { onToggleLabel(l.id, !inL) }, label = { Text("#${l.name}") }, modifier = Modifier.heightIn(min = 48.dp))
                }
            }
        }
        Button(
            onClick = {
                val tblStr = tableRows.joinToString("\n") { it.joinToString("|") }
                val cipher = if (isLockedState && lockPassword.isNotBlank() && pendingLockSalt != null) {
                    LocalCrypto.encryptText(content, lockPassword, pendingLockSalt!!)
                } else existing?.lockedCipherText
                val savedContent = if (isLockedState) "" else content
                onSave(
                    (existing ?: NoteEntity(title = title.trim(), content = savedContent)).copy(
                        title = title.trim(),
                        content = savedContent,
                        tableJson = tblStr,
                        isPinned = isPinned,
                        isArchived = isArchived,
                        isLocked = isLockedState,
                        passwordSalt = pendingLockSalt,
                        passwordHash = pendingLockHash,
                        lockedCipherText = cipher,
                        lockVisibilityMode = lockVisibility,
                        updatedAtMillis = System.currentTimeMillis()
                    )
                )
            },
            modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp).testTag("note_save_btn")
        ) { Text("حفظ الملاحظة") }
    }
}
