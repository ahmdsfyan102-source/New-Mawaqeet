package com.example.platform

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.os.Build
import androidx.core.content.ContextCompat
import com.example.R
import com.example.data.local.AppSettingsEntity
import com.example.data.local.PrayerConfigEntity
import com.example.data.local.PrayerNotificationEntity
import com.example.domain.prayer.PrayerCalculator
import kotlin.math.abs

data class AlarmPermissionStatus(
    val notificationsGranted: Boolean,
    val exactAlarmsGranted: Boolean,
    val fullScreenIntentGranted: Boolean = true
) {
    val fullyReady: Boolean get() = notificationsGranted && exactAlarmsGranted && fullScreenIntentGranted
}

object NotificationChannels {
    const val PRAYER = "ch_prayer_v2"
    const val MEDICATION = "ch_medication"
    const val APPOINTMENTS = "ch_appointments"
    const val OCCASIONS = "ch_occasions"
    const val FINANCIAL = "ch_financial"
    const val ADHKAR = "ch_adhkar"
    const val ADHKAR_SERVICE = "ch_adhkar_floating"
    const val STUDY = "ch_study"
    const val TRAVEL = "ch_travel"
    const val TASKS = "ch_tasks"
    const val SAKINAH = "ch_sakinah"
    const val NOTES = "ch_notes"

    fun baseChannelForSection(section: String): String = when (section) {
        "PRAYER" -> PRAYER
        "ADHKAR" -> ADHKAR
        "MEDICATION" -> MEDICATION
        "OCCASION" -> OCCASIONS
        "FINANCIAL" -> FINANCIAL
        "STUDY" -> STUDY
        "TRAVEL" -> TRAVEL
        "TASK" -> TASKS
        "SAKINAH" -> SAKINAH
        "NOTE" -> NOTES
        else -> APPOINTMENTS
    }

    fun buildDynamicChannelId(
        section: String,
        soundKey: String,
        soundUri: String?,
        silentForActivity: Boolean
    ): String {
        val base = baseChannelForSection(section)
        val normalizedKey = soundKey.trim().uppercase().ifBlank { "DEFAULT" }
        if (silentForActivity || normalizedKey == BuiltInSounds.KEY_SILENT) {
            return "${base}_silent"
        }
        val identity = if (!soundUri.isNullOrBlank()) "$normalizedKey|${soundUri.trim()}" else normalizedKey
        val hash = abs(identity.hashCode()).toString(36)
        val safeKey = normalizedKey.replace(Regex("[^A-Z0-9_]"), "_").take(20)
        return "${base}_${safeKey}_$hash"
    }
}

