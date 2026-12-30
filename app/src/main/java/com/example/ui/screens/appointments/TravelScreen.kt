package com.example.ui.screens.appointments

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.example.data.local.*
import com.example.domain.format.FormatUtils
import com.example.platform.AudioUsageCategory
import com.example.platform.LocalMediaStorage
import com.example.ui.components.CircularTimePickerDialog
import com.example.ui.components.CompactDatePickerField
import com.example.ui.components.MawaqeetCard
import com.example.ui.components.MawaqeetEmptyState
import com.example.ui.components.NearestEventCard
import com.example.ui.components.SoundPickerField
import com.example.ui.components.mawaqeetBottomClearance
import com.example.ui.components.mawaqeetFabBottomOffset
import com.example.ui.theme.LocalMawaqeetTokens
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.TimeZone

private val tripTypes = listOf(
    "PLANE" to "طيران",
    "TRAIN" to "قطار",
    "BUS" to "حافلة",
    "CAR" to "سيارة",
    "ENTERTAINMENT" to "ترفيهية",
    "DAY_TRIP" to "رحلة يومية",
    "LOCAL" to "محلية",
    "LONG_DISTANCE" to "طويلة",
    "ACCOMMODATION" to "إقامة"
)

private val TripAlertModes = listOf(
    "POPUP" to "منبثق",
    "FULLSCREEN" to "شاشة كاملة",
    "STANDARD" to "قياسي"
)

