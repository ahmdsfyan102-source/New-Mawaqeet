package com.example.ui.screens.settings

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.local.*
import com.example.domain.calendar.HijriCalendar
import com.example.domain.format.FormatUtils
import com.example.platform.NotificationChannels
import com.example.platform.PermissionManager
import com.example.ui.components.MawaqeetCard
import com.example.ui.components.mawaqeetBottomClearance
import com.example.ui.theme.*

/** Reusable category sub-list page displaying all child items of a top-level Settings category. */
@Composable
internal fun CategorySubListPage(
    category: SettingsDestination,
    onSelect: (SettingsDestination) -> Unit,
    onBack: () -> Unit
) {
    val tokens = LocalMawaqeetTokens.current
    val items = remember(category) { SettingsDestination.childrenOf(category) }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = tokens.spacing.screenPadding),
        contentPadding = PaddingValues(top = 4.dp, bottom = mawaqeetBottomClearance(extra = 12.dp)),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item { SubPageHeader(category.titleAr, onBack) }
        items(items, key = { it.routeKey }) { dest ->
            MawaqeetCard(
                onClick = { onSelect(dest) },
                contentPadding = 14.dp,
                modifier = Modifier.fillMaxWidth().testTag("settings_sub_${dest.routeKey.lowercase()}")
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(tokens.gold.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(SettingsDestination.iconFor(dest), contentDescription = null, tint = tokens.goldText)
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(dest.titleAr, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        if (dest.subtitleAr.isNotBlank()) {
                            Text(dest.subtitleAr, style = MaterialTheme.typography.bodySmall, color = tokens.secondaryText)
                        }
                    }
                    Icon(Icons.Rounded.ChevronLeft, contentDescription = null, tint = tokens.secondaryText)
                }
            }
        }
    }
}

