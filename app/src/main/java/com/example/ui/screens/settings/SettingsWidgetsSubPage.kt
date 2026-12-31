package com.example.ui.screens.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.local.AppSettingsEntity
import com.example.ui.components.MawaqeetCard
import com.example.ui.components.mawaqeetBottomClearance
import com.example.ui.theme.*

private val widgetBgPresets = listOf(
    "" to "تلقائي (حسب الثيم)",
    "#F6EFE4" to "عاجي دافئ",
    "#FFFFFF" to "أبيض نقي",
    "#E7DEC9" to "رملي فاتح",
    "#251C18" to "قهوة داكنة",
    "#141A21" to "ليلي أزرق",
    "#17261F" to "أخضر زمردي",
    "#2B130C" to "بني داكن"
)

/**
 * Widget customization screen with ALL three static preview images permanently removed.
 * Provides real persistent controls for widget style, dedicated background color (preset or
 * custom HEX), opacity/transparency, accent color, and readable contrast preview.
 */
@Composable
internal fun WidgetsSubPage(
    settings: AppSettingsEntity,
    onUpdateSettings: ((AppSettingsEntity) -> AppSettingsEntity) -> Unit,
    onBack: () -> Unit
) {
    val tokens = LocalMawaqeetTokens.current
    val designs = listOf(
        Triple("CLASSIC", "كلاسيكي مع حلقة التقدم", "يعرض الصلاة القادمة وحلقة التقدم والمؤقّت الحي"),
        Triple("MINIMAL", "مبسّط", "بطاقة مدمجة تعرض الصلاة القادمة والوقت المتبقي فقط"),
        Triple("DETAILED", "مفصّل", "صفّ الصلوات الخمس مع التاريخ الهجري والعد التنازلي")
    )

    var customHexInput by remember(settings.widgetBgColorHex) {
        mutableStateOf(settings.widgetBgColorHex.removePrefix("#").takeLast(6))
    }
    val parsedCustomBg = AppBackgroundPresets.parseHexOrNull(customHexInput)

    val effectiveBg = remember(settings.widgetBgColorHex, tokens.isDark, settings.highContrast) {
        when {
            settings.highContrast && tokens.isDark -> HighContrastDarkCard
            settings.highContrast && !tokens.isDark -> HighContrastLightCard
            settings.widgetBgColorHex.isNotBlank() -> AppBackgroundPresets.parseHexOrNull(settings.widgetBgColorHex)
                ?: tokens.cardSurfaceColor
            else -> tokens.cardSurfaceColor
        }
    }
    val surfaceIsDark = remember(effectiveBg) { ContrastUtils.relativeLuminance(effectiveBg) < 0.35 }
    val effectiveAccent = remember(settings.widgetAccentKey, effectiveBg, surfaceIsDark, settings.highContrast) {
        val raw = if (settings.widgetAccentKey == "IDENTITY") {
            if (surfaceIsDark) NightGoldText else MutedGoldTextDay
        } else {
            accentColorByKey(settings.widgetAccentKey).resolve(surfaceIsDark)
        }
        ContrastUtils.ensureReadableText(raw, effectiveBg, surfaceIsDark, if (settings.highContrast) 7.0 else 4.5)
    }
    val effectiveText = remember(effectiveBg, settings.highContrast) {
        ContrastUtils.onColor(
            effectiveBg,
            darkText = if (settings.highContrast) HighContrastLightText else Color(0xFF2B130C),
            lightText = if (settings.highContrast) HighContrastDarkText else Color(0xFFF5EEE5)
        )
    }
    val opacityPercent = (settings.widgetTransparency.coerceIn(0.50f, 1.0f) * 100).toInt()

    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = tokens.spacing.screenPadding),
        contentPadding = PaddingValues(bottom = mawaqeetBottomClearance(extra = 12.dp)),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item { SubPageHeader("الويدجات", onBack) }

        // Style selection (NO preview images)
        item {
            MawaqeetCard {
                Text("تصميم الويدجت الافتراضي", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text(
                    "يمكنك إضافة أي نمط من منتقي الويدجات على الشاشة الرئيسية لنظام أندرويد.",
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.secondaryText
                )
                Spacer(Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    designs.forEach { (key, title, desc) ->
                        val selected = settings.widgetDesignKey == key
                        Surface(
                            shape = RoundedCornerShape(tokens.corners.medium),
                            color = if (selected) tokens.selectedContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(tokens.corners.medium))
                                .border(
                                    width = if (selected) 1.5.dp else 1.dp,
                                    color = if (selected) tokens.gold else tokens.cardBorderColor,
                                    shape = RoundedCornerShape(tokens.corners.medium)
                                )
                                .clickable { onUpdateSettings { it.copy(widgetDesignKey = key) } }
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                                .testTag("widget_design_$key")
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Icon(
                                    imageVector = when (key) {
                                        "MINIMAL" -> Icons.Rounded.ViewAgenda
                                        "DETAILED" -> Icons.Rounded.ViewWeek
                                        else -> Icons.Rounded.DonutLarge
                                    },
                                    contentDescription = null,
                                    tint = if (selected) tokens.goldText else tokens.secondaryText
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(title, style = MaterialTheme.typography.titleSmall)
                                    Text(desc, style = MaterialTheme.typography.labelSmall, color = tokens.secondaryText)
                                }
                                if (selected) {
                                    Icon(Icons.Rounded.CheckCircle, contentDescription = "محدد", tint = tokens.goldText)
                                }
                            }
                        }
                    }
                }
            }
        }

        // Background color & opacity + contrast badge
        item {
            MawaqeetCard {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text("لون الخلفية والشفافية", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    TextButton(
                        onClick = {
                            onUpdateSettings {
                                it.copy(
                                    widgetBgColorHex = "",
                                    widgetTransparency = 0.92f,
                                    widgetAccentKey = "IDENTITY"
                                )
                            }
                        },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("widget_style_reset_btn")
                    ) { Text("افتراضي") }
                }

                Spacer(Modifier.height(6.dp))
                // Lightweight contrast verification bar (NOT a static preview image)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(tokens.corners.medium))
                        .background(effectiveBg.copy(alpha = settings.widgetTransparency.coerceIn(0.50f, 1.0f)))
                        .border(1.dp, effectiveAccent.copy(alpha = 0.55f), RoundedCornerShape(tokens.corners.medium))
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("الفجر", style = MaterialTheme.typography.labelMedium, color = effectiveAccent, fontWeight = FontWeight.Bold)
                            Text("تباين النص تلقائي للوضوح", style = MaterialTheme.typography.bodySmall, color = effectiveText)
                        }
                        Text("04:48", style = MaterialTheme.typography.titleMedium, color = effectiveText, fontWeight = FontWeight.Bold)
                    }
                }

                Spacer(Modifier.height(10.dp))
                Text("الشفافية / العتامة: $opacityPercent%", style = MaterialTheme.typography.labelMedium)
                Slider(
                    value = settings.widgetTransparency.coerceIn(0.50f, 1.0f),
                    onValueChange = { v -> onUpdateSettings { it.copy(widgetTransparency = v) } },
                    valueRange = 0.50f..1.0f,
                    modifier = Modifier.fillMaxWidth().testTag("widget_opacity_slider")
                )

                Spacer(Modifier.height(8.dp))
                Text("لون خلفية الويدجت", style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(widgetBgPresets, key = { it.first.ifEmpty { "AUTO" } }) { (hex, label) ->
                        val selected = settings.widgetBgColorHex.equals(hex, ignoreCase = true)
                        val swatchColor = if (hex.isEmpty()) tokens.cardSurfaceColor
                        else AppBackgroundPresets.parseHexOrNull(hex) ?: tokens.cardSurfaceColor
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .clip(RoundedCornerShape(tokens.corners.small))
                                .clickable { onUpdateSettings { it.copy(widgetBgColorHex = hex) } }
                                .padding(horizontal = 4.dp, vertical = 4.dp)
                                .testTag("widget_bg_${hex.ifEmpty { "AUTO" }}")
                        ) {
                            Box(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .background(swatchColor)
                                    .border(
                                        if (selected) 2.5.dp else 1.dp,
                                        if (selected) tokens.gold else tokens.cardBorderColor,
                                        CircleShape
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                if (hex.isEmpty()) {
                                    Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp), tint = tokens.goldText)
                                }
                            }
                            Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = customHexInput,
                        onValueChange = { raw ->
                            customHexInput = raw.filter { it.isDigit() || it.lowercaseChar() in 'a'..'f' }.take(6).uppercase()
                        },
                        label = { Text("لون خلفية مخصص (HEX)") },
                        prefix = { Text("#") },
                        singleLine = true,
                        isError = customHexInput.length == 6 && parsedCustomBg == null,
                        modifier = Modifier.weight(1f).testTag("widget_bg_hex_input")
                    )
                    Button(
                        enabled = parsedCustomBg != null,
                        onClick = {
                            if (parsedCustomBg != null) {
                                onUpdateSettings { it.copy(widgetBgColorHex = AppBackgroundPresets.toHex(parsedCustomBg)) }
                            }
                        },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("widget_bg_hex_apply_btn")
                    ) { Text("تطبيق") }
                }

                Spacer(Modifier.height(10.dp))
                Text("لون التمييز", style = MaterialTheme.typography.labelMedium)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                    item {
                        FilterChip(
                            selected = settings.widgetAccentKey == "IDENTITY",
                            onClick = { onUpdateSettings { it.copy(widgetAccentKey = "IDENTITY") } },
                            label = { Text("الهوية") },
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                    }
                    items(ApprovedAccentColors, key = { it.key }) { c ->
                        val sel = settings.widgetAccentKey == c.key
                        Box(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(c.resolve(tokens.isDark))
                                .border(if (sel) 2.5.dp else 1.dp, if (sel) MaterialTheme.colorScheme.onSurface else tokens.cardBorderColor, CircleShape)
                                .clickable { onUpdateSettings { it.copy(widgetAccentKey = c.key) } }
                                .testTag("widget_accent_${c.key}")
                        )
                    }
                }
            }
        }

        item {
            Text(
                "ملاحظة: يستخدم الويدجت مؤقّت النظام (Chronometer) للعد التنازلي داخل RemoteViews، وتُحدَّث الألوان والأوقات تلقائياً لجميع ويدجات مواقيت عند حفظ الإعداد.",
                style = MaterialTheme.typography.labelSmall,
                color = tokens.secondaryText
            )
        }
    }
}
