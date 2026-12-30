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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.*
import com.example.domain.format.FormatUtils
import com.example.platform.AudioUsageCategory
import com.example.platform.ReminderReconciler
import com.example.ui.components.CircularTimePickerDialog
import com.example.ui.components.CompactDatePickerField
import com.example.ui.components.MawaqeetCard
import com.example.ui.components.MawaqeetEmptyState
import com.example.ui.components.MawaqeetSearchField
import com.example.ui.components.NearestEventCard
import com.example.ui.components.SoundPickerField
import com.example.ui.components.mawaqeetBottomClearance
import com.example.ui.components.mawaqeetFabBottomOffset
import com.example.ui.theme.LocalMawaqeetTokens
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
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

private val FinancialRecurrenceModes = listOf(
    "NONE" to "مرة واحدة",
    "MONTHLY" to "شهري",
    "YEARLY" to "سنوي",
    "CUSTOM" to "مخصص مرن"
)

private val ArabicMonthShort = listOf(
    1 to "يناير", 2 to "فبراير", 3 to "مارس", 4 to "أبريل",
    5 to "مايو", 6 to "يونيو", 7 to "يوليو", 8 to "أغسطس",
    9 to "سبتمبر", 10 to "أكتوبر", 11 to "نوفمبر", 12 to "ديسمبر"
)

