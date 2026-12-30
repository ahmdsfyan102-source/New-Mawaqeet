package com.example.ui.screens.settings

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.Image
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import com.example.R
import com.example.data.local.*
import com.example.domain.home.CarouselCategory
import com.example.domain.prayer.CalculationMethod
import com.example.domain.prayer.Madhhab
import com.example.platform.AudioPreviewPlayer
import com.example.platform.ReminderScheduler
import com.example.platform.ShakeDetector
import com.example.platform.ShakePolicy
import com.example.ui.components.CircularTimePickerDialog
import com.example.ui.components.MawaqeetCard
import com.example.ui.components.MawaqeetSearchField
import com.example.ui.components.SoundPickerField
import com.example.ui.components.mawaqeetBottomClearance
import com.example.ui.screens.home.HomeAndNavRegistry
import com.example.ui.theme.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.TimeZone

private data class SettingsCardDef(
    val id: String,
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val searchKeywords: List<String>
)

private val thirteenCards = listOf(
    SettingsCardDef("support", "1. الدعم والمساعدة", "قنوات التواصل الرسمية (بدون تقارير سحابية)", Icons.Rounded.SupportAgent, listOf("دعم", "مساعدة", "تواصل", "تيليجرام", "telegram", "support")),
    SettingsCardDef("appearance", "2. المظهر والخطوط وإمكانية الوصول", "السمة، التباين العالي، الخطوط الفورية، حجم النص، التباعد", Icons.Rounded.Palette, listOf("مظهر", "لون", "تغيير لون", "ثيم", "ليلي", "نهاري", "داكن", "خط", "خطوط", "تكبير الكلام", "تصغير", "حجم النص", "تباين", "تباعد", "زجاجي", "ظلال", "إمكانية الوصول")),
    SettingsCardDef("time_date", "3. الوقت والتاريخ والتقويم", "12/24 ساعة، الهجري والميلادي، تعديل التاريخ، المدن (GeoNames)", Icons.Rounded.Schedule, listOf("وقت", "ساعة", "الساعة", "تاريخ", "تقويم", "هجري", "ميلادي", "مدينة", "موقع", "منطقة زمنية", "بداية الأسبوع", "حساب", "مذهب", "تعديل")),
    SettingsCardDef("notifications", "4. الإشعارات والتنبيهات", "المفتاح العام، 10 مجموعات تنبيه، أوقات الهدوء، الخصوصية", Icons.Rounded.Notifications, listOf("إشعار", "تنبيه", "اشعارات", "هدوء", "إخفاء المحتوى", "مجموعات")),
    SettingsCardDef("sound", "5. الصوت والاهتزاز", "تفعيل الصوت والاهتزاز، مستوى الصوت، التجربة", Icons.Rounded.VolumeUp, listOf("صوت", "اهتزاز", "نغمة", "أذان", "مستوى الصوت", "كتم")),
    SettingsCardDef("home_nav", "6. الرئيسية والتنقل", "تخطيط الشبكة، ترتيب الأقسام التسعة، الشريط السفلي (4-6)", Icons.Rounded.DashboardCustomize, listOf("رئيسية", "ترتيب", "شبكة", "أقسام", "شريط سفلي", "تنقل", "عمودين", "ثلاثة")),
    SettingsCardDef("widgets", "7. الويدجات", "3 تصاميم حقيقية مع معاينة مباشرة، الشفافية، اللون", Icons.Rounded.Widgets, listOf("ويدجت", "widget", "شاشة رئيسية", "شفافية", "تصميم")),
    SettingsCardDef("permissions", "8. الصلاحيات والأذونات", "إدارة صلاحيات سكينة والاستمرارية والجدولة والمزايا الإضافية", Icons.Rounded.AdminPanelSettings, listOf("إذن", "أذونات", "صلاحية", "صلاحيات", "موقع", "ظهور", "بطارية", "سكينة")),
    SettingsCardDef("privacy_lock", "9. قفل التطبيق والخصوصية", "رمز PIN محلي، القفل عند الخلفية، إخفاء التطبيق في الأخيرة", Icons.Rounded.Lock, listOf("قفل", "خصوصية", "رمز", "pin", "بصمة", "تطبيقات حديثة", "حماية", "أمان")),
    SettingsCardDef("backup", "10. النسخ الاحتياطي والاستعادة", "نسخ محلي (SAF)، تشفير اختياري، فحص واستعادة", Icons.Rounded.Backup, listOf("نسخ", "احتياطي", "استعادة", "تشفير", "ملف", "backup", "restore")),
    SettingsCardDef("trash", "11. سلة المهملات والبيانات المحذوفة", "الملاحظات والمهام والرحلات المحذوفة واستعادتها", Icons.Rounded.DeleteSweep, listOf("سلة", "مهملات", "محذوف", "استرجاع", "trash")),
    SettingsCardDef("reset", "12. إعادة الضبط", "3 مستويات آمنة تحافظ على النسخ الاحتياطية الخارجية", Icons.Rounded.RestartAlt, listOf("ضبط", "مصنع", "مسح", "تصفير", "إعادة", "reset")),
    SettingsCardDef("about", "13. حول مواقيت", "الإصدار 1.0.0، حجم البيانات المحلية، مسح الذاكرة المؤقتة", Icons.Rounded.Info, listOf("حول", "إصدار", "معلومات", "بيانات", "كاش", "مساحة"))
)

private const val REQUIRED_SETTINGS_FOOTER = "صممه الفقير إلى عفو ربه سفيان بن أحمد بن شمس الدين"

/**
 * Complete 13-card Settings hub with smart intent-aware Arabic search, immediate font/scale/contrast
 * application (Prompt 2 override — zero restart required), Room GeoNames city search, and the
 * exact required footer placed on the Settings Home page (NOT inside About).
 */
