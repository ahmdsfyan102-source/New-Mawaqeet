package com.example.platform

import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.data.local.AppSettingsEntity
import com.example.data.local.MawaqeetDatabase
import com.example.ui.components.MawaqeetCard
import com.example.ui.theme.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

/**
 * Custom MAWAQEET Reminder Alert Activity with two genuinely distinct presentations:
 * 1. FullScreenAlarmContent — dedicated portrait/landscape lock-screen presentation.
 * 2. PopupAlarmContent — compact floating dialog card with dim scrim.
 *
 * Respects global `alarmShakeToDismissEnabled` (default OFF) and per-alarm `shake_enabled`
 * using the intentional multi-shake [ShakeDetector]. Manual dismiss is always available.
 */
class AlertActivity : ComponentActivity() {
    private var snoozeAllowed = true
    private var snoozeMinutes = 5
    private var snoozeMaxCount = 3
    private var snoozeAttempt = 0
    private var volumeButtonSnoozeEnabled = true
    private var volumeButtonSnoozeMinutes = 5
    private var reqCode = 100
    private var section = "APPOINTMENT"
    private var titleText = ""
    private var subtitleText = ""
    private var alertMode = "FULLSCREEN"
    private var soundKey = "SOFT_BELL"
    private var soundUri: String? = null
    private var volume = 0.85f

