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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.local.*
import com.example.domain.format.FormatUtils
import com.example.domain.recurrence.RecurrenceRule
import com.example.ui.components.MawaqeetCard
import com.example.ui.components.MawaqeetEmptyState
import com.example.ui.components.MawaqeetSearchField
import com.example.ui.components.NearestEventCard
import com.example.ui.components.RecurrenceConfigSection
import com.example.ui.components.SoundPickerField
import com.example.ui.theme.LocalMawaqeetTokens
import java.time.Instant
import java.time.ZoneId

private val FinancialTypes = listOf(
    "BILLS" to "فواتير وخدمات",
    "RENT" to "إيجار",
    "INSTALLMENTS" to "أقساط",
    "DEBTS" to "ديون شخصية",
    "SUBSCRIPTIONS" to "اشتراكات",
    "RECURRING" to "مصاريف متكررة",
    "TAXES" to "ضرائب ورسوم",
    "OTHER" to "التزامات أخرى"
)

@Composable
fun FinancialScreen(
    settings: AppSettingsEntity,
    obligations: List<FinancialObligationEntity>,
    distinctParties: List<String>,
    nowMillis: Long,
    customSounds: List<CustomSoundEntity> = emptyList(),
    onUpdateSettings: ((AppSettingsEntity) -> AppSettingsEntity) -> Unit,
    onSaveObligation: (FinancialObligationEntity, List<FinancialInstallmentEntity>) -> Unit,
    onRecordPayment: (Long, Double, String, String) -> Unit,
    onDeleteObligation: (FinancialObligationEntity) -> Unit,
    onAddCustomSound: (CustomSoundEntity) -> Unit = {},
    onRemoveCustomSound: (CustomSoundEntity) -> Unit = {}
) {
    val tokens = LocalMawaqeetTokens.current
    var showAdd by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var paymentTarget by remember { mutableStateOf<FinancialObligationEntity?>(null) }

    // First-open retention prompt explaining local phone storage
    if (!settings.financialHistoryPromptShown) {
        AlertDialog(
            onDismissRequest = { onUpdateSettings { it.copy(financialHistoryPromptShown = true) } },
            title = { Text("الاحتفاظ بالسجل المالي المكتمل") },
            text = {
                Text("هل ترغب بالاحتفاظ بسجلات الالتزامات والمدفوعات المكتملة محلياً؟ الاحتفاظ بالسجلات يستهلك قدراً إضافياً من مساحة التخزين المحلية في الهاتف.")
            },
            confirmButton = {
                Button(onClick = { onUpdateSettings { it.copy(retainFinancialHistory = true, financialHistoryPromptShown = true) } }) {
                    Text("الاحتفاظ بالسجل")
                }
            },
            dismissButton = {
                TextButton(onClick = { onUpdateSettings { it.copy(retainFinancialHistory = false, financialHistoryPromptShown = true) } }) {
                    Text("عدم الاحتفاظ")
                }
            }
        )
    }

    if (showAdd) {
        FinancialEditorDialog(
            distinctParties = distinctParties,
            timeZoneId = settings.timeZoneId,
            customSounds = customSounds,
            onAddCustomSound = onAddCustomSound,
            onRemoveCustomSound = onRemoveCustomSound,
            onDismiss = { showAdd = false },
            onSave = { ob, insts ->
                onSaveObligation(ob, insts)
                showAdd = false
            }
        )
    }

    if (paymentTarget != null) {
        val ob = paymentTarget!!
        val remaining = (ob.totalAmount - ob.paidAmount).coerceAtLeast(0.0)
        var amtText by remember { mutableStateOf(remaining.toString()) }
        var method by remember { mutableStateOf(ob.paymentMethod.ifBlank { "تحويل" }) }
        AlertDialog(
            onDismissRequest = { paymentTarget = null },
            title = { Text("تسجيل دفعة — ${ob.title}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("المتبقي: ${FormatUtils.formatAmount(remaining, ob.currencyCode)}", style = MaterialTheme.typography.titleSmall)
                    OutlinedTextField(
                        value = amtText,
                        onValueChange = { amtText = it },
                        label = { Text("مبلغ الدفعة") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true
                    )
                    OutlinedTextField(value = method, onValueChange = { method = it }, label = { Text("طريقة الدفع") }, singleLine = true)
                    Text("ملاحظة: يتم تسجيل الدفعة للتتبع فقط ولا يقوم التطبيق بأي عملية تحويل بنكية.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val v = amtText.toDoubleOrNull() ?: 0.0
                        if (v > 0.0) onRecordPayment(ob.id, v, method, "")
                        paymentTarget = null
                    }
                ) { Text("تسجيل") }
            },
            dismissButton = { TextButton(onClick = { paymentTarget = null }) { Text("إلغاء") } }
        )
    }

    val filtered = remember(obligations, searchQuery) {
        obligations.filter {
            searchQuery.isBlank() || it.title.contains(searchQuery.trim(), true) || it.partyName.contains(searchQuery.trim(), true)
        }
    }
    val overdue = filtered.filter { !it.isSettled && it.dueDateEpochMillis < nowMillis }
    val upcoming = filtered.filter { !it.isSettled && it.dueDateEpochMillis >= nowMillis }
    val nearest = upcoming.firstOrNull()
    val totalOwedByMe = obligations.filter { !it.isSettled && it.direction == "OWED_BY_ME" }.sumOf { it.totalAmount - it.paidAmount }
    val totalOwedToMe = obligations.filter { !it.isSettled && it.direction == "OWED_TO_ME" }.sumOf { it.totalAmount - it.paidAmount }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(horizontal = tokens.spacing.screenPadding),
            contentPadding = PaddingValues(top = 6.dp, bottom = 100.dp),
            verticalArrangement = Arrangement.spacedBy(tokens.spacing.itemGap)
        ) {
            item {
                NearestEventCard(
                    badgeLabel = "أقرب التزام مالي",
                    eventTitle = nearest?.let { "${it.title} — ${FormatUtils.formatAmount(it.totalAmount - it.paidAmount, it.currencyCode)}" },
                    eventDateTime = nearest?.let { FormatUtils.formatDateShortAr(it.dueDateEpochMillis, settings.timeZoneId) },
                    countdownText = nearest?.let { FormatUtils.formatCountdown(it.dueDateEpochMillis - nowMillis) },
                    emptyMessage = "لا توجد التزامات مالية قادمة",
                    icon = Icons.Rounded.AccountBalanceWallet,
                    onClick = { nearest?.let { paymentTarget = it } }
                )
            }

            // Compact financial summary
            item {
                MawaqeetCard(contentPadding = 12.dp) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column {
                            Text("مستحق عليك", style = MaterialTheme.typography.labelSmall, color = tokens.errorColor)
                            Text(FormatUtils.ltr("%.0f".format(totalOwedByMe)), style = MaterialTheme.typography.titleMedium)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("مستحق لك", style = MaterialTheme.typography.labelSmall, color = tokens.successColor)
                            Text(FormatUtils.ltr("%.0f".format(totalOwedToMe)), style = MaterialTheme.typography.titleMedium)
                        }
                    }
                }
            }

            item {
                MawaqeetSearchField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = "ابحث بالاسم أو الجهة (مثل: محمد)...",
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // Dedicated Overdue Installments / Obligations Card
            if (overdue.isNotEmpty()) {
                item {
                    MawaqeetCard(borderColor = tokens.errorColor.copy(alpha = 0.6f)) {
                        Text("التزامات متأخرة (${overdue.size})", style = MaterialTheme.typography.titleSmall, color = tokens.errorColor)
                        overdue.forEach { ob ->
                            Row(modifier = Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("${ob.title} • ${FormatUtils.formatAmount(ob.totalAmount - ob.paidAmount, ob.currencyCode)}", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                                TextButton(onClick = { paymentTarget = ob }) { Text("سداد") }
                            }
                        }
                    }
                }
            }

            if (filtered.isEmpty()) {
                item {
                    MawaqeetEmptyState(
                        icon = Icons.Rounded.AccountBalanceWallet,
                        title = "الالتزامات المالية",
                        subtitle = "تتبّع الفواتير والإيجارات والأقساط والديون والدفعات الجزئية محلياً دون أي ربط بنكي.",
                        actionLabel = "إضافة التزام مالي",
                        onAction = { showAdd = true }
                    )
                }
            } else {
                items(upcoming, key = { it.id }) { ob ->
                    val rem = (ob.totalAmount - ob.paidAmount).coerceAtLeast(0.0)
                    MawaqeetCard(onClick = { paymentTarget = ob }, contentPadding = 12.dp) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(ob.title, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    (if (ob.direction == "OWED_BY_ME") "عليك" else "لك") +
                                        (if (ob.partyName.isNotBlank()) " • ${ob.partyName}" else "") +
                                        " • متبقٍ ${FormatUtils.formatAmount(rem, ob.currencyCode)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (ob.direction == "OWED_BY_ME") tokens.errorColor else tokens.successColor
                                )
                            }
                            IconButton(onClick = { onDeleteObligation(ob) }) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "حذف الالتزام", tint = tokens.errorColor)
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
            modifier = Modifier.align(Alignment.BottomStart).navigationBarsPadding().padding(start = 20.dp, bottom = 92.dp)
        ) { Icon(Icons.Rounded.Add, contentDescription = "إضافة التزام مالي") }
    }
}