/** Focused Appearance & Themes page (Theme mode, Corners, Background, Card Style). */
@Composable
internal fun AppearanceOnlySubPage(
    settings: AppSettingsEntity,
    onUpdateSettings: ((AppSettingsEntity) -> AppSettingsEntity) -> Unit,
    onBack: () -> Unit
) {
    val tokens = LocalMawaqeetTokens.current
    var customHexInput by remember(settings.appBgColorHex) {
        mutableStateOf(settings.appBgColorHex.removePrefix("#").takeLast(6))
    }
    val parsedCustomColor = AppBackgroundPresets.parseHexOrNull(customHexInput)

    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = tokens.spacing.screenPadding),
        contentPadding = PaddingValues(bottom = mawaqeetBottomClearance(extra = 12.dp)),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item { SubPageHeader("المظهر والثيمات", onBack) }

        item {
            MawaqeetCard(borderColor = tokens.gold.copy(alpha = 0.5f)) {
                Text("معاينة فورية للمظهر والزوايا", style = MaterialTheme.typography.labelMedium, color = tokens.goldText)
                Text("الحمد لله رب العالمين — 05:30 ص", style = MaterialTheme.typography.titleLarge)
                Text("تُطبَّق تغييرات المظهر والخلفية والزوايا فوراً دون إعادة تشغيل.", style = MaterialTheme.typography.bodyMedium, color = tokens.secondaryText)
            }
        }

        item {
            MawaqeetCard {
                Text("نمط المظهر", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ThemeMode.entries.forEach { m ->
                        FilterChip(
                            selected = settings.themeMode == m.key,
                            onClick = { onUpdateSettings { it.copy(themeMode = m.key, isDarkMode = (m == ThemeMode.DARK)) } },
                            label = { Text(m.labelAr) },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        )
                    }
                }
            }
        }

        item {
            MawaqeetCard {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("استدارة الزوايا العامة", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "القيمة الحالية: ${settings.cornerRadiusDp.toInt()} dp",
                            style = MaterialTheme.typography.labelSmall,
                            color = tokens.secondaryText
                        )
                    }
                    TextButton(
                        onClick = { onUpdateSettings { it.copy(cornerRadiusDp = CornerTokens.DEFAULT_BASE_DP) } },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("settings_corner_radius_reset")
                    ) { Text("افتراضي") }
                }
                Slider(
                    value = settings.cornerRadiusDp.coerceIn(CornerTokens.MIN_BASE_DP, CornerTokens.MAX_BASE_DP),
                    onValueChange = { r -> onUpdateSettings { it.copy(cornerRadiusDp = r) } },
                    valueRange = CornerTokens.MIN_BASE_DP..CornerTokens.MAX_BASE_DP,
                    modifier = Modifier.fillMaxWidth().testTag("settings_corner_radius_slider")
                )
            }
        }

        item {
            MawaqeetCard {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text("خلفية التطبيق", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    TextButton(
                        onClick = { onUpdateSettings { it.copy(appBgMode = "DEFAULT", appBgColorHex = "") } },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) { Text("الافتراضي") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 4.dp)) {
                    listOf("DEFAULT" to "التدرج الأصلي", "PRESET" to "ألوان جاهزة", "CUSTOM" to "لون مخصص").forEach { (key, label) ->
                        FilterChip(
                            selected = settings.appBgMode == key,
                            onClick = { onUpdateSettings { it.copy(appBgMode = key) } },
                            label = { Text(label, maxLines = 1) },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        )
                    }
                }
                if (settings.appBgMode == "PRESET") {
                    val presetList = if (tokens.isDark) AppBackgroundPresets.darkPresets else AppBackgroundPresets.lightPresets
                    Spacer(Modifier.height(8.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(presetList, key = { it.key }) { preset ->
                            val selected = settings.appBgColorHex.equals(preset.hex, ignoreCase = true)
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(tokens.corners.small))
                                    .clickable {
                                        onUpdateSettings { it.copy(appBgMode = "PRESET", appBgColorHex = preset.hex) }
                                    }
                                    .padding(4.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(CircleShape)
                                        .background(preset.color)
                                        .border(if (selected) 2.5.dp else 1.dp, if (selected) tokens.gold else tokens.cardBorderColor, CircleShape)
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(preset.labelAr, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                            }
                        }
                    }
                } else if (settings.appBgMode == "CUSTOM") {
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(tokens.corners.small))
                                .background(parsedCustomColor ?: MaterialTheme.colorScheme.background)
                                .border(1.dp, tokens.cardBorderColor, RoundedCornerShape(tokens.corners.small))
                        )
                        OutlinedTextField(
                            value = customHexInput,
                            onValueChange = { raw ->
                                customHexInput = raw.filter { it.isDigit() || it.lowercaseChar() in 'a'..'f' }.take(6).uppercase()
                            },
                            label = { Text("كود اللون HEX (6 خانات)") },
                            prefix = { Text("#") },
                            singleLine = true,
                            isError = customHexInput.length == 6 && parsedCustomColor == null,
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            enabled = parsedCustomColor != null,
                            onClick = {
                                if (parsedCustomColor != null) {
                                    onUpdateSettings {
                                        it.copy(appBgMode = "CUSTOM", appBgColorHex = AppBackgroundPresets.toHex(parsedCustomColor))
                                    }
                                }
                            },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) { Text("تطبيق") }
                    }
                }
            }
        }

        item {
            MawaqeetCard {
                Text("نمط البطاقات (الزجاج والظلال الناعمة)", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    CardStyleMode.entries.forEach { cs ->
                        FilterChip(
                            selected = settings.cardStyle == cs.key,
                            onClick = { onUpdateSettings { it.copy(cardStyle = cs.key) } },
                            label = { Text(cs.labelAr) },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        )
                    }
                }
            }
        }
    }
}

/** Focused Fonts page with immediate apply across app & widgets. */
@Composable
internal fun FontsSubPage(
    settings: AppSettingsEntity,
    onSelectFontImmediate: (String) -> Unit,
    onBack: () -> Unit
) {
    val tokens = LocalMawaqeetTokens.current
    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = tokens.spacing.screenPadding),
        contentPadding = PaddingValues(bottom = mawaqeetBottomClearance(extra = 12.dp)),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item { SubPageHeader("الخطوط", onBack) }
        item {
            MawaqeetCard(borderColor = tokens.gold.copy(alpha = 0.5f)) {
                Text("معاينة الخط الحالي", style = MaterialTheme.typography.labelMedium, color = tokens.goldText)
                Text("إِنَّ الصَّلَاةَ كَانَتْ عَلَى الْمُؤْمِنِينَ كِتَابًا مَّوْقُوتًا", style = MaterialTheme.typography.titleMedium)
                Text("يُطبَّق الخط المختار فوراً على جميع شاشات التطبيق والويدجات دون إعادة تشغيل.", style = MaterialTheme.typography.bodySmall, color = tokens.secondaryText)
            }
        }
        item {
            MawaqeetCard {
                AppFontOption.entries.forEach { fontOpt ->
                    val active = settings.fontKey == fontOpt.key
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .clip(RoundedCornerShape(tokens.corners.small))
                            .background(if (active) tokens.selectedContainer else Color.Transparent)
                            .clickable { onSelectFontImmediate(fontOpt.key) }
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                            .testTag("settings_font_${fontOpt.key.lowercase()}"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(fontOpt.labelAr, style = MaterialTheme.typography.titleSmall.copy(fontFamily = fontOpt.roles.body))
                            Text("نموذج: سبحان الله وبحمده — 12:30", style = MaterialTheme.typography.bodySmall.copy(fontFamily = fontOpt.roles.body), color = tokens.secondaryText)
                        }
                        if (active) Icon(Icons.Rounded.CheckCircle, contentDescription = "محدد", tint = tokens.goldText)
                    }
                }
            }
        }
    }
}

