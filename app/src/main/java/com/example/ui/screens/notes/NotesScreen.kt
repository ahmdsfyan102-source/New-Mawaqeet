package com.example.ui.screens.notes

import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Label
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.example.data.local.*
import com.example.domain.format.FormatUtils
import com.example.platform.LocalMediaStorage
import com.example.platform.PdfExporter
import com.example.ui.components.MawaqeetEmptyState
import com.example.ui.components.MawaqeetSearchField
import com.example.ui.components.PdfExportPreviewDialog
import com.example.ui.components.mawaqeetBottomClearance
import com.example.ui.components.mawaqeetFabBottomOffset
import com.example.ui.theme.ContrastUtils
import com.example.ui.theme.EspressoBrown
import com.example.ui.theme.LocalMawaqeetTokens
import kotlin.math.abs

/**
 * MAWAQEET Notes workspace adapted to Arabic RTL visual identity:
 * - Clean staggered masonry grid / list presentation with unmistakable card separation
 * - Natural card previews (rich formatted text, checklist items, inline tables, drawings)
 * - Expandable (+) creation menu: Text Note, Checklist, Drawing
 * - Opening an existing note launches in VIEW mode (pencil to edit, checkmark to finish)
 * - Full local Room persistence, folders, labels, colors, archive, 30-day Trash & AES-256-GCM lock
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
    onUpsertNoteReturningId: (suspend (NoteEntity) -> Long)? = null,
    onEditorOpenChanged: (Boolean) -> Unit = {},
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
    onCheckSoundUsages: (suspend (String) -> List<String>)? = null,
    initialNoteId: Long? = null
) {
    val context = LocalContext.current
    val tokens = LocalMawaqeetTokens.current

    var sectionFilter by remember { mutableStateOf("ACTIVE") } // ACTIVE | ARCHIVED | TRASH
    var selectedFolderId by remember { mutableStateOf<Long?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    var multiSelectIds by remember { mutableStateOf(setOf<Long>()) }

    var openedNote by remember { mutableStateOf<NoteEntity?>(null) }
    var editorStartsInEditMode by remember { mutableStateOf(false) }
    var editorOpensDrawing by remember { mutableStateOf(false) }
    var isCreating by remember { mutableStateOf(false) }
    var createNoteType by remember { mutableStateOf("TEXT") } // TEXT | CHECKLIST
    var sessionUnlockSecret by remember { mutableStateOf<String?>(null) }

    var showCreateMenu by remember { mutableStateOf(false) }
    var unlockPromptNote by remember { mutableStateOf<NoteEntity?>(null) }
    var unlockPassword by remember { mutableStateOf("") }
    var unlockError by remember { mutableStateOf<String?>(null) }
    var showFolderManager by remember { mutableStateOf(false) }
    var deletingFolder by remember { mutableStateOf<NoteFolderEntity?>(null) }
    var storageWarnShown by remember { mutableStateOf(false) }
    var pendingNotePdf by remember { mutableStateOf<Triple<String, NoteDocument, List<NoteAttachmentEntity>>?>(null) }

    val editorOpen = isCreating || openedNote != null
    LaunchedEffect(editorOpen) {
        onEditorOpenChanged(editorOpen)
    }
    DisposableEffect(Unit) {
        onDispose { onEditorOpenChanged(false) }
    }

    val folderNamesByNote = remember(folderRefs, folders) {
        val fMap = folders.associateBy { it.id }
        folderRefs.groupBy({ it.noteId }, { fMap[it.folderId]?.name.orEmpty() })
    }
    val labelNamesByNote = remember(labelRefs, labels) {
        val lMap = labels.associateBy { it.id }
        labelRefs.groupBy({ it.noteId }, { lMap[it.labelId]?.name.orEmpty() })
    }

    val displayedNotes = remember(notes, sectionFilter, selectedFolderId, searchQuery, settings.notesSortMode, folderRefs, labelRefs) {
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
                (!n.isLocked && (n.content.contains(q, true) || n.checklistJson.contains(q, true) || n.tableJson.contains(q, true)))
            val matchFolder = folderNamesByNote[n.id].orEmpty().any { it.contains(q, true) }
            val matchLabel = labelNamesByNote[n.id].orEmpty().any { it.contains(q, true) }
            matchContent || matchFolder || matchLabel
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

    fun openCreateNote(type: String, openDrawing: Boolean = false) {
        showCreateMenu = false
        createNoteType = type
        editorOpensDrawing = openDrawing
        editorStartsInEditMode = true
        openedNote = null
        sessionUnlockSecret = null
        isCreating = true
    }

    fun openExistingNote(note: NoteEntity) {
        if (note.isLocked) {
            unlockPromptNote = note
        } else {
            isCreating = false
            editorOpensDrawing = false
            editorStartsInEditMode = false // Always open existing notes in View Mode first
            openedNote = note
        }
    }

    var lastAutoOpenedNoteId by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(initialNoteId, notes) {
        val requestedId = initialNoteId ?: return@LaunchedEffect
        if (requestedId == lastAutoOpenedNoteId) return@LaunchedEffect
        val targetNote = notes.firstOrNull {
            it.id == requestedId && it.trashDeletedAtMillis == null && !it.isArchived
        }
        if (targetNote != null) {
            lastAutoOpenedNoteId = requestedId
            openExistingNote(targetNote)
        }
    }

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
                            editorStartsInEditMode = false
                            editorOpensDrawing = false
                            openedNote = unlocked
                            unlockPromptNote = null; unlockPassword = ""; unlockError = null
                        } else {
                            unlockError = "كلمة المرور / الرمز غير صحيح"
                        }
                    },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("note_unlock_confirm_btn")
                ) { Text("فتح") }
            },
            dismissButton = {
                TextButton(onClick = { unlockPromptNote = null; unlockPassword = ""; unlockError = null }) { Text("إلغاء") }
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
                            IconButton(onClick = { deletingFolder = f }) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "حذف المجلد", tint = tokens.errorColor)
                            }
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
                            IconButton(onClick = { onDeleteLabel(l) }) {
                                Icon(Icons.Rounded.Close, contentDescription = "حذف الوسم")
                            }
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

    if (editorOpen) {
        val initialEntity = openedNote ?: NoteEntity(
            title = "",
            content = "",
            noteType = createNoteType
        )
        val activeNoteId = openedNote?.id ?: 0L
        val activeNoteAtts = if (activeNoteId > 0L) attachments.filter { it.noteId == activeNoteId } else emptyList()
        NoteRichEditorScreen(
            existing = initialEntity,
            initialSessionSecret = sessionUnlockSecret,
            startInEditMode = editorStartsInEditMode,
            openDrawingOnStart = editorOpensDrawing,
            settings = settings,
            attachments = activeNoteAtts,
            folders = folders,
            labels = labels,
            selectedFolderIds = if (activeNoteId > 0L) folderRefs.filter { it.noteId == activeNoteId }.map { it.folderId }.toSet() else emptySet(),
            selectedLabelIds = if (activeNoteId > 0L) labelRefs.filter { it.noteId == activeNoteId }.map { it.labelId }.toSet() else emptySet(),
            customSounds = customSounds,
            storageWarnAlreadyShown = storageWarnShown,
            onMarkStorageWarnShown = { storageWarnShown = true },
            onPersistNote = { entity ->
                if (onUpsertNoteReturningId != null) {
                    onUpsertNoteReturningId(entity)
                } else {
                    onUpsertNote(entity)
                    entity.id
                }
            },
            onPersistNoteFireAndForget = onUpsertNote,
            onCloseScreen = {
                isCreating = false
                openedNote = null
                editorOpensDrawing = false
                sessionUnlockSecret = null
            },
            onTrashNote = { id -> onTrashNotes(listOf(id)) },
            onToggleFolder = onToggleNoteFolder,
            onToggleLabel = onToggleNoteLabel,
            onUpsertAttachment = onUpsertAttachment,
            onDeleteAttachment = { att -> LocalMediaStorage.deleteLocalFile(att.localPath); onDeleteAttachment(att) },
            onAddCustomSound = onAddCustomSound,
            onRemoveCustomSound = onRemoveCustomSound,
            onRenameCustomSound = onRenameCustomSound,
            onCheckSoundUsages = onCheckSoundUsages,
            onShareText = { shareTitle, body ->
                val share = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, shareTitle)
                    putExtra(Intent.EXTRA_TEXT, listOf(shareTitle, body).filter { it.isNotBlank() }.joinToString("\n\n"))
                }
                context.startActivity(Intent.createChooser(share, "مشاركة نص الملاحظة"))
            },
            onExportPdf = { pdfTitle, doc ->
                pendingNotePdf = Triple(pdfTitle.ifBlank { "ملاحظة" }, doc, activeNoteAtts)
            }
        )
        pendingNotePdf?.let { (pdfTitle, doc, atts) ->
            PdfExportPreviewDialog(
                summary = PdfExporter.validateNoteForPdf(pdfTitle, doc, atts),
                suggestedFileName = "note_${System.currentTimeMillis()}.pdf",
                onGeneratePdf = { mode ->
                    PdfExporter.exportRichNotePdf(
                        context = context,
                        title = pdfTitle,
                        document = doc,
                        attachments = atts,
                        fontKey = settings.fontKey,
                        appearanceMode = mode,
                        fileName = "note_${System.currentTimeMillis()}.pdf"
                    )
                },
                onDismiss = { pendingNotePdf = null }
            )
        }
        return
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = tokens.spacing.screenPadding)
        ) {
            // Top search bar with inline View toggle & Folders
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                MawaqeetSearchField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = "ابحث في ملاحظاتك",
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = { onUpdateSettings { it.copy(notesViewMode = if (it.notesViewMode == "GRID") "LIST" else "GRID") } },
                    modifier = Modifier.testTag("notes_view_mode_btn")
                ) {
                    Icon(
                        if (settings.notesViewMode == "GRID") Icons.Rounded.ViewAgenda else Icons.Rounded.GridView,
                        contentDescription = "تبديل عرض الملاحظات",
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
                IconButton(
                    onClick = { showFolderManager = true },
                    modifier = Modifier.testTag("notes_folders_btn")
                ) {
                    Icon(
                        Icons.AutoMirrored.Rounded.Label,
                        contentDescription = "المجلدات والوسوم",
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            // Minimal section/folder strip (stays clean & calm)
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(top = 6.dp)
            ) {
                items(listOf("ACTIVE" to "الملاحظات", "ARCHIVED" to "الأرشيف", "TRASH" to "السلة")) { (k, lbl) ->
                    FilterChip(
                        selected = sectionFilter == k && selectedFolderId == null,
                        onClick = { sectionFilter = k; selectedFolderId = null; multiSelectIds = emptySet() },
                        label = { Text(lbl) },
                        modifier = Modifier.heightIn(min = 48.dp)
                    )
                }
                items(folders) { f ->
                    FilterChip(
                        selected = selectedFolderId == f.id,
                        onClick = { selectedFolderId = if (selectedFolderId == f.id) null else f.id },
                        label = { Text(f.name) },
                        modifier = Modifier.heightIn(min = 48.dp)
                    )
                }
            }

            if (multiSelectIds.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    if (sectionFilter == "TRASH") {
                        Button(
                            onClick = { onRestoreNotes(multiSelectIds.toList()); multiSelectIds = emptySet() },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        ) { Text("استعادة (${multiSelectIds.size})") }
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
                    OutlinedButton(
                        onClick = { multiSelectIds = emptySet() },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) { Text("إلغاء") }
                }
            }

            Spacer(Modifier.height(8.dp))

            if (displayedNotes.isEmpty()) {
                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    MawaqeetEmptyState(
                        icon = Icons.Rounded.EditNote,
                        title = if (sectionFilter == "ACTIVE") "الملاحظات التي تضيفها تظهر هنا" else "لا توجد ملاحظات هنا",
                        subtitle = if (sectionFilter == "ACTIVE") "اضغط على زر (+) لإنشاء ملاحظة نصية أو قائمة أو رسم." else "جرّب تبديل القسم أو البحث بكلمة أخرى."
                    )
                }
            } else if (settings.notesViewMode == "GRID") {
                LazyVerticalStaggeredGrid(
                    columns = StaggeredGridCells.Fixed(2),
                    verticalItemSpacing = 10.dp,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = mawaqeetBottomClearance(extra = 90.dp)),
                    modifier = Modifier.weight(1f)
                ) {
                    if (pinnedNotes.isNotEmpty()) {
                        item(span = StaggeredGridItemSpan.FullLine) {
                            Text(
                                "المثبتة",
                                style = MaterialTheme.typography.labelMedium,
                                color = tokens.secondaryText,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                            )
                        }
                        items(pinnedNotes, key = { it.id }) { note ->
                            MawaqeetNoteCard(
                                note = note,
                                isDark = tokens.isDark,
                                timeZoneId = settings.timeZoneId,
                                selected = note.id in multiSelectIds,
                                onClick = {
                                    if (multiSelectIds.isNotEmpty()) multiSelectIds = if (note.id in multiSelectIds) multiSelectIds - note.id else multiSelectIds + note.id
                                    else openExistingNote(note)
                                },
                                onLongClick = { multiSelectIds = if (note.id in multiSelectIds) multiSelectIds - note.id else multiSelectIds + note.id }
                            )
                        }
                        if (otherNotes.isNotEmpty()) {
                            item(span = StaggeredGridItemSpan.FullLine) {
                                Text(
                                    "الأخرى",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = tokens.secondaryText,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 8.dp, bottom = 2.dp)
                                )
                            }
                        }
                    }
                    items(otherNotes, key = { it.id }) { note ->
                        MawaqeetNoteCard(
                            note = note,
                            isDark = tokens.isDark,
                            timeZoneId = settings.timeZoneId,
                            selected = note.id in multiSelectIds,
                            onClick = {
                                if (multiSelectIds.isNotEmpty()) multiSelectIds = if (note.id in multiSelectIds) multiSelectIds - note.id else multiSelectIds + note.id
                                else openExistingNote(note)
                            },
                            onLongClick = { multiSelectIds = if (note.id in multiSelectIds) multiSelectIds - note.id else multiSelectIds + note.id }
                        )
                    }
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = mawaqeetBottomClearance(extra = 90.dp)),
                    modifier = Modifier.weight(1f)
                ) {
                    if (pinnedNotes.isNotEmpty()) {
                        item {
                            Text("المثبتة", style = MaterialTheme.typography.labelMedium, color = tokens.secondaryText, fontWeight = FontWeight.SemiBold)
                        }
                        items(pinnedNotes, key = { it.id }) { note ->
                            MawaqeetNoteCard(
                                note = note,
                                isDark = tokens.isDark,
                                timeZoneId = settings.timeZoneId,
                                selected = note.id in multiSelectIds,
                                onClick = {
                                    if (multiSelectIds.isNotEmpty()) multiSelectIds = if (note.id in multiSelectIds) multiSelectIds - note.id else multiSelectIds + note.id
                                    else openExistingNote(note)
                                },
                                onLongClick = { multiSelectIds = if (note.id in multiSelectIds) multiSelectIds - note.id else multiSelectIds + note.id }
                            )
                        }
                        if (otherNotes.isNotEmpty()) {
                            item {
                                Text("الأخرى", style = MaterialTheme.typography.labelMedium, color = tokens.secondaryText, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp))
                            }
                        }
                    }
                    items(otherNotes, key = { it.id }) { note ->
                        MawaqeetNoteCard(
                            note = note,
                            isDark = tokens.isDark,
                            timeZoneId = settings.timeZoneId,
                            selected = note.id in multiSelectIds,
                            onClick = {
                                if (multiSelectIds.isNotEmpty()) multiSelectIds = if (note.id in multiSelectIds) multiSelectIds - note.id else multiSelectIds + note.id
                                else openExistingNote(note)
                            },
                            onLongClick = { multiSelectIds = if (note.id in multiSelectIds) multiSelectIds - note.id else multiSelectIds + note.id }
                        )
                    }
                }
            }
        }

        // Scrim when expandable (+) creation menu is open
        AnimatedVisibility(
            visible = showCreateMenu,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = if (tokens.isDark) 0.45f else 0.22f))
                    .combinedClickable(
                        interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                        indication = null,
                        onClick = { showCreateMenu = false }
                    )
            )
        }

        // Expandable (+) Creation Menu (Text Note, Checklist, Drawing)
        Column(
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 20.dp, bottom = mawaqeetFabBottomOffset(gap = 10.dp, insideScaffold = false))
        ) {
            AnimatedVisibility(
                visible = showCreateMenu,
                enter = fadeIn() + scaleIn(initialScale = 0.85f),
                exit = fadeOut() + scaleOut(targetScale = 0.85f)
            ) {
                Column(
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.testTag("notes_create_menu")
                ) {
                    CreateSpeedDialOption(
                        icon = Icons.Rounded.Brush,
                        label = "رسم",
                        testTag = "notes_create_drawing",
                        onClick = { openCreateNote(type = "TEXT", openDrawing = true) }
                    )
                    CreateSpeedDialOption(
                        icon = Icons.Rounded.CheckBox,
                        label = "قائمة",
                        testTag = "notes_create_checklist",
                        onClick = { openCreateNote(type = "CHECKLIST") }
                    )
                    CreateSpeedDialOption(
                        icon = Icons.Rounded.EditNote,
                        label = "نص",
                        testTag = "notes_create_text",
                        onClick = { openCreateNote(type = "TEXT") }
                    )
                }
            }

            FloatingActionButton(
                onClick = { showCreateMenu = !showCreateMenu },
                shape = RoundedCornerShape(tokens.corners.card),
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.testTag("notes_add_fab")
            ) {
                Icon(
                    if (showCreateMenu) Icons.Rounded.Close else Icons.Rounded.Add,
                    contentDescription = if (showCreateMenu) "إغلاق قائمة الإنشاء" else "إنشاء ملاحظة"
                )
            }
        }
    }
}

@Composable
private fun CreateSpeedDialOption(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    testTag: String,
    onClick: () -> Unit
) {
    val tokens = LocalMawaqeetTokens.current
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = if (tokens.isDark) Color(0xFF43342B) else Color(0xFFFFFDF9),
        border = BorderStroke(1.dp, if (tokens.isDark) Color(0xFF7B6556).copy(alpha = 0.6f) else EspressoBrown.copy(alpha = 0.18f)),
        shadowElevation = 6.dp,
        modifier = Modifier
            .heightIn(min = 48.dp)
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Icon(icon, contentDescription = label, tint = tokens.goldText, modifier = Modifier.size(22.dp))
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MawaqeetNoteCard(
    note: NoteEntity,
    isDark: Boolean,
    timeZoneId: String,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val tokens = LocalMawaqeetTokens.current
    val screenBg = MaterialTheme.colorScheme.background
    val tint = noteCardTint(note.colorKey, isDark)
    val baseFill = tint ?: when {
        tokens.highContrast && isDark -> Color(0xFF281F1A)
        tokens.highContrast && !isDark -> Color(0xFFFFFFFF)
        isDark -> Color(0xFF3E3028)
        else -> Color(0xFFFFFDF9)
    }
    val adjustedFill = if (tint == null && abs(ContrastUtils.relativeLuminance(baseFill) - ContrastUtils.relativeLuminance(screenBg)) < 0.06) {
        if (isDark) Color(0xFF47372E) else Color(0xFFE9DFCF)
    } else baseFill

    val borderColor = when {
        selected -> tokens.gold
        isDark -> Color(0xFF8C7362).copy(alpha = 0.55f)
        else -> EspressoBrown.copy(alpha = 0.20f)
    }
    val borderWidth = if (selected) 2.dp else 1.dp
    val shape = RoundedCornerShape(tokens.corners.card)
    val doc = remember(note.id, note.richSpansJson, note.content, note.tableJson, note.checklistJson, note.drawingJson) {
        if (note.isLocked) null else NoteDocument.fromNoteEntity(note)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(if (isDark) 3.dp else 4.dp, shape, ambientColor = Color.Black.copy(alpha = if (isDark) 0.45f else 0.12f))
            .clip(shape)
            .background(adjustedFill)
            .border(BorderStroke(borderWidth, borderColor), shape)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(12.dp)
            .testTag("note_card_${note.id}"),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // Optional Title Row (omitted when title is blank)
        val showTitle = when {
            note.isLocked && note.lockVisibilityMode == "ANONYMOUS" -> "ملاحظة مقفلة"
            note.title.isNotBlank() -> note.title
            note.isLocked -> "ملاحظة مقفلة"
            else -> null
        }
        if (showTitle != null || note.isPinned || note.isLocked) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = showTitle.orEmpty(),
                    style = MaterialTheme.typography.titleSmall.copy(textDirection = TextDirection.ContentOrRtl),
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (note.isPinned) Icon(Icons.Rounded.PushPin, contentDescription = "مثبتة", tint = tokens.goldText, modifier = Modifier.size(15.dp))
                    if (note.isLocked) Icon(Icons.Rounded.Lock, contentDescription = "مقفلة", tint = tokens.goldText, modifier = Modifier.size(15.dp))
                }
            }
        }

        if (note.isLocked) {
            Text("محتوى مشفر محلياً", style = MaterialTheme.typography.bodySmall, color = tokens.secondaryText)
        } else if (doc != null) {
            val previewBlocks = doc.blocks.filter {
                when (it) {
                    is NoteBlock.TextBlock -> it.text.isNotBlank()
                    is NoteBlock.TableBlock -> it.rows.isNotEmpty()
                    is NoteBlock.ChecklistBlock -> it.items.any { item -> item.text.isNotBlank() }
                    is NoteBlock.DrawingBlock -> it.strokes.isNotEmpty()
                    is NoteBlock.ImageBlock -> it.localPath.isNotBlank()
                }
            }.take(4)

            previewBlocks.forEach { block ->
                when (block) {
                    is NoteBlock.TextBlock -> {
                        val annotated = remember(block.text, block.spans, tokens.activeFont.key) {
                            InlineSpanEngine.toAnnotatedString(
                                block.text,
                                block.spans,
                                activeGlobalFontKey = tokens.activeFont.key
                            )
                        }
                        Text(
                            text = annotated,
                            style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.ContentOrRtl),
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.88f),
                            maxLines = 6,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    is NoteBlock.TableBlock -> {
                        val rCount = block.rows.size
                        val cCount = block.rows.firstOrNull()?.size ?: 0
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (isDark) Color.White.copy(alpha = 0.08f) else EspressoBrown.copy(alpha = 0.06f))
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Icon(Icons.Rounded.TableChart, contentDescription = null, tint = tokens.goldText, modifier = Modifier.size(14.dp))
                            Text("جدول $rCount×$cCount", style = MaterialTheme.typography.labelSmall, color = tokens.secondaryText)
                        }
                    }
                    is NoteBlock.ChecklistBlock -> {
                        val nonEmpty = block.items.filter { it.text.isNotBlank() }
                        nonEmpty.take(4).forEach { line ->
                            Text(
                                (if (line.checked) "☑ " else "☐ ") + line.text,
                                style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.ContentOrRtl),
                                textDecoration = if (line.checked) TextDecoration.LineThrough else TextDecoration.None,
                                color = if (line.checked) tokens.secondaryText else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (nonEmpty.size > 4) {
                            Text("+ ${nonEmpty.size - 4} عناصر", style = MaterialTheme.typography.labelSmall, color = tokens.secondaryText)
                        }
                    }
                    is NoteBlock.DrawingBlock -> {
                        DrawingPreviewCanvas(
                            strokes = block.strokes,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(68.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (isDark) Color(0xFF281F1A) else Color.White.copy(alpha = 0.65f))
                        )
                    }
                    is NoteBlock.ImageBlock -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (isDark) Color.White.copy(alpha = 0.08f) else EspressoBrown.copy(alpha = 0.06f))
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Icon(Icons.Rounded.Image, contentDescription = null, tint = tokens.goldText, modifier = Modifier.size(14.dp))
                            Text(
                                block.caption.trim().ifBlank { "صورة مرفقة" },
                                style = MaterialTheme.typography.labelSmall,
                                color = tokens.secondaryText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        if (note.reminderEnabled && note.reminderEpochMillis != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.padding(top = 2.dp)
            ) {
                Icon(Icons.Rounded.NotificationsActive, contentDescription = null, tint = tokens.goldText, modifier = Modifier.size(13.dp))
                Text(
                    FormatUtils.formatDateShortAr(note.reminderEpochMillis, timeZoneId),
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.goldText
                )
            }
        }
    }
}

