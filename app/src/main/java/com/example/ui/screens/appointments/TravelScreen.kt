package com.example.ui.screens.appointments

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.unit.dp
import com.example.data.local.*
import com.example.domain.format.FormatUtils
import com.example.platform.LocalMediaStorage
import com.example.ui.components.MawaqeetCard
import com.example.ui.components.MawaqeetEmptyState
import com.example.ui.components.NearestEventCard
import com.example.ui.components.SoundPickerField
import com.example.ui.theme.LocalMawaqeetTokens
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
    onUpsertTask: (TaskEntity) -> Unit,
    onAddCustomSound: (CustomSoundEntity) -> Unit = {},
    onRemoveCustomSound: (CustomSoundEntity) -> Unit = {}
) {
    val context = LocalContext.current
    val tokens = LocalMawaqeetTokens.current
    val tz = remember(settings.timeZoneId) { TimeZone.getTimeZone(settings.timeZoneId) }

    var showCreate by remember { mutableStateOf(false) }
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
                }) { Text("متابعة واختيار ملف") }
            },
            dismissButton = { TextButton(onClick = { showStorageWarningDialog = false }) { Text("إلغاء") } }
        )
    }

    val nearest = remember(trips, nowMillis) {
        trips.filter { it.endEpochMillis >= nowMillis }.minByOrNull { it.startEpochMillis }
    }

    if (showCreate) {
        TripEditorDialog(
            existing = null,
            onDismiss = { showCreate = false },
            onSave = { onUpsertTrip(it); showCreate = false }
        )
    }

    if (deletingTrip != null) {
        val tr = deletingTrip!!
        val linkedTasksCount = tasks.count { it.linkedTripId == tr.id && it.trashDeletedAtMillis == null }
        AlertDialog(
            onDismissRequest = { deletingTrip = null },
            title = { Text("حذف الرحلة «${tr.title}»") },
            text = { Text("مرتبطة بـ $linkedTasksCount مهام تجهيز و${attachments.count { it.tripId == tr.id }} مرفقات. اختر:") },
            confirmButton = {
                Button(
                    onClick = { onDeleteTrip(tr, true, true); deletingTrip = null; selectedTripId = null },
                    colors = ButtonDefaults.buttonColors(containerColor = tokens.errorColor)
                ) { Text("حذف الرحلة ومهامها") }
            },
            dismissButton = {
                OutlinedButton(onClick = { onDeleteTrip(tr, false, true); deletingTrip = null; selectedTripId = null }) {
                    Text("حذف الرحلة فقط")
                }
            }
        )
    }

    val selectedTrip = trips.firstOrNull { it.id == selectedTripId }
    if (selectedTrip != null) {
        TripDetailsScreen(
            trip = selectedTrip,
            stops = stops.filter { it.tripId == selectedTrip.id }.sortedBy { it.sortOrder },
            bookings = bookings.filter { it.tripId == selectedTrip.id },
            travelers = travelers.filter { it.tripId == selectedTrip.id },
            attachments = attachments.filter { it.tripId == selectedTrip.id },
            reminders = reminders.filter { it.tripId == selectedTrip.id },
            linkedTasks = tasks.filter { it.linkedTripId == selectedTrip.id && it.trashDeletedAtMillis == null },
            tz = tz,
            use24Hour = settings.use24Hour,
            customSounds = customSounds,
            onAddCustomSound = onAddCustomSound,
            onRemoveCustomSound = onRemoveCustomSound,
            onBack = { selectedTripId = null },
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
            onAddPrepTask = { title ->
                onUpsertTask(TaskEntity(title = title, linkedTripId = selectedTrip.id, dueDateIso = FormatUtils.formatIsoDate(selectedTrip.startEpochMillis, tz.id)))
            },
            onToggleTask = { t -> onUpsertTask(t.copy(isCompleted = !t.isCompleted, status = if (!t.isCompleted) "COMPLETED" else "NOT_STARTED")) }
        )
        return
    }

    Scaffold(
        containerColor = androidx.compose.ui.graphics.Color.Transparent,
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showCreate = true },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.navigationBarsPadding().padding(bottom = 78.dp).testTag("travel_add_fab")
            ) { Icon(Icons.Rounded.Add, contentDescription = "إضافة رحلة") }
        }
    ) { innerPad ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPad).padding(horizontal = tokens.spacing.screenPadding),
            contentPadding = PaddingValues(top = 6.dp, bottom = 104.dp),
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
                            TextButton(onClick = { onRestoreTrip(tr, true) }) { Text("استعادة") }
                            TextButton(onClick = { onDeleteTrip(tr, true, false) }) { Text("حذف نهائي", color = tokens.errorColor) }
                        }
                    }
                }
            }
            if (trips.isEmpty()) {
                item {
                    MawaqeetEmptyState(
                        icon = Icons.Rounded.FlightTakeoff,
                        title = "لا توجد رحلات مسجلة",
                        subtitle = "أضف رحلتك بمحطاتها وحجوزاتها وميزانيتها ومرافقينها ومهام التجهيز المرتبطة بالمهام الرئيسية.",
                        actionLabel = "إضافة رحلة",
                        onAction = { showCreate = true }
                    )
                }
            } else {
                items(trips, key = { it.id }) { trip ->
                    val typeLabel = tripTypes.firstOrNull { it.first == trip.tripType }?.second ?: "رحلة"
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
                                        if (trip.totalBudget > 0) " • الميزانية: ${"%.0f".format(trip.totalBudget)} ${trip.currencyCode}" else "",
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
    }
}