    private var effectiveShakeOnly = false
    private var shakeCountRequired = ShakePolicy.DEFAULT_REQUIRED_SHAKES
    private var shakeOnlyMode = ShakePolicy.MODE_INHERIT
    private var prayerShakeOnlyMode = ShakePolicy.MODE_INHERIT
    private var accelerometerMissingForShakeOnly = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                    WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
            )
        }

        reqCode = intent.getIntExtra("req_code", 100)
        section = intent.getStringExtra("section") ?: "APPOINTMENT"
        titleText = intent.getStringExtra("title") ?: "تذكير من مواقيت"
        subtitleText = intent.getStringExtra("subtitle") ?: ""
        alertMode = intent.getStringExtra("alert_mode") ?: "FULLSCREEN"
        val intentShakeEnabled = intent.getBooleanExtra("shake_enabled", false)
        shakeOnlyMode = intent.getStringExtra("shake_only_mode") ?: ShakePolicy.MODE_INHERIT
        prayerShakeOnlyMode = intent.getStringExtra("prayer_shake_only_mode") ?: ShakePolicy.MODE_INHERIT
        snoozeAllowed = intent.getBooleanExtra("snooze_allowed", true)
        soundKey = intent.getStringExtra("sound_key") ?: "SOFT_BELL"
        soundUri = intent.getStringExtra("sound_uri")
        volume = intent.getFloatExtra("volume", 0.85f)
        snoozeAttempt = intent.getIntExtra("snooze_attempt", 0).coerceAtLeast(0)

        val db = MawaqeetDatabase.getInstance(applicationContext)
        val initialSettings = runCatching {
            runBlocking { db.settingsDao().observeSettings().first() }
        }.getOrDefault(AppSettingsEntity()) ?: AppSettingsEntity()

        snoozeMinutes = intent.getIntExtra("snooze_minutes", initialSettings.alarmSnoozeMinutes)
            .let { if (it <= 0) initialSettings.alarmSnoozeMinutes else it }
            .coerceIn(1, 120)
        snoozeMaxCount = intent.getIntExtra("snooze_max_count", initialSettings.alarmSnoozeMaxCount)
            .let { if (it < 0) initialSettings.alarmSnoozeMaxCount else it }
            .coerceIn(0, 50)
        volumeButtonSnoozeEnabled = initialSettings.alarmVolumeButtonSnoozeEnabled
        volumeButtonSnoozeMinutes = initialSettings.alarmVolumeButtonSnoozeMinutes.coerceIn(1, 120)

        val hasAccelerometer = ShakeDetector.isAccelerometerAvailable(this)
        val requestedShakeOnly = ShakePolicy.resolveShakeOnly(
            globalEnabled = initialSettings.alarmShakeOnlyGlobal,
            prayerMode = prayerShakeOnlyMode,
            itemMode = shakeOnlyMode
        )
        effectiveShakeOnly = requestedShakeOnly && hasAccelerometer
        accelerometerMissingForShakeOnly = requestedShakeOnly && !hasAccelerometer
        shakeCountRequired = ShakePolicy.normalizeRequiredShakes(initialSettings.alarmShakeCountRequired)

        val fallbackShakeEnabled = effectiveShakeOnly ||
            ((intentShakeEnabled || initialSettings.alarmShakeToDismissEnabled) && hasAccelerometer)

        // Ensure ActiveAlarmService is the single owner of audio, repeat timer, snooze count, and ShakeDetector.
        // Calling startAlarm for an already-active reqCode is idempotent (no duplicate audio).
        ActiveAlarmService.startAlarm(this, intent)

        setContent {
            val savedSettings by remember { db.settingsDao().observeSettings() }
                .collectAsState(initial = initialSettings)
            val s = savedSettings ?: AppSettingsEntity()
            val svcState by ActiveAlarmService.activeState.collectAsState()
            val currentForThisAlarm = svcState?.takeIf { it.reqCode == reqCode }

            // If ActiveAlarmService stopped (e.g., shake confirmed while UI was open), finish cleanly.
            var sawActiveService by remember { mutableStateOf(false) }
            LaunchedEffect(currentForThisAlarm) {
                if (currentForThisAlarm != null) {
                    sawActiveService = true
                } else if (sawActiveService) {
                    finish()
                }
            }

            val effShakeOnly = currentForThisAlarm?.shakeOnlyActive ?: effectiveShakeOnly
            val effShakeEnabled = currentForThisAlarm?.shakeEnabled ?: fallbackShakeEnabled
            val effSensorMissing = currentForThisAlarm?.accelerometerMissingForShakeOnly ?: accelerometerMissingForShakeOnly
            val effShakeCount = currentForThisAlarm?.shakeCount ?: 0
            val effShakeTarget = currentForThisAlarm?.shakeTarget ?: shakeCountRequired
            val effAudioWarning = currentForThisAlarm?.audioWarningAr
            val effSnoozeMinutes = currentForThisAlarm?.snoozeMinutes ?: snoozeMinutes
            val effSnoozeAttempt = currentForThisAlarm?.snoozeAttempt ?: snoozeAttempt
            val effSnoozeMax = currentForThisAlarm?.snoozeMaxCount ?: snoozeMaxCount
            val effCanSnooze = currentForThisAlarm?.canSnoozeMore
                ?: (snoozeAllowed && !effShakeOnly && (effSnoozeMax <= 0 || effSnoozeAttempt < effSnoozeMax))
            val icon = remember(section) { sectionIconFor(section) }

            MawaqeetTheme(
                isDark = s.isDarkMode,
                themeMode = ThemeMode.fromKey(s.themeMode, s.isDarkMode),
                highContrast = s.highContrast,
                cardStyle = CardStyleMode.fromKey(s.cardStyle),
                spacing = SpacingMode.fromKey(s.spacingMode),
                textSize = TextSizeMode.fromKey(s.textSizeMode),
                textScaleDelta = s.textScaleDelta,
                cornerRadiusDp = s.cornerRadiusDp,
                appBgMode = s.appBgMode,
                appBgColorHex = s.appBgColorHex,
                activeFont = AppFontOption.fromKey(s.fontKey)
            ) {
                if (effShakeOnly) {
                    // Prevent normal back-button dismissal while shake-only mode is active
                    BackHandler(enabled = true) { /* intentionally require shake count */ }
                }
                if (alertMode.equals("FULLSCREEN", ignoreCase = true)) {
                    FullScreenAlarmContent(
                        section = section,
                        icon = icon,
                        title = titleText,
                        subtitle = subtitleText,
                        audioWarningAr = effAudioWarning,
                        snoozeAllowed = effCanSnooze,
                        defaultSnoozeMinutes = effSnoozeMinutes,
                        snoozeAttempt = effSnoozeAttempt,
                        snoozeMaxCount = effSnoozeMax,
                        shakeEnabled = effShakeEnabled,
                        shakeOnlyActive = effShakeOnly,
                        sensorMissingFallback = effSensorMissing,
                        shakeCount = effShakeCount,
                        shakeTarget = effShakeTarget,
                        onSnooze = { minutes -> performSnooze(minutes, fromVolumeButton = false) },
                        onDismiss = { stopAndFinish() }
                    )
                } else {
                    PopupAlarmContent(
                        section = section,
                        icon = icon,
                        title = titleText,
                        subtitle = subtitleText,
                        audioWarningAr = effAudioWarning,
                        snoozeAllowed = effCanSnooze,
                        defaultSnoozeMinutes = effSnoozeMinutes,
                        snoozeAttempt = effSnoozeAttempt,
                        snoozeMaxCount = effSnoozeMax,
                        shakeEnabled = effShakeEnabled,
                        shakeOnlyActive = effShakeOnly,
                        sensorMissingFallback = effSensorMissing,
                        shakeCount = effShakeCount,
                        shakeTarget = effShakeTarget,
                        onSnooze = { minutes -> performSnooze(minutes, fromVolumeButton = false) },
                        onDismiss = { stopAndFinish() }
                    )
                }
            }
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        val svc = ActiveAlarmService.activeState.value?.takeIf { it.reqCode == reqCode }
        val isShakeOnly = svc?.shakeOnlyActive ?: effectiveShakeOnly
        val volSnoozeEnabled = svc?.volumeButtonSnoozeEnabled ?: volumeButtonSnoozeEnabled
        val volSnoozeMin = svc?.volumeButtonSnoozeMinutes ?: volumeButtonSnoozeMinutes
        val canSnooze = svc?.canSnoozeMore ?: (snoozeAllowed && !isShakeOnly && (snoozeMaxCount <= 0 || snoozeAttempt < snoozeMaxCount))

        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
            if (isShakeOnly) return true
            if (volSnoozeEnabled && canSnooze) {
                performSnooze(volSnoozeMin, fromVolumeButton = true)
                return true
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun performSnooze(minutes: Int, fromVolumeButton: Boolean) {
        ActiveAlarmService.snooze(
            context = this,
            reqCode = reqCode,
            minutes = minutes,
            fromVolumeButton = fromVolumeButton
        )
        finish()
    }

    private fun stopAndFinish() {
        ActiveAlarmService.dismiss(this, reqCode)
        finish()
    }

    override fun onDestroy() {
        // Deliberately do NOT stop ActiveAlarmService here so shake-only alarms keep ringing
        // and listening for shakes even if AlertActivity is closed or recreated.
        super.onDestroy()
    }
}

private fun sectionIconFor(section: String): ImageVector = when (section) {
    "PRAYER" -> Icons.Rounded.Mosque
    "MEDICATION" -> Icons.Rounded.Medication
    "FINANCIAL" -> Icons.Rounded.AccountBalanceWallet
    "OCCASION" -> Icons.Rounded.Celebration
    "TRAVEL" -> Icons.Rounded.FlightTakeoff
    "STUDY" -> Icons.Rounded.School
    "MAINTENANCE" -> Icons.Rounded.Build
    else -> Icons.Rounded.Event
}

/**
 * Dedicated full-screen lock-screen presentation (supports both portrait & landscape cleanly).
 */
@Composable
private fun FullScreenAlarmContent(
    section: String,
    icon: ImageVector,
    title: String,
    subtitle: String,
    audioWarningAr: String? = null,
    snoozeAllowed: Boolean,
    defaultSnoozeMinutes: Int = 5,
    snoozeAttempt: Int = 0,
    snoozeMaxCount: Int = 3,
    shakeEnabled: Boolean,
    shakeOnlyActive: Boolean = false,
    sensorMissingFallback: Boolean = false,
    shakeCount: Int,
    shakeTarget: Int,
    onSnooze: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    val tokens = LocalMawaqeetTokens.current
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

    val infiniteTransition = rememberInfiniteTransition(label = "fullscreen_pulse")
    val pulseScale by infiniteTransition.animateFloat(
        initialValue = 1.0f,
        targetValue = 1.6f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "pulse_scale"
    )
    val pulseAlpha by infiniteTransition.animateFloat(
        initialValue = 0.35f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "pulse_alpha"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(tokens.heroGradient())
            .systemBarsPadding()
            .padding(28.dp)
            .testTag("alarm_fullscreen_container"),
        contentAlignment = Alignment.Center
    ) {
        val heroFg = if (tokens.isDark) NightTextPrimary else WarmIvoryElevated
        val infoBlock: @Composable () -> Unit = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(modifier = Modifier.size(136.dp), contentAlignment = Alignment.Center) {
                    Box(
                        modifier = Modifier
                            .size(96.dp)
                            .scale(pulseScale)
                            .clip(CircleShape)
                            .background(NightGoldText.copy(alpha = pulseAlpha))
                    )
                    Box(
                        modifier = Modifier
                            .size(96.dp)
                            .clip(CircleShape)
                            .background(NightGoldText.copy(alpha = 0.22f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(icon, contentDescription = title, tint = NightGoldText, modifier = Modifier.size(48.dp))
                    }
                }
                Spacer(Modifier.height(16.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineMedium,
                    color = heroFg,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
                if (subtitle.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyLarge,
                        color = heroFg.copy(alpha = 0.85f),
                        textAlign = TextAlign.Center
                    )
                }
            }
        }

        val actionsBlock: @Composable (Modifier) -> Unit = { mod ->
            Column(
                modifier = mod,
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (!audioWarningAr.isNullOrBlank()) {
                    Surface(
                        color = heroFg.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(tokens.corners.medium),
                        modifier = Modifier.fillMaxWidth().testTag("alarm_audio_warning_banner")
                    ) {
                        Text(
                            text = audioWarningAr,
                            style = MaterialTheme.typography.labelSmall,
                            color = NightGoldText,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                if (sensorMissingFallback) {
                    Surface(
                        color = heroFg.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(tokens.corners.medium),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "مستشعر التسارع غير متوفر على هذا الجهاز؛ تم تفعيل الإيقاف اليدوي لضمان عدم بقاء المنبّه عالقاً.",
                            style = MaterialTheme.typography.labelSmall,
                            color = NightGoldText,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }

                if (shakeEnabled) {
                    Surface(
                        color = heroFg.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(tokens.corners.medium),
                        modifier = Modifier.fillMaxWidth().testTag("alarm_shake_progress_card")
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (shakeOnlyActive) {
                                Text(
                                    text = "الإيقاف بالهز فقط",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = heroFg,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Text(
                                text = "هزّ الهاتف لإيقاف المنبّه ($shakeCount / $shakeTarget)",
                                style = MaterialTheme.typography.labelLarge,
                                color = NightGoldText,
                                fontWeight = FontWeight.Bold
                            )
                            LinearProgressIndicator(
                                progress = { (shakeCount.toFloat() / shakeTarget.coerceAtLeast(1)).coerceIn(0f, 1f) },
                                color = NightGoldText,
                                trackColor = heroFg.copy(alpha = 0.22f),
                                modifier = Modifier.fillMaxWidth().height(8.dp).clip(CircleShape)
                            )
                            if (shakeOnlyActive) {
                                Text(
                                    text = "أتمّ عدد الهزات المطلوب لإيقاف التنبيه. لا يعطّل هذا الوضع إجراءات الطوارئ أو قيود نظام أندرويد.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = heroFg.copy(alpha = 0.78f),
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }

                if (!shakeOnlyActive) {
                    Button(
                        onClick = onDismiss,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = NightGoldText,
                            contentColor = EspressoBrown
                        ),
                        shape = RoundedCornerShape(tokens.corners.medium),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("alarm_fullscreen_dismiss_btn")
                    ) {
                        Icon(Icons.Rounded.StopCircle, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(if (section == "PRAYER") "تمت الصلاة / إيقاف" else "إيقاف المنبّه", fontWeight = FontWeight.Bold)
                    }

                    if (snoozeAllowed) {
                        val snoozeChoices = listOf(defaultSnoozeMinutes, defaultSnoozeMinutes * 2, defaultSnoozeMinutes * 3)
                            .distinct()
                            .map { it.coerceIn(1, 120) }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            snoozeChoices.forEach { m ->
                                OutlinedButton(
                                    onClick = { onSnooze(m) },
                                    shape = RoundedCornerShape(tokens.corners.medium),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = heroFg),
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                                ) { Text("غفوة $m د") }
                            }
                        }
                        if (snoozeMaxCount > 0) {
                            val rem = (snoozeMaxCount - snoozeAttempt).coerceAtLeast(0)
                            Text(
                                text = "الغفوات المتبقية: $rem / $snoozeMaxCount",
                                style = MaterialTheme.typography.labelSmall,
                                color = heroFg.copy(alpha = 0.78f),
                                textAlign = TextAlign.Center
                            )
                        }
                    } else if (snoozeMaxCount > 0 && snoozeAttempt >= snoozeMaxCount) {
                        Text(
                            text = "تم الوصول إلى الحد الأقصى للغفوات ($snoozeMaxCount)",
                            style = MaterialTheme.typography.labelSmall,
                            color = NightGoldText,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }

        if (isLandscape) {
            Row(
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(32.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) { infoBlock() }
                actionsBlock(Modifier.weight(1f))
            }
        } else {
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Spacer(Modifier.height(16.dp))
                infoBlock()
                actionsBlock(Modifier.fillMaxWidth())
            }
        }
    }
}

/**
 * Compact floating popup dialog card presentation over a dimmed translucent scrim.
 */
@Composable
private fun PopupAlarmContent(
    section: String,
    icon: ImageVector,
    title: String,
    subtitle: String,
    audioWarningAr: String? = null,
    snoozeAllowed: Boolean,
    defaultSnoozeMinutes: Int = 5,
    snoozeAttempt: Int = 0,
    snoozeMaxCount: Int = 3,
    shakeEnabled: Boolean,
    shakeOnlyActive: Boolean = false,
    sensorMissingFallback: Boolean = false,
    shakeCount: Int,
    shakeTarget: Int,
    onSnooze: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    val tokens = LocalMawaqeetTokens.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.50f))
            .padding(20.dp)
            .testTag("alarm_popup_container"),
        contentAlignment = Alignment.Center
    ) {
        MawaqeetCard(
            modifier = Modifier.fillMaxWidth().widthIn(max = 360.dp),
            cornerRadius = tokens.corners.hero,
            contentPadding = 18.dp
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(tokens.corners.small))
                            .background(tokens.gold.copy(alpha = 0.20f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(icon, contentDescription = title, tint = tokens.goldText, modifier = Modifier.size(26.dp))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        if (subtitle.isNotBlank()) {
                            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = tokens.secondaryText)
                        }
                    }
                }

                if (!audioWarningAr.isNullOrBlank()) {
                    Text(
                        text = audioWarningAr,
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.warningColor,
                        modifier = Modifier.testTag("alarm_popup_audio_warning")
                    )
                }

                if (sensorMissingFallback) {
                    Text(
                        text = "مستشعر التسارع غير متوفر على هذا الجهاز؛ تم تفعيل الإيقاف اليدوي احتياطياً.",
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.warningColor
                    )
                }

                if (shakeEnabled) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.testTag("alarm_popup_shake_progress")) {
                        if (shakeOnlyActive) {
                            Text(
                                text = "الإيقاف بالهز فقط",
                                style = MaterialTheme.typography.labelMedium,
                                color = tokens.goldText,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Text(
                            text = "هزّ الهاتف للإيقاف: $shakeCount / $shakeTarget",
                            style = MaterialTheme.typography.labelSmall,
                            color = tokens.goldText
                        )
                        LinearProgressIndicator(
                            progress = { (shakeCount.toFloat() / shakeTarget.coerceAtLeast(1)).coerceIn(0f, 1f) },
                            color = tokens.gold,
                            modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape)
                        )
                        if (shakeOnlyActive) {
                            Text(
                                text = "أتمّ عدد الهزات المطلوب للإيقاف (لا يعطّل إجراءات الطوارئ أو قيود النظام).",
                                style = MaterialTheme.typography.labelSmall,
                                color = tokens.secondaryText
                            )
                        }
                    }
                }

                if (!shakeOnlyActive) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        if (snoozeAllowed) {
                            OutlinedButton(
                                onClick = { onSnooze(defaultSnoozeMinutes) },
                                shape = RoundedCornerShape(tokens.corners.medium),
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                            ) { Text("تأجيل $defaultSnoozeMinutes د") }
                        }
                        Button(
                            onClick = onDismiss,
                            shape = RoundedCornerShape(tokens.corners.medium),
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("alarm_popup_dismiss_btn")
                        ) { Text(if (section == "PRAYER") "تمت الصلاة" else "إغلاق") }
                    }
                }
            }
        }
    }
}
