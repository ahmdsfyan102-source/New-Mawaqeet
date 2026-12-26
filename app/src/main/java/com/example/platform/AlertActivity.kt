package com.example.platform

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.ui.components.MawaqeetCard
import com.example.ui.theme.LocalMawaqeetTokens
import com.example.ui.theme.MawaqeetTheme
import kotlinx.coroutines.delay
import kotlin.math.sqrt

/**
 * Custom MAWAQEET Reminder Alert Screen supporting:
 * - Full-screen and Popup presentation modes
 * - Section-specific single-color geometric icon with spaced gentle ripple waves
 * - Optional Volume Up / Volume Down snooze shortcut while visible
 * - Prayer snooze strictly hidden when disabled
 * - Optional Shake-to-Dismiss ("بدء هز الجهاز") with 2s idle decay (1/sec) + accessible fallback
 */
class AlertActivity : ComponentActivity(), SensorEventListener {
    private var sensorManager: SensorManager? = null
    private var accelSensor: Sensor? = null
    private var previewPlayer: AudioPreviewPlayer? = null

    private var snoozeAllowed = true
    private var reqCode = 100
    private var section = "APPOINTMENT"
    private var titleText = ""
    private var subtitleText = ""
    private var alertMode = "FULLSCREEN"
    private var soundKey = "SOFT_BELL"
    private var volume = 0.85f

    private val shakeActiveState = mutableStateOf(false)
    private val shakeCountState = mutableIntStateOf(0)
    private var lastShakeTimeMs = 0L
    private var lastValidShakeTimeMs = 0L
    private var targetShakeCount = 20

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        reqCode = intent.getIntExtra("req_code", 100)
        section = intent.getStringExtra("section") ?: "APPOINTMENT"
        titleText = intent.getStringExtra("title") ?: "تذكير من مواقيت"
        subtitleText = intent.getStringExtra("subtitle") ?: ""
        alertMode = intent.getStringExtra("alert_mode") ?: "FULLSCREEN"
        val shakeEnabled = intent.getBooleanExtra("shake_enabled", false)
        val autoVibrate = intent.getBooleanExtra("auto_vibrate", true)
        snoozeAllowed = intent.getBooleanExtra("snooze_allowed", true)
        soundKey = intent.getStringExtra("sound_key") ?: "SOFT_BELL"
        volume = intent.getFloatExtra("volume", 0.85f)

        sensorManager = getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        accelSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

        previewPlayer = AudioPreviewPlayer(this).also {
            it.playPreview(soundKey, volume)
        }
        if (autoVibrate) HapticsHelper.gentlePulse(this, true)

