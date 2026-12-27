package com.example.ui.screens.appointments

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.local.*
import com.example.platform.PdfExporter
import com.example.ui.components.MawaqeetCard
import com.example.ui.components.MawaqeetEmptyState
import com.example.ui.components.NearestEventCard
import com.example.ui.components.SoundPickerField
import com.example.ui.theme.LocalMawaqeetTokens
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun MedicationScreen(
    medications: List<MedicationEntity>,
    people: List<MedicationPersonEntity>,
    doseLogs: List<MedicationDoseLogEntity>,
    customSounds: List<CustomSoundEntity> = emptyList(),
    onUpsertPerson: (MedicationPersonEntity) -> Unit,
    onUpsertMed: (MedicationEntity) -> Unit,
    onDeleteMed: (MedicationEntity) -> Unit,
    onRecordDose: (MedicationDoseLogEntity, String) -> Unit,
    onAddCustomSound: (CustomSoundEntity) -> Unit = {},
    onRemoveCustomSound: (CustomSoundEntity) -> Unit = {}
) {
    val context = LocalContext.current
    val tokens = LocalMawaqeetTokens.current
    var showAddMed by remember { mutableStateOf(false) }
    var showAddPerson by remember { mutableStateOf(false) }
    var detailMed by remember { mutableStateOf<MedicationEntity?>(null) }
    var pdfMessage by remember { mutableStateOf<String?>(null) }

    val overdueLogs = remember(doseLogs) {
        doseLogs.filter { it.status == "PENDING" && it.scheduledEpochMillis < System.currentTimeMillis() }
    }
    val peopleMap = remember(people) { people.associateBy { it.id } }

    if (showAddPerson) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddPerson = false },
            title = { Text("إضافة شخص") },
            text = { OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("اسم الشخص") }, singleLine = true) },
            confirmButton = {
                Button(onClick = { onUpsertPerson(MedicationPersonEntity(name = name.trim())); showAddPerson = false }, enabled = name.isNotBlank()) { Text("حفظ") }
            },
            dismissButton = { TextButton(onClick = { showAddPerson = false }) { Text("إلغاء") } }
        )
    }

    if (showAddMed) {
        var name by remember { mutableStateOf("") }
        var dose by remember { mutableStateOf("") }
        var pattern by remember { mutableStateOf("EXACT_TIMES") }
        var times by remember { mutableStateOf("08:00,20:00") }
        var intervalH by remember { mutableStateOf("8") }
        var stockEnabled by remember { mutableStateOf(false) }
        var stockQty by remember { mutableStateOf("20") }
        var instructions by remember { mutableStateOf("") }
        var selectedPersonIds by remember { mutableStateOf(setOf<Long>()) }
        var soundKey by remember { mutableStateOf("SOFT_BELL") }
        var soundUri by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { showAddMed = false },
            title = { Text("دواء جديد") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("اسم الدواء") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = dose, onValueChange = { dose = it }, label = { Text("الجرعة كما وصفها المختص") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Text("نمط الجدول", style = MaterialTheme.typography.labelMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf("EXACT_TIMES" to "أوقات محددة", "FIXED_INTERVAL" to "كل N ساعة", "TIMES_PER_DAY" to "مرات/يوم").forEach { (k, lbl) ->
                            FilterChip(selected = pattern == k, onClick = { pattern = k }, label = { Text(lbl, maxLines = 1) }, modifier = Modifier.weight(1f).heightIn(min = 48.dp))
                        }
                    }
                    if (pattern == "FIXED_INTERVAL") {
                        OutlinedTextField(value = intervalH, onValueChange = { intervalH = it.filter { c -> c.isDigit() } }, label = { Text("الفاصل بالساعات") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
                    } else {
                        OutlinedTextField(value = times, onValueChange = { times = it }, label = { Text("الأوقات (مثال 08:00,20:00)") }, singleLine = true)
                    }
                    if (people.isNotEmpty()) {
                        Text("الأشخاص المستخدمون:", style = MaterialTheme.typography.labelMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            people.forEach { p ->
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
                        label = "نغمة تنبيه الدواء",
                        selectedSoundKey = soundKey,
                        selectedSoundUri = soundUri,
                        isAdhan = false,
                        customSounds = customSounds,
                        onSelect = { k, u -> soundKey = k; soundUri = u },
                        onAddCustomSound = onAddCustomSound,
                        onRemoveCustomSound = onRemoveCustomSound,
                        testTag = "medication_add_sound_picker"
                    )
                    OutlinedTextField(value = instructions, onValueChange = { instructions = it }, label = { Text("التعليمات (اختياري)") }, singleLine = true)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Text("إدارة المخزون (اختياري)")
                        Switch(checked = stockEnabled, onCheckedChange = { stockEnabled = it })
                    }
                    if (stockEnabled) {
                        OutlinedTextField(value = stockQty, onValueChange = { stockQty = it.filter { c -> c.isDigit() } }, label = { Text("الكمية الحالية") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onUpsertMed(
                            MedicationEntity(
                                name = name.trim(),
                                doseText = dose.trim(),
                                personIdsCsv = selectedPersonIds.joinToString(","),
                                startDateIso = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()),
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
                        showAddMed = false
                    },
                    enabled = name.isNotBlank() && dose.isNotBlank()
                ) { Text("حفظ") }
            },
            dismissButton = { TextButton(onClick = { showAddMed = false }) { Text("إلغاء") } }
        )
    }

    if (detailMed != null) {
        val m = detailMed!!
        AlertDialog(
            onDismissRequest = { detailMed = null },
            title = { Text(m.name) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("الجرعة: ${m.doseText}")
                    Text("النمط: ${m.schedulePattern} (${if (m.schedulePattern == "FIXED_INTERVAL") "كل ${m.intervalHours} ساعة" else m.exactTimesCsv})")
                    if (m.stockEnabled) Text("المخزون الحالي: ${m.currentStock}")
                    if (m.instructions.isNotBlank()) Text("التعليمات: ${m.instructions}")
                    SoundPickerField(
                        label = "نغمة تنبيه هذا الدواء",
                        selectedSoundKey = m.alertSoundKey,
                        selectedSoundUri = m.alertSoundUri,
                        isAdhan = false,
                        customSounds = customSounds,
                        volume = m.alertVolume,
                        onSelect = { k, u ->
                            val updated = m.copy(alertSoundKey = k, alertSoundUri = u)
                            onUpsertMed(updated)
                            detailMed = updated
                        },
                        onAddCustomSound = onAddCustomSound,
                        onRemoveCustomSound = onRemoveCustomSound,
                        testTag = "medication_detail_sound_picker"
                    )
                    Text("هذه الأداة للتنظيم والتذكير فقط ولا تقدّم أي نصيحة طبية أو تعديل جرعات.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            onUpsertMed(m.copy(pausedUntilEpochMillis = System.currentTimeMillis() + 86_400_000L))
                            detailMed = null
                        }) { Text("إيقاف مؤقت (يوم)") }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { detailMed = null }) { Text("إغلاق") } },
            dismissButton = {
                TextButton(onClick = { onDeleteMed(m); detailMed = null }) {
                    Text("حذف", color = tokens.errorColor)
                }
            }
        )
    }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(horizontal = tokens.spacing.screenPadding),
            contentPadding = PaddingValues(top = 6.dp, bottom = 100.dp),
            verticalArrangement = Arrangement.spacedBy(tokens.spacing.itemGap)
        ) {
            item {
                NearestEventCard(
                    badgeLabel = "أقرب جرعة قادمة",
                    eventTitle = medications.firstOrNull()?.let { "${it.name} — ${it.doseText}" },
                    eventDateTime = medications.firstOrNull()?.exactTimesCsv,
                    countdownText = medications.firstOrNull()?.let { "مجدولة" },
                    emptyMessage = "لا توجد أدوية مسجلة حالياً",
                    icon = Icons.Rounded.Medication,
                    onClick = { medications.firstOrNull()?.let { detailMed = it } }
                )
            }

            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(onClick = { showAddPerson = true }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                        Text("+ شخص")
                    }
                    OutlinedButton(
                        onClick = {
                            val file = PdfExporter.exportMedicationsPdf(context, medications, people)
                            if (file != null) {
                                PdfExporter.sharePdf(context, file)
                            } else {
                                pdfMessage = "تعذّر إنشاء ملف PDF حالياً."
                            }
                        },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Rounded.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("تصدير PDF")
                    }
                }
                if (pdfMessage != null) {
                    Text(pdfMessage!!, style = MaterialTheme.typography.bodySmall, color = tokens.errorColor)
                }
            }

            // Dedicated Overdue Doses Summary Card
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
                                TextButton(onClick = { onRecordDose(log, "TAKEN") }) { Text("تم تناولها") }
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
                        subtitle = "أداة تنظيم وتذكير محلية فقط. أدخل الأدوية والجرعات كما وصفها لك المختص.",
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
                    MawaqeetCard(onClick = { detailMed = med }, contentPadding = 12.dp) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(med.name, style = MaterialTheme.typography.titleSmall)
                                Text(med.doseText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                if (names.isNotBlank()) Text("الأشخاص: $names", style = MaterialTheme.typography.bodySmall, color = tokens.goldText)
                                if (med.stockEnabled) {
                                    Text(
                                        "المخزون: ${med.currentStock}" + if (med.currentStock <= med.lowStockThreshold) " (منخفض)" else "",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (med.currentStock <= med.lowStockThreshold) tokens.errorColor else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            TextButton(onClick = { detailMed = med }) { Text("التفاصيل") }
                        }
                    }
                }
            }
        }

        FloatingActionButton(
            onClick = { showAddMed = true },
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier.align(Alignment.BottomStart).navigationBarsPadding().padding(start = 20.dp, bottom = 92.dp)
        ) { Icon(Icons.Rounded.Add, contentDescription = "إضافة دواء") }
    }
}