/**
 * Focused Accessibility preferences page (text scale, high contrast, spacing, haptics)
 * with a clean link to system Accessibility permission status without duplicating Sakinah rules.
 */
@Composable
internal fun AccessibilityPrefsSubPage(
    settings: AppSettingsEntity,
    onUpdateSettings: ((AppSettingsEntity) -> AppSettingsEntity) -> Unit,
    onOpenPermissions: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val tokens = LocalMawaqeetTokens.current
    val accessGranted = remember(context) {
        PermissionManager.checkAll(context)
            .firstOrNull { it.spec.id == com.example.platform.PermissionId.ACCESSIBILITY }
            ?.state == com.example.platform.PermissionState.GRANTED
    }

    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = tokens.spacing.screenPadding),
        contentPadding = PaddingValues(bottom = mawaqeetBottomClearance(extra = 12.dp)),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item { SubPageHeader("إمكانية الوصول", onBack) }

        item {
            MawaqeetCard {
                Text("حجم النص", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextSizeMode.entries.forEach { tsz ->
                        FilterChip(
                            selected = settings.textSizeMode == tsz.key,
                            onClick = { onUpdateSettings { it.copy(textSizeMode = tsz.key) } },
                            label = { Text(tsz.labelAr, maxLines = 1) },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "ضبط دقيق: ${if (settings.textScaleDelta >= 0) "+" else ""}${(settings.textScaleDelta * 100).toInt()}%",
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.secondaryText
                )
                Slider(
                    value = settings.textScaleDelta,
                    onValueChange = { d -> onUpdateSettings { it.copy(textScaleDelta = d) } },
                    valueRange = -0.10f..0.20f
                )
            }
        }

        item {
            MawaqeetCard {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("وضع التباين العالي (WCAG)", style = MaterialTheme.typography.titleSmall)
                            Text("يعزز تباين النصوص والحدود ويقلل الشفافية لأقصى وضوح.", style = MaterialTheme.typography.labelSmall, color = tokens.secondaryText)
                        }
                        Switch(checked = settings.highContrast, onCheckedChange = { onUpdateSettings { s -> s.copy(highContrast = it) } })
                    }
                    HorizontalDivider(color = tokens.cardBorderColor)
                    Text("التباعد والهوامش", style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        SpacingMode.entries.forEach { sp ->
                            FilterChip(
                                selected = settings.spacingMode == sp.key,
                                onClick = { onUpdateSettings { it.copy(spacingMode = sp.key) } },
                                label = { Text(sp.labelAr) },
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                            )
                        }
                    }
                    HorizontalDivider(color = tokens.cardBorderColor)
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text("الاهتزاز اللمسي داخل الواجهة", modifier = Modifier.weight(1f))
                        Switch(checked = settings.hapticsEnabled, onCheckedChange = { onUpdateSettings { s -> s.copy(hapticsEnabled = it) } })
                    }
                }
            }
        }

        item {
            MawaqeetCard {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("خدمة إمكانية الوصول في النظام", style = MaterialTheme.typography.titleSmall)
                        Text(
                            if (accessGranted) "مفعّلة حالياً في إعدادات أندرويد." else "غير مفعّلة (تُستخدم اختيارياً لميزات سكينة).",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (accessGranted) tokens.successColor else tokens.secondaryText
                        )
                    }
                    OutlinedButton(onClick = onOpenPermissions, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text("إدارة")
                    }
                }
            }
        }
    }
}