        setContent {
            val db = remember { com.example.data.local.MawaqeetDatabase.getInstance(applicationContext) }
            val savedSettings by remember {
                db.settingsDao().observeSettings()
            }.collectAsState(initial = null)
            val s = savedSettings ?: com.example.data.local.AppSettingsEntity()

            MawaqeetTheme(
                isDark = s.isDarkMode,
                themeMode = com.example.ui.theme.ThemeMode.fromKey(s.themeMode, s.isDarkMode),
                highContrast = s.highContrast,
                cardStyle = com.example.ui.theme.CardStyleMode.fromKey(s.cardStyle),
                spacing = com.example.ui.theme.SpacingMode.fromKey(s.spacingMode),
                textSize = com.example.ui.theme.TextSizeMode.fromKey(s.textSizeMode),
                textScaleDelta = s.textScaleDelta,
                activeFont = com.example.ui.theme.AppFontOption.fromKey(s.fontKey)
            ) {
                val shakeActive by shakeActiveState
                val shakeCount by shakeCountState

                // Decay progress by 1 movement/sec after 2 seconds of no valid movement
                LaunchedEffect(shakeActive) {
                    while (shakeActive) {
                        delay(1000L)
                        val idleMs = System.currentTimeMillis() - lastValidShakeTimeMs
                        if (idleMs >= 2000L && shakeCountState.intValue > 0) {
                            shakeCountState.intValue -= 1
                        }
                    }
                }

                AlertContent(
                    section = section,
                    title = titleText,
                    subtitle = subtitleText,
                    isFullscreen = alertMode == "FULLSCREEN",
                    snoozeAllowed = snoozeAllowed,
                    shakeEnabled = shakeEnabled,
                    shakeActive = shakeActive,
                    shakeCount = shakeCount,
                    shakeTarget = targetShakeCount,
                    onStartShake = {
                        shakeActiveState.value = true
                        lastValidShakeTimeMs = System.currentTimeMillis()
                        accelSensor?.let { sensorManager?.registerListener(this, it, SensorManager.SENSOR_DELAY_UI) }
                    },
                    onSnooze = { minutes -> performSnooze(minutes) },
                    onDismiss = { stopAndFinish() }
                )
            }
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (snoozeAllowed && (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN)) {
            performSnooze(5)
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onSensorChanged(event: SensorEvent?) {
        event ?: return
        if (!shakeActiveState.value) return
        val x = event.values[0]
        val y = event.values[1]
        val z = event.values[2]
        val gForce = sqrt(x * x + y * y + z * z) / SensorManager.GRAVITY_EARTH
        val now = System.currentTimeMillis()
        if (gForce > 1.75f && now - lastShakeTimeMs > 300L) {
            lastShakeTimeMs = now
            lastValidShakeTimeMs = now
            val next = shakeCountState.intValue + 1
            shakeCountState.intValue = next
            if (next >= targetShakeCount) {
                stopAndFinish()
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    private fun performSnooze(minutes: Int) {
        ReminderScheduler(this).scheduleSingleReminder(
            requestCode = reqCode + 5000,
            triggerMillis = System.currentTimeMillis() + minutes * 60_000L,
            section = section,
            title = titleText,
            subtitle = "تذكير مؤجّل ($minutes د)",
            alertMode = alertMode,
            shakeEnabled = false,
            autoVibrate = true,
            snoozeAllowed = snoozeAllowed,
            soundKey = soundKey,
            volume = volume
        )
        stopAndFinish()
    }

    private fun stopAndFinish() {
        previewPlayer?.stop()
        sensorManager?.unregisterListener(this)
        finish()
    }

    override fun onDestroy() {
        previewPlayer?.stop()
        sensorManager?.unregisterListener(this)
        super.onDestroy()
    }
}

@Composable
private fun AlertContent(
    section: String,
    title: String,
    subtitle: String,
    isFullscreen: Boolean,
    snoozeAllowed: Boolean,
    shakeEnabled: Boolean,
    shakeActive: Boolean,
    shakeCount: Int,
    shakeTarget: Int,
    onStartShake: () -> Unit,
    onSnooze: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    val tokens = LocalMawaqeetTokens.current
    val sectionIcon = when (section) {
        "PRAYER" -> Icons.Rounded.Mosque
        "MEDICATION" -> Icons.Rounded.Medication
        "FINANCIAL" -> Icons.Rounded.AccountBalanceWallet
        "OCCASION" -> Icons.Rounded.Celebration
        "TRAVEL" -> Icons.Rounded.FlightTakeoff
        "STUDY" -> Icons.Rounded.School
        "MAINTENANCE" -> Icons.Rounded.Build
        else -> Icons.Rounded.Event
    }

    val infiniteTransition = rememberInfiniteTransition(label = "alert_ripple")
    val rippleScale by infiniteTransition.animateFloat(
        initialValue = 1.0f,
        targetValue = 1.55f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1400, delayMillis = 800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "ripple_scale"
    )
    val rippleAlpha by infiniteTransition.animateFloat(
        initialValue = 0.35f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1400, delayMillis = 800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "ripple_alpha"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(if (isFullscreen) tokens.screenGradient(0) else androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.45f), Color.Black.copy(alpha = 0.45f))))
            .padding(20.dp),
        contentAlignment = Alignment.Center
    ) {
        MawaqeetCard(
            modifier = Modifier.fillMaxWidth().widthIn(max = 420.dp),
            cornerRadius = tokens.corners.hero,
            contentPadding = 24.dp
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(modifier = Modifier.size(96.dp), contentAlignment = Alignment.Center) {
                    Box(
                        modifier = Modifier
                            .size(72.dp)
                            .scale(rippleScale)
                            .clip(CircleShape)
                            .background(tokens.gold.copy(alpha = rippleAlpha))
                    )
                    Box(
                        modifier = Modifier
                            .size(72.dp)
                            .clip(CircleShape)
                            .background(tokens.gold.copy(alpha = 0.22f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(sectionIcon, contentDescription = title, tint = tokens.goldText, modifier = Modifier.size(36.dp))
                    }
                }
                Spacer(Modifier.height(14.dp))
                Text(title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
                if (subtitle.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                }
                Spacer(Modifier.height(20.dp))

                if (shakeEnabled) {
                    if (!shakeActive) {
                        Button(
                            onClick = onStartShake,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp)
                        ) { Text("بدء هز الجهاز") }
                    } else {
                        Text("التقدم: $shakeCount / $shakeTarget", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(8.dp))
                        LinearProgressIndicator(
                            progress = { (shakeCount.toFloat() / shakeTarget).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth().height(8.dp).clip(CircleShape),
                            color = tokens.gold
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    // Accessible fallback route so user is never trapped
                    TextButton(onClick = onDismiss) { Text("إغلاق بديل (لإمكانية الوصول)") }
                } else {
                    Button(
                        onClick = onDismiss,
                        shape = RoundedCornerShape(tokens.corners.medium),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp)
                    ) { Text(if (section == "PRAYER") "تمت الصلاة / إغلاق" else "تم / إغلاق") }
                }

                if (snoozeAllowed) {
                    Spacer(Modifier.height(10.dp))
                    Text("تأجيل التذكير (غفوة)", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        listOf(5, 10, 15).forEach { m ->
                            OutlinedButton(
                                onClick = { onSnooze(m) },
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                            ) { Text("$m د") }
                        }
                    }
                }
            }
        }
    }
}