@Composable
fun SettingsScreen(
    settings: AppSettingsEntity,
    notificationGroups: List<NotificationGroupEntity>,
    notes: List<NoteEntity>,
    tasks: List<TaskEntity>,
    trashedTrips: List<TripEntity>,
    backupHistory: List<BackupMetadataEntity>,
    db: MawaqeetDatabase,
    onSelectFontImmediate: (String) -> Unit,
    onUpdateSettings: ((AppSettingsEntity) -> AppSettingsEntity) -> Unit,
    onSearchCities: suspend (String) -> List<GeoPlaceEntity>,
    onResolveTimeZone: suspend (Double, Double, String) -> String,
    onUpsertNotificationGroup: (NotificationGroupEntity) -> Unit,
    onRecordBackupMetadata: (BackupMetadataEntity) -> Unit,
    onRestoreNotes: (List<Long>) -> Unit,
    onDeleteNotePermanent: (NoteEntity) -> Unit,
    onRestoreTask: (TaskEntity) -> Unit,
    onDeleteTaskPermanent: (TaskEntity) -> Unit,
    onRestoreTrip: (TripEntity, Boolean) -> Unit,
    onDeleteTripPermanent: (TripEntity, Boolean, Boolean) -> Unit,
    onResetSettingsOnly: () -> Unit,
    onFullResetPreservingBackups: () -> Unit,
    customSounds: List<CustomSoundEntity> = emptyList(),
    onAddCustomSound: (CustomSoundEntity) -> Unit = {},
    onRemoveCustomSound: (CustomSoundEntity) -> Unit = {},
    quietHoursPeriods: List<QuietHoursPeriodEntity> = emptyList(),
    onUpsertQuietHoursPeriod: (QuietHoursPeriodEntity) -> Unit = {},
    onDeleteQuietHoursPeriod: (QuietHoursPeriodEntity) -> Unit = {}
) {
    val tokens = LocalMawaqeetTokens.current
    var activeSubPage by remember { mutableStateOf<String?>(null) }
    var searchQuery by remember { mutableStateOf("") }

    if (activeSubPage != null) {
        BackHandler { activeSubPage = null }
        when (activeSubPage) {
            "support" -> SupportSubPage(settings, onBack = { activeSubPage = null })
            "appearance" -> AppearanceSubPage(settings, onSelectFontImmediate, onUpdateSettings, onBack = { activeSubPage = null })
            "time_date" -> TimeAndGeoSubPage(settings, onUpdateSettings, onSearchCities, onResolveTimeZone, onBack = { activeSubPage = null })
            "notifications" -> NotificationsSubPage(
                settings = settings,
                groups = notificationGroups,
                quietHoursPeriods = quietHoursPeriods,
                onUpsertQuietHoursPeriod = onUpsertQuietHoursPeriod,
                onDeleteQuietHoursPeriod = onDeleteQuietHoursPeriod,
                onUpdateSettings = onUpdateSettings,
                onUpsertGroup = onUpsertNotificationGroup,
                onBack = { activeSubPage = null }
            )
            "sound" -> SoundSubPage(settings, customSounds, onUpdateSettings, onAddCustomSound, onRemoveCustomSound, onBack = { activeSubPage = null })
            "home_nav" -> HomeAndNavSubPage(settings, onUpdateSettings, onBack = { activeSubPage = null })
            "widgets" -> WidgetsSubPage(settings, onUpdateSettings, onBack = { activeSubPage = null })
            "permissions" -> PermissionsSubPage(onBack = { activeSubPage = null })
            "privacy_lock" -> PrivacyLockSubPage(settings, onUpdateSettings, onBack = { activeSubPage = null })
            "backup" -> BackupSubPage(settings, backupHistory, db, onUpdateSettings, onRecordBackupMetadata, onBack = { activeSubPage = null })
            "trash" -> TrashHubScreen(
                notes = notes,
                tasks = tasks,
                trashedTrips = trashedTrips,
                onRestoreNotes = onRestoreNotes,
                onDeleteNotePermanent = onDeleteNotePermanent,
                onRestoreTask = onRestoreTask,
                onDeleteTaskPermanent = onDeleteTaskPermanent,
                onRestoreTrip = onRestoreTrip,
                onDeleteTripPermanent = onDeleteTripPermanent,
                onBack = { activeSubPage = null }
            )
            "reset" -> ResetSubPage(onResetSettingsOnly, onFullResetPreservingBackups, onBack = { activeSubPage = null })
            "about" -> AboutSubPage(settings, onBack = { activeSubPage = null })
        }
        return
    }

    val filteredCards = remember(searchQuery) {
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) thirteenCards
        else thirteenCards.filter { c ->
            c.title.lowercase().contains(q) ||
                c.subtitle.lowercase().contains(q) ||
                c.searchKeywords.any { kw -> kw.lowercase().contains(q) || q.contains(kw.lowercase()) }
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = tokens.spacing.screenPadding),
        contentPadding = PaddingValues(top = 6.dp, bottom = mawaqeetBottomClearance(extra = 12.dp)),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Unified single-line rounded-rectangle search field
        item {
            MawaqeetSearchField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = "ابحث في الإعدادات (مثل: تكبير الكلام، صوت، قفل، نسخ)...",
                modifier = Modifier.fillMaxWidth().testTag("settings_search_input")
            )
        }

        if (filteredCards.isEmpty()) {
            item {
                MawaqeetCard {
                    Text("لا توجد إعدادات مطابقة لبحثك.", style = MaterialTheme.typography.bodyMedium, color = tokens.secondaryText)
                }
            }
        } else {
            items(filteredCards, key = { it.id }) { card ->
                MawaqeetCard(
                    onClick = { activeSubPage = card.id },
                    contentPadding = 14.dp,
                    modifier = Modifier.fillMaxWidth().testTag("settings_card_${card.id}")
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(tokens.gold.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(card.icon, contentDescription = null, tint = tokens.goldText)
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(card.title, style = MaterialTheme.typography.titleSmall)
                            Text(card.subtitle, style = MaterialTheme.typography.bodySmall, color = tokens.secondaryText)
                        }
                        Icon(Icons.Rounded.ChevronLeft, contentDescription = null, tint = tokens.secondaryText)
                    }
                }
            }
        }

        // Exact required footer on general Settings Home page (NOT inside About)
        item {
            Spacer(Modifier.height(10.dp))
            Text(
                text = REQUIRED_SETTINGS_FOOTER,
                style = MaterialTheme.typography.bodySmall,
                color = tokens.goldText,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp).testTag("settings_required_footer")
            )
        }
    }
}

@Composable
internal fun SubPageHeader(title: String, onBack: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
        IconButton(onClick = onBack) { Icon(Icons.Rounded.ChevronRight, contentDescription = "رجوع") }
        Text(title, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun SupportSubPage(settings: AppSettingsEntity, onBack: () -> Unit) {
    val tokens = LocalMawaqeetTokens.current
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = tokens.spacing.screenPadding), contentPadding = PaddingValues(bottom = mawaqeetBottomClearance(extra = 12.dp)), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { SubPageHeader("الدعم والمساعدة", onBack) }
        item {
            MawaqeetCard {
                Text("مواقيت تطبيق محلي بالكامل بدون حسابات أو تقارير أخطاء سحابية.", style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(8.dp))
                Text(
                    if (settings.supportTelegramUrl.isBlank()) "لم يُضبط رابط تيليجرام رسمي بعد."
                    else "قناة الدعم: ${settings.supportTelegramUrl}",
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.secondaryText
                )
            }
        }
    }
}

