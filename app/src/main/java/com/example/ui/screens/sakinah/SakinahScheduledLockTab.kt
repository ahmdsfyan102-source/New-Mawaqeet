package com.example.ui.screens.sakinah

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.local.SakinahScheduleEntity
import com.example.domain.format.FormatUtils
import com.example.platform.SakinahScheduleAlarmManager
import com.example.platform.SakinahUsageMonitor
import com.example.ui.components.CircularTimePickerDialog
import com.example.ui.components.MawaqeetEmptyState
import com.example.ui.theme.LocalMawaqeetTokens

private val WEEKDAY_OPTIONS = listOf(
    6 to "سبت",
    7 to "أحد",
    1 to "إثن",
    2 to "ثلا",
    3 to "أرب",
    4 to "خمي",
    5 to "جمع"
)

internal fun LazyListScope.scheduledLockSection(
    schedules: List<SakinahScheduleEntity>,
    use24Hour: Boolean,
    onAddClick: () -> Unit,
    onEditClick: (SakinahScheduleEntity) -> Unit,
    onToggleEnabled: (SakinahScheduleEntity, Boolean) -> Unit,
    onDeleteClick: (SakinahScheduleEntity) -> Unit
) {
    item(key = "sched_header") {
        SakinahSectionHeader("القفل المجدول التلقائي", Icons.Rounded.Schedule) {
            FilledTonalButton(
                onClick = onAddClick,
                modifier = Modifier.heightIn(min = 48.dp).testTag("sakinah_add_schedule_button")
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("جدول جديد")
            }
        }
    }

    item(key = "sched_auto_note") {
        val tokens = LocalMawaqeetTokens.current
        SakinahCard(contentPadding = 12.dp) {
            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Rounded.AlarmOn, contentDescription = null, tint = tokens.goldText, modifier = Modifier.size(18.dp))
                Text(
                    "تعمل الجداول المفعّلة تلقائياً في الوقت المحدد دون الحاجة إلى تأكيد يدوي، مع دعم التذكير المسبق والتكرار الأسبوعي والفترات الممتدة عبر منتصف الليل.",
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.secondaryText
                )
            }
        }
    }

    if (schedules.isEmpty()) {
        item(key = "sched_empty") {
            MawaqeetEmptyState(
                Icons.Rounded.EventRepeat,
                "لا توجد جداول مجدولة",
                "أنشئ جدولاً تلقائياً باستخدام منتقي الوقت الدائري، وسيبدأ القفل في موعده تلقائياً."
            )
        }
    } else {
        items(schedules, key = { "sched_${it.id}" }) { sch ->
            val tokens = LocalMawaqeetTokens.current
            val sH = sch.startMinutesOfDay / 60
            val sM = sch.startMinutesOfDay % 60
            val eH = sch.endMinutesOfDay / 60
            val eM = sch.endMinutesOfDay % 60
            val durMins = SakinahScheduleAlarmManager.durationMinutes(sch.startMinutesOfDay, sch.endMinutesOfDay)
            val durLabel = DurationDialMath.formatDurationSummaryAr(durMins / 60, durMins % 60)
            val isOvernight = sch.endMinutesOfDay <= sch.startMinutesOfDay
            val daysSet = sch.weekdaysCsv.split(',').mapNotNull { it.trim().toIntOrNull() }.toSet()
            val daysText = if (!sch.repeatEnabled) {
                "مرة واحدة"
            } else if (daysSet.size >= 7) {
                "يومياً"
            } else {
                WEEKDAY_OPTIONS.filter { it.first in daysSet }.joinToString(" • ") { it.second }
            }

            SakinahCard(
                onClick = { onEditClick(sch) },
                contentPadding = 12.dp,
                modifier = Modifier.testTag("sakinah_schedule_card_${sch.id}")
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                sch.title.ifBlank { "جلسة مجدولة" },
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                            )
                            Text(
                                "${FormatUtils.formatHourMinute(sH, sM, use24Hour)} ← ${FormatUtils.formatHourMinute(eH, eM, use24Hour)}" +
                                    if (isOvernight) " (اليوم التالي)" else "",
                                style = MaterialTheme.typography.bodyMedium,
                                color = tokens.goldText
                            )
                            Text(
                                "$durLabel • $daysText • ${if (sch.restrictionScope == SakinahUsageMonitor.SCOPE_FULL_PHONE) "الهاتف بالكامل" else "مخصص"} • ${if (sch.mode == "STRICT") "صارم" else "عادي"}",
                                style = MaterialTheme.typography.labelSmall,
                                color = tokens.secondaryText
                            )
                        }
                        Switch(
                            checked = !sch.isPaused,
                            onCheckedChange = { onToggleEnabled(sch, it) },
                            modifier = Modifier.testTag("sakinah_schedule_toggle_${sch.id}")
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (sch.advanceNotifyMinutes > 0) {
                                val advMinOfDay = ((sch.startMinutesOfDay - sch.advanceNotifyMinutes) % 1440 + 1440) % 1440
                                Surface(
                                    color = tokens.goldContainer,
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Text(
                                        "تنبيه مسبق ${FormatUtils.formatHourMinute(advMinOfDay / 60, advMinOfDay % 60, use24Hour)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = tokens.onGoldContainer,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }
                            if (sch.enableWebsiteBlocking) {
                                Surface(
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Text(
                                        "+ مواقع",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }
                            if (sch.isPaused) {
                                Text("معطّل مؤقتاً", style = MaterialTheme.typography.labelSmall, color = tokens.warningColor)
                            }
                        }
                        Row {
                            IconButton(onClick = { onEditClick(sch) }) {
                                Icon(Icons.Rounded.Edit, contentDescription = "تعديل الجدول")
                            }
                            IconButton(onClick = { onDeleteClick(sch) }) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "حذف الجدول")
                            }
                        }
                    }
                }
            }
        }
    }
}

