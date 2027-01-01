package com.example.platform

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.example.MainActivity
import com.example.MawaqeetApp
import com.example.data.local.AppSettingsEntity
import com.example.data.local.SakinahAppListEntity
import com.example.domain.format.FormatUtils
import com.example.ui.components.MawaqeetCard
import com.example.ui.components.MawaqeetScreenBackground
import com.example.ui.screens.sakinah.AppIconBadge
import com.example.ui.screens.sakinah.InstalledAppEntry
import com.example.ui.screens.sakinah.loadLaunchableAppsWithIcons
import com.example.ui.theme.AppFontOption
import com.example.ui.theme.CardStyleMode
import com.example.ui.theme.LocalMawaqeetTokens
import com.example.ui.theme.MawaqeetTheme
import com.example.ui.theme.ThemeMode
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Redesigned Active Lock Screen for Sakinah.
 *
 * Layout order (strict):
 * 1. Lock name at top
 * 2. Motivational / custom sentence
 * 3. Large circular countdown ring decreasing smoothly proportionally to remaining duration
 * 4. Remaining time centered inside the circle formatted strictly as HH:MM:SS
 * 5. Controls: «العودة إلى سكينة», «التطبيقات المسموح بها» (real icons + Single Visible App authorization),
 *    emergency dialer, and optional PIN override.
 *
 * Completion state:
 * - Smooth transition to green success ring + animated green checkmark + neutral completion message.
 * - Persists `completionAnimationShown` so revisiting never replays the animation or sound.
 */
class SakinahBlockActivity : ComponentActivity() {

    private var blockedDomainState = mutableStateOf<String?>(null)
    private var reasonTypeState = mutableStateOf("")
    private var fallbackTitleState = mutableStateOf("جلسة سكينة")
    private var fallbackMessageState = mutableStateOf("توقف قليلاً وركّز على ما ينفعك")
    private var fallbackStrictState = mutableStateOf(false)
    private var fallbackFullPhoneState = mutableStateOf(false)
    private var fallbackEndEpochState = mutableStateOf<Long?>(null)
    private var fallbackSessionIdState = mutableLongStateOf(0L)
    private var isMultiWindowState = mutableStateOf(false)
    @Volatile private var latestSettings = AppSettingsEntity()

    override fun onStart() {
        super.onStart()
        isInForeground = true
        isMultiWindowState.value = isInMultiWindowMode || isInPictureInPictureMode
        lifecycleScope.launch {
            runCatching { SakinahSessionAuthority.reconcile(this@SakinahBlockActivity, "BLOCK_SCREEN_START") }
        }
    }

    override fun onStop() {
        isInForeground = false
        super.onStop()
    }

