package com.example

import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color as AndroidColor
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.fragment.app.FragmentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.platform.AppLockHelper
import com.example.platform.LocalCrypto
import com.example.platform.MawaqeetWidgetRenderer
import com.example.platform.PatternLockGrid
import com.example.platform.PrayerCountdownNotifier
import com.example.ui.MainViewModel
import com.example.ui.components.MawaqeetCard
import com.example.ui.components.MawaqeetFloatingBottomBar
import com.example.ui.components.MawaqeetScreenBackground
import com.example.ui.components.MawaqeetStartupScreen
import com.example.ui.components.MawaqeetTopBar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import com.example.ui.screens.adhkar.AdhkarHubScreen
import com.example.ui.screens.adhkar.AdhkarListScreen
import com.example.ui.screens.adhkar.MosqueAdhkarHubScreen
import com.example.ui.screens.adhkar.WadhkuruAllahScreen
import com.example.ui.screens.appointments.*
import com.example.ui.screens.calendar.CalendarScreen
import com.example.ui.screens.home.HomeAndNavRegistry
import com.example.ui.screens.home.HomeScreen
import com.example.ui.screens.notes.NotesScreen
import com.example.ui.screens.onboarding.OnboardingScreen
import com.example.ui.screens.prayer.*
import com.example.ui.screens.sakinah.SakinahScreen
import com.example.ui.screens.settings.SettingsScreen
import com.example.ui.screens.settings.TrashHubScreen
import com.example.ui.screens.study.StudyScreen
import com.example.ui.screens.tasbeeh.TasbeehScreen
import com.example.ui.screens.tasks.TasksScreen
import com.example.ui.theme.*
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect

/**
 * Collect a screen's Room-backed flow only while its destination is active.
 * The latest value is retained as the initial value when the destination is revisited.
 */
@Composable
private fun <T> Flow<T>.collectAsStateWhen(
    active: Boolean,
    initialValue: T
): State<T> = produceState(initialValue = initialValue, key1 = this, key2 = active) {
    if (active) collect { value = it }
}

