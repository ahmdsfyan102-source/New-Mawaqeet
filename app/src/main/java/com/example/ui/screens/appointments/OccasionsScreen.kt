package com.example.ui.screens.appointments

import android.content.Intent
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import com.example.data.local.AppSettingsEntity
import com.example.data.local.CustomSoundEntity
import com.example.data.local.OccasionAttachmentEntity
import com.example.data.local.OccasionEntity
import com.example.domain.recurrence.RecurrenceRule
import com.example.platform.LocalMediaStorage
import com.example.ui.components.MawaqeetCard
import com.example.ui.components.mawaqeetBottomClearance
import com.example.ui.components.mawaqeetFabBottomOffset
import com.example.ui.components.MawaqeetEmptyState
import com.example.ui.components.NearestEventCard
import com.example.ui.components.RecurrenceConfigSection
import com.example.ui.components.SoundPickerField
import com.example.ui.theme.LocalMawaqeetTokens
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val occasionReminderPresetMinutes = listOf(
    0 to "في الوقت",
    15 to "15 د",
    60 to "ساعة",
    1440 to "يوم",
    2880 to "يومان",
    10080 to "أسبوع"
)

@Composable
fun OccasionsScreen(
    settings: AppSettingsEntity,
    occasions: List<OccasionEntity>,
    attachments: List<OccasionAttachmentEntity> = emptyList(),
    customSounds: List<CustomSoundEntity> = emptyList(),
    onUpdateSettings: ((AppSettingsEntity) -> AppSettingsEntity) -> Unit,
    onUpsert: (OccasionEntity) -> Unit,
    onDelete: (OccasionEntity) -> Unit,
    onUpsertAttachment: (OccasionAttachmentEntity) -> Unit = {},
    onDeleteAttachment: (OccasionAttachmentEntity) -> Unit = {},
    onAddCustomSound: (CustomSoundEntity) -> Unit = {},
    onRemoveCustomSound: (CustomSoundEntity) -> Unit = {}
) {
    val context = LocalContext.current
    val tokens = LocalMawaqeetTokens.current
    var showAdd by remember { mutableStateOf(false) }
    var editingOccasion by remember { mutableStateOf<OccasionEntity?>(null) }
    var pendingAttachmentOccasionId by remember { mutableStateOf<Long?>(null) }
    var openError by remember { mutableStateOf<String?>(null) }

    val multiDocPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        val occId = pendingAttachmentOccasionId ?: return@rememberLauncherForActivityResult
        pendingAttachmentOccasionId = null
        uris.forEach { uri ->
            val savedPath = LocalMediaStorage.copyUriToPrivateDir(context, uri, "occasions", "occ") ?: return@forEach
            val file = File(savedPath)
            val mime = context.contentResolver.getType(uri).orEmpty()
            val displayName = queryDisplayName(context, uri) ?: file.name
            onUpsertAttachment(
                OccasionAttachmentEntity(
                    occasionId = occId,
                    displayName = displayName,
                    localPath = savedPath,
                    mimeType = mime,
                    sizeBytes = file.length()
                )
            )
        }
    }

    // First-open retention prompt (default disabled)
    if (!settings.occasionHistoryPromptShown) {
        AlertDialog(
            onDismissRequest = { onUpdateSettings { it.copy(occasionHistoryPromptShown = true) } },
            title = { Text("الاحتفاظ بالمناسبات السابقة") },
            text = {
                Text("الخيار الافتراضي هو عدم الاحتفاظ بالمناسبات المنتهية لتوفير مساحة التخزين المحلية. هل ترغب بتفعيل حفظ المناسبات السابقة؟")
            },
            confirmButton = {
                Button(onClick = { onUpdateSettings { it.copy(retainOccasionHistory = true, occasionHistoryPromptShown = true) } }) {
                    Text("الاحتفاظ بها")
                }
            },
            dismissButton = {
                TextButton(onClick = { onUpdateSettings { it.copy(retainOccasionHistory = false, occasionHistoryPromptShown = true) } }) {
                    Text("عدم الاحتفاظ")
                }
            }
        )
    }

    if (showAdd || editingOccasion != null) {
        OccasionEditorDialog(
            existing = editingOccasion,
            customSounds = customSounds,
            onAddCustomSound = onAddCustomSound,
            onRemoveCustomSound = onRemoveCustomSound,
            onDismiss = { showAdd = false; editingOccasion = null },
            onSave = {
                onUpsert(it)
                showAdd = false
                editingOccasion = null
            }
        )
    }

    if (openError != null) {
        AlertDialog(
            onDismissRequest = { openError = null },
            title = { Text("تعذّر فتح المرفق") },
            text = { Text(openError!!) },
            confirmButton = { TextButton(onClick = { openError = null }) { Text("حسناً") } }
        )
    }

    val attachmentsByOccasion = remember(attachments) { attachments.groupBy { it.occasionId } }
    val nearest = occasions.firstOrNull()

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(horizontal = tokens.spacing.screenPadding),
            contentPadding = PaddingValues(top = 6.dp, bottom = mawaqeetBottomClearance(extra = 12.dp)),
            verticalArrangement = Arrangement.spacedBy(tokens.spacing.itemGap)
        ) {
            item {
                NearestEventCard(
                    badgeLabel = "أقرب مناسبة قادمة",
                    eventTitle = nearest?.name,
                    eventDateTime = nearest?.dateIso,
                    countdownText = nearest?.let { "قريباً" },
                    emptyMessage = "لا توجد مناسبات مسجلة",
                    icon = Icons.Rounded.Celebration,
                    onClick = { if (nearest != null) editingOccasion = nearest else showAdd = true }
                )
            }

            if (occasions.isEmpty()) {
                item {
                    MawaqeetEmptyState(
                        icon = Icons.Rounded.Celebration,
                        title = "المناسبات",
                        subtitle = "أضف مناسباتك مع صورة غلاف ومرفقات متعددة وتذكيرات مخصصة.",
                        actionLabel = "إضافة مناسبة",
                        onAction = { showAdd = true }
                    )
                }
            } else {
                items(occasions, key = { it.id }) { occ ->
                    val occAttachments = attachmentsByOccasion[occ.id].orEmpty()
                    val reminderLabels = occ.reminderOffsetsCsv
                        .split(',')
                        .mapNotNull { it.trim().toIntOrNull() }
                        .distinct()
                        .sorted()
                        .joinToString("، ") { m -> formatOffsetAr(m) }

                    MawaqeetCard(contentPadding = 12.dp) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (!occ.coverImagePath.isNullOrBlank() && File(occ.coverImagePath).exists()) {
                                    AsyncImage(
                                        model = File(occ.coverImagePath),
                                        contentDescription = "صورة غلاف ${occ.name}",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.size(54.dp).clip(RoundedCornerShape(12.dp))
                                    )
                                    Spacer(Modifier.width(12.dp))
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(occ.name, style = MaterialTheme.typography.titleSmall)
                                    Text("${occ.category} • ${occ.dateIso}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    if (occ.timeText.isNotBlank()) Text(occ.timeText, style = MaterialTheme.typography.bodySmall, color = tokens.goldText)
                                    if (reminderLabels.isNotBlank()) {
                                        Text(
                                            "التذكيرات: $reminderLabels • ${if (occ.alertMode == "FULLSCREEN") "شاشة كاملة" else "منبثق"}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = tokens.secondaryText
                                        )
                                    }
                                }
                                IconButton(
                                    onClick = { editingOccasion = occ },
                                    modifier = Modifier.testTag("occasion_edit_${occ.id}")
                                ) {
                                    Icon(Icons.Rounded.Edit, contentDescription = "تعديل المناسبة", tint = tokens.goldText)
                                }
                                IconButton(onClick = { onDelete(occ) }) {
                                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "حذف المناسبة", tint = tokens.errorColor)
                                }
                            }

                            // Multiple Attachments Section
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "المرفقات (${occAttachments.size})",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = tokens.secondaryText
                                )
                                TextButton(
                                    onClick = {
                                        pendingAttachmentOccasionId = occ.id
                                        multiDocPicker.launch(arrayOf("*/*"))
                                    },
                                    modifier = Modifier.heightIn(min = 48.dp).testTag("occasion_add_att_${occ.id}")
                                ) {
                                    Icon(Icons.Rounded.AttachFile, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("إضافة مرفق")
                                }
                            }

                            if (occAttachments.isNotEmpty()) {
                                occAttachments.forEach { att ->
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .clickable {
                                                    val f = File(att.localPath)
                                                    if (!f.exists()) {
                                                        openError = "الملف غير موجود على الجهاز."
                                                    } else {
                                                        val opened = runCatching {
                                                            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", f)
                                                            val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                                                                setDataAndType(uri, att.mimeType.ifBlank { "*/*" })
                                                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                                            }
                                                            context.startActivity(Intent.createChooser(viewIntent, "فتح المرفق"))
                                                        }.isSuccess
                                                        if (!opened) openError = "لا يوجد تطبيق متاح لفتح هذا النوع من الملفات."
                                                    }
                                                }
                                                .padding(horizontal = 10.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(Icons.AutoMirrored.Rounded.InsertDriveFile, contentDescription = null, tint = tokens.goldText, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(8.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(att.displayName, style = MaterialTheme.typography.bodySmall, maxLines = 1)
                                                Text(formatFileSize(att.sizeBytes), style = MaterialTheme.typography.labelSmall, color = tokens.secondaryText)
                                            }
                                            IconButton(onClick = { onDeleteAttachment(att) }) {
                                                Icon(Icons.Rounded.Close, contentDescription = "حذف المرفق", tint = tokens.errorColor, modifier = Modifier.size(18.dp))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        FloatingActionButton(
            onClick = { showAdd = true },
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 20.dp, bottom = mawaqeetFabBottomOffset(gap = 10.dp, insideScaffold = false))
                .testTag("occasion_add_fab")
        ) { Icon(Icons.Rounded.Add, contentDescription = "إضافة مناسبة") }
    }
}

@Composable
private fun OccasionEditorDialog(
    existing: OccasionEntity? = null,
    customSounds: List<CustomSoundEntity>,
    onAddCustomSound: (CustomSoundEntity) -> Unit,
    onRemoveCustomSound: (CustomSoundEntity) -> Unit,
    onDismiss: () -> Unit,
    onSave: (OccasionEntity) -> Unit
) {
    val context = LocalContext.current
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var category by remember { mutableStateOf(existing?.category ?: "عائلية") }
    var dateIso by remember { mutableStateOf(existing?.dateIso ?: SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())) }
    var timeText by remember { mutableStateOf(existing?.timeText ?: "") }
    var desc by remember { mutableStateOf(existing?.description ?: "") }
    var people by remember { mutableStateOf(existing?.relatedPeople ?: "") }
    var location by remember { mutableStateOf(existing?.location ?: "") }
    var notes by remember { mutableStateOf(existing?.privateNotes ?: "") }
    var coverPath by remember { mutableStateOf(existing?.coverImagePath) }
    var alertMode by remember { mutableStateOf(existing?.alertMode ?: "POPUP") }
    var soundKey by remember { mutableStateOf(existing?.alertSoundKey ?: "DEFAULT") }
    var soundUri by remember { mutableStateOf(existing?.alertSoundUri) }
    var recRule by remember {
        mutableStateOf(
            RecurrenceRule(
                type = existing?.recurrenceType ?: "ANNUAL",
                interval = existing?.recurrenceInterval ?: 1,
                unit = existing?.recurrenceUnit ?: "YEAR",
                weekdaysCsv = existing?.recurrenceWeekdaysCsv ?: "",
                startDateIso = existing?.recurrenceStartDateIso ?: dateIso,
                endDateIso = existing?.recurrenceEndDateIso
            )
        )
    }
    var selectedOffsets by remember {
        mutableStateOf(
            (existing?.reminderOffsetsCsv ?: "1440,0")
                .split(',')
                .mapNotNull { it.trim().toIntOrNull() }
                .toSet()
        )
    }
    var customOffsetMin by remember { mutableStateOf("") }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            coverPath = LocalMediaStorage.saveUriToPrivateStorage(context, uri)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "مناسبة جديدة" else "تعديل المناسبة") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("اسم المناسبة") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = category, onValueChange = { category = it }, label = { Text("النوع / التصنيف") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = dateIso, onValueChange = { dateIso = it }, label = { Text("التاريخ (YYYY-MM-DD)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedButton(
                    onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                ) {
                    Icon(Icons.Rounded.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (coverPath == null) "صورة غلاف (اختياري)" else "تغيير صورة الغلاف ✓")
                }

                RecurrenceConfigSection(
                    rule = recRule,
                    defaultStartDateIso = dateIso,
                    onRuleChange = { recRule = it }
                )

                // Multi-reminder offsets
                Text("تذكيرات المناسبة (متعددة)", style = MaterialTheme.typography.labelMedium)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(occasionReminderPresetMinutes) { (mins, label) ->
                        val active = mins in selectedOffsets
                        FilterChip(
                            selected = active,
                            onClick = {
                                selectedOffsets = if (active) selectedOffsets - mins else selectedOffsets + mins
                            },
                            label = { Text(label) },
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(
                        value = customOffsetMin,
                        onValueChange = { customOffsetMin = it.filter(Char::isDigit).take(6) },
                        label = { Text("دقائق قبل الموعد") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(
                        onClick = {
                            customOffsetMin.toIntOrNull()?.let { selectedOffsets = selectedOffsets + it }
                            customOffsetMin = ""
                        },
                        enabled = customOffsetMin.isNotBlank(),
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) { Text("إضافة") }
                }

                Text("نمط التنبيه", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = alertMode == "POPUP",
                        onClick = { alertMode = "POPUP" },
                        label = { Text("إشعار منبثق") },
                        modifier = Modifier.heightIn(min = 48.dp)
                    )
                    FilterChip(
                        selected = alertMode == "FULLSCREEN",
                        onClick = { alertMode = "FULLSCREEN" },
                        label = { Text("شاشة كاملة") },
                        modifier = Modifier.heightIn(min = 48.dp)
                    )
                }

                SoundPickerField(
                    label = "نغمة تنبيه المناسبة",
                    selectedSoundKey = soundKey,
                    selectedSoundUri = soundUri,
                    isAdhan = false,
                    customSounds = customSounds,
                    onSelect = { k, u -> soundKey = k; soundUri = u },
                    onAddCustomSound = onAddCustomSound,
                    onRemoveCustomSound = onRemoveCustomSound,
                    testTag = "occasion_sound_picker"
                )

                OutlinedTextField(value = timeText, onValueChange = { timeText = it }, label = { Text("الوقت (اختياري HH:mm)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = people, onValueChange = { people = it }, label = { Text("الأشخاص المرتبطون (اختياري)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = location, onValueChange = { location = it }, label = { Text("الموقع (اختياري)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = desc, onValueChange = { desc = it }, label = { Text("الوصف (اختياري)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("ملاحظات خاصة (اختياري)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val offsetsCsv = selectedOffsets.sortedDescending().joinToString(",")
                    val entity = (existing ?: OccasionEntity(name = name.trim(), category = category.trim(), dateIso = dateIso.trim())).copy(
                        name = name.trim(),
                        category = category.trim().ifBlank { "عامة" },
                        dateIso = dateIso.trim(),
                        timeText = timeText.trim(),
                        description = desc.trim(),
                        relatedPeople = people.trim(),
                        location = location.trim(),
                        privateNotes = notes.trim(),
                        coverImagePath = coverPath,
                        recurrenceType = recRule.type,
                        recurrenceInterval = recRule.interval.coerceAtLeast(1),
                        recurrenceUnit = recRule.unit,
                        recurrenceWeekdaysCsv = recRule.weekdaysCsv,
                        recurrenceStartDateIso = if (recRule.isRecurring) recRule.startDateIso ?: dateIso.trim() else null,
                        recurrenceEndDateIso = if (recRule.isRecurring) recRule.endDateIso else null,
                        reminderOffsetsCsv = offsetsCsv,
                        alertMode = alertMode,
                        alertSoundKey = soundKey,
                        alertSoundUri = soundUri
                    )
                    onSave(entity)
                },
                enabled = name.isNotBlank() && dateIso.isNotBlank()
            ) { Text("حفظ") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } }
    )
}

private fun queryDisplayName(context: android.content.Context, uri: android.net.Uri): String? {
    return runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()
}

private fun formatOffsetAr(minutes: Int): String = when {
    minutes <= 0 -> "في الوقت"
    minutes % 10080 == 0 -> "قبل ${minutes / 10080} أسبوع"
    minutes % 1440 == 0 -> "قبل ${minutes / 1440} يوم"
    minutes % 60 == 0 -> "قبل ${minutes / 60} ساعة"
    else -> "قبل $minutes د"
}

private fun formatFileSize(bytes: Long): String = when {
    bytes >= 1024 * 1024 -> "${"%.1f".format(bytes / (1024f * 1024f))} م.ب"
    bytes >= 1024 -> "${bytes / 1024} ك.ب"
    else -> "$bytes بايت"
}
