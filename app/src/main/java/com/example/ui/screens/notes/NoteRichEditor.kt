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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.layout.ContentScale
import com.example.data.local.*
import com.example.domain.format.FormatUtils
import com.example.platform.AudioUsageCategory
import com.example.platform.LocalCrypto
import com.example.platform.LocalMediaStorage
import com.example.ui.components.CircularTimePickerDialog
import com.example.ui.components.CompactDatePickerField
import com.example.ui.components.MawaqeetCard
import com.example.ui.components.SoundPickerField
import com.example.ui.components.mawaqeetBottomClearance
import com.example.ui.theme.AppBackgroundPresets
import com.example.ui.theme.AppFontOption
import com.example.ui.theme.LocalMawaqeetTokens
import kotlinx.coroutines.delay
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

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
    "SAND" -> if (isDark) Color(0xFF3A3228) else Color(0xFFF6EFE2)
    "SAGE" -> if (isDark) Color(0xFF28362D) else Color(0xFFE7F2EA)
    "SKY" -> if (isDark) Color(0xFF24323F) else Color(0xFFE4F0FA)
    "ROSE" -> if (isDark) Color(0xFF3E292E) else Color(0xFFF9E6E9)
    "LAVENDER" -> if (isDark) Color(0xFF322B3E) else Color(0xFFEFEAF8)
    "AMBER" -> if (isDark) Color(0xFF3D3422) else Color(0xFFFCF2D6)
    else -> null
}

private val NOTE_TEXT_COLORS = listOf(
    "" to "تلقائي",
    "FF4E2C1E" to "بني داكن",
    "FFC69136" to "ذهبي",
    "FF1E56A0" to "أزرق",
    "FF1E6F4A" to "أخضر",
    "FFB3261E" to "أحمر",
    "FFF3ECE4" to "عاجي"
)

