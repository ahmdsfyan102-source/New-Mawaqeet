package com.example.ui.screens.adhkar

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.AppSettingsEntity
import com.example.data.local.DhikrItemEntity
import com.example.platform.AudioPreviewPlayer
import com.example.platform.BuiltInSounds
import com.example.platform.HapticsHelper
import com.example.ui.components.*
import com.example.ui.theme.*
import kotlinx.coroutines.delay

data class AdhkarSectionDef(val key: String, val titleAr: String, val icon: ImageVector, val isSpecial: Boolean = false)

val AdhkarSections = listOf(
    AdhkarSectionDef("MORNING", "أذكار الصباح", Icons.Rounded.WbSunny),
    AdhkarSectionDef("EVENING", "أذكار المساء", Icons.Rounded.NightsStay),
    AdhkarSectionDef("SLEEP", "أذكار النوم", Icons.Rounded.Bedtime),
    AdhkarSectionDef("WAKEUP", "أذكار الاستيقاظ", Icons.Rounded.Alarm),
    AdhkarSectionDef("AFTER_PRAYER", "الأذكار بعد الصلاة المفروضة", Icons.Rounded.Mosque),
    AdhkarSectionDef("TRAVEL", "أذكار السفر", Icons.Rounded.Flight),
    AdhkarSectionDef("MOSQUE", "أذكار المسجد", Icons.Rounded.AccountBalance),
    AdhkarSectionDef("WADHKURU", "واذكروا الله", Icons.Rounded.PictureInPictureAlt, isSpecial = true)
)

