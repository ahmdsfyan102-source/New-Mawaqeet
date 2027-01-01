package com.example.platform

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.app.AlarmManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.R
import com.example.data.local.AppSettingsEntity
import com.example.data.local.MawaqeetDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

data class ActiveAlarmState(
    val reqCode: Int,
    val section: String,
    val title: String,
    val subtitle: String,
    val alertMode: String,
    val soundKey: String,
    val soundUri: String?,
    val volume: Float,
    val autoVibrate: Boolean,
    val snoozeAllowed: Boolean,
    val snoozeMinutes: Int,
    val snoozeMaxCount: Int,
    val snoozeAttempt: Int,
    val volumeButtonSnoozeEnabled: Boolean,
    val volumeButtonSnoozeMinutes: Int,
    val repeatDurationMinutes: Int,
    val repeatCount: Int,
    val shakeEnabled: Boolean,
    val shakeOnlyActive: Boolean,
    val shakeOnlyMode: String,
    val prayerShakeOnlyMode: String,
    val accelerometerMissingForShakeOnly: Boolean,
    val shakeCount: Int,
    val shakeTarget: Int,
    val audioWarningAr: String? = null,
    val startedAtEpochMillis: Long = System.currentTimeMillis()
) {
    val canSnoozeMore: Boolean
        get() = snoozeAllowed && !shakeOnlyActive && (snoozeMaxCount <= 0 || snoozeAttempt < snoozeMaxCount)

    val remainingSnoozes: Int
        get() = if (snoozeMaxCount <= 0) Int.MAX_VALUE else (snoozeMaxCount - snoozeAttempt).coerceAtLeast(0)
}

/**
 * Lifecycle-safe foreground service that owns the active alarm session:
 * - Single [AudioPreviewPlayer] instance (prevents duplicate concurrent audio playback).
 * - Configurable repeat duration timeout & repeat count limit.
 * - Configurable snooze interval, max snooze count, and volume-button snooze policy.
 * - Persistent [ShakeDetector] so shake-only alarms keep ringing and counting shakes
 *   even if [AlertActivity] is closed, backgrounded, or recreated.
 */
