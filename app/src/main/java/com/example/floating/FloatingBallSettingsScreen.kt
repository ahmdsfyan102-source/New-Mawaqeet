package com.example.floating

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.data.local.AppSettingsEntity
import com.example.ui.components.MawaqeetCard
import com.example.ui.components.mawaqeetBottomClearance
import com.example.ui.screens.settings.SubPageHeader
import com.example.ui.theme.LocalMawaqeetTokens
import kotlin.math.roundToInt

@Composable
fun FloatingBallSettingsSubPage(
    settings: AppSettingsEntity,
    onUpdateSettings: ((AppSettingsEntity) -> AppSettingsEntity) -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val tokens = LocalMawaqeetTokens.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var hasOverlayPermission by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasOverlayPermission = Settings.canDrawOverlays(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    val enabledModules = remember(settings.floatingBallModulesCsv) {
        FloatingBallGeometry.parseModuleOrder(settings.floatingBallModulesCsv)
    }

    fun applyAndSync(transform: (AppSettingsEntity) -> AppSettingsEntity) {
        onUpdateSettings(transform)
        val next = transform(settings)
        FloatingBallService.syncWithSettings(context, next)
    }

    Column(modifier = Modifier.fillMaxSize()) {
        SubPageHeader("كرة مواقيت", onBack)

        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(horizontal = tokens.spacing.screenPadding),
            contentPadding = PaddingValues(bottom = mawaqeetBottomClearance(extra = 16.dp)),
            verticalArrangement = Arrangement.spacedBy(tokens.spacing.itemGap)
        ) {
            // Permission + Enable card
            item {
                MawaqeetCard {
                    if (!hasOverlayPermission) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = tokens.warningColor)
                            Text(
                                "يتطلب تشغيل كرة مواقيت إذن «الظهور فوق التطبيقات الأخرى».",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Button(
                            onClick = {
                                val intent = Intent(
                                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                    Uri.parse("package:${context.packageName}")
                                ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                                runCatching { context.startActivity(intent) }
                            },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("fb_overlay_permission_btn")
                        ) { Text("منح إذن الظهور فوق التطبيقات") }
                        Spacer(Modifier.height(8.dp))
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("تفعيل كرة مواقيت", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Text(
                                "وصول سريع عائم ونوافذ مصغّرة تفاعلية باستخدام شعار مواقيت الرسمي",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = settings.floatingBallEnabled && hasOverlayPermission,
                            enabled = hasOverlayPermission,
                            onCheckedChange = { checked ->
                                applyAndSync { it.copy(floatingBallEnabled = checked, floatingBallHiddenUntilMillis = 0L) }
                            },
                            modifier = Modifier.testTag("fb_enable_switch")
                        )
                    }
                }
            }

            // Live Appearance Preview
            item {
                MawaqeetCard {
                    Text("المعاينة والمظهر", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Image(
                                painter = painterResource(id = R.drawable.mawaqeet_logo),
                                contentDescription = "معاينة الكرة العادية",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(settings.floatingBallSizeDp.coerceIn(42f, 84f).dp)
                                    .alpha(settings.floatingBallNormalAlpha.coerceIn(0.3f, 1f))
                                    .clip(CircleShape)
                                    .border(1.5.dp, tokens.goldText, CircleShape)
                            )
                            Spacer(Modifier.height(4.dp))
                            Text("عادية", style = MaterialTheme.typography.labelSmall)
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Image(
                                painter = painterResource(id = R.drawable.mawaqeet_logo),
                                contentDescription = "معاينة الكرة الخاملة",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(settings.floatingBallSizeDp.coerceIn(42f, 84f).dp)
                                    .alpha(settings.floatingBallIdleAlpha.coerceIn(0.2f, 1f))
                                    .clip(CircleShape)
                                    .border(1.5.dp, tokens.goldText.copy(alpha = 0.6f), CircleShape)
                            )
                            Spacer(Modifier.height(4.dp))
                            Text("خاملة", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    Spacer(Modifier.height(10.dp))

                    Text("حجم الكرة: ${settings.floatingBallSizeDp.roundToInt()} dp", style = MaterialTheme.typography.labelMedium)
                    Slider(
                        value = settings.floatingBallSizeDp.coerceIn(42f, 84f),
                        onValueChange = { v -> onUpdateSettings { it.copy(floatingBallSizeDp = v) } },
                        valueRange = 42f..84f
                    )
                    Text("الشفافية العادية: ${(settings.floatingBallNormalAlpha * 100).roundToInt()}%", style = MaterialTheme.typography.labelMedium)
                    Slider(
                        value = settings.floatingBallNormalAlpha.coerceIn(0.35f, 1f),
                        onValueChange = { v -> onUpdateSettings { it.copy(floatingBallNormalAlpha = v) } },
                        valueRange = 0.35f..1f
                    )
                    Text("شفافية الخمول: ${(settings.floatingBallIdleAlpha * 100).roundToInt()}%", style = MaterialTheme.typography.labelMedium)
                    Slider(
                        value = settings.floatingBallIdleAlpha.coerceIn(0.2f, 1f),
                        onValueChange = { v -> onUpdateSettings { it.copy(floatingBallIdleAlpha = v) } },
                        valueRange = 0.2f..1f
                    )

                    Spacer(Modifier.height(6.dp))
                    Text("مظهر النوافذ المصغّرة", style = MaterialTheme.typography.labelMedium)
                    Spacer(Modifier.height(4.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        FloatingAppearanceMode.entries.chunked(2).forEach { pair ->
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                                pair.forEach { mode ->
                                    FilterChip(
                                        selected = settings.floatingBallAppearanceMode == mode.key,
                                        onClick = { onUpdateSettings { it.copy(floatingBallAppearanceMode = mode.key) } },
                                        label = { Text(mode.labelAr, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Movement & Edge hiding
            item {
                MawaqeetCard {
                    Text("الحركة والحواف والإخفاء الجزئي", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("الالتصاق التلقائي بالحواف", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        Switch(
                            checked = settings.floatingBallEdgeSnapEnabled,
                            onCheckedChange = { c -> onUpdateSettings { it.copy(floatingBallEdgeSnapEnabled = c) } }
                        )
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("إخفاء نصف الكرة عند الخمول", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        Switch(
                            checked = settings.floatingBallPartialHideEnabled,
                            onCheckedChange = { c -> onUpdateSettings { it.copy(floatingBallPartialHideEnabled = c) } }
                        )
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("الاهتزاز اللمسي الخفيف", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        Switch(
                            checked = settings.floatingBallHapticEnabled,
                            onCheckedChange = { c -> onUpdateSettings { it.copy(floatingBallHapticEnabled = c) } }
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text("مهلة الخمول: ${settings.floatingBallIdleDelaySeconds} ثوانٍ", style = MaterialTheme.typography.labelMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        listOf(3, 5, 10, 15, 30).forEach { sec ->
                            FilterChip(
                                selected = settings.floatingBallIdleDelaySeconds == sec,
                                onClick = { onUpdateSettings { it.copy(floatingBallIdleDelaySeconds = sec) } },
                                label = { Text("${sec}ث") },
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                            )
                        }
                    }
                }
            }

            // Interaction Mode & Smart Gestures
            item {
                MawaqeetCard {
                    Text("وضع التفاعل والإيماءات", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        FloatingBallMode.entries.forEach { mode ->
                            FilterChip(
                                selected = settings.floatingBallMode == mode.key,
                                onClick = { onUpdateSettings { it.copy(floatingBallMode = mode.key) } },
                                label = { Text(mode.labelAr, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                            )
                        }
                    }
                    val activeMode = FloatingBallMode.entries.firstOrNull { it.key == settings.floatingBallMode } ?: FloatingBallMode.SMART
                    Spacer(Modifier.height(4.dp))
                    Text(activeMode.descriptionAr, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

                    if (activeMode == FloatingBallMode.SINGLE) {
                        Spacer(Modifier.height(8.dp))
                        Text("الميزة الأساسية:", style = MaterialTheme.typography.labelMedium)
                        Spacer(Modifier.height(4.dp))
                        FloatingModuleId.entries.chunked(3).forEach { row ->
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                                row.forEach { mod ->
                                    FilterChip(
                                        selected = settings.floatingBallSingleModule == mod.key,
                                        onClick = { onUpdateSettings { it.copy(floatingBallSingleModule = mod.key) } },
                                        label = { Text(mod.labelAr, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                                    )
                                }
                                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }

                    if (activeMode == FloatingBallMode.SMART) {
                        Spacer(Modifier.height(8.dp))
                        SmartActionDropdown(
                            label = "النقر المفرد",
                            selectedKey = settings.floatingBallSmartTapAction,
                            onSelect = { k -> onUpdateSettings { it.copy(floatingBallSmartTapAction = k) } }
                        )
                        SmartActionDropdown(
                            label = "النقر المزدوج",
                            selectedKey = settings.floatingBallSmartDoubleTapAction,
                            onSelect = { k -> onUpdateSettings { it.copy(floatingBallSmartDoubleTapAction = k) } }
                        )
                        SmartActionDropdown(
                            label = "الضغط المطوّل",
                            selectedKey = settings.floatingBallSmartLongPressAction,
                            onSelect = { k -> onUpdateSettings { it.copy(floatingBallSmartLongPressAction = k) } }
                        )
                    }
                }
            }

            // Multi-window & Mini-Window Behavior
            item {
                MawaqeetCard {
                    Text("النوافذ المصغّرة", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("السماح بأكثر من نافذة معاً", style = MaterialTheme.typography.bodyMedium)
                            Text("فتح حتى ${settings.floatingBallMaxWindows} نافذة مصغّرة بالتوازي", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(
                            checked = settings.floatingBallMultiWindowEnabled,
                            onCheckedChange = { c -> onUpdateSettings { it.copy(floatingBallMultiWindowEnabled = c) } }
                        )
                    }
                    if (settings.floatingBallMultiWindowEnabled) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            listOf(2, 3).forEach { maxCount ->
                                FilterChip(
                                    selected = settings.floatingBallMaxWindows == maxCount,
                                    onClick = { onUpdateSettings { it.copy(floatingBallMaxWindows = maxCount) } },
                                    label = { Text("$maxCount نوافذ") },
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                                )
                            }
                        }
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("إشعار إدارة الكرة (إخفاء/إظهار)", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        Switch(
                            checked = settings.floatingBallMgmtNotifEnabled,
                            onCheckedChange = { c -> onUpdateSettings { it.copy(floatingBallMgmtNotifEnabled = c) } }
                        )
                    }
                }
            }

            // Content & Reorderable Shortcuts
            item {
                MawaqeetCard {
                    Text("أقسام القائمة السريعة (حتى 8)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    Text("اختر الأقسام ورتّب أولوية ظهورها في القائمة الدائرية:", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))

                    enabledModules.forEachIndexed { idx, mod ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 2.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(mod.icon, contentDescription = null, modifier = Modifier.size(18.dp), tint = tokens.goldText)
                            Spacer(Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(mod.labelAr, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                Text(
                                    if (mod.supportsMiniWindow) "نافذة مصغّرة تفاعلية" else "فتح مباشر في التطبيق",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(
                                enabled = idx > 0,
                                onClick = {
                                    val mutable = enabledModules.toMutableList()
                                    val item = mutable.removeAt(idx)
                                    mutable.add(idx - 1, item)
                                    onUpdateSettings { it.copy(floatingBallModulesCsv = FloatingBallGeometry.serializeModuleOrder(mutable)) }
                                }
                            ) { Icon(Icons.Rounded.ArrowUpward, contentDescription = "تحريك لأعلى") }
                            IconButton(
                                enabled = idx < enabledModules.lastIndex,
                                onClick = {
                                    val mutable = enabledModules.toMutableList()
                                    val item = mutable.removeAt(idx)
                                    mutable.add(idx + 1, item)
                                    onUpdateSettings { it.copy(floatingBallModulesCsv = FloatingBallGeometry.serializeModuleOrder(mutable)) }
                                }
                            ) { Icon(Icons.Rounded.ArrowDownward, contentDescription = "تحريك لأسفل") }
                            IconButton(
                                enabled = enabledModules.size > 1,
                                onClick = {
                                    val mutable = enabledModules.toMutableList()
                                    mutable.removeAt(idx)
                                    onUpdateSettings { it.copy(floatingBallModulesCsv = FloatingBallGeometry.serializeModuleOrder(mutable)) }
                                }
                            ) { Icon(Icons.Rounded.Close, contentDescription = "إزالة القسم") }
                        }
                    }

                    val availableToAdd = FloatingModuleId.entries.filterNot { it in enabledModules }
                    if (availableToAdd.isNotEmpty() && enabledModules.size < 8) {
                        Spacer(Modifier.height(8.dp))
                        Text("إضافة قسم:", style = MaterialTheme.typography.labelMedium)
                        Spacer(Modifier.height(4.dp))
                        availableToAdd.chunked(3).forEach { row ->
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                                row.forEach { mod ->
                                    OutlinedButton(
                                        onClick = {
                                            val next = enabledModules + mod
                                            onUpdateSettings { it.copy(floatingBallModulesCsv = FloatingBallGeometry.serializeModuleOrder(next)) }
                                        },
                                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                                    ) { Text("+ ${mod.labelAr}", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                                }
                                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                }
            }

            // Independent Resets
            item {
                MawaqeetCard {
                    Text("إعادة ضبط مستقلة", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = {
                                onUpdateSettings {
                                    it.copy(
                                        floatingBallPosXFrac = 1.0f,
                                        floatingBallPosYFrac = 0.45f,
                                        floatingBallEdgeSide = "END",
                                        floatingBallWindowConfigsJson = ""
                                    )
                                }
                            },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        ) { Text("المواضع والأحجام", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        OutlinedButton(
                            onClick = {
                                onUpdateSettings {
                                    it.copy(
                                        floatingBallSizeDp = 56f,
                                        floatingBallNormalAlpha = 0.94f,
                                        floatingBallIdleAlpha = 0.58f,
                                        floatingBallActiveAlpha = 1.0f,
                                        floatingBallAppearanceMode = "FOLLOW_APP",
                                        floatingBallModulesCsv = AppSettingsEntity.DEFAULT_FLOATING_BALL_MODULES_CSV,
                                        floatingBallMode = "SMART",
                                        floatingBallIdleDelaySeconds = 5,
                                        floatingBallEdgeSnapEnabled = true,
                                        floatingBallPartialHideEnabled = true
                                    )
                                }
                            },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        ) { Text("الافتراضي الكامل", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    }
                }
            }
        }
    }
}

@Composable
private fun SmartActionDropdown(
    label: String,
    selectedKey: String,
    onSelect: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val current = FloatingSmartAction.fromKey(selectedKey)
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Box {
            OutlinedButton(onClick = { expanded = true }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(current.labelAr, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.width(4.dp))
                Icon(Icons.Rounded.ArrowDropDown, contentDescription = null)
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                FloatingSmartAction.entries.forEach { action ->
                    DropdownMenuItem(
                        text = { Text(action.labelAr) },
                        onClick = {
                            expanded = false
                            onSelect(action.key)
                        }
                    )
                }
            }
        }
    }
}