@Composable
fun TravelScreen(
    settings: AppSettingsEntity,
    trips: List<TripEntity>,
    trashedTrips: List<TripEntity>,
    stops: List<TripStopEntity>,
    bookings: List<TripBookingEntity>,
    travelers: List<TripTravelerEntity>,
    attachments: List<TripAttachmentEntity>,
    reminders: List<TripReminderEntity>,
    tripPrepTasks: List<TripPrepTaskEntity> = emptyList(),
    tasks: List<TaskEntity>,
    nowMillis: Long,
    customSounds: List<CustomSoundEntity> = emptyList(),
    onUpdateSettings: ((AppSettingsEntity) -> AppSettingsEntity) -> Unit,
    onUpsertTrip: (TripEntity) -> Unit,
    onDeleteTrip: (TripEntity, Boolean, Boolean) -> Unit,
    onRestoreTrip: (TripEntity, Boolean) -> Unit,
    onUpsertStop: (TripStopEntity) -> Unit,
    onDeleteStop: (TripStopEntity) -> Unit,
    onUpsertBooking: (TripBookingEntity) -> Unit,
    onDeleteBooking: (TripBookingEntity) -> Unit,
    onUpsertTraveler: (TripTravelerEntity) -> Unit,
    onDeleteTraveler: (TripTravelerEntity) -> Unit,
    onUpsertAttachment: (TripAttachmentEntity) -> Unit,
    onDeleteAttachment: (TripAttachmentEntity) -> Unit,
    onUpsertReminder: (TripReminderEntity) -> Unit,
    onDeleteReminder: (TripReminderEntity) -> Unit,
    onUpsertPrepTask: (TripPrepTaskEntity) -> Unit = {},
    onDeletePrepTask: (TripPrepTaskEntity) -> Unit = {},
    onUpsertTask: (TaskEntity) -> Unit,
    onAddCustomSound: (CustomSoundEntity) -> Unit = {},
    onRemoveCustomSound: (CustomSoundEntity) -> Unit = {},
    onRenameCustomSound: ((CustomSoundEntity, String) -> Unit)? = null,
    onCheckSoundUsages: (suspend (String) -> List<String>)? = null
) {
    val context = LocalContext.current
    val tokens = LocalMawaqeetTokens.current
    val tz = remember(settings.timeZoneId) { TimeZone.getTimeZone(settings.timeZoneId) }

    var showCreate by remember { mutableStateOf(false) }
    var editingTrip by remember { mutableStateOf<TripEntity?>(null) }
    var selectedTripId by remember { mutableStateOf<Long?>(null) }
    var showTrash by remember { mutableStateOf(false) }
    var deletingTrip by remember { mutableStateOf<TripEntity?>(null) }
    var storageWarningShown by remember { mutableStateOf(false) }
    var pendingAttachTripId by remember { mutableStateOf<Long?>(null) }
    var showStorageWarningDialog by remember { mutableStateOf(false) }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        val tid = pendingAttachTripId
        if (uri != null && tid != null) {
            val savedPath = LocalMediaStorage.copyUriToPrivateDir(context, uri, "travel", "trip_${tid}_${System.currentTimeMillis()}")
            if (savedPath != null) {
                val f = java.io.File(savedPath)
                onUpsertAttachment(
                    TripAttachmentEntity(
                        tripId = tid,
                        displayName = uri.lastPathSegment ?: f.name,
                        localPath = savedPath,
                        mimeType = context.contentResolver.getType(uri).orEmpty(),
                        sizeBytes = f.length()
                    )
                )
            }
        }
    }

    if (showStorageWarningDialog) {
        AlertDialog(
            onDismissRequest = { showStorageWarningDialog = false },
            title = { Text("تنبيه الخصوصية والتخزين المحلي") },
            text = { Text("تُحفظ المرفقات محلياً فقط داخل مساحة التطبيق الخاصة على جهازك وتستهلك من مساحة التخزين الداخلية. لا يتم رفع أي ملف إلى الإنترنت.") },
            confirmButton = {
                Button(onClick = {
                    storageWarningShown = true
                    showStorageWarningDialog = false
                    filePicker.launch(arrayOf("*/*"))
                }, modifier = Modifier.heightIn(min = 48.dp)) { Text("متابعة واختيار ملف") }
            },
            dismissButton = { TextButton(onClick = { showStorageWarningDialog = false }, modifier = Modifier.heightIn(min = 48.dp)) { Text("إلغاء") } }
        )
    }

    val nearest = remember(trips, nowMillis) {
        trips.filter { it.endEpochMillis >= nowMillis }.minByOrNull { it.startEpochMillis }
    }

    if (showCreate || editingTrip != null) {
        TripEditorDialog(
            existing = editingTrip,
            settings = settings,
            onDismiss = { showCreate = false; editingTrip = null },
            onSave = { onUpsertTrip(it); showCreate = false; editingTrip = null }
        )
    }

    if (deletingTrip != null) {
        val tr = deletingTrip!!
        val linkedTasksCount = tasks.count { it.linkedTripId == tr.id && it.trashDeletedAtMillis == null }
        val prepCount = tripPrepTasks.count { it.tripId == tr.id }
        AlertDialog(
            onDismissRequest = { deletingTrip = null },
            title = { Text("حذف الرحلة «${tr.title}»") },
            text = { Text("مرتبطة بـ ${linkedTasksCount + prepCount} مهام تجهيز و${reminders.count { it.tripId == tr.id }} تذكيرات و${attachments.count { it.tripId == tr.id }} مرفقات. سيتم إلغاء جميع التذكيرات المرتبطة.") },
            confirmButton = {
                Button(
                    onClick = { onDeleteTrip(tr, true, true); deletingTrip = null; selectedTripId = null },
                    colors = ButtonDefaults.buttonColors(containerColor = tokens.errorColor),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text("حذف الرحلة ومهامها") }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = { onDeleteTrip(tr, false, true); deletingTrip = null; selectedTripId = null },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text("حذف الرحلة فقط") }
            }
        )
    }

    val selectedTrip = trips.firstOrNull { it.id == selectedTripId }
    if (selectedTrip != null) {
        TripDetailsScreen(
            trip = selectedTrip,
            settings = settings,
            stops = stops.filter { it.tripId == selectedTrip.id }.sortedBy { it.sortOrder },
            bookings = bookings.filter { it.tripId == selectedTrip.id },
            travelers = travelers.filter { it.tripId == selectedTrip.id },
            attachments = attachments.filter { it.tripId == selectedTrip.id },
            reminders = reminders.filter { it.tripId == selectedTrip.id },
            prepTasks = tripPrepTasks.filter { it.tripId == selectedTrip.id }.sortedWith(compareBy({ it.isCompleted }, { it.dueEpochMillis ?: Long.MAX_VALUE }, { it.sortOrder })),
            linkedTasks = tasks.filter { it.linkedTripId == selectedTrip.id && it.trashDeletedAtMillis == null },
            tz = tz,
            customSounds = customSounds,
            onAddCustomSound = onAddCustomSound,
            onRemoveCustomSound = onRemoveCustomSound,
            onRenameCustomSound = onRenameCustomSound,
            onCheckSoundUsages = onCheckSoundUsages,
            onBack = { selectedTripId = null },
            onEditTrip = { editingTrip = selectedTrip },
            onUpdateTrip = onUpsertTrip,
            onRequestDeleteTrip = { deletingTrip = selectedTrip },
            onUpsertStop = onUpsertStop,
            onDeleteStop = onDeleteStop,
            onUpsertBooking = onUpsertBooking,
            onDeleteBooking = onDeleteBooking,
            onUpsertTraveler = onUpsertTraveler,
            onDeleteTraveler = onDeleteTraveler,
            onAttachFile = {
                pendingAttachTripId = selectedTrip.id
                if (!storageWarningShown) showStorageWarningDialog = true
                else filePicker.launch(arrayOf("*/*"))
            },
            onDeleteAttachment = { att ->
                LocalMediaStorage.deleteLocalFile(att.localPath)
                onDeleteAttachment(att)
            },
            onUpsertReminder = onUpsertReminder,
            onDeleteReminder = onDeleteReminder,
            onUpsertPrepTask = onUpsertPrepTask,
            onDeletePrepTask = onDeletePrepTask,
            onToggleTask = { t -> onUpsertTask(t.copy(isCompleted = !t.isCompleted, status = if (!t.isCompleted) "COMPLETED" else "NOT_STARTED")) }
        )
        return
    }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(horizontal = tokens.spacing.screenPadding),
            contentPadding = PaddingValues(top = 6.dp, bottom = mawaqeetBottomClearance(extra = 12.dp)),
            verticalArrangement = Arrangement.spacedBy(tokens.spacing.itemGap)
        ) {
            item {
                NearestEventCard(
                    badgeLabel = "أقرب رحلة قادمة",
                    eventTitle = nearest?.title,
                    eventDateTime = nearest?.let { "${it.origin} ← ${it.destination} • ${FormatUtils.formatDateShortAr(it.startEpochMillis, tz.id)}" },
                    countdownText = nearest?.let { FormatUtils.formatCountdown(it.startEpochMillis - nowMillis) },
                    emptyMessage = "لا توجد رحلات مجدولة",
                    icon = Icons.Rounded.FlightTakeoff,
                    onClick = { nearest?.let { selectedTripId = it.id } }
                )
            }
            item {
                MawaqeetCard(contentPadding = 12.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("الاحتفاظ بسجل الرحلات السابقة", style = MaterialTheme.typography.titleSmall)
                            Text("افتراضياً معطّل حفاظاً على المساحة", style = MaterialTheme.typography.bodySmall, color = tokens.secondaryText)
                        }
                        Switch(checked = settings.retainTravelHistory, onCheckedChange = { v -> onUpdateSettings { it.copy(retainTravelHistory = v) } })
                    }
                }
            }
            if (trashedTrips.isNotEmpty()) {
                item {
                    OutlinedButton(onClick = { showTrash = !showTrash }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text(if (showTrash) "إخفاء سلة الرحلات" else "عرض سلة الرحلات (${trashedTrips.size})")
                    }
                }
            }
            if (showTrash) {
                items(trashedTrips, key = { "trash_${it.id}" }) { tr ->
                    MawaqeetCard(contentPadding = 12.dp) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(tr.title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                            TextButton(onClick = { onRestoreTrip(tr, true) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("استعادة") }
                            TextButton(onClick = { onDeleteTrip(tr, true, false) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("حذف نهائي", color = tokens.errorColor) }
                        }
                    }
                }
            }
            if (trips.isEmpty()) {
                item {
                    MawaqeetEmptyState(
                        icon = Icons.Rounded.FlightTakeoff,
                        title = "لا توجد رحلات مسجلة",
                        subtitle = "أضف رحلتك بمحطاتها وحجوزاتها والمشاركين ومهام التجهيز والتذكيرات المستقلة.",
                        actionLabel = "إضافة رحلة",
                        onAction = { showCreate = true }
                    )
                }
            } else {
                items(trips, key = { it.id }) { trip ->
                    val typeLabel = tripTypes.firstOrNull { it.first == trip.tripType }?.second ?: "رحلة"
                    val remCount = reminders.count { it.tripId == trip.id && it.isEnabled }
                    val prepDone = tripPrepTasks.count { it.tripId == trip.id && it.isCompleted }
                    val prepTotal = tripPrepTasks.count { it.tripId == trip.id }
                    MawaqeetCard(onClick = { selectedTripId = trip.id }, contentPadding = 14.dp) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(tokens.gold.copy(alpha = 0.16f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Rounded.FlightTakeoff, contentDescription = typeLabel, tint = tokens.goldText)
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(trip.title, style = MaterialTheme.typography.titleMedium)
                                Text("$typeLabel • ${trip.origin} ← ${trip.destination}", style = MaterialTheme.typography.bodySmall, color = tokens.secondaryText)
                                Text(
                                    "${FormatUtils.formatDateShortAr(trip.startEpochMillis, tz.id)}" +
                                        (if (remCount > 0) " • $remCount تذكير" else "") +
                                        (if (prepTotal > 0) " • تجهيز $prepDone/$prepTotal" else ""),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = tokens.goldText
                                )
                            }
                            IconButton(onClick = { deletingTrip = trip }) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "حذف الرحلة", tint = tokens.errorColor)
                            }
                        }
                    }
                }
            }
        }

        FloatingActionButton(
            onClick = { showCreate = true },
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 20.dp, bottom = mawaqeetFabBottomOffset(gap = 10.dp, insideScaffold = false))
                .testTag("travel_add_fab")
        ) { Icon(Icons.Rounded.Add, contentDescription = "إضافة رحلة") }
    }
}

