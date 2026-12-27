package com.example.ui.screens.notes

import android.graphics.BitmapFactory
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.FormatAlignLeft
import androidx.compose.material.icons.automirrored.rounded.FormatAlignRight
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.*
import com.example.platform.LocalCrypto
import com.example.platform.LocalMediaStorage
import com.example.ui.components.MawaqeetCard
import com.example.ui.components.mawaqeetBottomClearance
import com.example.ui.theme.AppBackgroundPresets
import com.example.ui.theme.AppFontOption
import com.example.ui.theme.LocalMawaqeetTokens
import kotlinx.coroutines.delay
import java.io.File

private const val RICH_NOTE_LOCK_WARNING =
    "تنبيه مهم: لا يمكن استعادة الملاحظة المقفلة إذا نسيت كلمة المرور لأنها مشفرة محلياً فقط."

private val NOTE_TEXT_COLORS = listOf(
    "" to "تلقائي",
    "FF4E2C1E" to "بني داكن",
    "FFC69136" to "ذهبي",
    "FF1E56A0" to "أزرق",
    "FF1E6F4A" to "أخضر",
    "FFB3261E" to "أحمر",
    "FFF3ECE4" to "عاجي"
)

private val NOTE_HIGHLIGHT_COLORS = listOf(
    "" to "بلا تمييز",
    "55FFE082" to "أصفر",
    "55A5D6A7" to "أخضر",
    "5590CAF9" to "أزرق",
    "55EF9A9A" to "وردي"
)