@Composable
private fun AppearanceSubPage(
    settings: AppSettingsEntity,
    onSelectFontImmediate: (String) -> Unit,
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
        item { SubPageHeader("المظهر والخطوط وإمكانية الوصول", onBack) }

        // Live preview card
        item {
            MawaqeetCard(borderColor = tokens.gold.copy(alpha = 0.5f)) {
                Text("معاينة فورية للمظهر والخط والزوايا", style = MaterialTheme.typography.labelMedium, color = tokens.goldText)
                Text("الحمد لله رب العالمين — 05:30 ص", style = MaterialTheme.typography.titleLarge)
                Text("تُطبَّق تغييرات المظهر والخط وحجم النص وزوايا العناصر والخلفية فوراً دون إعادة تشغيل.", style = MaterialTheme.typography.bodyMedium, color = tokens.secondaryText)
            }
        }

        // Theme Mode (Light / Dark / System)
        item {
            MawaqeetCard {
                Text("نمط المظهر", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ThemeMode.entries.forEach { m ->
                        val active = settings.themeMode == m.key
                        FilterChip(
                            selected = active,
                            onClick = { onUpdateSettings { it.copy(themeMode = m.key, isDarkMode = (m == ThemeMode.DARK)) } },
                            label = { Text(m.labelAr) },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        )
                    }
                }
            }
        }

        // Global Corner Radius continuous slider + Reset
        item {
            MawaqeetCard {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("استدارة الزوايا العامة", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "تنطبق فوراً على البطاقات والأزرار وحقول البحث والنوافذ (القيمة الحالية: ${settings.cornerRadiusDp.toInt()} dp).",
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

        // Application Background (Default gradient / Presets / Custom solid hex)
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
                    Text(
                        if (tokens.isDark) "درجات ليلية متناسقة:" else "درجات نهارية متناسقة:",
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.secondaryText
                    )
                    Spacer(Modifier.height(6.dp))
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

        // Card Style & High Contrast
        item {
            MawaqeetCard {
                Text("نمط البطاقات", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    CardStyleMode.entries.forEach { cs ->
                        FilterChip(selected = settings.cardStyle == cs.key, onClick = { onUpdateSettings { it.copy(cardStyle = cs.key) } }, label = { Text(cs.labelAr) }, modifier = Modifier.weight(1f).heightIn(min = 48.dp))
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("وضع التباين العالي (WCAG)", style = MaterialTheme.typography.titleSmall)
                        Text("يعزز تباين النصوص والحدود ويقلل الشفافية لأقصى وضوح.", style = MaterialTheme.typography.labelSmall, color = tokens.secondaryText)
                    }
                    Switch(checked = settings.highContrast, onCheckedChange = { onUpdateSettings { s -> s.copy(highContrast = it) } })
                }
            }
        }

        // Immediate Fonts with honest availability notice for unbundled slots (e.g. Thmanyah)
        item {
            MawaqeetCard {
                Text("الخط العربي (يُطبَّق فوراً)", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(6.dp))
                AppFontOption.entries.forEach { fontOpt ->
                    val active = settings.fontKey == fontOpt.key
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(tokens.corners.small))
                            .background(if (active) tokens.selectedContainer else androidx.compose.ui.graphics.Color.Transparent)
                            .clickable { onSelectFontImmediate(fontOpt.key) }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(fontOpt.labelAr, style = MaterialTheme.typography.bodyMedium.copy(fontFamily = fontOpt.roles.body))
                        }
                        if (active) Icon(Icons.Rounded.CheckCircle, contentDescription = "محدد", tint = tokens.goldText)
                    }
                }
            }
        }

        // Text Size presets + fine slider
        item {
            MawaqeetCard {
                Text("حجم النص", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextSizeMode.entries.forEach { tsz ->
                        FilterChip(selected = settings.textSizeMode == tsz.key, onClick = { onUpdateSettings { it.copy(textSizeMode = tsz.key) } }, label = { Text(tsz.labelAr, maxLines = 1) }, modifier = Modifier.weight(1f).heightIn(min = 48.dp))
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text("ضبط دقيق: ${if (settings.textScaleDelta >= 0) "+" else ""}${(settings.textScaleDelta * 100).toInt()}%", style = MaterialTheme.typography.labelSmall, color = tokens.secondaryText)
                Slider(
                    value = settings.textScaleDelta,
                    onValueChange = { d -> onUpdateSettings { it.copy(textScaleDelta = d) } },
                    valueRange = -0.10f..0.20f
                )
            }
        }

        // Spacing + Reset Appearance
        item {
            MawaqeetCard {
                Text("التباعد والهوامش", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SpacingMode.entries.forEach { sp ->
                        FilterChip(selected = settings.spacingMode == sp.key, onClick = { onUpdateSettings { it.copy(spacingMode = sp.key) } }, label = { Text(sp.labelAr) }, modifier = Modifier.weight(1f).heightIn(min = 48.dp))
                    }
                }
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = {
                        onUpdateSettings {
                            it.copy(
                                themeMode = "LIGHT", isDarkMode = false, highContrast = false,
                                cardStyle = "SOFT_SHADOWS", cornerRadiusDp = CornerTokens.DEFAULT_BASE_DP,
                                appBgMode = "DEFAULT", appBgColorHex = "",
                                fontKey = "THMANYAH", textSizeMode = "MEDIUM",
                                textScaleDelta = 0f, spacingMode = "BALANCED"
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                ) { Text("إعادة ضبط المظهر فقط") }
            }
        }
    }
}

@Composable
private fun TimeAndGeoSubPage(
    settings: AppSettingsEntity,
    onUpdateSettings: ((AppSettingsEntity) -> AppSettingsEntity) -> Unit,
    onSearchCities: suspend (String) -> List<GeoPlaceEntity>,
    onResolveTimeZone: suspend (Double, Double, String) -> String,
    onBack: () -> Unit
) {
    val tokens = LocalMawaqeetTokens.current
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var backgroundLocationGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_BACKGROUND_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
        )
    }
    var locationPermissionMessage by remember { mutableStateOf<String?>(null) }
    var showBackgroundLocationDialog by remember { mutableStateOf(false) }
    var pendingAutoEnableAfterForegroundGrant by remember { mutableStateOf(false) }
    var waitingForBackgroundPermissionReturn by remember { mutableStateOf(false) }

    var isLocatingNow by remember { mutableStateOf(false) }
    var locationStatusIsError by remember { mutableStateOf(false) }
    val settingsScope = rememberCoroutineScope()

    fun detectCurrentLocationNow() {
        isLocatingNow = true
        locationStatusIsError = false
        locationPermissionMessage = "جارٍ تحديد موقعك من GPS أو الشبكة..."
        com.example.platform.LocationTrackingManager.requestBestConsistentLocationWithStatus(context) { result ->
            val loc = result.locationOrNull
            if (loc == null) {
                isLocatingNow = false
                locationStatusIsError = true
                locationPermissionMessage = result.messageAr()
                return@requestBestConsistentLocationWithStatus
            }
            settingsScope.launch {
                val proc = runCatching {
                    com.example.platform.LocationUpdateProcessor.process(
                        context = context.applicationContext,
                        location = loc,
                        foregroundRefresh = true
                    )
                }.getOrNull()
                isLocatingNow = false
                when (proc) {
                    is com.example.platform.LocationProcessResult.UpdatedCity -> {
                        locationStatusIsError = false
                        locationPermissionMessage = "تم تحديث المدينة: ${proc.cityName} • ${proc.timeZoneId}"
                    }
                    is com.example.platform.LocationProcessResult.UpdatedCoordinatesOnly -> {
                        locationStatusIsError = false
                        locationPermissionMessage = "تم حفظ الإحداثيات والمنطقة الزمنية (${proc.timeZoneId})، ولم يُعثر على مدينة قريبة في القاعدة المحلية."
                    }
                    is com.example.platform.LocationProcessResult.Unchanged -> {
                        locationStatusIsError = false
                        locationPermissionMessage = "الموقع الحالي مطابق لآخر موقع محفوظ (دقة ~${loc.accuracy.toInt()} م)."
                    }
                    is com.example.platform.LocationProcessResult.IgnoredDisabledOrPinned -> {
                        locationStatusIsError = true
                        locationPermissionMessage = "التحديث التلقائي متوقف لأن المدينة مثبتة يدوياً أو GPS غير مفعّل."
                    }
                    else -> {
                        locationStatusIsError = true
                        locationPermissionMessage = "تعذر اعتماد الموقع الحالي. تم الاحتفاظ بآخر موقع صالح."
                    }
                }
            }
        }
    }

    val foregroundLocationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val granted = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted) {
            locationPermissionMessage = null
            locationStatusIsError = false
            onUpdateSettings {
                it.copy(gpsEnabled = true)
            }
            if (pendingAutoEnableAfterForegroundGrant && !backgroundLocationGranted) {
                waitingForBackgroundPermissionReturn = true
                showBackgroundLocationDialog = true
            } else if (!pendingAutoEnableAfterForegroundGrant && !settings.locationPinned) {
                detectCurrentLocationNow()
            }
        } else {
            locationStatusIsError = true
            locationPermissionMessage = "لم يُمنح إذن الموقع؛ سيحتفظ التطبيق بآخر مدينة صالحة."
        }
        pendingAutoEnableAfterForegroundGrant = false
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val granted = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.ACCESS_BACKGROUND_LOCATION
                ) == PackageManager.PERMISSION_GRANTED
                backgroundLocationGranted = granted
                if (granted && waitingForBackgroundPermissionReturn) {
                    waitingForBackgroundPermissionReturn = false
                    onUpdateSettings {
                        it.copy(gpsEnabled = true, autoCityUpdateEnabled = true)
                    }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    if (showBackgroundLocationDialog) {
        AlertDialog(
            onDismissRequest = {
                showBackgroundLocationDialog = false
                waitingForBackgroundPermissionReturn = false
            },
            title = { Text("السماح بتحديث الموقع في الخلفية") },
            text = {
                Text(
                    "لرصد الانتقال بين المدن أثناء إغلاق التطبيق، افتح أذونات مواقيت واختر السماح بالموقع طوال الوقت. " +
                        "يستخدم التطبيق تحديثات منخفضة التكرار، وقد يؤخر Android بعض التحديثات لتقليل استهلاك البطارية."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showBackgroundLocationDialog = false
                    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                        data = Uri.parse("package:${context.packageName}")
                    }
                    context.startActivity(intent)
                }) { Text("فتح إعدادات التطبيق") }
            },
            dismissButton = {
                TextButton(onClick = {
                    showBackgroundLocationDialog = false
                    waitingForBackgroundPermissionReturn = false
                }) { Text("ليس الآن") }
            }
        )
    }

    var cityQuery by remember { mutableStateOf("") }
    var cityResults by remember { mutableStateOf<List<GeoPlaceEntity>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var citySearchError by remember { mutableStateOf<String?>(null) }
    var citySearchRetry by remember { mutableIntStateOf(0) }
    var timeZoneQuery by remember { mutableStateOf("") }
    val timeZones = remember { TimeZone.getAvailableIDs().toList().sorted() }
    val filteredTimeZones = remember(timeZones, timeZoneQuery, settings.timeZoneId) {
        val query = timeZoneQuery.trim()
        if (query.isBlank()) {
            (listOf(settings.timeZoneId) +
                timeZones.filter { it.startsWith(settings.timeZoneId.substringBefore('/'), ignoreCase = true) })
                .distinct().take(12)
        } else {
            timeZones.filter { it.contains(query, ignoreCase = true) }.take(15)
        }
    }
    val scope = rememberCoroutineScope()

    val geoImporting by GeoNamesStore.isPreparing.collectAsStateWithLifecycle()

    LaunchedEffect(cityQuery, citySearchRetry) {
        searching = true
        citySearchError = null
        try {
            if (cityQuery.isNotBlank()) delay(180L)
            cityResults = onSearchCities(cityQuery)
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            throw cancel
        } catch (error: Exception) {
            cityResults = emptyList()
            citySearchError = error.localizedMessage ?: "تعذر تجهيز قاعدة المدن المحلية."
        } finally {
            searching = false
        }
    }

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = tokens.spacing.screenPadding), contentPadding = PaddingValues(bottom = mawaqeetBottomClearance(extra = 12.dp)), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { SubPageHeader("الوقت والتاريخ والتقويم والموقع", onBack) }

        item {
            MawaqeetCard {
                Text("نظام الساعة والتاريخ الأساسي", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                    FilterChip(selected = !settings.use24Hour, onClick = { onUpdateSettings { it.copy(use24Hour = false) } }, label = { Text("12 ساعة") }, modifier = Modifier.weight(1f).heightIn(min = 48.dp))
                    FilterChip(selected = settings.use24Hour, onClick = { onUpdateSettings { it.copy(use24Hour = true) } }, label = { Text("24 ساعة") }, modifier = Modifier.weight(1f).heightIn(min = 48.dp))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                    FilterChip(selected = settings.primaryCalendarSystem == "HIJRI", onClick = { onUpdateSettings { it.copy(primaryCalendarSystem = "HIJRI") } }, label = { Text("الهجري أولاً") }, modifier = Modifier.weight(1f).heightIn(min = 48.dp))
                    FilterChip(selected = settings.primaryCalendarSystem == "GREGORIAN", onClick = { onUpdateSettings { it.copy(primaryCalendarSystem = "GREGORIAN") } }, label = { Text("الميلادي أولاً") }, modifier = Modifier.weight(1f).heightIn(min = 48.dp))
                }
                Spacer(Modifier.height(6.dp))
                Text("تعديل التاريخ الهجري: ${if (settings.hijriOffset > 0) "+" else ""}${settings.hijriOffset} يوم", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
                    listOf(-1, 0, 1).forEach { off ->
                        FilterChip(selected = settings.hijriOffset == off, onClick = { onUpdateSettings { it.copy(hijriOffset = off) } }, label = { Text(if (off > 0) "+$off" else "$off") }, modifier = Modifier.weight(1f).heightIn(min = 48.dp))
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text("بداية الأسبوع", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 4.dp)) {
                    listOf(6 to "السبت", 7 to "الأحد", 1 to "الإثنين").forEach { (d, lbl) ->
                        FilterChip(selected = settings.weekStartDay == d, onClick = { onUpdateSettings { it.copy(weekStartDay = d) } }, label = { Text(lbl) }, modifier = Modifier.weight(1f).heightIn(min = 48.dp))
                    }
                }
            }
        }

        // Current city & GeoNames offline search
        item {
            MawaqeetCard {
                Text("الموقع والمدينة (قاعدة الأماكن المأهولة في الدول العربية دون إنترنت)", style = MaterialTheme.typography.titleSmall)
                Text("المدينة الحالية: ${settings.cityNameAr.ifBlank { settings.cityNameEn }.ifBlank { "غير محددة" }} • ${settings.timeZoneId}", style = MaterialTheme.typography.bodySmall, color = tokens.secondaryText)
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("تثبيت المدينة يدوياً", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "عند التثبيت يظل GPS مفعلاً، لكن لا يستبدل المدينة المختارة حتى تلغي التثبيت.",
                            style = MaterialTheme.typography.labelSmall,
                            color = tokens.secondaryText
                        )
                    }
                    Switch(
                        checked = settings.locationPinned,
                        onCheckedChange = { pinned ->
                            onUpdateSettings { it.copy(locationPinned = pinned) }
                        }
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("تحديد الموقع تلقائياً عبر GPS", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "يحدد موقعك عند طلب التحديث، ولا يرسل الإحداثيات إلى أي خادم.",
                            style = MaterialTheme.typography.labelSmall,
                            color = tokens.secondaryText
                        )
                    }
                    Switch(
                        checked = settings.gpsEnabled,
                        onCheckedChange = { enabled ->
                            if (!enabled) {
                                onUpdateSettings { it.copy(gpsEnabled = false) }
                            } else {
                                val hasForegroundPermission =
                                    ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                                    ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
                                if (hasForegroundPermission) {
                                    onUpdateSettings { it.copy(gpsEnabled = true) }
                                } else {
                                    foregroundLocationLauncher.launch(
                                        arrayOf(
                                            Manifest.permission.ACCESS_COARSE_LOCATION,
                                            Manifest.permission.ACCESS_FINE_LOCATION
                                        )
                                    )
                                }
                            }
                        }
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("تحديث المدينة والمواقيت في الخلفية عند السفر (اختياري)", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            when {
                                settings.locationPinned -> "متوقف مؤقتاً لأن المدينة مثبتة يدوياً."
                                !settings.gpsEnabled -> "فعّل GPS أولاً."
                                !backgroundLocationGranted -> "اختياري: يتطلب إذن الموقع طوال الوقت للعمل أثناء إغلاق التطبيق. التحديد أثناء فتح التطبيق لا يحتاج هذا الإذن."
                                else -> "تحديث ذكي في الخلفية عند الانتقال الجغرافي المهم، بالإضافة للتحديث عند فتح التطبيق."
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = tokens.secondaryText
                        )
                    }
                    Switch(
                        checked = settings.autoCityUpdateEnabled,
                        enabled = settings.gpsEnabled && !settings.locationPinned,
                        onCheckedChange = { enabled ->
                            if (!enabled) {
                                onUpdateSettings { it.copy(autoCityUpdateEnabled = false) }
                            } else {
                                val hasForegroundPermission =
                                    ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                                    ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
                                when {
                                    !hasForegroundPermission -> {
                                        pendingAutoEnableAfterForegroundGrant = true
                                        foregroundLocationLauncher.launch(
                                            arrayOf(
                                                Manifest.permission.ACCESS_COARSE_LOCATION,
                                                Manifest.permission.ACCESS_FINE_LOCATION
                                            )
                                        )
                                    }
                                    !backgroundLocationGranted -> {
                                        waitingForBackgroundPermissionReturn = true
                                        showBackgroundLocationDialog = true
                                    }
                                    else -> onUpdateSettings { it.copy(gpsEnabled = true, autoCityUpdateEnabled = true) }
                                }
                            }
                        }
                    )
                }
                OutlinedButton(
                    onClick = {
                        val hasFg = com.example.platform.LocationTrackingManager.hasForegroundPermission(context)
                        if (!hasFg) {
                            pendingAutoEnableAfterForegroundGrant = false
                            foregroundLocationLauncher.launch(
                                arrayOf(
                                    Manifest.permission.ACCESS_COARSE_LOCATION,
                                    Manifest.permission.ACCESS_FINE_LOCATION
                                )
                            )
                        } else {
                            if (!settings.gpsEnabled) onUpdateSettings { it.copy(gpsEnabled = true) }
                            detectCurrentLocationNow()
                        }
                    },
                    enabled = !isLocatingNow && !settings.locationPinned,
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp).heightIn(min = 48.dp)
                        .testTag("settings_detect_location_btn")
                ) {
                    if (isLocatingNow) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("جارٍ تحديد الموقع...")
                    } else {
                        Icon(Icons.Rounded.MyLocation, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("تحديد موقعي الآن / إعادة المحاولة")
                    }
                }
                if (locationPermissionMessage != null) {
                    Text(
                        locationPermissionMessage!!,
                        color = if (locationStatusIsError) MaterialTheme.colorScheme.error else tokens.goldText,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
                Text(
                    "ملاحظة: قد يقيّد Android تحديثات الخلفية حسب إصدار النظام وإعدادات البطارية؛ يحتفظ التطبيق بآخر موقع صالح عند تعذر التحديث.",
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.secondaryText
                )
                MawaqeetSearchField(
                    value = cityQuery,
                    onValueChange = { cityQuery = it },
                    placeholder = "ابحث عن مدينة في العالم العربي (عربي أو إنجليزي)...",
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
                )
                if (geoImporting) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
                    Text(
                        "جارٍ تجهيز قاعدة المدن المحلية للاستخدام دون اتصال...",
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.secondaryText
                    )
                } else if (searching) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
                }
                citySearchError?.let { message ->
                    Column {
                        Text(
                            "تعذر تحميل المدن: $message",
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall
                        )
                        TextButton(
                            onClick = { citySearchRetry++ },
                            enabled = !searching
                        ) { Text("إعادة المحاولة") }
                    }
                }
                if (!searching && !geoImporting && citySearchError == null && cityQuery.isNotBlank() && cityResults.isEmpty()) {
                    Text(
                        "لم يتم العثور على مدينة مطابقة. جرّب البحث بالعربية أو الإنجليزية.",
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.secondaryText,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
                cityResults.take(15).forEach { place ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
.clickable {
                                scope.launch {
                                    val selectedZone = if (settings.manualTimeZoneEnabled) {
                                        settings.timeZoneId
                                    } else {
                                        onResolveTimeZone(place.latitude, place.longitude, place.timeZoneId)
                                    }
                                    onUpdateSettings {
                                        it.copy(
                                            cityNameAr = place.name,
                                            cityNameEn = place.asciiName,
                                            countryNameAr = place.countryName,
                                            countryNameEn = place.countryName,
                                            adminRegion = place.admin1,
                                            geoNameId = place.geoNameId,
                                            latitude = place.latitude,
                                            longitude = place.longitude,
                                            timeZoneId = selectedZone,
                                            locationSelected = true,
                                            locationPinned = true
                                        )
                                    }
                                }
                            }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.LocationCity, contentDescription = null, tint = tokens.goldText, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(place.displayLabel(), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                            Text("${place.timeZoneId} • ${if (place.population > 0) "سكان: ${place.population}" else ""}", style = MaterialTheme.typography.labelSmall, color = tokens.secondaryText)
                        }
                    }
                }
            }
        }

        // Manual Timezone & Prayer Method
        item {
            MawaqeetCard {
                Text("طريقة الحساب والمذهب والمنطقة الزمنية", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(CalculationMethod.entries) { m ->
                        FilterChip(selected = settings.calculationMethod == m.name, onClick = { onUpdateSettings { it.copy(calculationMethod = m.name) } }, label = { Text(m.labelAr) }, modifier = Modifier.heightIn(min = 48.dp))
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                    Madhhab.entries.forEach { md ->
                        FilterChip(selected = settings.madhhab == md.name, onClick = { onUpdateSettings { it.copy(madhhab = md.name) } }, label = { Text(md.labelAr) }, modifier = Modifier.weight(1f).heightIn(min = 48.dp))
                    }
                }
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("تحديد المنطقة الزمنية من الإحداثيات", style = MaterialTheme.typography.bodyMedium)
                        Text("باستخدام قاعدة حدود المناطق الزمنية المحلية.", style = MaterialTheme.typography.labelSmall, color = tokens.secondaryText)
                    }
                    Switch(
                        checked = !settings.manualTimeZoneEnabled,
                        onCheckedChange = { automatic ->
                            scope.launch {
                                val selectedZone = if (automatic) {
                                    onResolveTimeZone(settings.latitude, settings.longitude, settings.timeZoneId)
                                } else {
                                    settings.timeZoneId
                                }
                                onUpdateSettings {
                                    it.copy(manualTimeZoneEnabled = !automatic, timeZoneId = selectedZone)
                                }
                            }
                        }
                    )
                }
                if (settings.manualTimeZoneEnabled) {
                    MawaqeetSearchField(
                        value = timeZoneQuery,
                        onValueChange = { timeZoneQuery = it },
                        placeholder = "ابحث عن منطقة زمنية (IANA)...",
                        modifier = Modifier.fillMaxWidth()
                    )
                    LazyColumn(
                        modifier = Modifier.heightIn(max = 220.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        items(filteredTimeZones) { tz ->
                            TextButton(
                                onClick = {
                                    onUpdateSettings { it.copy(timeZoneId = tz, manualTimeZoneEnabled = true) }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(tz, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Start)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NotificationsSubPage(
    settings: AppSettingsEntity,
    groups: List<NotificationGroupEntity>,
    quietHoursPeriods: List<QuietHoursPeriodEntity> = emptyList(),
    onUpsertQuietHoursPeriod: (QuietHoursPeriodEntity) -> Unit = {},
    onDeleteQuietHoursPeriod: (QuietHoursPeriodEntity) -> Unit = {},
    onUpdateSettings: ((AppSettingsEntity) -> AppSettingsEntity) -> Unit,
    onUpsertGroup: (NotificationGroupEntity) -> Unit,
    onBack: () -> Unit
) {
    val tokens = LocalMawaqeetTokens.current
    val context = LocalContext.current
    val hasAccelerometer = remember(context) { ShakeDetector.isAccelerometerAvailable(context) }
    var editingPeriod by remember { mutableStateOf<QuietHoursPeriodEntity?>(null) }
    var addingPeriod by remember { mutableStateOf(false) }

    if (addingPeriod || editingPeriod != null) {
        QuietHoursPeriodDialog(
            existing = editingPeriod,
            use24Hour = settings.use24Hour,
            onDismiss = { addingPeriod = false; editingPeriod = null },
            onSave = { period ->
                onUpsertQuietHoursPeriod(period)
                addingPeriod = false
                editingPeriod = null
            }
        )
    }
    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = tokens.spacing.screenPadding),
        contentPadding = PaddingValues(bottom = mawaqeetBottomClearance(extra = 12.dp)),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item { SubPageHeader("الإشعارات والتنبيهات", onBack) }
        item {
            MawaqeetCard {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text("تفعيل جميع الإشعارات", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    Switch(checked = settings.globalNotifsEnabled, onCheckedChange = { onUpdateSettings { s -> s.copy(globalNotifsEnabled = it) } })
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("إشعار العدّاد التنازلي الدائم للصلاة", style = MaterialTheme.typography.bodyMedium)
                        Text("يبقى في شريط الإشعارات دون صوت ويعرض الصلاة القادمة والوقت المتبقي.", style = MaterialTheme.typography.labelSmall, color = tokens.secondaryText)
                    }
                    Switch(
                        checked = settings.persistentPrayerNotifEnabled,
                        onCheckedChange = { onUpdateSettings { s -> s.copy(persistentPrayerNotifEnabled = it) } },
                        modifier = Modifier.testTag("settings_persistent_prayer_notif_switch")
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("إيقاف المنبّه بهزّ الهاتف", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            if (hasAccelerometer) "يتطلب هزّاً قوياً ومتكرراً لتجاهل المشي العادي. يظل الإيقاف اليدوي متاحاً ما لم يُفعّل خيار الإيقاف بالهز فقط."
                            else "مستشعر التسارع غير متوفر على هذا الجهاز.",
                            style = MaterialTheme.typography.labelSmall,
                            color = tokens.secondaryText
                        )
                    }
                    Switch(
                        checked = settings.alarmShakeToDismissEnabled && hasAccelerometer,
                        enabled = hasAccelerometer,
                        onCheckedChange = { onUpdateSettings { s -> s.copy(alarmShakeToDismissEnabled = it) } },
                        modifier = Modifier.testTag("settings_alarm_shake_switch")
                    )
                }

                // Configurable Shake Count (min 10, default 10, NO upper limit)
                val normalizedShakeCount = ShakePolicy.normalizeRequiredShakes(settings.alarmShakeCountRequired)
                var shakeDraft by remember(normalizedShakeCount) { mutableStateOf(normalizedShakeCount.toString()) }
                var shakeError by remember { mutableStateOf<String?>(null) }

                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = tokens.cardBorderColor)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "عدد الهزات المطلوبة للإيقاف",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "الحد الأدنى: 10 هزات (دون حد أعلى مفروض).",
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.secondaryText
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        FilledTonalIconButton(
                            onClick = {
                                val next = (normalizedShakeCount - 1).coerceAtLeast(ShakePolicy.MIN_REQUIRED_SHAKES)
                                shakeError = null
                                shakeDraft = next.toString()
                                onUpdateSettings { s -> s.copy(alarmShakeCountRequired = next) }
                            },
                            enabled = normalizedShakeCount > ShakePolicy.MIN_REQUIRED_SHAKES,
                            modifier = Modifier.minimumInteractiveComponentSize().testTag("settings_shake_count_dec_btn")
                        ) {
                            Icon(Icons.Rounded.Remove, contentDescription = "إنقاص عدد الهزات")
                        }
                        OutlinedTextField(
                            value = shakeDraft,
                            onValueChange = { raw ->
                                val filtered = raw.filter { it.isDigit() }
                                shakeDraft = filtered
                                val validation = ShakePolicy.parseAndValidateShakeCount(filtered)
                                validation.onSuccess { valid ->
                                    shakeError = null
                                    onUpdateSettings { s -> s.copy(alarmShakeCountRequired = valid) }
                                }.onFailure { err ->
                                    shakeError = err.message
                                }
                            },
                            singleLine = true,
                            isError = shakeError != null,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            supportingText = shakeError?.let { msg -> { Text(msg) } },
                            modifier = Modifier.weight(1f).testTag("settings_shake_count_input")
                        )
                        FilledTonalIconButton(
                            onClick = {
                                val next = normalizedShakeCount + 1
                                shakeError = null
                                shakeDraft = next.toString()
                                onUpdateSettings { s -> s.copy(alarmShakeCountRequired = next) }
                            },
                            modifier = Modifier.minimumInteractiveComponentSize().testTag("settings_shake_count_inc_btn")
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = "زيادة عدد الهزات")
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("الإيقاف بالهز فقط", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text(
                                if (hasAccelerometer) "عند التفعيل يُخفى الإيقاف والغفوة العاديان حتى إتمام عدد الهزات المطلوب. يمكن تخصيصه لكل صلاة أو تنبيه. لا يعطّل إجراءات الطوارئ أو قيود النظام."
                                else "مستشعر التسارع غير متوفر — سيعود التطبيق تلقائياً للإيقاف اليدوي لحماية المستخدم.",
                                style = MaterialTheme.typography.labelSmall,
                                color = tokens.secondaryText
                            )
                        }
                        Switch(
                            checked = settings.alarmShakeOnlyGlobal,
                            onCheckedChange = { onUpdateSettings { s -> s.copy(alarmShakeOnlyGlobal = it) } },
                            modifier = Modifier.testTag("settings_alarm_shake_only_switch")
                        )
                    }
                }
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = tokens.cardBorderColor)

                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text("إخفاء المحتوى الحساس على شاشة القفل", modifier = Modifier.weight(1f))
                    Switch(checked = settings.hideSensitiveNotifContent, onCheckedChange = { onUpdateSettings { s -> s.copy(hideSensitiveNotifContent = it) } })
                }
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = tokens.cardBorderColor)
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("أوقات الهدوء", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text(
                            if (quietHoursPeriods.isEmpty()) "افتراضي: ${settings.quietHoursStart} - ${settings.quietHoursEnd}"
                            else "${quietHoursPeriods.count { it.isEnabled }} فترة مفعّلة من أصل ${quietHoursPeriods.size}",
                            style = MaterialTheme.typography.labelSmall,
                            color = tokens.secondaryText
                        )
                    }
                    Switch(
                        checked = settings.quietHoursEnabled,
                        onCheckedChange = { onUpdateSettings { s -> s.copy(quietHoursEnabled = it) } },
                        modifier = Modifier.testTag("settings_quiet_hours_master_switch")
                    )
                }
                if (settings.quietHoursEnabled) {
                    Spacer(Modifier.height(6.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        quietHoursPeriods.forEach { period ->
                            val overnight = com.example.platform.QuietHoursEvaluator.isOvernight(period.startTime, period.endTime)
                            Surface(
                                shape = RoundedCornerShape(tokens.corners.small),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                                modifier = Modifier.fillMaxWidth().testTag("quiet_period_row_${period.id}")
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    Switch(
                                        checked = period.isEnabled,
                                        onCheckedChange = { onUpsertQuietHoursPeriod(period.copy(isEnabled = it)) }
                                    )
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clickable { editingPeriod = period }
                                            .padding(horizontal = 8.dp, vertical = 4.dp)
                                    ) {
                                        Text(
                                            text = "${period.startTime} - ${period.endTime}" + (if (period.label.isNotBlank()) " • ${period.label}" else ""),
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium
                                        )
                                        if (overnight) {
                                            Text(
                                                "يمتد بعد منتصف الليل",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = tokens.goldText
                                            )
                                        }
                                    }
                                    IconButton(onClick = { editingPeriod = period }) {
                                        Icon(Icons.Rounded.Edit, contentDescription = "تعديل الفترة", tint = tokens.goldText)
                                    }
                                    IconButton(onClick = { onDeleteQuietHoursPeriod(period) }) {
                                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "حذف الفترة", tint = tokens.errorColor)
                                    }
                                }
                            }
                        }
                        OutlinedButton(
                            onClick = { addingPeriod = true },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("quiet_hours_add_period_btn")
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("إضافة فترة هدوء")
                        }
                    }
                }
            }
        }
        items(groups, key = { it.groupKey }) { g ->
            MawaqeetCard(contentPadding = 12.dp) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(g.labelAr, style = MaterialTheme.typography.titleSmall)
                        Text(if (g.inheritGlobal) "يرث الإعدادات العامة" else "إعداد مخصّص", style = MaterialTheme.typography.labelSmall, color = tokens.secondaryText)
                    }
                    Switch(checked = g.enabledOverride, onCheckedChange = { onUpsertGroup(g.copy(inheritGlobal = false, enabledOverride = it)) })
                }
            }
        }
    }
}