    override fun onMultiWindowModeChanged(isInMultiWindowMode: Boolean, newConfig: Configuration) {
        super.onMultiWindowModeChanged(isInMultiWindowMode, newConfig)
        isMultiWindowState.value = isInMultiWindowMode
        if (isInMultiWindowMode) {
            handleMultiWindowOrPipTrigger()
        } else {
            SakinahMultiWindowLockGuard.onConditionCleared(System.currentTimeMillis(), this)
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        isMultiWindowState.value = isInPictureInPictureMode || isInMultiWindowMode
        if (isInPictureInPictureMode) {
            handleMultiWindowOrPipTrigger()
        } else if (!isInMultiWindowMode) {
            SakinahMultiWindowLockGuard.onConditionCleared(System.currentTimeMillis(), this)
        }
    }

    private fun handleMultiWindowOrPipTrigger() {
        val snap = SakinahSessionAuthority.state.value
        if (!snap.hasActiveSession || !latestSettings.sakinahMultiWindowLockEnabled) return
        SakinahOverlayEnforcer.dismiss()
        val sessionId = snap.primarySession?.id ?: 0L
        if (!SakinahMultiWindowLockGuard.tryAcquire(sessionId, System.currentTimeMillis(), null, this)) return
        val acc = SakinahAccessibilityService.instance
        lifecycleScope.launch {
            if (acc != null) {
                runCatching { acc.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME) }
            } else {
                runCatching {
                    startActivity(Intent(Intent.ACTION_MAIN).apply {
                        addCategory(Intent.CATEGORY_HOME)
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK
                    })
                }
            }
            delay(180L)
            val outcome = runCatching {
                SakinahDeviceLockCoordinator.lockDeviceBiometricFriendly(
                    context = this@SakinahBlockActivity,
                    allowDeviceAdminFallback = true
                )
            }.getOrNull()
            if (outcome?.locked != true) {
                val decision = buildCurrentDecision(snap)
                runCatching { startActivity(createIntent(this@SakinahBlockActivity, decision)) }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        readIntentExtras(intent)
        isMultiWindowState.value = isInMultiWindowMode || isInPictureInPictureMode

        val app = applicationContext as? MawaqeetApp
        val cachedAppearance = StartupAppearanceCache.applyTo(this, AppSettingsEntity())
        latestSettings = cachedAppearance

        setContent {
            val db = app?.container?.database
            val liveSettings by remember(db) {
                db?.settingsDao()?.observeSettings() ?: kotlinx.coroutines.flow.flowOf(cachedAppearance)
            }.collectAsStateWithLifecycle(initialValue = cachedAppearance)
            val effectiveSettings = liveSettings ?: cachedAppearance
            LaunchedEffect(effectiveSettings) { latestSettings = effectiveSettings }

            val appLists by remember(db) {
                db?.sakinahDao()?.observeAppLists() ?: kotlinx.coroutines.flow.flowOf(emptyList())
            }.collectAsStateWithLifecycle(initialValue = emptyList())

            val authority by SakinahSessionAuthority.state.collectAsStateWithLifecycle()
            var showPinDialog by remember { mutableStateOf(false) }
            var showAllowedAppsDialog by remember { mutableStateOf(false) }
            var pinInput by remember { mutableStateOf("") }
            var pinError by remember { mutableStateOf<String?>(null) }
            var remainingMs by remember { mutableStateOf<Long?>(null) }
            var completedState by remember { mutableStateOf(false) }
            var replayCompletionAnim by remember { mutableStateOf(false) }
            var watchedSessionId by remember { mutableLongStateOf(0L) }
            var totalDurationMs by remember { mutableLongStateOf(0L) }

            val context = LocalContext.current
            val installedApps = remember(context) {
                loadLaunchableAppsWithIcons(context.packageManager, context.packageName)
            }
            val appsByPkg = remember(installedApps) { installedApps.associateBy { it.packageName } }

            val activeSession = authority.primarySession
            val sessionId = activeSession?.id ?: fallbackSessionIdState.longValue
            LaunchedEffect(sessionId) {
                if (sessionId > 0L) watchedSessionId = sessionId
            }

            val endEpochMillis = activeSession?.endEpochMillis ?: fallbackEndEpochState.value
            val startEpochMillis = activeSession?.startEpochMillis ?: 0L
            LaunchedEffect(activeSession?.id, activeSession?.scheduledDurationMs, endEpochMillis) {
                val scheduled = activeSession?.scheduledDurationMs
                    ?: (if (endEpochMillis != null && startEpochMillis > 0L) (endEpochMillis - startEpochMillis) else null)
                if (scheduled != null && scheduled > 0L) {
                    totalDurationMs = scheduled
                } else if (remainingMs != null && remainingMs!! > totalDurationMs) {
                    totalDurationMs = remainingMs!!
                }
            }

            val title = activeSession?.title?.ifBlank { effectiveSettings.sakinahLockName }
                ?: fallbackTitleState.value.ifBlank { effectiveSettings.sakinahLockName }
            val blockedDomain = blockedDomainState.value
            val baseMessage = activeSession?.customMessage?.ifBlank { effectiveSettings.sakinahBlockPhrase }
                ?: fallbackMessageState.value.ifBlank { effectiveSettings.sakinahBlockPhrase }
            val message = if (!blockedDomain.isNullOrBlank()) {
                "تم حظر الموقع ($blockedDomain)\n$baseMessage"
            } else {
                baseMessage
            }
            val strict = activeSession?.let { it.mode == "STRICT" } ?: fallbackStrictState.value
            val fullPhone = activeSession?.let { it.restrictionScope == SakinahUsageMonitor.SCOPE_FULL_PHONE }
                ?: fallbackFullPhoneState.value

            val allowedPackages: List<InstalledAppEntry> = remember(appLists, activeSession, appsByPkg, installedApps) {
                val fromGeneral = appLists.filter { it.listScope == "GENERAL_ALLOWED" }.map { it.packageName }.toSet()
                val fromSession = activeSession?.allowedPackagesCsv
                    ?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }?.toSet().orEmpty()
                val merged = fromGeneral + fromSession
                merged.mapNotNull { pkg ->
                    appsByPkg[pkg] ?: appLists.firstOrNull { it.packageName == pkg }?.let {
                        InstalledAppEntry(pkg, it.appLabel.ifBlank { pkg }, null)
                    }
                }.sortedBy { it.label.lowercase() }
            }

            // Tick authoritative countdown once per second; transition smoothly into completion state at 00:00:00
            LaunchedEffect(sessionId, endEpochMillis) {
                while (true) {
                    val snap = runCatching {
                        SakinahSessionAuthority.reconcile(this@SakinahBlockActivity, "BLOCK_SCREEN_TICK")
                    }.getOrNull()
                    if (snap != null) {
                        val rem = snap.effectiveRemainingMillis
                        if (rem != null) remainingMs = rem
                        if (!snap.hasActiveSession && blockedDomain == null && reasonTypeState.value != "DAILY_LIMIT") {
                            SakinahOverlayEnforcer.dismiss()
                            val finishedRow = if (watchedSessionId > 0L) {
                                runCatching { db?.sakinahDao()?.getSessionByIdOnce(watchedSessionId) }.getOrNull()
                            } else null
                            if (finishedRow != null && (finishedRow.endReason == "COMPLETED" || finishedRow.endReason == "REBOOT_EXPIRED")) {
                                remainingMs = 0L
                                completedState = true
                                if (!finishedRow.completionAnimationShown) {
                                    replayCompletionAnim = true
                                    SakinahSessionAuthority.markCompletionAnimationShown(this@SakinahBlockActivity, finishedRow.id)
                                } else {
                                    replayCompletionAnim = false
                                }
                                break
                            } else if (watchedSessionId == 0L) {
                                finish()
                                break
                            }
                        }
                    } else if (endEpochMillis != null) {
                        remainingMs = (endEpochMillis - System.currentTimeMillis()).coerceAtLeast(0L)
                        if (remainingMs == 0L) {
                            completedState = true
                            replayCompletionAnim = true
                            break
                        }
                    }
                    delay(1_000L)
                }
            }

            BackHandler(enabled = !completedState && (strict || fullPhone)) {
                // Intentionally hold active restriction screen
            }

            MawaqeetTheme(
                isDark = effectiveSettings.isDarkMode,
                themeMode = ThemeMode.fromKey(effectiveSettings.themeMode, effectiveSettings.isDarkMode),
                highContrast = effectiveSettings.highContrast,
                activeFont = AppFontOption.fromKey(effectiveSettings.fontKey),
                cardStyle = CardStyleMode.SOFT_SHADOWS
            ) {
                val tokens = LocalMawaqeetTokens.current
                val targetProgress = remember(remainingMs, totalDurationMs, completedState) {
                    when {
                        completedState -> 1f
                        remainingMs == null || totalDurationMs <= 0L -> 1f
                        else -> (remainingMs!!.toFloat() / totalDurationMs.toFloat()).coerceIn(0f, 1f)
                    }
                }
                val animatedProgress by animateFloatAsState(
                    targetValue = targetProgress,
                    animationSpec = tween(durationMillis = if (completedState) 500 else 950, easing = LinearEasing),
                    label = "sakinah_countdown_progress"
                )

                val checkProgress = remember { Animatable(if (completedState && !replayCompletionAnim) 1f else 0f) }
                LaunchedEffect(completedState, replayCompletionAnim) {
                    if (completedState) {
                        if (replayCompletionAnim) {
                            checkProgress.snapTo(0f)
                            checkProgress.animateTo(1f, tween(durationMillis = 650, easing = FastOutSlowInEasing))
                        } else {
                            checkProgress.snapTo(1f)
                        }
                    }
                }

                MawaqeetScreenBackground(variant = 2) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .systemBarsPadding()
                            .padding(horizontal = 24.dp, vertical = 20.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().widthIn(max = 420.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(18.dp)
                        ) {
                            // 1. Lock name at top
                            Text(
                                text = if (completedState) "انتهت مدة القفل بنجاح" else title,
                                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                                color = if (completedState) tokens.successColor else tokens.primaryText,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.testTag("sakinah_lock_title")
                            )

                            // 2. Motivational / custom sentence
                            Text(
                                text = if (completedState) {
                                    effectiveSettings.sakinahCompletionMessage.ifBlank {
                                        "أحسنت، لقد التزمت بالمدة التي حددتها لنفسك. يمكنك الآن متابعة يومك."
                                    }
                                } else {
                                    message
                                },
                                style = MaterialTheme.typography.bodyLarge,
                                color = tokens.secondaryText,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(horizontal = 8.dp)
                            )

                            // 3 & 4. Large circular countdown ring + HH:MM:SS inside (or green checkmark on completion)
                            Box(
                                modifier = Modifier.size(236.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                val ringTrack = if (completedState) {
                                    tokens.successColor.copy(alpha = 0.22f)
                                } else {
                                    tokens.gold.copy(alpha = if (tokens.isDark) 0.22f else 0.20f)
                                }
                                val ringActive = if (completedState) {
                                    tokens.successColor
                                } else {
                                    if (tokens.isDark) tokens.gold else MaterialTheme.colorScheme.primary
                                }

                                Canvas(modifier = Modifier.fillMaxSize()) {
                                    val strokeWidth = 14.dp.toPx()
                                    val inset = strokeWidth / 2f + 6.dp.toPx()
                                    val arcSize = Size(size.width - inset * 2f, size.height - inset * 2f)
                                    val topLeft = Offset(inset, inset)

                                    drawArc(
                                        color = ringTrack,
                                        startAngle = 0f,
                                        sweepAngle = 360f,
                                        useCenter = false,
                                        topLeft = topLeft,
                                        size = arcSize,
                                        style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                                    )
                                    drawArc(
                                        color = ringActive,
                                        startAngle = -90f,
                                        sweepAngle = 360f * animatedProgress,
                                        useCenter = false,
                                        topLeft = topLeft,
                                        size = arcSize,
                                        style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                                    )
                                }

                                AnimatedContent(
                                    targetState = completedState,
                                    transitionSpec = { fadeIn(tween(350)) togetherWith fadeOut(tween(250)) },
                                    label = "lock_circle_inner"
                                ) { isDone ->
                                    if (isDone) {
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Canvas(modifier = Modifier.size(72.dp)) {
                                                val p = Path().apply {
                                                    moveTo(size.width * 0.20f, size.height * 0.52f)
                                                    lineTo(size.width * 0.42f, size.height * 0.74f)
                                                    lineTo(size.width * 0.80f, size.height * 0.28f)
                                                }
                                                val outPath = Path()
                                                val pm = PathMeasure()
                                                pm.setPath(p, false)
                                                pm.getSegment(0f, pm.length * checkProgress.value, outPath, true)
                                                drawPath(
                                                    path = outPath,
                                                    color = tokens.successColor,
                                                    style = Stroke(
                                                        width = 7.dp.toPx(),
                                                        cap = StrokeCap.Round,
                                                        join = StrokeJoin.Round
                                                    )
                                                )
                                            }
                                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                                Text(
                                                    text = "00:00:00",
                                                    style = MaterialTheme.typography.titleMedium.copy(
                                                        fontWeight = FontWeight.Bold,
                                                        fontFeatureSettings = "tnum"
                                                    ),
                                                    color = tokens.successColor
                                                )
                                            }
                                        }
                                    } else {
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                                Text(
                                                    text = remainingMs?.let { formatSakinahHms(it) } ?: "—:—:—",
                                                    style = MaterialTheme.typography.displaySmall.copy(
                                                        fontSize = 36.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        fontFeatureSettings = "tnum"
                                                    ),
                                                    color = tokens.primaryText,
                                                    modifier = Modifier.testTag("sakinah_lock_countdown")
                                                )
                                            }
                                            Text(
                                                text = if (strict) "الوضع الصارم نشط" else "الوقت المتبقي",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = if (strict) tokens.warningColor else tokens.goldText
                                            )
                                        }
                                    }
                                }
                            }

                            if (!completedState && (isMultiWindowState.value || authority.clockTamperDetected)) {
                                MawaqeetCard(modifier = Modifier.fillMaxWidth()) {
                                    Text(
                                        text = if (isMultiWindowState.value) {
                                            "تم رصد نافذة إضافية أو تقسيم شاشة — تسمح سكينة بتطبيق مرئي واحد فقط."
                                        } else {
                                            "تم رصد تعديل في ساعة الجهاز؛ يستمر التوقيت وفق المرجع الموثوق."
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = tokens.warningColor,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }

                            // 5. Controls
                            if (completedState) {
                                Button(
                                    onClick = { finish() },
                                    shape = RoundedCornerShape(16.dp),
                                    modifier = Modifier.fillMaxWidth().height(52.dp).testTag("sakinah_completed_done_btn")
                                ) {
                                    Text("متابعة", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
                                }
                            } else {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Button(
                                        onClick = {
                                            SakinahOverlayEnforcer.dismiss()
                                            lifecycleScope.launch {
                                                if (sessionId > 0L) {
                                                    runCatching {
                                                        SakinahSessionAuthority.clearAuthorizedVisibleApp(this@SakinahBlockActivity, sessionId)
                                                    }
                                                }
                                            }
                                            startActivity(Intent(this@SakinahBlockActivity, MainActivity::class.java).apply {
                                                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                                                putExtra(PrayerCountdownNotifier.EXTRA_OPEN_ROUTE, "sakinah")
                                            })
                                        },
                                        shape = RoundedCornerShape(16.dp),
                                        modifier = Modifier.fillMaxWidth().height(52.dp).testTag("sakinah_return_btn")
                                    ) {
                                        Icon(Icons.Rounded.Home, contentDescription = null, modifier = Modifier.size(20.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text("العودة إلى سكينة")
                                    }

                                    FilledTonalButton(
                                        onClick = { showAllowedAppsDialog = true },
                                        shape = RoundedCornerShape(16.dp),
                                        modifier = Modifier.fillMaxWidth().height(52.dp).testTag("sakinah_allowed_apps_btn")
                                    ) {
                                        Icon(Icons.Rounded.Apps, contentDescription = null, modifier = Modifier.size(20.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text("التطبيقات المسموح بها (${allowedPackages.size})")
                                    }

                                    OutlinedButton(
                                        onClick = {
                                            SakinahOverlayEnforcer.dismiss()
                                            runCatching {
                                                startActivity(Intent(Intent.ACTION_DIAL).apply {
                                                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                                                })
                                            }
                                        },
                                        shape = RoundedCornerShape(16.dp),
                                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                    ) {
                                        Icon(Icons.Rounded.Phone, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text("الهاتف / مكالمات الطوارئ")
                                    }

                                    if (!effectiveSettings.sakinahEmergencyPinHash.isNullOrBlank() && sessionId > 0L) {
                                        TextButton(
                                            onClick = { showPinDialog = true; pinError = null; pinInput = "" },
                                            modifier = Modifier.align(Alignment.CenterHorizontally).heightIn(min = 48.dp)
                                        ) {
                                            Text("فك القفل برمز الطوارئ")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // «التطبيقات المسموح بها» Picker (authorizes a SINGLE visible package at a time)
                if (showAllowedAppsDialog) {
                    AlertDialog(
                        onDismissRequest = { showAllowedAppsDialog = false },
                        title = { Text("التطبيقات المسموح بها") },
                        text = {
                            if (allowedPackages.isEmpty()) {
                                Text(
                                    "لا توجد تطبيقات مسموح بها حالياً. يمكنك إضافتها من «الإعدادات ← التطبيقات المسموح بها». تظل مكالمات الطوارئ متاحة دائماً.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = tokens.secondaryText
                                )
                            } else {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        "اختر تطبيقاً واحداً فقط للفتح الآن:",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = tokens.secondaryText
                                    )
                                    LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
                                        items(allowedPackages, key = { it.packageName }) { appEntry ->
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .heightIn(min = 52.dp)
                                                    .clip(RoundedCornerShape(12.dp))
                                                    .clickable {
                                                        showAllowedAppsDialog = false
                                                        val launchIntent = context.packageManager.getLaunchIntentForPackage(appEntry.packageName)
                                                        if (launchIntent != null) {
                                                            if (sessionId > 0L) {
                                                                SakinahSessionAuthority.preAuthorizeSingleVisibleApp(
                                                                    sessionId,
                                                                    appEntry.packageName
                                                                )
                                                            }
                                                            SakinahOverlayEnforcer.dismiss()
                                                            lifecycleScope.launch {
                                                                if (sessionId > 0L) {
                                                                    runCatching {
                                                                        SakinahSessionAuthority.authorizeSingleVisibleApp(
                                                                            this@SakinahBlockActivity,
                                                                            sessionId,
                                                                            appEntry.packageName
                                                                        )
                                                                    }
                                                                }
                                                                launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                                runCatching { startActivity(launchIntent) }
                                                            }
                                                        }
                                                    }
                                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                                            ) {
                                                AppIconBadge(icon = appEntry.icon, label = appEntry.label, size = 40.dp)
                                                Text(
                                                    appEntry.label,
                                                    style = MaterialTheme.typography.bodyLarge,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = "فتح", tint = tokens.goldText, modifier = Modifier.size(18.dp))
                                            }
                                        }
                                    }
                                }
                            }
                        },
                        confirmButton = {
                            TextButton(onClick = { showAllowedAppsDialog = false }) { Text("إغلاق") }
                        }
                    )
                }

                if (showPinDialog) {
                    AlertDialog(
                        onDismissRequest = { showPinDialog = false },
                        title = { Text("رمز الطوارئ لسكينة") },
                        text = {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = pinInput,
                                    onValueChange = { pinInput = it.filter(Char::isDigit).take(8); pinError = null },
                                    label = { Text("أدخل رمز PIN") },
                                    visualTransformation = PasswordVisualTransformation(),
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                if (pinError != null) {
                                    Text(pinError!!, color = tokens.errorColor, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        },
                        confirmButton = {
                            Button(
                                onClick = {
                                    val stored = effectiveSettings.sakinahEmergencyPinHash.orEmpty()
                                    val parts = stored.split(":")
                                    val ok = parts.size == 2 && LocalCrypto.hashPassword(pinInput, parts[0]) == parts[1]
                                    if (ok) {
                                        lifecycleScope.launch {
                                            runCatching {
                                                SakinahSessionAuthority.stopSession(this@SakinahBlockActivity, sessionId, "OVERRIDDEN")
                                                SakinahOverlayEnforcer.dismiss()
                                            }
                                            showPinDialog = false
                                            finish()
                                        }
                                    } else {
                                        pinError = "رمز الطوارئ غير صحيح"
                                    }
                                }
                            ) { Text("فك القفل") }
                        },
                        dismissButton = { TextButton(onClick = { showPinDialog = false }) { Text("إلغاء") } }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readIntentExtras(intent)
    }

    private fun readIntentExtras(intent: Intent?) {
        if (intent == null) return
        fallbackTitleState.value = intent.getStringExtra(EXTRA_TITLE) ?: "جلسة سكينة"
        fallbackMessageState.value = intent.getStringExtra(EXTRA_MESSAGE) ?: "توقف قليلاً وركّز على ما ينفعك"
        fallbackStrictState.value = intent.getBooleanExtra(EXTRA_STRICT, false)
        fallbackFullPhoneState.value = intent.getBooleanExtra(EXTRA_FULL_PHONE, false)
        fallbackEndEpochState.value = intent.getLongExtra(EXTRA_END_EPOCH, 0L).takeIf { it > 0L }
        fallbackSessionIdState.longValue = intent.getLongExtra(EXTRA_SESSION_ID, 0L)
        blockedDomainState.value = intent.getStringExtra(EXTRA_BLOCKED_DOMAIN)?.takeIf { it.isNotBlank() }
        reasonTypeState.value = intent.getStringExtra(EXTRA_REASON_TYPE).orEmpty()
    }

    private fun buildCurrentDecision(snap: SakinahAuthorityState): SakinahBlockDecision {
        val s = snap.primarySession
        return SakinahBlockDecision(
            shouldBlock = true,
            title = s?.title?.ifBlank { fallbackTitleState.value } ?: fallbackTitleState.value,
            message = s?.customMessage?.ifBlank { fallbackMessageState.value } ?: fallbackMessageState.value,
            strict = s?.let { it.mode == "STRICT" } ?: fallbackStrictState.value,
            fullPhone = s?.let { it.restrictionScope == SakinahUsageMonitor.SCOPE_FULL_PHONE } ?: fallbackFullPhoneState.value,
            reasonType = "MULTI_WINDOW_BLOCK",
            endEpochMillis = s?.endEpochMillis ?: fallbackEndEpochState.value,
            sessionId = s?.id ?: fallbackSessionIdState.longValue,
            blockedDomain = blockedDomainState.value
        )
    }

    companion object {
        const val EXTRA_TITLE = "sakinah_title"
        const val EXTRA_MESSAGE = "sakinah_message"
        const val EXTRA_STRICT = "sakinah_strict"
        const val EXTRA_FULL_PHONE = "sakinah_full_phone"
        const val EXTRA_END_EPOCH = "sakinah_end_epoch"
        const val EXTRA_SESSION_ID = "sakinah_session_id"
        const val EXTRA_BLOCKED_DOMAIN = "sakinah_blocked_domain"
        const val EXTRA_REASON_TYPE = "sakinah_reason_type"

        @Volatile var isInForeground: Boolean = false
            private set

        fun formatSakinahHms(remainingMillis: Long): String {
            val safe = remainingMillis.coerceAtLeast(0L)
            val totalSec = safe / 1000L
            val h = totalSec / 3600L
            val m = (totalSec % 3600L) / 60L
            val s = totalSec % 60L
            return FormatUtils.ltr("%02d:%02d:%02d".format(Locale.US, h, m, s))
        }

        fun createIntent(context: Context, decision: SakinahBlockDecision): Intent =
            Intent(context, SakinahBlockActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS
                )
                putExtra(EXTRA_TITLE, decision.title)
                putExtra(EXTRA_MESSAGE, decision.message)
                putExtra(EXTRA_STRICT, decision.strict)
                putExtra(EXTRA_FULL_PHONE, decision.fullPhone)
                putExtra(EXTRA_END_EPOCH, decision.endEpochMillis ?: 0L)
                putExtra(EXTRA_SESSION_ID, decision.sessionId)
                putExtra(EXTRA_BLOCKED_DOMAIN, decision.blockedDomain.orEmpty())
                putExtra(EXTRA_REASON_TYPE, decision.reasonType)
            }
    }
}
