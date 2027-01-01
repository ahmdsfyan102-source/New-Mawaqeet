package com.example.ui.screens.appointments

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.*
import com.example.domain.format.FormatUtils
import com.example.platform.AudioUsageCategory
import com.example.platform.PdfExporter
import com.example.ui.components.CircularTimePickerDialog
import com.example.ui.components.CompactDatePickerField
import com.example.ui.components.MawaqeetCard
import com.example.ui.components.MawaqeetEmptyState
import com.example.ui.components.NearestEventCard
import com.example.ui.components.PdfExportPreviewDialog
import com.example.ui.components.ResponsiveWeekdaySelector
import com.example.ui.components.SoundPickerField
import com.example.ui.components.mawaqeetBottomClearance
import com.example.ui.components.mawaqeetFabBottomOffset
import com.example.platform.PdfValidationSummary
import com.example.ui.theme.LocalMawaqeetTokens
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

private val MedRecurrenceTypes = listOf(
    "NONE" to "مرة واحدة",
    "DAILY" to "يومياً",
    "WEEKLY" to "أسبوعياً",
    "MONTHLY" to "شهرياً",
    "YEARLY" to "سنوياً",
    "CUSTOM" to "مخصص"
)

private val WeekdayLabels = listOf(
    6 to "السبت",
    7 to "الأحد",
    1 to "الاثنين",
    2 to "الثلاثاء",
    3 to "الأربعاء",
    4 to "الخميس",
    5 to "الجمعة"
)

private val MedAlertModes = listOf(
    "FULLSCREEN" to "شاشة كاملة",
    "POPUP" to "منبثق",
    "STANDARD" to "قياسي"
)

