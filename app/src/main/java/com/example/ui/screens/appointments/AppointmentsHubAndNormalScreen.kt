package com.example.ui.screens.appointments

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.local.AppSettingsEntity
import com.example.data.local.CalendarEventEntity
import com.example.domain.format.FormatUtils
import com.example.domain.recurrence.MissingDayPolicy
import com.example.domain.recurrence.RecurrenceEngine
import com.example.domain.recurrence.RecurrenceType
import com.example.ui.components.CircularTimePickerDialog
import com.example.ui.components.MawaqeetCard
import com.example.ui.components.MawaqeetEmptyState
import com.example.ui.components.NearestEventCard
import com.example.ui.theme.ApprovedAccentColors
import com.example.ui.theme.LocalMawaqeetTokens
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.TimeZone
import java.util.UUID

/** Fixed six subsections under Appointments (Maintenance & Renewal completely removed per Prompt 2). */
@Composable
fun AppointmentsHubScreen(onOpenSubsection: (String) -> Unit) {
    val tokens = LocalMawaqeetTokens.current
    val subsections = listOf(
        Triple("normal_appointments", "المواعيد العادية", Icons.Rounded.Event),
        Triple("occasions", "المناسبات", Icons.Rounded.Celebration),
        Triple("medication", "الدواء", Icons.Rounded.Medication),
        Triple("financial", "الالتزامات المالية", Icons.Rounded.AccountBalanceWallet),
        Triple("study", "الدراسة", Icons.Rounded.School),
        Triple("travel", "السفر والرحلات", Icons.Rounded.FlightTakeoff)
    )
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = tokens.spacing.screenPadding),
        contentPadding = PaddingValues(top = 8.dp, bottom = 100.dp),
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.itemGap)
    ) {
        items(subsections) { (route, title, icon) ->
            MawaqeetCard(
                onClick = { onOpenSubsection(route) },
                modifier = Modifier.fillMaxWidth().testTag("appt_hub_$route")
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Box(
                        modifier = Modifier.size(46.dp).clip(RoundedCornerShape(14.dp)).background(tokens.gold.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(icon, contentDescription = title, tint = tokens.goldText, modifier = Modifier.size(24.dp))
                    }
                    Spacer(Modifier.width(14.dp))
                    Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    Icon(Icons.Rounded.ChevronLeft, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
fun NormalAppointmentsScreen(
    settings: AppSettingsEntity,
    events: List<CalendarEventEntity>,
    nowMillis: Long,
    onUpdateSettings: ((AppSettingsEntity) -> AppSettingsEntity) -> Unit,
    onUpsert: (CalendarEventEntity) -> Unit,
    onDelete: (CalendarEventEntity) -> Unit,
    onDeleteFuture: (String, Long) -> Unit,
    onUpdateSeries: (CalendarEventEntity) -> Unit
) {
    val tokens = LocalMawaqeetTokens.current
    val tz = remember(settings.timeZoneId) { TimeZone.getTimeZone(settings.timeZoneId) }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var searchQuery by remember { mutableStateOf("") }
    var showAdd by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<CalendarEventEntity?>(null) }
    var deleteScopeTarget by remember { mutableStateOf<CalendarEventEntity?>(null) }
    var editScopePending by remember { mutableStateOf<CalendarEventEntity?>(null) }

    val normalAppointments = remember(events, nowMillis, settings.timeZoneId, searchQuery) {
        RecurrenceEngine.expandEventsInRange(
            events = events.filter { !it.isTimeBlock },
            rangeStartMillis = nowMillis - 7L * 86_400_000L,
            rangeEndMillis = nowMillis + 180L * 86_400_000L,
            timeZoneId = settings.timeZoneId
        ).filter {
            searchQuery.isBlank() || it.title.contains(searchQuery.trim(), ignoreCase = true) ||
                it.location.contains(searchQuery.trim(), ignoreCase = true)
        }
    }
    val nearest = remember(normalAppointments, nowMillis) {
        normalAppointments.firstOrNull { it.startEpochMillis >= nowMillis }
    }

    if (showAdd || editing != null) {
        AppointmentEditorDialog(
            existing = editing,
            use24Hour = settings.use24Hour,
            tz = tz,
            onDismiss = { showAdd = false; editing = null },
            onSave = { ev ->
                if (editing != null && editing!!.recurrenceSeriesId != null && editing!!.recurrenceType != "NONE") {
                    editScopePending = ev
                } else {
                    onUpsert(ev)
                }
                showAdd = false
                editing = null
            }
        )
    }

    if (editScopePending != null) {
        val pending = editScopePending!!
        AlertDialog(
            onDismissRequest = { editScopePending = null },
            title = { Text("تعديل موعد متكرر") },
            text = { Text("هل تريد تطبيق التعديل على هذا الموعد فقط أم على جميع المواعيد في السلسلة؟") },
            confirmButton = {
                Button(onClick = { onUpdateSeries(pending); editScopePending = null }) { Text("جميع المواعيد في السلسلة") }
            },
            dismissButton = {
                OutlinedButton(onClick = {
                    onUpsert(pending.copy(isExceptionOverride = true))
                    editScopePending = null
                }) { Text("هذا الموعد فقط") }
            }
        )
    }

    if (deleteScopeTarget != null) {
        val target = deleteScopeTarget!!
        AlertDialog(
            onDismissRequest = { deleteScopeTarget = null },
            title = { Text("حذف موعد متكرر") },
            text = { Text("اختر نطاق الحذف (لن تُحذف المواعيد السابقة عند حذف المستقبلية).") },
            confirmButton = {
                Button(
                    onClick = {
                        target.recurrenceSeriesId?.let { onDeleteFuture(it, target.startEpochMillis) }
                        deleteScopeTarget = null
                        scope.launch {
                            val res = snackbarHostState.showSnackbar("تم حذف الموعد والمواعيد المستقبلية", actionLabel = "تراجع")
                            if (res == SnackbarResult.ActionPerformed) onUpsert(target)
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = tokens.errorColor)
                ) { Text("هذا الموعد واللاحقة") }
            },
            dismissButton = {
                OutlinedButton(onClick = {
                    onDelete(target)
                    deleteScopeTarget = null
                    scope.launch {
                        val res = snackbarHostState.showSnackbar("تم حذف الموعد", actionLabel = "تراجع")
                        if (res == SnackbarResult.ActionPerformed) onUpsert(target)
                    }
                }) { Text("هذا الموعد فقط") }
            }
        )
    }

    Scaffold(
        containerColor = androidx.compose.ui.graphics.Color.Transparent,
        snackbarHost = { SnackbarHost(snackbarHostState, modifier = Modifier.padding(bottom = 86.dp)) },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showAdd = true },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.navigationBarsPadding().padding(bottom = 78.dp).testTag("appt_add_fab")
            ) { Icon(Icons.Rounded.Add, contentDescription = "إضافة موعد") }
        }
    ) { innerPad ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPad).padding(horizontal = tokens.spacing.screenPadding),
            contentPadding = PaddingValues(top = 6.dp, bottom = 100.dp),
            verticalArrangement = Arrangement.spacedBy(tokens.spacing.itemGap)
        ) {
            item {
                NearestEventCard(
                    badgeLabel = "أقرب موعد قادم",
                    eventTitle = nearest?.title,
                    eventDateTime = nearest?.let { "${FormatUtils.formatDateShortAr(it.startEpochMillis, tz.id)} • ${FormatUtils.formatTime(it.startEpochMillis, tz.id, settings.use24Hour)}" },
                    countdownText = nearest?.let { FormatUtils.formatCountdown(it.startEpochMillis - nowMillis) },
                    emptyMessage = "لا توجد مواعيد قادمة مجدولة",
                    icon = Icons.Rounded.Event,
                    onClick = { nearest?.let { editing = it } }
                )
            }

            item {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    label = { Text("ابحث في المواعيد") },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // 3 Selectable Presentation Styles: Timeline | Cards | Daily Schedule
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    listOf("TIMELINE" to "خط زمني", "CARDS" to "بطاقات", "SCHEDULE" to "جدول يومي").forEach { (k, lbl) ->
                        FilterChip(
                            selected = settings.appointmentViewStyle == k,
                            onClick = { onUpdateSettings { it.copy(appointmentViewStyle = k) } },
                            label = { Text(lbl) },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        )
                    }
                }
            }

            if (normalAppointments.isEmpty()) {
                item {
                    MawaqeetEmptyState(
                        icon = Icons.Rounded.EventAvailable,
                        title = "لا توجد مواعيد مسجلة",
                        subtitle = "أضف موعداً محدداً بوقت وتاريخ وتكرار مرن عند الحاجة.",
                        actionLabel = "إضافة موعد",
                        onAction = { showAdd = true }
                    )
                }
            } else {
                items(normalAppointments, key = { "${it.id}_${it.startEpochMillis}" }) { ev ->
                    MawaqeetCard(
                        onClick = { editing = ev },
                        contentPadding = 12.dp
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (settings.appointmentViewStyle == "TIMELINE") {
                                Box(modifier = Modifier.size(12.dp).clip(CircleShape).background(tokens.gold))
                                Spacer(Modifier.width(10.dp))
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(ev.title, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "${FormatUtils.formatDateShortAr(ev.startEpochMillis, tz.id)} • ${FormatUtils.formatTime(ev.startEpochMillis, tz.id, settings.use24Hour)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (ev.location.isNotBlank()) {
                                    Text(ev.location, style = MaterialTheme.typography.bodySmall, color = tokens.goldText)
                                }
                            }
                            IconButton(onClick = {
                                if (ev.recurrenceType != "NONE" && ev.recurrenceSeriesId != null) {
                                    deleteScopeTarget = ev
                                } else {
                                    onDelete(ev)
                                    scope.launch {
                                        val res = snackbarHostState.showSnackbar("تم حذف الموعد", actionLabel = "تراجع")
                                        if (res == SnackbarResult.ActionPerformed) onUpsert(ev)
                                    }
                                }
                            }) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "حذف الموعد", tint = tokens.errorColor)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AppointmentEditorDialog(
    existing: CalendarEventEntity?,
    use24Hour: Boolean,
    tz: TimeZone,
    onDismiss: () -> Unit,
    onSave: (CalendarEventEntity) -> Unit
) {
    var title by remember { mutableStateOf(existing?.title ?: "") }
    var location by remember { mutableStateOf(existing?.location ?: "") }
    var desc by remember { mutableStateOf(existing?.description ?: "") }
    val initCal = remember { Calendar.getInstance(tz).apply { timeInMillis = existing?.startEpochMillis ?: (System.currentTimeMillis() + 3_600_000L) } }
    var hour by remember { mutableIntStateOf(initCal.get(Calendar.HOUR_OF_DAY)) }
    var minute by remember { mutableIntStateOf(initCal.get(Calendar.MINUTE)) }
    var pickTime by remember { mutableStateOf(false) }
    var recType by remember { mutableStateOf(existing?.recurrenceType ?: "NONE") }
    var intervalText by remember { mutableStateOf((existing?.recurrenceInterval ?: 1).toString()) }
    var missingPolicy by remember { mutableStateOf(existing?.recurrenceMissingDayPolicy ?: "LAST_DAY") }

    if (pickTime) {
        CircularTimePickerDialog(
            initialHour24 = hour,
            initialMinute = minute,
            use24Hour = use24Hour,
            onDismiss = { pickTime = false },
            onConfirm = { h, m -> hour = h; minute = m; pickTime = false }
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "موعد جديد" else "تعديل الموعد") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("عنوان الموعد") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedButton(onClick = { pickTime = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Icon(Icons.Rounded.Schedule, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("الوقت: ${FormatUtils.formatHourMinute(hour, minute, use24Hour)}")
                }
                OutlinedTextField(value = location, onValueChange = { location = it }, label = { Text("المكان (اختياري)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = desc, onValueChange = { desc = it }, label = { Text("الوصف (اختياري)") }, singleLine = true, modifier = Modifier.fillMaxWidth())

                Text("التكرار", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    listOf(RecurrenceType.NONE, RecurrenceType.DAILY, RecurrenceType.EVERY_N_DAYS, RecurrenceType.MONTHLY_DATE).forEach { rt ->
                        FilterChip(
                            selected = recType == rt.id,
                            onClick = { recType = rt.id },
                            label = { Text(rt.labelAr.take(10), maxLines = 1) },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        )
                    }
                }
                if (recType == "EVERY_N_DAYS") {
                    OutlinedTextField(
                        value = intervalText,
                        onValueChange = { intervalText = it.filter { c -> c.isDigit() }.take(3) },
                        label = { Text("كل كم يوم؟ (مثال: 31 يوماً بدقة)") },
                        singleLine = true
                    )
                }
                if (recType == "MONTHLY_DATE") {
                    Text("إذا لم يوجد هذا اليوم في أحد الأشهر:", style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        MissingDayPolicy.entries.forEach { p ->
                            FilterChip(
                                selected = missingPolicy == p.id,
                                onClick = { missingPolicy = p.id },
                                label = { Text(p.labelAr, maxLines = 1) },
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val cal = Calendar.getInstance(tz).apply {
                        timeInMillis = existing?.startEpochMillis ?: System.currentTimeMillis()
                        set(Calendar.HOUR_OF_DAY, hour)
                        set(Calendar.MINUTE, minute)
                        set(Calendar.SECOND, 0)
                        set(Calendar.MILLISECOND, 0)
                    }
                    val seriesId = if (recType != "NONE") existing?.recurrenceSeriesId ?: UUID.randomUUID().toString() else null
                    onSave(
                        existing?.copy(
                            title = title.trim(),
                            location = location.trim(),
                            description = desc.trim(),
                            startEpochMillis = cal.timeInMillis,
                            endEpochMillis = cal.timeInMillis + 3_600_000L,
                            recurrenceType = recType,
                            recurrenceInterval = intervalText.toIntOrNull()?.coerceAtLeast(1) ?: 1,
                            recurrenceMissingDayPolicy = missingPolicy,
                            recurrenceSeriesId = seriesId
                        ) ?: CalendarEventEntity(
                            title = title.trim(),
                            location = location.trim(),
                            description = desc.trim(),
                            startEpochMillis = cal.timeInMillis,
                            endEpochMillis = cal.timeInMillis + 3_600_000L,
                            isTimeBlock = false,
                            effectiveColorKey = ApprovedAccentColors.first().key,
                            recurrenceType = recType,
                            recurrenceInterval = intervalText.toIntOrNull()?.coerceAtLeast(1) ?: 1,
                            recurrenceMissingDayPolicy = missingPolicy,
                            recurrenceSeriesId = seriesId
                        )
                    )
                },
                enabled = title.isNotBlank()
            ) { Text("حفظ") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } }
    )
}
