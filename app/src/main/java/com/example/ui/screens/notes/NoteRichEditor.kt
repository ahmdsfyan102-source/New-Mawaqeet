package com.example.ui.screens.notes

import android.graphics.BitmapFactory
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.local.*
import com.example.domain.format.FormatUtils
import com.example.platform.AudioUsageCategory
import com.example.platform.LocalCrypto
import com.example.platform.LocalMediaStorage
import com.example.ui.components.CircularTimePickerDialog
import com.example.ui.components.CompactDatePickerField
import com.example.ui.components.MawaqeetCard
import com.example.ui.components.SoundPickerField
import com.example.ui.theme.AppFontOption
import com.example.ui.theme.EspressoBrown
import com.example.ui.theme.LocalMawaqeetTokens
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val RICH_NOTE_LOCK_WARNING =
    "تنبيه مهم: لا يمكن استعادة الملاحظة المقفلة إذا نسيت كلمة المرور لأنها مشفرة محلياً بـ AES-256-GCM."

val NOTE_CARD_COLORS = listOf(
    "DEFAULT" to "افتراضي",
    "SAND" to "رملي",
    "SAGE" to "زيتوني",
    "SKY" to "سماوي",
    "ROSE" to "وردي",
    "LAVENDER" to "خزامى",
    "AMBER" to "ذهبي فاتح"
)

@Composable
internal fun noteCardTint(colorKey: String, isDark: Boolean): Color? = when (colorKey) {
    "SAND" -> if (isDark) Color(0xFF3E3429) else Color(0xFFF6EFE2)
    "SAGE" -> if (isDark) Color(0xFF28392E) else Color(0xFFE7F2EA)
    "SKY" -> if (isDark) Color(0xFF243442) else Color(0xFFE4F0FA)
    "ROSE" -> if (isDark) Color(0xFF422B31) else Color(0xFFF9E6E9)
    "LAVENDER" -> if (isDark) Color(0xFF342C42) else Color(0xFFEFEAF8)
    "AMBER" -> if (isDark) Color(0xFF413723) else Color(0xFFFCF2D6)
    else -> null
}

/**
 * Complete MAWAQEET Note View & Single Continuous Editing Canvas:
 * - Opens existing notes in calm VIEW mode with a visible Pencil edit icon.
 * - Creates new notes straight into a borderless single continuous editing canvas (optional title).
 * - Automatic saving to local Room DB (zero duplicate rows, zero "Save Note" button).
 * - Checkmark (✓) finishes editing and returns smoothly to View mode.
 * - Inline tables insert directly at the active cursor position between paragraphs.
 * - Contextual formatting toolbar appears ONLY when text is actively selected.
 */