private enum class ScheduleClockTarget { START, END, ADVANCE }

/**
 * Scheduled Lock Editor Dialog.
 * Reuses the app's existing [CircularTimePickerDialog] for Start Time, End Time,
 * AND optional Advance Notification Time — keeping it cleanly distinct from the
 * Quick Lock dual circular duration selector.
 */
@Composable
internal fun SakinahScheduleEditorDialog(
    existing: SakinahScheduleEntity?,
    use24Hour: Boolean,
    defaultPhrase: String,
    onDismiss: () -> Unit,
    onSave: (SakinahScheduleEntity) -> Unit
) {
    val tokens = LocalMawaqeetTokens.current
    var title by remember { mutableStateOf(existing?.title ?: "") }
    var startMinOfDay by remember { mutableIntStateOf(existing?.startMinutesOfDay ?: (22 * 60)) }
    var endMinOfDay by remember { mutableIntStateOf(existing?.endMinutesOfDay ?: (23 * 60 + 30)) }
    var repeatEnabled by remember { mutableStateOf(existing?.repeatEnabled ?: true) }
    var selectedDays by remember {
        mutableStateOf(
            existing?.weekdaysCsv?.split(',')?.mapNotNull { it.trim().toIntOrNull() }?.toSet()
                ?.ifEmpty { (1..7).toSet() } ?: (1..7).toSet()
        )
    }
    var advanceEnabled by remember { mutableStateOf((existing?.advanceNotifyMinutes ?: 0) > 0) }
    var advanceMinutes by remember {
        mutableIntStateOf((existing?.advanceNotifyMinutes ?: 0).takeIf { it > 0 } ?: 15)
    }
    var mode by remember { mutableStateOf(existing?.mode ?: "NORMAL") }
    var scope by remember { mutableStateOf(existing?.restrictionScope ?: SakinahUsageMonitor.SCOPE_FULL_PHONE) }
    var enableApps by remember { mutableStateOf(existing?.enableAppBlocking ?: true) }
    var enableWebsites by remember { mutableStateOf(existing?.enableWebsiteBlocking ?: false) }
    var customMsg by remember { mutableStateOf(existing?.customMessage?.ifBlank { defaultPhrase } ?: defaultPhrase) }

    var activeClockTarget by remember { mutableStateOf<ScheduleClockTarget?>(null) }

    if (activeClockTarget != null) {
        val target = activeClockTarget!!
        val initialMinOfDay = when (target) {
            ScheduleClockTarget.START -> startMinOfDay
            ScheduleClockTarget.END -> endMinOfDay
            ScheduleClockTarget.ADVANCE -> ((startMinOfDay - advanceMinutes) % 1440 + 1440) % 1440
        }
        val pickerTitle = when (target) {
            ScheduleClockTarget.START -> "وقت بدء القفل المجدول"
            ScheduleClockTarget.END -> "وقت انتهاء القفل المجدول"
            ScheduleClockTarget.ADVANCE -> "وقت التنبيه المسبق"
        }
        CircularTimePickerDialog(
            initialHour24 = initialMinOfDay / 60,
            initialMinute = initialMinOfDay % 60,
            use24Hour = use24Hour,
            title = pickerTitle,
            onDismiss = { activeClockTarget = null },
            onConfirm = { h24, m ->
                val picked = h24 * 60 + m
                when (target) {
                    ScheduleClockTarget.START -> startMinOfDay = picked
                    ScheduleClockTarget.END -> endMinOfDay = picked
                    ScheduleClockTarget.ADVANCE -> {
                        val delta = ((startMinOfDay - picked) % 1440 + 1440) % 1440
                        if (delta > 0) {
                            advanceMinutes = delta.coerceIn(1, 720)
                            advanceEnabled = true
                        }
                    }
                }
                activeClockTarget = null
            }
        )
    }

    val durMins = SakinahScheduleAlarmManager.durationMinutes(startMinOfDay, endMinOfDay)
    val advanceTimeOfDay = ((startMinOfDay - advanceMinutes) % 1440 + 1440) % 1440
    val canSave = title.isNotBlank() &&
        (!repeatEnabled || selectedDays.isNotEmpty()) &&
        (scope == SakinahUsageMonitor.SCOPE_FULL_PHONE || enableApps || enableWebsites)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "إضافة قفل مجدول" else "تعديل القفل المجدول") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("اسم الجدول") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("sakinah_schedule_title_input")
                )

                // Start & End time rows reusing CircularTimePickerDialog
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .clickable { activeClockTarget = ScheduleClockTarget.START }
                        .testTag("sakinah_schedule_start_time_btn")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = tokens.goldText)
                        Spacer(Modifier.width(8.dp))
                        Text("وقت البدء", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        Text(
                            FormatUtils.formatHourMinute(startMinOfDay / 60, startMinOfDay % 60, use24Hour),
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = tokens.goldText
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .clickable { activeClockTarget = ScheduleClockTarget.END }
                        .testTag("sakinah_schedule_end_time_btn")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.Stop, contentDescription = null, tint = tokens.goldText)
                        Spacer(Modifier.width(8.dp))
                        Text("وقت الانتهاء", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        Text(
                            FormatUtils.formatHourMinute(endMinOfDay / 60, endMinOfDay % 60, use24Hour) +
                                if (endMinOfDay <= startMinOfDay) " (اليوم التالي)" else "",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = tokens.goldText
                        )
                    }
                }

                Text(
                    "المدة: ${DurationDialMath.formatDurationSummaryAr(durMins / 60, durMins % 60)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.secondaryText
                )

                // Optional Advance Notification time (also via CircularTimePickerDialog)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("تنبيه مسبق قبل البدء", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            if (advanceEnabled) {
                                "الساعة ${FormatUtils.formatHourMinute(advanceTimeOfDay / 60, advanceTimeOfDay % 60, use24Hour)} (قبل $advanceMinutes د)"
                            } else "اختياري",
                            style = MaterialTheme.typography.labelSmall,
                            color = tokens.secondaryText
                        )
                    }
                    Switch(
                        checked = advanceEnabled,
                        onCheckedChange = { advanceEnabled = it }
                    )
                }
                if (advanceEnabled) {
                    OutlinedButton(
                        onClick = { activeClockTarget = ScheduleClockTarget.ADVANCE },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Rounded.NotificationsActive, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("اختيار وقت التنبيه المسبق")
                    }
                }

                // Repeat toggle & Weekdays
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("تكرار أسبوعي", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    Switch(checked = repeatEnabled, onCheckedChange = { repeatEnabled = it })
                }
                if (repeatEnabled) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(WEEKDAY_OPTIONS) { (dayNum, label) ->
                            val picked = dayNum in selectedDays
                            FilterChip(
                                selected = picked,
                                onClick = {
                                    selectedDays = if (picked) selectedDays - dayNum else selectedDays + dayNum
                                },
                                label = { Text(label) },
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                        }
                    }
                }

                // Scope & Mode
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = scope == SakinahUsageMonitor.SCOPE_FULL_PHONE,
                        onClick = { scope = SakinahUsageMonitor.SCOPE_FULL_PHONE },
                        label = { Text("الهاتف بالكامل") },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    )
                    FilterChip(
                        selected = scope == SakinahUsageMonitor.SCOPE_SELECTED_APPS,
                        onClick = { scope = SakinahUsageMonitor.SCOPE_SELECTED_APPS },
                        label = { Text("مخصص") },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    )
                }
                if (scope == SakinahUsageMonitor.SCOPE_SELECTED_APPS) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = enableApps,
                            onClick = { enableApps = !enableApps },
                            label = { Text("تطبيقات") },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        )
                        FilterChip(
                            selected = enableWebsites,
                            onClick = { enableWebsites = !enableWebsites },
                            label = { Text("مواقع") },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        )
                    }
                } else {
                    FilterChip(
                        selected = enableWebsites,
                        onClick = { enableWebsites = !enableWebsites },
                        label = { Text("يشمل قفل المواقع الإلكترونية") },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = mode == "NORMAL",
                        onClick = { mode = "NORMAL" },
                        label = { Text("عادي") },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    )
                    FilterChip(
                        selected = mode == "STRICT",
                        onClick = { mode = "STRICT" },
                        label = { Text("صارم") },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    )
                }

                OutlinedTextField(
                    value = customMsg,
                    onValueChange = { customMsg = it },
                    label = { Text("الرسالة المعروضة أثناء القفل") },
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                enabled = canSave,
                onClick = {
                    val base = existing ?: SakinahScheduleEntity(
                        title = title.trim(),
                        startMinutesOfDay = startMinOfDay,
                        endMinutesOfDay = endMinOfDay
                    )
                    val sortedDays = selectedDays.sorted().joinToString(",").ifBlank { "1,2,3,4,5,6,7" }
                    onSave(
                        base.copy(
                            title = title.trim(),
                            startMinutesOfDay = startMinOfDay,
                            endMinutesOfDay = endMinOfDay,
                            weekdaysCsv = sortedDays,
                            repeatEnabled = repeatEnabled,
                            advanceNotifyMinutes = if (advanceEnabled) advanceMinutes else 0,
                            mode = mode,
                            restrictionScope = scope,
                            enableAppBlocking = scope == SakinahUsageMonitor.SCOPE_FULL_PHONE || enableApps,
                            enableWebsiteBlocking = enableWebsites,
                            customMessage = customMsg.trim()
                        )
                    )
                },
                modifier = Modifier.heightIn(min = 48.dp).testTag("sakinah_schedule_save_btn")
            ) { Text("حفظ الجدول") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("إلغاء")
            }
        }
    )
}
