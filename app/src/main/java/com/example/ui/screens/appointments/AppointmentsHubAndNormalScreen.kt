package com.example.ui.screens.appointments

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.data.local.AppSettingsEntity
import com.example.data.local.CalendarEventEntity
import com.example.data.local.CustomSoundEntity
import com.example.domain.format.FormatUtils
import com.example.domain.recurrence.RecurrenceEngine
import com.example.domain.recurrence.RecurrenceRule
import com.example.domain.recurrence.RecurrenceScope
import com.example.ui.components.CircularTimePickerDialog
import com.example.ui.components.CompactDatePickerField
import com.example.ui.components.MawaqeetCard
import com.example.ui.components.MawaqeetEmptyState
import com.example.ui.components.MawaqeetSearchField
import com.example.ui.components.NearestEventCard
import com.example.ui.components.RecurrenceConfigSection
import com.example.ui.components.SoundPickerField
import com.example.ui.components.mawaqeetBottomClearance
import com.example.ui.components.mawaqeetFabBottomOffset
import com.example.ui.theme.ApprovedAccentColors
import com.example.ui.theme.LocalMawaqeetTokens
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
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
        contentPadding = PaddingValues(top = 8.dp, bottom = mawaqeetBottomClearance(extra = 12.dp)),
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
    customSounds: List<CustomSoundEntity> = emptyList(),
    onUpdateSettings: ((AppSettingsEntity) -> AppSettingsEntity) -> Unit,
    onUpsert: (CalendarEventEntity) -> Unit,
    onDelete: (CalendarEventEntity) -> Unit,
    onDeleteFuture: (String, Long) -> Unit,
    onUpdateSeries: (CalendarEventEntity) -> Unit,
    onRecurringEdit: (original: CalendarEventEntity, updated: CalendarEventEntity, scope: RecurrenceScope) -> Unit = { _, ev, sc ->
        if (sc == RecurrenceScope.ENTIRE_SERIES) onUpdateSeries(ev) else onUpsert(ev.copy(isExceptionOverride = sc == RecurrenceScope.THIS_ONLY))
    },
    onRecurringDelete: (occurrence: CalendarEventEntity, scope: RecurrenceScope) -> Unit = { ev, sc ->
        if (sc == RecurrenceScope.THIS_AND_FUTURE && ev.recurrenceSeriesId != null) onDeleteFuture(ev.recurrenceSeriesId, ev.startEpochMillis)
        else onDelete(ev)
    },
    onAddCustomSound: (CustomSoundEntity) -> Unit = {},
    onRemoveCustomSound: (CustomSoundEntity) -> Unit = {},
    onRenameCustomSound: ((CustomSoundEntity, String) -> Unit)? = null,
    onCheckSoundUsages: (suspend (String) -> List<String>)? = null
) {
    val tokens = LocalMawaqeetTokens.current
    val tz = remember(settings.timeZoneId) { TimeZone.getTimeZone(settings.timeZoneId) }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var searchQuery by remember { mutableStateOf("") }
    var showAdd by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<CalendarEventEntity?>(null) }
    var deleteScopeTarget by remember { mutableStateOf<CalendarEventEntity?>(null) }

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
    var liveNowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            liveNowMillis = System.currentTimeMillis()
            delay(1_000L)
        }
    }
    val nearest = remember(normalAppointments, liveNowMillis) {
        normalAppointments.firstOrNull { it.startEpochMillis > liveNowMillis }
    }
    val effectiveViewStyle = remember(settings.appointmentViewStyle) {
        if (settings.appointmentViewStyle == "SCHEDULE") "SCHEDULE" else "TIMELINE"
    }

    var editScopePending by remember { mutableStateOf<Pair<CalendarEventEntity, CalendarEventEntity>?>(null) }

    if (showAdd || editing != null) {
        AppointmentEditorDialog(
            existing = editing,
            use24Hour = settings.use24Hour,
            primaryCalendarSystem = settings.primaryCalendarSystem,
            hijriOffsetDays = settings.hijriOffset,
            weekStartDay = settings.weekStartDay,
            tz = tz,
            customSounds = customSounds,
            onAddCustomSound = onAddCustomSound,
            onRemoveCustomSound = onRemoveCustomSound,
            onRenameCustomSound = onRenameCustomSound,
            onCheckSoundUsages = onCheckSoundUsages,
            onDismiss = { showAdd = false; editing = null },
            onSave = { ev ->
                val orig = editing
                if (orig != null && orig.recurrenceSeriesId != null && orig.recurrenceType != "NONE") {
                    editScopePending = orig to ev
                } else {
                    onUpsert(ev)
                }
                showAdd = false
                editing = null
            }
        )
    }

    if (editScopePending != null) {
        val (orig, pending) = editScopePending!!
        AlertDialog(
            onDismissRequest = { editScopePending = null },
            title = { Text("تعديل موعد متكرر") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("اختر نطاق تطبيق التعديل:")
                    Button(
                        onClick = { onRecurringEdit(orig, pending, RecurrenceScope.THIS_ONLY); editScopePending = null },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    ) { Text(RecurrenceScope.THIS_ONLY.labelAr) }
                    OutlinedButton(
                        onClick = { onRecurringEdit(orig, pending, RecurrenceScope.THIS_AND_FUTURE); editScopePending = null },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    ) { Text(RecurrenceScope.THIS_AND_FUTURE.labelAr) }
                    OutlinedButton(
                        onClick = { onRecurringEdit(orig, pending, RecurrenceScope.ENTIRE_SERIES); editScopePending = null },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    ) { Text(RecurrenceScope.ENTIRE_SERIES.labelAr) }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { editScopePending = null }) { Text("إلغاء") } }
        )
    }

    if (deleteScopeTarget != null) {
        val target = deleteScopeTarget!!
        AlertDialog(
            onDismissRequest = { deleteScopeTarget = null },
            title = { Text("حذف موعد متكرر") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("اختر نطاق الحذف (لا تُحذف المواعيد السابقة عند حذف المستقبلية):")
                    OutlinedButton(
                        onClick = {
                            onRecurringDelete(target, RecurrenceScope.THIS_ONLY)
                            deleteScopeTarget = null
                            scope.launch {
                                val res = snackbarHostState.showSnackbar("تم حذف هذا الموعد فقط", actionLabel = "تراجع")
                                if (res == SnackbarResult.ActionPerformed) onUpsert(target)
                            }
                        },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    ) { Text(RecurrenceScope.THIS_ONLY.labelAr) }
                    Button(
                        onClick = {
                            onRecurringDelete(target, RecurrenceScope.THIS_AND_FUTURE)
                            deleteScopeTarget = null
                            scope.launch {
                                snackbarHostState.showSnackbar("تم حذف هذا الموعد والمواعيد اللاحقة")
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = tokens.errorColor),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    ) { Text(RecurrenceScope.THIS_AND_FUTURE.labelAr) }
                    Button(
                        onClick = {
                            onRecurringDelete(target, RecurrenceScope.ENTIRE_SERIES)
                            deleteScopeTarget = null
                            scope.launch {
                                snackbarHostState.showSnackbar("تم حذف السلسلة كاملة")
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = tokens.errorColor),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    ) { Text(RecurrenceScope.ENTIRE_SERIES.labelAr) }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { deleteScopeTarget = null }) { Text("إلغاء") } }
        )
    }

    Scaffold(
        containerColor = androidx.compose.ui.graphics.Color.Transparent,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(snackbarHostState, modifier = Modifier.padding(bottom = mawaqeetFabBottomOffset(gap = 10.dp, insideScaffold = false))) },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showAdd = true },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.padding(bottom = mawaqeetFabBottomOffset(gap = 10.dp, insideScaffold = true)).testTag("appt_add_fab")
            ) { Icon(Icons.Rounded.Add, contentDescription = "إضافة موعد") }
        }
    ) { innerPad ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPad).padding(horizontal = tokens.spacing.screenPadding),
            contentPadding = PaddingValues(top = 6.dp, bottom = mawaqeetBottomClearance(extra = 16.dp)),
            verticalArrangement = Arrangement.spacedBy(tokens.spacing.itemGap)
        ) {
            item {
                val countdownLabel = nearest?.let { ev ->
                    val diffSec = ((ev.startEpochMillis - liveNowMillis).coerceAtLeast(0L)) / 1000L
                    val d = diffSec / 86_400L
                    val h = (diffSec % 86_400L) / 3_600L
                    val m = (diffSec % 3_600L) / 60L
                    val s = diffSec % 60L
                    buildString {
                        if (d > 0) append("${d}ي ")
                        append("%02d:%02d:%02d".format(h, m, s))
                    }
                }
                NearestEventCard(
                    badgeLabel = "أقرب موعد قادم",
                    eventTitle = nearest?.title,
                    eventDateTime = nearest?.let { "${FormatUtils.formatDateShortAr(it.startEpochMillis, tz.id)} • ${FormatUtils.formatTime(it.startEpochMillis, tz.id, settings.use24Hour)}" },
                    countdownText = countdownLabel,
                    emptyMessage = "لا توجد مواعيد قادمة مجدولة",
                    icon = Icons.Rounded.Event,
                    onClick = { nearest?.let { editing = it } }
                )
            }

            item {
                MawaqeetSearchField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = "ابحث في المواعيد...",
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // Exactly 2 view styles: Timeline | Daily Schedule (CARDS removed per Part 5)
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    listOf("TIMELINE" to "خط زمني", "SCHEDULE" to "جدول يومي").forEach { (k, lbl) ->
                        FilterChip(
                            selected = effectiveViewStyle == k,
                            onClick = { onUpdateSettings { it.copy(appointmentViewStyle = k) } },
                            label = { Text(lbl, maxLines = 1) },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("appt_view_$k")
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
            } else if (effectiveViewStyle == "SCHEDULE") {
                val grouped = normalAppointments.groupBy { FormatUtils.formatDateShortAr(it.startEpochMillis, tz.id) }
                grouped.forEach { (dateLabel, dayItems) ->
                    item(key = "hdr_$dateLabel") {
                        Text(
                            text = dateLabel,
                            style = MaterialTheme.typography.titleSmall,
                            color = tokens.goldText,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                    items(dayItems, key = { "sch_${it.id}_${it.startEpochMillis}" }) { ev ->
                        MawaqeetCard(onClick = { editing = ev }, contentPadding = 12.dp) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Surface(
                                    color = tokens.gold.copy(alpha = 0.16f),
                                    shape = RoundedCornerShape(tokens.corners.small)
                                ) {
                                    Text(
                                        text = FormatUtils.formatTime(ev.startEpochMillis, tz.id, settings.use24Hour),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = tokens.goldText,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(ev.title, style = MaterialTheme.typography.titleSmall)
                                    if (ev.location.isNotBlank()) {
                                        Text(ev.location, style = MaterialTheme.typography.bodySmall, color = tokens.secondaryText)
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
            } else {
                items(normalAppointments, key = { "tl_${it.id}_${it.startEpochMillis}" }) { ev ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.padding(top = 14.dp)
                        ) {
                            Box(modifier = Modifier.size(12.dp).clip(CircleShape).background(tokens.gold))
                            Box(modifier = Modifier.width(2.dp).height(44.dp).background(tokens.gold.copy(alpha = 0.28f)))
                        }
                        MawaqeetCard(
                            onClick = { editing = ev },
                            contentPadding = 12.dp,
                            modifier = Modifier.weight(1f)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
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
}

@Composable
private fun AppointmentEditorDialog(
    existing: CalendarEventEntity?,
    use24Hour: Boolean,
    primaryCalendarSystem: String,
    hijriOffsetDays: Int,
    weekStartDay: Int,
    tz: TimeZone,
    customSounds: List<CustomSoundEntity>,
    onAddCustomSound: (CustomSoundEntity) -> Unit,
    onRemoveCustomSound: (CustomSoundEntity) -> Unit,
    onRenameCustomSound: ((CustomSoundEntity, String) -> Unit)? = null,
    onCheckSoundUsages: (suspend (String) -> List<String>)? = null,
    onDismiss: () -> Unit,
    onSave: (CalendarEventEntity) -> Unit
) {
    var title by remember { mutableStateOf(existing?.title ?: "") }
    var location by remember { mutableStateOf(existing?.location ?: "") }
    var desc by remember { mutableStateOf(existing?.description ?: "") }
    val initCal = remember { Calendar.getInstance(tz).apply { timeInMillis = existing?.startEpochMillis ?: (System.currentTimeMillis() + 3_600_000L) } }
    var selectedDate by remember {
        mutableStateOf(
            Instant.ofEpochMilli(existing?.startEpochMillis ?: (System.currentTimeMillis() + 3_600_000L))
                .atZone(ZoneId.of(tz.id)).toLocalDate()
        )
    }
    var hour by remember { mutableIntStateOf(initCal.get(Calendar.HOUR_OF_DAY)) }
    var minute by remember { mutableIntStateOf(initCal.get(Calendar.MINUTE)) }
    var pickTime by remember { mutableStateOf(false) }
    val defaultDateIso = remember(selectedDate) { selectedDate.toString() }
    var recRule by remember {
        mutableStateOf(
            RecurrenceRule(
                type = existing?.recurrenceType ?: "NONE",
                interval = existing?.recurrenceInterval ?: 1,
                unit = existing?.recurrenceUnit ?: "DAY",
                weekdaysCsv = existing?.recurrenceWeekdaysCsv ?: "",
                startDateIso = existing?.recurrenceStartDateIso ?: defaultDateIso,
                endDateIso = existing?.recurrenceEndDateIso,
                missingDayPolicy = existing?.recurrenceMissingDayPolicy ?: "LAST_DAY"
            )
        )
    }
    val context = LocalContext.current
    var reminderEnabled by remember { mutableStateOf(existing?.reminderEnabled ?: true) }
    var reminderMinutesBefore by remember { mutableIntStateOf(existing?.reminderMinutesBefore ?: 0) }
    var alertMode by remember { mutableStateOf(existing?.alertMode ?: "POPUP") }
    var shakeOnlyMode by remember { mutableStateOf(existing?.shakeOnlyMode ?: com.example.platform.ShakePolicy.MODE_INHERIT) }
    var repeatDurationOverride by remember { mutableStateOf(existing?.repeatDurationMinutes?.toString() ?: "") }
    var repeatCountOverride by remember { mutableStateOf(existing?.repeatCount?.toString() ?: "") }
    var snoozeMinutesOverride by remember { mutableStateOf(existing?.snoozeMinutes?.toString() ?: "") }
    var snoozeMaxOverride by remember { mutableStateOf(existing?.snoozeMaxCount?.toString() ?: "") }
    var showAdvancedOverrides by remember { mutableStateOf(
        existing?.repeatDurationMinutes != null || existing?.repeatCount != null ||
            existing?.snoozeMinutes != null || existing?.snoozeMaxCount != null
    ) }
    var notifDeniedWarning by remember { mutableStateOf(false) }
    var soundKey by remember { mutableStateOf(existing?.alertSoundKey ?: "DEFAULT") }
    var soundUri by remember { mutableStateOf(existing?.alertSoundUri) }
    val notifPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        notifDeniedWarning = !granted
    }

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
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("عنوان الموعد") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                CompactDatePickerField(
                    label = "التاريخ",
                    selectedDate = selectedDate,
                    primaryCalendarSystem = primaryCalendarSystem,
                    hijriOffsetDays = hijriOffsetDays,
                    weekStartDay = weekStartDay,
                    onSelect = { selectedDate = it }
                )
                OutlinedButton(onClick = { pickTime = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Icon(Icons.Rounded.Schedule, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("الوقت: ${FormatUtils.formatHourMinute(hour, minute, use24Hour)}")
                }
                OutlinedTextField(value = location, onValueChange = { location = it }, label = { Text("المكان (اختياري)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = desc, onValueChange = { desc = it }, label = { Text("الوصف (اختياري)") }, singleLine = true, modifier = Modifier.fillMaxWidth())

                RecurrenceConfigSection(
                    rule = recRule,
                    defaultStartDateIso = defaultDateIso,
                    onRuleChange = { recRule = it }
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("تفعيل التنبيه", style = MaterialTheme.typography.labelLarge)
                    Switch(
                        checked = reminderEnabled,
                        onCheckedChange = { checked ->
                            reminderEnabled = checked
                            if (checked && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                val granted = ContextCompat.checkSelfPermission(
                                    context,
                                    Manifest.permission.POST_NOTIFICATIONS
                                ) == PackageManager.PERMISSION_GRANTED
                                if (!granted) {
                                    notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    notifDeniedWarning = false
                                }
                            } else {
                                notifDeniedWarning = false
                            }
                        },
                        modifier = Modifier.testTag("appointment_reminder_toggle")
                    )
                }
                if (reminderEnabled && notifDeniedWarning) {
                    Text(
                        "⚠ إذن الإشعارات غير مفعّل في النظام — فعّله من إعدادات التطبيق لضمان وصول التنبيه.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }

                if (reminderEnabled) {
                    Text("وقت التذكير", style = MaterialTheme.typography.labelLarge)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(0 to "عند الموعد", 5 to "5 د", 15 to "15 د").forEach { (mins, lbl) ->
                            FilterChip(
                                selected = reminderMinutesBefore == mins,
                                onClick = { reminderMinutesBefore = mins },
                                label = { Text(lbl, maxLines = 1) },
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("appt_offset_$mins")
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(30 to "30 د", 60 to "ساعة", 1440 to "يوم").forEach { (mins, lbl) ->
                            FilterChip(
                                selected = reminderMinutesBefore == mins,
                                onClick = { reminderMinutesBefore = mins },
                                label = { Text(lbl, maxLines = 1) },
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("appt_offset_$mins")
                            )
                        }
                    }

                    Text("طريقة العرض", style = MaterialTheme.typography.labelLarge)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(
                            "FULLSCREEN" to "ملء الشاشة",
                            "POPUP" to "منبثق",
                            "STANDARD" to "إشعار عادي"
                        ).forEach { (mode, lbl) ->
                            FilterChip(
                                selected = alertMode == mode,
                                onClick = { alertMode = mode },
                                label = { Text(lbl, maxLines = 1) },
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("appt_mode_$mode")
                            )
                        }
                    }

                    Text("الإيقاف بالهز فقط", style = MaterialTheme.typography.labelLarge)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(
                            com.example.platform.ShakePolicy.MODE_INHERIT to "عام",
                            com.example.platform.ShakePolicy.MODE_ON to "مفعّل",
                            com.example.platform.ShakePolicy.MODE_OFF to "معطّل"
                        ).forEach { (mode, lbl) ->
                            FilterChip(
                                selected = shakeOnlyMode == mode,
                                onClick = { shakeOnlyMode = mode },
                                label = { Text(lbl, maxLines = 1) },
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("appt_shake_$mode")
                            )
                        }
                    }

                    TextButton(
                        onClick = { showAdvancedOverrides = !showAdvancedOverrides },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    ) {
                        Text(if (showAdvancedOverrides) "إخفاء تخصيص التكرار والغفوة" else "تخصيص التكرار والغفوة لهذا الموعد")
                    }
                    if (showAdvancedOverrides) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedTextField(
                                value = repeatDurationOverride,
                                onValueChange = { repeatDurationOverride = it.filter(Char::isDigit).take(2) },
                                label = { Text("المدة (د)") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = repeatCountOverride,
                                onValueChange = { repeatCountOverride = it.filter(Char::isDigit).take(2) },
                                label = { Text("التكرار") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedTextField(
                                value = snoozeMinutesOverride,
                                onValueChange = { snoozeMinutesOverride = it.filter(Char::isDigit).take(3) },
                                label = { Text("الغفوة (د)") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = snoozeMaxOverride,
                                onValueChange = { snoozeMaxOverride = it.filter(Char::isDigit).take(2) },
                                label = { Text("أقصى غفوات") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    SoundPickerField(
                        label = "نغمة تنبيه الموعد",
                        selectedSoundKey = soundKey,
                        selectedSoundUri = soundUri,
                        isAdhan = false,
                        customSounds = customSounds,
                        onSelect = { k, u -> soundKey = k; soundUri = u },
                        onAddCustomSound = onAddCustomSound,
                        onRemoveCustomSound = onRemoveCustomSound,
                        onRenameCustomSound = onRenameCustomSound,
                        onCheckSoundUsages = onCheckSoundUsages,
                        testTag = "appointment_sound_picker"
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val cal = Calendar.getInstance(tz).apply {
                        set(selectedDate.year, selectedDate.monthValue - 1, selectedDate.dayOfMonth, hour, minute, 0)
                        set(Calendar.MILLISECOND, 0)
                    }
                    val seriesId = if (recRule.isRecurring) existing?.recurrenceSeriesId ?: UUID.randomUUID().toString() else null
                    val parsedRepDur = repeatDurationOverride.toIntOrNull()?.takeIf { it > 0 }?.coerceIn(1, 60)
                    val parsedRepCnt = repeatCountOverride.toIntOrNull()?.takeIf { it >= 0 }?.coerceIn(0, 100)
                    val parsedSnzMin = snoozeMinutesOverride.toIntOrNull()?.takeIf { it > 0 }?.coerceIn(1, 120)
                    val parsedSnzMax = snoozeMaxOverride.toIntOrNull()?.takeIf { it >= 0 }?.coerceIn(0, 50)
                    onSave(
                        existing?.copy(
                            title = title.trim(),
                            location = location.trim(),
                            description = desc.trim(),
                            startEpochMillis = cal.timeInMillis,
                            endEpochMillis = cal.timeInMillis + 3_600_000L,
                            recurrenceType = recRule.type,
                            recurrenceInterval = recRule.interval.coerceAtLeast(1),
                            recurrenceUnit = recRule.unit,
                            recurrenceWeekdaysCsv = recRule.weekdaysCsv,
                            recurrenceStartDateIso = if (recRule.isRecurring) recRule.startDateIso ?: defaultDateIso else null,
                            recurrenceEndDateIso = if (recRule.isRecurring) recRule.endDateIso else null,
                            recurrenceMissingDayPolicy = recRule.missingDayPolicy,
                            recurrenceSeriesId = seriesId,
                            reminderEnabled = reminderEnabled,
                            reminderMinutesBefore = reminderMinutesBefore,
                            alertMode = alertMode,
                            shakeOnlyMode = shakeOnlyMode,
                            repeatDurationMinutes = parsedRepDur,
                            repeatCount = parsedRepCnt,
                            snoozeMinutes = parsedSnzMin,
                            snoozeMaxCount = parsedSnzMax,
                            alertSoundKey = soundKey,
                            alertSoundUri = soundUri
                        ) ?: CalendarEventEntity(
                            title = title.trim(),
                            location = location.trim(),
                            description = desc.trim(),
                            startEpochMillis = cal.timeInMillis,
                            endEpochMillis = cal.timeInMillis + 3_600_000L,
                            isTimeBlock = false,
                            effectiveColorKey = ApprovedAccentColors.first().key,
                            recurrenceType = recRule.type,
                            recurrenceInterval = recRule.interval.coerceAtLeast(1),
                            recurrenceUnit = recRule.unit,
                            recurrenceWeekdaysCsv = recRule.weekdaysCsv,
                            recurrenceStartDateIso = if (recRule.isRecurring) recRule.startDateIso ?: defaultDateIso else null,
                            recurrenceEndDateIso = if (recRule.isRecurring) recRule.endDateIso else null,
                            recurrenceMissingDayPolicy = recRule.missingDayPolicy,
                            recurrenceSeriesId = seriesId,
                            reminderEnabled = reminderEnabled,
                            reminderMinutesBefore = reminderMinutesBefore,
                            alertMode = alertMode,
                            shakeOnlyMode = shakeOnlyMode,
                            repeatDurationMinutes = parsedRepDur,
                            repeatCount = parsedRepCnt,
                            snoozeMinutes = parsedSnzMin,
                            snoozeMaxCount = parsedSnzMax,
                            alertSoundKey = soundKey,
                            alertSoundUri = soundUri
                        )
                    )
                },
                enabled = title.isNotBlank()
            ) { Text("حفظ") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } }
    )
}