/** Focused Date Settings page (primary calendar system + date format pattern). */
@Composable
internal fun DateSettingsSubPage(
    settings: AppSettingsEntity,
    onUpdateSettings: ((AppSettingsEntity) -> AppSettingsEntity) -> Unit,
    onBack: () -> Unit
) {
    val tokens = LocalMawaqeetTokens.current
    val formats = listOf(
        "d MMMM yyyy" to "اليوم الشهر السنة (مثال: 15 رمضان 1447)",
        "dd/MM/yyyy" to "رقمي قصير (15/09/1447)",
        "EEEE, d MMMM yyyy" to "مع اسم اليوم (الجمعة، 15 رمضان 1447)"
    )

    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = tokens.spacing.screenPadding),
        contentPadding = PaddingValues(bottom = mawaqeetBottomClearance(extra = 12.dp)),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item { SubPageHeader("إعدادات التاريخ", onBack) }
        item {
            MawaqeetCard {
                Text("التقويم الأساسي المعروض أولاً", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                    FilterChip(
                        selected = settings.primaryCalendarSystem == "HIJRI",
                        onClick = { onUpdateSettings { it.copy(primaryCalendarSystem = "HIJRI") } },
                        label = { Text("الهجري أولاً") },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    )
                    FilterChip(
                        selected = settings.primaryCalendarSystem == "GREGORIAN",
                        onClick = { onUpdateSettings { it.copy(primaryCalendarSystem = "GREGORIAN") } },
                        label = { Text("الميلادي أولاً") },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    )
                }
            }
        }
        item {
            MawaqeetCard {
                Text("نمط عرض التاريخ", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(6.dp))
                formats.forEach { (pattern, desc) ->
                    val selected = settings.dateFormatPattern == pattern
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(tokens.corners.small))
                            .background(if (selected) tokens.selectedContainer else Color.Transparent)
                            .clickable { onUpdateSettings { it.copy(dateFormatPattern = pattern) } }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(pattern, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text(desc, style = MaterialTheme.typography.labelSmall, color = tokens.secondaryText)
                        }
                        if (selected) Icon(Icons.Rounded.CheckCircle, contentDescription = "محدد", tint = tokens.goldText)
                    }
                }
            }
        }
    }
}

/** Focused Hijri Calendar settings page (-1 / 0 / +1 offset + live today preview). */
@Composable
internal fun HijriCalendarSubPage(
    settings: AppSettingsEntity,
    onUpdateSettings: ((AppSettingsEntity) -> AppSettingsEntity) -> Unit,
    onBack: () -> Unit
) {
    val tokens = LocalMawaqeetTokens.current
    val previewHijri = remember(settings.timeZoneId, settings.hijriOffset) {
        HijriCalendar.fromEpochMillis(System.currentTimeMillis(), settings.timeZoneId, settings.hijriOffset).formattedAr()
    }
    val todayGreg = remember(settings.timeZoneId) {
        FormatUtils.formatDateShortAr(System.currentTimeMillis(), settings.timeZoneId)
    }

    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = tokens.spacing.screenPadding),
        contentPadding = PaddingValues(bottom = mawaqeetBottomClearance(extra = 12.dp)),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item { SubPageHeader("التقويم الهجري", onBack) }
        item {
            MawaqeetCard(borderColor = tokens.gold.copy(alpha = 0.5f)) {
                Text("معاينة تاريخ اليوم بعد التعديل", style = MaterialTheme.typography.labelMedium, color = tokens.goldText)
                Text(previewHijri, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text("الميلادي الموافق: $todayGreg", style = MaterialTheme.typography.bodySmall, color = tokens.secondaryText)
            }
        }
        item {
            MawaqeetCard {
                Text(
                    "تعديل التاريخ الهجري: ${if (settings.hijriOffset > 0) "+" else ""}${settings.hijriOffset} يوم",
                    style = MaterialTheme.typography.titleSmall
                )
                Text(
                    "يُستخدم هذا التعديل لمواءمة رؤية الهلال المحلية وينطبق فوراً على التطبيق والويدجات والتقويم.",
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.secondaryText
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(-1 to "-1 يوم", 0 to "تلقائي (0)", 1 to "+1 يوم").forEach { (off, label) ->
                        FilterChip(
                            selected = settings.hijriOffset == off,
                            onClick = { onUpdateSettings { it.copy(hijriOffset = off) } },
                            label = { Text(label, maxLines = 1) },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        )
                    }
                }
            }
        }
    }
}

