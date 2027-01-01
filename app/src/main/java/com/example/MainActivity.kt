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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.navigation.compose.rememberNavController
import com.example.platform.AppLockHelper
import com.example.platform.LocalCrypto
import com.example.platform.MawaqeetCalendarWidget
import com.example.platform.MawaqeetAllNotesWidget
import com.example.platform.MawaqeetWidgetRenderer
import com.example.platform.PatternLockGrid
import com.example.platform.PrayerCountdownNotifier
import com.example.ui.MainViewModel
import com.example.ui.navigation.MawaqeetNavigation
import com.example.ui.components.MawaqeetCard
import com.example.ui.components.MawaqeetScreenBackground
import com.example.ui.components.MawaqeetStartupScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import com.example.ui.screens.onboarding.OnboardingScreen
import com.example.ui.theme.*

class MainActivity : FragmentActivity() {
    private val pendingRouteState = mutableStateOf<String?>(null)

    private fun routeForWidgetIntent(source: Intent?): String? {
        source ?: return null
        val selectedDateMillis = source.getLongExtra(
            MawaqeetCalendarWidget.EXTRA_SELECTED_DATE_MILLIS,
            Long.MIN_VALUE
        )
        if (selectedDateMillis > 0L) return "calendar?dateMillis=$selectedDateMillis"

        val noteId = source.getLongExtra(MawaqeetAllNotesWidget.EXTRA_NOTE_ID, -1L)
        if (noteId > 0L) return "notes?noteId=$noteId"

        return source.getStringExtra(PrayerCountdownNotifier.EXTRA_OPEN_ROUTE)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pendingRouteState.value = routeForWidgetIntent(intent)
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
        routeForWidgetIntent(intent)?.let {
            pendingRouteState.value = it
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        lifecycleScope.launch(Dispatchers.IO) {
            MawaqeetWidgetRenderer.updateAllWidgetsSuspend(applicationContext)
            com.example.platform.MawaqeetTasksWidget.requestRefresh(applicationContext)
            com.example.platform.MawaqeetNotesWidget.requestRefresh(applicationContext)
            com.example.platform.MawaqeetAllNotesWidget.requestRefresh(applicationContext)
            com.example.platform.MawaqeetCalendarWidget.requestRefresh(applicationContext)
            com.example.platform.MawaqeetTasbihWidget.requestRefresh(applicationContext)
        }
    }
}

@Composable
private fun MawaqeetRootApp(
    vm: MainViewModel = viewModel(),
    pendingDeepLinkRoute: String? = null,
    onDeepLinkConsumed: () -> Unit = {}
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val activity = context as? FragmentActivity
    val navController = rememberNavController()

    val isLoaded by vm.isLoaded.collectAsStateWithLifecycle()
    val initError by vm.initError.collectAsStateWithLifecycle()
    val settingsState = vm.settings.collectAsStateWithLifecycle()
    val settings by settingsState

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

        MawaqeetNavigation(
            navController = navController,
            vm = vm,
            settingsState = settingsState,
            pendingDeepLinkRoute = pendingDeepLinkRoute,
            onDeepLinkConsumed = onDeepLinkConsumed
        )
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
        Box(
            modifier = Modifier
                .fillMaxSize()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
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