@Composable
private fun TripDetailsScreen(
    trip: TripEntity,
    stops: List<TripStopEntity>,
    bookings: List<TripBookingEntity>,
    travelers: List<TripTravelerEntity>,
    attachments: List<TripAttachmentEntity>,
    reminders: List<TripReminderEntity>,
    linkedTasks: List<TaskEntity>,
    tz: TimeZone,
    use24Hour: Boolean,
    customSounds: List<CustomSoundEntity>,
    onAddCustomSound: (CustomSoundEntity) -> Unit,
    onRemoveCustomSound: (CustomSoundEntity) -> Unit,
    onBack: () -> Unit,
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
    onAddPrepTask: (String) -> Unit,
    onToggleTask: (TaskEntity) -> Unit
) {
    val tokens = LocalMawaqeetTokens.current
    var newStopName by remember { mutableStateOf("") }
    var newBookingRef by remember { mutableStateOf("") }
    var newTravelerName by remember { mutableStateOf("") }
    var newTaskTitle by remember { mutableStateOf("") }
    var editingReminder by remember { mutableStateOf<TripReminderEntity?>(null) }
    var tTickets by remember(trip.id) { mutableStateOf(trip.budgetTickets.takeIf { it > 0 }?.toString().orEmpty()) }
    var tAcc by remember(trip.id) { mutableStateOf(trip.budgetAccommodation.takeIf { it > 0 }?.toString().orEmpty()) }
    var tTrans by remember(trip.id) { mutableStateOf(trip.budgetTransport.takeIf { it > 0 }?.toString().orEmpty()) }
    var tOther by remember(trip.id) { mutableStateOf(trip.budgetOther.takeIf { it > 0 }?.toString().orEmpty()) }

    if (editingReminder != null) {
        val rem = editingReminder!!
        var rMode by remember(rem.id) { mutableStateOf(rem.alertMode) }
        var rSoundKey by remember(rem.id) { mutableStateOf(rem.alertSoundKey) }
        var rSoundUri by remember(rem.id) { mutableStateOf(rem.alertSoundUri) }
        AlertDialog(
            onDismissRequest = { editingReminder = null },
            title = { Text("إعدادات تذكير الرحلة") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${rem.label} (${rem.minutesBefore} د)", style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(
                            selected = rMode == "POPUP",
                            onClick = { rMode = "POPUP" },
                            label = { Text("إشعار منبثق") },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        )
                        FilterChip(
                            selected = rMode == "FULLSCREEN",
                            onClick = { rMode = "FULLSCREEN" },
                            label = { Text("شاشة كاملة") },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        )
                    }
                    SoundPickerField(
                        label = "نغمة تذكير الرحلة",
                        selectedSoundKey = rSoundKey,
                        selectedSoundUri = rSoundUri,
                        isAdhan = false,
                        customSounds = customSounds,
                        onSelect = { k, u -> rSoundKey = k; rSoundUri = u },
                        onAddCustomSound = onAddCustomSound,
                        onRemoveCustomSound = onRemoveCustomSound,
                        testTag = "trip_reminder_sound_picker"
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    onUpsertReminder(rem.copy(alertMode = rMode, alertSoundKey = rSoundKey, alertSoundUri = rSoundUri))
                    editingReminder = null
                }) { Text("حفظ") }
            },
            dismissButton = { TextButton(onClick = { editingReminder = null }) { Text("إلغاء") } }
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = tokens.spacing.screenPadding),
        contentPadding = PaddingValues(top = 6.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.itemGap)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                TextButton(onClick = onBack) { Text("← العودة للرحلات") }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onRequestDeleteTrip) { Icon(Icons.Rounded.DeleteOutline, contentDescription = "حذف الرحلة", tint = tokens.errorColor) }
            }
        }
        item {
            MawaqeetCard(tintColor = tokens.goldContainer) {
                Text(trip.title, style = MaterialTheme.typography.headlineSmall, color = tokens.onGoldContainer)
                Text("${trip.origin} ← ${trip.destination}", style = MaterialTheme.typography.bodyMedium, color = tokens.onGoldContainer)
                Text("الإجمالي التقديري للميزانية: ${"%.2f".format(trip.totalBudget)} ${trip.currencyCode}", style = MaterialTheme.typography.titleSmall, color = tokens.onGoldContainer)
            }
        }
        // Stops (reorderable)
        item {
            MawaqeetCard {
                Text("المحطات والتوقفات (${stops.size})", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(6.dp))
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
                    Button(onClick = {
                        onUpsertStop(TripStopEntity(tripId = trip.id, name = newStopName.trim(), arrivalEpochMillis = trip.startEpochMillis, departureEpochMillis = trip.startEpochMillis + 3_600_000L, sortOrder = stops.size))
                        newStopName = ""
                    }, enabled = newStopName.isNotBlank()) { Text("إضافة") }
                }
            }
        }
        // Bookings
        item {
            MawaqeetCard {
                Text("الحجوزات (${bookings.size})", style = MaterialTheme.typography.titleSmall)
                bookings.forEach { b ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${b.providerName} ${b.referenceCode}", modifier = Modifier.weight(1f))
                        IconButton(onClick = { onDeleteBooking(b) }) { Icon(Icons.Rounded.Close, contentDescription = "حذف") }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(value = newBookingRef, onValueChange = { newBookingRef = it }, label = { Text("مرجع حجز / شركة") }, singleLine = true, modifier = Modifier.weight(1f))
                    Button(onClick = { onUpsertBooking(TripBookingEntity(tripId = trip.id, providerName = newBookingRef.trim())); newBookingRef = "" }, enabled = newBookingRef.isNotBlank()) { Text("إضافة") }
                }
            }
        }
        // Travelers (explicit local-only privacy notice)
        item {
            MawaqeetCard {
                Text("المسافرون (${travelers.size})", style = MaterialTheme.typography.titleSmall)
                Text("ملاحظة خصوصية: أسماء المرافقين محفوظة محلياً فقط على جهازك.", style = MaterialTheme.typography.bodySmall, color = tokens.secondaryText)
                travelers.forEach { tr ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(tr.fullName, modifier = Modifier.weight(1f))
                        IconButton(onClick = { onDeleteTraveler(tr) }) { Icon(Icons.Rounded.Close, contentDescription = "حذف") }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(value = newTravelerName, onValueChange = { newTravelerName = it }, label = { Text("اسم المسافر") }, singleLine = true, modifier = Modifier.weight(1f))
                    Button(onClick = { onUpsertTraveler(TripTravelerEntity(tripId = trip.id, fullName = newTravelerName.trim())); newTravelerName = "" }, enabled = newTravelerName.isNotBlank()) { Text("إضافة") }
                }
            }
        }
        // Preparation Tasks (linked to MAIN Tasks section — NO separate packing list!)
        item {
            MawaqeetCard {
                Text("مهام التجهيز (مرتبطة بقسم المهام الرئيسي)", style = MaterialTheme.typography.titleSmall)
                linkedTasks.forEach { task ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = task.isCompleted, onCheckedChange = { onToggleTask(task) })
                        Text(task.title, modifier = Modifier.weight(1f))
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(value = newTaskTitle, onValueChange = { newTaskTitle = it }, label = { Text("مهمة تجهيز جديدة") }, singleLine = true, modifier = Modifier.weight(1f))
                    Button(onClick = { onAddPrepTask(newTaskTitle.trim()); newTaskTitle = "" }, enabled = newTaskTitle.isNotBlank()) { Text("إضافة") }
                }
            }
        }
        // Optional Budget
        item {
            MawaqeetCard {
                Text("الميزانية الاختيارية", style = MaterialTheme.typography.titleSmall)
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
                        onUpdateTrip(trip.copy(
                            budgetTickets = tTickets.toDoubleOrNull() ?: 0.0,
                            budgetAccommodation = tAcc.toDoubleOrNull() ?: 0.0,
                            budgetTransport = tTrans.toDoubleOrNull() ?: 0.0,
                            budgetOther = tOther.toDoubleOrNull() ?: 0.0
                        ))
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                ) { Text("حفظ الميزانية وحساب الإجمالي") }
            }
        }
        // Local Attachments & Unlimited Reminders
        item {
            MawaqeetCard {
                Row(horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text("المرفقات المحلية (${attachments.size})", style = MaterialTheme.typography.titleSmall)
                    OutlinedButton(onClick = onAttachFile) { Text("+ إرفاق ملف") }
                }
                attachments.forEach { a ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(a.displayName, modifier = Modifier.weight(1f), maxLines = 1)
                        IconButton(onClick = { onDeleteAttachment(a) }) { Icon(Icons.Rounded.DeleteOutline, contentDescription = "حذف المرفق", tint = tokens.errorColor) }
                    }
                }
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                Row(horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text("التذكيرات المستقلة (${reminders.size})", style = MaterialTheme.typography.titleSmall)
                    TextButton(onClick = { onUpsertReminder(TripReminderEntity(tripId = trip.id, minutesBefore = 1440, label = "قبل يوم")) }) { Text("+ تذكير") }
                }
                reminders.forEach { r ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("${r.label} (${r.minutesBefore} د)")
                            Text(
                                if (r.alertMode == "FULLSCREEN") "شاشة كاملة" else "إشعار منبثق",
                                style = MaterialTheme.typography.labelSmall,
                                color = tokens.secondaryText
                            )
                        }
                        IconButton(onClick = { editingReminder = r }) {
                            Icon(Icons.Rounded.MusicNote, contentDescription = "تعديل نغمة ونمط التذكير", tint = tokens.goldText)
                        }
                        IconButton(onClick = { onDeleteReminder(r) }) { Icon(Icons.Rounded.Close, contentDescription = "حذف التذكير") }
                    }
                }
            }
        }
    }
}

@Composable
private fun TripEditorDialog(existing: TripEntity?, onDismiss: () -> Unit, onSave: (TripEntity) -> Unit) {
    var title by remember { mutableStateOf(existing?.title ?: "") }
    var origin by remember { mutableStateOf(existing?.origin ?: "") }
    var destination by remember { mutableStateOf(existing?.destination ?: "") }
    var typeKey by remember { mutableStateOf(existing?.tripType ?: "PLANE") }
    var notes by remember { mutableStateOf(existing?.notes ?: "") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("رحلة جديدة") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("عنوان الرحلة") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = origin, onValueChange = { origin = it }, label = { Text("من") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = destination, onValueChange = { destination = it }, label = { Text("إلى") }, singleLine = true, modifier = Modifier.fillMaxWidth())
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
                    val now = System.currentTimeMillis() + 86_400_000L
                    onSave(TripEntity(title = title.trim(), tripType = typeKey, origin = origin.trim(), destination = destination.trim(), startEpochMillis = now, endEpochMillis = now + 2 * 86_400_000L, notes = notes.trim()))
                },
                enabled = title.isNotBlank()
            ) { Text("حفظ") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } }
    )
}