@Composable
private fun FinancialEditorDialog(
    distinctParties: List<String>,
    timeZoneId: String,
    customSounds: List<CustomSoundEntity>,
    onAddCustomSound: (CustomSoundEntity) -> Unit,
    onRemoveCustomSound: (CustomSoundEntity) -> Unit,
    onDismiss: () -> Unit,
    onSave: (FinancialObligationEntity, List<FinancialInstallmentEntity>) -> Unit
) {
    var title by remember { mutableStateOf("") }
    var typeKey by remember { mutableStateOf("BILLS") }
    var direction by remember { mutableStateOf("OWED_BY_ME") }
    var party by remember { mutableStateOf("") }
    var currency by remember { mutableStateOf("SAR") }
    var totalText by remember { mutableStateOf("") }
    var installmentsCountText by remember { mutableStateOf("1") }
    val defaultStartIso = remember(timeZoneId) {
        Instant.ofEpochMilli(System.currentTimeMillis() + 7L * 86_400_000L)
            .atZone(ZoneId.of(timeZoneId)).toLocalDate().toString()
    }
    var recRule by remember {
        mutableStateOf(RecurrenceRule(type = "NONE", unit = "MONTH", startDateIso = defaultStartIso))
    }
    var soundKey by remember { mutableStateOf("DEFAULT") }
    var soundUri by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("التزام مالي جديد") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("العنوان") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = direction == "OWED_BY_ME", onClick = { direction = "OWED_BY_ME" }, label = { Text("مستحق عليك") }, modifier = Modifier.weight(1f).heightIn(min = 48.dp))
                    FilterChip(selected = direction == "OWED_TO_ME", onClick = { direction = "OWED_TO_ME" }, label = { Text("مستحق لك") }, modifier = Modifier.weight(1f).heightIn(min = 48.dp))
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(FinancialTypes) { (k, lbl) ->
                        FilterChip(selected = typeKey == k, onClick = { typeKey = k }, label = { Text(lbl) }, modifier = Modifier.heightIn(min = 48.dp))
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = totalText, onValueChange = { totalText = it }, label = { Text("الإجمالي") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = installmentsCountText, onValueChange = { installmentsCountText = it.filter { c -> c.isDigit() } }, label = { Text("عدد الأقساط") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, modifier = Modifier.weight(0.7f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("SAR", "EGP", "USD", "AED").forEach { c ->
                        FilterChip(selected = currency == c, onClick = { currency = c }, label = { Text(FormatUtils.currencyLabelAr(c)) }, modifier = Modifier.weight(1f).heightIn(min = 48.dp))
                    }
                }
                OutlinedTextField(value = party, onValueChange = { party = it }, label = { Text("اسم الشخص / الجهة (اختياري)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (distinctParties.isNotEmpty()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(distinctParties) { p ->
                            AssistChip(onClick = { party = p }, label = { Text(p) })
                        }
                    }
                }
                RecurrenceConfigSection(
                    rule = recRule,
                    defaultStartDateIso = defaultStartIso,
                    onRuleChange = { recRule = it }
                )
                SoundPickerField(
                    label = "نغمة تنبيه الالتزام المالي",
                    selectedSoundKey = soundKey,
                    selectedSoundUri = soundUri,
                    isAdhan = false,
                    customSounds = customSounds,
                    onSelect = { k, u -> soundKey = k; soundUri = u },
                    onAddCustomSound = onAddCustomSound,
                    onRemoveCustomSound = onRemoveCustomSound,
                    testTag = "financial_sound_picker"
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val total = totalText.toDoubleOrNull() ?: 0.0
                    val count = (installmentsCountText.toIntOrNull() ?: 1).coerceAtLeast(1)
                    val baseDue = System.currentTimeMillis() + 7L * 86_400_000L
                    val ob = FinancialObligationEntity(
                        title = title.trim(),
                        typeKey = typeKey,
                        direction = direction,
                        partyName = party.trim(),
                        currencyCode = currency,
                        totalAmount = total,
                        installmentCount = count,
                        dueDateEpochMillis = baseDue,
                        recurrenceType = recRule.type,
                        recurrenceInterval = recRule.interval.coerceAtLeast(1),
                        recurrenceUnit = recRule.unit,
                        recurrenceWeekdaysCsv = recRule.weekdaysCsv,
                        recurrenceStartDateIso = if (recRule.isRecurring) recRule.startDateIso ?: defaultStartIso else null,
                        recurrenceEndDateIso = if (recRule.isRecurring) recRule.endDateIso else null,
                        missingDayPolicy = recRule.missingDayPolicy,
                        alertSoundKey = soundKey,
                        alertSoundUri = soundUri
                    )
                    val perInst = if (count > 0) total / count else total
                    val insts = (1..count).map { idx ->
                        FinancialInstallmentEntity(
                            obligationId = 0,
                            installmentNumber = idx,
                            amount = perInst,
                            dueDateEpochMillis = baseDue + (idx - 1) * 30L * 86_400_000L
                        )
                    }
                    onSave(ob, insts)
                },
                enabled = title.isNotBlank() && (totalText.toDoubleOrNull() ?: 0.0) > 0.0
            ) { Text("حفظ") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } }
    )
}
