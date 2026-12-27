package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.domain.recurrence.*
import com.example.ui.theme.LocalMawaqeetTokens
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * Reusable calendar-date recurrence configurator for Block Time, Appointments,
 * Tasks, Occasions, Financial Obligations, and Study items.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecurrenceConfigSection(
    rule: RecurrenceRule,
    defaultStartDateIso: String,
    onRuleChange: (RecurrenceRule) -> Unit,
    modifier: Modifier = Modifier,
    showMissingDayPolicy: Boolean = true
) {
    val tokens = LocalMawaqeetTokens.current
    val normalizedType = remember(rule.type) {
        when (RecurrenceType.fromId(rule.type)) {
            RecurrenceType.EVERY_N_DAYS, RecurrenceType.EVERY_N_WEEKS, RecurrenceType.EVERY_N_MONTHS -> RecurrenceType.CUSTOM.id
            RecurrenceType.ORDINAL_WEEKDAY -> RecurrenceType.MONTHLY_DATE.id
            else -> RecurrenceType.fromId(rule.type).id
        }
    }
    var intervalText by remember(rule.interval) { mutableStateOf(rule.interval.coerceAtLeast(1).toString()) }
    var showStartPicker by remember { mutableStateOf(false) }
    var showEndPicker by remember { mutableStateOf(false) }

    val activeStartIso = rule.startDateIso?.takeIf { it.isNotBlank() } ?: defaultStartDateIso
    val activeUnit = remember(rule.type, rule.unit) { RecurrenceEngine.resolveEffectiveUnit(rule) }
    val selectedWeekdays = remember(rule.weekdaysCsv) { rule.parsedWeekdays() }
    val showWeekdays = normalizedType == RecurrenceType.WEEKLY.id ||
        (normalizedType == RecurrenceType.CUSTOM.id && activeUnit == RecurrenceUnit.WEEK)

    if (showStartPicker) {
        val initMillis = runCatching {
            LocalDate.parse(activeStartIso).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()
        }.getOrDefault(System.currentTimeMillis())
        val pickerState = rememberDatePickerState(initialSelectedDateMillis = initMillis)
        DatePickerDialog(
            onDismissRequest = { showStartPicker = false },
            confirmButton = {
                TextButton(onClick = {
                    pickerState.selectedDateMillis?.let { ms ->
                        val iso = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate().toString()
                        onRuleChange(rule.copy(startDateIso = iso))
                    }
                    showStartPicker = false
                }) { Text("اختيار") }
            },
            dismissButton = { TextButton(onClick = { showStartPicker = false }) { Text("إلغاء") } }
        ) {
            DatePicker(state = pickerState)
        }
    }

    if (showEndPicker) {
        val initIso = rule.endDateIso?.takeIf { it.isNotBlank() } ?: activeStartIso
        val initMillis = runCatching {
            LocalDate.parse(initIso).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()
        }.getOrDefault(System.currentTimeMillis())
        val pickerState = rememberDatePickerState(initialSelectedDateMillis = initMillis)
        DatePickerDialog(
            onDismissRequest = { showEndPicker = false },
            confirmButton = {
                TextButton(onClick = {
                    pickerState.selectedDateMillis?.let { ms ->
                        val iso = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate().toString()
                        onRuleChange(rule.copy(endDateIso = iso))
                    }
                    showEndPicker = false
                }) { Text("اختيار") }
            },
            dismissButton = { TextButton(onClick = { showEndPicker = false }) { Text("إلغاء") } }
        ) {
            DatePicker(state = pickerState)
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(tokens.corners.medium))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
            .border(1.dp, tokens.cardBorderColor, RoundedCornerShape(tokens.corners.medium))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.Rounded.Repeat, contentDescription = null, tint = tokens.goldText, modifier = Modifier.size(18.dp))
            Text("التكرار", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            if (rule.isRecurring) {
                Text(
                    text = rule.summaryAr(),
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.goldText,
                    maxLines = 1
                )
            }
        }

        // Main recurrence types
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(RecurrenceType.selectableTypes) { rt ->
                FilterChip(
                    selected = normalizedType == rt.id,
                    onClick = {
                        val defaultUnit = when (rt) {
                            RecurrenceType.DAILY -> "DAY"
                            RecurrenceType.WEEKLY -> "WEEK"
                            RecurrenceType.MONTHLY_DATE -> "MONTH"
                            RecurrenceType.YEARLY -> "YEAR"
                            else -> activeUnit.id
                        }
                        val defaultDow = if (rt == RecurrenceType.WEEKLY && selectedWeekdays.isEmpty()) {
                            runCatching { LocalDate.parse(activeStartIso).dayOfWeek.value.toString() }.getOrDefault("")
                        } else rule.weekdaysCsv
                        onRuleChange(
                            rule.copy(
                                type = rt.id,
                                unit = defaultUnit,
                                interval = if (rt == RecurrenceType.CUSTOM) rule.interval.coerceAtLeast(1) else 1,
                                weekdaysCsv = defaultDow,
                                startDateIso = if (rt == RecurrenceType.NONE) rule.startDateIso else activeStartIso
                            )
                        )
                    },
                    label = { Text(rt.labelAr, maxLines = 1) },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("recurrence_type_${rt.id}")
                )
            }
        }

        if (rule.isRecurring) {
            // Custom interval + unit
            if (normalizedType == RecurrenceType.CUSTOM.id) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("كل", style = MaterialTheme.typography.bodyMedium)
                    OutlinedTextField(
                        value = intervalText,
                        onValueChange = { raw ->
                            val digits = raw.filter(Char::isDigit).take(3)
                            intervalText = digits
                            val parsed = digits.toIntOrNull()?.coerceAtLeast(1) ?: 1
                            onRuleChange(rule.copy(type = RecurrenceType.CUSTOM.id, interval = parsed))
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.width(72.dp).testTag("recurrence_interval_input")
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.weight(1f)) {
                        items(RecurrenceUnit.entries) { u ->
                            FilterChip(
                                selected = activeUnit == u,
                                onClick = {
                                    onRuleChange(rule.copy(type = RecurrenceType.CUSTOM.id, unit = u.id))
                                },
                                label = { Text(u.labelAr, maxLines = 1) },
                                modifier = Modifier.heightIn(min = 48.dp).testTag("recurrence_unit_${u.id}")
                            )
                        }
                    }
                }
            }

            // Weekday multi-select (RTL Arabic order starting Saturday=6)
            if (showWeekdays) {
                Text("أيام الأسبوع", style = MaterialTheme.typography.labelMedium, color = tokens.secondaryText)
                val rtlWeekOrder = listOf(6, 7, 1, 2, 3, 4, 5) // Sat..Fri
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    rtlWeekOrder.forEach { jtDow ->
                        val active = jtDow in selectedWeekdays
                        Box(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(if (active) tokens.gold else MaterialTheme.colorScheme.surface)
                                .border(
                                    width = 1.dp,
                                    color = if (active) tokens.gold else tokens.cardBorderColor,
                                    shape = CircleShape
                                )
                                .clickable {
                                    val next = if (active) selectedWeekdays - jtDow else selectedWeekdays + jtDow
                                    onRuleChange(rule.copy(weekdaysCsv = next.sorted().joinToString(",")))
                                }
                                .testTag("recurrence_day_$jtDow"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = RecurrenceRule.weekdayShortAr(jtDow),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }

            // Missing-day policy for monthly recurrence
            if (showMissingDayPolicy && activeUnit == RecurrenceUnit.MONTH) {
                Text("عند عدم وجود اليوم في الشهر (مثل 31):", style = MaterialTheme.typography.labelSmall, color = tokens.secondaryText)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    MissingDayPolicy.entries.forEach { p ->
                        FilterChip(
                            selected = rule.missingDayPolicy == p.id,
                            onClick = { onRuleChange(rule.copy(missingDayPolicy = p.id)) },
                            label = { Text(p.labelAr, maxLines = 1) },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        )
                    }
                }
            }

            // Start & End Date Bounds
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = { showStartPicker = true },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("recurrence_start_date_btn")
                ) {
                    Text("البدء: $activeStartIso", maxLines = 1, style = MaterialTheme.typography.labelSmall)
                }
                OutlinedButton(
                    onClick = { showEndPicker = true },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("recurrence_end_date_btn")
                ) {
                    Text(
                        text = if (!rule.endDateIso.isNullOrBlank()) "الانتهاء: ${rule.endDateIso}" else "الانتهاء: بلا نهاية",
                        maxLines = 1,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }

            if (!rule.endDateIso.isNullOrBlank()) {
                TextButton(
                    onClick = { onRuleChange(rule.copy(endDateIso = null)) },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("recurrence_clear_end_date_btn")
                ) {
                    Icon(Icons.Rounded.AllInclusive, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("بلا تاريخ انتهاء (مستمر)")
                }
            }
        }
    }
}
