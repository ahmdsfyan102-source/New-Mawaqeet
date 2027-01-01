package com.example.ui.screens.tasbeeh

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.AppSettingsEntity
import com.example.data.local.TasbeehEntity
import com.example.platform.AudioPreviewPlayer
import com.example.platform.HapticsHelper
import com.example.ui.components.MawaqeetCard
import com.example.ui.components.MawaqeetEmptyState
import com.example.ui.components.mawaqeetBottomClearance
import com.example.ui.theme.*
import kotlinx.coroutines.launch
import kotlin.math.abs

@Composable
fun TasbeehScreen(
    settings: AppSettingsEntity,
    tasbeehList: List<TasbeehEntity>,
    onUpdateSettings: ((AppSettingsEntity) -> AppSettingsEntity) -> Unit,
    onUpsert: (TasbeehEntity) -> Unit,
    onDelete: (TasbeehEntity) -> Unit,
    onCountDelta: (Long, Int) -> Unit,
    onResetRound: (Long) -> Unit,
    onResetAll: (Long) -> Unit,
    onApplyGroup: (List<Long>, Boolean, Boolean, Int) -> Unit
) {
    val context = LocalContext.current
    val tokens = LocalMawaqeetTokens.current
    val audioPlayer = remember(context) { AudioPreviewPlayer(context) }
    var showListMode by remember { mutableStateOf(false) }
    var showStyleSheet by remember { mutableStateOf(false) }
    var showAddEdit by remember { mutableStateOf<TasbeehEntity?>(null) }
    var isCreating by remember { mutableStateOf(false) }
    var deleteConfirm by remember { mutableStateOf<TasbeehEntity?>(null) }
    var resetRoundConfirm by remember { mutableStateOf<TasbeehEntity?>(null) }
    var resetAllConfirm by remember { mutableStateOf<TasbeehEntity?>(null) }
    var selectedForGroup by remember { mutableStateOf(setOf<Long>()) }
    var showGroupDialog by remember { mutableStateOf(false) }

    DisposableEffect(Unit) { onDispose { audioPlayer.stop() } }

    if (isCreating || showAddEdit != null) {
        TasbeehEditorDialog(
            existing = showAddEdit,
            isDark = tokens.isDark,
            onDismiss = { isCreating = false; showAddEdit = null },
            onSave = {
                onUpsert(it)
                isCreating = false
                showAddEdit = null
            }
        )
    }

    if (deleteConfirm != null) {
        AlertDialog(
            onDismissRequest = { deleteConfirm = null },
            title = { Text("تأكيد الحذف") },
            text = { Text("هل تريد حذف التسبيح «${deleteConfirm!!.name}» نهائياً؟") },
            confirmButton = {
                Button(
                    onClick = { onDelete(deleteConfirm!!); deleteConfirm = null },
                    colors = ButtonDefaults.buttonColors(containerColor = tokens.errorColor)
                ) { Text("حذف") }
            },
            dismissButton = { TextButton(onClick = { deleteConfirm = null }) { Text("إلغاء") } }
        )
    }

    if (resetRoundConfirm != null) {
        AlertDialog(
            onDismissRequest = { resetRoundConfirm = null },
            title = { Text("تصفير الجولة الحالية") },
            text = { Text("سيتم تصفير العد الحالي فقط مع الاحتفاظ بالجولات المكتملة.") },
            confirmButton = {
                Button(onClick = { onResetRound(resetRoundConfirm!!.id); resetRoundConfirm = null }) { Text("تصفير") }
            },
            dismissButton = { TextButton(onClick = { resetRoundConfirm = null }) { Text("إلغاء") } }
        )
    }

    if (resetAllConfirm != null) {
        AlertDialog(
            onDismissRequest = { resetAllConfirm = null },
            title = { Text("تصفير جميع العدادات والجولات") },
            text = { Text("هل أنت متأكد من تصفير العدد الحالي وإجمالي الجولات المكتملة؟") },
            confirmButton = {
                Button(
                    onClick = { onResetAll(resetAllConfirm!!.id); resetAllConfirm = null },
                    colors = ButtonDefaults.buttonColors(containerColor = tokens.errorColor)
                ) { Text("تصفير الكل") }
            },
            dismissButton = { TextButton(onClick = { resetAllConfirm = null }) { Text("إلغاء") } }
        )
    }

    if (showStyleSheet) {
        AlertDialog(
            onDismissRequest = { showStyleSheet = false },
            title = { Text("واجهة عرض التسبيح") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        "CIRCULAR" to "زر دائري كبير",
                        "AREA" to "مساحة نقر واسعة",
                        "BEADS" to "خرزات إلكترونية تفاعلية",
                        "REALISTIC_BEAD" to "الخرز الواقعي"
                    ).forEach { (key, lbl) ->
                        val active = settings.tasbeehDisplayStyle == key
                        MawaqeetCard(
                            onClick = { onUpdateSettings { it.copy(tasbeehDisplayStyle = key) } },
                            borderColor = if (active) tokens.gold else null,
                            contentPadding = 12.dp
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(selected = active, onClick = null)
                                Spacer(Modifier.width(8.dp))
                                Text(lbl, style = MaterialTheme.typography.titleSmall)
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showStyleSheet = false }) { Text("تم") } }
        )
    }

    if (showGroupDialog) {
        var grpSound by remember { mutableStateOf(false) }
        var grpHaptic by remember { mutableStateOf(true) }
        var grpTarget by remember { mutableStateOf("33") }
        AlertDialog(
            onDismissRequest = { showGroupDialog = false },
            title = { Text("تطبيق إعدادات على المحدد (${selectedForGroup.size})") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("الصوت")
                        Switch(checked = grpSound, onCheckedChange = { grpSound = it })
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("الاهتزاز")
                        Switch(checked = grpHaptic, onCheckedChange = { grpHaptic = it })
                    }
                    OutlinedTextField(
                        value = grpTarget,
                        onValueChange = { grpTarget = it.filter { c -> c.isDigit() }.take(4) },
                        label = { Text("الهدف لكل جولة (0 = مفتوح)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    onApplyGroup(selectedForGroup.toList(), grpSound, grpHaptic, grpTarget.toIntOrNull() ?: 33)
                    selectedForGroup = emptySet()
                    showGroupDialog = false
                }) { Text("تطبيق") }
            },
            dismissButton = { TextButton(onClick = { showGroupDialog = false }) { Text("إلغاء") } }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = tokens.spacing.screenPadding)
    ) {
        // Section-local toolbar (Style selector stays strictly inside Tasbeeh, NOT General Settings)
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilterChip(
                selected = !showListMode,
                onClick = { showListMode = false },
                label = { Text("العداد") },
                modifier = Modifier.heightIn(min = 48.dp)
            )
            FilterChip(
                selected = showListMode,
                onClick = { showListMode = true },
                label = { Text("القائمة (${tasbeehList.size})") },
                modifier = Modifier.heightIn(min = 48.dp)
            )
            Spacer(Modifier.weight(1f))
            IconButton(onClick = { showStyleSheet = true }, modifier = Modifier.testTag("tasbeeh_style_btn")) {
                Icon(Icons.Rounded.Tune, contentDescription = "واجهة التسبيح")
            }
            IconButton(onClick = { isCreating = true }, modifier = Modifier.testTag("tasbeeh_add_btn")) {
                Icon(Icons.Rounded.AddCircleOutline, contentDescription = "إضافة تسبيح")
            }
        }

        if (tasbeehList.isEmpty()) {
            MawaqeetEmptyState(
                icon = Icons.Rounded.TripOrigin,
                title = "لا توجد مسابح بعد",
                subtitle = "أنشئ تسبيحك المستقل باسمه وذكره ولونه وهدفه. كل تسبيح يُحفظ محلياً في جهازك.",
                actionLabel = "إنشاء تسبيح جديد",
                onAction = { isCreating = true }
            )
            return@Column
        }

        if (showListMode) {
            if (selectedForGroup.isNotEmpty()) {
                Button(
                    onClick = { showGroupDialog = true },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(bottom = 8.dp)
                ) {
                    Text("تعديل جماعي للمحدد (${selectedForGroup.size})")
                }
            }
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(bottom = mawaqeetBottomClearance(extra = 12.dp)),
                verticalArrangement = Arrangement.spacedBy(tokens.spacing.itemGap)
            ) {
                items(tasbeehList, key = { it.id }) { item ->
                    val col = tasbeehColorByKey(item.colorKey).resolve(tokens.isDark)
                    val isSelected = item.id in selectedForGroup
                    MawaqeetCard(
                        onClick = {
                            selectedForGroup = if (isSelected) selectedForGroup - item.id else selectedForGroup + item.id
                        },
                        borderColor = if (isSelected) col else col.copy(alpha = 0.45f)
                    ) {
                        // Top bar with Edit pencil and Delete trash icons
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(modifier = Modifier.size(14.dp).clip(CircleShape).background(col))
                                Spacer(Modifier.width(8.dp))
                                Text(item.name, style = MaterialTheme.typography.titleMedium)
                            }
                            Row {
                                IconButton(onClick = { showAddEdit = item }) {
                                    Icon(Icons.Rounded.Edit, contentDescription = "تعديل التسبيح")
                                }
                                IconButton(onClick = { deleteConfirm = item }) {
                                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "حذف التسبيح", tint = tokens.errorColor)
                                }
                            }
                        }
                        Text(item.dhikrText, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(8.dp))
                        val cardBg = if (tokens.isDark) NightCard else WarmIvoryCard
                        val accentText = tasbeehColorByKey(item.colorKey).readableText(tokens.isDark, cardBg)
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("العد الحالي: ${item.currentCount}", style = MaterialTheme.typography.labelLarge)
                            Text("الجولات المكتملة: ${item.completedRounds}", style = MaterialTheme.typography.labelLarge, color = accentText)
                        }
                    }
                }
            }
        } else {
            val pagerState = rememberPagerState(pageCount = { tasbeehList.size })
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.weight(1f).fillMaxWidth()
            ) { page ->
                val item = tasbeehList[page]
                val tasbeehPalette = tasbeehColorByKey(item.colorKey)
                val accent = tasbeehPalette.resolve(tokens.isDark)
                val cardBg = if (tokens.isDark) NightCard else WarmIvoryCard
                val accentText = tasbeehPalette.readableText(tokens.isDark, cardBg)
                val onAccent = ContrastUtils.onColor(accent)

                Column(
                    modifier = Modifier.fillMaxSize().padding(bottom = com.example.ui.components.mawaqeetBottomClearance(extra = 8.dp)),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    MawaqeetCard(
                        modifier = Modifier.fillMaxWidth(),
                        borderColor = accent.copy(alpha = 0.45f)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.name, style = MaterialTheme.typography.titleMedium)
                                Text(item.dhikrText, style = MaterialTheme.typography.bodyLarge, color = accentText)
                            }
                            IconButton(onClick = { showAddEdit = item }) {
                                Icon(Icons.Rounded.Settings, contentDescription = "إعدادات هذا التسبيح")
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("الهدف: ${if (item.targetCount > 0) item.targetCount else "مفتوح"}", style = MaterialTheme.typography.labelLarge)
                            Text("الجولات المكتملة: ${item.completedRounds}", style = MaterialTheme.typography.labelLarge, color = accentText, fontWeight = FontWeight.Bold)
                        }
                    }

                    // 3 Selectable Display Interfaces
                    when (settings.tasbeehDisplayStyle) {
                        "AREA" -> {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .padding(vertical = 12.dp)
                                    .clip(RoundedCornerShape(tokens.corners.hero))
                                    .background(accent.copy(alpha = 0.14f))
                                    .border(1.5.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(tokens.corners.hero))
                                    .clickable {
                                        HapticsHelper.lightTap(context, item.hapticEnabled && tokens.hapticsEnabled)
                                        audioPlayer.playSoftClick(item.soundEnabled && tokens.soundsEnabled)
                                        onCountDelta(item.id, +1)
                                    }
                                    .testTag("tasbeeh_area_btn"),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = item.currentCount.toString(),
                                    style = MaterialTheme.typography.displayLarge,
                                    color = accentText
                                )
                            }
                        }
                        "BEADS" -> {
                            Column(
                                modifier = Modifier.weight(1f).fillMaxWidth(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                Text(item.currentCount.toString(), style = MaterialTheme.typography.displayLarge, color = accentText)
                                Spacer(Modifier.height(14.dp))
                                val swipeTracker = remember(item.id) { BeadsSwipeTracker(thresholdPx = 42f) }
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(92.dp)
                                        .clip(RoundedCornerShape(46.dp))
                                        .background(accent.copy(alpha = 0.14f))
                                        .border(1.dp, accent.copy(alpha = 0.40f), RoundedCornerShape(46.dp))
                                        .pointerInput(item.id) {
                                            detectHorizontalDragGestures(
                                                onDragStart = { swipeTracker.onStart() },
                                                onDragEnd = { swipeTracker.onEnd() },
                                                onDragCancel = { swipeTracker.onEnd() },
                                                onHorizontalDrag = { change, dragAmount ->
                                                    change.consume()
                                                    val delta = swipeTracker.onDrag(dragAmount)
                                                    if (delta != 0) {
                                                        HapticsHelper.lightTap(context, item.hapticEnabled && tokens.hapticsEnabled)
                                                        if (delta > 0) audioPlayer.playSoftClick(item.soundEnabled && tokens.soundsEnabled)
                                                        onCountDelta(item.id, delta)
                                                    }
                                                }
                                            )
                                        }
                                        .testTag("tasbeeh_beads_track"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        for (b in 0 until 7) {
                                            val active = b == (item.currentCount % 7)
                                            Box(
                                                modifier = Modifier
                                                    .size(if (active) 38.dp else 26.dp)
                                                    .clip(CircleShape)
                                                    .background(if (active) accent else accent.copy(alpha = 0.42f))
                                            )
                                        }
                                    }
                                }
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    "اسحب الخرزات للأمام للزيادة وللخلف للنقصان",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        "REALISTIC_BEAD" -> {
                            RealisticBeadTasbeehView(
                                item = item,
                                accent = accent,
                                accentText = accentText,
                                onCountDelta = { delta ->
                                    HapticsHelper.lightTap(context, item.hapticEnabled && tokens.hapticsEnabled)
                                    if (delta > 0) audioPlayer.playSoftClick(item.soundEnabled && tokens.soundsEnabled)
                                    onCountDelta(item.id, delta)
                                },
                                modifier = Modifier.weight(1f).fillMaxWidth()
                            )
                        }
                        else -> {
                            Box(
                                modifier = Modifier
                                    .size(210.dp)
                                    .clip(CircleShape)
                                    .background(accent)
                                    .border(6.dp, accent.copy(alpha = 0.30f), CircleShape)
                                    .clickable {
                                        HapticsHelper.lightTap(context, item.hapticEnabled && tokens.hapticsEnabled)
                                        audioPlayer.playSoftClick(item.soundEnabled && tokens.soundsEnabled)
                                        onCountDelta(item.id, +1)
                                    }
                                    .testTag("tasbeeh_circle_btn"),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(
                                        text = item.currentCount.toString(),
                                        style = MaterialTheme.typography.displayLarge,
                                        color = onAccent
                                    )
                                    if (item.targetCount > 0) {
                                        Text(
                                            text = "/ ${item.targetCount}",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = onAccent.copy(alpha = 0.88f)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Reset controls (require confirmation; NO Undo button per spec)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = { resetRoundConfirm = item },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        ) { Text("تصفير الجولة") }
                        OutlinedButton(
                            onClick = { resetAllConfirm = item },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        ) { Text("تصفير الكل") }
                    }

                    // Pager indicators
                    if (tasbeehList.size > 1) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            repeat(tasbeehList.size) { idx ->
                                Box(
                                    modifier = Modifier
                                        .size(if (idx == pagerState.currentPage) 10.dp else 7.dp)
                                        .clip(CircleShape)
                                        .background(if (idx == pagerState.currentPage) accent else MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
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
private fun TasbeehEditorDialog(
    existing: TasbeehEntity?,
    isDark: Boolean,
    onDismiss: () -> Unit,
    onSave: (TasbeehEntity) -> Unit
) {
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var dhikr by remember { mutableStateOf(existing?.dhikrText ?: "") }
    var targetText by remember { mutableStateOf((existing?.targetCount ?: 33).toString()) }
    var colorKey by remember { mutableStateOf(existing?.colorKey ?: "IDENTITY") }
    var soundEnabled by remember { mutableStateOf(existing?.soundEnabled ?: false) }
    var hapticEnabled by remember { mutableStateOf(existing?.hapticEnabled ?: true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "تسبيح جديد" else "إعدادات التسبيح") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("الاسم") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = dhikr, onValueChange = { dhikr = it }, label = { Text("الذكر") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(
                    value = targetText,
                    onValueChange = { targetText = it.filter { c -> c.isDigit() }.take(5) },
                    label = { Text("الهدف لكل جولة (0 = مفتوح)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("اللون المعتمد (يتبدل نهاراً وليلاً)", style = MaterialTheme.typography.labelMedium)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(ApprovedTasbeehColors) { c ->
                        val col = c.resolve(isDark)
                        val sel = colorKey == c.key
                        Box(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(col)
                                .border(if (sel) 3.dp else 1.dp, if (sel) MaterialTheme.colorScheme.onSurface else Color.Transparent, CircleShape)
                                .clickable { colorKey = c.key },
                            contentAlignment = Alignment.Center
                        ) {
                            if (sel) Icon(Icons.Rounded.Check, contentDescription = c.labelAr, tint = ContrastUtils.onColor(col), modifier = Modifier.size(18.dp))
                        }
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("صوت خفيف عند العد")
                    Switch(checked = soundEnabled, onCheckedChange = { soundEnabled = it })
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("اهتزاز خفيف عند العد")
                    Switch(checked = hapticEnabled, onCheckedChange = { hapticEnabled = it })
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val t = targetText.toIntOrNull() ?: 33
                    onSave(
                        existing?.copy(
                            name = name.trim(),
                            dhikrText = dhikr.trim(),
                            targetCount = t,
                            colorKey = colorKey,
                            soundEnabled = soundEnabled,
                            hapticEnabled = hapticEnabled
                        ) ?: TasbeehEntity(
                            name = name.trim(),
                            dhikrText = dhikr.trim(),
                            targetCount = t,
                            colorKey = colorKey,
                            soundEnabled = soundEnabled,
                            hapticEnabled = hapticEnabled
                        )
                    )
                },
                enabled = name.isNotBlank() && dhikr.isNotBlank()
            ) { Text("حفظ") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } }
    )
}

/**
 * Pure swipe state machine ensuring ONE completed swipe gesture triggers EXACTLY 1 count
 * (+1 or -1) regardless of distance, velocity, or number of pointer movement events.
 */
class BeadsSwipeTracker(private val thresholdPx: Float = 42f) {
    private var accumulatedPx = 0f
    private var didCountThisSwipe = false

    fun onStart() {
        accumulatedPx = 0f
        didCountThisSwipe = false
    }

    fun onDrag(dragAmountPx: Float): Int {
        if (didCountThisSwipe) return 0
        accumulatedPx += dragAmountPx
        return when {
            accumulatedPx >= thresholdPx -> {
                didCountThisSwipe = true
                +1
            }
            accumulatedPx <= -thresholdPx -> {
                didCountThisSwipe = true
                -1
            }
            else -> 0
        }
    }

    fun onEnd() {
        accumulatedPx = 0f
        didCountThisSwipe = false
    }
}

/**
 * Gesture state machine for the Realistic Bead Tasbih mode:
 * - Strictly ONE count per completed vertical drag gesture once [thresholdPx] is reached.
 * - No double-count when a tap fires immediately after a drag release.
 * - Minimum cooldown guard against rapid accidental double-fires.
 */
class RealisticBeadGestureTracker(
    private val thresholdPx: Float = 56f,
    private val minCountIntervalMs: Long = 75L
) {
    private var accumulatedDyPx = 0f
    private var didCountThisGesture = false
    private var dragExceededSlop = false
    private var lastCountAtMs = 0L
    private var lastDragEndedAtMs = 0L

    fun onDragStart() {
        accumulatedDyPx = 0f
        didCountThisGesture = false
        dragExceededSlop = false
    }

    fun onDrag(deltaY: Float, nowMs: Long = System.currentTimeMillis()): Int {
        accumulatedDyPx += deltaY
        if (abs(accumulatedDyPx) >= 10f) {
            dragExceededSlop = true
        }
        if (didCountThisGesture) return 0
        if (lastCountAtMs > 0L && (nowMs - lastCountAtMs) < minCountIntervalMs) return 0

        return when {
            accumulatedDyPx >= thresholdPx -> {
                didCountThisGesture = true
                lastCountAtMs = nowMs
                +1
            }
            accumulatedDyPx <= -thresholdPx -> {
                didCountThisGesture = true
                lastCountAtMs = nowMs
                -1
            }
            else -> 0
        }
    }

    fun onDragEnd(nowMs: Long = System.currentTimeMillis()): Boolean {
        val wasDrag = dragExceededSlop || didCountThisGesture
        if (wasDrag) lastDragEndedAtMs = nowMs
        accumulatedDyPx = 0f
        didCountThisGesture = false
        dragExceededSlop = false
        return wasDrag
    }

    /** Returns true (+1 count) only for clean standalone taps, never immediately following a drag. */
    fun onTap(nowMs: Long = System.currentTimeMillis()): Boolean {
        if (lastDragEndedAtMs > 0L && (nowMs - lastDragEndedAtMs) < 160L) return false
        if (lastCountAtMs > 0L && (nowMs - lastCountAtMs) < minCountIntervalMs) return false
        lastCountAtMs = nowMs
        return true
    }

    val currentOffsetPx: Float get() = accumulatedDyPx
}

@Composable
private fun RealisticBeadTasbeehView(
    item: TasbeehEntity,
    accent: Color,
    accentText: Color,
    onCountDelta: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalMawaqeetTokens.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val thresholdPx = with(density) { 52.dp.toPx() }
    val tracker = remember(item.id, thresholdPx) { RealisticBeadGestureTracker(thresholdPx = thresholdPx) }
    val dragOffset = remember(item.id) { Animatable(0f) }
    val zoomAnim = remember(item.id) { Animatable(1f) }
    val zoomPercent by remember { derivedStateOf { (zoomAnim.value * 100f).toInt() } }

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = item.currentCount.toString(),
            style = MaterialTheme.typography.displayLarge,
            color = accentText,
            fontWeight = FontWeight.Bold
        )
        if (item.targetCount > 0) {
            Text(
                text = "من ${item.targetCount}",
                style = MaterialTheme.typography.labelLarge,
                color = tokens.secondaryText
            )
        }
        Spacer(Modifier.height(6.dp))

        // Accessible smooth zoom controls (48dp touch targets)
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = {
                    scope.launch {
                        zoomAnim.animateTo((zoomAnim.value - 0.15f).coerceIn(0.7f, 1.8f), spring(stiffness = Spring.StiffnessMedium))
                    }
                },
                modifier = Modifier.testTag("tasbeeh_zoom_out_btn")
            ) {
                Icon(Icons.Rounded.ZoomOut, contentDescription = "تصغير السبحة", tint = accentText)
            }
            TextButton(
                onClick = {
                    scope.launch { zoomAnim.animateTo(1f, spring(stiffness = Spring.StiffnessMedium)) }
                },
                modifier = Modifier.testTag("tasbeeh_zoom_reset_btn")
            ) {
                Text("$zoomPercent%", style = MaterialTheme.typography.labelLarge, color = accentText)
            }
            IconButton(
                onClick = {
                    scope.launch {
                        zoomAnim.animateTo((zoomAnim.value + 0.15f).coerceIn(0.7f, 1.8f), spring(stiffness = Spring.StiffnessMedium))
                    }
                },
                modifier = Modifier.testTag("tasbeeh_zoom_in_btn")
            ) {
                Icon(Icons.Rounded.ZoomIn, contentDescription = "تكبير السبحة", tint = accentText)
            }
        }

        Spacer(Modifier.height(4.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 240.dp, max = 320.dp)
                .clip(RoundedCornerShape(tokens.corners.hero))
                .clipToBounds()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color.Transparent,
                            accent.copy(alpha = if (tokens.isDark) 0.14f else 0.08f),
                            Color.Transparent
                        )
                    )
                )
                // Multi-touch pinch zoom (leaves single-finger drag & tap strictly untouched)
                .pointerInput(item.id) {
                    awaitEachGesture {
                        while (true) {
                            val event = awaitPointerEvent()
                            if (event.changes.count { it.pressed } >= 2) {
                                val zoomChange = event.calculateZoom()
                                if (zoomChange != 1f) {
                                    event.changes.forEach { it.consume() }
                                    val target = (zoomAnim.value * zoomChange).coerceIn(0.7f, 1.8f)
                                    scope.launch { zoomAnim.snapTo(target) }
                                }
                            }
                            if (event.changes.none { it.pressed }) break
                        }
                    }
                }
                .pointerInput(item.id) {
                    detectVerticalDragGestures(
                        onDragStart = {
                            tracker.onDragStart()
                        },
                        onDragEnd = {
                            tracker.onDragEnd()
                            scope.launch {
                                dragOffset.animateTo(
                                    targetValue = 0f,
                                    animationSpec = spring(
                                        dampingRatio = Spring.DampingRatioMediumBouncy,
                                        stiffness = Spring.StiffnessMedium
                                    )
                                )
                            }
                        },
                        onDragCancel = {
                            tracker.onDragEnd()
                            scope.launch {
                                dragOffset.animateTo(
                                    targetValue = 0f,
                                    animationSpec = spring(
                                        dampingRatio = Spring.DampingRatioMediumBouncy,
                                        stiffness = Spring.StiffnessMedium
                                    )
                                )
                            }
                        },
                        onVerticalDrag = { change, dragAmount ->
                            change.consume()
                            val delta = tracker.onDrag(dragAmount)
                            scope.launch {
                                dragOffset.snapTo((dragOffset.value + dragAmount * 0.65f).coerceIn(-96f, 96f))
                            }
                            if (delta != 0) {
                                onCountDelta(delta)
                            }
                        }
                    )
                }
                .clickable {
                    if (tracker.onTap()) {
                        onCountDelta(+1)
                        scope.launch {
                            dragOffset.snapTo(26f)
                            dragOffset.animateTo(
                                targetValue = 0f,
                                animationSpec = spring(
                                    dampingRatio = Spring.DampingRatioMediumBouncy,
                                    stiffness = Spring.StiffnessMediumLow
                                )
                            )
                        }
                    }
                }
                .testTag("tasbeeh_realistic_bead_track"),
            contentAlignment = Alignment.Center
        ) {
            EmeraldBeadStrandCanvas(
                dragOffsetPx = dragOffset.value,
                isDark = tokens.isDark,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val s = zoomAnim.value
                        scaleX = s
                        scaleY = s
                    }
            )
        }

        Spacer(Modifier.height(8.dp))
        Text(
            text = "اضغط أو اسحب الخرزة للأسفل للتسبيح، وللأعلى للتراجع • استخدم إصبعين أو الأزرار للتكبير والتصغير",
            style = MaterialTheme.typography.bodySmall,
            color = tokens.secondaryText,
            textAlign = TextAlign.Center
        )
    }
}