@Composable
fun MedicationScreen(
    medications: List<MedicationEntity>,
    people: List<MedicationPersonEntity>,
    doseLogs: List<MedicationDoseLogEntity>,
    medicationReminders: List<MedicationReminderEntity> = emptyList(),
    customSounds: List<CustomSoundEntity> = emptyList(),
    primaryCalendarSystem: String = "GREGORIAN",
    hijriOffsetDays: Int = 0,
    weekStartDay: Int = 6,
    use24Hour: Boolean = false,
    fontKey: String = "THMANYAH",
    onUpsertPerson: (MedicationPersonEntity) -> Unit,
    onUpsertMed: (MedicationEntity) -> Unit,
    onDeleteMed: (MedicationEntity) -> Unit,
    onUpsertMedicationReminder: (MedicationReminderEntity) -> Unit = {},
    onDeleteMedicationReminder: (MedicationReminderEntity) -> Unit = {},
    onRecordDose: (MedicationDoseLogEntity, String) -> Unit,
    onAddCustomSound: (CustomSoundEntity) -> Unit = {},
    onRemoveCustomSound: (CustomSoundEntity) -> Unit = {},
    onRenameCustomSound: ((CustomSoundEntity, String) -> Unit)? = null,
    onCheckSoundUsages: (suspend (String) -> List<String>)? = null
) {
    val context = LocalContext.current
    val tokens = LocalMawaqeetTokens.current
    var showAddMed by remember { mutableStateOf(false) }
    var editingMed by remember { mutableStateOf<MedicationEntity?>(null) }
    var showAddPerson by remember { mutableStateOf(false) }
    var detailMedId by remember { mutableStateOf<Long?>(null) }
    var editingReminderForMed by remember { mutableStateOf<Pair<MedicationEntity, MedicationReminderEntity?>?>(null) }
    var showPdfDialog by remember { mutableStateOf(false) }

    val detailMed = remember(medications, detailMedId) { medications.firstOrNull { it.id == detailMedId } }
    val overdueLogs = remember(doseLogs) {
        doseLogs.filter { it.status == "PENDING" && it.scheduledEpochMillis < System.currentTimeMillis() }
    }
    val peopleMap = remember(people) { people.associateBy { it.id } }

    if (showPdfDialog) {
        val estPages = kotlin.math.max(1, (medications.size + 9) / 10)
        PdfExportPreviewDialog(
            summary = PdfValidationSummary(
                title = "مواقيت — سجل الأدوية المحلي (${medications.size} دواء)",
                estimatedPages = estPages,
                tableCount = 1,
                imageCount = 0,
                missingImageCount = 0,
                checklistCount = 0,
                drawingCount = 0,
                warnings = if (medications.isEmpty()) listOf("لا توجد أدوية مسجلة حالياً؛ سيُنشأ ملف PDF فارغ بالملاحظة التوضيحية.") else emptyList()
            ),
            suggestedFileName = "mawaqeet_medications.pdf",
            onGeneratePdf = { mode ->
                PdfExporter.exportMedicationsPdfAsync(
                    context = context,
                    medications = medications,
                    people = people,
                    fontKey = fontKey,
                    appearanceMode = mode
                )
            },
            onDismiss = { showPdfDialog = false }
        )
    }

    if (showAddPerson) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddPerson = false },
            title = { Text("إضافة شخص") },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("اسم الشخص") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("med_person_name_input")
                )
            },
            confirmButton = {
                Button(
                    onClick = { onUpsertPerson(MedicationPersonEntity(name = name.trim())); showAddPerson = false },
                    enabled = name.isNotBlank(),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text("حفظ") }
            },
            dismissButton = { TextButton(onClick = { showAddPerson = false }, modifier = Modifier.heightIn(min = 48.dp)) { Text("إلغاء") } }
        )
    }

    if (showAddMed || editingMed != null) {
        MedicationEditorDialog(
            existing = editingMed,
            people = people,
            customSounds = customSounds,
            primaryCalendarSystem = primaryCalendarSystem,
            hijriOffsetDays = hijriOffsetDays,
            weekStartDay = weekStartDay,
            onAddCustomSound = onAddCustomSound,
            onRemoveCustomSound = onRemoveCustomSound,
            onRenameCustomSound = onRenameCustomSound,
            onCheckSoundUsages = onCheckSoundUsages,
            onDismiss = { showAddMed = false; editingMed = null },
            onSave = { med ->
                onUpsertMed(med)
                showAddMed = false
                editingMed = null
            }
        )
    }

    if (editingReminderForMed != null) {
        val (med, existingRem) = editingReminderForMed!!
        MedicationReminderEditorDialog(
            medication = med,
            existing = existingRem,
            customSounds = customSounds,
            primaryCalendarSystem = primaryCalendarSystem,
            hijriOffsetDays = hijriOffsetDays,
            weekStartDay = weekStartDay,
            use24Hour = use24Hour,
            onAddCustomSound = onAddCustomSound,
            onRemoveCustomSound = onRemoveCustomSound,
            onRenameCustomSound = onRenameCustomSound,
            onCheckSoundUsages = onCheckSoundUsages,
            onDismiss = { editingReminderForMed = null },
            onSave = { reminder ->
                onUpsertMedicationReminder(reminder)
                editingReminderForMed = null
            }
        )
    }

    if (detailMed != null) {
        val m = detailMed
        val rems = medicationReminders.filter { it.medicationId == m.id }.sortedWith(compareBy({ it.hour24 }, { it.minute }))
        AlertDialog(
            onDismissRequest = { detailMedId = null },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Text(m.name, modifier = Modifier.weight(1f))
                    IconButton(onClick = { editingMed = m; detailMedId = null }) {
                        Icon(Icons.Rounded.Edit, contentDescription = "تعديل الدواء", tint = tokens.goldText)
                    }
                }
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("الجرعة المسجلة: ${m.doseText}", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "الجدول الأساسي: ${if (m.schedulePattern == "FIXED_INTERVAL") "كل ${m.intervalHours} ساعة" else m.exactTimesCsv}",
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.secondaryText
                    )
                    if (m.stockEnabled) {
                        Text(
                            "المخزون الحالي: ${m.currentStock}" + if (m.currentStock <= m.lowStockThreshold) " (منخفض)" else "",
                            color = if (m.currentStock <= m.lowStockThreshold) tokens.errorColor else MaterialTheme.colorScheme.onSurface
                        )
                    }
                    if (m.instructions.isNotBlank()) Text("التعليمات: ${m.instructions}", style = MaterialTheme.typography.bodySmall)

                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("التذكيرات المستقلة (${rems.size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        TextButton(
                            onClick = { editingReminderForMed = m to null },
                            modifier = Modifier.heightIn(min = 48.dp).testTag("med_add_reminder_btn")
                        ) {
                            Icon(Icons.Rounded.AddAlarm, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("تذكير")
                        }
                    }

                    if (rems.isEmpty()) {
                        Text(
                            "لا توجد تذكيرات مستقلة بعد. أضف تذكيراً بوقته وتكراره ونغمته المستقلة.",
                            style = MaterialTheme.typography.bodySmall,
                            color = tokens.secondaryText
                        )
                    } else {
                        rems.forEach { r ->
                            val timeLabel = formatMedTime(r.hour24, r.minute, use24Hour)
                            val recLabel = MedRecurrenceTypes.firstOrNull { it.first == r.recurrenceType }?.second ?: r.recurrenceType
                            MawaqeetCard(contentPadding = 10.dp) {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = r.label.ifBlank { timeLabel },
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = "$timeLabel • $recLabel" +
                                                (if (!r.endDateIso.isNullOrBlank()) " • حتى ${r.endDateIso}" else ""),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = tokens.secondaryText
                                        )
                                    }
                                    Switch(
                                        checked = r.isEnabled,
                                        onCheckedChange = { onUpsertMedicationReminder(r.copy(isEnabled = it)) },
                                        modifier = Modifier.testTag("med_reminder_toggle_${r.id}")
                                    )
                                    IconButton(onClick = { editingReminderForMed = m to r }) {
                                        Icon(Icons.Rounded.Edit, contentDescription = "تعديل التذكير", tint = tokens.goldText)
                                    }
                                    IconButton(onClick = { onDeleteMedicationReminder(r) }) {
                                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "حذف التذكير", tint = tokens.errorColor)
                                    }
                                }
                            }
                        }
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                    Text(
                        "هذه الأداة للتنظيم والتذكير المحلي فقط ولا تقدّم أي توصيات طبية أو تعديل للجرعات.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(
                        onClick = {
                            onUpsertMed(m.copy(pausedUntilEpochMillis = System.currentTimeMillis() + 86_400_000L))
                            detailMedId = null
                        },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    ) { Text("إيقاف مؤقت ليوم واحد") }
                }
            },
            confirmButton = { TextButton(onClick = { detailMedId = null }, modifier = Modifier.heightIn(min = 48.dp)) { Text("إغلاق") } },
            dismissButton = {
                TextButton(
                    onClick = { onDeleteMed(m); detailMedId = null },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text("حذف الدواء", color = tokens.errorColor) }
            }
        )
    }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(horizontal = tokens.spacing.screenPadding),
            contentPadding = PaddingValues(top = 6.dp, bottom = mawaqeetBottomClearance(extra = 12.dp)),
            verticalArrangement = Arrangement.spacedBy(tokens.spacing.itemGap)
        ) {
            item {
                val firstMed = medications.firstOrNull()
                val firstMedRems = firstMed?.let { fm ->
                    medicationReminders.filter { it.medicationId == fm.id && it.isEnabled }
                        .sortedWith(compareBy({ it.hour24 }, { it.minute }))
                }.orEmpty()
                val nearestTimeLabel = firstMedRems.firstOrNull()?.let { formatMedTime(it.hour24, it.minute, use24Hour) }
                    ?: firstMed?.exactTimesCsv
                NearestEventCard(
                    badgeLabel = "أقرب جرعة قادمة",
                    eventTitle = firstMed?.let { "${it.name} — ${it.doseText}" },
                    eventDateTime = nearestTimeLabel,
                    countdownText = firstMed?.let { if (firstMedRems.isNotEmpty()) "${firstMedRems.size} تذكير" else "مجدولة" },
                    emptyMessage = "لا توجد أدوية مسجلة حالياً",
                    icon = Icons.Rounded.Medication,
                    onClick = { firstMed?.let { detailMedId = it.id } }
                )
            }

            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(onClick = { showAddPerson = true }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                        Text("+ شخص")
                    }
                    OutlinedButton(
                        onClick = { showPdfDialog = true },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("med_export_pdf_btn")
                    ) {
                        Icon(Icons.Rounded.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("تصدير PDF")
                    }
                }
            }

            if (overdueLogs.isNotEmpty()) {
                item {
                    MawaqeetCard(borderColor = tokens.errorColor.copy(alpha = 0.6f)) {
                        Text("جرعات متأخرة (${overdueLogs.size})", style = MaterialTheme.typography.titleSmall, color = tokens.errorColor)
                        overdueLogs.take(3).forEach { log ->
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("${log.medicationName} — ${log.personName}", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                                TextButton(onClick = { onRecordDose(log, "TAKEN") }, modifier = Modifier.heightIn(min = 48.dp)) {
                                    Text("تم تناولها")
                                }
                            }
                        }
                    }
                }
            }

            if (medications.isEmpty()) {
                item {
                    MawaqeetEmptyState(
                        icon = Icons.Rounded.Medication,
                        title = "سجل الأدوية",
                        subtitle = "أداة تنظيم وتذكير محلية فقط. أدخل الأدوية وتذكيراتها كما وصفها لك المختص.",
                        actionLabel = "إضافة دواء",
                        onAction = { showAddMed = true }
                    )
                }
            } else {
                items(medications, key = { it.id }) { med ->
                    val names = med.personIdsCsv.split(",")
                        .mapNotNull { it.toLongOrNull() }
                        .mapNotNull { peopleMap[it]?.name }
                        .joinToString("، ")
                    val remList = medicationReminders.filter { it.medicationId == med.id }
                    val remSummary = remList.take(3).joinToString(" • ") { formatMedTime(it.hour24, it.minute, use24Hour) }
                    MawaqeetCard(onClick = { detailMedId = med.id }, contentPadding = 12.dp) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(med.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                Text(med.doseText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                if (remList.isNotEmpty()) {
                                    Text(
                                        "التذكيرات (${remList.count { it.isEnabled }}/${remList.size}): $remSummary",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = tokens.goldText
                                    )
                                }
                                if (names.isNotBlank()) Text("الأشخاص: $names", style = MaterialTheme.typography.bodySmall, color = tokens.secondaryText)
                                if (med.stockEnabled) {
                                    Text(
                                        "المخزون: ${med.currentStock}" + if (med.currentStock <= med.lowStockThreshold) " (منخفض)" else "",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (med.currentStock <= med.lowStockThreshold) tokens.errorColor else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            TextButton(onClick = { detailMedId = med.id }, modifier = Modifier.heightIn(min = 48.dp)) { Text("التذكيرات") }
                        }
                    }
                }
            }
        }

        FloatingActionButton(
            onClick = { showAddMed = true },
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 20.dp, bottom = mawaqeetFabBottomOffset(gap = 10.dp, insideScaffold = false))
                .testTag("medication_add_fab")
        ) { Icon(Icons.Rounded.Add, contentDescription = "إضافة دواء") }
    }
}