@Composable
internal fun NoteRichEditorScreen(
    existing: NoteEntity?,
    initialSessionSecret: String?,
    settings: AppSettingsEntity,
    attachments: List<NoteAttachmentEntity>,
    folders: List<NoteFolderEntity>,
    labels: List<NoteLabelEntity>,
    selectedFolderIds: Set<Long>,
    selectedLabelIds: Set<Long>,
    customSounds: List<CustomSoundEntity>,
    storageWarnAlreadyShown: Boolean,
    onMarkStorageWarnShown: () -> Unit,
    onSave: (NoteEntity, Boolean) -> Unit,
    onCancel: () -> Unit,
    onToggleFolder: (Long, Boolean) -> Unit,
    onToggleLabel: (Long, Boolean) -> Unit,
    onUpsertAttachment: (NoteAttachmentEntity) -> Unit,
    onDeleteAttachment: (NoteAttachmentEntity) -> Unit,
    onAddCustomSound: (CustomSoundEntity) -> Unit,
    onRemoveCustomSound: (CustomSoundEntity) -> Unit,
    onRenameCustomSound: ((CustomSoundEntity, String) -> Unit)?,
    onCheckSoundUsages: (suspend (String) -> List<String>)?,
    onShareText: (String, String) -> Unit,
    onExportPdf: (String, String) -> Unit
) {
    BackHandler { onCancel() }
    val context = LocalContext.current
    val tokens = LocalMawaqeetTokens.current
    val zone = remember(settings.timeZoneId) { ZoneId.of(settings.timeZoneId) }

    var title by remember { mutableStateOf(existing?.title ?: "") }
    var content by remember { mutableStateOf(existing?.content ?: "") }
    var noteType by remember { mutableStateOf(existing?.noteType ?: "TEXT") }
    var checklistItems by remember { mutableStateOf(NoteSecurity.parseChecklist(existing?.checklistJson.orEmpty())) }
    var newChecklistText by remember { mutableStateOf("") }
    var colorKey by remember { mutableStateOf(existing?.colorKey ?: "DEFAULT") }
    var meta by remember { mutableStateOf(NoteRichMetadata.fromJson(existing?.richSpansJson)) }
    var isPinned by remember { mutableStateOf(existing?.isPinned ?: false) }
    var isArchived by remember { mutableStateOf(existing?.isArchived ?: false) }
    var tableRows by remember {
        mutableStateOf(
            if (existing?.tableJson.isNullOrBlank()) listOf<List<String>>()
            else existing!!.tableJson.split("\n").map { it.split("|") }
        )
    }

    // Optional Reminder State (Part 14)
    val existingRemZdt = remember(existing?.reminderEpochMillis, zone) {
        existing?.reminderEpochMillis?.let { Instant.ofEpochMilli(it).atZone(zone) }
    }
    var reminderEnabled by remember { mutableStateOf(existing?.reminderEnabled ?: false) }
    var reminderDate by remember { mutableStateOf(existingRemZdt?.toLocalDate() ?: LocalDate.now()) }
    var reminderHour by remember { mutableIntStateOf(existingRemZdt?.hour ?: 9) }
    var reminderMinute by remember { mutableIntStateOf(existingRemZdt?.minute ?: 0) }
    var reminderSoundKey by remember { mutableStateOf(existing?.reminderSoundKey ?: "DEFAULT") }
    var reminderSoundUri by remember { mutableStateOf(existing?.reminderSoundUri) }
    var showReminderPanel by remember { mutableStateOf(existing?.reminderEnabled == true) }
    var showTimePicker by remember { mutableStateOf(false) }

    // Undo / Redo for body text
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

    // Lock state (sessionSecret stays strictly in memory for re-encrypting edits)
    var sessionSecret by remember { mutableStateOf(initialSessionSecret) }
    var isLockedState by remember { mutableStateOf(existing?.isLocked ?: false) }
    var lockMethod by remember { mutableStateOf(existing?.lockMethod ?: "NONE") }
    var lockVisibility by remember { mutableStateOf(existing?.lockVisibilityMode ?: "TITLE_ONLY") }
    var pendingLockSalt by remember { mutableStateOf(existing?.passwordSalt) }
    var pendingLockHash by remember { mutableStateOf(existing?.passwordHash) }

    var showStylePanel by remember { mutableStateOf(false) }
    var showColorPanel by remember { mutableStateOf(false) }
    var showDrawingPad by remember { mutableStateOf(false) }
    var showLockDialog by remember { mutableStateOf(false) }
    var isRecording by remember { mutableStateOf(false) }
    var recorder by remember { mutableStateOf<MediaRecorder?>(null) }
    var recordingPath by remember { mutableStateOf<String?>(null) }
    var showStorageWarn by remember { mutableStateOf(false) }
    var pendingPickKind by remember { mutableStateOf<String?>(null) }
    var autoSaveLabel by remember { mutableStateOf<String?>(null) }

    fun buildCurrentEntity(overrideLockSecret: String? = sessionSecret): NoteEntity {
        val tblStr = tableRows.joinToString("\n") { it.joinToString("|") }
        val chkStr = NoteSecurity.serializeChecklist(checklistItems)
        val remEpoch = if (reminderEnabled) {
            reminderDate.atTime(LocalTime.of(reminderHour, reminderMinute)).atZone(zone).toInstant().toEpochMilli()
        } else null
        val plain = (existing ?: NoteEntity(title = "", content = "")).copy(
            title = title.trim(),
            content = content,
            noteType = noteType,
            checklistJson = chkStr,
            richSpansJson = meta.toJson(),
            tableJson = tblStr,
            colorKey = colorKey,
            isPinned = isPinned,
            isArchived = isArchived,
            reminderEnabled = reminderEnabled,
            reminderEpochMillis = remEpoch,
            reminderSoundKey = reminderSoundKey,
            reminderSoundUri = reminderSoundUri,
            lockVisibilityMode = lockVisibility,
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

    // Debounced auto-save for existing notes (re-encrypts automatically when session-unlocked!)
    LaunchedEffect(title, content, noteType, checklistItems, meta, tableRows, colorKey, isPinned, isArchived, reminderEnabled, reminderDate, reminderHour, reminderMinute, reminderSoundKey, reminderSoundUri) {
        if (existing != null && existing.id > 0L && (title.isNotBlank() || content.isNotBlank() || checklistItems.isNotEmpty())) {
            if (!isLockedState || !sessionSecret.isNullOrBlank()) {
                delay(1_200L)
                onSave(buildCurrentEntity(), false)
                autoSaveLabel = if (isLockedState) "حفظ مشفر تلقائي" else "تم الحفظ تلقائياً"
            }
        }
    }

    val imageAttachments = remember(attachments) { attachments.filter { it.attachmentType == "IMAGE" } }
    LaunchedEffect(imageAttachments) {
        val existingById = meta.images.associateBy { it.attachmentId }
        val synced = imageAttachments.mapIndexed { idx, att ->
            existingById[att.id]?.copy(localPath = att.localPath)
                ?: NoteRichImageMeta(attachmentId = att.id, localPath = att.localPath, orderIndex = idx)
        }
        if (synced != meta.images) meta = meta.copy(images = synced)
    }

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        val nid = existing?.id ?: 0L
        if (uri != null && nid > 0L) {
            LocalMediaStorage.copyUriToPrivateDir(context, uri, "notes", "img_${System.currentTimeMillis()}")?.let { path ->
                onUpsertAttachment(
                    NoteAttachmentEntity(noteId = nid, attachmentType = "IMAGE", displayName = File(path).name, localPath = path, sizeBytes = File(path).length())
                )
            }
        }
    }
    val docPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        val nid = existing?.id ?: 0L
        if (uri != null && nid > 0L) {
            LocalMediaStorage.copyUriToPrivateDir(context, uri, "notes", "doc_${System.currentTimeMillis()}")?.let { path ->
                onUpsertAttachment(
                    NoteAttachmentEntity(noteId = nid, attachmentType = "DOCUMENT", displayName = uri.lastPathSegment ?: File(path).name, localPath = path, sizeBytes = File(path).length())
                )
            }
        }
    }

    if (showTimePicker) {
        CircularTimePickerDialog(
            initialHour24 = reminderHour,
            initialMinute = reminderMinute,
            use24Hour = settings.use24Hour,
            title = "وقت تذكير الملاحظة",
            onDismiss = { showTimePicker = false },
            onConfirm = { h, m -> reminderHour = h; reminderMinute = m; showTimePicker = false }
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
                            label = { Text("رمز القفل/البصمة") },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        )
                    }
                    if (selectedMethod == "BIOMETRIC_PIN" && (!settings.appLockEnabled || settings.appLockPinHash.isNullOrBlank())) {
                        Text(
                            "قفل التطبيق (PIN) غير مفعّل بعد في الإعدادات. يمكنك تفعيله من الإعدادات أو استخدام كلمة مرور خاصة بهذه الملاحظة.",
                            style = MaterialTheme.typography.bodySmall,
                            color = tokens.errorColor
                        )
                    } else {
                        OutlinedTextField(
                            value = lockSecretInput,
                            onValueChange = { lockSecretInput = it; lockErr = null },
                            label = { Text(if (selectedMethod == "BIOMETRIC_PIN") "أدخل رمز قفل التطبيق للتشفير" else "كلمة المرور (4 أحرف فأكثر)") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("note_lock_secret_input")
                        )
                    }
                    if (lockErr != null) Text(lockErr!!, color = tokens.errorColor, style = MaterialTheme.typography.bodySmall)
                    Text("نمط الظهور في القائمة:", style = MaterialTheme.typography.labelMedium)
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
                                onSave(buildCurrentEntity(null), false)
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
                        onSave(buildCurrentEntity(lockSecretInput), true)
                        showLockDialog = false
                    },
                    enabled = if (selectedMethod == "BIOMETRIC_PIN") settings.appLockEnabled && !settings.appLockPinHash.isNullOrBlank() && lockSecretInput.isNotBlank() else lockSecretInput.length >= 4,
                    modifier = Modifier.heightIn(min = 48.dp).testTag("note_lock_confirm_btn")
                ) { Text("تفعيل وتشفير") }
            },
            dismissButton = { TextButton(onClick = { showLockDialog = false }, modifier = Modifier.heightIn(min = 48.dp)) { Text("إلغاء") } }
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
                            .fillMaxWidth().height(220.dp)
                            .clip(RoundedCornerShape(tokens.corners.small))
                            .background(canvasBg)
                            .border(1.dp, tokens.cardBorderColor, RoundedCornerShape(tokens.corners.small))
                            .pointerInput(Unit) {
                                detectDragGestures(
                                    onDragStart = { offset -> drawPath.moveTo(offset.x, offset.y); version++ },
                                    onDrag = { change, _ -> drawPath.lineTo(change.position.x, change.position.y); version++ }
                                )
                            }
                    ) { Canvas(modifier = Modifier.fillMaxSize()) { version.let { drawPath(drawPath, color = inkColor, style = Stroke(width = 6f)) } } }
                    TextButton(onClick = { drawPath = Path(); version++ }) { Text("مسح اللوحة") }
                }
            },
            confirmButton = { Button(onClick = { showDrawingPad = false }) { Text("تم") } }
        )
    }

    val activeFont = remember(meta.fontKey) { AppFontOption.fromKey(meta.fontKey) }
    val effectiveTextColor = AppBackgroundPresets.parseHexOrNull(meta.textColorHex) ?: MaterialTheme.colorScheme.onSurface
    val combinedDecoration = when {
        meta.isUnderline && meta.isStrike -> TextDecoration.combine(listOf(TextDecoration.Underline, TextDecoration.LineThrough))
        meta.isUnderline -> TextDecoration.Underline
        meta.isStrike -> TextDecoration.LineThrough
        else -> TextDecoration.None
    }

    val shareBodyText = remember(noteType, content, checklistItems) {
        if (noteType == "CHECKLIST") {
            checklistItems.joinToString("\n") { (if (it.checked) "☑ " else "☐ ") + it.text }
        } else content
    }

    val editorTint = noteCardTint(colorKey, settings.isDarkMode)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .then(if (editorTint != null) Modifier.background(editorTint) else Modifier)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = tokens.spacing.screenPadding)
            .padding(bottom = mawaqeetBottomClearance(extra = 16.dp)),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = { onSave(buildCurrentEntity(), true) }) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "حفظ ورجوع")
            }
            if (autoSaveLabel != null) {
                Text(autoSaveLabel!!, style = MaterialTheme.typography.labelSmall, color = tokens.goldText)
            }
            Row {
                IconButton(enabled = undoStack.isNotEmpty() && noteType == "TEXT", onClick = {
                    if (undoStack.isNotEmpty()) { redoStack.add(content); content = undoStack.removeAt(undoStack.lastIndex) }
                }) { Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = "تراجع") }
                IconButton(enabled = redoStack.isNotEmpty() && noteType == "TEXT", onClick = {
                    if (redoStack.isNotEmpty()) { undoStack.add(content); content = redoStack.removeAt(redoStack.lastIndex) }
                }) { Icon(Icons.AutoMirrored.Rounded.Redo, contentDescription = "إعادة") }
                IconButton(onClick = { isPinned = !isPinned }) {
                    Icon(Icons.Rounded.PushPin, contentDescription = "تثبيت", tint = if (isPinned) tokens.goldText else tokens.secondaryText)
                }
                IconButton(onClick = { showReminderPanel = !showReminderPanel }) {
                    Icon(Icons.Rounded.NotificationsActive, contentDescription = "تذكير", tint = if (reminderEnabled) tokens.goldText else tokens.secondaryText)
                }
                IconButton(onClick = { showColorPanel = !showColorPanel }) {
                    Icon(Icons.Rounded.Palette, contentDescription = "لون الملاحظة", tint = if (colorKey != "DEFAULT") tokens.goldText else tokens.secondaryText)
                }
                IconButton(onClick = { showLockDialog = true }, modifier = Modifier.testTag("note_lock_btn")) {
                    Icon(Icons.Rounded.Lock, contentDescription = "قفل", tint = if (isLockedState) tokens.goldText else tokens.secondaryText)
                }
            }
        }

        // Color Palette Strip (Google Keep style)
        if (showColorPanel) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(NOTE_CARD_COLORS) { (k, lbl) ->
                    val col = noteCardTint(k, settings.isDarkMode) ?: tokens.cardSurfaceColor
                    val sel = colorKey == k
                    Surface(
                        shape = CircleShape,
                        color = col,
                        border = androidx.compose.foundation.BorderStroke(if (sel) 2.5.dp else 1.dp, if (sel) tokens.gold else tokens.cardBorderColor),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .size(34.dp)
                            .clickable { colorKey = k }
                    ) {}
                }
            }
        }

        // Optional Note Reminder Panel
        if (showReminderPanel) {
            MawaqeetCard(contentPadding = 12.dp) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("تذكير الملاحظة (اختياري)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Switch(checked = reminderEnabled, onCheckedChange = { reminderEnabled = it })
                    }
                    if (reminderEnabled) {
                        CompactDatePickerField(
                            label = "تاريخ التذكير",
                            selectedDate = reminderDate,
                            primaryCalendarSystem = settings.primaryCalendarSystem,
                            hijriOffsetDays = settings.hijriOffset,
                            weekStartDay = settings.weekStartDay,
                            onSelect = { reminderDate = it },
                            testTag = "note_reminder_date"
                        )
                        OutlinedButton(onClick = { showTimePicker = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                            Icon(Icons.Rounded.Schedule, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("الوقت: ${FormatUtils.ltr("%02d:%02d".format(reminderHour, reminderMinute))}")
                        }
                        SoundPickerField(
                            label = "نغمة تذكير الملاحظة",
                            selectedSoundKey = reminderSoundKey,
                            selectedSoundUri = reminderSoundUri,
                            isAdhan = false,
                            usageCategory = AudioUsageCategory.NOTIFICATION,
                            customSounds = customSounds,
                            onSelect = { k, u -> reminderSoundKey = k; reminderSoundUri = u },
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

        OutlinedTextField(
            value = title,
            onValueChange = { title = it; autoSaveLabel = null },
            placeholder = { Text("عنوان الملاحظة...", style = MaterialTheme.typography.titleLarge) },
            textStyle = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold, fontFamily = activeFont.roles.primaryHeading),
            singleLine = true,
            shape = RoundedCornerShape(tokens.corners.medium),
            modifier = Modifier.fillMaxWidth().testTag("note_title_input")
        )

        // Mode & Tools Toolbar
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            item {
                FilterChip(
                    selected = noteType == "CHECKLIST",
                    onClick = {
                        noteType = if (noteType == "CHECKLIST") {
                            if (content.isBlank() && checklistItems.isNotEmpty()) {
                                content = checklistItems.joinToString("\n") { (if (it.checked) "☑ " else "☐ ") + it.text }
                            }
                            "TEXT"
                        } else {
                            if (checklistItems.isEmpty() && content.isNotBlank()) {
                                checklistItems = content.lines().filter { it.isNotBlank() }.map { NoteSecurity.ChecklistLine(false, it.trim()) }
                            }
                            "CHECKLIST"
                        }
                    },
                    leadingIcon = { Icon(Icons.Rounded.CheckBox, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    label = { Text("قائمة مهام") },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("note_checklist_toggle")
                )
            }
            item {
                FilterChip(
                    selected = showStylePanel,
                    onClick = { showStylePanel = !showStylePanel },
                    label = { Text("الخط") },
                    leadingIcon = { Icon(Icons.Rounded.TextFormat, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    modifier = Modifier.heightIn(min = 48.dp)
                )
            }
            item { AssistChip(onClick = { tableRows = tableRows + listOf(listOf("", "")) }, label = { Text("+ جدول") }, modifier = Modifier.heightIn(min = 48.dp)) }
            item { AssistChip(onClick = { showDrawingPad = true }, label = { Text("رسم") }, modifier = Modifier.heightIn(min = 48.dp)) }
            item {
                AssistChip(
                    onClick = { onShareText(title, shareBodyText) },
                    label = { Text("مشاركة") },
                    modifier = Modifier.heightIn(min = 48.dp)
                )
            }
            item {
                AssistChip(
                    onClick = { onExportPdf(title, shareBodyText) },
                    label = { Text("PDF") },
                    modifier = Modifier.heightIn(min = 48.dp)
                )
            }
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
                    label = { Text(if (isRecording) "إيقاف" else "صوت") },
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

        if (showStylePanel) {
            MawaqeetCard(contentPadding = 12.dp) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(selected = meta.isBold, onClick = { meta = meta.copy(isBold = !meta.isBold) }, label = { Text("B", fontWeight = FontWeight.Bold) }, modifier = Modifier.weight(1f).heightIn(min = 48.dp))
                        FilterChip(selected = meta.isItalic, onClick = { meta = meta.copy(isItalic = !meta.isItalic) }, label = { Text("I", fontStyle = FontStyle.Italic) }, modifier = Modifier.weight(1f).heightIn(min = 48.dp))
                        FilterChip(selected = meta.isUnderline, onClick = { meta = meta.copy(isUnderline = !meta.isUnderline) }, label = { Text("U", textDecoration = TextDecoration.Underline) }, modifier = Modifier.weight(1f).heightIn(min = 48.dp))
                        FilterChip(selected = meta.isStrike, onClick = { meta = meta.copy(isStrike = !meta.isStrike) }, label = { Text("S", textDecoration = TextDecoration.LineThrough) }, modifier = Modifier.weight(1f).heightIn(min = 48.dp))
                    }
                    Slider(value = meta.fontSizeSp, onValueChange = { meta = meta.copy(fontSizeSp = it) }, valueRange = 12f..28f)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(NOTE_TEXT_COLORS) { (hex, _) ->
                            val c = AppBackgroundPresets.parseHexOrNull(hex) ?: MaterialTheme.colorScheme.onSurface
                            Box(
                                modifier = Modifier.minimumInteractiveComponentSize().size(30.dp).clip(CircleShape).background(c)
                                    .border(if (meta.textColorHex == hex) 2.5.dp else 1.dp, if (meta.textColorHex == hex) tokens.gold else tokens.cardBorderColor, CircleShape)
                                    .clickable { meta = meta.copy(textColorHex = hex) }
                            )
                        }
                    }
                }
            }
        }

        // Body: Plain Text OR Interactive Google Keep Checklist
        if (noteType == "CHECKLIST") {
            MawaqeetCard(contentPadding = 10.dp) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    checklistItems.forEachIndexed { idx, line ->
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Checkbox(
                                checked = line.checked,
                                onCheckedChange = { chk ->
                                    checklistItems = checklistItems.toMutableList().apply { set(idx, line.copy(checked = chk)) }
                                    autoSaveLabel = null
                                }
                            )
                            OutlinedTextField(
                                value = line.text,
                                onValueChange = { txt ->
                                    checklistItems = checklistItems.toMutableList().apply { set(idx, line.copy(text = txt)) }
                                    autoSaveLabel = null
                                },
                                singleLine = true,
                                textStyle = LocalTextStyle.current.copy(
                                    textDecoration = if (line.checked) TextDecoration.LineThrough else TextDecoration.None,
                                    color = if (line.checked) tokens.secondaryText else MaterialTheme.colorScheme.onSurface
                                ),
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(onClick = {
                                checklistItems = checklistItems.toMutableList().apply { removeAt(idx) }
                                autoSaveLabel = null
                            }) { Icon(Icons.Rounded.Close, contentDescription = "حذف عنصر") }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = newChecklistText,
                            onValueChange = { newChecklistText = it },
                            placeholder = { Text("عنصر جديد...") },
                            singleLine = true,
                            modifier = Modifier.weight(1f).testTag("note_checklist_new_input")
                        )
                        Button(
                            onClick = {
                                checklistItems = checklistItems + NoteSecurity.ChecklistLine(false, newChecklistText.trim())
                                newChecklistText = ""
                                autoSaveLabel = null
                            },
                            enabled = newChecklistText.isNotBlank(),
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) { Text("إضافة") }
                    }
                }
            }
        } else {
            OutlinedTextField(
                value = content,
                onValueChange = { updateBody(it); autoSaveLabel = null },
                placeholder = { Text("اكتب ملاحظتك هنا...") },
                textStyle = LocalTextStyle.current.copy(
                    fontFamily = if (meta.isBold) activeFont.roles.primaryHeading else activeFont.roles.body,
                    fontWeight = if (meta.isBold) FontWeight.Bold else FontWeight.Normal,
                    fontStyle = if (meta.isItalic) FontStyle.Italic else FontStyle.Normal,
                    fontSize = meta.fontSizeSp.sp,
                    color = effectiveTextColor,
                    textAlign = TextAlign.Start,
                    textDecoration = combinedDecoration
                ),
                minLines = 8,
                shape = RoundedCornerShape(tokens.corners.medium),
                modifier = Modifier.fillMaxWidth().testTag("note_body_input")
            )
        }

        // Inline Images
        val orderedImgs = meta.images.sortedBy { it.orderIndex }
        if (orderedImgs.isNotEmpty()) {
            orderedImgs.forEach { imgMeta ->
                val att = imageAttachments.firstOrNull { it.id == imgMeta.attachmentId }
                val bmp = remember(imgMeta.localPath) {
                    runCatching { File(imgMeta.localPath).takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.absolutePath) } }.getOrNull()
                }
                MawaqeetCard(contentPadding = 8.dp) {
                    if (bmp != null) {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = att?.displayName ?: "صورة",
                            contentScale = if (imgMeta.cropToFill) ContentScale.Crop else ContentScale.Fit,
                            modifier = Modifier.fillMaxWidth().heightIn(max = 240.dp).clip(RoundedCornerShape(tokens.corners.small))
                                .graphicsLayer { rotationZ = imgMeta.rotationDegrees.toFloat() }
                        )
                    }
                    Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                        IconButton(onClick = {
                            meta = meta.copy(images = meta.images.filterNot { it.attachmentId == imgMeta.attachmentId })
                            if (att != null) { LocalMediaStorage.deleteLocalFile(att.localPath); onDeleteAttachment(att) }
                        }) { Icon(Icons.Rounded.DeleteOutline, contentDescription = "حذف الصورة", tint = tokens.errorColor) }
                    }
                }
            }
        }

        // Table
        if (tableRows.isNotEmpty()) {
            MawaqeetCard(contentPadding = 10.dp) {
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

        val otherAttachments = attachments.filter { it.attachmentType != "IMAGE" }
        if (otherAttachments.isNotEmpty()) {
            MawaqeetCard(contentPadding = 10.dp) {
                otherAttachments.forEach { a ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${a.attachmentType}: ${a.displayName}", modifier = Modifier.weight(1f), maxLines = 1)
                        if (a.attachmentType == "AUDIO") {
                            IconButton(onClick = { runCatching { MediaPlayer().apply { setDataSource(a.localPath); prepare(); start() } } }) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = "تشغيل")
                            }
                        }
                        IconButton(onClick = { LocalMediaStorage.deleteLocalFile(a.localPath); onDeleteAttachment(a) }) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "حذف", tint = tokens.errorColor)
                        }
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

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = { isArchived = !isArchived; onSave(buildCurrentEntity(), true) },
                modifier = Modifier.weight(1f).heightIn(min = 48.dp)
            ) { Text(if (isArchived) "إلغاء الأرشفة" else "أرشفة") }
            Button(
                onClick = { onSave(buildCurrentEntity(), true) },
                modifier = Modifier.weight(1.4f).heightIn(min = 48.dp).testTag("note_save_btn")
            ) { Text("حفظ وإغلاق") }
        }
    }
}