class ReminderScheduler(private val context: Context) {
    private val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
    private val registryPrefs by lazy {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    fun checkPermissions(): AlarmPermissionStatus {
        val notifOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else true
        val exactOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            alarmManager.canScheduleExactAlarms()
        } else true
        val fullScreenOk = if (Build.VERSION.SDK_INT >= 34) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            runCatching { nm.canUseFullScreenIntent() }.getOrDefault(false)
        } else true
        return AlarmPermissionStatus(
            notificationsGranted = notifOk,
            exactAlarmsGranted = exactOk,
            fullScreenIntentGranted = fullScreenOk
        )
    }

    fun ensureNotificationChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channels = listOf(
            NotificationChannel(NotificationChannels.PRAYER, context.getString(R.string.notif_channel_prayer), NotificationManager.IMPORTANCE_HIGH),
            NotificationChannel(NotificationChannels.MEDICATION, context.getString(R.string.notif_channel_medication), NotificationManager.IMPORTANCE_HIGH),
            NotificationChannel(NotificationChannels.APPOINTMENTS, context.getString(R.string.notif_channel_appointments), NotificationManager.IMPORTANCE_HIGH),
            NotificationChannel(NotificationChannels.OCCASIONS, context.getString(R.string.notif_channel_occasions), NotificationManager.IMPORTANCE_HIGH),
            NotificationChannel(NotificationChannels.FINANCIAL, context.getString(R.string.notif_channel_financial), NotificationManager.IMPORTANCE_HIGH),
            NotificationChannel(NotificationChannels.ADHKAR, context.getString(R.string.notif_channel_adhkar), NotificationManager.IMPORTANCE_HIGH),
            NotificationChannel(NotificationChannels.ADHKAR_SERVICE, "واذكروا الله — النافذة العائمة", NotificationManager.IMPORTANCE_LOW).apply {
                setShowBadge(false)
                enableVibration(false)
                setSound(null, null)
            },
            NotificationChannel(NotificationChannels.STUDY, context.getString(R.string.notif_channel_study), NotificationManager.IMPORTANCE_HIGH),
            NotificationChannel(NotificationChannels.TRAVEL, context.getString(R.string.notif_channel_travel), NotificationManager.IMPORTANCE_HIGH),
            NotificationChannel(NotificationChannels.TASKS, context.getString(R.string.notif_channel_tasks), NotificationManager.IMPORTANCE_HIGH),
            NotificationChannel(NotificationChannels.SAKINAH, context.getString(R.string.notif_channel_sakinah), NotificationManager.IMPORTANCE_HIGH),
            NotificationChannel(NotificationChannels.NOTES, "تذكيرات الملاحظات", NotificationManager.IMPORTANCE_HIGH)
        )
        channels.forEach { nm.createNotificationChannel(it) }
    }

    /**
     * Ensures a NotificationChannel configured specifically for the alert's selected sound
     * exists and returns its ID. When [silentForActivity] is true (e.g. AlertActivity will
     * directly play the audio), a silent channel is returned to prevent double playback.
     */
    fun ensureSoundChannel(
        section: String,
        soundKey: String,
        soundUri: String?,
        silentForActivity: Boolean = false
    ): String {
        val channelId = NotificationChannels.buildDynamicChannelId(section, soundKey, soundUri, silentForActivity)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return channelId

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val existing = nm.getNotificationChannel(channelId)
        if (existing != null) {
            if (existing.importance == NotificationManager.IMPORTANCE_NONE) {
                android.util.Log.w(TAG, "Notification channel $channelId is BLOCKED (IMPORTANCE_NONE) by user/system")
            }
            if (!silentForActivity && soundKey != BuiltInSounds.KEY_SILENT && existing.sound == null) {
                android.util.Log.w(TAG, "Notification channel $channelId has NULL sound despite expecting audible soundKey=$soundKey")
            }
            return channelId
        }

        val isAdhan = section == "PRAYER"
        val usageCategory = AudioUsageCategory.forSection(section)
        val baseName = when (section) {
            "PRAYER" -> context.getString(R.string.notif_channel_prayer)
            "ADHKAR" -> context.getString(R.string.notif_channel_adhkar)
            "MEDICATION" -> context.getString(R.string.notif_channel_medication)
            "OCCASION" -> context.getString(R.string.notif_channel_occasions)
            "FINANCIAL" -> context.getString(R.string.notif_channel_financial)
            "STUDY" -> context.getString(R.string.notif_channel_study)
            "TRAVEL" -> context.getString(R.string.notif_channel_travel)
            "TASK" -> context.getString(R.string.notif_channel_tasks)
            "SAKINAH" -> context.getString(R.string.notif_channel_sakinah)
            "NOTE" -> "تذكيرات الملاحظات"
            else -> context.getString(R.string.notif_channel_appointments)
        }
        val importance = NotificationManager.IMPORTANCE_HIGH

        val soundLabel = when {
            silentForActivity -> "تنبيه مرئي"
            soundKey == BuiltInSounds.KEY_SILENT -> "صامت"
            else -> BuiltInSounds.displayLabel(soundKey, isAdhan = isAdhan)
        }

        val channel = NotificationChannel(channelId, "$baseName — $soundLabel", importance)
        if (silentForActivity || soundKey == BuiltInSounds.KEY_SILENT) {
            channel.setSound(null, null)
            channel.enableVibration(false)
        } else {
            channel.enableVibration(true)
            val (resolvedUri, usedFallback) = BuiltInSounds.resolveAudioUri(
                context = context,
                soundKey = soundKey,
                customUri = soundUri,
                isAdhan = isAdhan
            )
            if (usedFallback) {
                android.util.Log.w(TAG, "Sound URI unreadable for section=$section soundKey=$soundKey uri=$soundUri; falling back to default")
                registryPrefs.edit()
                    .putString(KEY_LAST_AUDIO_DIAGNOSTIC, "تم استخدام النغمة الافتراضية لأن الملف الصوتي المخصص للقسم $baseName غير قابل للقراءة.")
                    .apply()
            }
            val finalUri = resolvedUri ?: if (isAdhan) {
                android.provider.Settings.System.DEFAULT_ALARM_ALERT_URI
                    ?: android.provider.Settings.System.DEFAULT_NOTIFICATION_URI
            } else {
                android.provider.Settings.System.DEFAULT_NOTIFICATION_URI
            }
            val attrs = AudioAttributes.Builder()
                .setUsage(usageCategory.audioAttributesUsage)
                .setContentType(if (isAdhan) AudioAttributes.CONTENT_TYPE_MUSIC else AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            if (finalUri != null) {
                channel.setSound(finalUri, attrs)
            }
        }
        runCatching { nm.createNotificationChannel(channel) }
            .onFailure { android.util.Log.e(TAG, "Failed creating notification channel $channelId", it) }
        return channelId
    }

    data class ChannelDiagnostic(
        val channelId: String,
        val appNotificationsEnabled: Boolean,
        val channelExists: Boolean,
        val importance: Int,
        val isBlocked: Boolean,
        val hasSound: Boolean
    )

    fun diagnoseChannel(channelId: String): ChannelDiagnostic {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val appEnabled = runCatching { nm.areNotificationsEnabled() }.getOrDefault(true)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return ChannelDiagnostic(channelId, appEnabled, true, NotificationManager.IMPORTANCE_HIGH, !appEnabled, true)
        }
        val ch = nm.getNotificationChannel(channelId)
        val imp = ch?.importance ?: NotificationManager.IMPORTANCE_DEFAULT
        return ChannelDiagnostic(
            channelId = channelId,
            appNotificationsEnabled = appEnabled,
            channelExists = ch != null,
            importance = imp,
            isBlocked = !appEnabled || imp == NotificationManager.IMPORTANCE_NONE,
            hasSound = ch?.sound != null
        )
    }

    fun lastAudioDiagnosticWarning(): String? =
        registryPrefs.getString(KEY_LAST_AUDIO_DIAGNOSTIC, null)?.takeIf { it.isNotBlank() }

    fun clearAudioDiagnosticWarning() {
        registryPrefs.edit().remove(KEY_LAST_AUDIO_DIAGNOSTIC).apply()
    }

    fun getRegisteredRequestCodes(): Set<Int> = synchronized(registryLock) {
        registryPrefs.getStringSet(KEY_ACTIVE_CODES, emptySet()).orEmpty()
            .mapNotNull { it.toIntOrNull() }
            .toSet()
    }

    private fun registerRequestCode(requestCode: Int) {
        synchronized(registryLock) {
            val current = registryPrefs.getStringSet(KEY_ACTIVE_CODES, emptySet()).orEmpty().toMutableSet()
            if (current.add(requestCode.toString())) {
                registryPrefs.edit().putStringSet(KEY_ACTIVE_CODES, current).apply()
            }
        }
    }

    private fun unregisterRequestCode(requestCode: Int) {
        synchronized(registryLock) {
            val current = registryPrefs.getStringSet(KEY_ACTIVE_CODES, emptySet()).orEmpty().toMutableSet()
            if (current.remove(requestCode.toString())) {
                registryPrefs.edit().putStringSet(KEY_ACTIVE_CODES, current).apply()
            }
        }
    }

    /**
     * Cancels any previously scheduled alarms and delivered notifications whose request codes
     * are not present in [activeRequestCodes] (e.g. deleted events or truncated series).
     * Active user-triggered snooze alarms (>= [SNOOZE_REQ_BASE]) are preserved.
     */
    fun pruneOrphanedAlarms(activeRequestCodes: Set<Int>) {
        val registered = getRegisteredRequestCodes()
        val preservedSnoozes = registered.filter { it >= SNOOZE_REQ_BASE }.toSet()
        val keep = activeRequestCodes + preservedSnoozes
        val orphaned = registered - keep
        orphaned.forEach { code ->
            cancelAlarmAndNotification(code)
        }
        synchronized(registryLock) {
            registryPrefs.edit().putStringSet(KEY_ACTIVE_CODES, keep.map { it.toString() }.toSet()).apply()
        }
    }

    fun schedulePrayerReminders(
        settings: AppSettingsEntity,
        configs: List<PrayerConfigEntity>,
        prayerNotifications: List<PrayerNotificationEntity> = emptyList()
    ): Set<Int> {
        ensureNotificationChannels()
        if (!settings.globalNotifsEnabled) {
            prayerNotifications.forEach { n ->
                cancelAlarmAndNotification(1500 + (n.id.toInt() and 0x7FFF))
            }
            for (idx in 0 until 6) {
                val baseReqCode = 1000 + idx * 10
                cancelAlarmAndNotification(baseReqCode)
                cancelAlarmAndNotification(baseReqCode + 1)
                cancelAlarmAndNotification(baseReqCode + 2)
            }
            return emptySet()
        }
        if (!settings.locationSelected) return emptySet()
        val activeCodes = mutableSetOf<Int>()
        val now = System.currentTimeMillis()
        val schedule = PrayerCalculator.calculateDay(
            nowMillis = now,
            latitude = settings.latitude,
            longitude = settings.longitude,
            timeZoneId = settings.timeZoneId,
            methodId = settings.calculationMethod,
            madhhabId = settings.madhhab,
            highLatitudeRuleId = settings.highLatitudeRule,
            configs = configs
        )
        val configMap = configs.associateBy { it.prayerKey }
        val notifByPrayer = prayerNotifications.groupBy { it.prayerKey }

        schedule.prayers.forEachIndexed { idx, p ->
            val cfg = configMap[p.key.name] ?: return@forEachIndexed
            val baseReqCode = 1000 + idx * 10
            cancelAlarm(baseReqCode)
            cancelAlarm(baseReqCode + 1)
            cancelAlarm(baseReqCode + 2)

            val customList = notifByPrayer[p.key.name].orEmpty()
            if (customList.isNotEmpty()) {
                customList.forEach { n ->
                    val reqCode = 1500 + (n.id.toInt() and 0x7FFF)
                    if (!n.isEnabled) {
                        cancelAlarmAndNotification(reqCode)
                        return@forEach
                    }
                    val offsetMs = n.offsetMinutes.coerceAtLeast(0) * 60_000L
                    val triggerMillis = when (n.triggerType.uppercase()) {
                        "BEFORE" -> p.adjustedEpochMillis - offsetMs
                        "AFTER" -> p.adjustedEpochMillis + offsetMs
                        else -> p.adjustedEpochMillis
                    }
                    if (triggerMillis > now) {
                        val cleanedLabel = n.label.trim().takeUnless { it.isBlank() || it == "الأذان" }
                        val title = cleanedLabel ?: when (n.triggerType.uppercase()) {
                            "BEFORE" -> "اقترب وقت صلاة ${p.key.labelAr}"
                            "AFTER" -> "تذكير بعد أذان ${p.key.labelAr}"
                            else -> if (p.key.isSunrise) "وقت الشروق" else "حان وقت صلاة ${p.key.labelAr}"
                        }
                        val subtitle = when (n.triggerType.uppercase()) {
                            "BEFORE" -> "متبقٍ ${n.offsetMinutes} دقيقة"
                            "AFTER" -> "مضى ${n.offsetMinutes} دقيقة على الأذان"
                            else -> "حسب إعدادات الحساب المحلية"
                        }
                        if (setAlarm(
                            requestCode = reqCode,
                            triggerMillis = triggerMillis,
                            section = "PRAYER",
                            title = title,
                            subtitle = subtitle,
                            alertMode = n.alertMode,
                            shakeEnabled = cfg.shakeToDismiss || n.shakeToDismiss,
                            shakeOnlyMode = n.shakeOnlyMode,
                            prayerShakeOnlyMode = cfg.shakeOnlyMode,
                            autoVibrate = cfg.autoVibrate,
                            snoozeAllowed = settings.prayerSnoozeEnabled,
                            soundKey = n.soundKey,
                            soundUri = n.soundUri,
                            volume = n.volume,
                            entityId = n.id
                        )) activeCodes += reqCode
                    }
                }
            } else {
                if (cfg.adhanEnabled && p.adjustedEpochMillis > now) {
                    if (setAlarm(
                        requestCode = baseReqCode,
                        triggerMillis = p.adjustedEpochMillis,
                        section = "PRAYER",
                        title = if (p.key.isSunrise) "وقت الشروق" else "حان وقت صلاة ${p.key.labelAr}",
                        subtitle = "حسب إعدادات الحساب المحلية",
                        alertMode = cfg.alertMode,
                        shakeEnabled = cfg.shakeToDismiss,
                        shakeOnlyMode = cfg.shakeOnlyMode,
                        prayerShakeOnlyMode = cfg.shakeOnlyMode,
                        autoVibrate = cfg.autoVibrate,
                        snoozeAllowed = settings.prayerSnoozeEnabled,
                        soundKey = cfg.adhanSoundKey,
                        soundUri = cfg.adhanSoundUri,
                        volume = cfg.adhanVolume
                    )) activeCodes += baseReqCode
                }
                if (cfg.preReminderEnabled) {
                    val preMillis = p.adjustedEpochMillis - cfg.preReminderMinutes * 60_000L
                    if (preMillis > now) {
                        if (setAlarm(
                            requestCode = baseReqCode + 1,
                            triggerMillis = preMillis,
                            section = "PRAYER",
                            title = "اقترب وقت صلاة ${p.key.labelAr}",
                            subtitle = "متبقٍ ${cfg.preReminderMinutes} دقيقة",
                            alertMode = "POPUP",
                            shakeEnabled = false,
                            autoVibrate = cfg.autoVibrate,
                            snoozeAllowed = settings.prayerSnoozeEnabled,
                            soundKey = cfg.preReminderSoundKey,
                            soundUri = cfg.preReminderSoundUri,
                            volume = cfg.adhanVolume
                        )) activeCodes += (baseReqCode + 1)
                    }
                }
                if (cfg.postReminderEnabled) {
                    val postMillis = p.adjustedEpochMillis + cfg.postReminderMinutes * 60_000L
                    if (postMillis > now) {
                        if (setAlarm(
                            requestCode = baseReqCode + 2,
                            triggerMillis = postMillis,
                            section = "PRAYER",
                            title = "تذكير بعد أذان ${p.key.labelAr}",
                            subtitle = "مضى ${cfg.postReminderMinutes} دقيقة على الأذان",
                            alertMode = "POPUP",
                            shakeEnabled = false,
                            autoVibrate = cfg.autoVibrate,
                            snoozeAllowed = settings.prayerSnoozeEnabled,
                            soundKey = cfg.postReminderSoundKey,
                            soundUri = cfg.postReminderSoundUri,
                            volume = cfg.adhanVolume
                        )) activeCodes += (baseReqCode + 2)
                    }
                }
            }
        }
        return activeCodes
    }

    fun scheduleSingleReminder(
        requestCode: Int,
        triggerMillis: Long,
        section: String,
        title: String,
        subtitle: String,
        alertMode: String = "POPUP",
        shakeEnabled: Boolean = false,
        shakeOnlyMode: String = ShakePolicy.MODE_INHERIT,
        prayerShakeOnlyMode: String = ShakePolicy.MODE_INHERIT,
        autoVibrate: Boolean = true,
        snoozeAllowed: Boolean = true,
        soundKey: String = "SOFT_BELL",
        soundUri: String? = null,
        volume: Float = 0.85f,
        entityId: Long = 0L,
        entitySubtype: String = "",
        occurrenceDateIso: String? = null,
        repeatDurationMinutes: Int? = null,
        repeatCount: Int? = null,
        snoozeMinutes: Int? = null,
        snoozeMaxCount: Int? = null,
        snoozeAttempt: Int = 0
    ): Boolean {
        if (triggerMillis <= System.currentTimeMillis()) return false
        return setAlarm(
            requestCode = requestCode,
            triggerMillis = triggerMillis,
            section = section,
            title = title,
            subtitle = subtitle,
            alertMode = alertMode,
            shakeEnabled = shakeEnabled,
            shakeOnlyMode = shakeOnlyMode,
            prayerShakeOnlyMode = prayerShakeOnlyMode,
            autoVibrate = autoVibrate,
            snoozeAllowed = snoozeAllowed,
            soundKey = soundKey,
            soundUri = soundUri,
            volume = volume,
            entityId = entityId,
            entitySubtype = entitySubtype,
            occurrenceDateIso = occurrenceDateIso,
            repeatDurationMinutes = repeatDurationMinutes,
            repeatCount = repeatCount,
            snoozeMinutes = snoozeMinutes,
            snoozeMaxCount = snoozeMaxCount,
            snoozeAttempt = snoozeAttempt
        )
    }

    fun cancelNotification(requestCode: Int) {
        runCatching {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.cancel(requestCode)
        }
    }

    fun cancelAlarm(requestCode: Int) {
        // Cancel both URI-distinct intents and any legacy bare intents with the same requestCode
        val taggedIntent = Intent(context, ReminderReceiver::class.java).apply {
            action = ACTION_TRIGGER_ALARM
            data = android.net.Uri.parse("mawaqeet://alarm/$requestCode")
        }
        val legacyIntent = Intent(context, ReminderReceiver::class.java)
        listOf(taggedIntent, legacyIntent).forEach { candidate ->
            val pi = PendingIntent.getBroadcast(
                context,
                requestCode,
                candidate,
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
            )
            if (pi != null) {
                alarmManager.cancel(pi)
                pi.cancel()
            }
        }
        unregisterRequestCode(requestCode)
    }

    fun cancelAlarmAndNotification(requestCode: Int) {
        cancelAlarm(requestCode)
        cancelNotification(requestCode)
    }

    private fun setAlarm(
        requestCode: Int,
        triggerMillis: Long,
        section: String,
        title: String,
        subtitle: String,
        alertMode: String,
        shakeEnabled: Boolean,
        shakeOnlyMode: String = ShakePolicy.MODE_INHERIT,
        prayerShakeOnlyMode: String = ShakePolicy.MODE_INHERIT,
        autoVibrate: Boolean,
        snoozeAllowed: Boolean,
        soundKey: String,
        soundUri: String?,
        volume: Float,
        entityId: Long = 0L,
        entitySubtype: String = "",
        occurrenceDateIso: String? = null,
        repeatDurationMinutes: Int? = null,
        repeatCount: Int? = null,
        snoozeMinutes: Int? = null,
        snoozeMaxCount: Int? = null,
        snoozeAttempt: Int = 0
    ): Boolean {
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            action = ACTION_TRIGGER_ALARM
            data = android.net.Uri.parse("mawaqeet://alarm/$requestCode")
            putExtra("req_code", requestCode)
            putExtra("section", section)
            putExtra("title", title)
            putExtra("subtitle", subtitle)
            putExtra("alert_mode", alertMode)
            putExtra("shake_enabled", shakeEnabled)
            putExtra("shake_only_mode", shakeOnlyMode)
            putExtra("prayer_shake_only_mode", prayerShakeOnlyMode)
            putExtra("auto_vibrate", autoVibrate)
            putExtra("snooze_allowed", snoozeAllowed)
            putExtra("sound_key", soundKey)
            if (!soundUri.isNullOrBlank()) putExtra("sound_uri", soundUri)
            putExtra("volume", volume)
            putExtra("entity_id", entityId)
            if (entitySubtype.isNotBlank()) putExtra("entity_subtype", entitySubtype)
            if (!occurrenceDateIso.isNullOrBlank()) putExtra("occurrence_date_iso", occurrenceDateIso)
            if (repeatDurationMinutes != null && repeatDurationMinutes > 0) {
                putExtra("repeat_duration_minutes", repeatDurationMinutes)
            }
            if (repeatCount != null && repeatCount >= 0) {
                putExtra("repeat_count", repeatCount)
            }
            if (snoozeMinutes != null && snoozeMinutes > 0) {
                putExtra("snooze_minutes", snoozeMinutes)
            }
            if (snoozeMaxCount != null && snoozeMaxCount >= 0) {
                putExtra("snooze_max_count", snoozeMaxCount)
            }
            if (snoozeAttempt > 0) {
                putExtra("snooze_attempt", snoozeAttempt)
            }
        }
        val pi = PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val canExact = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            alarmManager.canScheduleExactAlarms()
        } else true

        val isAppointmentAlarm = section.equals("APPOINTMENT", ignoreCase = true)
        val isCriticalAlarm = section.equals("PRAYER", ignoreCase = true) ||
            section.equals("MEDICATION", ignoreCase = true) ||
            isAppointmentAlarm
        // Ordinary appointments always use AlarmClock, including STANDARD presentation.
        // Prayer and medication preserve their existing presentation-dependent scheduling.
        val useAlarmClock = canExact && (isAppointmentAlarm ||
            (isCriticalAlarm && !alertMode.equals("STANDARD", ignoreCase = true)))

        try {
            if (useAlarmClock) {
                val showIntent = PendingIntent.getActivity(
                    context,
                    requestCode,
                    Intent(context, com.example.MainActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    },
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                alarmManager.setAlarmClock(AlarmManager.AlarmClockInfo(triggerMillis, showIntent), pi)
            } else if (canExact) {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMillis, pi)
            } else {
                android.util.Log.w(TAG, "Exact alarm permission denied; using setAndAllowWhileIdle for req=$requestCode section=$section")
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMillis, pi)
            }
            registerRequestCode(requestCode)
            android.util.Log.i(
                TAG,
                "Scheduled alarm req=$requestCode section=$section alarmClock=$useAlarmClock exact=$canExact trigger=$triggerMillis entity=$entityId"
            )
            return true
        } catch (se: SecurityException) {
            android.util.Log.w(TAG, "SecurityException scheduling alarm req=$requestCode; falling back to inexact", se)
            return try {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMillis, pi)
                registerRequestCode(requestCode)
                true
            } catch (e: Exception) {
                android.util.Log.e(TAG, "Inexact fallback failed req=$requestCode section=$section", e)
                false
            }
        } catch (e: Exception) {
            android.util.Log.e(TAG, "Failed scheduling alarm req=$requestCode section=$section", e)
            return false
        }
    }

    companion object {
        private const val TAG = "ReminderScheduler"
        const val ACTION_TRIGGER_ALARM = "com.mawaqeet.app.ACTION_TRIGGER_ALARM"
        const val SNOOZE_REQ_BASE = 98_000_000
        private const val PREFS_NAME = "mawaqeet_alarm_registry"
        private const val KEY_ACTIVE_CODES = "active_request_codes"
        private const val KEY_LAST_AUDIO_DIAGNOSTIC = "last_audio_diagnostic"
        private val registryLock = Any()
    }
}