@Composable
fun FinancialScreen(
    settings: AppSettingsEntity,
    obligations: List<FinancialObligationEntity>,
    allInstallments: List<FinancialInstallmentEntity> = emptyList(),
    distinctParties: List<String>,
    nowMillis: Long,
    customSounds: List<CustomSoundEntity> = emptyList(),
    onUpdateSettings: ((AppSettingsEntity) -> AppSettingsEntity) -> Unit,
    onSaveObligation: (FinancialObligationEntity, List<FinancialInstallmentEntity>) -> Unit,
    onRecordPayment: (Long, Double, String, String) -> Unit,
    onDeleteObligation: (FinancialObligationEntity) -> Unit,
    onUpsertInstallment: (FinancialInstallmentEntity) -> Unit = {},
    onDeleteInstallment: (FinancialInstallmentEntity) -> Unit = {},
    onMarkInstallmentPaid: (FinancialInstallmentEntity, Boolean) -> Unit = { _, _ -> },
    onAddCustomSound: (CustomSoundEntity) -> Unit = {},
    onRemoveCustomSound: (CustomSoundEntity) -> Unit = {},
    onRenameCustomSound: ((CustomSoundEntity, String) -> Unit)? = null,
    onCheckSoundUsages: (suspend (String) -> List<String>)? = null
) {
    val tokens = LocalMawaqeetTokens.current
    var showAdd by remember { mutableStateOf(false) }
    var editingObligation by remember { mutableStateOf<FinancialObligationEntity?>(null) }
    var detailObligationId by remember { mutableStateOf<Long?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    var filterTab by remember { mutableStateOf("UPCOMING") } // UPCOMING | OVERDUE | HISTORY
    var paymentTarget by remember { mutableStateOf<FinancialObligationEntity?>(null) }
    var editingInstallment by remember { mutableStateOf<FinancialInstallmentEntity?>(null) }

    val detailObligation = remember(obligations, detailObligationId) { obligations.firstOrNull { it.id == detailObligationId } }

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

    if (showAdd || editingObligation != null) {
        FinancialEditorDialog(
            existing = editingObligation,
            distinctParties = distinctParties,
            timeZoneId = settings.timeZoneId,
            primaryCalendarSystem = settings.primaryCalendarSystem,
            hijriOffsetDays = settings.hijriOffset,
            weekStartDay = settings.weekStartDay,
            use24Hour = settings.use24Hour,
            customSounds = customSounds,
            onAddCustomSound = onAddCustomSound,
            onRemoveCustomSound = onRemoveCustomSound,
            onRenameCustomSound = onRenameCustomSound,
            onCheckSoundUsages = onCheckSoundUsages,
            onDismiss = { showAdd = false; editingObligation = null },
            onSave = { ob, insts ->
                onSaveObligation(ob, insts)
                showAdd = false
                editingObligation = null
            }
        )
    }

    if (editingInstallment != null) {
        val inst = editingInstallment!!
        val zone = remember(settings.timeZoneId) { ZoneId.of(settings.timeZoneId) }
        var amtText by remember(inst.id) { mutableStateOf(inst.amount.toString()) }
        var dueDate by remember(inst.id) { mutableStateOf(Instant.ofEpochMilli(inst.dueDateEpochMillis).atZone(zone).toLocalDate()) }
        var notes by remember(inst.id) { mutableStateOf(inst.notes) }
        AlertDialog(
            onDismissRequest = { editingInstallment = null },
            title = { Text("تعديل الدفعة #${inst.installmentNumber}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = amtText,
                        onValueChange = { amtText = it },
                        label = { Text("المبلغ") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    CompactDatePickerField(
                        label = "تاريخ الاستحقاق",
                        selectedDate = dueDate,
                        primaryCalendarSystem = settings.primaryCalendarSystem,
                        hijriOffsetDays = settings.hijriOffset,
                        weekStartDay = settings.weekStartDay,
                        onSelect = { dueDate = it },
                        testTag = "installment_due_date"
                    )
                    OutlinedTextField(
                        value = notes,
                        onValueChange = { notes = it },
                        label = { Text("ملاحظة (اختياري)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val updatedDueMs = dueDate.atTime(9, 0).atZone(zone).toInstant().toEpochMilli()
                        onUpsertInstallment(
                            inst.copy(
                                amount = amtText.toDoubleOrNull()?.coerceAtLeast(0.0) ?: inst.amount,
                                dueDateEpochMillis = updatedDueMs,
                                occurrenceDateIso = dueDate.toString(),
                                notes = notes.trim()
                            )
                        )
                        editingInstallment = null
                    },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text("حفظ الدفعة") }
            },
            dismissButton = {
                TextButton(onClick = { onDeleteInstallment(inst); editingInstallment = null }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("حذف هذه الدفعة", color = tokens.errorColor)
                }
            }
        )
    }

    if (detailObligation != null) {
        val ob = detailObligation
        val obInsts = allInstallments.filter { it.obligationId == ob.id }.sortedBy { it.dueDateEpochMillis }
        AlertDialog(
            onDismissRequest = { detailObligationId = null },
            title = {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(ob.title, modifier = Modifier.weight(1f))
                    IconButton(onClick = { editingObligation = ob; detailObligationId = null }) {
                        Icon(Icons.Rounded.Edit, contentDescription = "تعديل الالتزام", tint = tokens.goldText)
                    }
                }
            },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        (if (ob.direction == "OWED_BY_ME") "مستحق عليك" else "مستحق لك") +
                            (if (ob.partyName.isNotBlank()) " • ${ob.partyName}" else ""),
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (ob.direction == "OWED_BY_ME") tokens.errorColor else tokens.successColor
                    )
                    Text(
                        "الإجمالي: ${FormatUtils.formatAmount(ob.totalAmount, ob.currencyCode)} • المدفوع: ${FormatUtils.formatAmount(ob.paidAmount, ob.currencyCode)}",
                        style = MaterialTheme.typography.bodySmall
                    )
                    if (ob.recurrenceType != "NONE" || ob.recurrenceDaysOfMonthCsv.isNotBlank() || ob.recurrenceMonthsCsv.isNotBlank()) {
                        Text(
                            buildFinancialRecurrenceSummary(ob),
                            style = MaterialTheme.typography.labelSmall,
                            color = tokens.goldText
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = { paymentTarget = ob },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        ) { Text("تسجيل دفعة") }
                        OutlinedButton(
                            onClick = {
                                val nextNum = (obInsts.maxOfOrNull { it.installmentNumber } ?: 0) + 1
                                val nextDue = (obInsts.maxOfOrNull { it.dueDateEpochMillis } ?: ob.dueDateEpochMillis) + 30L * 86_400_000L
                                onUpsertInstallment(
                                    FinancialInstallmentEntity(
                                        obligationId = ob.id,
                                        installmentNumber = nextNum,
                                        amount = ob.totalAmount / ob.installmentCount.coerceAtLeast(1),
                                        dueDateEpochMillis = nextDue,
                                        occurrenceDateIso = Instant.ofEpochMilli(nextDue).atZone(ZoneId.of(settings.timeZoneId)).toLocalDate().toString()
                                    )
                                )
                            },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        ) { Text("+ دفعة") }
                    }
                    HorizontalDivider()
                    Text("الدفعات / التكرارات المستقلة (${obInsts.size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text(
                        "تعليم دفعة كمدفوعة لا يوقف السلسلة المتكررة.",
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.secondaryText
                    )
                    if (obInsts.isEmpty()) {
                        Text("لا توجد دفعات منفصلة مسجلة.", style = MaterialTheme.typography.bodySmall, color = tokens.secondaryText)
                    } else {
                        obInsts.forEach { inst ->
                            val isOverdue = !inst.isPaid && inst.dueDateEpochMillis < nowMillis
                            MawaqeetCard(
                                borderColor = if (isOverdue) tokens.errorColor.copy(alpha = 0.5f) else tokens.cardBorderColor,
                                contentPadding = 10.dp
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                    Checkbox(
                                        checked = inst.isPaid,
                                        onCheckedChange = { checked -> onMarkInstallmentPaid(inst, checked) },
                                        modifier = Modifier.testTag("inst_check_${inst.id}")
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            "#${inst.installmentNumber} • ${FormatUtils.formatAmount(inst.amount, ob.currencyCode)}",
                                            style = MaterialTheme.typography.titleSmall,
                                            color = if (inst.isPaid) tokens.successColor else if (isOverdue) tokens.errorColor else MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            FormatUtils.formatDateShortAr(inst.dueDateEpochMillis, settings.timeZoneId) +
                                                if (inst.isPaid) " • مدفوعة" else if (isOverdue) " • متأخرة" else " • قادمة",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = tokens.secondaryText
                                        )
                                    }
                                    IconButton(onClick = { editingInstallment = inst }) {
                                        Icon(Icons.Rounded.Edit, contentDescription = "تعديل الدفعة", tint = tokens.goldText)
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { detailObligationId = null }, modifier = Modifier.heightIn(min = 48.dp)) { Text("إغلاق") } },
            dismissButton = {
                TextButton(
                    onClick = { onDeleteObligation(ob); detailObligationId = null },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text("حذف السلسلة", color = tokens.errorColor) }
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
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(value = method, onValueChange = { method = it }, label = { Text("طريقة الدفع") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Text("ملاحظة: يتم تسجيل الدفعة للتتبع فقط ولا يقوم التطبيق بأي عملية تحويل بنكية.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val v = amtText.toDoubleOrNull() ?: 0.0
                        if (v > 0.0) onRecordPayment(ob.id, v, method, "")
                        paymentTarget = null
                    },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text("تسجيل") }
            },
            dismissButton = { TextButton(onClick = { paymentTarget = null }, modifier = Modifier.heightIn(min = 48.dp)) { Text("إلغاء") } }
        )
    }

    val filtered = remember(obligations, searchQuery) {
        obligations.filter {
            searchQuery.isBlank() || it.title.contains(searchQuery.trim(), true) || it.partyName.contains(searchQuery.trim(), true)
        }
    }
    val overdue = filtered.filter { !it.isSettled && it.dueDateEpochMillis < nowMillis }
    val upcoming = filtered.filter { !it.isSettled && it.dueDateEpochMillis >= nowMillis }
    val settledHistory = filtered.filter { it.isSettled }
    val nearest = upcoming.minByOrNull { it.dueDateEpochMillis }
    val totalOwedByMe = obligations.filter { !it.isSettled && it.direction == "OWED_BY_ME" }.sumOf { (it.totalAmount - it.paidAmount).coerceAtLeast(0.0) }
    val totalOwedToMe = obligations.filter { !it.isSettled && it.direction == "OWED_TO_ME" }.sumOf { (it.totalAmount - it.paidAmount).coerceAtLeast(0.0) }
    val overdueInsts = remember(allInstallments, nowMillis) { allInstallments.filter { !it.isPaid && it.dueDateEpochMillis < nowMillis } }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(horizontal = tokens.spacing.screenPadding),
            contentPadding = PaddingValues(top = 6.dp, bottom = mawaqeetBottomClearance(extra = 12.dp)),
            verticalArrangement = Arrangement.spacedBy(tokens.spacing.itemGap)
        ) {
            item {
                NearestEventCard(
                    badgeLabel = "أقرب التزام مالي",
                    eventTitle = nearest?.let { "${it.title} — ${FormatUtils.formatAmount((it.totalAmount - it.paidAmount).coerceAtLeast(0.0), it.currencyCode)}" },
                    eventDateTime = nearest?.let { FormatUtils.formatDateShortAr(it.dueDateEpochMillis, settings.timeZoneId) },
                    countdownText = nearest?.let { FormatUtils.formatCountdown(it.dueDateEpochMillis - nowMillis) },
                    emptyMessage = "لا توجد التزامات مالية قادمة",
                    icon = Icons.Rounded.AccountBalanceWallet,
                    onClick = { nearest?.let { detailObligationId = it.id } }
                )
            }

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
                    placeholder = "ابحث بالاسم أو الجهة...",
                    modifier = Modifier.fillMaxWidth()
                )
            }

            item {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    listOf(
                        "UPCOMING" to "قادمة (${upcoming.size})",
                        "OVERDUE" to "متأخرة (${overdue.size + overdueInsts.size})",
                        "HISTORY" to "السجل (${settledHistory.size})"
                    ).forEach { (key, lbl) ->
                        FilterChip(
                            selected = filterTab == key,
                            onClick = { filterTab = key },
                            label = { Text(lbl, maxLines = 1) },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        )
                    }
                }
            }

            if (filterTab == "OVERDUE" && overdueInsts.isNotEmpty()) {
                item {
                    MawaqeetCard(borderColor = tokens.errorColor.copy(alpha = 0.6f)) {
                        Text("دفعات متأخرة (${overdueInsts.size})", style = MaterialTheme.typography.titleSmall, color = tokens.errorColor)
                        overdueInsts.take(5).forEach { inst ->
                            val parent = obligations.firstOrNull { it.id == inst.obligationId }
                            Row(modifier = Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "${parent?.title ?: "التزام"} #${inst.installmentNumber} • ${FormatUtils.formatAmount(inst.amount, parent?.currencyCode ?: "SAR")}",
                                    modifier = Modifier.weight(1f),
                                    style = MaterialTheme.typography.bodySmall
                                )
                                TextButton(onClick = { onMarkInstallmentPaid(inst, true) }, modifier = Modifier.heightIn(min = 48.dp)) {
                                    Text("تم الدفع")
                                }
                            }
                        }
                    }
                }
            }

            val displayed = when (filterTab) {
                "OVERDUE" -> overdue
                "HISTORY" -> settledHistory
                else -> upcoming
            }

            if (displayed.isEmpty()) {
                item {
                    MawaqeetEmptyState(
                        icon = Icons.Rounded.AccountBalanceWallet,
                        title = when (filterTab) {
                            "OVERDUE" -> "لا توجد التزامات متأخرة"
                            "HISTORY" -> "لا توجد التزامات مكتملة"
                            else -> "الالتزامات المالية"
                        },
                        subtitle = "تتبّع الفواتير والإيجارات والأقساط والديون المتكررة بمرونة كاملة محلياً.",
                        actionLabel = if (filterTab == "UPCOMING") "إضافة التزام مالي" else null,
                        onAction = if (filterTab == "UPCOMING") ({ showAdd = true }) else null
                    )
                }
            } else {
                items(displayed, key = { it.id }) { ob ->
                    val rem = (ob.totalAmount - ob.paidAmount).coerceAtLeast(0.0)
                    val instCount = allInstallments.count { it.obligationId == ob.id }
                    val paidInstCount = allInstallments.count { it.obligationId == ob.id && it.isPaid }
                    MawaqeetCard(onClick = { detailObligationId = ob.id }, contentPadding = 12.dp) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(ob.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                Text(
                                    (if (ob.direction == "OWED_BY_ME") "عليك" else "لك") +
                                        (if (ob.partyName.isNotBlank()) " • ${ob.partyName}" else "") +
                                        " • متبقٍ ${FormatUtils.formatAmount(rem, ob.currencyCode)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (ob.direction == "OWED_BY_ME") tokens.errorColor else tokens.successColor
                                )
                                Text(
                                    buildFinancialRecurrenceSummary(ob) +
                                        (if (instCount > 0) " • الدفعات $paidInstCount/$instCount" else ""),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = tokens.secondaryText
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
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 20.dp, bottom = mawaqeetFabBottomOffset(gap = 10.dp, insideScaffold = false))
                .testTag("financial_add_fab")
        ) { Icon(Icons.Rounded.Add, contentDescription = "إضافة التزام مالي") }
    }
}

private fun buildFinancialRecurrenceSummary(ob: FinancialObligationEntity): String {
    val days = ob.recurrenceDaysOfMonthCsv.split(',').mapNotNull { it.trim().toIntOrNull() }
    val months = ob.recurrenceMonthsCsv.split(',').mapNotNull { it.trim().toIntOrNull() }
    return when {
        days.isNotEmpty() || months.isNotEmpty() -> {
            val dStr = if (days.isNotEmpty()) "أيام ${days.joinToString(",")}" else "متكرر"
            val mStr = if (months.isNotEmpty()) " في أشهر ${months.joinToString(",")}" else " شهرياً"
            dStr + mStr
        }
        ob.recurrenceType == "MONTHLY" -> "تكرار شهري"
        ob.recurrenceType == "YEARLY" -> "تكرار سنوي"
        ob.recurrenceType == "CUSTOM" -> "كل ${ob.recurrenceInterval} ${ob.recurrenceUnit}"
        else -> "دفعة واحدة"
    }
}

@Composable
private fun FinancialEditorDialog(
    existing: FinancialObligationEntity?,
    distinctParties: List<String>,
    timeZoneId: String,
    primaryCalendarSystem: String,
    hijriOffsetDays: Int,
    weekStartDay: Int,
    use24Hour: Boolean,
    customSounds: List<CustomSoundEntity>,
    onAddCustomSound: (CustomSoundEntity) -> Unit,
    onRemoveCustomSound: (CustomSoundEntity) -> Unit,
    onRenameCustomSound: ((CustomSoundEntity, String) -> Unit)?,
    onCheckSoundUsages: (suspend (String) -> List<String>)?,
    onDismiss: () -> Unit,
    onSave: (FinancialObligationEntity, List<FinancialInstallmentEntity>) -> Unit
) {
    val zone = remember(timeZoneId) { ZoneId.of(timeZoneId) }
    val initZdt = remember(existing, zone) {
        existing?.let { Instant.ofEpochMilli(it.dueDateEpochMillis).atZone(zone) }
            ?: Instant.ofEpochMilli(System.currentTimeMillis() + 7L * 86_400_000L).atZone(zone)
    }

    var title by remember { mutableStateOf(existing?.title ?: "") }
    var typeKey by remember { mutableStateOf(existing?.typeKey ?: "BILLS") }
    var direction by remember { mutableStateOf(existing?.direction ?: "OWED_BY_ME") }
    var party by remember { mutableStateOf(existing?.partyName ?: "") }
    var currency by remember { mutableStateOf(existing?.currencyCode ?: "SAR") }
    var totalText by remember { mutableStateOf(existing?.totalAmount?.toString() ?: "") }
    var installmentsCountText by remember { mutableStateOf((existing?.installmentCount ?: 1).toString()) }
    var startDate by remember {
        mutableStateOf(
            existing?.recurrenceStartDateIso?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
                ?: initZdt.toLocalDate()
        )
    }
    var endDate by remember {
        mutableStateOf(existing?.recurrenceEndDateIso?.let { runCatching { LocalDate.parse(it) }.getOrNull() })
    }
    var dueHour by remember { mutableIntStateOf(initZdt.hour) }
    var dueMinute by remember { mutableIntStateOf(initZdt.minute) }
    var showTimePicker by remember { mutableStateOf(false) }
    var recType by remember { mutableStateOf(existing?.recurrenceType ?: "NONE") }
    var selectedDaysOfMonth by remember {
        mutableStateOf(existing?.recurrenceDaysOfMonthCsv?.split(',')?.mapNotNull { it.trim().toIntOrNull() }?.toSet() ?: emptySet())
    }
    var selectedMonths by remember {
        mutableStateOf(existing?.recurrenceMonthsCsv?.split(',')?.mapNotNull { it.trim().toIntOrNull() }?.toSet() ?: emptySet())
    }
    var customDayInput by remember { mutableStateOf("") }
    var missingDayPolicy by remember { mutableStateOf(existing?.missingDayPolicy ?: "LAST_DAY") }
    var soundKey by remember { mutableStateOf(existing?.alertSoundKey ?: "DEFAULT") }
    var soundUri by remember { mutableStateOf(existing?.alertSoundUri) }

    if (showTimePicker) {
        CircularTimePickerDialog(
            initialHour24 = dueHour,
            initialMinute = dueMinute,
            use24Hour = use24Hour,
            title = "وقت التذكير المالي",
            onDismiss = { showTimePicker = false },
            onConfirm = { h, m -> dueHour = h; dueMinute = m; showTimePicker = false }
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "التزام مالي جديد" else "تعديل الالتزام المالي") },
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
                    OutlinedTextField(value = totalText, onValueChange = { totalText = it }, label = { Text("المبلغ الإجمالي") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = installmentsCountText, onValueChange = { installmentsCountText = it.filter { c -> c.isDigit() } }, label = { Text("العدد") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, modifier = Modifier.weight(0.6f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("SAR", "EGP", "USD", "AED").forEach { c ->
                        FilterChip(
                            selected = currency == c,
                            onClick = { currency = c },
                            label = {
                                Text(
                                    FormatUtils.currencyLabelAr(c),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                                )
                            },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        )
                    }
                }
                CompactDatePickerField(
                    label = "تاريخ الاستحقاق / البداية",
                    selectedDate = startDate,
                    primaryCalendarSystem = primaryCalendarSystem,
                    hijriOffsetDays = hijriOffsetDays,
                    weekStartDay = weekStartDay,
                    onSelect = { startDate = it },
                    testTag = "fin_start_date"
                )
                CompactDatePickerField(
                    label = "تاريخ الانتهاء (اختياري)",
                    selectedDate = endDate,
                    placeholder = "بدون تاريخ انتهاء",
                    primaryCalendarSystem = primaryCalendarSystem,
                    hijriOffsetDays = hijriOffsetDays,
                    weekStartDay = weekStartDay,
                    onSelect = { endDate = it },
                    onClear = { endDate = null },
                    testTag = "fin_end_date"
                )
                OutlinedButton(
                    onClick = { showTimePicker = true },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                ) {
                    Icon(Icons.Rounded.Schedule, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("وقت التنبيه: ${FormatUtils.ltr("%02d:%02d".format(dueHour, dueMinute))}")
                }
                Text("التكرار المرن", style = MaterialTheme.typography.labelMedium)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(FinancialRecurrenceModes) { (k, lbl) ->
                        FilterChip(selected = recType == k, onClick = { recType = k }, label = { Text(lbl) }, modifier = Modifier.heightIn(min = 48.dp))
                    }
                }
                if (recType == "MONTHLY" || recType == "CUSTOM") {
                    Text("أيام الاستحقاق في الشهر (يمكن اختيار أكثر من يوم):", style = MaterialTheme.typography.labelSmall)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        items(listOf(1, 5, 10, 15, 20, 25, 28, 30, 31)) { d ->
                            val sel = d in selectedDaysOfMonth
                            FilterChip(
                                selected = sel,
                                onClick = { selectedDaysOfMonth = if (sel) selectedDaysOfMonth - d else selectedDaysOfMonth + d },
                                label = { Text(FormatUtils.ltr(d.toString())) },
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = customDayInput,
                            onValueChange = { customDayInput = it.filter { c -> c.isDigit() } },
                            label = { Text("يوم آخر (1-31)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = {
                                val d = customDayInput.toIntOrNull()
                                if (d != null && d in 1..31) {
                                    selectedDaysOfMonth = selectedDaysOfMonth + d
                                    customDayInput = ""
                                }
                            },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) { Text("+ إضافة") }
                    }
                }
                if (recType == "YEARLY" || recType == "CUSTOM") {
                    Text("الأشهر المختارة في السنة:", style = MaterialTheme.typography.labelSmall)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        items(ArabicMonthShort) { (mVal, mLbl) ->
                            val sel = mVal in selectedMonths
                            FilterChip(
                                selected = sel,
                                onClick = { selectedMonths = if (sel) selectedMonths - mVal else selectedMonths + mVal },
                                label = { Text(mLbl) },
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                        }
                    }
                }
                if (recType != "NONE") {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(
                            selected = missingDayPolicy == "LAST_DAY",
                            onClick = { missingDayPolicy = "LAST_DAY" },
                            label = { Text("آخر يوم في الشهر القصير", maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center) },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        )
                        FilterChip(
                            selected = missingDayPolicy == "SKIP",
                            onClick = { missingDayPolicy = "SKIP" },
                            label = { Text("تخطي الشهر", maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center) },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        )
                    }
                }
                OutlinedTextField(value = party, onValueChange = { party = it }, label = { Text("اسم الشخص / الجهة (اختياري)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (distinctParties.isNotEmpty()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(distinctParties) { p -> AssistChip(onClick = { party = p }, label = { Text(p) }) }
                    }
                }
                SoundPickerField(
                    label = "نغمة تنبيه الالتزام المالي",
                    selectedSoundKey = soundKey,
                    selectedSoundUri = soundUri,
                    isAdhan = false,
                    usageCategory = AudioUsageCategory.NOTIFICATION,
                    customSounds = customSounds,
                    onSelect = { k, u -> soundKey = k; soundUri = u },
                    onAddCustomSound = onAddCustomSound,
                    onRemoveCustomSound = onRemoveCustomSound,
                    onRenameCustomSound = onRenameCustomSound,
                    onCheckSoundUsages = onCheckSoundUsages,
                    testTag = "financial_sound_picker"
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val total = totalText.toDoubleOrNull() ?: 0.0
                    val count = (installmentsCountText.toIntOrNull() ?: 1).coerceAtLeast(1)
                    val baseDue = startDate.atTime(LocalTime.of(dueHour, dueMinute)).atZone(zone).toInstant().toEpochMilli()
                    val base = existing ?: FinancialObligationEntity(title = "", totalAmount = total, dueDateEpochMillis = baseDue)
                    val ob = base.copy(
                        title = title.trim(),
                        typeKey = typeKey,
                        direction = direction,
                        partyName = party.trim(),
                        currencyCode = currency,
                        totalAmount = total,
                        installmentCount = count,
                        dueDateEpochMillis = baseDue,
                        recurrenceType = recType,
                        recurrenceInterval = 1,
                        recurrenceUnit = if (recType == "YEARLY") "YEAR" else "MONTH",
                        recurrenceStartDateIso = startDate.toString(),
                        recurrenceEndDateIso = endDate?.toString(),
                        recurrenceDaysOfMonthCsv = selectedDaysOfMonth.sorted().joinToString(","),
                        recurrenceMonthsCsv = selectedMonths.sorted().joinToString(","),
                        missingDayPolicy = missingDayPolicy,
                        alertSoundKey = soundKey,
                        alertSoundUri = soundUri
                    )
                    val insts = if (existing == null) {
                        val dates = ReminderReconciler.generateFinancialOccurrenceDates(
                            ob = ob,
                            fromDate = startDate,
                            toDate = endDate ?: startDate.plusYears(1),
                            maxCount = maxOf(count, if (recType == "NONE") 1 else 12)
                        )
                        if (dates.isNotEmpty() && (selectedDaysOfMonth.isNotEmpty() || selectedMonths.isNotEmpty() || recType != "NONE")) {
                            val perAmt = total / dates.size.coerceAtLeast(1)
                            dates.mapIndexed { idx, d ->
                                FinancialInstallmentEntity(
                                    obligationId = 0,
                                    installmentNumber = idx + 1,
                                    amount = perAmt,
                                    dueDateEpochMillis = d.atTime(LocalTime.of(dueHour, dueMinute)).atZone(zone).toInstant().toEpochMilli(),
                                    occurrenceDateIso = d.toString()
                                )
                            }
                        } else {
                            val perInst = total / count
                            (1..count).map { idx ->
                                val d = startDate.plusMonths((idx - 1).toLong())
                                FinancialInstallmentEntity(
                                    obligationId = 0,
                                    installmentNumber = idx,
                                    amount = perInst,
                                    dueDateEpochMillis = d.atTime(LocalTime.of(dueHour, dueMinute)).atZone(zone).toInstant().toEpochMilli(),
                                    occurrenceDateIso = d.toString()
                                )
                            }
                        }
                    } else emptyList()
                    onSave(ob, insts)
                },
                enabled = title.isNotBlank() && (totalText.toDoubleOrNull() ?: 0.0) > 0.0,
                modifier = Modifier.heightIn(min = 48.dp)
            ) { Text("حفظ") }
        },
        dismissButton = { TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("إلغاء") } }
    )
}