@Composable
fun AdhkarHubScreen(
    onOpenCategory: (String, String) -> Unit,
    onOpenWadhkuru: () -> Unit
) {
    val tokens = LocalMawaqeetTokens.current
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = tokens.spacing.screenPadding),
        contentPadding = PaddingValues(top = 8.dp, bottom = 100.dp),
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.itemGap)
    ) {
        items(AdhkarSections) { sec ->
            MawaqeetCard(
                onClick = { if (sec.isSpecial) onOpenWadhkuru() else onOpenCategory(sec.key, sec.titleAr) },
                borderColor = if (sec.isSpecial) tokens.gold.copy(alpha = 0.55f) else null,
                tintColor = if (sec.isSpecial) tokens.goldContainer.copy(alpha = if (tokens.isDark) 0.5f else 0.7f) else null,
                modifier = Modifier.fillMaxWidth().testTag("adhkar_section_${sec.key}")
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(tokens.gold.copy(alpha = 0.18f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(sec.icon, contentDescription = sec.titleAr, tint = tokens.goldText, modifier = Modifier.size(24.dp))
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(sec.titleAr, style = MaterialTheme.typography.titleMedium)
                        if (sec.isSpecial) {
                            Text(
                                "نوافذ ذكر عائمة فوق التطبيقات",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Icon(Icons.Rounded.ChevronLeft, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/**
 * Unified Dhikr list screen for the first 7 categories.
 * Strictly implements the minimalist card structure:
 * 1) Dhikr text
 * 2) Progress line directly below
 * 3) Lower row: Share on LEFT, "تكرار" with circular counter on RIGHT
 * No extra labels below the progress line.
 */
@Composable
fun AdhkarListScreen(
    categoryKey: String,
    categoryTitle: String,
    allDhikrs: List<DhikrItemEntity>,
    onDecrement: (DhikrItemEntity) -> Unit,
    onAddDhikr: (DhikrItemEntity) -> Unit
) {
    val context = LocalContext.current
    val tokens = LocalMawaqeetTokens.current
    val items = remember(allDhikrs, categoryKey) {
        allDhikrs.filter { it.categoryKey == categoryKey }
    }
    var showAddDialog by remember { mutableStateOf(false) }

    if (showAddDialog) {
        AddEditDhikrDialog(
            categoryKey = categoryKey,
            existing = null,
            onDismiss = { showAddDialog = false },
            onSave = {
                onAddDhikr(it)
                showAddDialog = false
            }
        )
    }

    Box(modifier = Modifier.fillMaxSize()) {
        if (items.isEmpty()) {
            MawaqeetEmptyState(
                icon = Icons.Rounded.AutoStories,
                title = categoryTitle,
                subtitle = "المحتوى الموثّق لهذا القسم بانتظار إضافته. يمكنك إضافة أذكارك الخاصة محلياً الآن.",
                actionLabel = "إضافة ذكر",
                onAction = { showAddDialog = true },
                modifier = Modifier.align(Alignment.Center)
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(horizontal = tokens.spacing.screenPadding),
                contentPadding = PaddingValues(top = 8.dp, bottom = 100.dp),
                verticalArrangement = Arrangement.spacedBy(tokens.spacing.itemGap)
            ) {
                items(items, key = { it.id }) { dhikr ->
                    val completed = (dhikr.targetCount - dhikr.remainingCount).coerceAtLeast(0)
                    val progress = completed.toFloat() / dhikr.targetCount.coerceAtLeast(1)

                    MawaqeetCard(
                        onClick = {
                            if (dhikr.remainingCount > 0) {
                                HapticsHelper.lightTap(context, tokens.hapticsEnabled)
                                onDecrement(dhikr)
                            }
                        },
                        borderColor = if (dhikr.remainingCount == 0) tokens.successColor.copy(alpha = 0.5f) else null,
                        modifier = Modifier.fillMaxWidth().testTag("dhikr_card_${dhikr.id}")
                    ) {
                        Text(
                            text = dhikr.text,
                            style = MaterialTheme.typography.titleMedium.copy(lineHeight = 28.sp),
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (dhikr.source.isNotBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = dhikr.source,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                        // Progress line directly beneath the text
                        LinearProgressIndicator(
                            progress = { progress.coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth().height(5.dp).clip(CircleShape),
                            color = if (dhikr.remainingCount == 0) tokens.successColor else tokens.goldText,
                            trackColor = MaterialTheme.colorScheme.surfaceVariant
                        )
                        Spacer(Modifier.height(10.dp))
                        // Lower area: RIGHT side (first in RTL) = "تكرار" + circular counter, LEFT side = Share
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(CircleShape)
                                        .background(if (dhikr.remainingCount == 0) tokens.successColor.copy(alpha = 0.2f) else tokens.gold.copy(alpha = 0.2f))
                                        .border(1.5.dp, if (dhikr.remainingCount == 0) tokens.successColor else tokens.gold, CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = dhikr.remainingCount.toString(),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                Text("تكرار", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }

                            IconButton(
                                onClick = {
                                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_TEXT, dhikr.text)
                                    }
                                    context.startActivity(Intent.createChooser(shareIntent, "مشاركة الذكر"))
                                },
                                modifier = Modifier.testTag("dhikr_share_${dhikr.id}")
                            ) {
                                Icon(
                                    Icons.Rounded.Share,
                                    contentDescription = "مشاركة",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        FloatingActionButton(
            onClick = { showAddDialog = true },
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .navigationBarsPadding()
                .padding(start = 20.dp, bottom = 92.dp)
                .testTag("adhkar_add_fab")
        ) {
            Icon(Icons.Rounded.Add, contentDescription = "إضافة ذكر")
        }
    }
}

/**
 * Special Floating Adhkar System — "واذكروا الله"
 * Implements every approved control with instant live preview.
 */
@Composable
fun WadhkuruAllahScreen(
    settings: AppSettingsEntity,
    allDhikrs: List<DhikrItemEntity>,
    onUpdateSettings: ((AppSettingsEntity) -> AppSettingsEntity) -> Unit,
    onToggleOverlayService: (Boolean) -> Unit,
    onUpsertDhikr: (DhikrItemEntity) -> Unit,
    onUpdateDhikr: (DhikrItemEntity) -> Unit
) {
    val context = LocalContext.current
    val tokens = LocalMawaqeetTokens.current
    val previewPlayer = remember(context) { AudioPreviewPlayer(context) }
    var showOverlayEdu by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var editingDhikr by remember { mutableStateOf<DhikrItemEntity?>(null) }
    var showAddDialog by remember { mutableStateOf(false) }
    var customIntervalText by remember(settings.overlayIntervalMinutes) { mutableStateOf(settings.overlayIntervalMinutes.toString()) }
    var previewTrigger by remember { mutableIntStateOf(0) }
    var previewVisible by remember { mutableStateOf(true) }

    DisposableEffect(Unit) { onDispose { previewPlayer.stop() } }

    LaunchedEffect(settings.overlayPosition, settings.overlayDirection, previewTrigger) {
        previewVisible = false
        delay(120)
        previewVisible = true
    }

    val floatingItems = remember(allDhikrs, searchQuery, settings.overlayOrderMode) {
        val base = allDhikrs.filter { it.categoryKey == "WADHKURU" }
            .filter { searchQuery.isBlank() || it.text.contains(searchQuery.trim(), ignoreCase = true) }
        when (settings.overlayOrderMode) {
            "USER_ORDER" -> base.sortedBy { it.sortOrder }
            else -> base
        }
    }

    val sampleDhikrText = floatingItems.firstOrNull { it.isEnabled }?.text ?: "سبحان الله وبحمده"
    val fontSizeSp = listOf(12f, 14f, 16f, 18.5f, 21f).getOrElse(settings.overlayFontSizeStep) { 16f }

    if (showOverlayEdu) {
        PermissionEducationDialog(
            info = PermissionEducationInfo(
                title = "إذن الظهور فوق التطبيقات الأخرى",
                featureUsed = "واذكروا الله — نوافذ الذكر العائمة",
                whyRequired = "لعرض نافذة الذكر الأفقية فوق التطبيقات الأخرى أثناء استخدامك للجهاز.",
                benefit = "تذكير لطيف بالذكر دون مقاطعة عملك، يختفي فوراً عند اللمس.",
                ifRefused = "تبقى المعاينة وإدارة الأذكار وجميع أقسام مواقيت الأخرى تعمل بشكل طبيعي.",
                settingsPathHint = "إعدادات الجهاز ← التطبيقات ← الظهور فوق التطبيقات الأخرى ← مواقيت",
                icon = Icons.Rounded.PictureInPictureAlt
            ),
            onContinue = {
                showOverlayEdu = false
                val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))
                runCatching { context.startActivity(intent) }
            },
            onDismiss = { showOverlayEdu = false }
        )
    }

    if (showAddDialog || editingDhikr != null) {
        AddEditDhikrDialog(
            categoryKey = "WADHKURU",
            existing = editingDhikr,
            onDismiss = { showAddDialog = false; editingDhikr = null },
            onSave = { item ->
                if (editingDhikr != null) onUpdateDhikr(item) else onUpsertDhikr(item)
                showAddDialog = false
                editingDhikr = null
            }
        )
    }

    val hasOverlayPerm = Settings.canDrawOverlays(context)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = tokens.spacing.screenPadding)
            .padding(top = 8.dp, bottom = 100.dp),
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.itemGap)
    ) {
        // Master Enable / Disable Switch (NO second pause/resume control)
        MawaqeetCard(borderColor = tokens.gold.copy(alpha = 0.45f)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("تفعيل نوافذ «واذكروا الله»", style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (hasOverlayPerm) "إذن الظهور فوق التطبيقات ممنوح" else "يتطلب إذن الظهور فوق التطبيقات للعمل خارج التطبيق",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (hasOverlayPerm) tokens.successColor else tokens.warningColor
                    )
                }
                Switch(
                    checked = settings.overlayEnabled,
                    onCheckedChange = { enable ->
                        if (enable && !hasOverlayPerm) {
                            showOverlayEdu = true
                        }
                        onToggleOverlayService(enable)
                    },
                    modifier = Modifier.testTag("wadhkuru_master_switch")
                )
            }
            if (!hasOverlayPerm) {
                Spacer(Modifier.height(6.dp))
                TextButton(onClick = { showOverlayEdu = true }) {
                    Text("شرح ومنح إذن الظهور فوق التطبيقات")
                }
            }
        }

        // Live Interactive Phone-like Preview Rectangle
        MawaqeetCard {
            Text("معاينة مباشرة (تتحدث تلقائياً)", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(10.dp))

            val slideOffset by animateFloatAsState(
                targetValue = if (previewVisible) 0f else 1f,
                animationSpec = tween(if (tokens.reducedMotion) 0 else 280),
                label = "overlay_preview_slide"
            )
            val tx = when (settings.overlayDirection) {
                "FROM_LEFT" -> -160f * slideOffset
                "FROM_RIGHT" -> 160f * slideOffset
                else -> 0f
            }
            val ty = when (settings.overlayDirection) {
                "FROM_TOP" -> -70f * slideOffset
                "FROM_BOTTOM" -> 70f * slideOffset
                else -> 0f
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(190.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .border(2.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f), RoundedCornerShape(22.dp))
                    .padding(12.dp)
            ) {
                // Top selectable region
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .height(74.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .border(
                            width = if (settings.overlayPosition == "TOP") 1.5.dp else 1.dp,
                            color = if (settings.overlayPosition == "TOP") tokens.gold else Color.Transparent,
                            shape = RoundedCornerShape(14.dp)
                        )
                        .clickable {
                            onUpdateSettings {
                                it.copy(
                                    overlayPosition = "TOP",
                                    overlayDirection = if (it.overlayDirection == "FROM_BOTTOM") "FROM_TOP" else it.overlayDirection
                                )
                            }
                            previewTrigger++
                        },
                    contentAlignment = Alignment.Center
                ) {
                    if (settings.overlayPosition == "TOP") {
                        OverlaySampleBubble(
                            text = sampleDhikrText,
                            fontSizeSp = fontSizeSp,
                            alpha = settings.overlayAlpha,
                            tx = tx,
                            ty = ty,
                            onTap = { previewTrigger++ }
                        )
                    } else {
                        Text("أعلى الشاشة", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }

                // Bottom selectable region
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(74.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .border(
                            width = if (settings.overlayPosition == "BOTTOM") 1.5.dp else 1.dp,
                            color = if (settings.overlayPosition == "BOTTOM") tokens.gold else Color.Transparent,
                            shape = RoundedCornerShape(14.dp)
                        )
                        .clickable {
                            onUpdateSettings {
                                it.copy(
                                    overlayPosition = "BOTTOM",
                                    overlayDirection = if (it.overlayDirection == "FROM_TOP") "FROM_BOTTOM" else it.overlayDirection
                                )
                            }
                            previewTrigger++
                        },
                    contentAlignment = Alignment.Center
                ) {
                    if (settings.overlayPosition == "BOTTOM") {
                        OverlaySampleBubble(
                            text = sampleDhikrText,
                            fontSizeSp = fontSizeSp,
                            alpha = settings.overlayAlpha,
                            tx = tx,
                            ty = ty,
                            onTap = { previewTrigger++ }
                        )
                    } else {
                        Text("أسفل الشاشة", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "تعرض النافذة نص الذكر فقط دون أزرار أو عناوين، وتختفي فوراً عند اللمس.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // Entry Direction (dependent on position)
        MawaqeetCard {
            Text("اتجاه الدخول", style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.height(6.dp))
            val dirOptions = if (settings.overlayPosition == "TOP") {
                listOf("FROM_LEFT" to "من اليسار", "FROM_TOP" to "من الأعلى", "FROM_RIGHT" to "من اليمين")
            } else {
                listOf("FROM_LEFT" to "من اليسار", "FROM_BOTTOM" to "من الأسفل", "FROM_RIGHT" to "من اليمين")
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                dirOptions.forEach { (dirKey, lbl) ->
                    FilterChip(
                        selected = settings.overlayDirection == dirKey,
                        onClick = {
                            onUpdateSettings { it.copy(overlayDirection = dirKey) }
                            previewTrigger++
                        },
                        label = { Text(lbl, maxLines = 1) },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    )
                }
            }
        }

        // Interval & Duration
        MawaqeetCard {
            Text("الفاصل بين النوافذ", style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                listOf(5, 15, 30, 60).forEach { mins ->
                    FilterChip(
                        selected = settings.overlayIntervalMinutes == mins,
                        onClick = {
                            customIntervalText = mins.toString()
                            onUpdateSettings { it.copy(overlayIntervalMinutes = mins) }
                        },
                        label = { Text("$mins د") },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = customIntervalText,
                    onValueChange = { v ->
                        val c = v.filter { it.isDigit() }.take(4)
                        customIntervalText = c
                        c.toIntOrNull()?.let { n -> if (n >= 1) onUpdateSettings { it.copy(overlayIntervalMinutes = n) } }
                    },
                    label = { Text("فاصل مخصص (دقيقة ≥ 1)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(Modifier.height(12.dp))
            Text("مدة ظهور النافذة: ${settings.overlayDurationSeconds} ثانية (10 إلى 60)", style = MaterialTheme.typography.labelLarge)
            Slider(
                value = settings.overlayDurationSeconds.toFloat(),
                onValueChange = { v -> onUpdateSettings { it.copy(overlayDurationSeconds = v.toInt().coerceIn(10, 60)) } },
                valueRange = 10f..60f
            )
        }

        // Independent Font Size, Transparency & Long-Text Mode
        MawaqeetCard {
            Text("حجم خط النافذة المستقل: ${fontSizeSp.toInt()} sp", style = MaterialTheme.typography.labelLarge)
            Text(
                "مرتبط بنفس نوع الخط المختار للتطبيق لكن حجمه مستقل.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Slider(
                value = settings.overlayFontSizeStep.toFloat(),
                onValueChange = { v -> onUpdateSettings { it.copy(overlayFontSizeStep = v.toInt().coerceIn(0, 4)) } },
                valueRange = 0f..4f,
                steps = 3
            )
            Spacer(Modifier.height(8.dp))
            Text("الشفافية المستقلة: ${(settings.overlayAlpha * 100).toInt()}%", style = MaterialTheme.typography.labelLarge)
            Slider(
                value = settings.overlayAlpha,
                onValueChange = { v -> onUpdateSettings { it.copy(overlayAlpha = v.coerceIn(0.35f, 1.0f)) } },
                valueRange = 0.35f..1.0f
            )
            Spacer(Modifier.height(8.dp))
            Text("عند زيادة النص عن سطرين", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                FilterChip(
                    selected = settings.overlayLongTextMode == "EXPAND",
                    onClick = { onUpdateSettings { it.copy(overlayLongTextMode = "EXPAND") } },
                    label = { Text("تمديد النافذة") },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                )
                FilterChip(
                    selected = settings.overlayLongTextMode == "SCROLL",
                    onClick = { onUpdateSettings { it.copy(overlayLongTextMode = "SCROLL") } },
                    label = { Text("تمرير داخل النافذة") },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                )
            }
        }

        // Sound, Haptic, Full-screen & Ordering
        MawaqeetCard {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("صوت عند ظهور النافذة", style = MaterialTheme.typography.bodyLarge)
                Switch(checked = settings.overlaySoundEnabled, onCheckedChange = { v -> onUpdateSettings { it.copy(overlaySoundEnabled = v) } })
            }
            if (settings.overlaySoundEnabled) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    BuiltInSounds.reminderSounds.filter { it.key != "SILENT" }.forEach { snd ->
                        FilterChip(
                            selected = settings.overlaySoundKey == snd.key,
                            onClick = {
                                onUpdateSettings { it.copy(overlaySoundKey = snd.key) }
                                previewPlayer.playPreview(snd.key, settings.overlaySoundVolume)
                            },
                            label = { Text(snd.labelAr) },
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                    }
                }
                Text("مستوى صوت النافذة: ${(settings.overlaySoundVolume * 100).toInt()}%", style = MaterialTheme.typography.bodySmall)
                Slider(
                    value = settings.overlaySoundVolume,
                    onValueChange = { v ->
                        onUpdateSettings { it.copy(overlaySoundVolume = v) }
                        previewPlayer.updateVolume(v)
                    }
                )
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("اهتزاز خفيف مرة واحدة عند الظهور", style = MaterialTheme.typography.bodyLarge)
                Switch(checked = settings.overlayHapticEnabled, onCheckedChange = { v -> onUpdateSettings { it.copy(overlayHapticEnabled = v) } })
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("الظهور أثناء وضع ملء الشاشة", style = MaterialTheme.typography.bodyLarge)
                    Text("قد تقيد بعض الأنظمة أو الشركات المصنّعة ذلك.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = settings.overlayAllowFullscreen, onCheckedChange = { v -> onUpdateSettings { it.copy(overlayAllowFullscreen = v) } })
            }
            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = tokens.cardBorderColor)
            Text("ترتيب الأذكار", style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                listOf("APP_ORDER" to "ترتيب التطبيق", "USER_ORDER" to "ترتيب مخصص", "RANDOM" to "عشوائي").forEach { (k, lbl) ->
                    FilterChip(
                        selected = settings.overlayOrderMode == k,
                        onClick = { onUpdateSettings { it.copy(overlayOrderMode = k) } },
                        label = { Text(lbl, maxLines = 1) },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    )
                }
            }
        }

        // Dhikr Management: Search, Add, Edit, Disable/Re-enable
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("إدارة أذكار «واذكروا الله»", style = MaterialTheme.typography.titleMedium)
            Button(onClick = { showAddDialog = true }, modifier = Modifier.heightIn(min = 48.dp)) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("إضافة")
            }
        }
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            label = { Text("بحث في الأذكار") },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        floatingItems.forEach { d ->
            MawaqeetCard(contentPadding = 12.dp) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        d.text,
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (d.isEnabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = { editingDhikr = d }) {
                        Icon(Icons.Rounded.Edit, contentDescription = "تعديل الذكر")
                    }
                    Switch(
                        checked = d.isEnabled,
                        onCheckedChange = { onUpdateDhikr(d.copy(isEnabled = it)) }
                    )
                }
            }
        }
    }
}

@Composable
private fun OverlaySampleBubble(
    text: String,
    fontSizeSp: Float,
    alpha: Float,
    tx: Float,
    ty: Float,
    onTap: () -> Unit
) {
    val tokens = LocalMawaqeetTokens.current
    val bg = (if (tokens.isDark) NightCard else WarmIvoryElevated).copy(alpha = alpha)
    Box(
        modifier = Modifier
            .padding(horizontal = 16.dp)
            .graphicsLayer {
                translationX = tx
                translationY = ty
            }
            .clip(RoundedCornerShape(16.dp))
            .background(bg)
            .border(1.dp, tokens.gold.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
            .clickable(onClick = onTap)
            .padding(horizontal = 18.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            fontSize = fontSizeSp.sp,
            fontFamily = tokens.activeFont.family,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            maxLines = 2
        )
    }
}

@Composable
private fun AddEditDhikrDialog(
    categoryKey: String,
    existing: DhikrItemEntity?,
    onDismiss: () -> Unit,
    onSave: (DhikrItemEntity) -> Unit
) {
    var text by remember { mutableStateOf(existing?.text ?: "") }
    var countText by remember { mutableStateOf((existing?.targetCount ?: 1).toString()) }
    var source by remember { mutableStateOf(existing?.source ?: "") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "إضافة ذكر" else "تعديل الذكر") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = text, onValueChange = { text = it }, label = { Text("نص الذكر") }, minLines = 2, modifier = Modifier.fillMaxWidth())
                if (categoryKey != "WADHKURU") {
                    OutlinedTextField(
                        value = countText,
                        onValueChange = { countText = it.filter { c -> c.isDigit() }.take(4) },
                        label = { Text("عدد التكرار") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(value = source, onValueChange = { source = it }, label = { Text("المصدر (اختياري)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val cnt = (countText.toIntOrNull() ?: 1).coerceAtLeast(1)
                    onSave(
                        existing?.copy(text = text.trim(), targetCount = cnt, remainingCount = cnt, source = source.trim())
                            ?: DhikrItemEntity(
                                categoryKey = categoryKey,
                                text = text.trim(),
                                targetCount = cnt,
                                remainingCount = cnt,
                                source = source.trim(),
                                isUserAdded = true
                            )
                    )
                },
                enabled = text.isNotBlank()
            ) { Text("حفظ") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } }
    )
}