@Composable
private fun TripDetailsScreen(
    trip: TripEntity,
    settings: AppSettingsEntity,
    stops: List<TripStopEntity>,
    bookings: List<TripBookingEntity>,
    travelers: List<TripTravelerEntity>,
    attachments: List<TripAttachmentEntity>,
    reminders: List<TripReminderEntity>,
    prepTasks: List<TripPrepTaskEntity>,
    linkedTasks: List<TaskEntity>,
    tz: TimeZone,
    customSounds: List<CustomSoundEntity>,
    onAddCustomSound: (CustomSoundEntity) -> Unit,
    onRemoveCustomSound: (CustomSoundEntity) -> Unit,
    onRenameCustomSound: ((CustomSoundEntity, String) -> Unit)?,
    onCheckSoundUsages: (suspend (String) -> List<String>)?,
    onBack: () -> Unit,
    onEditTrip: () -> Unit,
    onUpdateTrip: (TripEntity) -> Unit,
    onRequestDeleteTrip: () -> Unit,
    onUpsertStop: (TripStopEntity) -> Unit,
    onDeleteStop: (TripStopEntity) -> Unit,
    onUpsertBooking: (TripBookingEntity) -> Unit,
    onDeleteBooking: (TripBookingEntity) -> Unit,
    onUpsertTraveler: (TripTravelerEntity) -> Unit,
    onDeleteTraveler: (TripTravelerEntity) -> Unit,
    onAttachFile: () -> Unit,
    onDeleteAttachment: (TripAttachmentEntity) -> Unit,
    onUpsertReminder: (TripReminderEntity) -> Unit,
    onDeleteReminder: (TripReminderEntity) -> Unit,
    onUpsertPrepTask: (TripPrepTaskEntity) -> Unit,
    onDeletePrepTask: (TripPrepTaskEntity) -> Unit,
    onToggleTask: (TaskEntity) -> Unit
) {
    val tokens = LocalMawaqeetTokens.current
    val zone = remember(tz.id) { ZoneId.of(tz.id) }
    var newStopName by remember { mutableStateOf("") }
    var newBookingRef by remember { mutableStateOf("") }
    var newTravelerName by remember { mutableStateOf("") }
    var editingTraveler by remember { mutableStateOf<TripTravelerEntity?>(null) }
    var editingReminder by remember { mutableStateOf<Pair<Boolean, TripReminderEntity?>?>(null) } // (isNew, existing)
    var editingPrepTask by remember { mutableStateOf<Pair<Boolean, TripPrepTaskEntity?>?>(null) }
    var tTickets by remember(trip.id) { mutableStateOf(trip.budgetTickets.takeIf { it > 0 }?.toString().orEmpty()) }
    var tAcc by remember(trip.id) { mutableStateOf(trip.budgetAccommodation.takeIf { it > 0 }?.toString().orEmpty()) }
    var tTrans by remember(trip.id) { mutableStateOf(trip.budgetTransport.takeIf { it > 0 }?.toString().orEmpty()) }
    var tOther by remember(trip.id) { mutableStateOf(trip.budgetOther.takeIf { it > 0 }?.toString().orEmpty()) }

    if (editingTraveler != null) {
        val tr = editingTraveler!!
        var name by remember(tr.id) { mutableStateOf(tr.fullName) }
        AlertDialog(
            onDismissRequest = { editingTraveler = null },
            title = { Text("تعديل اسم المشارك") },
            text = { OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("الاسم") }, singleLine = true, modifier = Modifier.fillMaxWidth()) },
            confirmButton = {
                Button(onClick = { onUpsertTraveler(tr.copy(fullName = name.trim())); editingTraveler = null }, enabled = name.isNotBlank()) { Text("حفظ") }
            },
            dismissButton = { TextButton(onClick = { editingTraveler = null }) { Text("إلغاء") } }
        )
    }

    if (editingReminder != null) {
        val existingRem = editingReminder!!.second
        val defaultMs = existingRem?.triggerEpochMillis ?: (trip.startEpochMillis - 86_400_000L).coerceAtLeast(System.currentTimeMillis() + 3_600_000L)
        val initZdt = Instant.ofEpochMilli(defaultMs).atZone(zone)
        var label by remember { mutableStateOf(existingRem?.label ?: "تذكير الرحلة") }
        var remDate by remember { mutableStateOf(initZdt.toLocalDate()) }
        var remHour by remember { mutableIntStateOf(initZdt.hour) }
        var remMin by remember { mutableIntStateOf(initZdt.minute) }
        var showTimePicker by remember { mutableStateOf(false) }
        var rEnabled by remember { mutableStateOf(existingRem?.isEnabled ?: true) }
        var rMode by remember { mutableStateOf(existingRem?.alertMode ?: "POPUP") }
        var rSoundKey by remember { mutableStateOf(existingRem?.alertSoundKey ?: "DEFAULT") }
        var rSoundUri by remember { mutableStateOf(existingRem?.alertSoundUri) }

        if (showTimePicker) {
            CircularTimePickerDialog(
                initialHour24 = remHour,
                initialMinute = remMin,
                use24Hour = settings.use24Hour,
                title = "وقت تذكير الرحلة",
                onDismiss = { showTimePicker = false },
                onConfirm = { h, m -> remHour = h; remMin = m; showTimePicker = false }
            )
        }

        AlertDialog(
            onDismissRequest = { editingReminder = null },
            title = { Text(if (existingRem == null) "تذكير جديد للرحلة" else "تعديل تذكير الرحلة") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = label, onValueChange = { label = it }, label = { Text("عنوان التذكير") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    CompactDatePickerField(
                        label = "تاريخ التذكير",
                        selectedDate = remDate,
                        primaryCalendarSystem = settings.primaryCalendarSystem,
                        hijriOffsetDays = settings.hijriOffset,
                        weekStartDay = settings.weekStartDay,
                        onSelect = { remDate = it },
                        testTag = "trip_rem_date"
                    )
                    OutlinedButton(onClick = { showTimePicker = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Icon(Icons.Rounded.Schedule, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("الوقت: ${FormatUtils.ltr("%02d:%02d".format(remHour, remMin))}")
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TripAlertModes.forEach { (k, lbl) ->
                            FilterChip(
                                selected = rMode == k,
                                onClick = { rMode = k },
                                label = { Text(lbl, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center) },
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                            )
                        }
                    }
                    SoundPickerField(
                        label = "نغمة تذكير الرحلة",
                        selectedSoundKey = rSoundKey,
                        selectedSoundUri = rSoundUri,
                        isAdhan = false,
                        usageCategory = AudioUsageCategory.NOTIFICATION,
                        customSounds = customSounds,
                        onSelect = { k, u -> rSoundKey = k; rSoundUri = u },
                        onAddCustomSound = onAddCustomSound,
                        onRemoveCustomSound = onRemoveCustomSound,
                        onRenameCustomSound = onRenameCustomSound,
                        onCheckSoundUsages = onCheckSoundUsages,
                        testTag = "trip_reminder_sound_picker"
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Text("مفعّل")
                        Switch(checked = rEnabled, onCheckedChange = { rEnabled = it })
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val triggerMs = remDate.atTime(LocalTime.of(remHour, remMin)).atZone(zone).toInstant().toEpochMilli()
                    val minsBefore = ((trip.startEpochMillis - triggerMs) / 60_000L).toInt().coerceAtLeast(0)
                    val base = existingRem ?: TripReminderEntity(tripId = trip.id, minutesBefore = minsBefore)
                    onUpsertReminder(
                        base.copy(
                            label = label.trim().ifBlank { "تذكير الرحلة" },
                            minutesBefore = minsBefore,
                            triggerEpochMillis = triggerMs,
                            isEnabled = rEnabled,
                            alertMode = rMode,
                            alertSoundKey = rSoundKey,
                            alertSoundUri = rSoundUri
                        )
                    )
                    editingReminder = null
                }, modifier = Modifier.heightIn(min = 48.dp)) { Text("حفظ") }
            },
            dismissButton = { TextButton(onClick = { editingReminder = null }, modifier = Modifier.heightIn(min = 48.dp)) { Text("إلغاء") } }
        )
    }

    if (editingPrepTask != null) {
        val existingTask = editingPrepTask!!.second
        val initDate = existingTask?.dueEpochMillis?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }
        val initTime = existingTask?.dueEpochMillis?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalTime() }
        var title by remember { mutableStateOf(existingTask?.title ?: "") }
        var desc by remember { mutableStateOf(existingTask?.description ?: "") }
        var dueDate by remember { mutableStateOf(initDate) }
        var hasTime by remember { mutableStateOf(existingTask?.hasTime ?: false) }
        var hour by remember { mutableIntStateOf(initTime?.hour ?: 9) }
        var min by remember { mutableIntStateOf(initTime?.minute ?: 0) }
        var showTimePicker by remember { mutableStateOf(false) }
        var remEnabled by remember { mutableStateOf(existingTask?.reminderEnabled ?: false) }
        var soundKey by remember { mutableStateOf(existingTask?.alertSoundKey ?: "DEFAULT") }
        var soundUri by remember { mutableStateOf(existingTask?.alertSoundUri) }

        if (showTimePicker) {
            CircularTimePickerDialog(
                initialHour24 = hour,
                initialMinute = min,
                use24Hour = settings.use24Hour,
                title = "وقت مهمة التجهيز",
                onDismiss = { showTimePicker = false },
                onConfirm = { h, m -> hour = h; min = m; hasTime = true; showTimePicker = false }
            )
        }

        AlertDialog(
            onDismissRequest = { editingPrepTask = null },
            title = { Text(if (existingTask == null) "مهمة تجهيز جديدة" else "تعديل مهمة التجهيز") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("اسم المهمة") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = desc, onValueChange = { desc = it }, label = { Text("تفاصيل (اختياري)") }, modifier = Modifier.fillMaxWidth())
                    CompactDatePickerField(
                        label = "التاريخ (اختياري)",
                        selectedDate = dueDate,
                        placeholder = "بدون تاريخ محدد",
                        primaryCalendarSystem = settings.primaryCalendarSystem,
                        hijriOffsetDays = settings.hijriOffset,
                        weekStartDay = settings.weekStartDay,
                        onSelect = { dueDate = it },
                        onClear = { dueDate = null; hasTime = false; remEnabled = false },
                        testTag = "trip_prep_date"
                    )
                    if (dueDate != null) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedButton(onClick = { showTimePicker = true }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                                Text(if (hasTime) "الوقت: ${FormatUtils.ltr("%02d:%02d".format(hour, min))}" else "+ إضافة وقت (اختياري)")
                            }
                            if (hasTime) {
                                TextButton(onClick = { hasTime = false }, modifier = Modifier.heightIn(min = 48.dp)) { Text("مسح") }
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            Text("تفعيل تذكير للمهمة")
                            Switch(checked = remEnabled, onCheckedChange = { remEnabled = it })
                        }
                        if (remEnabled) {
                            SoundPickerField(
                                label = "نغمة التذكير",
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
                                testTag = "trip_prep_sound_picker"
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val dueMs = dueDate?.let { d ->
                            val t = if (hasTime) LocalTime.of(hour, min) else LocalTime.of(9, 0)
                            d.atTime(t).atZone(zone).toInstant().toEpochMilli()
                        }
                        val base = existingTask ?: TripPrepTaskEntity(tripId = trip.id, title = "")
                        onUpsertPrepTask(
                            base.copy(
                                title = title.trim(),
                                description = desc.trim(),
                                dueEpochMillis = dueMs,
                                hasTime = dueDate != null && hasTime,
                                reminderEnabled = dueDate != null && remEnabled,
                                alertSoundKey = soundKey,
                                alertSoundUri = soundUri
                            )
                        )
                        editingPrepTask = null
                    },
                    enabled = title.isNotBlank(),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text("حفظ") }
            },
            dismissButton = { TextButton(onClick = { editingPrepTask = null }, modifier = Modifier.heightIn(min = 48.dp)) { Text("إلغاء") } }
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = tokens.spacing.screenPadding),
        contentPadding = PaddingValues(top = 6.dp, bottom = mawaqeetBottomClearance(extra = 12.dp)),
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.itemGap)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                TextButton(onClick = onBack, modifier = Modifier.heightIn(min = 48.dp)) { Text("← العودة للرحلات") }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onEditTrip) { Icon(Icons.Rounded.Edit, contentDescription = "تعديل الرحلة", tint = tokens.goldText) }
                IconButton(onClick = onRequestDeleteTrip) { Icon(Icons.Rounded.DeleteOutline, contentDescription = "حذف الرحلة", tint = tokens.errorColor) }
            }
        }
        item {
            MawaqeetCard(tintColor = tokens.goldContainer) {
                Text(trip.title, style = MaterialTheme.typography.headlineSmall, color = tokens.onGoldContainer)
                Text("${trip.origin} ← ${trip.destination}", style = MaterialTheme.typography.bodyMedium, color = tokens.onGoldContainer)
                Text(
                    "${FormatUtils.formatDateShortAr(trip.startEpochMillis, tz.id)} → ${FormatUtils.formatDateShortAr(trip.endEpochMillis, tz.id)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = tokens.onGoldContainer
                )
                if (trip.totalBudget > 0) {
                    Text("الميزانية التقديرية: ${"%.2f".format(trip.totalBudget)} ${trip.currencyCode}", style = MaterialTheme.typography.titleSmall, color = tokens.onGoldContainer)
                }
            }
        }

        // Independent exact-date reminders
        item {
            MawaqeetCard {
                Row(horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text("التذكيرات المستقلة (${reminders.size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    TextButton(onClick = { editingReminder = true to null }, modifier = Modifier.heightIn(min = 48.dp).testTag("trip_add_reminder_btn")) {
                        Icon(Icons.Rounded.AddAlarm, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("تذكير")
                    }
                }
                if (reminders.isEmpty()) {
                    Text("أضف تذكيرات متعددة بتاريخ ووقت ونغمة مستقلة لكل منها.", style = MaterialTheme.typography.bodySmall, color = tokens.secondaryText)
                }
                reminders.forEach { r ->
                    val trigMs = r.triggerEpochMillis ?: (trip.startEpochMillis - r.minutesBefore * 60_000L)
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(r.label.ifBlank { "تذكير الرحلة" }, style = MaterialTheme.typography.titleSmall)
                            Text(
                                "${FormatUtils.formatDateShortAr(trigMs, tz.id)} • ${FormatUtils.formatTime(trigMs, tz.id, settings.use24Hour)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = tokens.secondaryText
                            )
                        }
                        Switch(checked = r.isEnabled, onCheckedChange = { onUpsertReminder(r.copy(isEnabled = it)) })
                        IconButton(onClick = { editingReminder = false to r }) { Icon(Icons.Rounded.Edit, contentDescription = "تعديل التذكير", tint = tokens.goldText) }
                        IconButton(onClick = { onDeleteReminder(r) }) { Icon(Icons.Rounded.DeleteOutline, contentDescription = "حذف التذكير", tint = tokens.errorColor) }
                    }
                }
            }
        }

        // Preparation Checklist Tasks (TripPrepTaskEntity + legacy linked tasks)
        item {
            MawaqeetCard {
                Row(horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    val done = prepTasks.count { it.isCompleted } + linkedTasks.count { it.isCompleted }
                    val total = prepTasks.size + linkedTasks.size
                    Text("مهام التجهيز ($done/$total)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    TextButton(onClick = { editingPrepTask = true to null }, modifier = Modifier.heightIn(min = 48.dp).testTag("trip_add_prep_btn")) {
                        Text("+ مهمة")
                    }
                }
                prepTasks.forEach { pt ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Checkbox(checked = pt.isCompleted, onCheckedChange = { onUpsertPrepTask(pt.copy(isCompleted = it)) })
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                pt.title,
                                textDecoration = if (pt.isCompleted) TextDecoration.LineThrough else TextDecoration.None,
                                color = if (pt.isCompleted) tokens.secondaryText else MaterialTheme.colorScheme.onSurface
                            )
                            pt.dueEpochMillis?.let { ms ->
                                Text(
                                    FormatUtils.formatDateShortAr(ms, tz.id) +
                                        (if (pt.hasTime) " • ${FormatUtils.formatTime(ms, tz.id, settings.use24Hour)}" else "") +
                                        (if (pt.reminderEnabled) " 🔔" else ""),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = tokens.goldText
                                )
                            }
                        }
                        IconButton(onClick = { editingPrepTask = false to pt }) { Icon(Icons.Rounded.Edit, contentDescription = "تعديل المهمة", tint = tokens.goldText) }
                        IconButton(onClick = { onDeletePrepTask(pt) }) { Icon(Icons.Rounded.Close, contentDescription = "حذف المهمة") }
                    }
                }
                linkedTasks.forEach { task ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Checkbox(checked = task.isCompleted, onCheckedChange = { onToggleTask(task) })
                        Text(
                            task.title,
                            textDecoration = if (task.isCompleted) TextDecoration.LineThrough else TextDecoration.None,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        // Travelers / Participants (add/edit/remove)
        item {
            MawaqeetCard {
                Text("المشاركون / المسافرون (${travelers.size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text("محفوظة محلياً فقط على جهازك.", style = MaterialTheme.typography.labelSmall, color = tokens.secondaryText)
                travelers.forEach { tr ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(tr.fullName, modifier = Modifier.weight(1f))
                        IconButton(onClick = { editingTraveler = tr }) { Icon(Icons.Rounded.Edit, contentDescription = "تعديل المشارك", tint = tokens.goldText) }
                        IconButton(onClick = { onDeleteTraveler(tr) }) { Icon(Icons.Rounded.Close, contentDescription = "حذف المشارك") }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(value = newTravelerName, onValueChange = { newTravelerName = it }, label = { Text("اسم مشارك") }, singleLine = true, modifier = Modifier.weight(1f))
                    Button(
                        onClick = { onUpsertTraveler(TripTravelerEntity(tripId = trip.id, fullName = newTravelerName.trim())); newTravelerName = "" },
                        enabled = newTravelerName.isNotBlank(),
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) { Text("إضافة") }
                }
            }
        }

        // Stops
        item {
            MawaqeetCard {
                Text("المحطات والتوقفات (${stops.size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                stops.forEachIndexed { idx, s ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                        Text("${idx + 1}. ${s.name}", modifier = Modifier.weight(1f))
                        if (idx > 0) IconButton(onClick = { onUpsertStop(s.copy(sortOrder = stops[idx - 1].sortOrder - 1)) }) { Icon(Icons.Rounded.ArrowUpward, contentDescription = "تقديم") }
                        if (idx < stops.lastIndex) IconButton(onClick = { onUpsertStop(s.copy(sortOrder = stops[idx + 1].sortOrder + 1)) }) { Icon(Icons.Rounded.ArrowDownward, contentDescription = "تأخير") }
                        IconButton(onClick = { onDeleteStop(s) }) { Icon(Icons.Rounded.Close, contentDescription = "حذف المحطة") }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(value = newStopName, onValueChange = { newStopName = it }, label = { Text("اسم المحطة") }, singleLine = true, modifier = Modifier.weight(1f))
                    Button(
                        onClick = {
                            onUpsertStop(TripStopEntity(tripId = trip.id, name = newStopName.trim(), arrivalEpochMillis = trip.startEpochMillis, departureEpochMillis = trip.startEpochMillis + 3_600_000L, sortOrder = stops.size))
                            newStopName = ""
                        },
                        enabled = newStopName.isNotBlank(),
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) { Text("إضافة") }
                }
            }
        }

        // Bookings & Attachments
        item {
            MawaqeetCard {
                Text("الحجوزات (${bookings.size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                bookings.forEach { b ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${b.providerName} ${b.referenceCode}", modifier = Modifier.weight(1f))
                        IconButton(onClick = { onDeleteBooking(b) }) { Icon(Icons.Rounded.Close, contentDescription = "حذف") }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(value = newBookingRef, onValueChange = { newBookingRef = it }, label = { Text("مرجع حجز / شركة") }, singleLine = true, modifier = Modifier.weight(1f))
                    Button(
                        onClick = { onUpsertBooking(TripBookingEntity(tripId = trip.id, providerName = newBookingRef.trim())); newBookingRef = "" },
                        enabled = newBookingRef.isNotBlank(),
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) { Text("إضافة") }
                }
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                Row(horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text("المرفقات المحلية (${attachments.size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    OutlinedButton(onClick = onAttachFile, modifier = Modifier.heightIn(min = 48.dp)) { Text("+ إرفاق ملف") }
                }
                attachments.forEach { a ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(a.displayName, modifier = Modifier.weight(1f), maxLines = 1)
                        IconButton(onClick = { onDeleteAttachment(a) }) { Icon(Icons.Rounded.DeleteOutline, contentDescription = "حذف المرفق", tint = tokens.errorColor) }
                    }
                }
            }
        }

        // Optional Budget
        item {
            MawaqeetCard {
                Text("الميزانية الاختيارية", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(value = tTickets, onValueChange = { tTickets = it }, label = { Text("تذاكر") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = tAcc, onValueChange = { tAcc = it }, label = { Text("إقامة") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(value = tTrans, onValueChange = { tTrans = it }, label = { Text("مواصلات") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = tOther, onValueChange = { tOther = it }, label = { Text("أخرى") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = {
                        onUpdateTrip(
                            trip.copy(
                                budgetTickets = tTickets.toDoubleOrNull() ?: 0.0,
                                budgetAccommodation = tAcc.toDoubleOrNull() ?: 0.0,
                                budgetTransport = tTrans.toDoubleOrNull() ?: 0.0,
                                budgetOther = tOther.toDoubleOrNull() ?: 0.0
                            )
                        )
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                ) { Text("حفظ الميزانية") }
            }
        }
    }
}

@Composable
private fun TripEditorDialog(
    existing: TripEntity?,
    settings: AppSettingsEntity,
    onDismiss: () -> Unit,
    onSave: (TripEntity) -> Unit
) {
    val zone = remember(settings.timeZoneId) { ZoneId.of(settings.timeZoneId) }
    val initStart = remember(existing, zone) {
        Instant.ofEpochMilli(existing?.startEpochMillis ?: (System.currentTimeMillis() + 86_400_000L)).atZone(zone)
    }
    val initEnd = remember(existing, zone) {
        Instant.ofEpochMilli(existing?.endEpochMillis ?: (System.currentTimeMillis() + 3 * 86_400_000L)).atZone(zone)
    }
    var title by remember { mutableStateOf(existing?.title ?: "") }
    var origin by remember { mutableStateOf(existing?.origin ?: "") }
    var destination by remember { mutableStateOf(existing?.destination ?: "") }
    var typeKey by remember { mutableStateOf(existing?.tripType ?: "PLANE") }
    var startDate by remember { mutableStateOf(initStart.toLocalDate()) }
    var endDate by remember { mutableStateOf(initEnd.toLocalDate()) }
    var notes by remember { mutableStateOf(existing?.notes ?: "") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "رحلة جديدة" else "تعديل الرحلة") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("عنوان الرحلة") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = origin, onValueChange = { origin = it }, label = { Text("من") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = destination, onValueChange = { destination = it }, label = { Text("إلى") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                CompactDatePickerField(
                    label = "تاريخ الانطلاق",
                    selectedDate = startDate,
                    primaryCalendarSystem = settings.primaryCalendarSystem,
                    hijriOffsetDays = settings.hijriOffset,
                    weekStartDay = settings.weekStartDay,
                    onSelect = {
                        startDate = it
                        if (endDate.isBefore(it)) endDate = it
                    },
                    testTag = "trip_start_date"
                )
                CompactDatePickerField(
                    label = "تاريخ العودة",
                    selectedDate = endDate,
                    primaryCalendarSystem = settings.primaryCalendarSystem,
                    hijriOffsetDays = settings.hijriOffset,
                    weekStartDay = settings.weekStartDay,
                    onSelect = { endDate = it },
                    testTag = "trip_end_date"
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(tripTypes) { (k, lbl) ->
                        FilterChip(selected = typeKey == k, onClick = { typeKey = k }, label = { Text(lbl) }, modifier = Modifier.heightIn(min = 48.dp))
                    }
                }
                OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("ملاحظات (اختياري)") }, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val startMs = startDate.atTime(initStart.toLocalTime()).atZone(zone).toInstant().toEpochMilli()
                    val endMs = maxOf(startMs, endDate.atTime(initEnd.toLocalTime()).atZone(zone).toInstant().toEpochMilli())
                    val base = existing ?: TripEntity(title = "", startEpochMillis = startMs, endEpochMillis = endMs)
                    onSave(
                        base.copy(
                            title = title.trim(),
                            tripType = typeKey,
                            origin = origin.trim(),
                            destination = destination.trim(),
                            startEpochMillis = startMs,
                            endEpochMillis = endMs,
                            notes = notes.trim()
                        )
                    )
                },
                enabled = title.isNotBlank(),
                modifier = Modifier.heightIn(min = 48.dp)
            ) { Text("حفظ") }
        },
        dismissButton = { TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("إلغاء") } }
    )
}