@Composable
private fun MedicationEditorDialog(
    existing: MedicationEntity?,
    people: List<MedicationPersonEntity>,
    customSounds: List<CustomSoundEntity>,
    primaryCalendarSystem: String,
    hijriOffsetDays: Int,
    weekStartDay: Int,
    onAddCustomSound: (CustomSoundEntity) -> Unit,
    onRemoveCustomSound: (CustomSoundEntity) -> Unit,
    onRenameCustomSound: ((CustomSoundEntity, String) -> Unit)?,
    onCheckSoundUsages: (suspend (String) -> List<String>)?,
    onDismiss: () -> Unit,
    onSave: (MedicationEntity) -> Unit
) {
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var dose by remember { mutableStateOf(existing?.doseText ?: "") }
    var pattern by remember { mutableStateOf(existing?.schedulePattern ?: "EXACT_TIMES") }
    var times by remember { mutableStateOf(existing?.exactTimesCsv ?: "08:00,20:00") }
    var intervalH by remember { mutableStateOf((existing?.intervalHours ?: 8).toString()) }
    var startDate by remember {
        mutableStateOf(
            existing?.startDateIso?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: LocalDate.now()
        )
    }
    var endDate by remember {
        mutableStateOf(existing?.endDateIso?.let { runCatching { LocalDate.parse(it) }.getOrNull() })
    }
    var stockEnabled by remember { mutableStateOf(existing?.stockEnabled ?: false) }
    var stockQty by remember { mutableStateOf((existing?.currentStock ?: 20).toString()) }
    var instructions by remember { mutableStateOf(existing?.instructions ?: "") }
    var selectedPersonIds by remember {
        mutableStateOf(
            existing?.personIdsCsv?.split(",")?.mapNotNull { it.toLongOrNull() }?.toSet() ?: emptySet()
        )
    }
    var soundKey by remember { mutableStateOf(existing?.alertSoundKey ?: "SOFT_BELL") }
    var soundUri by remember { mutableStateOf(existing?.alertSoundUri) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "دواء جديد" else "تعديل الدواء") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("اسم الدواء") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = dose, onValueChange = { dose = it }, label = { Text("الجرعة كما وصفها المختص") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                CompactDatePickerField(
                    label = "تاريخ البداية",
                    selectedDate = startDate,
                    primaryCalendarSystem = primaryCalendarSystem,
                    hijriOffsetDays = hijriOffsetDays,
                    weekStartDay = weekStartDay,
                    onSelect = { startDate = it },
                    testTag = "med_start_date"
                )
                CompactDatePickerField(
                    label = "تاريخ النهاية (اختياري)",
                    selectedDate = endDate,
                    placeholder = "مستمر بدون نهاية",
                    primaryCalendarSystem = primaryCalendarSystem,
                    hijriOffsetDays = hijriOffsetDays,
                    weekStartDay = weekStartDay,
                    onSelect = { endDate = it },
                    onClear = { endDate = null },
                    testTag = "med_end_date"
                )
                Text("نمط الجدول الافتراضي", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf("EXACT_TIMES" to "أوقات", "FIXED_INTERVAL" to "كل N س", "TIMES_PER_DAY" to "مرات/يوم").forEach { (k, lbl) ->
                        FilterChip(
                            selected = pattern == k,
                            onClick = { pattern = k },
                            label = { Text(lbl, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center) },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        )
                    }
                }
                if (pattern == "FIXED_INTERVAL") {
                    OutlinedTextField(
                        value = intervalH,
                        onValueChange = { intervalH = it.filter { c -> c.isDigit() } },
                        label = { Text("الفاصل بالساعات") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    OutlinedTextField(
                        value = times,
                        onValueChange = { times = it },
                        label = { Text("الأوقات (مثال 08:00,20:00)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (people.isNotEmpty()) {
                    Text("الأشخاص المستخدمون:", style = MaterialTheme.typography.labelMedium)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(people, key = { it.id }) { p ->
                            val sel = p.id in selectedPersonIds
                            FilterChip(
                                selected = sel,
                                onClick = { selectedPersonIds = if (sel) selectedPersonIds - p.id else selectedPersonIds + p.id },
                                label = { Text(p.name) },
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                        }
                    }
                }
                SoundPickerField(
                    label = "نغمة التنبيه الافتراضية",
                    selectedSoundKey = soundKey,
                    selectedSoundUri = soundUri,
                    isAdhan = false,
                    usageCategory = AudioUsageCategory.ALARM,
                    customSounds = customSounds,
                    onSelect = { k, u -> soundKey = k; soundUri = u },
                    onAddCustomSound = onAddCustomSound,
                    onRemoveCustomSound = onRemoveCustomSound,
                    onRenameCustomSound = onRenameCustomSound,
                    onCheckSoundUsages = onCheckSoundUsages,
                    testTag = "medication_add_sound_picker"
                )
                OutlinedTextField(value = instructions, onValueChange = { instructions = it }, label = { Text("التعليمات (اختياري)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Text("إدارة المخزون (اختياري)")
                    Switch(checked = stockEnabled, onCheckedChange = { stockEnabled = it })
                }
                if (stockEnabled) {
                    OutlinedTextField(
                        value = stockQty,
                        onValueChange = { stockQty = it.filter { c -> c.isDigit() } },
                        label = { Text("الكمية الحالية") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val base = existing ?: MedicationEntity(name = "", doseText = "", startDateIso = startDate.toString())
                    onSave(
                        base.copy(
                            name = name.trim(),
                            doseText = dose.trim(),
                            personIdsCsv = selectedPersonIds.joinToString(","),
                            startDateIso = startDate.toString(),
                            endDateIso = endDate?.toString(),
                            isOngoing = endDate == null,
                            schedulePattern = pattern,
                            intervalHours = intervalH.toIntOrNull()?.coerceAtLeast(1) ?: 8,
                            exactTimesCsv = times.trim(),
                            instructions = instructions.trim(),
                            alertSoundKey = soundKey,
                            alertSoundUri = soundUri,
                            stockEnabled = stockEnabled,
                            currentStock = stockQty.toIntOrNull() ?: 0
                        )
                    )
                },
                enabled = name.isNotBlank() && dose.isNotBlank(),
                modifier = Modifier.heightIn(min = 48.dp)
            ) { Text("حفظ") }
        },
        dismissButton = { TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("إلغاء") } }
    )
}

@Composable
private fun MedicationReminderEditorDialog(
    medication: MedicationEntity,
    existing: MedicationReminderEntity?,
    customSounds: List<CustomSoundEntity>,
    primaryCalendarSystem: String,
    hijriOffsetDays: Int,
    weekStartDay: Int,
    use24Hour: Boolean,
    onAddCustomSound: (CustomSoundEntity) -> Unit,
    onRemoveCustomSound: (CustomSoundEntity) -> Unit,
    onRenameCustomSound: ((CustomSoundEntity, String) -> Unit)?,
    onCheckSoundUsages: (suspend (String) -> List<String>)?,
    onDismiss: () -> Unit,
    onSave: (MedicationReminderEntity) -> Unit
) {
    val tokens = LocalMawaqeetTokens.current
    var label by remember { mutableStateOf(existing?.label ?: "") }
    var hour24 by remember { mutableIntStateOf(existing?.hour24 ?: 8) }
    var minute by remember { mutableIntStateOf(existing?.minute ?: 0) }
    var showTimePicker by remember { mutableStateOf(false) }
    var isEnabled by remember { mutableStateOf(existing?.isEnabled ?: true) }
    var recurrenceType by remember { mutableStateOf(existing?.recurrenceType ?: "DAILY") }
    var intervalText by remember { mutableStateOf((existing?.recurrenceInterval ?: 1).toString()) }
    var unit by remember { mutableStateOf(existing?.recurrenceUnit ?: "DAY") }
    var selectedDays by remember {
        mutableStateOf(
            existing?.weekdaysCsv?.split(",")?.mapNotNull { it.trim().toIntOrNull() }?.toSet() ?: emptySet()
        )
    }
    var dayOfMonthText by remember { mutableStateOf((existing?.dayOfMonth ?: LocalDate.now().dayOfMonth).toString()) }
    var startDate by remember {
        mutableStateOf(
            existing?.startDateIso?.takeIf { it.isNotBlank() }?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
                ?: LocalDate.now()
        )
    }
    var endDate by remember {
        mutableStateOf(existing?.endDateIso?.takeIf { it.isNotBlank() }?.let { runCatching { LocalDate.parse(it) }.getOrNull() })
    }
    var alertMode by remember { mutableStateOf(existing?.alertMode ?: "FULLSCREEN") }
    var soundKey by remember { mutableStateOf(existing?.soundKey ?: medication.alertSoundKey) }
    var soundUri by remember { mutableStateOf(existing?.soundUri ?: medication.alertSoundUri) }

    if (showTimePicker) {
        CircularTimePickerDialog(
            initialHour24 = hour24,
            initialMinute = minute,
            use24Hour = use24Hour,
            title = "وقت تذكير الدواء",
            onDismiss = { showTimePicker = false },
            onConfirm = { h, m -> hour24 = h; minute = m; showTimePicker = false }
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "تذكير جديد — ${medication.name}" else "تعديل التذكير") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text("عنوان التذكير (اختياري)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedButton(
                    onClick = { showTimePicker = true },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("med_rem_time_btn")
                ) {
                    Icon(Icons.Rounded.Schedule, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("الوقت: ${formatMedTime(hour24, minute, use24Hour)}")
                }
                Text("التكرار", style = MaterialTheme.typography.labelMedium)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(MedRecurrenceTypes) { (k, lbl) ->
                        FilterChip(
                            selected = recurrenceType == k,
                            onClick = { recurrenceType = k },
                            label = { Text(lbl) },
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                    }
                }
                if (recurrenceType == "WEEKLY") {
                    ResponsiveWeekdaySelector(
                        selectedDays = selectedDays,
                        onToggleDay = { dVal ->
                            selectedDays = if (dVal in selectedDays) selectedDays - dVal else selectedDays + dVal
                        },
                        testTagPrefix = "med_rem_day"
                    )
                }
                if (recurrenceType == "MONTHLY") {
                    OutlinedTextField(
                        value = dayOfMonthText,
                        onValueChange = { dayOfMonthText = it.filter { c -> c.isDigit() } },
                        label = { Text("يوم الشهر (1-31)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (recurrenceType == "CUSTOM") {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = intervalText,
                            onValueChange = { intervalText = it.filter { c -> c.isDigit() } },
                            label = { Text("كل") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(0.6f)
                        )
                        listOf("DAY" to "يوم", "WEEK" to "أسبوع", "MONTH" to "شهر").forEach { (u, lbl) ->
                            FilterChip(
                                selected = unit == u,
                                onClick = { unit = u },
                                label = { Text(lbl) },
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                        }
                    }
                }
                CompactDatePickerField(
                    label = "تاريخ البداية",
                    selectedDate = startDate,
                    primaryCalendarSystem = primaryCalendarSystem,
                    hijriOffsetDays = hijriOffsetDays,
                    weekStartDay = weekStartDay,
                    onSelect = { startDate = it },
                    testTag = "med_rem_start_date"
                )
                CompactDatePickerField(
                    label = "تاريخ النهاية (اختياري)",
                    selectedDate = endDate,
                    placeholder = "بدون تاريخ انتهاء",
                    primaryCalendarSystem = primaryCalendarSystem,
                    hijriOffsetDays = hijriOffsetDays,
                    weekStartDay = weekStartDay,
                    onSelect = { endDate = it },
                    onClear = { endDate = null },
                    testTag = "med_rem_end_date"
                )
                Text("نمط التنبيه", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    MedAlertModes.forEach { (k, lbl) ->
                        FilterChip(
                            selected = alertMode == k,
                            onClick = { alertMode = k },
                            label = { Text(lbl, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center) },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        )
                    }
                }
                SoundPickerField(
                    label = "نغمة هذا التذكير",
                    selectedSoundKey = soundKey,
                    selectedSoundUri = soundUri,
                    isAdhan = false,
                    usageCategory = AudioUsageCategory.ALARM,
                    customSounds = customSounds,
                    onSelect = { k, u -> soundKey = k; soundUri = u },
                    onAddCustomSound = onAddCustomSound,
                    onRemoveCustomSound = onRemoveCustomSound,
                    onRenameCustomSound = onRenameCustomSound,
                    onCheckSoundUsages = onCheckSoundUsages,
                    testTag = "med_rem_sound_picker"
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Text("مفعّل", color = tokens.secondaryText)
                    Switch(checked = isEnabled, onCheckedChange = { isEnabled = it })
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val base = existing ?: MedicationReminderEntity(medicationId = medication.id)
                    onSave(
                        base.copy(
                            label = label.trim(),
                            hour24 = hour24,
                            minute = minute,
                            isEnabled = isEnabled,
                            recurrenceType = recurrenceType,
                            recurrenceInterval = intervalText.toIntOrNull()?.coerceAtLeast(1) ?: 1,
                            recurrenceUnit = unit,
                            weekdaysCsv = selectedDays.sorted().joinToString(","),
                            dayOfMonth = dayOfMonthText.toIntOrNull()?.coerceIn(1, 31) ?: startDate.dayOfMonth,
                            startDateIso = startDate.toString(),
                            endDateIso = endDate?.toString(),
                            alertMode = alertMode,
                            soundKey = soundKey,
                            soundUri = soundUri
                        )
                    )
                },
                modifier = Modifier.heightIn(min = 48.dp)
            ) { Text("حفظ التذكير") }
        },
        dismissButton = { TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("إلغاء") } }
    )
}

private fun formatMedTime(hour24: Int, minute: Int, use24Hour: Boolean): String {
    val t = LocalTime.of(hour24.coerceIn(0, 23), minute.coerceIn(0, 59))
    return if (use24Hour) {
        FormatUtils.ltr(t.format(DateTimeFormatter.ofPattern("HH:mm")))
    } else {
        val h12 = when {
            hour24 == 0 -> 12
            hour24 > 12 -> hour24 - 12
            else -> hour24
        }
        val period = if (hour24 >= 12) "م" else "ص"
        "${FormatUtils.ltr("$h12:${"%02d".format(minute)}")} $period"
    }
}