@Composable
private fun SoundSubPage(
    settings: AppSettingsEntity,
    customSounds: List<CustomSoundEntity>,
    onUpdateSettings: ((AppSettingsEntity) -> AppSettingsEntity) -> Unit,
    onAddCustomSound: (CustomSoundEntity) -> Unit,
    onRemoveCustomSound: (CustomSoundEntity) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val tokens = LocalMawaqeetTokens.current
    val player = remember(context) { AudioPreviewPlayer(context) }
    val scheduler = remember(context) { ReminderScheduler(context) }
    val lifecycleOwner = LocalLifecycleOwner.current
    var permStatus by remember { mutableStateOf(scheduler.checkPermissions()) }
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) permStatus = scheduler.checkPermissions()
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(obs)
            player.stop()
        }
    }

    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = tokens.spacing.screenPadding),
        contentPadding = PaddingValues(bottom = mawaqeetBottomClearance(extra = 12.dp)),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item { SubPageHeader("الصوت والاهتزاز", onBack) }
        item {
            MawaqeetCard(
                borderColor = if (permStatus.fullyReady) tokens.successColor.copy(alpha = 0.4f) else tokens.warningColor.copy(alpha = 0.6f)
            ) {
                Text("جاهزية التنبيهات الدقيقة على الجهاز", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(6.dp))
                Text(
                    text = if (permStatus.notificationsGranted) "✓ إذن الإشعارات مفعّل" else "⚠ إذن الإشعارات غير مفعّل — قد لا تظهر التنبيهات",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (permStatus.notificationsGranted) tokens.successColor else tokens.errorColor
                )
                Text(
                    text = if (permStatus.exactAlarmsGranted) "✓ إذن التنبيهات الدقيقة مفعّل" else "⚠ إذن التنبيهات الدقيقة غير مفعّل — قد تتأخر الأذانات والتذكيرات",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (permStatus.exactAlarmsGranted) tokens.successColor else tokens.warningColor
                )
                if (!permStatus.fullyReady) {
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        if (!permStatus.notificationsGranted) {
                            OutlinedButton(
                                onClick = {
                                    val i = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                    runCatching { context.startActivity(i) }
                                },
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                            ) { Text("فتح إعدادات الإشعارات") }
                        }
                        if (!permStatus.exactAlarmsGranted && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                            OutlinedButton(
                                onClick = {
                                    val i = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${context.packageName}"))
                                    runCatching { context.startActivity(i) }
                                },
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                            ) { Text("تفعيل التنبيه الدقيق") }
                        }
                    }
                }
            }
        }
        item {
            MawaqeetCard {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text("تفعيل الأصوات", modifier = Modifier.weight(1f))
                    Switch(checked = settings.soundsEnabled, onCheckedChange = { onUpdateSettings { s -> s.copy(soundsEnabled = it) } })
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text("تفعيل الاهتزاز", modifier = Modifier.weight(1f))
                    Switch(checked = settings.hapticsEnabled, onCheckedChange = { onUpdateSettings { s -> s.copy(hapticsEnabled = it) } })
                }
                Text("مستوى الصوت: ${(settings.globalSoundVolume * 100).toInt()}%", style = MaterialTheme.typography.labelMedium)
                Slider(value = settings.globalSoundVolume, onValueChange = { v -> onUpdateSettings { it.copy(globalSoundVolume = v) } })
                Spacer(Modifier.height(8.dp))
                SoundPickerField(
                    label = "النغمة الافتراضية للتذكيرات",
                    selectedSoundKey = if (!settings.customSoundUri.isNullOrBlank()) "CUSTOM" else "DEFAULT",
                    selectedSoundUri = settings.customSoundUri,
                    isAdhan = false,
                    customSounds = customSounds,
                    volume = settings.globalSoundVolume,
                    onSelect = { _, uri -> onUpdateSettings { it.copy(customSoundUri = uri) } },
                    onAddCustomSound = onAddCustomSound,
                    onRemoveCustomSound = onRemoveCustomSound,
                    testTag = "settings_default_alert_sound_picker"
                )
                Spacer(Modifier.height(8.dp))
                Button(onClick = { player.playPreview(if (!settings.customSoundUri.isNullOrBlank()) "CUSTOM" else "SOFT_BELL", settings.globalSoundVolume, settings.customSoundUri, isAdhan = false) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("تجربة الصوت")
                }
            }
        }
    }
}

