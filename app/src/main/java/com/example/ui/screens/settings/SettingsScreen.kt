package com.example.ui.screens.settings

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.local.*
import com.example.domain.home.CarouselCategory
import com.example.domain.prayer.CalculationMethod
import com.example.domain.prayer.Madhhab
import com.example.platform.AudioPreviewPlayer
import com.example.platform.NotificationChannels
import com.example.platform.ReminderScheduler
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

/**
 * Restructured centralized MAWAQEET Settings hub.
 *
 * Displays exactly 6 top-level category destinations + 1 inline Technical Support card
 * (NOT a separate screen) in exact Arabic order, with intent-aware search across all
 * categories, subsections, and Telegram support, contextual initial destination routing,
 * and the required Arabic footer preserved at the bottom of the Settings home page.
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
    onDeleteQuietHoursPeriod: (QuietHoursPeriodEntity) -> Unit = {},
    sakinahAppLists: List<SakinahAppListEntity> = emptyList(),
    sakinahSessions: List<SakinahActiveSessionEntity> = emptyList(),
    sakinahBlockedWebsites: List<SakinahBlockedWebsiteEntity> = emptyList(),
    onUpsertSakinahAppEntry: (SakinahAppListEntity) -> Unit = {},
    onDeleteSakinahAppEntry: (SakinahAppListEntity) -> Unit = {},
    onOpenSakinahModule: () -> Unit = {},
    initialDestination: SettingsDestination = SettingsDestination.HOME,
    onExitSettings: () -> Unit = {}
) {
    val context = LocalContext.current
    val tokens = LocalMawaqeetTokens.current
    var activeDest by remember(initialDestination) { mutableStateOf(initialDestination) }
    var searchQuery by remember { mutableStateOf("") }

    val hasActiveStrict = remember(sakinahSessions) {
        val now = System.currentTimeMillis()
        sakinahSessions.any { it.isActive && it.mode == "STRICT" && (it.endEpochMillis == null || it.endEpochMillis > now) }
    }
    val activeSessionsNow = remember(sakinahSessions) {
        val now = System.currentTimeMillis()
        sakinahSessions.filter { it.isActive && (it.endEpochMillis == null || it.endEpochMillis > now) }
    }

    val navigateBack: () -> Unit = {
        val parent = activeDest.parentCategory
        when {
            initialDestination != SettingsDestination.HOME && activeDest == initialDestination -> onExitSettings()
            parent != null -> activeDest = parent
            else -> onExitSettings()
        }
    }

    if (activeDest != SettingsDestination.HOME) {
        BackHandler { navigateBack() }
        when (activeDest) {
            SettingsDestination.APPEARANCE_CAT,
            SettingsDestination.DATA_BACKUP_CAT,
            SettingsDestination.PRIVACY_SECURITY_CAT,
            SettingsDestination.NOTIFICATIONS_CAT,
            SettingsDestination.TIME_CALENDAR_CAT,
            SettingsDestination.SAKINAH_CAT -> CategorySubListPage(
                category = activeDest,
                onSelect = { activeDest = it },
                onBack = navigateBack
            )

            SettingsDestination.APPEARANCE -> AppearanceOnlySubPage(settings, onUpdateSettings, navigateBack)
            SettingsDestination.FONTS -> FontsSubPage(settings, onSelectFontImmediate, navigateBack)
            SettingsDestination.ACCESSIBILITY -> AccessibilityPrefsSubPage(
                settings = settings,
                onUpdateSettings = onUpdateSettings,
                onOpenPermissions = { activeDest = SettingsDestination.PERMISSIONS },
                onBack = navigateBack
            )
            SettingsDestination.HOME_NAV -> HomeAndNavSubPage(settings, onUpdateSettings, navigateBack)
            SettingsDestination.WIDGETS -> WidgetsSubPage(settings, onUpdateSettings, navigateBack)
            SettingsDestination.FLOATING_BALL -> com.example.floating.FloatingBallSettingsSubPage(settings, onUpdateSettings, navigateBack)

            SettingsDestination.ABOUT -> AboutSubPage(settings, navigateBack)
            SettingsDestination.BACKUP -> BackupSubPage(settings, backupHistory, db, onUpdateSettings, onRecordBackupMetadata, navigateBack)
            SettingsDestination.RESET -> ResetSubPage(
                onResetSettingsOnly = onResetSettingsOnly,
                onFullResetPreservingBackups = onFullResetPreservingBackups,
                onResetAppearanceOnly = {
                    onUpdateSettings {
                        it.copy(
                            themeMode = "LIGHT",
                            isDarkMode = false,
                            highContrast = false,
                            cardStyle = "SOFT_SHADOWS",
                            cornerRadiusDp = CornerTokens.DEFAULT_BASE_DP,
                            appBgMode = "DEFAULT",
                            appBgColorHex = "",
                            fontKey = "THMANYAH",
                            textSizeMode = "MEDIUM",
                            textScaleDelta = 0f,
                            spacingMode = "BALANCED",
                            widgetDesignKey = "CLASSIC",
                            widgetTransparency = 0.92f,
                            widgetAccentKey = "IDENTITY",
                            widgetBgColorHex = ""
                        )
                    }
                },
                onResetSakinahPrefsOnly = {
                    onUpdateSettings {
                        it.copy(
                            sakinahLockName = "جلسة سكينة",
                            sakinahBlockPhrase = "توقف قليلاً وركّز على ما ينفعك",
                            sakinahCompletionMessage = "أحسنت، لقد التزمت بالمدة التي حددتها لنفسك. يمكنك الآن متابعة يومك.",
                            sakinahSessionDisplayStyle = "CARDS",
                            sakinahBlockDisplayStyle = "FULLSCREEN",
                            sakinahCountdownNotifEnabled = false,
                            sakinahStartSoundEnabled = true,
                            sakinahStartSoundKey = "GENTLE_FOCUS_START",
                            sakinahCompleteSoundEnabled = true,
                            sakinahCompleteSoundKey = "GENTLE_FOCUS_COMPLETE",
                            sakinahHapticEnabled = true,
                            sakinahSingleAppPolicyEnabled = true,
                            sakinahMultiWindowLockEnabled = true
                        )
                    }
                },
                onBack = navigateBack
            )
            SettingsDestination.TRASH -> TrashHubScreen(
                notes = notes,
                tasks = tasks,
                trashedTrips = trashedTrips,
                onRestoreNotes = onRestoreNotes,
                onDeleteNotePermanent = onDeleteNotePermanent,
                onRestoreTask = onRestoreTask,
                onDeleteTaskPermanent = onDeleteTaskPermanent,
                onRestoreTrip = onRestoreTrip,
                onDeleteTripPermanent = onDeleteTripPermanent,
                onBack = navigateBack
            )

            SettingsDestination.APP_LOCK -> PrivacyLockSubPage(settings, onUpdateSettings, navigateBack)
            SettingsDestination.PERMISSIONS -> PermissionsSubPage(navigateBack)

            SettingsDestination.SOUND -> SoundSubPage(
                settings = settings,
                customSounds = customSounds,
                onUpdateSettings = onUpdateSettings,
                onAddCustomSound = onAddCustomSound,
                onRemoveCustomSound = onRemoveCustomSound,
                onOpenSakinahSounds = { activeDest = SettingsDestination.SAKINAH_SOUNDS },
                onBack = navigateBack
            )
            SettingsDestination.NOTIFICATIONS -> NotificationsSubPage(
                settings = settings,
                groups = notificationGroups,
                quietHoursPeriods = quietHoursPeriods,
                onUpsertQuietHoursPeriod = onUpsertQuietHoursPeriod,
                onDeleteQuietHoursPeriod = onDeleteQuietHoursPeriod,
                onUpdateSettings = onUpdateSettings,
                onUpsertGroup = onUpsertNotificationGroup,
                onOpenShakeSettings = { activeDest = SettingsDestination.SAKINAH_SHAKE },
                onBack = navigateBack
            )

            SettingsDestination.TIME_SETTINGS -> TimeSettingsSubPage(
                settings = settings,
                onUpdateSettings = onUpdateSettings,
                onSearchCities = onSearchCities,
                onResolveTimeZone = onResolveTimeZone,
                onBack = navigateBack
            )
            SettingsDestination.DATE_SETTINGS -> DateSettingsSubPage(settings, onUpdateSettings, navigateBack)
            SettingsDestination.HIJRI_SETTINGS -> HijriCalendarSubPage(settings, onUpdateSettings, navigateBack)
            SettingsDestination.CALENDAR_PREFS -> CalendarPrefsSubPage(settings, onUpdateSettings, navigateBack)

            SettingsDestination.SAKINAH_GENERAL -> SakinahGeneralSettingsSubPage(settings, activeSessionsNow, onUpdateSettings, navigateBack)
            SettingsDestination.SAKINAH_BEHAVIOR -> SakinahBehaviorSettingsSubPage(settings, hasActiveStrict, onUpdateSettings, navigateBack)
            SettingsDestination.SAKINAH_BLOCKING -> SakinahBlockingSettingsSubPage(
                appLists = sakinahAppLists,
                blockedWebsites = sakinahBlockedWebsites,
                onUpsertAppEntry = onUpsertSakinahAppEntry,
                onDeleteAppEntry = onDeleteSakinahAppEntry,
                onOpenSakinahModule = onOpenSakinahModule,
                onBack = navigateBack
            )
            SettingsDestination.SAKINAH_SHAKE -> SakinahShakeSettingsSubPage(settings, onUpdateSettings, navigateBack)
            SettingsDestination.SAKINAH_SOUNDS -> SakinahSoundsSettingsSubPage(settings, onUpdateSettings, navigateBack)
            SettingsDestination.SAKINAH_PERMISSIONS -> SakinahPermissionsSettingsSubPage(navigateBack)

            SettingsDestination.HOME -> Unit
        }
        return
    }

    val normalizedQuery = searchQuery.trim().lowercase()
    val searchableDestinations = remember {
        SettingsDestination.entries.filter { it != SettingsDestination.HOME && it.parentCategory != SettingsDestination.HOME }
    }
    val matchedSubItems = remember(normalizedQuery) {
        if (normalizedQuery.isEmpty()) emptyList()
        else searchableDestinations.filter { d ->
            d.titleAr.lowercase().contains(normalizedQuery) ||
                d.subtitleAr.lowercase().contains(normalizedQuery) ||
                d.searchKeywords.any { kw -> kw.lowercase().contains(normalizedQuery) || normalizedQuery.contains(kw.lowercase()) }
        }
    }
    val matchedCategories = remember(normalizedQuery) {
        if (normalizedQuery.isEmpty()) SettingsDestination.topLevelCategories
        else SettingsDestination.topLevelCategories.filter { c ->
            c.titleAr.lowercase().contains(normalizedQuery) ||
                c.subtitleAr.lowercase().contains(normalizedQuery) ||
                c.searchKeywords.any { kw -> kw.lowercase().contains(normalizedQuery) || normalizedQuery.contains(kw.lowercase()) }
        }
    }
    val showSupportCard = remember(normalizedQuery) {
        normalizedQuery.isEmpty() || listOf("دعم", "فني", "مساعدة", "تواصل", "تيليجرام", "telegram", "support")
            .any { kw -> kw.contains(normalizedQuery) || normalizedQuery.contains(kw) }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = tokens.spacing.screenPadding),
        contentPadding = PaddingValues(top = 6.dp, bottom = mawaqeetBottomClearance(extra = 12.dp)),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Unified search bar
        item {
            MawaqeetSearchField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = "ابحث في الإعدادات (مثل: خط، ويدجت، هز، إشعارات، نسخ، دعم)...",
                modifier = Modifier.fillMaxWidth().testTag("settings_search_input")
            )
        }

        if (normalizedQuery.isNotEmpty() && matchedSubItems.isNotEmpty()) {
            item {
                Text(
                    "نتائج مباشرة",
                    style = MaterialTheme.typography.labelLarge,
                    color = tokens.goldText,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }
            items(matchedSubItems, key = { "sr_${it.routeKey}" }) { dest ->
                SettingsHubRowCard(
                    title = dest.titleAr,
                    subtitle = "${dest.parentCategory?.titleAr.orEmpty()} • ${dest.subtitleAr}",
                    icon = SettingsDestination.iconFor(dest),
                    testTag = "settings_search_result_${dest.routeKey.lowercase()}",
                    onClick = { activeDest = dest }
                )
            }
        }

        // Exact 6 top-level categories
        items(matchedCategories, key = { it.routeKey }) { cat ->
            SettingsHubRowCard(
                title = cat.titleAr,
                subtitle = cat.subtitleAr,
                icon = SettingsDestination.iconFor(cat),
                testTag = "settings_category_${cat.routeKey.lowercase()}",
                onClick = { activeDest = cat }
            )
        }

        // 7. Inline Technical Support card (NOT a separate page)
        if (showSupportCard) {
            item(key = "inline_technical_support") {
                MawaqeetCard(
                    borderColor = tokens.gold.copy(alpha = 0.45f),
                    contentPadding = 16.dp,
                    modifier = Modifier.fillMaxWidth().testTag("settings_support_inline_card")
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(tokens.gold.copy(alpha = 0.18f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.SupportAgent,
                                    contentDescription = "الدعم الفني",
                                    tint = tokens.goldText
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "الدعم الفني",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "للاستفسارات والاقتراحات أو الإبلاغ عن مشكلة، تواصل معنا مباشرة عبر تيليجرام.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = tokens.secondaryText
                                )
                            }
                        }
                        Button(
                            onClick = { SettingsDestination.openTelegramSupport(context) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("settings_support_telegram_btn")
                        ) {
                            Icon(Icons.Rounded.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("التواصل مع الدعم الفني")
                        }
                    }
                }
            }
        }

        if (normalizedQuery.isNotEmpty() && matchedSubItems.isEmpty() && matchedCategories.isEmpty() && !showSupportCard) {
            item {
                MawaqeetCard {
                    Text(
                        "لا توجد إعدادات مطابقة لبحثك.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = tokens.secondaryText
                    )
                }
            }
        }

        // Exact required footer on general Settings Home page (NOT inside About)
        item {
            Spacer(Modifier.height(8.dp))
            Text(
                text = SettingsDestination.REQUIRED_SETTINGS_FOOTER,
                style = MaterialTheme.typography.bodySmall,
                color = tokens.goldText,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp)
                    .testTag("settings_required_footer")
            )
        }
    }
}

@Composable
private fun SettingsHubRowCard(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    testTag: String,
    onClick: () -> Unit
) {
    val tokens = LocalMawaqeetTokens.current
    MawaqeetCard(
        onClick = onClick,
        contentPadding = 14.dp,
        modifier = Modifier.fillMaxWidth().testTag(testTag)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(tokens.gold.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = tokens.goldText)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = tokens.secondaryText)
            }
            Icon(Icons.Rounded.ChevronLeft, contentDescription = null, tint = tokens.secondaryText)
        }
    }
}

@Composable
internal fun SubPageHeader(title: String, onBack: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
        IconButton(onClick = onBack, modifier = Modifier.testTag("settings_subpage_back_btn")) {
            Icon(Icons.Rounded.ChevronRight, contentDescription = "رجوع")
        }
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun TimeSettingsSubPage(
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
            onUpdateSettings { it.copy(gpsEnabled = true) }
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
                    onUpdateSettings { it.copy(gpsEnabled = true, autoCityUpdateEnabled = true) }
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
                    "لرصد الانتقال بين المدن أثناء إغلاق التطبيق، افتح أذونات مواقيت واختر السماح بالموقع طوال الوقت."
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

    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = tokens.spacing.screenPadding),
        contentPadding = PaddingValues(bottom = mawaqeetBottomClearance(extra = 12.dp)),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item { SubPageHeader("إعدادات الوقت", onBack) }

        item {
            MawaqeetCard {
                Text("نظام الساعة", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                    FilterChip(selected = !settings.use24Hour, onClick = { onUpdateSettings { it.copy(use24Hour = false) } }, label = { Text("12 ساعة") }, modifier = Modifier.weight(1f).heightIn(min = 48.dp))
                    FilterChip(selected = settings.use24Hour, onClick = { onUpdateSettings { it.copy(use24Hour = true) } }, label = { Text("24 ساعة") }, modifier = Modifier.weight(1f).heightIn(min = 48.dp))
                }
            }
        }

        item {
            MawaqeetCard {
                Text("الموقع والمدينة (دون إنترنت)", style = MaterialTheme.typography.titleSmall)
                Text("المدينة الحالية: ${settings.cityNameAr.ifBlank { settings.cityNameEn }.ifBlank { "غير محددة" }} • ${settings.timeZoneId}", style = MaterialTheme.typography.bodySmall, color = tokens.secondaryText)
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("تثبيت المدينة يدوياً", style = MaterialTheme.typography.bodyMedium)
                        Text("عند التثبيت لا يستبدل GPS المدينة المختارة.", style = MaterialTheme.typography.labelSmall, color = tokens.secondaryText)
                    }
                    Switch(checked = settings.locationPinned, onCheckedChange = { pinned -> onUpdateSettings { it.copy(locationPinned = pinned) } })
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("تحديد الموقع عبر GPS", style = MaterialTheme.typography.bodyMedium)
                        Text("يعمل محلياً ولا يرسل الإحداثيات إلى أي خادم.", style = MaterialTheme.typography.labelSmall, color = tokens.secondaryText)
                    }
                    Switch(
                        checked = settings.gpsEnabled,
                        onCheckedChange = { enabled ->
                            if (!enabled) onUpdateSettings { it.copy(gpsEnabled = false) }
                            else {
                                val hasFg = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                                    ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
                                if (hasFg) onUpdateSettings { it.copy(gpsEnabled = true) }
                                else foregroundLocationLauncher.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION))
                            }
                        }
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("تحديث المدينة في الخلفية عند السفر (اختياري)", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            when {
                                settings.locationPinned -> "متوقف لأن المدينة مثبتة يدوياً."
                                !settings.gpsEnabled -> "فعّل GPS أولاً."
                                !backgroundLocationGranted -> "يتطلب إذن الموقع طوال الوقت للعمل أثناء إغلاق التطبيق."
                                else -> "تحديث ذكي عند الانتقال الجغرافي المهم."
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = tokens.secondaryText
                        )
                    }
                    Switch(
                        checked = settings.autoCityUpdateEnabled,
                        enabled = settings.gpsEnabled && !settings.locationPinned,
                        onCheckedChange = { enabled ->
                            if (!enabled) onUpdateSettings { it.copy(autoCityUpdateEnabled = false) }
                            else {
                                val hasFg = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                                    ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
                                when {
                                    !hasFg -> {
                                        pendingAutoEnableAfterForegroundGrant = true
                                        foregroundLocationLauncher.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION))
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
                            foregroundLocationLauncher.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION))
                        } else {
                            if (!settings.gpsEnabled) onUpdateSettings { it.copy(gpsEnabled = true) }
                            detectCurrentLocationNow()
                        }
                    },
                    enabled = !isLocatingNow && !settings.locationPinned,
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp).heightIn(min = 48.dp).testTag("settings_detect_location_btn")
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
                MawaqeetSearchField(
                    value = cityQuery,
                    onValueChange = { cityQuery = it },
                    placeholder = "ابحث عن مدينة في العالم العربي...",
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
                )
                if (geoImporting || searching) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
                }
                citySearchError?.let { message ->
                    Text("تعذر تحميل المدن: $message", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { citySearchRetry++ }, enabled = !searching) { Text("إعادة المحاولة") }
                }
                cityResults.take(15).forEach { place ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable {
                                scope.launch {
                                    val selectedZone = if (settings.manualTimeZoneEnabled) settings.timeZoneId
                                    else onResolveTimeZone(place.latitude, place.longitude, place.timeZoneId)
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
                            Text(place.timeZoneId, style = MaterialTheme.typography.labelSmall, color = tokens.secondaryText)
                        }
                    }
                }
            }
        }

        item {
            MawaqeetCard {
                Text("طريقة الحساب والمذهب والمنطقة الزمنية", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(CalculationMethod.entries) { m ->
                        FilterChip(
                            selected = settings.calculationMethod == m.name,
                            onClick = { onUpdateSettings { it.copy(calculationMethod = m.name) } },
                            label = { Text(m.labelAr) },
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                    Madhhab.entries.forEach { md ->
                        FilterChip(
                            selected = settings.madhhab == md.name,
                            onClick = { onUpdateSettings { it.copy(madhhab = md.name) } },
                            label = { Text(md.labelAr) },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        )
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
                                } else settings.timeZoneId
                                onUpdateSettings { it.copy(manualTimeZoneEnabled = !automatic, timeZoneId = selectedZone) }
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
                    LazyColumn(modifier = Modifier.heightIn(max = 220.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        items(filteredTimeZones) { tz ->
                            TextButton(
                                onClick = { onUpdateSettings { it.copy(timeZoneId = tz, manualTimeZoneEnabled = true) } },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text(tz, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Start) }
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
    quietHoursPeriods: List<QuietHoursPeriodEntity>,
    onUpsertQuietHoursPeriod: (QuietHoursPeriodEntity) -> Unit,
    onDeleteQuietHoursPeriod: (QuietHoursPeriodEntity) -> Unit,
    onUpdateSettings: ((AppSettingsEntity) -> AppSettingsEntity) -> Unit,
    onUpsertGroup: (NotificationGroupEntity) -> Unit,
    onOpenShakeSettings: () -> Unit,
    onBack: () -> Unit
) {
    val tokens = LocalMawaqeetTokens.current
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scheduler = remember(context) { ReminderScheduler(context) }
    var permStatus by remember { mutableStateOf(scheduler.checkPermissions()) }
    var editingPeriod by remember { mutableStateOf<QuietHoursPeriodEntity?>(null) }
    var addingPeriod by remember { mutableStateOf(false) }

    val notifPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        permStatus = scheduler.checkPermissions()
        if (!granted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            openAndroidNotificationSettings(context)
        }
    }

    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) permStatus = scheduler.checkPermissions()
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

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

        // System Readiness & Notification Channel Settings Card
        item {
            MawaqeetCard(
                borderColor = if (permStatus.fullyReady) tokens.successColor.copy(alpha = 0.4f) else tokens.warningColor.copy(alpha = 0.6f)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("جاهزية الإشعارات والتنبيهات الدقيقة", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text(
                        if (permStatus.notificationsGranted) "✓ إذن الإشعارات مفعّل" else "⚠ إذن الإشعارات غير مفعّل في النظام",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (permStatus.notificationsGranted) tokens.successColor else tokens.errorColor
                    )
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        Text(
                            if (permStatus.exactAlarmsGranted) "✓ إذن التنبيهات الدقيقة مفعّل" else "⚠ إذن التنبيهات الدقيقة غير مفعّل — قد تتأخر الأذانات والتذكيرات",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (permStatus.exactAlarmsGranted) tokens.successColor else tokens.warningColor
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        if (!permStatus.notificationsGranted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            Button(
                                onClick = { notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("settings_request_notif_perm_btn")
                            ) { Text("منح إذن الإشعارات") }
                        } else {
                            OutlinedButton(
                                onClick = { openAndroidNotificationSettings(context) },
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("settings_open_android_notif_btn")
                            ) { Text("قنوات أندرويد") }
                        }
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !permStatus.exactAlarmsGranted) {
                            OutlinedButton(
                                onClick = {
                                    val i = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${context.packageName}"))
                                    runCatching { context.startActivity(i) }
                                },
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                            ) { Text("التنبيه الدقيق") }
                        }
                    }
                    if (!permStatus.notificationsGranted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        OutlinedButton(
                            onClick = { openAndroidNotificationSettings(context) },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("settings_open_android_notif_btn")
                        ) { Text("فتح إعدادات الإشعارات في النظام") }
                    }
                }
            }
        }

        // General Controls
        item {
            MawaqeetCard {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text("تفعيل جميع الإشعارات", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    Switch(checked = settings.globalNotifsEnabled, onCheckedChange = { onUpdateSettings { s -> s.copy(globalNotifsEnabled = it) } })
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("إشعار العدّاد التنازلي الدائم للصلاة", style = MaterialTheme.typography.bodyMedium)
                        Text("يبقى دون صوت ويعرض الصلاة القادمة والوقت المتبقي.", style = MaterialTheme.typography.labelSmall, color = tokens.secondaryText)
                    }
                    Switch(
                        checked = settings.persistentPrayerNotifEnabled,
                        onCheckedChange = { onUpdateSettings { s -> s.copy(persistentPrayerNotifEnabled = it) } },
                        modifier = Modifier.testTag("settings_persistent_prayer_notif_switch")
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text("إخفاء المحتوى الحساس على شاشة القفل", modifier = Modifier.weight(1f))
                    Switch(checked = settings.hideSensitiveNotifContent, onCheckedChange = { onUpdateSettings { s -> s.copy(hideSensitiveNotifContent = it) } })
                }
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = tokens.cardBorderColor)
                // Clean pointer to relocated Shake-to-Stop inside Sakinah Settings
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(tokens.corners.small))
                        .clickable { onOpenShakeSettings() }
                        .padding(vertical = 4.dp)
                ) {
                    Icon(Icons.Rounded.Vibration, contentDescription = null, tint = tokens.goldText, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("إعدادات الإيقاف بالهز", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                        Text("متوفرة الآن داخل إعدادات سكينة ← الإيقاف بالهز", style = MaterialTheme.typography.labelSmall, color = tokens.secondaryText)
                    }
                    Icon(Icons.Rounded.ChevronLeft, contentDescription = null, tint = tokens.secondaryText)
                }
            }
        }

        // Quiet Hours Card
        item {
            MawaqeetCard {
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
                                        modifier = Modifier.weight(1f).clickable { editingPeriod = period }.padding(horizontal = 8.dp, vertical = 4.dp)
                                    ) {
                                        Text(
                                            "${period.startTime} - ${period.endTime}" + (if (period.label.isNotBlank()) " • ${period.label}" else ""),
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium
                                        )
                                        if (overnight) {
                                            Text("يمتد بعد منتصف الليل", style = MaterialTheme.typography.labelSmall, color = tokens.goldText)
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

        // Categorized Notification Groups with direct Android channel settings buttons
        item {
            Text(
                "فئات الإشعارات والتنبيهات",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = tokens.goldText,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }
        items(groups, key = { it.groupKey }) { g ->
            MawaqeetCard(contentPadding = 12.dp) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(g.labelAr, style = MaterialTheme.typography.titleSmall)
                        Text(
                            if (g.inheritGlobal) "يرث الإعدادات العامة" else "إعداد مخصّص",
                            style = MaterialTheme.typography.labelSmall,
                            color = tokens.secondaryText
                        )
                    }
                    IconButton(onClick = {
                        openAndroidNotificationSettings(context, channelIdForNotificationGroup(g.groupKey))
                    }) {
                        Icon(Icons.Rounded.Tune, contentDescription = "إعدادات القناة في أندرويد", tint = tokens.secondaryText)
                    }
                    Switch(
                        checked = g.enabledOverride,
                        onCheckedChange = { onUpsertGroup(g.copy(inheritGlobal = false, enabledOverride = it)) }
                    )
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
    onOpenSakinahSounds: () -> Unit,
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
                Text("جاهزية الصوت والتنبيهات الدقيقة", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(6.dp))
                Text(
                    if (permStatus.notificationsGranted) "✓ إذن الإشعارات مفعّل" else "⚠ إذن الإشعارات غير مفعّل — قد لا تظهر التنبيهات",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (permStatus.notificationsGranted) tokens.successColor else tokens.errorColor
                )
                Text(
                    if (permStatus.exactAlarmsGranted) "✓ إذن التنبيهات الدقيقة مفعّل" else "⚠ إذن التنبيهات الدقيقة غير مفعّل — قد تتأخر الأذانات",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (permStatus.exactAlarmsGranted) tokens.successColor else tokens.warningColor
                )
                if (!permStatus.fullyReady) {
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        if (!permStatus.notificationsGranted) {
                            Button(
                                onClick = { openAndroidNotificationSettings(context) },
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                            ) { Text("تفعيل الإشعارات") }
                        }
                        if (!permStatus.exactAlarmsGranted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            OutlinedButton(
                                onClick = {
                                    val i = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${context.packageName}"))
                                    runCatching { context.startActivity(i) }
                                },
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                            ) { Text("التنبيه الدقيق") }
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
                Button(
                    onClick = {
                        player.playPreview(
                            if (!settings.customSoundUri.isNullOrBlank()) "CUSTOM" else "SOFT_BELL",
                            settings.globalSoundVolume,
                            settings.customSoundUri,
                            isAdhan = false
                        )
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("تجربة الصوت")
                }
            }
        }
        item {
            MawaqeetCard {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("اختصارات قنوات الصوت", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text(
                        "تم الاحتفاظ بالأذان الافتراضي كما هو. يمكنك ضبط أصوات سكينة وقناة الأذان مباشرة من هنا.",
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.secondaryText
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { openAndroidNotificationSettings(context, NotificationChannels.PRAYER) },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        ) { Text("قناة الأذان") }
                        OutlinedButton(
                            onClick = onOpenSakinahSounds,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        ) { Text("أصوات سكينة") }
                    }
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
                        Switch(checked = settings.homeCarouselShowIndicators, onCheckedChange = { onUpdateSettings { s -> s.copy(homeCarouselShowIndicators = it) } })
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
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } }
    )
}