@Composable
internal fun NoteRichEditorScreen(
    existing: NoteEntity?,
    attachments: List<NoteAttachmentEntity>,
    folders: List<NoteFolderEntity>,
    labels: List<NoteLabelEntity>,
    selectedFolderIds: Set<Long>,
    selectedLabelIds: Set<Long>,
    storageWarnAlreadyShown: Boolean,
    onMarkStorageWarnShown: () -> Unit,
    onSave: (NoteEntity, Boolean) -> Unit,
    onCancel: () -> Unit,
    onToggleFolder: (Long, Boolean) -> Unit,
    onToggleLabel: (Long, Boolean) -> Unit,
    onUpsertAttachment: (NoteAttachmentEntity) -> Unit,
    onDeleteAttachment: (NoteAttachmentEntity) -> Unit,
    onShareText: (String, String) -> Unit,
    onExportPdf: (String, String) -> Unit
) {
    BackHandler { onCancel() }
    val context = LocalContext.current
    val tokens = LocalMawaqeetTokens.current

    var title by remember { mutableStateOf(existing?.title ?: "") }
    var content by remember { mutableStateOf(existing?.content ?: "") }
    var meta by remember { mutableStateOf(NoteRichMetadata.fromJson(existing?.richSpansJson)) }
    var isPinned by remember { mutableStateOf(existing?.isPinned ?: false) }
    var isArchived by remember { mutableStateOf(existing?.isArchived ?: false) }
    var tableRows by remember {
        mutableStateOf(
            if (existing?.tableJson.isNullOrBlank()) listOf<List<String>>()
            else existing!!.tableJson.split("\n").map { it.split("|") }
        )
    }

    // Undo / Redo history for body text
    val undoStack = remember { mutableStateListOf<String>() }
    val redoStack = remember { mutableStateListOf<String>() }
    fun updateBody(next: String) {
        if (next != content) {
            undoStack.add(content)
            if (undoStack.size > 40) undoStack.removeAt(0)
            redoStack.clear()
            content = next
        }
    }

    var showStylePanel by remember { mutableStateOf(false) }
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
    var autoSaveLabel by remember { mutableStateOf<String?>(null) }

    fun buildCurrentEntity(lockPwd: String? = null): NoteEntity {
        val tblStr = tableRows.joinToString("\n") { it.joinToString("|") }
        val cipher = if (isLockedState && !lockPwd.isNullOrBlank() && pendingLockSalt != null) {
            LocalCrypto.encryptText(content, lockPwd, pendingLockSalt!!)
        } else existing?.lockedCipherText
        val savedContent = if (isLockedState) "" else content
        return (existing ?: NoteEntity(title = title.trim(), content = savedContent)).copy(
            title = title.trim(),
            content = savedContent,
            richSpansJson = meta.toJson(),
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
    }

    // Debounced auto-save for existing unlocked notes
    LaunchedEffect(title, content, meta, tableRows, isPinned, isArchived) {
        if (existing != null && existing.id > 0L && !isLockedState && (title.isNotBlank() || content.isNotBlank())) {
            delay(1_200L)
            onSave(buildCurrentEntity(), false)
            autoSaveLabel = "تم الحفظ تلقائياً"
        }
    }

    // Keep image metadata synchronized with image attachments
    val imageAttachments = remember(attachments) { attachments.filter { it.attachmentType == "IMAGE" } }
    LaunchedEffect(imageAttachments) {
        val existingById = meta.images.associateBy { it.attachmentId }
        val synced = imageAttachments.mapIndexed { idx, att ->
            existingById[att.id]?.copy(localPath = att.localPath)
                ?: NoteRichImageMeta(attachmentId = att.id, localPath = att.localPath, orderIndex = idx)
        }
        if (synced != meta.images) {
            meta = meta.copy(images = synced)
        }
    }

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        val nid = existing?.id ?: 0L
        if (uri != null && nid > 0L) {
            LocalMediaStorage.copyUriToPrivateDir(context, uri, "notes", "img_${System.currentTimeMillis()}")?.let { path ->
                onUpsertAttachment(
                    NoteAttachmentEntity(
                        noteId = nid,
                        attachmentType = "IMAGE",
                        displayName = File(path).name,
                        localPath = path,
                        sizeBytes = File(path).length()
                    )
                )
            }
        }
    }
    val docPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        val nid = existing?.id ?: 0L
        if (uri != null && nid > 0L) {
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

    if (showLockDialog) {
        AlertDialog(
            onDismissRequest = { showLockDialog = false },
            shape = RoundedCornerShape(tokens.corners.hero),
            title = { Text("قفل الملاحظة بكلمة مرور") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    MawaqeetCard(tintColor = tokens.goldContainer, contentPadding = 10.dp) {
                        Text(RICH_NOTE_LOCK_WARNING, style = MaterialTheme.typography.bodySmall, color = tokens.onGoldContainer, fontWeight = FontWeight.Bold)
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
                    listOf("HIDDEN" to "مخفية كلياً", "TITLE_ONLY" to "العنوان وأيقونة قفل", "ANONYMOUS" to "بطاقة مجهولة").forEach { (k, lbl) ->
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
        val canvasBg = MaterialTheme.colorScheme.surfaceContainerLowest
        val inkColor = MaterialTheme.colorScheme.onSurface
        AlertDialog(
            onDismissRequest = { showDrawingPad = false },
            shape = RoundedCornerShape(tokens.corners.hero),
            title = { Text("لوحة الرسم الحر") },
            text = {
                Column {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(220.dp)
                            .clip(RoundedCornerShape(tokens.corners.small))
                            .background(canvasBg)
                            .border(1.dp, tokens.cardBorderColor, RoundedCornerShape(tokens.corners.small))
                            .pointerInput(Unit) {
                                detectDragGestures(
                                    onDragStart = { offset -> drawPath.moveTo(offset.x, offset.y); version++ },
                                    onDrag = { change, _ -> drawPath.lineTo(change.position.x, change.position.y); version++ }
                                )
                            }
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            version.let { drawPath(drawPath, color = inkColor, style = Stroke(width = 6f)) }
                        }
                    }
                    TextButton(onClick = { drawPath = Path(); version++ }) { Text("مسح اللوحة") }
                }
            },
            confirmButton = { Button(onClick = { showDrawingPad = false }) { Text("تم") } }
        )
    }

    val activeFont = remember(meta.fontKey) { AppFontOption.fromKey(meta.fontKey) }
    val headingBoost = when (meta.heading) {
        "H1" -> 8f
        "H2" -> 5f
        "H3" -> 2.5f
        else -> 0f
    }
    val effectiveTextColor = AppBackgroundPresets.parseHexOrNull(meta.textColorHex) ?: MaterialTheme.colorScheme.onSurface
    val effectiveHighlight = AppBackgroundPresets.parseHexOrNull(meta.highlightHex) ?: Color.Transparent
    val effectiveAlign = when (meta.alignment) {
        "CENTER" -> TextAlign.Center
        "END" -> TextAlign.End
        "JUSTIFY" -> TextAlign.Justify
        else -> TextAlign.Start
    }
    val combinedDecoration = when {
        meta.isUnderline && meta.isStrike -> TextDecoration.combine(listOf(TextDecoration.Underline, TextDecoration.LineThrough))
        meta.isUnderline -> TextDecoration.Underline
        meta.isStrike -> TextDecoration.LineThrough
        else -> TextDecoration.None
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = tokens.spacing.screenPadding)
            .padding(bottom = mawaqeetBottomClearance(extra = 16.dp)),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Top Document Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onCancel) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "رجوع")
            }
            if (autoSaveLabel != null) {
                Text(autoSaveLabel!!, style = MaterialTheme.typography.labelSmall, color = tokens.goldText)
            }
            Row {
                IconButton(enabled = undoStack.isNotEmpty(), onClick = {
                    if (undoStack.isNotEmpty()) {
                        redoStack.add(content)
                        content = undoStack.removeAt(undoStack.lastIndex)
                    }
                }) { Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = "تراجع") }
                IconButton(enabled = redoStack.isNotEmpty(), onClick = {
                    if (redoStack.isNotEmpty()) {
                        undoStack.add(content)
                        content = redoStack.removeAt(redoStack.lastIndex)
                    }
                }) { Icon(Icons.AutoMirrored.Rounded.Redo, contentDescription = "إعادة") }
                IconButton(onClick = { isPinned = !isPinned }) {
                    Icon(Icons.Rounded.PushPin, contentDescription = "تثبيت", tint = if (isPinned) tokens.goldText else tokens.secondaryText)
                }
                IconButton(onClick = { showLockDialog = true }) {
                    Icon(Icons.Rounded.Lock, contentDescription = "قفل", tint = if (isLockedState) tokens.goldText else tokens.secondaryText)
                }
                IconButton(onClick = { onShareText(title, content) }) { Icon(Icons.Rounded.Share, contentDescription = "مشاركة") }
                IconButton(onClick = { onExportPdf(title, content) }) { Icon(Icons.Rounded.PictureAsPdf, contentDescription = "تصدير PDF") }
            }
        }

        // Document Title
        OutlinedTextField(
            value = title,
            onValueChange = { title = it; autoSaveLabel = null },
            placeholder = { Text("عنوان المستند...", style = MaterialTheme.typography.titleLarge) },
            textStyle = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold, fontFamily = activeFont.roles.primaryHeading),
            singleLine = true,
            shape = RoundedCornerShape(tokens.corners.medium),
            modifier = Modifier.fillMaxWidth().testTag("note_title_input")
        )

        // Rich Text Toolbar Row
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            item { FilterChip(selected = meta.isBold, onClick = { meta = meta.copy(isBold = !meta.isBold) }, label = { Text("B", fontWeight = FontWeight.Bold) }, modifier = Modifier.heightIn(min = 48.dp)) }
            item { FilterChip(selected = meta.isItalic, onClick = { meta = meta.copy(isItalic = !meta.isItalic) }, label = { Text("I", fontStyle = FontStyle.Italic) }, modifier = Modifier.heightIn(min = 48.dp)) }
            item { FilterChip(selected = meta.isUnderline, onClick = { meta = meta.copy(isUnderline = !meta.isUnderline) }, label = { Text("U", textDecoration = TextDecoration.Underline) }, modifier = Modifier.heightIn(min = 48.dp)) }
            item { FilterChip(selected = meta.isStrike, onClick = { meta = meta.copy(isStrike = !meta.isStrike) }, label = { Text("S", textDecoration = TextDecoration.LineThrough) }, modifier = Modifier.heightIn(min = 48.dp)) }
            item {
                FilterChip(
                    selected = showStylePanel,
                    onClick = { showStylePanel = !showStylePanel },
                    label = { Text("تنسيق الخط والألوان") },
                    leadingIcon = { Icon(Icons.Rounded.TextFormat, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    modifier = Modifier.heightIn(min = 48.dp)
                )
            }
            item { AssistChip(onClick = { updateBody(NoteListHelper.appendListItem(content, "BULLET")) }, label = { Text("• قائمة") }, modifier = Modifier.heightIn(min = 48.dp)) }
            item { AssistChip(onClick = { updateBody(NoteListHelper.appendListItem(content, "NUMBERED")) }, label = { Text("1. مرقّمة") }, modifier = Modifier.heightIn(min = 48.dp)) }
            item { AssistChip(onClick = { updateBody(NoteListHelper.appendListItem(content, "CHECKLIST")) }, label = { Text("☐ مهام") }, modifier = Modifier.heightIn(min = 48.dp)) }
            item { AssistChip(onClick = { tableRows = tableRows + listOf(listOf("", "")) }, label = { Text("+ جدول") }, modifier = Modifier.heightIn(min = 48.dp)) }
            item { AssistChip(onClick = { showDrawingPad = true }, label = { Text("رسم حر") }, modifier = Modifier.heightIn(min = 48.dp)) }
            item {
                AssistChip(
                    onClick = {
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
                    },
                    label = { Text(if (isRecording) "إيقاف التسجيل" else "صوت") },
                    modifier = Modifier.heightIn(min = 48.dp)
                )
            }
            if ((existing?.id ?: 0L) > 0L) {
                item {
                    AssistChip(
                        onClick = {
                            pendingPickKind = "IMG"
                            if (!storageWarnAlreadyShown) showStorageWarn = true
                            else imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        },
                        label = { Text("+ صورة") },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("note_add_image_btn")
                    )
                }
                item {
                    AssistChip(
                        onClick = {
                            pendingPickKind = "DOC"
                            if (!storageWarnAlreadyShown) showStorageWarn = true
                            else docPicker.launch(arrayOf("*/*"))
                        },
                        label = { Text("مستند") },
                        modifier = Modifier.heightIn(min = 48.dp)
                    )
                }
            }
        }

        // Expandable Typography, Heading, Alignment & Color Controls
        if (showStylePanel) {
            MawaqeetCard(contentPadding = 12.dp) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("حجم الخط: ${meta.fontSizeSp.toInt()} sp", style = MaterialTheme.typography.labelMedium)
                    Slider(
                        value = meta.fontSizeSp,
                        onValueChange = { meta = meta.copy(fontSizeSp = it) },
                        valueRange = 12f..28f
                    )
                    Text("العنوان / النمط", style = MaterialTheme.typography.labelMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("BODY" to "نص عادي", "H1" to "عنوان 1", "H2" to "عنوان 2", "H3" to "عنوان 3").forEach { (k, lbl) ->
                            FilterChip(selected = meta.heading == k, onClick = { meta = meta.copy(heading = k) }, label = { Text(lbl, maxLines = 1) }, modifier = Modifier.weight(1f).heightIn(min = 48.dp))
                        }
                    }
                    Text("المحاذاة", style = MaterialTheme.typography.labelMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("START" to "بداية", "CENTER" to "وسط", "END" to "نهاية", "JUSTIFY" to "ضبط").forEach { (k, lbl) ->
                            FilterChip(selected = meta.alignment == k, onClick = { meta = meta.copy(alignment = k) }, label = { Text(lbl, maxLines = 1) }, modifier = Modifier.weight(1f).heightIn(min = 48.dp))
                        }
                    }
                    Text("الخط", style = MaterialTheme.typography.labelMedium)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(AppFontOption.entries) { f ->
                            FilterChip(selected = meta.fontKey == f.key, onClick = { meta = meta.copy(fontKey = f.key) }, label = { Text(f.labelAr, maxLines = 1) }, modifier = Modifier.heightIn(min = 48.dp))
                        }
                    }
                    Text("لون النص", style = MaterialTheme.typography.labelMedium)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(NOTE_TEXT_COLORS) { (hex, lbl) ->
                            val selected = meta.textColorHex == hex
                            val c = AppBackgroundPresets.parseHexOrNull(hex) ?: MaterialTheme.colorScheme.onSurface
                            Box(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .size(30.dp)
                                    .clip(CircleShape)
                                    .background(c)
                                    .border(if (selected) 2.5.dp else 1.dp, if (selected) tokens.gold else tokens.cardBorderColor, CircleShape)
                                    .clickable { meta = meta.copy(textColorHex = hex) }
                            )
                        }
                    }
                    Text("لون التمييز (Highlight)", style = MaterialTheme.typography.labelMedium)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(NOTE_HIGHLIGHT_COLORS) { (hex, lbl) ->
                            val selected = meta.highlightHex == hex
                            val c = AppBackgroundPresets.parseHexOrNull(hex) ?: Color.Transparent
                            Box(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .size(30.dp)
                                    .clip(CircleShape)
                                    .background(c)
                                    .border(if (selected) 2.5.dp else 1.dp, if (selected) tokens.gold else tokens.cardBorderColor, CircleShape)
                                    .clickable { meta = meta.copy(highlightHex = hex) }
                            )
                        }
                    }
                    Text("تباعد الأسطر: ${meta.paragraphSpacingSp.toInt()} sp", style = MaterialTheme.typography.labelMedium)
                    Slider(
                        value = meta.paragraphSpacingSp,
                        onValueChange = { meta = meta.copy(paragraphSpacingSp = it) },
                        valueRange = 0f..18f
                    )
                }
            }
        }

        // Scrollable Full-Page Document Body
        OutlinedTextField(
            value = content,
            onValueChange = { updateBody(it); autoSaveLabel = null },
            placeholder = { Text("اكتب محتوى المستند هنا...") },
            textStyle = LocalTextStyle.current.copy(
                fontFamily = if (meta.isBold || meta.heading != "BODY") activeFont.roles.primaryHeading else activeFont.roles.body,
                fontWeight = if (meta.isBold || meta.heading != "BODY") FontWeight.Bold else FontWeight.Normal,
                fontStyle = if (meta.isItalic) FontStyle.Italic else FontStyle.Normal,
                fontSize = (meta.fontSizeSp + headingBoost).sp,
                lineHeight = (meta.fontSizeSp + headingBoost + meta.paragraphSpacingSp + 4f).sp,
                color = effectiveTextColor,
                background = effectiveHighlight,
                textAlign = effectiveAlign,
                textDecoration = combinedDecoration
            ),
            minLines = 10,
            shape = RoundedCornerShape(tokens.corners.medium),
            modifier = Modifier.fillMaxWidth().testTag("note_body_input")
        )

        // Inline Image Display with Resize / Crop / Rotate / Reorder / Delete
        val orderedImgs = meta.images.sortedBy { it.orderIndex }
        if (orderedImgs.isNotEmpty()) {
            Text("الصور المضمنة (${orderedImgs.size})", style = MaterialTheme.typography.labelLarge)
            orderedImgs.forEachIndexed { idx, imgMeta ->
                val att = imageAttachments.firstOrNull { it.id == imgMeta.attachmentId }
                val bmp = remember(imgMeta.localPath) {
                    runCatching {
                        val f = File(imgMeta.localPath)
                        if (f.exists()) BitmapFactory.decodeFile(f.absolutePath) else null
                    }.getOrNull()
                }
                MawaqeetCard(contentPadding = 10.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (bmp != null) {
                            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = att?.displayName ?: "صورة مضمنة",
                                    contentScale = if (imgMeta.cropToFill) ContentScale.Crop else ContentScale.Fit,
                                    modifier = Modifier
                                        .fillMaxWidth(imgMeta.widthPercent.coerceIn(0.35f, 1.0f))
                                        .heightIn(max = 260.dp)
                                        .clip(RoundedCornerShape(tokens.corners.small))
                                        .graphicsLayer { rotationZ = imgMeta.rotationDegrees.toFloat() }
                                )
                            }
                        } else {
                            Text("تعذر عرض ملف الصورة المحلي.", style = MaterialTheme.typography.bodySmall, color = tokens.secondaryText)
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("الحجم: ${(imgMeta.widthPercent * 100).toInt()}%", style = MaterialTheme.typography.labelSmall)
                            Row {
                                IconButton(onClick = {
                                    meta = meta.copy(images = meta.images.map {
                                        if (it.attachmentId == imgMeta.attachmentId) it.copy(cropToFill = !it.cropToFill) else it
                                    })
                                }) { Icon(Icons.Rounded.Crop, contentDescription = "تبديل القص") }
                                IconButton(onClick = {
                                    meta = meta.copy(images = meta.images.map {
                                        if (it.attachmentId == imgMeta.attachmentId) it.copy(rotationDegrees = (it.rotationDegrees + 90) % 360) else it
                                    })
                                }) { Icon(Icons.Rounded.Rotate90DegreesCw, contentDescription = "تدوير") }
                                IconButton(enabled = idx > 0, onClick = {
                                    val list = orderedImgs.toMutableList()
                                    val prev = list[idx - 1]; list[idx - 1] = list[idx]; list[idx] = prev
                                    meta = meta.copy(images = list.mapIndexed { i, m -> m.copy(orderIndex = i) })
                                }) { Icon(Icons.Rounded.ArrowUpward, contentDescription = "تحريك لأعلى") }
                                IconButton(enabled = idx < orderedImgs.lastIndex, onClick = {
                                    val list = orderedImgs.toMutableList()
                                    val next = list[idx + 1]; list[idx + 1] = list[idx]; list[idx] = next
                                    meta = meta.copy(images = list.mapIndexed { i, m -> m.copy(orderIndex = i) })
                                }) { Icon(Icons.Rounded.ArrowDownward, contentDescription = "تحريك لأسفل") }
                                IconButton(onClick = {
                                    meta = meta.copy(images = meta.images.filterNot { it.attachmentId == imgMeta.attachmentId })
                                    if (att != null) {
                                        LocalMediaStorage.deleteLocalFile(att.localPath)
                                        onDeleteAttachment(att)
                                    }
                                }) { Icon(Icons.Rounded.DeleteOutline, contentDescription = "حذف الصورة", tint = tokens.errorColor) }
                            }
                        }
                        Slider(
                            value = imgMeta.widthPercent,
                            onValueChange = { w ->
                                meta = meta.copy(images = meta.images.map {
                                    if (it.attachmentId == imgMeta.attachmentId) it.copy(widthPercent = w) else it
                                })
                            },
                            valueRange = 0.35f..1.0f
                        )
                    }
                }
            }
        }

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

        // Non-image Attachments (Audio / Document)
        val otherAttachments = attachments.filter { it.attachmentType != "IMAGE" }
        if (otherAttachments.isNotEmpty()) {
            MawaqeetCard(contentPadding = 10.dp) {
                Text("المرفقات (${otherAttachments.size})", style = MaterialTheme.typography.labelLarge)
                otherAttachments.forEach { a ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${a.attachmentType}: ${a.displayName}", modifier = Modifier.weight(1f), maxLines = 1)
                        if (a.attachmentType == "AUDIO") {
                            IconButton(onClick = { runCatching { MediaPlayer().apply { setDataSource(a.localPath); prepare(); start() } } }) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = "تشغيل")
                            }
                        }
                        IconButton(onClick = {
                            LocalMediaStorage.deleteLocalFile(a.localPath)
                            onDeleteAttachment(a)
                        }) { Icon(Icons.Rounded.DeleteOutline, contentDescription = "حذف", tint = tokens.errorColor) }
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
            onClick = { onSave(buildCurrentEntity(lockPassword), true) },
            modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp).testTag("note_save_btn")
        ) { Text("حفظ وإغلاق") }
    }
}
