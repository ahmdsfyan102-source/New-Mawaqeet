package com.example.floating

import android.content.Context
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.local.*
import com.example.domain.calendar.HijriCalendar
import com.example.domain.format.FormatUtils
import com.example.domain.prayer.PrayerCalculator
import com.example.platform.SakinahSessionAuthority
import com.example.ui.theme.LocalMawaqeetTokens
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun FloatingMiniWindowFrame(
    module: FloatingModuleId,
    enabledModules: List<FloatingModuleId>,
    database: MawaqeetDatabase,
    settings: AppSettingsEntity,
    opacity: Float,
    hapticEnabled: Boolean,
    onSwitchModule: (FloatingModuleId) -> Unit,
    onMinimize: () -> Unit,
    onClose: () -> Unit,
    onOpenFullScreen: (String) -> Unit,
    onDragBy: (Float, Float) -> Unit,
    onDragEnd: () -> Unit,
    onResizeBy: (Float, Float) -> Unit,
    onResizeEnd: () -> Unit,
    onRequestTextInputFocus: (Boolean) -> Unit
) {
    val tokens = LocalMawaqeetTokens.current
    val context = LocalContext.current
    var showModulePicker by remember { mutableStateOf(false) }

    val activeSessions by database.sakinahDao().observeSessions()
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val activeNow = remember(activeSessions) { activeSessions.filter { it.isActive } }
    val restricted = remember(activeNow, module) {
        val isStrict = activeNow.any { it.mode.equals("STRICT", ignoreCase = true) }
        FloatingBallGeometry.shouldRestrictForSakinah(
            isSakinahActive = activeNow.isNotEmpty(),
            isStrictMode = isStrict,
            module = module
        )
    }

    val shape = RoundedCornerShape(tokens.corners.card.coerceIn(16.dp, 24.dp))
    val surfaceColor = MaterialTheme.colorScheme.surface.copy(alpha = opacity.coerceIn(0.6f, 1f))
    val borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)

    Surface(
        modifier = Modifier
            .fillMaxSize()
            .border(1.dp, borderColor, shape),
        shape = shape,
        color = surfaceColor,
        shadowElevation = 10.dp
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Header bar (draggable)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
                        .pointerInput(Unit) {
                            detectDragGestures(
                                onDragEnd = { onDragEnd() },
                                onDragCancel = { onDragEnd() },
                                onDrag = { change, dragAmount ->
                                    change.consume()
                                    onDragBy(dragAmount.x, dragAmount.y)
                                }
                            )
                        }
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = module.icon,
                        contentDescription = null,
                        tint = tokens.goldText,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = module.labelAr,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )

                    Box {
                        IconButton(onClick = { showModulePicker = true }) {
                            Icon(Icons.Rounded.SwapHoriz, contentDescription = "تبديل القسم", modifier = Modifier.size(18.dp))
                        }
                        DropdownMenu(
                            expanded = showModulePicker,
                            onDismissRequest = { showModulePicker = false }
                        ) {
                            enabledModules.forEach { target ->
                                DropdownMenuItem(
                                    text = { Text(target.labelAr) },
                                    leadingIcon = { Icon(target.icon, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                    onClick = {
                                        showModulePicker = false
                                        onSwitchModule(target)
                                    }
                                )
                            }
                        }
                    }
                    IconButton(onClick = { onOpenFullScreen(module.route) }) {
                        Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = "فتح بالشاشة الكاملة", modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = onMinimize) {
                        Icon(Icons.Rounded.Remove, contentDescription = "تصغير", modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = onClose) {
                        Icon(Icons.Rounded.Close, contentDescription = "إغلاق", modifier = Modifier.size(18.dp))
                    }
                }

                HorizontalDivider(color = borderColor.copy(alpha = 0.35f))

                Box(modifier = Modifier.weight(1f).fillMaxWidth().padding(10.dp)) {
                    if (restricted) {
                        MiniRestrictedState(
                            module = module,
                            onOpenSakinah = { onSwitchModule(FloatingModuleId.SAKINAH) }
                        )
                    } else when (module) {
                        FloatingModuleId.TASBEEH -> MiniTasbeehContent(database, hapticEnabled)
                        FloatingModuleId.NOTES -> MiniNotesContent(database, onRequestTextInputFocus, onOpenFullScreen)
                        FloatingModuleId.ADHKAR -> MiniAdhkarContent(database, hapticEnabled)
                        FloatingModuleId.PRAYER -> MiniPrayerContent(database, settings)
                        FloatingModuleId.TASKS -> MiniTasksContent(database, settings, onRequestTextInputFocus)
                        FloatingModuleId.CALENDAR -> MiniCalendarContent(database, settings)
                        FloatingModuleId.APPOINTMENTS -> MiniAppointmentsContent(database, settings)
                        FloatingModuleId.MEDICATION -> MiniMedicationContent(database)
                        FloatingModuleId.FINANCIAL -> MiniFinancialContent(database)
                        FloatingModuleId.TRIPS -> MiniTripsContent(database, settings)
                        FloatingModuleId.SAKINAH -> MiniSakinahContent(context, activeNow, settings)
                        FloatingModuleId.STUDY,
                        FloatingModuleId.OCCASIONS -> MiniFullScreenFallback(module, onOpenFullScreen)
                    }
                }
            }

            // Corner resize handle (bottom-end in RTL/physical corner)
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(28.dp)
                    .pointerInput(Unit) {
                        detectDragGestures(
                            onDragEnd = { onResizeEnd() },
                            onDragCancel = { onResizeEnd() },
                            onDrag = { change, dragAmount ->
                                change.consume()
                                onResizeBy(dragAmount.x, dragAmount.y)
                            }
                        )
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.DragHandle,
                    contentDescription = "تغيير حجم النافذة",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
private fun MiniRestrictedState(module: FloatingModuleId, onOpenSakinah: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(Icons.Rounded.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(34.dp))
        Spacer(Modifier.height(8.dp))
        Text(
            "قسم «${module.labelAr}» مقيّد مؤقتاً أثناء جلسة سكينة النشطة.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(10.dp))
        OutlinedButton(onClick = onOpenSakinah, modifier = Modifier.heightIn(min = 48.dp)) {
            Text("الانتقال إلى سكينة")
        }
    }
}

@Composable
private fun MiniFullScreenFallback(module: FloatingModuleId, onOpenFullScreen: (String) -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(module.icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(36.dp))
        Spacer(Modifier.height(8.dp))
        Text("يمكنك استعراض ${module.labelAr} بكامل التفاصيل داخل التطبيق.", style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(12.dp))
        Button(onClick = { onOpenFullScreen(module.route) }, modifier = Modifier.heightIn(min = 48.dp)) {
            Text("فتح ${module.labelAr}")
        }
    }
}

@Composable
private fun MiniTasbeehContent(database: MawaqeetDatabase, hapticEnabled: Boolean) {
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    val tokens = LocalMawaqeetTokens.current
    val list by database.tasbeehDao().observeAll().collectAsStateWithLifecycle(initialValue = emptyList())
    var selectedId by remember { mutableStateOf<Long?>(null) }
    var realisticMode by remember { mutableStateOf(false) }

    val current = list.firstOrNull { it.id == selectedId } ?: list.firstOrNull()

    if (current == null) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("لا توجد مسبحات مسجلة بعد.", style = MaterialTheme.typography.bodySmall)
        }
        return
    }

    val progress = if (current.targetCount > 0) (current.currentCount.toFloat() / current.targetCount).coerceIn(0f, 1f) else 0f

    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            items(list, key = { it.id }) { item ->
                FilterChip(
                    selected = item.id == current.id,
                    onClick = { selectedId = item.id },
                    label = { Text(item.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    modifier = Modifier.heightIn(min = 48.dp)
                )
            }
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
            Text(current.dhikrText, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 2)
            Spacer(Modifier.height(6.dp))
            Box(
                modifier = Modifier
                    .size(116.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f))
                    .clickable {
                        if (hapticEnabled && current.hapticEnabled) {
                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        }
                        scope.launch {
                            val next = current.currentCount + 1
                            if (current.targetCount > 0 && next >= current.targetCount) {
                                database.tasbeehDao().update(
                                    current.copy(currentCount = 0, completedRounds = current.completedRounds + 1)
                                )
                            } else {
                                database.tasbeehDao().update(current.copy(currentCount = next))
                            }
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                if (realisticMode) {
                    Image(
                        painter = painterResource(id = R.drawable.img_tasbeeh_realistic_bead),
                        contentDescription = "خرزة تسبيح",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize().clip(CircleShape)
                    )
                    Surface(
                        color = Color.Black.copy(alpha = 0.52f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(
                            "${current.currentCount}",
                            color = Color.White,
                            fontSize = 24.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp)
                        )
                    }
                } else {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("${current.currentCount}", fontSize = 30.sp, fontWeight = FontWeight.Bold, color = tokens.goldText)
                        if (current.targetCount > 0) {
                            Text("/ ${current.targetCount}", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth(0.85f).height(5.dp).clip(RoundedCornerShape(4.dp)))
            Text("الدورات المكتملة: ${current.completedRounds}", style = MaterialTheme.typography.labelSmall)
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(
                onClick = { realisticMode = !realisticMode },
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(if (realisticMode) "الوضع الكلاسيكي" else "السبحة الواقعية")
            }
            TextButton(
                onClick = {
                    scope.launch { database.tasbeehDao().update(current.copy(currentCount = 0)) }
                },
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("تصفير")
            }
        }
    }
}

@Composable
private fun MiniNotesContent(
    database: MawaqeetDatabase,
    onRequestTextInputFocus: (Boolean) -> Unit,
    onOpenFullScreen: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    val allNotes by database.calendarDao().observeNotes().collectAsStateWithLifecycle(initialValue = emptyList())
    val visibleNotes = remember(allNotes) {
        allNotes.filter { it.trashDeletedAtMillis == null && !it.isArchived }.take(25)
    }
    var quickText by remember { mutableStateOf("") }

    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(
                value = quickText,
                onValueChange = { quickText = it },
                placeholder = { Text("ملاحظة سريعة...", maxLines = 1) },
                singleLine = true,
                modifier = Modifier
                    .weight(1f)
                    .onFocusChanged { onRequestTextInputFocus(it.isFocused) }
            )
            IconButton(
                enabled = quickText.isNotBlank(),
                onClick = {
                    val text = quickText.trim()
                    quickText = ""
                    onRequestTextInputFocus(false)
                    scope.launch {
                        database.calendarDao().upsertNote(
                            NoteEntity(title = text.take(40), content = text, noteType = "TEXT")
                        )
                    }
                }
            ) {
                Icon(Icons.Rounded.AddCircle, contentDescription = "حفظ ملاحظة")
            }
        }

        if (visibleNotes.isEmpty()) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text("لا توجد ملاحظات بعد.", style = MaterialTheme.typography.bodySmall)
            }
        } else {
            LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(visibleNotes, key = { it.id }) { note ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenFullScreen("notes") }
                    ) {
                        Column(modifier = Modifier.padding(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (note.isLocked) {
                                    Icon(Icons.Rounded.Lock, contentDescription = "ملاحظة مقفلة", modifier = Modifier.size(14.dp))
                                    Spacer(Modifier.width(4.dp))
                                }
                                Text(
                                    text = if (note.isLocked && note.lockVisibilityMode == "ANONYMOUS") "ملاحظة محمية"
                                    else note.title.ifBlank { "بدون عنوان" },
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (!note.isLocked && note.content.isNotBlank()) {
                                Text(
                                    text = note.content,
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MiniAdhkarContent(database: MawaqeetDatabase, hapticEnabled: Boolean) {
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    val list by database.dhikrDao().observeAll().collectAsStateWithLifecycle(initialValue = emptyList())
    val enabledList = remember(list) { list.filter { it.isEnabled }.take(40) }
    var category by remember { mutableStateOf("MORNING") }
    val cats = listOf("MORNING" to "الصباح", "EVENING" to "المساء", "SLEEP" to "النوم", "AFTER_PRAYER" to "بعد الصلاة")
    val filtered = remember(enabledList, category) {
        enabledList.filter { it.categoryKey.equals(category, true) }.ifEmpty { enabledList }
    }

    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(cats) { (k, label) ->
                FilterChip(
                    selected = category == k,
                    onClick = { category = k },
                    label = { Text(label) },
                    modifier = Modifier.heightIn(min = 48.dp)
                )
            }
        }
        LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(filtered, key = { it.id }) { item ->
                val done = item.remainingCount <= 0
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (done) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                    else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            if (hapticEnabled) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            scope.launch {
                                val next = if (done) item.targetCount else (item.remainingCount - 1).coerceAtLeast(0)
                                database.dhikrDao().updateRemaining(item.id, next)
                            }
                        }
                ) {
                    Column(modifier = Modifier.padding(8.dp)) {
                        Text(item.text, style = MaterialTheme.typography.bodySmall, maxLines = 4, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.height(4.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(if (done) "مكتمل" else "اضغط للعد", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                            Text("${item.remainingCount} / ${item.targetCount}", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MiniPrayerContent(database: MawaqeetDatabase, settings: AppSettingsEntity) {
    val configs by database.settingsDao().observePrayerConfigs().collectAsStateWithLifecycle(initialValue = emptyList())
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            nowMs = System.currentTimeMillis()
            delay(1_000L)
        }
    }
    val schedule = remember(nowMs / 30_000L, settings.latitude, settings.longitude, settings.timeZoneId, settings.calculationMethod, settings.madhhab, configs) {
        PrayerCalculator.calculateDay(
            nowMillis = nowMs,
            latitude = settings.latitude,
            longitude = settings.longitude,
            timeZoneId = settings.timeZoneId,
            methodId = settings.calculationMethod,
            madhhabId = settings.madhhab,
            highLatitudeRuleId = settings.highLatitudeRule,
            configs = configs
        )
    }
    val remainingMs = (schedule.nextPrayer.adjustedEpochMillis - nowMs).coerceAtLeast(0L)
    val tokens = LocalMawaqeetTokens.current

    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("الصلاة القادمة: ${schedule.nextPrayer.key.labelAr}", style = MaterialTheme.typography.labelMedium)
                Text(
                    FormatUtils.formatDetailedCountdown(remainingMs),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = tokens.goldText
                )
            }
        }
        LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            items(schedule.prayers, key = { it.key.name }) { p ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (p.isNext) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f) else Color.Transparent)
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(p.key.labelAr, fontWeight = if (p.isNext) FontWeight.Bold else FontWeight.Normal, style = MaterialTheme.typography.bodySmall)
                    Text(FormatUtils.formatTime(p.adjustedEpochMillis, settings.timeZoneId, settings.use24Hour), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun MiniTasksContent(
    database: MawaqeetDatabase,
    settings: AppSettingsEntity,
    onRequestTextInputFocus: (Boolean) -> Unit
) {
    val scope = rememberCoroutineScope()
    val allTasks by database.calendarDao().observeTasks().collectAsStateWithLifecycle(initialValue = emptyList())
    val visible = remember(allTasks) {
        allTasks.filter { it.trashDeletedAtMillis == null }.sortedBy { it.isCompleted }.take(30)
    }
    var quickTitle by remember { mutableStateOf("") }

    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(
                value = quickTitle,
                onValueChange = { quickTitle = it },
                placeholder = { Text("مهمة جديدة...", maxLines = 1) },
                singleLine = true,
                modifier = Modifier
                    .weight(1f)
                    .onFocusChanged { onRequestTextInputFocus(it.isFocused) }
            )
            IconButton(
                enabled = quickTitle.isNotBlank(),
                onClick = {
                    val t = quickTitle.trim()
                    quickTitle = ""
                    onRequestTextInputFocus(false)
                    val todayIso = LocalDate.now(ZoneId.of(settings.timeZoneId)).toString()
                    scope.launch {
                        database.calendarDao().upsertTask(TaskEntity(title = t, dueDateIso = todayIso))
                    }
                }
            ) {
                Icon(Icons.Rounded.AddTask, contentDescription = "إضافة مهمة")
            }
        }
        LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            items(visible, key = { it.id }) { task ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            scope.launch {
                                val nextDone = !task.isCompleted
                                database.calendarDao().updateTask(
                                    task.copy(
                                        isCompleted = nextDone,
                                        status = if (nextDone) "COMPLETED" else "NOT_STARTED",
                                        completedAtMillis = if (nextDone) System.currentTimeMillis() else null
                                    )
                                )
                            }
                        }
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = task.isCompleted,
                        onCheckedChange = { done ->
                            scope.launch {
                                database.calendarDao().updateTask(
                                    task.copy(
                                        isCompleted = done,
                                        status = if (done) "COMPLETED" else "NOT_STARTED",
                                        completedAtMillis = if (done) System.currentTimeMillis() else null
                                    )
                                )
                            }
                        }
                    )
                    Text(
                        text = task.title,
                        style = MaterialTheme.typography.bodySmall,
                        textDecoration = if (task.isCompleted) TextDecoration.LineThrough else TextDecoration.None,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun MiniCalendarContent(database: MawaqeetDatabase, settings: AppSettingsEntity) {
    val events by database.calendarDao().observeAllEvents().collectAsStateWithLifecycle(initialValue = emptyList())
    val tz = remember(settings.timeZoneId) { ZoneId.of(settings.timeZoneId) }
    val today = remember(tz) { LocalDate.now(tz) }
    val hijri = remember(today, settings.hijriOffset) { HijriCalendar.localDateToHijri(today, settings.hijriOffset) }
    val nowMs = System.currentTimeMillis()
    val upcoming = remember(events, nowMs) {
        events.filter { it.endEpochMillis >= nowMs }.sortedBy { it.startEpochMillis }.take(15)
    }
    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f), modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(8.dp)) {
                Text("${hijri.day} ${hijri.monthNameAr} ${hijri.year} هـ", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
                Text(today.toString(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            items(upcoming, key = { it.id }) { ev ->
                Surface(shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(8.dp)) {
                        Text(ev.title, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "${FormatUtils.formatDateShortAr(ev.startEpochMillis, settings.timeZoneId)} • ${FormatUtils.formatTime(ev.startEpochMillis, settings.timeZoneId, settings.use24Hour)}",
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MiniAppointmentsContent(database: MawaqeetDatabase, settings: AppSettingsEntity) {
    val appts by database.calendarDao().observeAppointments().collectAsStateWithLifecycle(initialValue = emptyList())
    val nowMs = System.currentTimeMillis()
    val upcoming = remember(appts, nowMs) {
        appts.filter { it.endEpochMillis >= nowMs }.sortedBy { it.startEpochMillis }.take(15)
    }
    if (upcoming.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("لا توجد مواعيد قادمة.", style = MaterialTheme.typography.bodySmall)
        }
        return
    }
    LazyColumn(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        items(upcoming, key = { it.id }) { ev ->
            Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(8.dp)) {
                    Text(ev.title, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold)
                    Text(
                        "${FormatUtils.formatDateShortAr(ev.startEpochMillis, settings.timeZoneId)} • ${FormatUtils.formatTime(ev.startEpochMillis, settings.timeZoneId, settings.use24Hour)}",
                        style = MaterialTheme.typography.labelSmall
                    )
                    Text(FormatUtils.formatCountdown(ev.startEpochMillis - nowMs), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}

@Composable
private fun MiniMedicationContent(database: MawaqeetDatabase) {
    val meds by database.lifeModulesDao().observeMedications().collectAsStateWithLifecycle(initialValue = emptyList())
    if (meds.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("لا توجد أدوية مسجلة.", style = MaterialTheme.typography.bodySmall)
        }
        return
    }
    LazyColumn(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        items(meds, key = { it.id }) { med ->
            Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(8.dp)) {
                    Text("${med.name} — ${med.doseText}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold)
                    if (med.exactTimesCsv.isNotBlank()) {
                        Text("الأوقات: ${med.exactTimesCsv}", style = MaterialTheme.typography.labelSmall)
                    }
                    if (med.instructions.isNotBlank()) {
                        Text(med.instructions, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                    }
                }
            }
        }
    }
}

@Composable
private fun MiniFinancialContent(database: MawaqeetDatabase) {
    val obs by database.lifeModulesDao().observeObligations().collectAsStateWithLifecycle(initialValue = emptyList())
    val owedByMe = remember(obs) { obs.filter { it.direction == "OWED_BY_ME" }.sumOf { (it.totalAmount - it.paidAmount).coerceAtLeast(0.0) } }
    val owedToMe = remember(obs) { obs.filter { it.direction == "OWED_TO_ME" }.sumOf { (it.totalAmount - it.paidAmount).coerceAtLeast(0.0) } }

    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f), modifier = Modifier.weight(1f)) {
                Column(modifier = Modifier.padding(8.dp)) {
                    Text("عليّ", style = MaterialTheme.typography.labelSmall)
                    Text("%.2f".format(owedByMe), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall)
                }
            }
            Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f), modifier = Modifier.weight(1f)) {
                Column(modifier = Modifier.padding(8.dp)) {
                    Text("لي", style = MaterialTheme.typography.labelSmall)
                    Text("%.2f".format(owedToMe), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            items(obs.take(15), key = { it.id }) { item ->
                val rem = (item.totalAmount - item.paidAmount).coerceAtLeast(0.0)
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(item.title, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Text("%.2f %s".format(rem, item.currencyCode), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun MiniTripsContent(database: MawaqeetDatabase, settings: AppSettingsEntity) {
    val trips by database.travelDao().observeTrips().collectAsStateWithLifecycle(initialValue = emptyList())
    val visible = remember(trips) { trips.filter { it.trashDeletedAtMillis == null }.sortedBy { it.startEpochMillis }.take(15) }
    if (visible.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("لا توجد رحلات قادمة.", style = MaterialTheme.typography.bodySmall)
        }
        return
    }
    LazyColumn(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        items(visible, key = { it.id }) { trip ->
            Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(8.dp)) {
                    Text(trip.title, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold)
                    if (trip.origin.isNotBlank() || trip.destination.isNotBlank()) {
                        Text("${trip.origin} ← ${trip.destination}", style = MaterialTheme.typography.labelSmall)
                    }
                    Text(FormatUtils.formatDateShortAr(trip.startEpochMillis, settings.timeZoneId), style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

@Composable
private fun MiniSakinahContent(
    context: Context,
    activeSessions: List<SakinahActiveSessionEntity>,
    settings: AppSettingsEntity
) {
    val scope = rememberCoroutineScope()
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(activeSessions.size) {
        while (activeSessions.isNotEmpty()) {
            nowMs = System.currentTimeMillis()
            delay(1_000L)
        }
    }
    val session = activeSessions.firstOrNull()
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        if (session != null) {
            val rem = ((session.endEpochMillis ?: nowMs) - nowMs).coerceAtLeast(0L)
            Icon(Icons.Rounded.Spa, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(32.dp))
            Spacer(Modifier.height(6.dp))
            Text("جلسة سكينة نشطة", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text(
                if (session.endEpochMillis != null) FormatUtils.formatDetailedCountdown(rem) else "مفتوحة",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )
            if (!session.mode.equals("STRICT", ignoreCase = true)) {
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = { scope.launch { SakinahSessionAuthority.stopSession(context, session.id, "FLOATING_BALL") } },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text("إنهاء الجلسة") }
            }
        } else {
            Text("بدء جلسة تركيز سريعة", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(15, 30, 60).forEach { mins ->
                    Button(
                        onClick = {
                            val start = System.currentTimeMillis()
                            scope.launch {
                                SakinahSessionAuthority.startSession(
                                    context = context,
                                    session = SakinahActiveSessionEntity(
                                        title = settings.sakinahLockName.ifBlank { "جلسة سكينة" },
                                        sourceType = "IMMEDIATE",
                                        mode = "NORMAL",
                                        startEpochMillis = start,
                                        endEpochMillis = start + mins * 60_000L,
                                        isActive = true
                                    )
                                )
                            }
                        },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) { Text("$mins د") }
                }
            }
        }
    }
}