@Composable
internal fun NoteRichEditorScreen(
    existing: NoteEntity?,
    initialSessionSecret: String?,
    startInEditMode: Boolean,
    openDrawingOnStart: Boolean = false,
    settings: AppSettingsEntity,
    attachments: List<NoteAttachmentEntity>,
    folders: List<NoteFolderEntity>,
    labels: List<NoteLabelEntity>,
    selectedFolderIds: Set<Long>,
    selectedLabelIds: Set<Long>,
    customSounds: List<CustomSoundEntity>,
    storageWarnAlreadyShown: Boolean,
    onMarkStorageWarnShown: () -> Unit,
    onPersistNote: suspend (NoteEntity) -> Long,
    onPersistNoteFireAndForget: (NoteEntity) -> Unit = {},
    onCloseScreen: () -> Unit,
    onTrashNote: (Long) -> Unit,
    onToggleFolder: (Long, Long, Boolean) -> Unit,
    onToggleLabel: (Long, Long, Boolean) -> Unit,
    onUpsertAttachment: (NoteAttachmentEntity) -> Unit,
    onDeleteAttachment: (NoteAttachmentEntity) -> Unit,
    onAddCustomSound: (CustomSoundEntity) -> Unit,
    onRemoveCustomSound: (CustomSoundEntity) -> Unit,
    onRenameCustomSound: ((CustomSoundEntity, String) -> Unit)?,
    onCheckSoundUsages: (suspend (String) -> List<String>)?,
    onShareText: (String, String) -> Unit,
    onExportPdf: (String, NoteDocument) -> Unit
) {
    val context = LocalContext.current
    val tokens = LocalMawaqeetTokens.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val zone = remember(settings.timeZoneId) { ZoneId.of(settings.timeZoneId) }

    // Stable persisted Room row ID (0L until first autosave inserts and returns the generated ID)
    var persistedNoteId by remember(existing?.id) { mutableLongStateOf(existing?.id ?: 0L) }
    var baseCreatedAt by remember(existing?.id) { mutableLongStateOf(existing?.createdAtMillis ?: System.currentTimeMillis()) }
    var lastSavedFingerprint by remember(existing?.id) { mutableStateOf<String?>(null) }
    var flushInFlight by remember(existing?.id) { mutableStateOf(false) }

    var isEditing by remember(existing?.id, startInEditMode) { mutableStateOf(startInEditMode) }
    var title by remember(existing?.id) { mutableStateOf(existing?.title ?: "") }
    var noteType by remember(existing?.id) { mutableStateOf(existing?.noteType ?: "TEXT") }
    var document by remember(existing?.id) {
        mutableStateOf(
            if (existing != null) NoteDocument.fromNoteEntity(existing)
            else NoteDocument(blocks = listOf(NoteBlock.TextBlock()))
        )
    }
    var colorKey by remember(existing?.id) { mutableStateOf(existing?.colorKey ?: "DEFAULT") }
    var isPinned by remember(existing?.id) { mutableStateOf(existing?.isPinned ?: false) }
    var isArchived by remember(existing?.id) { mutableStateOf(existing?.isArchived ?: false) }

    // Live TextFieldValues map per TextBlock ID so IME selection & cursor stay rock-solid
    val textFieldStates = remember { mutableStateMapOf<String, TextFieldValue>() }
    var activeTextBlockId by remember { mutableStateOf<String?>(null) }
    var activeTableBlockId by remember { mutableStateOf<String?>(null) }

    // Keep textFieldStates synchronized with document blocks without disrupting active selection
    LaunchedEffect(document.blocks) {
        val validIds = document.blocks.filterIsInstance<NoteBlock.TextBlock>().map { it.id }.toSet()
        document.blocks.filterIsInstance<NoteBlock.TextBlock>().forEach { tb ->
            val current = textFieldStates[tb.id]
            if (current == null || current.text != tb.text) {
                val safeSel = current?.selection?.let {
                    TextRange(it.start.coerceIn(0, tb.text.length), it.end.coerceIn(0, tb.text.length))
                } ?: TextRange(tb.text.length)
                textFieldStates[tb.id] = TextFieldValue(text = tb.text, selection = safeSel)
            }
        }
        val stale = textFieldStates.keys.filterNot { it in validIds }
        stale.forEach { textFieldStates.remove(it) }
        if (activeTextBlockId != null && activeTextBlockId !in validIds) {
            activeTextBlockId = document.blocks.filterIsInstance<NoteBlock.TextBlock>().lastOrNull()?.id
        }
    }

    // Undo / Redo snapshots over the entire NoteDocument
    val undoStack = remember { mutableStateListOf<NoteDocument>() }
    val redoStack = remember { mutableStateListOf<NoteDocument>() }
    var dirtyRevision by remember { mutableIntStateOf(0) }
    var autoSaveStatus by remember { mutableStateOf<String?>(null) }

    fun pushUndo(previous: NoteDocument) {
        if (undoStack.lastOrNull() != previous) {
            undoStack.add(previous)
            if (undoStack.size > 35) undoStack.removeAt(0)
            redoStack.clear()
        }
    }

    fun mutateDoc(recordUndo: Boolean = true, transform: (NoteDocument) -> NoteDocument) {
        val next = transform(document)
        if (next != document) {
            if (recordUndo) pushUndo(document)
            document = next
            dirtyRevision++
        }
    }

    // Optional Reminder State
    val existingRemZdt = remember(existing?.reminderEpochMillis, zone) {
        existing?.reminderEpochMillis?.let { Instant.ofEpochMilli(it).atZone(zone) }
    }
    var reminderEnabled by remember(existing?.id) { mutableStateOf(existing?.reminderEnabled ?: false) }
    var reminderDate by remember(existing?.id) { mutableStateOf(existingRemZdt?.toLocalDate() ?: LocalDate.now()) }
    var reminderHour by remember(existing?.id) { mutableIntStateOf(existingRemZdt?.hour ?: 9) }
    var reminderMinute by remember(existing?.id) { mutableIntStateOf(existingRemZdt?.minute ?: 0) }
    var reminderSoundKey by remember(existing?.id) { mutableStateOf(existing?.reminderSoundKey ?: "DEFAULT") }
    var reminderSoundUri by remember(existing?.id) { mutableStateOf(existing?.reminderSoundUri) }
    var showReminderPanel by remember { mutableStateOf(false) }
    var showTimePicker by remember { mutableStateOf(false) }

    // Lock State
    var sessionSecret by remember { mutableStateOf(initialSessionSecret) }
    var isLockedState by remember(existing?.id) { mutableStateOf(existing?.isLocked ?: false) }
    var lockMethod by remember(existing?.id) { mutableStateOf(existing?.lockMethod ?: "NONE") }
    var lockVisibility by remember(existing?.id) { mutableStateOf(existing?.lockVisibilityMode ?: "TITLE_ONLY") }
    var pendingLockSalt by remember(existing?.id) { mutableStateOf(existing?.passwordSalt) }
    var pendingLockHash by remember(existing?.id) { mutableStateOf(existing?.passwordHash) }

    // Popups & Panels
    var showColorPanel by remember { mutableStateOf(false) }
    var showInsertSheet by remember { mutableStateOf(false) }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var showFolderSheet by remember { mutableStateOf(false) }
    var showLockDialog by remember { mutableStateOf(false) }
    var editingDrawingBlockId by remember { mutableStateOf<String?>(null) }
    var showDrawingDialog by remember { mutableStateOf(openDrawingOnStart) }
    var isRecording by remember { mutableStateOf(false) }
    var recorder by remember { mutableStateOf<MediaRecorder?>(null) }
    var recordingPath by remember { mutableStateOf<String?>(null) }
    var showStorageWarn by remember { mutableStateOf(false) }
    var pendingPickKind by remember { mutableStateOf<String?>(null) }

    fun hasAnythingToSave(): Boolean =
        persistedNoteId > 0L || title.isNotBlank() || document.hasMeaningfulContent() || attachments.isNotEmpty()

    fun buildCurrentEntity(overrideLockSecret: String? = sessionSecret): NoteEntity {
        val remEpoch = if (reminderEnabled) {
            reminderDate.atTime(LocalTime.of(reminderHour, reminderMinute)).atZone(zone).toInstant().toEpochMilli()
        } else null
        val plainBody = document.toPlainTextProjection()
        val chkStr = NoteSecurity.serializeChecklist(document.primaryChecklistProjection())
        val drwStr = document.drawingJsonProjection()
        val plain = (existing ?: NoteEntity(title = "", content = "")).copy(
            id = persistedNoteId,
            title = title.trim(),
            content = plainBody,
            noteType = noteType,
            checklistJson = chkStr,
            richSpansJson = document.toJson(),
            tableJson = "", // Authoritative inline order now lives inside richSpansJson v2
            drawingJson = drwStr,
            colorKey = colorKey,
            isPinned = isPinned,
            isArchived = isArchived,
            reminderEnabled = reminderEnabled,
            reminderEpochMillis = remEpoch,
            reminderSoundKey = reminderSoundKey,
            reminderSoundUri = reminderSoundUri,
            lockVisibilityMode = lockVisibility,
            createdAtMillis = baseCreatedAt,
            updatedAtMillis = System.currentTimeMillis()
        )
        return if (isLockedState && !overrideLockSecret.isNullOrBlank()) {
            NoteSecurity.lockNote(
                note = plain,
                secret = overrideLockSecret,
                method = if (lockMethod == "NONE") "PASSWORD" else lockMethod,
                visibilityMode = lockVisibility,
                existingSalt = pendingLockSalt,
                existingHash = pendingLockHash
            )
        } else if (isLockedState) {
            // Safeguard: never overwrite an already-locked note with plaintext if no secret is held
            (existing ?: plain).copy(
                id = persistedNoteId,
                isPinned = isPinned,
                isArchived = isArchived,
                colorKey = colorKey,
                reminderEnabled = reminderEnabled,
                reminderEpochMillis = remEpoch,
                reminderSoundKey = reminderSoundKey,
                reminderSoundUri = reminderSoundUri,
                lockVisibilityMode = lockVisibility,
                updatedAtMillis = System.currentTimeMillis()
            )
        } else {
            NoteSecurity.removeLock(plain)
        }
    }

    fun entityFingerprint(entity: NoteEntity): String = listOf(
        entity.id,
        entity.title,
        entity.content,
        entity.noteType,
        entity.richSpansJson,
        entity.colorKey,
        entity.isPinned,
        entity.isArchived,
        entity.reminderEnabled,
        entity.reminderEpochMillis,
        entity.reminderSoundKey,
        entity.reminderSoundUri,
        entity.isLocked,
        entity.lockMethod,
        entity.lockVisibilityMode,
        entity.lockedCipherText.orEmpty()
    ).joinToString("\u001F")

    suspend fun flushSaveNow(overrideLockSecret: String? = sessionSecret): Long {
        if (!hasAnythingToSave()) return persistedNoteId
        if (isLockedState && overrideLockSecret.isNullOrBlank()) return persistedNoteId
        val entity = buildCurrentEntity(overrideLockSecret)
        flushInFlight = true
        return try {
            val newId = onPersistNote(entity)
            if (newId > 0L) persistedNoteId = newId
            val savedEntity = if (newId > 0L) entity.copy(id = newId) else entity
            lastSavedFingerprint = entityFingerprint(savedEntity)
            autoSaveStatus = if (isLockedState) "تم الحفظ المشفر تلقائياً" else "تم الحفظ تلقائياً"
            persistedNoteId
        } finally {
            flushInFlight = false
        }
    }

    fun flushFireAndForgetIfDirty() {
        if (flushInFlight) return
        if (dirtyRevision == 0) return
        if (!hasAnythingToSave()) return
        if (isLockedState && sessionSecret.isNullOrBlank()) return
        val entity = buildCurrentEntity(sessionSecret)
        val fp = entityFingerprint(entity)
        if (fp == lastSavedFingerprint) return
        lastSavedFingerprint = fp
        onPersistNoteFireAndForget(entity)
    }

    // Automatic debounced saving (450ms) for BOTH new and existing notes — zero Save button needed!
    LaunchedEffect(
        dirtyRevision,
        title,
        noteType,
        colorKey,
        isPinned,
        isArchived,
        reminderEnabled,
        reminderDate,
        reminderHour,
        reminderMinute,
        reminderSoundKey,
        reminderSoundUri
    ) {
        if (dirtyRevision == 0) return@LaunchedEffect
        if (!hasAnythingToSave()) return@LaunchedEffect
        if (isLockedState && sessionSecret.isNullOrBlank()) return@LaunchedEffect
        autoSaveStatus = "جارٍ الحفظ..."
        delay(450L)
        flushSaveNow()
    }

    // Sync local image attachments into document metadata
    val imageAttachments = remember(attachments) { attachments.filter { it.attachmentType == "IMAGE" } }
    LaunchedEffect(imageAttachments) {
        val existingById = document.images.associateBy { it.attachmentId }
        val byPath = imageAttachments.associateBy { it.localPath }
        val synced = imageAttachments.mapIndexed { idx, att ->
            existingById[att.id]?.copy(localPath = att.localPath)
                ?: NoteRichImageMeta(attachmentId = att.id, localPath = att.localPath, orderIndex = idx)
        }
        val updatedBlocks = document.blocks.map { b ->
            if (b is NoteBlock.ImageBlock && b.attachmentId == 0L) {
                val matched = byPath[b.localPath]
                if (matched != null) b.copy(attachmentId = matched.id) else b
            } else b
        }
        if (synced != document.images || updatedBlocks != document.blocks) {
            document = document.copy(images = synced, blocks = updatedBlocks)
            dirtyRevision++
        }
    }

    // Flush immediately via ViewModel-scoped callback if app is paused/stopped/interrupted or leaves composition
    val currentFireAndForget by rememberUpdatedState { flushFireAndForgetIfDirty() }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                currentFireAndForget()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            currentFireAndForget()
        }
    }

    fun finishEditingToViewMode() {
        activeTextBlockId?.let { id ->
            textFieldStates[id]?.let { tfv ->
                textFieldStates[id] = tfv.copy(selection = TextRange(tfv.selection.end))
            }
        }
        activeTableBlockId = null
        scope.launch {
            val savedId = flushSaveNow()
            if (savedId == 0L && !hasAnythingToSave()) {
                onCloseScreen()
            } else {
                isEditing = false
            }
        }
    }

    BackHandler {
        if (isEditing && persistedNoteId > 0L) {
            finishEditingToViewMode()
        } else {
            scope.launch {
                flushSaveNow()
                onCloseScreen()
            }
        }
    }

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val nid = if (persistedNoteId > 0L) persistedNoteId else flushSaveNow()
                if (nid > 0L) {
                    LocalMediaStorage.copyUriToPrivateDir(context, uri, "notes", "img_${System.currentTimeMillis()}")?.let { path ->
                        val targetId = activeTextBlockId ?: document.blocks.filterIsInstance<NoteBlock.TextBlock>().lastOrNull()?.id
                        val cursor = targetId?.let { textFieldStates[it]?.selection?.end } ?: 0
                        mutateDoc { doc ->
                            doc.insertImageAtCursor(
                                targetBlockId = targetId,
                                cursorOffset = cursor,
                                localPath = path
                            ).first
                        }
                        onUpsertAttachment(
                            NoteAttachmentEntity(
                                noteId = nid,
                                attachmentType = "IMAGE",
                                displayName = "",
                                localPath = path,
                                sizeBytes = File(path).length()
                            )
                        )
                    }
                }
            }
        }
    }
    val docPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val nid = if (persistedNoteId > 0L) persistedNoteId else flushSaveNow()
                if (nid > 0L) {
                    LocalMediaStorage.copyUriToPrivateDir(context, uri, "notes", "doc_${System.currentTimeMillis()}")?.let { path ->
                        onUpsertAttachment(
                            NoteAttachmentEntity(
                                noteId = nid,
                                attachmentType = "DOCUMENT",
                                displayName = uri.lastPathSegment ?: File(path).name,
                                localPath = path,
                                sizeBytes = File(path).length()
                            )
                        )
                    }
                }
            }
        }
    }

    // Active selection state strictly driving the Contextual Bottom Formatting Toolbar
    val activeTfv = activeTextBlockId?.let { textFieldStates[it] }
    val hasTextSelection = isEditing && activeTextBlockId != null && activeTfv != null && !activeTfv.selection.collapsed
    val activeTextBlock = activeTextBlockId?.let { id ->
        document.blocks.filterIsInstance<NoteBlock.TextBlock>().firstOrNull { it.id == id }
    }
    val activeStyles = remember(activeTextBlock?.spans, activeTextBlock?.text?.length, activeTfv?.selection, hasTextSelection) {
        val selectedField = activeTfv?.takeIf { isEditing && activeTextBlockId != null && !it.selection.collapsed }
        if (selectedField != null && activeTextBlock != null) {
            InlineSpanEngine.activeStylesInRange(
                activeTextBlock.spans,
                selectedField.selection.min,
                selectedField.selection.max,
                activeTextBlock.text.length
            )
        } else {
            ActiveInlineStyles()
        }
    }

    val editorTint = noteCardTint(colorKey, settings.isDarkMode)
    val baseBg = editorTint ?: MaterialTheme.colorScheme.background
    val bodyTextColor = MaterialTheme.colorScheme.onSurface
    val activeFont = remember(settings.fontKey) { AppFontOption.fromKey(settings.fontKey) }
    var utilityToolbarConfig by remember { mutableStateOf(NoteToolbarPreferences.loadUtility(context)) }
    var formatToolbarConfig by remember { mutableStateOf(NoteToolbarPreferences.loadFormat(context)) }
    var showToolbarCustomizeDialog by remember { mutableStateOf(false) }
    var toolbarCustomizeTab by remember { mutableStateOf(NoteToolbarGroup.UTILITY) }

    LaunchedEffect(settings.fontKey) {
        if (document.fontKey != settings.fontKey) {
            document = document.normalizeToGlobalFont(settings.fontKey)
        }
    }

    val noteBodyStyle = MaterialTheme.typography.bodyLarge.copy(
        fontFamily = activeFont.roles.body,
        fontSize = document.fontSizeSp.sp,
        lineHeight = (document.fontSizeSp * 1.55f).sp,
        color = bodyTextColor,
        textDirection = TextDirection.ContentOrRtl,
        textAlign = TextAlign.Start
    )

    if (showToolbarCustomizeDialog) {
        NoteToolbarCustomizeDialog(
            initialUtility = utilityToolbarConfig,
            initialFormat = formatToolbarConfig,
            initialTab = toolbarCustomizeTab,
            onDismiss = { showToolbarCustomizeDialog = false },
            onSave = { nextUtil, nextFmt ->
                utilityToolbarConfig = nextUtil
                formatToolbarConfig = nextFmt
                NoteToolbarPreferences.saveUtility(context, nextUtil)
                NoteToolbarPreferences.saveFormat(context, nextFmt)
                showToolbarCustomizeDialog = false
            }
        )
    }

    // Dialogs
    if (showDrawingDialog) {
        val currentDrawing = editingDrawingBlockId?.let { bid ->
            document.blocks.filterIsInstance<NoteBlock.DrawingBlock>().firstOrNull { it.id == bid }?.strokes
        }.orEmpty()
        FullDrawingCanvasDialog(
            initialStrokes = currentDrawing,
            onDismiss = {
                showDrawingDialog = false
                editingDrawingBlockId = null
            },
            onSave = { strokes ->
                if (strokes.isNotEmpty()) {
                    mutateDoc { doc ->
                        doc.upsertDrawingBlock(
                            strokes = strokes,
                            existingBlockId = editingDrawingBlockId,
                            afterBlockId = activeTextBlockId
                        )
                    }
                    scope.launch { flushSaveNow() }
                }
                showDrawingDialog = false
                editingDrawingBlockId = null
            }
        )
    }

    if (showTimePicker) {
        CircularTimePickerDialog(
            initialHour24 = reminderHour,
            initialMinute = reminderMinute,
            use24Hour = settings.use24Hour,
            title = "وقت تذكير الملاحظة",
            onDismiss = { showTimePicker = false },
            onConfirm = { h, m -> reminderHour = h; reminderMinute = m; dirtyRevision++; showTimePicker = false }
        )
    }

    if (showStorageWarn) {
        AlertDialog(
            onDismissRequest = { showStorageWarn = false },
            shape = RoundedCornerShape(tokens.corners.hero),
            title = { Text("تنبيه التخزين المحلي") },
            text = { Text("تُحفظ الصور والتسجيلات والمستندات محلياً فقط داخل مساحة التطبيق الخاصة دون رفعها إلى الإنترنت.") },
            confirmButton = {
                Button(onClick = {
                    onMarkStorageWarnShown()
                    showStorageWarn = false
                    if (pendingPickKind == "IMG") imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    else docPicker.launch(arrayOf("*/*"))
                }) { Text("متابعة") }
            },
            dismissButton = { TextButton(onClick = { showStorageWarn = false }) { Text("إلغاء") } }
        )
    }

    if (showFolderSheet) {
        AlertDialog(
            onDismissRequest = { showFolderSheet = false },
            title = { Text("المجلدات والوسوم") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                    if (persistedNoteId == 0L) {
                        Text("سيتم ربط المجلدات والوسوم بعد حفظ الملاحظة.", style = MaterialTheme.typography.bodySmall, color = tokens.secondaryText)
                    }
                    if (folders.isNotEmpty()) {
                        Text("المجلدات", style = MaterialTheme.typography.labelMedium, color = tokens.goldText)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(folders) { f ->
                                val inF = f.id in selectedFolderIds
                                FilterChip(
                                    selected = inF,
                                    onClick = {
                                        scope.launch {
                                            val nid = if (persistedNoteId > 0L) persistedNoteId else flushSaveNow()
                                            if (nid > 0L) onToggleFolder(nid, f.id, !inF)
                                        }
                                    },
                                    label = { Text(f.name) },
                                    modifier = Modifier.heightIn(min = 48.dp)
                                )
                            }
                        }
                    }
                    if (labels.isNotEmpty()) {
                        Text("الوسوم", style = MaterialTheme.typography.labelMedium, color = tokens.goldText)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(labels) { l ->
                                val inL = l.id in selectedLabelIds
                                FilterChip(
                                    selected = inL,
                                    onClick = {
                                        scope.launch {
                                            val nid = if (persistedNoteId > 0L) persistedNoteId else flushSaveNow()
                                            if (nid > 0L) onToggleLabel(nid, l.id, !inL)
                                        }
                                    },
                                    label = { Text("#${l.name}") },
                                    modifier = Modifier.heightIn(min = 48.dp)
                                )
                            }
                        }
                    }
                    if (folders.isEmpty() && labels.isEmpty()) {
                        Text("لا توجد مجلدات أو وسوم بعد. يمكنك إضافتها من شاشة الملاحظات الرئيسية.", style = MaterialTheme.typography.bodySmall, color = tokens.secondaryText)
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showFolderSheet = false }) { Text("تم") } }
        )
    }

    if (showLockDialog) {
        var lockSecretInput by remember { mutableStateOf("") }
        var selectedMethod by remember { mutableStateOf(if (lockMethod == "NONE") "PASSWORD" else lockMethod) }
        var lockErr by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { showLockDialog = false },
            shape = RoundedCornerShape(tokens.corners.hero),
            title = { Text(if (isLockedState) "إدارة قفل الملاحظة" else "قفل الملاحظة وحماية المحتوى") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    MawaqeetCard(tintColor = tokens.goldContainer, contentPadding = 10.dp) {
                        Text(RICH_NOTE_LOCK_WARNING, style = MaterialTheme.typography.bodySmall, color = tokens.onGoldContainer, fontWeight = FontWeight.Bold)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(
                            selected = selectedMethod == "PASSWORD",
                            onClick = { selectedMethod = "PASSWORD"; lockErr = null },
                            label = { Text("كلمة مرور") },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        )
                        FilterChip(
                            selected = selectedMethod == "BIOMETRIC_PIN",
                            onClick = { selectedMethod = "BIOMETRIC_PIN"; lockErr = null },
                            label = { Text("رمز التطبيق") },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        )
                    }
                    if (selectedMethod == "BIOMETRIC_PIN" && (!settings.appLockEnabled || settings.appLockPinHash.isNullOrBlank())) {
                        Text(
                            "قفل التطبيق (PIN) غير مفعّل بعد في الإعدادات. استخدم كلمة مرور خاصة بهذه الملاحظة.",
                            style = MaterialTheme.typography.bodySmall,
                            color = tokens.errorColor
                        )
                    } else {
                        OutlinedTextField(
                            value = lockSecretInput,
                            onValueChange = { lockSecretInput = it; lockErr = null },
                            label = { Text(if (selectedMethod == "BIOMETRIC_PIN") "رمز قفل التطبيق" else "كلمة المرور (4 أحرف فأكثر)") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("note_lock_secret_input")
                        )
                    }
                    if (lockErr != null) Text(lockErr!!, color = tokens.errorColor, style = MaterialTheme.typography.bodySmall)
                    listOf("HIDDEN" to "مخفية كلياً", "TITLE_ONLY" to "العنوان وأيقونة قفل", "ANONYMOUS" to "بطاقة مجهولة").forEach { (k, lbl) ->
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { lockVisibility = k }.heightIn(min = 48.dp)) {
                            RadioButton(selected = lockVisibility == k, onClick = null)
                            Text(lbl, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    if (isLockedState) {
                        OutlinedButton(
                            onClick = {
                                isLockedState = false
                                lockMethod = "NONE"
                                sessionSecret = null
                                pendingLockSalt = null
                                pendingLockHash = null
                                dirtyRevision++
                                scope.launch { flushSaveNow(null) }
                                showLockDialog = false
                            },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        ) { Text("إزالة القفل نهائياً", color = tokens.errorColor) }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (selectedMethod == "BIOMETRIC_PIN") {
                            if (!LocalCrypto.verifyPassword(lockSecretInput, settings.appLockSalt, settings.appLockPinHash)) {
                                lockErr = "رمز قفل التطبيق غير صحيح"
                                return@Button
                            }
                        } else if (lockSecretInput.length < 4) {
                            lockErr = "كلمة المرور يجب أن تكون 4 أحرف على الأقل"
                            return@Button
                        }
                        val salt = LocalCrypto.generateSaltBase64()
                        pendingLockSalt = salt
                        pendingLockHash = LocalCrypto.hashPassword(lockSecretInput, salt)
                        sessionSecret = lockSecretInput
                        lockMethod = selectedMethod
                        isLockedState = true
                        showLockDialog = false
                        scope.launch {
                            flushSaveNow(lockSecretInput)
                            onCloseScreen()
                        }
                    },
                    enabled = if (selectedMethod == "BIOMETRIC_PIN") settings.appLockEnabled && !settings.appLockPinHash.isNullOrBlank() && lockSecretInput.isNotBlank() else lockSecretInput.length >= 4,
                    modifier = Modifier.heightIn(min = 48.dp).testTag("note_lock_confirm_btn")
                ) { Text("تفعيل وتشفير") }
            },
            dismissButton = { TextButton(onClick = { showLockDialog = false }) { Text("إلغاء") } }
        )
    }

    if (showInsertSheet) {
        AlertDialog(
            onDismissRequest = { showInsertSheet = false },
            title = { Text("إدراج داخل الملاحظة") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    InsertMenuRow(
                        icon = Icons.Rounded.TableChart,
                        label = "جدول في موضع المؤشر",
                        testTag = "note_insert_table_btn",
                        onClick = {
                            val targetId = activeTextBlockId ?: document.blocks.filterIsInstance<NoteBlock.TextBlock>().lastOrNull()?.id
                            val cursor = targetId?.let { textFieldStates[it]?.selection?.start } ?: Int.MAX_VALUE
                            val (nextDoc, table) = document.insertTableAtCursor(targetId, cursor, rows = 2, cols = 2)
                            pushUndo(document)
                            document = nextDoc
                            activeTableBlockId = table.id
                            dirtyRevision++
                            showInsertSheet = false
                        }
                    )
                    InsertMenuRow(
                        icon = Icons.Rounded.CheckBox,
                        label = "قائمة مهام",
                        testTag = "note_insert_checklist_btn",
                        onClick = {
                            mutateDoc { it.insertChecklistBlockAt(activeTextBlockId) }
                            showInsertSheet = false
                        }
                    )
                    InsertMenuRow(
                        icon = Icons.Rounded.Brush,
                        label = "رسم حر",
                        testTag = "note_insert_drawing_btn",
                        onClick = {
                            editingDrawingBlockId = null
                            showInsertSheet = false
                            showDrawingDialog = true
                        }
                    )
                    InsertMenuRow(
                        icon = Icons.Rounded.Image,
                        label = "صورة محلية",
                        testTag = "note_insert_image_btn",
                        onClick = {
                            showInsertSheet = false
                            pendingPickKind = "IMG"
                            if (!storageWarnAlreadyShown) showStorageWarn = true
                            else imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        }
                    )
                    InsertMenuRow(
                        icon = Icons.Rounded.Description,
                        label = "مستند",
                        testTag = "note_insert_doc_btn",
                        onClick = {
                            showInsertSheet = false
                            pendingPickKind = "DOC"
                            if (!storageWarnAlreadyShown) showStorageWarn = true
                            else docPicker.launch(arrayOf("*/*"))
                        }
                    )
                    InsertMenuRow(
                        icon = if (isRecording) Icons.Rounded.Stop else Icons.Rounded.Mic,
                        label = if (isRecording) "إيقاف التسجيل وحفظه" else "تسجيل صوتي",
                        testTag = "note_insert_audio_btn",
                        onClick = {
                            showInsertSheet = false
                            if (!isRecording) {
                                runCatching {
                                    val dir = File(context.filesDir, "notes_audio").apply { mkdirs() }
                                    val f = File(dir, "rec_${System.currentTimeMillis()}.m4a")
                                    val r = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) MediaRecorder(context)
                                    else @Suppress("DEPRECATION") MediaRecorder()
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
                                val path = recordingPath
                                if (path != null && File(path).exists()) {
                                    scope.launch {
                                        val nid = if (persistedNoteId > 0L) persistedNoteId else flushSaveNow()
                                        if (nid > 0L) {
                                            onUpsertAttachment(
                                                NoteAttachmentEntity(
                                                    noteId = nid,
                                                    attachmentType = "AUDIO",
                                                    displayName = "تسجيل صوتي",
                                                    localPath = path,
                                                    sizeBytes = File(path).length()
                                                )
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    )
                }
            },
            confirmButton = { TextButton(onClick = { showInsertSheet = false }) { Text("إغلاق") } }
        )
    }

    // Main Full-Screen MAWAQEET Note Canvas Layout
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(baseBg)
            .imePadding()
            .navigationBarsPadding()
            .testTag(if (isEditing) "note_editor_screen" else "note_view_screen")
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Clean Minimal Top Bar (Back | Checkmark in Edit OR Pencil in View | Pin | Reminder | Overflow)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = {
                        scope.launch {
                            flushSaveNow()
                            onCloseScreen()
                        }
                    },
                    modifier = Modifier.testTag("note_back_btn")
                ) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "رجوع")
                }

                Spacer(Modifier.weight(1f))

                if (isEditing) {
                    IconButton(
                        enabled = undoStack.isNotEmpty(),
                        onClick = {
                            if (undoStack.isNotEmpty()) {
                                redoStack.add(document)
                                document = undoStack.removeAt(undoStack.lastIndex)
                                dirtyRevision++
                            }
                        },
                        modifier = Modifier.focusProperties { canFocus = false }
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = "تراجع")
                    }
                    IconButton(
                        enabled = redoStack.isNotEmpty(),
                        onClick = {
                            if (redoStack.isNotEmpty()) {
                                undoStack.add(document)
                                document = redoStack.removeAt(redoStack.lastIndex)
                                dirtyRevision++
                            }
                        },
                        modifier = Modifier.focusProperties { canFocus = false }
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.Redo, contentDescription = "إعادة")
                    }
                }

                IconButton(
                    onClick = {
                        isPinned = !isPinned
                        dirtyRevision++
                        scope.launch { flushSaveNow() }
                    },
                    modifier = Modifier.testTag("note_pin_btn")
                ) {
                    Icon(
                        Icons.Rounded.PushPin,
                        contentDescription = if (isPinned) "إلغاء التثبيت" else "تثبيت",
                        tint = if (isPinned) tokens.goldText else tokens.secondaryText
                    )
                }

                IconButton(onClick = { showReminderPanel = !showReminderPanel }) {
                    Icon(
                        Icons.Rounded.NotificationsNone,
                        contentDescription = "تذكير",
                        tint = if (reminderEnabled) tokens.goldText else tokens.secondaryText
                    )
                }

                if (isEditing) {
                    IconButton(
                        onClick = { finishEditingToViewMode() },
                        modifier = Modifier.testTag("note_done_check_btn")
                    ) {
                        Icon(Icons.Rounded.Check, contentDescription = "إنهاء التعديل", tint = tokens.goldText)
                    }
                } else {
                    IconButton(
                        onClick = { isEditing = true },
                        modifier = Modifier.testTag("note_edit_pencil_btn")
                    ) {
                        Icon(Icons.Rounded.Edit, contentDescription = "تعديل الملاحظة", tint = tokens.goldText)
                    }
                }

                Box {
                    IconButton(onClick = { showOverflowMenu = true }) {
                        Icon(Icons.Rounded.MoreVert, contentDescription = "خيارات الملاحظة")
                    }
                    DropdownMenu(expanded = showOverflowMenu, onDismissRequest = { showOverflowMenu = false }) {
                        DropdownMenuItem(
                            text = { Text("لون الملاحظة") },
                            leadingIcon = { Icon(Icons.Rounded.Palette, contentDescription = null) },
                            onClick = { showOverflowMenu = false; showColorPanel = !showColorPanel }
                        )
                        DropdownMenuItem(
                            text = { Text("المجلدات والوسوم") },
                            leadingIcon = { Icon(Icons.Rounded.FolderOpen, contentDescription = null) },
                            onClick = { showOverflowMenu = false; showFolderSheet = true }
                        )
                        DropdownMenuItem(
                            text = { Text(if (isLockedState) "إدارة القفل" else "قفل الملاحظة") },
                            leadingIcon = { Icon(Icons.Rounded.Lock, contentDescription = null) },
                            onClick = { showOverflowMenu = false; showLockDialog = true }
                        )
                        DropdownMenuItem(
                            text = { Text("مشاركة") },
                            leadingIcon = { Icon(Icons.Rounded.Share, contentDescription = null) },
                            onClick = {
                                showOverflowMenu = false
                                onShareText(title, document.toPlainTextProjection())
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("تصدير PDF") },
                            leadingIcon = { Icon(Icons.Rounded.PictureAsPdf, contentDescription = null) },
                            onClick = {
                                showOverflowMenu = false
                                onExportPdf(title, document)
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(if (isArchived) "إلغاء الأرشفة" else "أرشفة") },
                            leadingIcon = { Icon(Icons.Rounded.Archive, contentDescription = null) },
                            onClick = {
                                showOverflowMenu = false
                                isArchived = !isArchived
                                scope.launch { flushSaveNow(); onCloseScreen() }
                            }
                        )
                        if (persistedNoteId > 0L) {
                            DropdownMenuItem(
                                text = { Text("نقل إلى السلة", color = tokens.errorColor) },
                                leadingIcon = { Icon(Icons.Rounded.DeleteOutline, contentDescription = null, tint = tokens.errorColor) },
                                onClick = {
                                    showOverflowMenu = false
                                    onTrashNote(persistedNoteId)
                                    onCloseScreen()
                                }
                            )
                        }
                    }
                }
            }

            // Color Strip (collapsible)
            AnimatedVisibility(visible = showColorPanel) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
                ) {
                    items(NOTE_CARD_COLORS) { (k, lbl) ->
                        val col = noteCardTint(k, settings.isDarkMode) ?: MaterialTheme.colorScheme.surface
                        val sel = colorKey == k
                        Surface(
                            shape = CircleShape,
                            color = col,
                            border = BorderStroke(if (sel) 2.5.dp else 1.dp, if (sel) tokens.gold else tokens.cardBorderColor),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .size(34.dp)
                                .clickable {
                                    colorKey = k
                                    dirtyRevision++
                                }
                        ) {}
                    }
                }
            }

            // Optional Reminder Panel (only when toggled)
            AnimatedVisibility(visible = showReminderPanel) {
                MawaqeetCard(
                    contentPadding = 12.dp,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("تذكير الملاحظة", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Switch(checked = reminderEnabled, onCheckedChange = { reminderEnabled = it; dirtyRevision++ })
                        }
                        if (reminderEnabled) {
                            CompactDatePickerField(
                                label = "التاريخ",
                                selectedDate = reminderDate,
                                primaryCalendarSystem = settings.primaryCalendarSystem,
                                hijriOffsetDays = settings.hijriOffset,
                                weekStartDay = settings.weekStartDay,
                                onSelect = { reminderDate = it; dirtyRevision++ },
                                testTag = "note_reminder_date"
                            )
                            OutlinedButton(onClick = { showTimePicker = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                                Icon(Icons.Rounded.Schedule, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("الوقت: ${FormatUtils.ltr("%02d:%02d".format(reminderHour, reminderMinute))}")
                            }
                            SoundPickerField(
                                label = "نغمة التذكير",
                                selectedSoundKey = reminderSoundKey,
                                selectedSoundUri = reminderSoundUri,
                                isAdhan = false,
                                usageCategory = AudioUsageCategory.NOTIFICATION,
                                customSounds = customSounds,
                                onSelect = { k, u -> reminderSoundKey = k; reminderSoundUri = u; dirtyRevision++ },
                                onAddCustomSound = onAddCustomSound,
                                onRemoveCustomSound = onRemoveCustomSound,
                                onRenameCustomSound = onRenameCustomSound,
                                onCheckSoundUsages = onCheckSoundUsages,
                                testTag = "note_reminder_sound_picker"
                            )
                        }
                    }
                }
            }

            // Single Continuous Document Canvas
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 6.dp)
            ) {
                // Optional borderless Title (never mandatory, hidden in view mode when empty!)
                if (isEditing) {
                    BasicTextField(
                        value = title,
                        onValueChange = { title = it; dirtyRevision++ },
                        textStyle = MaterialTheme.typography.headlineSmall.copy(
                            fontFamily = activeFont.roles.primaryHeading,
                            fontWeight = FontWeight.Bold,
                            color = bodyTextColor,
                            textDirection = TextDirection.ContentOrRtl,
                            textAlign = TextAlign.Start
                        ),
                        cursorBrush = SolidColor(tokens.gold),
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 6.dp)
                            .onFocusChanged { if (it.isFocused) activeTableBlockId = null }
                            .testTag("note_title_input"),
                        decorationBox = { inner ->
                            Box(contentAlignment = Alignment.CenterStart) {
                                if (title.isEmpty()) {
                                    Text(
                                        "العنوان",
                                        style = MaterialTheme.typography.headlineSmall.copy(
                                            fontFamily = activeFont.roles.primaryHeading,
                                            fontWeight = FontWeight.Normal
                                        ),
                                        color = tokens.secondaryText.copy(alpha = 0.55f)
                                    )
                                }
                                inner()
                            }
                        }
                    )
                } else if (title.isNotBlank()) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.headlineSmall.copy(
                            fontFamily = activeFont.roles.primaryHeading,
                            fontWeight = FontWeight.Bold,
                            textDirection = TextDirection.ContentOrRtl
                        ),
                        color = bodyTextColor,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 6.dp)
                            .testTag("note_view_title")
                    )
                }

                // Mixed-Content Blocks in EXACT Document Order (Text <-> Inline Table <-> Checklist <-> Drawing)
                document.blocks.forEachIndexed { index, block ->
                    when (block) {
                        is NoteBlock.TextBlock -> {
                            val isOnlyEmptyText = document.blocks.size == 1 && block.text.isEmpty()
                            val isLastBlock = index == document.blocks.lastIndex
                            if (isEditing) {
                                val tfv = textFieldStates[block.id] ?: TextFieldValue(block.text)
                                val spanTransformation = remember(block.spans, bodyTextColor, settings.fontKey) {
                                    VisualTransformation { text ->
                                        TransformedText(
                                            InlineSpanEngine.toAnnotatedString(
                                                text.text,
                                                block.spans,
                                                bodyTextColor,
                                                activeGlobalFontKey = settings.fontKey
                                            ),
                                            OffsetMapping.Identity
                                        )
                                    }
                                }
                                BasicTextField(
                                    value = tfv,
                                    onValueChange = { nextTfv ->
                                        val prevText = tfv.text
                                        textFieldStates[block.id] = nextTfv
                                        activeTextBlockId = block.id
                                        activeTableBlockId = null
                                        if (nextTfv.text != prevText) {
                                            mutateDoc(recordUndo = true) { it.updateTextBlock(block.id, nextTfv.text) }
                                        }
                                    },
                                    textStyle = noteBodyStyle,
                                    cursorBrush = SolidColor(tokens.gold),
                                    visualTransformation = spanTransformation,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = if (isOnlyEmptyText) 260.dp else if (isLastBlock) 140.dp else 36.dp)
                                        .padding(vertical = 4.dp)
                                        .onFocusChanged {
                                            if (it.isFocused) {
                                                activeTextBlockId = block.id
                                                activeTableBlockId = null
                                            }
                                        }
                                        .testTag(if (index == 0) "note_body_input" else "note_text_block_${block.id}"),
                                    decorationBox = { inner ->
                                        Box(contentAlignment = Alignment.TopStart) {
                                            if (block.text.isEmpty() && isOnlyEmptyText) {
                                                Text(
                                                    "ملاحظة...",
                                                    style = noteBodyStyle,
                                                    color = tokens.secondaryText.copy(alpha = 0.55f)
                                                )
                                            } else if (block.text.isEmpty() && isLastBlock) {
                                                Text(
                                                    "تابع الكتابة هنا...",
                                                    style = noteBodyStyle,
                                                    color = tokens.secondaryText.copy(alpha = 0.38f)
                                                )
                                            }
                                            inner()
                                        }
                                    }
                                )
                            } else if (block.text.isNotEmpty()) {
                                val annotated = remember(block.text, block.spans, bodyTextColor, settings.fontKey) {
                                    InlineSpanEngine.toAnnotatedString(
                                        block.text,
                                        block.spans,
                                        bodyTextColor,
                                        activeGlobalFontKey = settings.fontKey
                                    )
                                }
                                Text(
                                    text = annotated,
                                    style = noteBodyStyle,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 4.dp)
                                        .testTag(if (index == 0) "note_view_body" else "note_view_text_${block.id}")
                                )
                            }
                        }

                        is NoteBlock.TableBlock -> {
                            InlineTableBlockView(
                                table = block,
                                isEditing = isEditing,
                                isFocused = activeTableBlockId == block.id,
                                onFocus = { activeTableBlockId = block.id },
                                onCellChange = { r, c, value ->
                                    mutateDoc(recordUndo = false) { it.updateTableCell(block.id, r, c, value) }
                                },
                                onAddRow = { mutateDoc { it.addTableRow(block.id) } },
                                onRemoveRow = { mutateDoc { it.removeTableRow(block.id) } },
                                onAddCol = { mutateDoc { it.addTableColumn(block.id) } },
                                onRemoveCol = { mutateDoc { it.removeTableColumn(block.id) } },
                                onDeleteTable = {
                                    activeTableBlockId = null
                                    mutateDoc { it.removeBlock(block.id) }
                                }
                            )
                        }

                        is NoteBlock.ChecklistBlock -> {
                            InlineChecklistBlockView(
                                block = block,
                                isEditing = isEditing,
                                onChangeItems = { nextItems ->
                                    mutateDoc(recordUndo = false) { doc ->
                                        doc.copy(
                                            blocks = doc.blocks.map { b ->
                                                if (b is NoteBlock.ChecklistBlock && b.id == block.id) b.copy(items = nextItems) else b
                                            }
                                        )
                                    }
                                    if (!isEditing) scope.launch { flushSaveNow() }
                                }
                            )
                        }

                        is NoteBlock.DrawingBlock -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 8.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .border(1.dp, tokens.cardBorderColor, RoundedCornerShape(12.dp))
                                    .background(if (tokens.isDark) MaterialTheme.colorScheme.surfaceContainerLow else Color(0xFFFFFDF9))
                                    .then(
                                        if (isEditing) Modifier.clickable {
                                            editingDrawingBlockId = block.id
                                            showDrawingDialog = true
                                        } else Modifier
                                    )
                            ) {
                                DrawingPreviewCanvas(
                                    strokes = block.strokes,
                                    modifier = Modifier.fillMaxWidth().height(180.dp)
                                )
                                if (isEditing) {
                                    Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.End) {
                                        TextButton(onClick = {
                                            editingDrawingBlockId = block.id
                                            showDrawingDialog = true
                                        }) { Text("تعديل الرسم") }
                                        TextButton(onClick = { mutateDoc { it.removeBlock(block.id) } }) {
                                            Text("حذف", color = tokens.errorColor)
                                        }
                                    }
                                }
                            }
                        }
                        is NoteBlock.ImageBlock -> {
                            val att = imageAttachments.firstOrNull {
                                (block.attachmentId > 0L && it.id == block.attachmentId) || it.localPath == block.localPath
                            }
                            val bmp by produceState<android.graphics.Bitmap?>(initialValue = null, block.localPath) {
                                value = com.example.platform.SafeBitmapLoader.loadDownsampledAsync(
                                    path = block.localPath,
                                    maxWidth = 1024,
                                    maxHeight = 1024
                                )
                            }
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Box(modifier = Modifier.fillMaxWidth()) {
                                    if (bmp != null) {
                                        Image(
                                            bitmap = bmp!!.asImageBitmap(),
                                            contentDescription = block.caption.ifBlank { "صورة مرفقة" },
                                            contentScale = if (block.cropToFill) ContentScale.Crop else ContentScale.Fit,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .heightIn(max = 320.dp)
                                                .clip(RoundedCornerShape(tokens.corners.card))
                                                .graphicsLayer { rotationZ = block.rotationDegrees.toFloat() }
                                        )
                                    } else {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(100.dp)
                                                .clip(RoundedCornerShape(tokens.corners.card))
                                                .background(MaterialTheme.colorScheme.surfaceContainerLow),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                Icons.Rounded.Image,
                                                contentDescription = "صورة",
                                                tint = tokens.secondaryText
                                            )
                                        }
                                    }
                                    if (isEditing) {
                                        IconButton(
                                            onClick = {
                                                mutateDoc { doc ->
                                                    doc.removeBlock(block.id).copy(
                                                        images = doc.images.filterNot { im ->
                                                            im.localPath == block.localPath ||
                                                                (block.attachmentId > 0L && im.attachmentId == block.attachmentId)
                                                        }
                                                    )
                                                }
                                                if (att != null) {
                                                    LocalMediaStorage.deleteLocalFile(att.localPath)
                                                    onDeleteAttachment(att)
                                                }
                                            },
                                            modifier = Modifier.align(Alignment.TopEnd)
                                        ) {
                                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "حذف الصورة", tint = tokens.errorColor)
                                        }
                                    }
                                }
                                if (isEditing) {
                                    OutlinedTextField(
                                        value = block.caption,
                                        onValueChange = { nextCap ->
                                            mutateDoc(recordUndo = false) { doc ->
                                                doc.updateImageBlock(block.id) { it.copy(caption = nextCap) }
                                            }
                                        },
                                        placeholder = { Text("تعليق اختياري للصورة") },
                                        singleLine = true,
                                        textStyle = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                } else if (block.caption.isNotBlank()) {
                                    Text(
                                        text = block.caption,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = tokens.secondaryText,
                                        modifier = Modifier.padding(horizontal = 4.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // Legacy Images not yet migrated to inline ImageBlocks (safe off-UI downsampled decode)
                val inlineImagePaths = remember(document.blocks) {
                    document.blocks.filterIsInstance<NoteBlock.ImageBlock>().map { it.localPath }.toSet()
                }
                val inlineImageAttIds = remember(document.blocks) {
                    document.blocks.filterIsInstance<NoteBlock.ImageBlock>()
                        .mapNotNull { it.attachmentId.takeIf { id -> id > 0L } }.toSet()
                }
                val orderedImgs = document.images
                    .sortedBy { it.orderIndex }
                    .filterNot { it.localPath in inlineImagePaths || it.attachmentId in inlineImageAttIds }
                orderedImgs.forEach { imgMeta ->
                    val att = imageAttachments.firstOrNull { it.id == imgMeta.attachmentId }
                    val bmp by produceState<android.graphics.Bitmap?>(initialValue = null, imgMeta.localPath) {
                        value = com.example.platform.SafeBitmapLoader.loadDownsampledAsync(
                            path = imgMeta.localPath,
                            maxWidth = 1024,
                            maxHeight = 1024
                        )
                    }
                    if (bmp != null) {
                        Box(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                            Image(
                                bitmap = bmp!!.asImageBitmap(),
                                contentDescription = "صورة مرفقة",
                                contentScale = if (imgMeta.cropToFill) ContentScale.Crop else ContentScale.Fit,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 260.dp)
                                    .clip(RoundedCornerShape(tokens.corners.card))
                                    .graphicsLayer { rotationZ = imgMeta.rotationDegrees.toFloat() }
                            )
                            if (isEditing) {
                                IconButton(
                                    onClick = {
                                        mutateDoc { it.copy(images = it.images.filterNot { im -> im.attachmentId == imgMeta.attachmentId }) }
                                        if (att != null) {
                                            LocalMediaStorage.deleteLocalFile(att.localPath)
                                            onDeleteAttachment(att)
                                        }
                                    },
                                    modifier = Modifier.align(Alignment.TopEnd)
                                ) {
                                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "حذف الصورة", tint = tokens.errorColor)
                                }
                            }
                        }
                    }
                }

                // Audio & Document attachments (lifecycle-safe MediaPlayer release)
                var activeAudioPlayer by remember { mutableStateOf<MediaPlayer?>(null) }
                var playingAudioPath by remember { mutableStateOf<String?>(null) }
                DisposableEffect(Unit) {
                    onDispose {
                        runCatching { activeAudioPlayer?.stop() }
                        runCatching { activeAudioPlayer?.release() }
                        activeAudioPlayer = null
                        playingAudioPath = null
                    }
                }
                val otherAttachments = attachments.filter { it.attachmentType != "IMAGE" }
                otherAttachments.forEach { a ->
                    MawaqeetCard(contentPadding = 10.dp, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                if (a.attachmentType == "AUDIO") Icons.Rounded.GraphicEq else Icons.Rounded.Description,
                                contentDescription = null,
                                tint = tokens.goldText,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(a.displayName, modifier = Modifier.weight(1f), maxLines = 1)
                            if (a.attachmentType == "AUDIO") {
                                val isPlayingThis = playingAudioPath == a.localPath
                                IconButton(onClick = {
                                    runCatching { activeAudioPlayer?.stop() }
                                    runCatching { activeAudioPlayer?.release() }
                                    activeAudioPlayer = null
                                    if (isPlayingThis) {
                                        playingAudioPath = null
                                    } else {
                                        runCatching {
                                            val mp = MediaPlayer().apply {
                                                setDataSource(a.localPath)
                                                setOnCompletionListener {
                                                    runCatching { release() }
                                                    if (playingAudioPath == a.localPath) {
                                                        activeAudioPlayer = null
                                                        playingAudioPath = null
                                                    }
                                                }
                                                prepare()
                                                start()
                                            }
                                            activeAudioPlayer = mp
                                            playingAudioPath = a.localPath
                                        }.onFailure {
                                            playingAudioPath = null
                                        }
                                    }
                                }) {
                                    Icon(
                                        if (isPlayingThis) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                                        contentDescription = if (isPlayingThis) "إيقاف" else "تشغيل"
                                    )
                                }
                            }
                            if (isEditing) {
                                IconButton(onClick = {
                                    if (playingAudioPath == a.localPath) {
                                        runCatching { activeAudioPlayer?.stop() }
                                        runCatching { activeAudioPlayer?.release() }
                                        activeAudioPlayer = null
                                        playingAudioPath = null
                                    }
                                    LocalMediaStorage.deleteLocalFile(a.localPath)
                                    onDeleteAttachment(a)
                                }) {
                                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "حذف", tint = tokens.errorColor)
                                }
                            }
                        }
                    }
                }

                // Subtle labels/reminder metadata chips at bottom of content
                if (reminderEnabled || selectedLabelIds.isNotEmpty() || selectedFolderIds.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (reminderEnabled) {
                            item {
                                val remEpoch = reminderDate.atTime(LocalTime.of(reminderHour, reminderMinute)).atZone(zone).toInstant().toEpochMilli()
                                AssistChip(
                                    onClick = { showReminderPanel = true },
                                    leadingIcon = { Icon(Icons.Rounded.NotificationsActive, contentDescription = null, modifier = Modifier.size(16.dp), tint = tokens.goldText) },
                                    label = { Text(FormatUtils.formatDateShortAr(remEpoch, settings.timeZoneId)) },
                                    modifier = Modifier.heightIn(min = 48.dp)
                                )
                            }
                        }
                        items(folders.filter { it.id in selectedFolderIds }) { f ->
                            AssistChip(onClick = { showFolderSheet = true }, label = { Text(f.name) }, modifier = Modifier.heightIn(min = 48.dp))
                        }
                        items(labels.filter { it.id in selectedLabelIds }) { l ->
                            AssistChip(onClick = { showFolderSheet = true }, label = { Text("#${l.name}") }, modifier = Modifier.heightIn(min = 48.dp))
                        }
                    }
                }

                Spacer(Modifier.height(24.dp))
            }

            // Contextual Text Formatting Toolbar — appears ONLY when text is actively selected!
            ContextualFormattingToolbar(
                visible = hasTextSelection,
                activeStyles = activeStyles,
                noteDefaultFontKey = settings.fontKey,
                formatToolbarConfig = formatToolbarConfig,
                onToggleFormat = { toggle ->
                    val bId = activeTextBlockId ?: return@ContextualFormattingToolbar
                    val tfv = textFieldStates[bId] ?: return@ContextualFormattingToolbar
                    if (!tfv.selection.collapsed) {
                        mutateDoc { it.applyFormatToggle(bId, tfv.selection.min, tfv.selection.max, toggle) }
                        textFieldStates[bId] = tfv
                    }
                },
                onSelectColor = { hex ->
                    val bId = activeTextBlockId ?: return@ContextualFormattingToolbar
                    val tfv = textFieldStates[bId] ?: return@ContextualFormattingToolbar
                    if (!tfv.selection.collapsed) {
                        mutateDoc { it.applyColor(bId, tfv.selection.min, tfv.selection.max, hex) }
                        textFieldStates[bId] = tfv
                    }
                },
                onSelectHighlight = { hex ->
                    val bId = activeTextBlockId ?: return@ContextualFormattingToolbar
                    val tfv = textFieldStates[bId] ?: return@ContextualFormattingToolbar
                    if (!tfv.selection.collapsed) {
                        mutateDoc { it.applyHighlight(bId, tfv.selection.min, tfv.selection.max, hex) }
                        textFieldStates[bId] = tfv
                    }
                },
                onAdjustFontSize = { delta ->
                    val bId = activeTextBlockId ?: return@ContextualFormattingToolbar
                    val tfv = textFieldStates[bId] ?: return@ContextualFormattingToolbar
                    if (!tfv.selection.collapsed) {
                        mutateDoc { it.applyFontSizeDelta(bId, tfv.selection.min, tfv.selection.max, delta) }
                        textFieldStates[bId] = tfv
                    }
                },
                onSelectHeading = { level ->
                    val bId = activeTextBlockId ?: return@ContextualFormattingToolbar
                    val tfv = textFieldStates[bId] ?: return@ContextualFormattingToolbar
                    if (!tfv.selection.collapsed) {
                        mutateDoc { it.applyHeading(bId, tfv.selection.min, tfv.selection.max, level) }
                        textFieldStates[bId] = tfv
                    }
                },
                onSelectFontWeight = { weight ->
                    val bId = activeTextBlockId ?: return@ContextualFormattingToolbar
                    val tfv = textFieldStates[bId] ?: return@ContextualFormattingToolbar
                    if (!tfv.selection.collapsed) {
                        mutateDoc { it.applySpanFontWeight(bId, tfv.selection.min, tfv.selection.max, weight) }
                        textFieldStates[bId] = tfv
                    }
                },
                onOpenCustomize = {
                    toolbarCustomizeTab = NoteToolbarGroup.FORMAT
                    showToolbarCustomizeDialog = true
                },
                onClearSelectionDone = {
                    val bId = activeTextBlockId ?: return@ContextualFormattingToolbar
                    textFieldStates[bId]?.let { tfv ->
                        textFieldStates[bId] = tfv.copy(selection = TextRange(tfv.selection.end))
                    }
                }
            )

            // Customizable & Reorderable MAWAQEET Note Bottom Utility Bar
            if (isEditing && !hasTextSelection) {
                val enabledUtilityItems = remember(utilityToolbarConfig) {
                    utilityToolbarConfig.filter { it.enabled }.map { it.item }
                }
                Surface(
                    color = baseBg,
                    tonalElevation = 1.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(width = 0.5.dp, color = tokens.cardBorderColor)
                            .padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        enabledUtilityItems.forEach { utilItem ->
                            when (utilItem) {
                                NoteToolbarItem.INSERT -> IconButton(
                                    onClick = { showInsertSheet = true },
                                    modifier = Modifier
                                        .focusProperties { canFocus = false }
                                        .testTag("note_editor_insert_btn")
                                ) {
                                    Icon(Icons.Rounded.AddBox, contentDescription = "إدراج", tint = MaterialTheme.colorScheme.onSurface)
                                }
                                NoteToolbarItem.COLOR -> IconButton(
                                    onClick = { showColorPanel = !showColorPanel },
                                    modifier = Modifier.focusProperties { canFocus = false }
                                ) {
                                    Icon(Icons.Rounded.Palette, contentDescription = "لون الملاحظة", tint = MaterialTheme.colorScheme.onSurface)
                                }
                                NoteToolbarItem.TABLE -> IconButton(
                                    onClick = {
                                        val targetId = activeTextBlockId ?: document.blocks.filterIsInstance<NoteBlock.TextBlock>().lastOrNull()?.id
                                        val cursor = targetId?.let { textFieldStates[it]?.selection?.start } ?: Int.MAX_VALUE
                                        val (nextDoc, table) = document.insertTableAtCursor(targetId, cursor, rows = 2, cols = 2)
                                        pushUndo(document)
                                        document = nextDoc
                                        activeTableBlockId = table.id
                                        dirtyRevision++
                                    },
                                    modifier = Modifier
                                        .focusProperties { canFocus = false }
                                        .testTag("note_quick_table_btn")
                                ) {
                                    Icon(Icons.Rounded.TableChart, contentDescription = "إدراج جدول عند المؤشر", tint = MaterialTheme.colorScheme.onSurface)
                                }
                                else -> Unit
                            }
                        }
                        IconButton(
                            onClick = {
                                toolbarCustomizeTab = NoteToolbarGroup.UTILITY
                                showToolbarCustomizeDialog = true
                            },
                            modifier = Modifier
                                .focusProperties { canFocus = false }
                                .testTag("note_toolbar_customize_btn")
                        ) {
                            Icon(Icons.Rounded.Tune, contentDescription = "تخصيص وترتيب شريط الأدوات", tint = tokens.goldText)
                        }
                        Spacer(Modifier.weight(1f))
                        if (autoSaveStatus != null) {
                            Text(
                                autoSaveStatus!!,
                                style = MaterialTheme.typography.labelSmall,
                                color = tokens.secondaryText,
                                modifier = Modifier.padding(horizontal = 10.dp).testTag("note_autosave_status")
                            )
                        }
                        if (isRecording) {
                            Text(
                                "● تسجيل...",
                                style = MaterialTheme.typography.labelSmall,
                                color = tokens.errorColor,
                                modifier = Modifier.padding(end = 10.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InsertMenuRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    testTag: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 10.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(icon, contentDescription = null, tint = LocalMawaqeetTokens.current.goldText, modifier = Modifier.size(22.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}