/** Focused Calendar Preferences page. */
@Composable
internal fun CalendarPrefsSubPage(
    settings: AppSettingsEntity,
    onUpdateSettings: ((AppSettingsEntity) -> AppSettingsEntity) -> Unit,
    onBack: () -> Unit
) {
    val tokens = LocalMawaqeetTokens.current

    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = tokens.spacing.screenPadding),
        contentPadding = PaddingValues(bottom = mawaqeetBottomClearance(extra = 12.dp)),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item { SubPageHeader("تفضيلات التقويم", onBack) }

        item {
            MawaqeetCard {
                Text("بداية الأسبوع", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 6.dp)) {
                    listOf(6 to "السبت", 7 to "الأحد", 1 to "الإثنين").forEach { (d, lbl) ->
                        FilterChip(
                            selected = settings.weekStartDay == d,
                            onClick = { onUpdateSettings { it.copy(weekStartDay = d) } },
                            label = { Text(lbl) },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text("التقويم الافتراضي عند الفتح", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                    FilterChip(
                        selected = settings.defaultCalendarType == 0,
                        onClick = { onUpdateSettings { it.copy(defaultCalendarType = 0) } },
                        label = { Text("التقويم التقليدي") },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    )
                    FilterChip(
                        selected = settings.defaultCalendarType == 1,
                        onClick = { onUpdateSettings { it.copy(defaultCalendarType = 1) } },
                        label = { Text("الكتل الزمنية") },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    )
                }
                Spacer(Modifier.height(10.dp))
                Text("العرض الافتراضي للتقويم التقليدي", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 4.dp)) {
                    listOf("DAY" to "يوم", "WEEK" to "أسبوع", "MONTH" to "شهر", "YEAR" to "سنة").forEach { (k, lbl) ->
                        FilterChip(
                            selected = settings.traditionalCalendarView == k,
                            onClick = { onUpdateSettings { it.copy(traditionalCalendarView = k) } },
                            label = { Text(lbl, maxLines = 1) },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        )
                    }
                }
            }
        }

        item {
            MawaqeetCard {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("إظهار المناسبات الدينية", style = MaterialTheme.typography.titleSmall)
                            Text("يعرض رمضان والعيدين ويوم عرفة وعاشوراء داخل التقويم.", style = MaterialTheme.typography.labelSmall, color = tokens.secondaryText)
                        }
                        Switch(
                            checked = settings.showReligiousOccasions,
                            onCheckedChange = { onUpdateSettings { s -> s.copy(showReligiousOccasions = it) } }
                        )
                    }
                    HorizontalDivider(color = tokens.cardBorderColor)
                    Text("الاحتفاظ بسجل المواعيد السابقة", style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("RETAIN_ALL" to "الاحتفاظ بالكل", "AUTO_DELETE" to "حذف تلقائي", "MANUAL" to "يدوي").forEach { (k, lbl) ->
                            FilterChip(
                                selected = settings.calendarPastRetentionMode == k,
                                onClick = { onUpdateSettings { it.copy(calendarPastRetentionMode = k) } },
                                label = { Text(lbl, maxLines = 1) },
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                            )
                        }
                    }
                    if (settings.calendarPastRetentionMode == "AUTO_DELETE") {
                        Text("مدة الاحتفاظ: ${settings.calendarPastRetentionDays} يوماً", style = MaterialTheme.typography.labelSmall, color = tokens.secondaryText)
                        Slider(
                            value = settings.calendarPastRetentionDays.toFloat().coerceIn(7f, 365f),
                            onValueChange = { d -> onUpdateSettings { it.copy(calendarPastRetentionDays = d.toInt()) } },
                            valueRange = 7f..365f
                        )
                    }
                }
            }
        }
    }
}

/** Utility for safely opening Android system app notification or specific channel settings (API 26+). */
internal fun openAndroidNotificationSettings(context: android.content.Context, channelId: String? = null) {
    val intent = if (channelId != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            putExtra(Settings.EXTRA_CHANNEL_ID, channelId)
        }
    } else {
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        }
    }
    runCatching { context.startActivity(intent) }.onFailure {
        val fallback = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
        runCatching { context.startActivity(fallback) }
    }
}

internal fun channelIdForNotificationGroup(groupKey: String): String = when (groupKey.uppercase()) {
    "PRAYER" -> NotificationChannels.PRAYER
    "ADHKAR" -> NotificationChannels.ADHKAR
    "APPOINTMENTS" -> NotificationChannels.APPOINTMENTS
    "OCCASIONS" -> NotificationChannels.OCCASIONS
    "MEDICATION" -> NotificationChannels.MEDICATION
    "FINANCIAL" -> NotificationChannels.FINANCIAL
    "STUDY" -> NotificationChannels.STUDY
    "TRAVEL" -> NotificationChannels.TRAVEL
    "TASKS" -> NotificationChannels.TASKS
    "NOTES" -> NotificationChannels.NOTES
    "SAKINAH" -> NotificationChannels.SAKINAH
    else -> NotificationChannels.APPOINTMENTS
}
