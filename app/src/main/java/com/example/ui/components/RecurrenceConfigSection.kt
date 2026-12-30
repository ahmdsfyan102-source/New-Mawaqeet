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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.End,
                    modifier = Modifier.weight(1f, fill = false)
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
            // Responsive: all 7 days are always visible without clipping or hiding.
            if (showWeekdays) {
                Text("أيام الأسبوع", style = MaterialTheme.typography.labelMedium, color = tokens.secondaryText)
                ResponsiveWeekdaySelector(
                    selectedDays = selectedWeekdays,
                    onToggleDay = { jtDow ->
                        val next = if (jtDow in selectedWeekdays) selectedWeekdays - jtDow else selectedWeekdays + jtDow
                        onRuleChange(rule.copy(weekdaysCsv = next.sorted().joinToString(",")))
                    },
                    testTagPrefix = "recurrence_day"
                )
            }

            // Missing-day policy for monthly recurrence
            if (showMissingDayPolicy && activeUnit == RecurrenceUnit.MONTH) {
                Text("عند عدم وجود اليوم في الشهر (مثل 31):", style = MaterialTheme.typography.labelSmall, color = tokens.secondaryText)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    MissingDayPolicy.entries.forEach { p ->
                        FilterChip(
                            selected = rule.missingDayPolicy == p.id,
                            onClick = { onRuleChange(rule.copy(missingDayPolicy = p.id)) },
                            label = {
                                Text(
                                    p.labelAr,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.Center
                                )
                            },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        )
                    }
                }
            }

            // Start & End Date Bounds (stack cleanly on narrow dialog widths)
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val stackDates = maxWidth < 280.dp
                if (stackDates) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = { showStartPicker = true },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("recurrence_start_date_btn")
                        ) {
                            Text("البدء: $activeStartIso", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall)
                        }
                        OutlinedButton(
                            onClick = { showEndPicker = true },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("recurrence_end_date_btn")
                        ) {
                            Text(
                                text = if (!rule.endDateIso.isNullOrBlank()) "الانتهاء: ${rule.endDateIso}" else "الانتهاء: بلا نهاية",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = { showStartPicker = true },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("recurrence_start_date_btn")
                        ) {
                            Text("البدء: $activeStartIso", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall)
                        }
                        OutlinedButton(
                            onClick = { showEndPicker = true },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("recurrence_end_date_btn")
                        ) {
                            Text(
                                text = if (!rule.endDateIso.isNullOrBlank()) "الانتهاء: ${rule.endDateIso}" else "الانتهاء: بلا نهاية",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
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

private fun weekdayCompactAr(javaTimeDow: Int): String = when (javaTimeDow) {
    1 -> "اثنين"
    2 -> "ثلاثاء"
    3 -> "أربعاء"
    4 -> "خميس"
    5 -> "جمعة"
    6 -> "سبت"
    else -> "أحد"
}

/**
 * Reusable 7-day RTL weekday selector (Saturday..Friday) that guarantees all 7 days
 * stay visible and tappable across compact phones, dialogs, tablets, and large font scales.
 */
@Composable
fun ResponsiveWeekdaySelector(
    selectedDays: Set<Int>,
    onToggleDay: (Int) -> Unit,
    modifier: Modifier = Modifier,
    testTagPrefix: String = "recurrence_day"
) {
    val rtlWeekOrder = remember { listOf(6, 7, 1, 2, 3, 4, 5) } // Sat..Fri
    val fontScale = LocalDensity.current.fontScale
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val useTwoRows = maxWidth < 310.dp || fontScale >= 1.25f
        if (!useTwoRows) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                rtlWeekOrder.forEach { jtDow ->
                    WeekdaySelectorChip(
                        label = RecurrenceRule.weekdayShortAr(jtDow),
                        active = jtDow in selectedDays,
                        onClick = { onToggleDay(jtDow) },
                        compactLabel = false,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("${testTagPrefix}_$jtDow")
                    )
                }
            }
        } else {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    rtlWeekOrder.take(4).forEach { jtDow ->
                        WeekdaySelectorChip(
                            label = weekdayCompactAr(jtDow),
                            active = jtDow in selectedDays,
                            onClick = { onToggleDay(jtDow) },
                            compactLabel = true,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("${testTagPrefix}_$jtDow")
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    rtlWeekOrder.drop(4).forEach { jtDow ->
                        WeekdaySelectorChip(
                            label = weekdayCompactAr(jtDow),
                            active = jtDow in selectedDays,
                            onClick = { onToggleDay(jtDow) },
                            compactLabel = true,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("${testTagPrefix}_$jtDow")
                        )
                    }
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
internal fun WeekdaySelectorChip(
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    compactLabel: Boolean = false
) {
    val tokens = LocalMawaqeetTokens.current
    val shape = RoundedCornerShape(tokens.corners.small)
    val bgColor = if (active) tokens.gold else MaterialTheme.colorScheme.surface
    val contentColor = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
    val borderColor = if (active) tokens.gold else tokens.cardBorderColor
    Box(
        modifier = modifier
            .clip(shape)
            .background(bgColor)
            .border(1.dp, borderColor, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = if (compactLabel) 3.dp else 2.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = if (compactLabel) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelMedium,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
            color = contentColor,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}