@Composable
private fun HomeAndNavSubPage(
    settings: AppSettingsEntity,
    onUpdateSettings: ((AppSettingsEntity) -> AppSettingsEntity) -> Unit,
    onBack: () -> Unit
) {
    val tokens = LocalMawaqeetTokens.current
    val currentHome = remember(settings.homeOrderCsv) { HomeAndNavRegistry.resolveHomeOrder(settings.homeOrderCsv) }
    val currentNavRoutes = remember(settings.bottomNavCsv) { HomeAndNavRegistry.resolveBottomNav(settings.bottomNavCsv).map { it.route } }

    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = tokens.spacing.screenPadding),
        contentPadding = PaddingValues(bottom = mawaqeetBottomClearance(extra = 12.dp)),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item { SubPageHeader("الرئيسية والتنقل", onBack) }
        item {
            MawaqeetCard {
                Text("تخطيط شبكة الرئيسية (9 أقسام)", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                    FilterChip(selected = settings.homeGridLayout == "THREE_COL", onClick = { onUpdateSettings { it.copy(homeGridLayout = "THREE_COL") } }, label = { Text("3×3") }, modifier = Modifier.weight(1f).heightIn(min = 48.dp))
                    FilterChip(selected = settings.homeGridLayout == "TWO_COL", onClick = { onUpdateSettings { it.copy(homeGridLayout = "TWO_COL") } }, label = { Text("عمودان (التاسع وسط)") }, modifier = Modifier.weight(1f).heightIn(min = 48.dp))
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text("إظهار اختصار سلة المهملات بالرئيسية", modifier = Modifier.weight(1f))
                    Switch(checked = settings.showNotesTrashOnHome, onCheckedChange = { onUpdateSettings { s -> s.copy(showNotesTrashOnHome = it) } })
                }
            }
        }
        // Configurable Upcoming Content Carousel Settings
        item {
            val enabledCats = remember(settings.homeCarouselCategoriesCsv) {
                CarouselCategory.parseEnabled(settings.homeCarouselCategoriesCsv)
            }
            MawaqeetCard {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text("شريط العناصر القادمة بالرئيسية", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    TextButton(onClick = {
                        onUpdateSettings {
                            it.copy(
                                homeCarouselEnabled = true,
                                homeCarouselCategoriesCsv = CarouselCategory.defaultCsv,
                                homeCarouselShowIndicators = true,
                                homeCarouselMaxItems = 6
                            )
                        }
                    }) { Text("إعادة الافتراضي") }
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text("إظهار شريط العناصر القادمة", modifier = Modifier.weight(1f))
                    Switch(
                        checked = settings.homeCarouselEnabled,
                        onCheckedChange = { onUpdateSettings { s -> s.copy(homeCarouselEnabled = it) } },
                        modifier = Modifier.testTag("settings_carousel_enabled_switch")
                    )
                }
                if (settings.homeCarouselEnabled) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text("إظهار مؤشرات التمرير (النقاط)", modifier = Modifier.weight(1f))
                        Switch(
                            checked = settings.homeCarouselShowIndicators,
                            onCheckedChange = { onUpdateSettings { s -> s.copy(homeCarouselShowIndicators = it) } }
                        )
                    }
                    Text("الحد الأقصى للعناصر: ${settings.homeCarouselMaxItems}", style = MaterialTheme.typography.labelMedium)
                    Slider(
                        value = settings.homeCarouselMaxItems.toFloat().coerceIn(3f, 12f),
                        onValueChange = { v -> onUpdateSettings { it.copy(homeCarouselMaxItems = v.toInt()) } },
                        valueRange = 3f..12f,
                        steps = 8
                    )
                    Text("الفئات المعروضة:", style = MaterialTheme.typography.labelMedium)
                    Spacer(Modifier.height(4.dp))
                    CarouselCategory.entries.chunked(3).forEach { rowCats ->
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
                            rowCats.forEach { cat ->
                                val active = cat in enabledCats
                                FilterChip(
                                    selected = active,
                                    onClick = {
                                        val next = if (active) enabledCats - cat else enabledCats + cat
                                        onUpdateSettings { it.copy(homeCarouselCategoriesCsv = CarouselCategory.toCsv(next)) }
                                    },
                                    label = { Text(cat.labelAr, maxLines = 1) },
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
        item {
            MawaqeetCard {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text("ترتيب الأقسام التسعة", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    TextButton(onClick = { onUpdateSettings { it.copy(homeOrderCsv = AppSettingsEntity.DEFAULT_HOME_ORDER_CSV) } }) { Text("إعادة الترتيب") }
                }
                currentHome.forEachIndexed { idx, sec ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Icon(sec.icon, contentDescription = null, tint = tokens.goldText, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("${idx + 1}. ${sec.labelAr}", modifier = Modifier.weight(1f))
                        IconButton(enabled = idx > 0, onClick = {
                            val list = currentHome.map { it.route }.toMutableList()
                            val tmp = list[idx - 1]; list[idx - 1] = list[idx]; list[idx] = tmp
                            onUpdateSettings { it.copy(homeOrderCsv = list.joinToString(",")) }
                        }) { Icon(Icons.Rounded.ArrowUpward, contentDescription = "لأعلى") }
                        IconButton(enabled = idx < currentHome.lastIndex, onClick = {
                            val list = currentHome.map { it.route }.toMutableList()
                            val tmp = list[idx + 1]; list[idx + 1] = list[idx]; list[idx] = tmp
                            onUpdateSettings { it.copy(homeOrderCsv = list.joinToString(",")) }
                        }) { Icon(Icons.Rounded.ArrowDownward, contentDescription = "لأسفل") }
                    }
                }
            }
        }
        item {
            MawaqeetCard {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text("الشريط السفلي (4 إلى 6 عناصر — الرئيسية ثابتة)", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    TextButton(onClick = { onUpdateSettings { it.copy(bottomNavCsv = AppSettingsEntity.DEFAULT_BOTTOM_NAV_CSV) } }) { Text("إعادة") }
                }
                HomeAndNavRegistry.allNavCandidates.forEach { cand ->
                    val checked = cand.route in currentNavRoutes
                    val isHome = cand.route == "home"
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Checkbox(
                            checked = checked,
                            enabled = !isHome && (if (checked) currentNavRoutes.size > 4 else currentNavRoutes.size < 6),
                            onCheckedChange = { add ->
                                val next = currentNavRoutes.toMutableList()
                                if (add && cand.route !in next) next.add(cand.route)
                                if (!add && !isHome) next.remove(cand.route)
                                onUpdateSettings { it.copy(bottomNavCsv = next.joinToString(",")) }
                            }
                        )
                        Text(cand.labelAr + if (isHome) " (ثابتة)" else "", modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun WidgetsSubPage(
    settings: AppSettingsEntity,
    onUpdateSettings: ((AppSettingsEntity) -> AppSettingsEntity) -> Unit,
    onBack: () -> Unit
) {
    val tokens = LocalMawaqeetTokens.current
    val designs = listOf(
        "CLASSIC" to "كلاسيكي مع حلقة التقدم",
        "MINIMAL" to "مبسّط (الوقت والصلاة القادمة)",
        "DETAILED" to "مفصّل (مع الهجري والعد التنازلي)"
    )
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = tokens.spacing.screenPadding), contentPadding = PaddingValues(bottom = mawaqeetBottomClearance(extra = 12.dp)), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { SubPageHeader("الويدجات (3 تصاميم مع معاينة مباشرة)", onBack) }
        item {
            MawaqeetCard {
                Text("الشفافية: ${(settings.widgetTransparency * 100).toInt()}%", style = MaterialTheme.typography.labelMedium)
                Slider(value = settings.widgetTransparency, onValueChange = { v -> onUpdateSettings { it.copy(widgetTransparency = v) } }, valueRange = 0.50f..1.0f)
                Spacer(Modifier.height(6.dp))
                Text("لون التمييز", style = MaterialTheme.typography.labelMedium)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                    item {
                        FilterChip(selected = settings.widgetAccentKey == "IDENTITY", onClick = { onUpdateSettings { it.copy(widgetAccentKey = "IDENTITY") } }, label = { Text("الهوية") }, modifier = Modifier.heightIn(min = 48.dp))
                    }
                    items(ApprovedAccentColors) { c ->
                        val sel = settings.widgetAccentKey == c.key
                        Box(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(c.resolve(tokens.isDark))
                                .border(if (sel) 2.5.dp else 0.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                                .clickable { onUpdateSettings { it.copy(widgetAccentKey = c.key) } }
                        )
                    }
                }
            }
        }
        items(designs) { (key, title) ->
            val selected = settings.widgetDesignKey == key
            val previewRes = when (key) {
                "MINIMAL" -> R.drawable.img_widget_preview_minimal_1798393640216
                "DETAILED" -> R.drawable.img_widget_preview_schedule_1798393655843
                else -> R.drawable.img_widget_preview_classic_1798393640816
            }
            MawaqeetCard(
                onClick = { onUpdateSettings { it.copy(widgetDesignKey = key) } },
                borderColor = if (selected) tokens.gold else null,
                tintColor = if (selected) tokens.selectedContainer else null
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(title, style = MaterialTheme.typography.titleSmall)
                        Image(
                            painter = painterResource(previewRes),
                            contentDescription = title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(88.dp)
                                .clip(RoundedCornerShape(tokens.corners.medium))
                        )
                    }
                    if (selected) Icon(Icons.Rounded.CheckCircle, contentDescription = "محدد", tint = tokens.goldText, modifier = Modifier.padding(start = 8.dp))
                }
            }
        }
        item {
            Text(
                "ملاحظة: يستخدم الويدجت مؤقّت النظام (Chronometer) للعد التنازلي داخل RemoteViews، وتُحدَّث الأوقات تلقائياً عند تبدّل الصلاة أو الموقع أو إعادة التشغيل دون إبقاء عملية خلفية دائمة.",
                style = MaterialTheme.typography.labelSmall,
                color = tokens.secondaryText
            )
        }
    }
}

@Composable
private fun QuietHoursPeriodDialog(
    existing: QuietHoursPeriodEntity?,
    use24Hour: Boolean,
    onDismiss: () -> Unit,
    onSave: (QuietHoursPeriodEntity) -> Unit
) {
    var label by remember { mutableStateOf(existing?.label ?: "") }
    var startTime by remember { mutableStateOf(existing?.startTime ?: "22:00") }
    var endTime by remember { mutableStateOf(existing?.endTime ?: "06:00") }
    var pickingField by remember { mutableStateOf<String?>(null) }

    if (pickingField != null) {
        val raw = if (pickingField == "START") startTime else endTime
        val parts = raw.split(":")
        val initH = parts.getOrNull(0)?.toIntOrNull()?.coerceIn(0, 23) ?: 22
        val initM = parts.getOrNull(1)?.toIntOrNull()?.coerceIn(0, 59) ?: 0
        CircularTimePickerDialog(
            initialHour24 = initH,
            initialMinute = initM,
            use24Hour = use24Hour,
            title = if (pickingField == "START") "بداية فترة الهدوء" else "نهاية فترة الهدوء",
            onDismiss = { pickingField = null },
            onConfirm = { h, m ->
                val formatted = "%02d:%02d".format(h, m)
                if (pickingField == "START") startTime = formatted else endTime = formatted
                pickingField = null
            }
        )
    }

    val isOvernight = com.example.platform.QuietHoursEvaluator.isOvernight(startTime, endTime)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "إضافة فترة هدوء" else "تعديل فترة الهدوء") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text("الاسم (اختياري)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("quiet_period_label_input")
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = { pickingField = "START" },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("quiet_period_start_btn")
                    ) { Text("من: $startTime") }
                    OutlinedButton(
                        onClick = { pickingField = "END" },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("quiet_period_end_btn")
                    ) { Text("إلى: $endTime") }
                }
                if (isOvernight) {
                    Text(
                        "هذه الفترة تمتد عبر منتصف الليل حتى اليوم التالي.",
                        style = MaterialTheme.typography.labelSmall,
                        color = LocalMawaqeetTokens.current.goldText
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val item = (existing ?: QuietHoursPeriodEntity()).copy(
                        label = label.trim(),
                        startTime = startTime,
                        endTime = endTime,
                        isEnabled = existing?.isEnabled ?: true
                    )
                    onSave(item)
                },
                modifier = Modifier.testTag("quiet_period_save_btn")
            ) { Text("حفظ") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("إلغاء") }
        }
    )
}