class ActiveAlarmService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var previewPlayer: AudioPreviewPlayer? = null
    private var shakeDetector: ShakeDetector? = null
    private var timeoutJob: Job? = null
    private var activeReqCode: Int? = null
    private var alarmWakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_DISMISS -> {
                val req = intent.getIntExtra(EXTRA_REQ_CODE, activeReqCode ?: -1)
                if (activeReqCode == null || req == activeReqCode || req == -1) {
                    stopAlarmSession(cancelNotification = true)
                }
                return START_NOT_STICKY
            }
            ACTION_SNOOZE -> {
                val req = intent.getIntExtra(EXTRA_REQ_CODE, activeReqCode ?: -1)
                val requestedMinutes = intent.getIntExtra(EXTRA_SNOOZE_MINUTES, -1)
                val fromVolumeButton = intent.getBooleanExtra(EXTRA_FROM_VOLUME_BUTTON, false)
                if (activeReqCode != null && (req == activeReqCode || req == -1)) {
                    performSnooze(requestedMinutes, fromVolumeButton)
                }
                return START_NOT_STICKY
            }
            ACTION_START_ALARM -> {
                if (intent != null) {
                    // Promote before DB reads and MediaPlayer.prepare().
                    ensureChannel()
                    startForegroundCompat(buildStartingNotification(intent))
                    acquireAlarmWakeLock()
                    startAlarmSession(intent)
                } else {
                    stopSelf()
                }
                return START_STICKY
            }
            null -> {
                val active = _activeState.value
                if (active == null) stopSelf()
                else {
                    ensureChannel()
                    startForegroundCompat(buildOngoingNotification(active))
                    acquireAlarmWakeLock()
                }
                return START_STICKY
            }
            else -> return START_NOT_STICKY
        }
    }

    private fun startAlarmSession(intent: Intent) {
        val reqCode = intent.getIntExtra("req_code", 100)
        val current = _activeState.value
        if (current != null && current.reqCode == reqCode && previewPlayer != null) {
            // Same alarm session already active; avoid duplicating audio or resetting shake progress.
            startForegroundCompat(buildOngoingNotification(current))
            return
        }

        // Stop any prior session cleanly before starting the new one.
        stopMediaAndSensors()

        val section = intent.getStringExtra("section") ?: "APPOINTMENT"
        val title = intent.getStringExtra("title") ?: "تذكير من مواقيت"
        val subtitle = intent.getStringExtra("subtitle") ?: ""
        val alertMode = intent.getStringExtra("alert_mode") ?: "FULLSCREEN"
        val intentShakeEnabled = intent.getBooleanExtra("shake_enabled", false)
        val shakeOnlyMode = intent.getStringExtra("shake_only_mode") ?: ShakePolicy.MODE_INHERIT
        val prayerShakeOnlyMode = intent.getStringExtra("prayer_shake_only_mode") ?: ShakePolicy.MODE_INHERIT
        val autoVibrateExtra = intent.getBooleanExtra("auto_vibrate", true)
        val snoozeAllowed = intent.getBooleanExtra("snooze_allowed", true)
        val soundKey = intent.getStringExtra("sound_key") ?: "SOFT_BELL"
        val soundUri = intent.getStringExtra("sound_uri")
        val volume = intent.getFloatExtra("volume", 0.85f)
        val snoozeAttempt = intent.getIntExtra("snooze_attempt", 0).coerceAtLeast(0)

        val db = MawaqeetDatabase.getInstance(applicationContext)
        val settings = runCatching {
            runBlocking { db.settingsDao().observeSettings().first() }
        }.getOrDefault(AppSettingsEntity()) ?: AppSettingsEntity()

        val repeatDurationMin = if (intent.hasExtra("repeat_duration_minutes")) {
            intent.getIntExtra("repeat_duration_minutes", settings.alarmRepeatDurationMinutes).coerceIn(0, 60)
        } else {
            settings.alarmRepeatDurationMinutes.coerceIn(0, 60)
        }
        val repeatCount = intent.getIntExtra("repeat_count", settings.alarmRepeatCount)
            .let { if (it < 0) settings.alarmRepeatCount else it }
            .coerceIn(0, 100)
        val snoozeMinutes = intent.getIntExtra("snooze_minutes", settings.alarmSnoozeMinutes)
            .let { if (it <= 0) settings.alarmSnoozeMinutes else it }
            .coerceIn(1, 120)
        val snoozeMaxCount = intent.getIntExtra("snooze_max_count", settings.alarmSnoozeMaxCount)
            .let { if (it < 0) settings.alarmSnoozeMaxCount else it }
            .coerceIn(0, 50)
        val volBtnSnoozeEnabled = settings.alarmVolumeButtonSnoozeEnabled
        val volBtnSnoozeMinutes = settings.alarmVolumeButtonSnoozeMinutes.coerceIn(1, 120)
        val autoVibrate = autoVibrateExtra && settings.alarmDefaultVibrateEnabled

        val hasAccelerometer = ShakeDetector.isAccelerometerAvailable(this)
        val requestedShakeOnly = ShakePolicy.resolveShakeOnly(
            globalEnabled = settings.alarmShakeOnlyGlobal,
            prayerMode = prayerShakeOnlyMode,
            itemMode = shakeOnlyMode
        )
        val effectiveShakeOnly = requestedShakeOnly && hasAccelerometer
        val sensorMissing = requestedShakeOnly && !hasAccelerometer
        val shakeTarget = ShakePolicy.normalizeRequiredShakes(settings.alarmShakeCountRequired)
        val shakeEnabled = effectiveShakeOnly ||
            ((intentShakeEnabled || settings.alarmShakeToDismissEnabled) && hasAccelerometer)

        val isAdhanAudio = section == "PRAYER" && soundKey in BuiltInSounds.adhanSounds.map { it.key }
        val isAppointmentAlarm = section.equals("APPOINTMENT", ignoreCase = true)
        val shouldLoop = !isAdhanAudio && soundKey != BuiltInSounds.KEY_SILENT &&
            (if (isAppointmentAlarm) repeatCount == 0
            else (section == "MEDICATION" || alertMode.equals("FULLSCREEN", ignoreCase = true) || repeatCount > 0 || repeatDurationMin > 0))

        var audioWarningAr: String? = null
        val player = AudioPreviewPlayer(this)
        val usageCategory = AudioUsageCategory.forSection(section)
        if (usageCategory == AudioUsageCategory.ALARM && player.isAlarmStreamMuted()) {
            audioWarningAr = "مستوى صوت المنبّه في الجهاز مكتوم حالياً."
        }
        val result = player.playPreview(
            soundKey = soundKey,
            volume = volume,
            customUri = soundUri,
            isAdhan = isAdhanAudio,
            usageCategory = usageCategory,
            looping = shouldLoop,
            ignoreTransientFocusLoss = true,
            onPlaybackCompleted = if (isAppointmentAlarm && repeatCount > 0) {
                { completedCycles ->
                    val shouldContinue = completedCycles <= repeatCount
                    if (!shouldContinue) {
                        serviceScope.launch {
                            delay(50)
                            if (activeReqCode == reqCode) stopAlarmSession(cancelNotification = true)
                        }
                    }
                    shouldContinue
                }
            } else null
        )
        if (result.status == PlaybackStatus.PLAYING_FALLBACK_MISSING_URI || result.status == PlaybackStatus.FAILED) {
            audioWarningAr = result.messageAr ?: audioWarningAr
        }
        previewPlayer = player

        if (autoVibrate) {
            HapticsHelper.gentlePulse(this, true)
        }

        if (shakeEnabled) {
            shakeDetector = ShakeDetector(
                context = this,
                filter = ShakeThresholdFilter(requiredShakes = shakeTarget),
                onShakeProgress = { count, target ->
                    _activeState.value = _activeState.value?.copy(shakeCount = count, shakeTarget = target)
                },
                onShakeConfirmed = {
                    Log.i(TAG, "Shake count confirmed for req=$reqCode; stopping alarm session")
                    stopAlarmSession(cancelNotification = true)
                }
            ).also { it.start() }
        }

        val state = ActiveAlarmState(
            reqCode = reqCode,
            section = section,
            title = title,
            subtitle = subtitle,
            alertMode = alertMode,
            soundKey = soundKey,
            soundUri = soundUri,
            volume = volume,
            autoVibrate = autoVibrate,
            snoozeAllowed = snoozeAllowed,
            snoozeMinutes = snoozeMinutes,
            snoozeMaxCount = snoozeMaxCount,
            snoozeAttempt = snoozeAttempt,
            volumeButtonSnoozeEnabled = volBtnSnoozeEnabled,
            volumeButtonSnoozeMinutes = volBtnSnoozeMinutes,
            repeatDurationMinutes = repeatDurationMin,
            repeatCount = repeatCount,
            shakeEnabled = shakeEnabled,
            shakeOnlyActive = effectiveShakeOnly,
            shakeOnlyMode = shakeOnlyMode,
            prayerShakeOnlyMode = prayerShakeOnlyMode,
            accelerometerMissingForShakeOnly = sensorMissing,
            shakeCount = 0,
            shakeTarget = shakeTarget,
            audioWarningAr = audioWarningAr
        )
        activeReqCode = reqCode
        _activeState.value = state

        ensureChannel()
        startForegroundCompat(buildOngoingNotification(state))

        scheduleRepeatTimeout(state)
    }

    private fun scheduleRepeatTimeout(state: ActiveAlarmState) {
        timeoutJob?.cancel()
        // Zero means continue until manual dismissal; retain a strict one-hour safety watchdog,
        // including for shake-only sessions.
        val requestedDurationMs = if (state.repeatDurationMinutes <= 0) {
            MAX_SESSION_DURATION_MS
        } else {
            state.repeatDurationMinutes.coerceAtMost(60) * 60_000L
        }
        val maxMs = requestedDurationMs.coerceAtMost(MAX_SESSION_DURATION_MS)
        timeoutJob = serviceScope.launch {
            delay(maxMs)
            Log.i(TAG, "Alarm safety/duration timeout elapsed (${maxMs}ms) for req=${state.reqCode}; stopping")
            stopAlarmSession(cancelNotification = true)
        }
    }

    private fun performSnooze(requestedMinutes: Int, fromVolumeButton: Boolean) {
        val state = _activeState.value ?: return
        if (!state.canSnoozeMore) {
            Log.i(TAG, "Snooze rejected req=${state.reqCode} (shakeOnly=${state.shakeOnlyActive}, attempt=${state.snoozeAttempt}/${state.snoozeMaxCount})")
            return
        }
        if (fromVolumeButton && !state.volumeButtonSnoozeEnabled) return
        val minutes = when {
            requestedMinutes > 0 -> requestedMinutes
            fromVolumeButton -> state.volumeButtonSnoozeMinutes
            else -> state.snoozeMinutes
        }.coerceIn(1, 120)

        val nextAttempt = state.snoozeAttempt + 1
        val snoozeScheduled = ReminderScheduler(this).scheduleSingleReminder(
            requestCode = ReminderScheduler.SNOOZE_REQ_BASE + (state.reqCode and 0xFFFFF),
            triggerMillis = System.currentTimeMillis() + minutes * 60_000L,
            section = state.section,
            title = state.title,
            subtitle = "تذكير مؤجّل ($minutes د) — غفوة $nextAttempt" +
                if (state.snoozeMaxCount > 0) "/${state.snoozeMaxCount}" else "",
            alertMode = state.alertMode,
            shakeEnabled = state.shakeEnabled,
            shakeOnlyMode = state.shakeOnlyMode,
            prayerShakeOnlyMode = state.prayerShakeOnlyMode,
            autoVibrate = state.autoVibrate,
            snoozeAllowed = state.snoozeAllowed,
            soundKey = state.soundKey,
            soundUri = state.soundUri,
            volume = state.volume,
            repeatDurationMinutes = state.repeatDurationMinutes,
            repeatCount = state.repeatCount,
            snoozeMinutes = state.snoozeMinutes,
            snoozeMaxCount = state.snoozeMaxCount,
            snoozeAttempt = nextAttempt
        )
        if (snoozeScheduled) {
            stopAlarmSession(cancelNotification = true)
        } else {
            Log.e(TAG, "Snooze scheduling failed for req=${state.reqCode}; keeping current alarm active")
        }
    }

    private fun buildStartingNotification(intent: Intent): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(ReminderReceiver.smallIconForSection(intent.getStringExtra("section") ?: "APPOINTMENT"))
            .setContentTitle(intent.getStringExtra("title") ?: "منبّه مواقيت")
            .setContentText("جارٍ تشغيل التنبيه")
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setOngoing(true)
            .setAutoCancel(false)
            .build()

    private fun acquireAlarmWakeLock() {
        if (alarmWakeLock?.isHeld == true) return
        val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        alarmWakeLock = powerManager.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "MAWAQEET:ActiveAppointmentAlarm"
        ).apply {
            setReferenceCounted(false)
            acquire(MAX_SESSION_DURATION_MS)
        }
    }

    private fun releaseAlarmWakeLock() {
        val held = alarmWakeLock
        alarmWakeLock = null
        if (held?.isHeld == true) runCatching { held.release() }
    }

    private fun canUseFullScreenIntent(): Boolean =
        Build.VERSION.SDK_INT < 34 ||
            runCatching {
                (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).canUseFullScreenIntent()
            }.getOrDefault(false)

    private fun buildOngoingNotification(state: ActiveAlarmState): Notification {
        val openIntent = Intent(this, AlertActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra("req_code", state.reqCode)
            putExtra("section", state.section)
            putExtra("title", state.title)
            putExtra("subtitle", state.subtitle)
            putExtra("alert_mode", state.alertMode)
            putExtra("shake_enabled", state.shakeEnabled)
            putExtra("shake_only_mode", state.shakeOnlyMode)
            putExtra("prayer_shake_only_mode", state.prayerShakeOnlyMode)
            putExtra("auto_vibrate", state.autoVibrate)
            putExtra("snooze_allowed", state.snoozeAllowed)
            putExtra("sound_key", state.soundKey)
            if (!state.soundUri.isNullOrBlank()) putExtra("sound_uri", state.soundUri)
            putExtra("volume", state.volume)
            putExtra("snooze_attempt", state.snoozeAttempt)
        }
        val openPi = PendingIntent.getActivity(
            this,
            state.reqCode,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(ReminderReceiver.smallIconForSection(state.section))
            .setContentTitle(state.title)
            .setContentText(
                if (state.shakeOnlyActive) "هزّ الهاتف للإيقاف (${state.shakeCount}/${state.shakeTarget})"
                else state.subtitle.ifBlank { "تنبيه نشط" }
            )
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setOngoing(true)
            .setAutoCancel(false)
            .setContentIntent(openPi)
            .apply {
                if ((state.alertMode.equals("FULLSCREEN", true) || state.alertMode.equals("POPUP", true)) &&
                    canUseFullScreenIntent()
                ) setFullScreenIntent(openPi, true)
            }

        if (!state.shakeOnlyActive) {
            val dismissIntent = Intent(this, ActiveAlarmService::class.java).apply {
                action = ACTION_DISMISS
                putExtra(EXTRA_REQ_CODE, state.reqCode)
            }
            val dismissPi = PendingIntent.getService(
                this,
                state.reqCode + 1_000_000,
                dismissIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(R.drawable.ic_notif_mawaqeet, "إيقاف", dismissPi)

            if (state.canSnoozeMore) {
                val snoozeIntent = Intent(this, ActiveAlarmService::class.java).apply {
                    action = ACTION_SNOOZE
                    putExtra(EXTRA_REQ_CODE, state.reqCode)
                    putExtra(EXTRA_SNOOZE_MINUTES, state.snoozeMinutes)
                }
                val snoozePi = PendingIntent.getService(
                    this,
                    state.reqCode + 2_000_000,
                    snoozeIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                builder.addAction(R.drawable.ic_notif_mawaqeet, "غفوة ${state.snoozeMinutes} د", snoozePi)
            }
        }
        return builder.build()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "المنبّه النشط",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            setSound(null, null) // Audio is played directly by ActiveAlarmService to prevent doubling
            enableVibration(false)
            setShowBadge(true)
        }
        nm.createNotificationChannel(channel)
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                preferredForegroundServiceType()
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun preferredForegroundServiceType(): Int {
        val exactAlarmEligible = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            runCatching { (getSystemService(Context.ALARM_SERVICE) as AlarmManager).canScheduleExactAlarms() }
                .getOrDefault(false)
        return if (exactAlarmEligible) {
            android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED
        } else {
            android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        }
    }

    private fun stopMediaAndSensors() {
        timeoutJob?.cancel()
        timeoutJob = null
        previewPlayer?.stop()
        previewPlayer = null
        shakeDetector?.stop()
        shakeDetector = null
    }

    private fun stopAlarmSession(cancelNotification: Boolean) {
        val prevReq = activeReqCode
        stopMediaAndSensors()
        releaseAlarmWakeLock()
        activeReqCode = null
        _activeState.value = null
        if (cancelNotification && prevReq != null) {
            runCatching {
                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.cancel(prevReq)
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
        stopSelf()
    }

    override fun onDestroy() {
        stopMediaAndSensors()
        releaseAlarmWakeLock()
        _activeState.value = null
        activeReqCode = null
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "ActiveAlarmService"
        private const val CHANNEL_ID = "ch_active_alarm_service"
        private const val NOTIFICATION_ID = 99_401
        private const val MAX_SESSION_DURATION_MS = 60L * 60L * 1000L

        const val ACTION_START_ALARM = "com.mawaqeet.app.ACTION_START_ACTIVE_ALARM"
        const val ACTION_DISMISS = "com.mawaqeet.app.ACTION_DISMISS_ACTIVE_ALARM"
        const val ACTION_SNOOZE = "com.mawaqeet.app.ACTION_SNOOZE_ACTIVE_ALARM"

        const val EXTRA_REQ_CODE = "req_code"
        const val EXTRA_SNOOZE_MINUTES = "snooze_minutes"
        const val EXTRA_FROM_VOLUME_BUTTON = "from_volume_button"

        private val _activeState = MutableStateFlow<ActiveAlarmState?>(null)
        val activeState: StateFlow<ActiveAlarmState?> = _activeState.asStateFlow()

        fun startAlarm(context: Context, sourceIntent: Intent): Boolean {
            val svcIntent = Intent(context, ActiveAlarmService::class.java).apply {
                action = ACTION_START_ALARM
                sourceIntent.extras?.let { putExtras(it) }
            }
            return try {
                ContextCompat.startForegroundService(context, svcIntent)
                true
            } catch (e: Exception) {
                Log.e(TAG, "Failed starting ActiveAlarmService as foreground service", e)
                false
            }
        }

        fun dismiss(context: Context, reqCode: Int) {
            val svcIntent = Intent(context, ActiveAlarmService::class.java).apply {
                action = ACTION_DISMISS
                putExtra(EXTRA_REQ_CODE, reqCode)
            }
            runCatching { context.startService(svcIntent) }
                .onFailure { Log.w(TAG, "Failed sending dismiss to ActiveAlarmService", it) }
        }

        fun snooze(context: Context, reqCode: Int, minutes: Int = -1, fromVolumeButton: Boolean = false) {
            val svcIntent = Intent(context, ActiveAlarmService::class.java).apply {
                action = ACTION_SNOOZE
                putExtra(EXTRA_REQ_CODE, reqCode)
                putExtra(EXTRA_SNOOZE_MINUTES, minutes)
                putExtra(EXTRA_FROM_VOLUME_BUTTON, fromVolumeButton)
            }
            runCatching { context.startService(svcIntent) }
                .onFailure { Log.w(TAG, "Failed sending snooze to ActiveAlarmService", it) }
        }
    }
}