class MainActivity : FragmentActivity() {
    private val pendingRouteState = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pendingRouteState.value = intent?.getStringExtra(PrayerCountdownNotifier.EXTRA_OPEN_ROUTE)
        enableEdgeToEdge()
        setContent {
            val pendingRoute by pendingRouteState
            MawaqeetRootApp(
                pendingDeepLinkRoute = pendingRoute,
                onDeepLinkConsumed = { pendingRouteState.value = null }
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.getStringExtra(PrayerCountdownNotifier.EXTRA_OPEN_ROUTE)?.let {
            pendingRouteState.value = it
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        lifecycleScope.launch(Dispatchers.IO) {
            MawaqeetWidgetRenderer.updateAllWidgetsSuspend(applicationContext)
            com.example.platform.MawaqeetTasksWidget.requestRefresh(applicationContext)
            com.example.platform.MawaqeetNotesWidget.requestRefresh(applicationContext)
            com.example.platform.MawaqeetTasbihWidget.requestRefresh(applicationContext)
        }
    }
}

private val PRIMARY_TAB_ROOTS = setOf(
    "home",
    "prayer_hub",
    "adhkar_hub",
    "appointments_hub",
    "tasks",
    "calendar",
    "notes",
    "sakinah",
    "settings",
    "tasbeeh"
)

@Composable
private fun MawaqeetRootApp(
    vm: MainViewModel = viewModel(),
    pendingDeepLinkRoute: String? = null,
    onDeepLinkConsumed: () -> Unit = {}
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val activity = context as? FragmentActivity
    val db = remember(context) { (context.applicationContext as MawaqeetApp).container.database }
    val navController = rememberNavController()
    val backEntry by navController.currentBackStackEntryAsState()
    val route = backEntry?.destination?.route ?: "home"

    val isLoaded by vm.isLoaded.collectAsStateWithLifecycle()
    val initError by vm.initError.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val nowMillis by vm.nowMillis.collectAsStateWhen(
        active = route in setOf("home", "obligatory_prayers", "sakinah", "financial", "normal_appointments", "study", "travel"),
        initialValue = vm.nowMillis.value
    )
    val prayerConfigs by vm.prayerConfigs.collectAsStateWhen(
        active = route in setOf("home", "obligatory_prayers"),
        initialValue = vm.prayerConfigs.value
    )
    val prayerNotifications by vm.prayerNotifications.collectAsStateWhen(
        active = route == "obligatory_prayers",
        initialValue = vm.prayerNotifications.value
    )
    val sunnahProgress by vm.sunnahProgress.collectAsStateWhen(
        active = route == "sunnah_rawatib",
        initialValue = vm.sunnahProgress.value
    )
    val allDhikrs by vm.allDhikrs.collectAsStateWhen(
        active = route in setOf("adhkar_hub", "mosque_adhkar_hub", "wadhkuru_allah") || route.startsWith("adhkar_list/"),
        initialValue = vm.allDhikrs.value
    )
    val tasbeehList by vm.tasbeehList.collectAsStateWhen(
        active = route == "tasbeeh",
        initialValue = vm.tasbeehList.value
    )
    val categories by vm.timeBlockCategories.collectAsStateWhen(
        active = route == "calendar",
        initialValue = vm.timeBlockCategories.value
    )
    val events by vm.calendarEvents.collectAsStateWhen(
        active = route in setOf("calendar", "normal_appointments", "study"),
        initialValue = vm.calendarEvents.value
    )
    val eventsForExpansion by vm.calendarEventsForExpansion.collectAsStateWhen(
        active = route == "calendar",
        initialValue = vm.calendarEventsForExpansion.value
    )
    val tasks by vm.tasks.collectAsStateWhen(
        active = route in setOf("calendar", "tasks", "settings", "trash_hub", "travel"),
        initialValue = vm.tasks.value
    )
    val notes by vm.notes.collectAsStateWhen(
        active = route in setOf("notes", "settings", "trash_hub"),
        initialValue = vm.notes.value
    )
    val occasions by vm.occasions.collectAsStateWhen(
        active = route == "occasions",
        initialValue = vm.occasions.value
    )
    val medPeople by vm.medicationPeople.collectAsStateWhen(
        active = route == "medication",
        initialValue = vm.medicationPeople.value
    )
    val medications by vm.medications.collectAsStateWhen(
        active = route == "medication",
        initialValue = vm.medications.value
    )
    val medicationReminders by vm.medicationReminders.collectAsStateWhen(
        active = route == "medication",
        initialValue = vm.medicationReminders.value
    )
    val doseLogs by vm.doseLogs.collectAsStateWhen(
        active = route == "medication",
        initialValue = vm.doseLogs.value
    )
    val obligations by vm.obligations.collectAsStateWhen(
        active = route == "financial",
        initialValue = vm.obligations.value
    )
    val allInstallments by vm.allInstallments.collectAsStateWhen(
        active = route == "financial",
        initialValue = vm.allInstallments.value
    )
    val distinctParties by vm.distinctParties.collectAsStateWhen(
        active = route == "financial",
        initialValue = vm.distinctParties.value
    )

    // Extended v2 flows
    val studySubjects by vm.studySubjects.collectAsStateWhen(
        active = route == "study",
        initialValue = vm.studySubjects.value
    )
    val studyItems by vm.studyItems.collectAsStateWhen(
        active = route == "study",
        initialValue = vm.studyItems.value
    )
    val studyCrossRefs by vm.studyCrossRefs.collectAsStateWhen(
        active = route == "study",
        initialValue = vm.studyCrossRefs.value
    )
    val studyStatHistory by vm.studyStatHistory.collectAsStateWhen(
        active = route == "study",
        initialValue = vm.studyStatHistory.value
    )
    val trips by vm.trips.collectAsStateWhen(
        active = route == "travel",
        initialValue = vm.trips.value
    )
    val trashedTrips by vm.trashedTrips.collectAsStateWhen(
        active = route in setOf("settings", "trash_hub", "travel"),
        initialValue = vm.trashedTrips.value
    )
    val tripStops by vm.tripStops.collectAsStateWhen(
        active = route == "travel",
        initialValue = vm.tripStops.value
    )
    val tripBookings by vm.tripBookings.collectAsStateWhen(
        active = route == "travel",
        initialValue = vm.tripBookings.value
    )
    val tripTravelers by vm.tripTravelers.collectAsStateWhen(
        active = route == "travel",
        initialValue = vm.tripTravelers.value
    )
    val tripAttachments by vm.tripAttachments.collectAsStateWhen(
        active = route == "travel",
        initialValue = vm.tripAttachments.value
    )
    val tripReminders by vm.tripReminders.collectAsStateWhen(
        active = route == "travel",
        initialValue = vm.tripReminders.value
    )
    val tripPrepTasks by vm.tripPrepTasks.collectAsStateWhen(
        active = route == "travel",
        initialValue = vm.tripPrepTasks.value
    )
    val noteFolders by vm.noteFolders.collectAsStateWhen(
        active = route == "notes",
        initialValue = vm.noteFolders.value
    )
    val noteFolderRefs by vm.noteFolderRefs.collectAsStateWhen(
        active = route == "notes",
        initialValue = vm.noteFolderRefs.value
    )
    val noteLabels by vm.noteLabels.collectAsStateWhen(
        active = route == "notes",
        initialValue = vm.noteLabels.value
    )
    val noteLabelRefs by vm.noteLabelRefs.collectAsStateWhen(
        active = route == "notes",
        initialValue = vm.noteLabelRefs.value
    )
    val noteAttachments by vm.noteAttachments.collectAsStateWhen(
        active = route == "notes",
        initialValue = vm.noteAttachments.value
    )
    val taskFolders by vm.taskFolders.collectAsStateWhen(
        active = route == "tasks",
        initialValue = vm.taskFolders.value
    )
    val taskCategories by vm.taskCategories.collectAsStateWhen(
        active = route == "tasks",
        initialValue = vm.taskCategories.value
    )
    val taskProjects by vm.taskProjects.collectAsStateWhen(
        active = route == "tasks",
        initialValue = vm.taskProjects.value
    )
    val taskHistory by vm.taskHistory.collectAsStateWhen(
        active = route == "tasks",
        initialValue = vm.taskHistory.value
    )
    val sakinahAppLists by vm.sakinahAppLists.collectAsStateWhen(
        active = route == "sakinah",
        initialValue = vm.sakinahAppLists.value
    )
    val sakinahPresets by vm.sakinahPresets.collectAsStateWhen(
        active = route in setOf("sakinah", "study"),
        initialValue = vm.sakinahPresets.value
    )
    val sakinahSchedules by vm.sakinahSchedules.collectAsStateWhen(
        active = route == "sakinah",
        initialValue = vm.sakinahSchedules.value
    )
    val sakinahSessions by vm.sakinahSessions.collectAsStateWhen(
        active = route == "sakinah",
        initialValue = vm.sakinahSessions.value
    )
    val sakinahBlockedWebsites by vm.sakinahBlockedWebsites.collectAsStateWithLifecycle()
    val sakinahAuthorityState by vm.sakinahAuthorityState.collectAsStateWithLifecycle()
    val sakinahDailyLimits by vm.sakinahDailyLimits.collectAsStateWhen(
        active = route == "sakinah",
        initialValue = vm.sakinahDailyLimits.value
    )
    val notificationGroups by vm.notificationGroups.collectAsStateWhen(
        active = route == "settings",
        initialValue = vm.notificationGroups.value
    )
    val backupHistory by vm.backupHistory.collectAsStateWhen(
        active = route == "settings",
        initialValue = vm.backupHistory.value
    )
    val occasionAttachments by vm.occasionAttachments.collectAsStateWhen(
        active = route == "occasions",
        initialValue = vm.occasionAttachments.value
    )
    val customSounds by vm.customSounds.collectAsStateWhen(
        active = route in setOf("obligatory_prayers", "wadhkuru_allah", "calendar", "tasks", "notes", "settings", "normal_appointments", "occasions", "medication", "financial", "study", "travel"),
        initialValue = vm.customSounds.value
    )
    val carouselItems by vm.upcomingCarouselItems.collectAsStateWhen(
        active = route == "home",
        initialValue = vm.upcomingCarouselItems.value
    )

    // Independent FLAG_SECURE toggle: only active when BOTH appLockEnabled AND recentAppsPrivacyEnabled are true
    LaunchedEffect(settings.appLockEnabled, settings.recentAppsPrivacyEnabled) {
        activity?.window?.let { win ->
            if (settings.appLockEnabled && settings.recentAppsPrivacyEnabled) {
                win.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
            } else {
                win.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
        }
    }

    var sessionUnlocked by remember { mutableStateOf(false) }
    var lastBackgroundedMillis by remember { mutableLongStateOf(0L) }
    val currentSettings by rememberUpdatedState(settings)

    DisposableEffect(lifecycleOwner, vm) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> {
                    lastBackgroundedMillis = System.currentTimeMillis()
                }
                Lifecycle.Event.ON_RESUME -> {
                    vm.refreshLocationIfNeeded()
                    val suppressRelock = com.example.platform.SystemIntentGuard.consumeIfSuppressed()
                    val s = currentSettings
                    if (!suppressRelock && s.appLockEnabled && AppLockHelper.shouldRelock(
                            lastBackgroundedMillis,
                            System.currentTimeMillis(),
                            s.appLockTimeoutSeconds
                        )
                    ) {
                        sessionUnlocked = false
                    }
                    lastBackgroundedMillis = 0L
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Font, text size, spacing, contrast, corner radius, background, and ThemeMode ALL apply IMMEDIATELY
    MawaqeetTheme(
        isDark = settings.isDarkMode,
        themeMode = ThemeMode.fromKey(settings.themeMode, settings.isDarkMode),
        highContrast = settings.highContrast,
        cardStyle = CardStyleMode.fromKey(settings.cardStyle),
        spacing = SpacingMode.fromKey(settings.spacingMode),
        textSize = TextSizeMode.fromKey(settings.textSizeMode),
        textScaleDelta = settings.textScaleDelta,
        cornerRadiusDp = settings.cornerRadiusDp,
        appBgMode = settings.appBgMode,
        appBgColorHex = settings.appBgColorHex,
        activeFont = AppFontOption.fromKey(settings.fontKey),
        hapticsEnabled = settings.hapticsEnabled,
        soundsEnabled = settings.soundsEnabled,
        use24Hour = settings.use24Hour,
        hijriOffset = settings.hijriOffset,
        primaryCalendarSystem = settings.primaryCalendarSystem,
        dateFormatPattern = settings.dateFormatPattern,
        timeZoneId = settings.timeZoneId
    ) {
        val isDarkActive = LocalMawaqeetTokens.current.isDark
        LaunchedEffect(isDarkActive) {
            activity?.enableEdgeToEdge(
                statusBarStyle = if (isDarkActive) {
                    SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                } else {
                    SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                },
                navigationBarStyle = if (isDarkActive) {
                    SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                } else {
                    SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                }
            )
        }
        if (!isLoaded) {
            MawaqeetStartupScreen(
                errorMessage = initError,
                onRetry = vm::retryInitialization
            )
            return@MawaqeetTheme
        }

        if (!settings.onboardingCompleted) {
            OnboardingScreen(
                settings = settings,
                onSearchCities = { q -> vm.searchGeoPlaces(q) },
                onFindNearestCity = { lat, lon -> vm.findNearestGeoPlace(lat, lon) },
                onResolveTimeZone = { lat, lon, fallback -> vm.resolveTimeZoneId(lat, lon, fallback) },
                onUpdateSettings = vm::updateSettings,
                onComplete = vm::completeOnboarding
            )
            return@MawaqeetTheme
        }

        // Local App Lock Gate (supports PIN, PATTERN, and BIOMETRIC with mandatory PIN/Pattern fallback)
        val hasAppLockCredential = !settings.appLockPinHash.isNullOrBlank() || !settings.appLockPatternHash.isNullOrBlank()
        if (settings.appLockEnabled && hasAppLockCredential && !sessionUnlocked) {
            AppLockGate(
                settings = settings,
                activity = activity,
                onUnlocked = { sessionUnlocked = true }
            )
            return@MawaqeetTheme
        }

        val isRootDestination = route in PRIMARY_TAB_ROOTS
        var hideBottomBarForNoteEditor by remember { mutableStateOf(false) }

        LaunchedEffect(pendingDeepLinkRoute, isLoaded) {
            val target = pendingDeepLinkRoute
            if (isLoaded && !target.isNullOrBlank()) {
                runCatching {
                    navController.navigate(target) {
                        popUpTo("home") { saveState = true }
                        launchSingleTop = true
                        restoreState = true
                    }
                }
                onDeepLinkConsumed()
            }
        }

        val pageTitle = when {
            route == "home" -> "مواقيت"
            route == "prayer_hub" -> "الصلاة"
            route == "obligatory_prayers" -> "الصلوات المكتوبة"
            route == "sunnah_rawatib" -> "السنن الرواتب"
            route == "eclipse_prayer" -> "صلاة الخسوف والكسوف"
            route == "istikhara_prayer" -> "صلاة الاستخارة"
            route == "duha_prayer" -> "صلاة الضحى"
            route == "adhkar_hub" -> "الأذكار"
            route == "mosque_adhkar_hub" -> "أذكار المسجد"
            route.startsWith("adhkar_list/") -> backEntry?.arguments?.getString("title") ?: "الأذكار"
            route == "wadhkuru_allah" -> "واذكروا الله"
            route == "tasbeeh" -> "السبحة"
            route == "calendar" -> "التقويم"
            route == "tasks" -> "المهام"
            route == "notes" -> "الملاحظات"
            route == "sakinah" -> "سكينة"
            route == "settings" -> "الإعدادات"
            route == "trash_hub" -> "سلة المهملات"
            route == "appointments_hub" -> "المواعيد"
            route == "normal_appointments" -> "المواعيد"
            route == "occasions" -> "المناسبات"
            route == "medication" -> "الدواء"
            route == "financial" -> "الالتزامات المالية"
            route == "study" -> "الدراسة"
            route == "travel" -> "السفر والرحلات"
            else -> "مواقيت"
        }

        val bottomNavItems = remember(settings.bottomNavCsv) {
            HomeAndNavRegistry.resolveBottomNav(settings.bottomNavCsv)
        }

        val bgVariant = when (route) {
            "home" -> 0
            "calendar", "settings" -> 1
            else -> 2
        }

        MawaqeetScreenBackground(variant = bgVariant) {
            Scaffold(
                containerColor = Color.Transparent,
                topBar = {
                    val isDarkCurrent = LocalMawaqeetTokens.current.isDark
                    MawaqeetTopBar(
                        title = pageTitle,
                        showBack = !isRootDestination,
                        onBack = { navController.popBackStack() },
                        isDark = isDarkCurrent,
                        onToggleDark = {
                            val nextDark = !isDarkCurrent
                            vm.updateSettings {
                                it.copy(isDarkMode = nextDark, themeMode = if (nextDark) "DARK" else "LIGHT")
                            }
                        }
                    )
                }
            ) { innerPadding ->
                NavHost(
                    navController = navController,
                    startDestination = "home",
                    modifier = Modifier.fillMaxSize().padding(top = innerPadding.calculateTopPadding())
                ) {
                    composable("home") {
                        HomeScreen(
                            settings = settings,
                            prayerConfigs = prayerConfigs,
                            carouselItems = carouselItems,
                            nowMillis = nowMillis,
                            onOpenObligatoryPrayers = { navController.navigate("obligatory_prayers") },
                            onNavigateSection = { dest -> navController.navigate(dest) },
                            onIncrementSalawat = vm::incrementSalawat,
                            onResetSalawat = vm::resetSalawat,
                            onAdvanceDhikrCard = vm::advanceDhikrCard,
                            onResetDhikrCard = vm::resetDhikrCard,
                            bottomBarHeight = innerPadding
                        )
                    }
                    composable("prayer_hub") {
                        PrayerHubScreen(onOpenDestination = { navController.navigate(it) })
                    }
                    composable("obligatory_prayers") {
                        ObligatoryPrayersScreen(
                            settings = settings,
                            prayerConfigs = prayerConfigs,
                            nowMillis = nowMillis,
                            prayerNotifications = prayerNotifications,
                            customSounds = customSounds,
                            onSaveConfig = vm::savePrayerConfig,
                            onTogglePrayerSnooze = { enabled -> vm.updateSettings { it.copy(prayerSnoozeEnabled = enabled) } },
                            onUpsertPrayerNotification = vm::upsertPrayerNotification,
                            onDeletePrayerNotification = vm::deletePrayerNotification,
                            onAddCustomSound = vm::upsertCustomSound,
                            onRemoveCustomSound = vm::deleteCustomSound,
                            onRenameCustomSound = vm::renameCustomSound,
                            onCheckSoundUsages = vm::findSoundUsages
                        )
                    }
                    composable("sunnah_rawatib") {
                        SunnahRawatibScreen(progress = sunnahProgress, onTapCell = vm::tapSunnahCell)
                    }
                    composable("eclipse_prayer") { PrayerArticleScreen("صلاة الخسوف والكسوف") }
                    composable("istikhara_prayer") { PrayerArticleScreen("صلاة الاستخارة") }
                    composable("duha_prayer") { PrayerArticleScreen("صلاة الضحى") }

                    composable("adhkar_hub") {
                        AdhkarHubScreen(
                            allDhikrs = allDhikrs,
                            onOpenCategory = { key, title -> navController.navigate("adhkar_list/$key/$title") },
                            onOpenMosqueHub = { navController.navigate("mosque_adhkar_hub") },
                            onOpenWadhkuru = { navController.navigate("wadhkuru_allah") }
                        )
                    }
                    composable("mosque_adhkar_hub") {
                        MosqueAdhkarHubScreen(
                            allDhikrs = allDhikrs,
                            onOpenSubSection = { key, title -> navController.navigate("adhkar_list/$key/$title") }
                        )
                    }
                    composable(
                        route = "adhkar_list/{key}/{title}",
                        arguments = listOf(
                            navArgument("key") { type = NavType.StringType },
                            navArgument("title") { type = NavType.StringType }
                        )
                    ) { entry ->
                        val k = entry.arguments?.getString("key") ?: "MORNING"
                        val t = entry.arguments?.getString("title") ?: "الأذكار"
                        AdhkarListScreen(
                            categoryKey = k,
                            categoryTitle = t,
                            allDhikrs = allDhikrs,
                            onAdvance = vm::advanceDhikr,
                            onAddUserDhikr = vm::addUserDhikr,
                            onEditDhikr = vm::editDhikrItem,
                            onDeleteDhikr = vm::deleteDhikr,
                            onMoveDhikr = vm::moveDhikr,
                            onResetCategory = vm::resetDhikrCategory
                        )
                    }
                    composable("wadhkuru_allah") {
                        WadhkuruAllahScreen(
                            settings = settings,
                            allDhikrs = allDhikrs,
                            customSounds = customSounds,
                            onUpdateSettings = vm::updateSettings,
                            onToggleOverlayService = vm::toggleFloatingDhikrService,
                            onUpsertDhikr = vm::upsertDhikr,
                            onUpdateDhikr = vm::updateDhikr,
                            onAddCustomSound = vm::upsertCustomSound,
                            onRemoveCustomSound = vm::deleteCustomSound
                        )
                    }
                    composable("tasbeeh") {
                        TasbeehScreen(
                            settings = settings,
                            tasbeehList = tasbeehList,
                            onUpdateSettings = vm::updateSettings,
                            onUpsert = vm::upsertTasbeeh,
                            onDelete = vm::deleteTasbeeh,
                            onCountDelta = vm::incrementTasbeeh,
                            onResetRound = vm::resetTasbeehRound,
                            onResetAll = vm::resetTasbeehAll,
                            onApplyGroup = vm::applyTasbeehGroup
                        )
                    }
                    composable("calendar") {
                        CalendarScreen(
                            settings = settings,
                            events = eventsForExpansion,
                            categories = categories,
                            tasks = tasks,
                            customSounds = customSounds,
                            onUpdateSettings = vm::updateSettings,
                            onUpsertEvent = vm::upsertEvent,
                            onDeleteEvent = vm::deleteEvent,
                            onRecurringEdit = vm::applyRecurringEdit,
                            onRecurringDelete = vm::applyRecurringDelete,
                            onUpsertCategory = vm::upsertCategory,
                            onDeleteCategory = vm::deleteCategory,
                            onChangeBlockColorSingle = vm::changeBlockColorSingle,
                            onChangeCategoryAndAllBlocksColor = vm::changeCategoryAndAllBlocksColor,
                            onToggleTask = { t -> vm.upsertTask(t.copy(isCompleted = !t.isCompleted)) },
                            onAddCustomSound = vm::upsertCustomSound,
                            onRemoveCustomSound = vm::deleteCustomSound
                        )
                    }
                    composable("tasks") {
                        TasksScreen(
                            settings = settings,
                            tasks = tasks,
                            folders = taskFolders,
                            categories = taskCategories,
                            projects = taskProjects,
                            history = taskHistory,
                            customSounds = customSounds,
                            onUpdateSettings = vm::updateSettings,
                            onUpsertTask = vm::upsertTask,
                            onDeleteParentTask = vm::deleteParentTask,
                            onRestoreTask = vm::restoreTask,
                            onDeleteTaskPermanent = vm::deleteTaskPermanent,
                            onUpsertFolder = vm::upsertTaskFolder,
                            onUpsertProject = vm::upsertTaskProject,
                            onAddCustomSound = vm::upsertCustomSound,
                            onRemoveCustomSound = vm::deleteCustomSound,
                            onRenameCustomSound = vm::renameCustomSound,
                            onCheckSoundUsages = vm::findSoundUsages
                        )
                    }
                    composable("notes") {
                        NotesScreen(
                            settings = settings,
                            notes = notes,
                            folders = noteFolders,
                            folderRefs = noteFolderRefs,
                            labels = noteLabels,
                            labelRefs = noteLabelRefs,
                            attachments = noteAttachments,
                            customSounds = customSounds,
                            onUpdateSettings = vm::updateSettings,
                            onUpsertNote = vm::upsertNote,
                            onUpsertNoteReturningId = vm::upsertNoteReturningId,
                            onEditorOpenChanged = { hideBottomBarForNoteEditor = it },
                            onDeleteNotePermanent = vm::deleteNotePermanent,
                            onTrashNotes = vm::trashNotes,
                            onRestoreNotes = vm::restoreNotes,
                            onUpsertFolder = vm::upsertNoteFolder,
                            onDeleteFolder = vm::deleteNoteFolder,
                            onToggleNoteFolder = vm::toggleNoteFolder,
                            onUpsertLabel = vm::upsertNoteLabel,
                            onDeleteLabel = vm::deleteNoteLabel,
                            onToggleNoteLabel = vm::toggleNoteLabel,
                            onUpsertAttachment = vm::upsertNoteAttachment,
                            onDeleteAttachment = vm::deleteNoteAttachment,
                            onAddCustomSound = vm::upsertCustomSound,
                            onRemoveCustomSound = vm::deleteCustomSound,
                            onRenameCustomSound = vm::renameCustomSound,
                            onCheckSoundUsages = vm::findSoundUsages
                        )
                    }
                    composable("sakinah") {
                        SakinahScreen(
                            settings = settings,
                            appLists = sakinahAppLists,
                            presets = sakinahPresets,
                            schedules = sakinahSchedules,
                            sessions = sakinahSessions,
                            blockedWebsites = sakinahBlockedWebsites,
                            authorityState = sakinahAuthorityState,
                            dailyLimits = sakinahDailyLimits,
                            nowMillis = nowMillis,
                            onUpdateSettings = vm::updateSettings,
                            onUpsertAppEntry = vm::upsertSakinahAppEntry,
                            onDeleteAppEntry = vm::deleteSakinahAppEntry,
                            onUpsertPreset = vm::upsertSakinahPreset,
                            onDeletePreset = vm::deleteSakinahPreset,
                            onUpsertSchedule = vm::upsertSakinahSchedule,
                            onDeleteSchedule = vm::deleteSakinahSchedule,
                            onStartSession = vm::startSakinahSession,
                            onStopSession = vm::stopSakinahSession,
                            onUpsertBlockedWebsite = vm::upsertBlockedWebsite,
                            onDeleteBlockedWebsite = vm::deleteBlockedWebsite,
                            onToggleBlockedWebsite = vm::toggleBlockedWebsite,
                            onUpsertDailyLimit = vm::upsertDailyLimit,
                            onDeleteDailyLimit = vm::deleteDailyLimit
                        )
                    }
                    composable("settings") {
                        SettingsScreen(
                            settings = settings,
                            notificationGroups = notificationGroups,
                            notes = notes,
                            tasks = tasks,
                            trashedTrips = trashedTrips,
                            backupHistory = backupHistory,
                            db = db,
                            onSelectFontImmediate = vm::selectFontImmediate,
                            onUpdateSettings = vm::updateSettings,
                            onSearchCities = { q -> vm.searchGeoPlaces(q) },
                            onResolveTimeZone = { lat, lon, fallback -> vm.resolveTimeZoneId(lat, lon, fallback) },
                            onUpsertNotificationGroup = vm::upsertNotificationGroup,
                            onRecordBackupMetadata = vm::recordBackupMetadata,
                            onRestoreNotes = vm::restoreNotes,
                            onDeleteNotePermanent = vm::deleteNotePermanent,
                            onRestoreTask = vm::restoreTask,
                            onDeleteTaskPermanent = vm::deleteTaskPermanent,
                            onRestoreTrip = vm::restoreTrip,
                            onDeleteTripPermanent = vm::deleteTrip,
                            onResetSettingsOnly = vm::resetSettingsOnly,
                            onFullResetPreservingBackups = vm::fullResetPreservingBackups,
                            customSounds = customSounds,
                            onAddCustomSound = vm::upsertCustomSound,
                            onRemoveCustomSound = vm::deleteCustomSound
                        )
                    }
                    composable("trash_hub") {
                        TrashHubScreen(
                            notes = notes,
                            tasks = tasks,
                            trashedTrips = trashedTrips,
                            onRestoreNotes = vm::restoreNotes,
                            onDeleteNotePermanent = vm::deleteNotePermanent,
                            onRestoreTask = vm::restoreTask,
                            onDeleteTaskPermanent = vm::deleteTaskPermanent,
                            onRestoreTrip = vm::restoreTrip,
                            onDeleteTripPermanent = vm::deleteTrip,
                            onBack = { navController.popBackStack() }
                        )
                    }
                    composable("appointments_hub") {
                        AppointmentsHubScreen(onOpenSubsection = { navController.navigate(it) })
                    }
                    composable("normal_appointments") {
                        NormalAppointmentsScreen(
                            settings = settings,
                            events = events,
                            nowMillis = nowMillis,
                            customSounds = customSounds,
                            onUpdateSettings = vm::updateSettings,
                            onUpsert = vm::upsertEvent,
                            onDelete = vm::deleteEvent,
                            onDeleteFuture = vm::deleteFutureOccurrences,
                            onUpdateSeries = vm::updateWholeSeries,
                            onRecurringEdit = vm::applyRecurringEdit,
                            onRecurringDelete = vm::applyRecurringDelete,
                            onAddCustomSound = vm::upsertCustomSound,
                            onRemoveCustomSound = vm::deleteCustomSound,
                            onRenameCustomSound = vm::renameCustomSound,
                            onCheckSoundUsages = vm::findSoundUsages
                        )
                    }
                    composable("occasions") {
                        OccasionsScreen(
                            settings = settings,
                            occasions = occasions,
                            attachments = occasionAttachments,
                            customSounds = customSounds,
                            onUpdateSettings = vm::updateSettings,
                            onUpsert = vm::upsertOccasion,
                            onDelete = vm::deleteOccasion,
                            onUpsertAttachment = vm::upsertOccasionAttachment,
                            onDeleteAttachment = vm::deleteOccasionAttachment,
                            onAddCustomSound = vm::upsertCustomSound,
                            onRemoveCustomSound = vm::deleteCustomSound
                        )
                    }
                    composable("medication") {
                        MedicationScreen(
                            medications = medications,
                            people = medPeople,
                            doseLogs = doseLogs,
                            medicationReminders = medicationReminders,
                            customSounds = customSounds,
                            primaryCalendarSystem = settings.primaryCalendarSystem,
                            hijriOffsetDays = settings.hijriOffset,
                            weekStartDay = settings.weekStartDay,
                            use24Hour = settings.use24Hour,
                            onUpsertPerson = vm::upsertPerson,
                            onUpsertMed = vm::upsertMedication,
                            onDeleteMed = vm::deleteMedication,
                            onUpsertMedicationReminder = vm::upsertMedicationReminder,
                            onDeleteMedicationReminder = vm::deleteMedicationReminder,
                            onRecordDose = vm::recordDoseAction,
                            onAddCustomSound = vm::upsertCustomSound,
                            onRemoveCustomSound = vm::deleteCustomSound,
                            onRenameCustomSound = vm::renameCustomSound,
                            onCheckSoundUsages = vm::findSoundUsages
                        )
                    }
                    composable("financial") {
                        FinancialScreen(
                            settings = settings,
                            obligations = obligations,
                            allInstallments = allInstallments,
                            distinctParties = distinctParties,
                            nowMillis = nowMillis,
                            customSounds = customSounds,
                            onUpdateSettings = vm::updateSettings,
                            onSaveObligation = vm::saveObligation,
                            onRecordPayment = vm::recordPayment,
                            onDeleteObligation = vm::deleteObligation,
                            onUpsertInstallment = vm::upsertInstallment,
                            onDeleteInstallment = vm::deleteInstallment,
                            onMarkInstallmentPaid = vm::markInstallmentPaid,
                            onAddCustomSound = vm::upsertCustomSound,
                            onRemoveCustomSound = vm::deleteCustomSound,
                            onRenameCustomSound = vm::renameCustomSound,
                            onCheckSoundUsages = vm::findSoundUsages
                        )
                    }
                    composable("study") {
                        StudyScreen(
                            settings = settings,
                            subjects = studySubjects,
                            studyItems = studyItems,
                            crossRefs = studyCrossRefs,
                            statHistory = studyStatHistory,
                            calendarEvents = events,
                            sakinahPresets = sakinahPresets,
                            nowMillis = nowMillis,
                            customSounds = customSounds,
                            onUpsertSubject = vm::upsertStudySubject,
                            onDeleteSubject = vm::deleteStudySubject,
                            onUpsertItem = vm::upsertStudyItem,
                            onDeleteItem = vm::deleteStudyItem,
                            onNavigateToCalendar = { navController.navigate("calendar") },
                            onAddCustomSound = vm::upsertCustomSound,
                            onRemoveCustomSound = vm::deleteCustomSound
                        )
                    }
                    composable("travel") {
                        TravelScreen(
                            settings = settings,
                            trips = trips,
                            trashedTrips = trashedTrips,
                            stops = tripStops,
                            bookings = tripBookings,
                            travelers = tripTravelers,
                            attachments = tripAttachments,
                            reminders = tripReminders,
                            tripPrepTasks = tripPrepTasks,
                            tasks = tasks,
                            nowMillis = nowMillis,
                            customSounds = customSounds,
                            onUpdateSettings = vm::updateSettings,
                            onUpsertTrip = vm::upsertTrip,
                            onDeleteTrip = vm::deleteTrip,
                            onRestoreTrip = vm::restoreTrip,
                            onUpsertStop = vm::upsertTripStop,
                            onDeleteStop = vm::deleteTripStop,
                            onUpsertBooking = vm::upsertTripBooking,
                            onDeleteBooking = vm::deleteTripBooking,
                            onUpsertTraveler = vm::upsertTripTraveler,
                            onDeleteTraveler = vm::deleteTripTraveler,
                            onUpsertAttachment = vm::upsertTripAttachment,
                            onDeleteAttachment = vm::deleteTripAttachment,
                            onUpsertReminder = vm::upsertTripReminder,
                            onDeleteReminder = vm::deleteTripReminder,
                            onUpsertPrepTask = vm::upsertTripPrepTask,
                            onDeletePrepTask = vm::deleteTripPrepTask,
                            onUpsertTask = vm::upsertTask,
                            onAddCustomSound = vm::upsertCustomSound,
                            onRemoveCustomSound = vm::deleteCustomSound,
                            onRenameCustomSound = vm::renameCustomSound,
                            onCheckSoundUsages = vm::findSoundUsages
                        )
                    }
                }
            }

            // Customizable Floating navigation bar (hidden only during full-screen Note view/edit canvas)
            if (!(route == "notes" && hideBottomBarForNoteEditor)) {
                MawaqeetFloatingBottomBar(
                    items = bottomNavItems,
                    currentRoute = route,
                    onNavigate = { target ->
                        if (route != target) {
                            navController.navigate(target) {
                                launchSingleTop = true
                            }
                        }
                    },
                    modifier = Modifier.align(Alignment.BottomCenter)
                )
            }
        }
    }
}

@Composable
private fun AppLockGate(
    settings: com.example.data.local.AppSettingsEntity,
    activity: FragmentActivity?,
    onUnlocked: () -> Unit
) {
    val tokens = LocalMawaqeetTokens.current
    val hasPin = !settings.appLockPinHash.isNullOrBlank()
    val hasPattern = !settings.appLockPatternHash.isNullOrBlank()
    var activeMethod by remember(settings.appLockMethod, hasPin, hasPattern) {
        mutableStateOf(
            when {
                settings.appLockMethod == "PATTERN" && hasPattern -> "PATTERN"
                settings.appLockMethod == "PIN" && hasPin -> "PIN"
                settings.appLockMethod == "BIOMETRIC" -> "BIOMETRIC"
                hasPattern -> "PATTERN"
                else -> "PIN"
            }
        )
    }
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    fun triggerBiometric() {
        if (activity == null) {
            error = "المصادقة الحيوية غير متاحة. استخدم الرمز البديل."
            activeMethod = if (hasPin) "PIN" else "PATTERN"
            return
        }
        AppLockHelper.promptBiometric(
            activity = activity,
            onSuccess = onUnlocked,
            onFallbackOrError = { msg ->
                error = msg
                activeMethod = if (hasPin) "PIN" else "PATTERN"
            }
        )
    }

    LaunchedEffect(activeMethod) {
        if (activeMethod == "BIOMETRIC") triggerBiometric()
    }

    MawaqeetScreenBackground {
        Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            MawaqeetCard(modifier = Modifier.fillMaxWidth().widthIn(max = 360.dp)) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(
                        imageVector = if (activeMethod == "BIOMETRIC") Icons.Rounded.Fingerprint else Icons.Rounded.Lock,
                        contentDescription = null,
                        tint = tokens.goldText,
                        modifier = Modifier.size(40.dp)
                    )
                    Text("التطبيق مقفل", style = MaterialTheme.typography.titleLarge)

                    when (activeMethod) {
                        "BIOMETRIC" -> {
                            Text("استخدم البصمة أو المصادقة الحيوية لفتح مواقيت.", style = MaterialTheme.typography.bodySmall, color = tokens.secondaryText)
                            Button(
                                onClick = { triggerBiometric() },
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            ) { Text("المحاولة بالبصمة") }
                        }
                        "PATTERN" -> {
                            Text("ارسم نمط الفتح", style = MaterialTheme.typography.bodySmall, color = tokens.secondaryText)
                            PatternLockGrid(
                                onPatternComplete = { nodes ->
                                    val raw = AppLockHelper.serializePattern(nodes)
                                    if (LocalCrypto.verifyPassword(raw, settings.appLockPatternSalt, settings.appLockPatternHash)) {
                                        onUnlocked()
                                    } else {
                                        error = "النمط غير صحيح."
                                    }
                                }
                            )
                        }
                        else -> {
                            OutlinedTextField(
                                value = pin,
                                onValueChange = { pin = it.filter(Char::isDigit).take(8); error = null },
                                label = { Text("أدخل رمز PIN") },
                                visualTransformation = PasswordVisualTransformation(),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Button(
                                enabled = pin.length >= 4,
                                onClick = {
                                    if (LocalCrypto.verifyPassword(pin, settings.appLockSalt, settings.appLockPinHash)) {
                                        onUnlocked()
                                    } else {
                                        error = "رمز PIN غير صحيح."
                                    }
                                },
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            ) { Text("فتح التطبيق") }
                        }
                    }

                    if (error != null) Text(error!!, color = tokens.errorColor, style = MaterialTheme.typography.bodySmall)

                    // Graceful method switchers (mandatory fallback)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (hasPin && activeMethod != "PIN") {
                            TextButton(onClick = { activeMethod = "PIN"; error = null }) { Text("رمز PIN") }
                        }
                        if (hasPattern && activeMethod != "PATTERN") {
                            TextButton(onClick = { activeMethod = "PATTERN"; error = null }) { Text("النمط") }
                        }
                        if (activeMethod != "BIOMETRIC" && activity != null && AppLockHelper.isBiometricAvailable(activity)) {
                            TextButton(onClick = { activeMethod = "BIOMETRIC"; error = null }) { Text("البصمة") }
                        }
                    }
                }
            }
        }
    }
}
