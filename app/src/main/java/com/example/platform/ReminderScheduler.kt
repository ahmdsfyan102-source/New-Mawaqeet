package com.example.platform

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.example.R
import com.example.data.local.AppSettingsEntity
import com.example.data.local.PrayerConfigEntity
import com.example.domain.prayer.PrayerCalculator

data class AlarmPermissionStatus(
    val notificationsGranted: Boolean,
    val exactAlarmsGranted: Boolean
) {
    val fullyReady: Boolean get() = notificationsGranted && exactAlarmsGranted
}

object NotificationChannels {
    const val PRAYER = "ch_prayer"
    const val MEDICATION = "ch_medication"
    const val APPOINTMENTS = "ch_appointments"
    const val OCCASIONS = "ch_occasions"
    const val FINANCIAL = "ch_financial"
    const val ADHKAR = "ch_adhkar"
    const val STUDY = "ch_study"
    const val TRAVEL = "ch_travel"
    const val TASKS = "ch_tasks"
    const val SAKINAH = "ch_sakinah"
}

class ReminderScheduler(private val context: Context) {
    private val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    fun checkPermissions(): AlarmPermissionStatus {
        val notifOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else true
        val exactOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            alarmManager.canScheduleExactAlarms()
        } else true
        return AlarmPermissionStatus(notificationsGranted = notifOk, exactAlarmsGranted = exactOk)
    }

    fun ensureNotificationChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channels = listOf(
            NotificationChannel(NotificationChannels.PRAYER, context.getString(R.string.notif_channel_prayer), NotificationManager.IMPORTANCE_HIGH),
            NotificationChannel(NotificationChannels.MEDICATION, context.getString(R.string.notif_channel_medication), NotificationManager.IMPORTANCE_HIGH),
            NotificationChannel(NotificationChannels.APPOINTMENTS, context.getString(R.string.notif_channel_appointments), NotificationManager.IMPORTANCE_HIGH),
            NotificationChannel(NotificationChannels.OCCASIONS, context.getString(R.string.notif_channel_occasions), NotificationManager.IMPORTANCE_DEFAULT),
            NotificationChannel(NotificationChannels.FINANCIAL, context.getString(R.string.notif_channel_financial), NotificationManager.IMPORTANCE_HIGH),
            NotificationChannel(NotificationChannels.ADHKAR, context.getString(R.string.notif_channel_adhkar), NotificationManager.IMPORTANCE_LOW),
            NotificationChannel(NotificationChannels.STUDY, context.getString(R.string.notif_channel_study), NotificationManager.IMPORTANCE_HIGH),
            NotificationChannel(NotificationChannels.TRAVEL, context.getString(R.string.notif_channel_travel), NotificationManager.IMPORTANCE_HIGH),
            NotificationChannel(NotificationChannels.TASKS, context.getString(R.string.notif_channel_tasks), NotificationManager.IMPORTANCE_DEFAULT),
            NotificationChannel(NotificationChannels.SAKINAH, context.getString(R.string.notif_channel_sakinah), NotificationManager.IMPORTANCE_DEFAULT)
        )
        channels.forEach { nm.createNotificationChannel(it) }
    }

    fun schedulePrayerReminders(settings: AppSettingsEntity, configs: List<PrayerConfigEntity>) {
        if (!settings.locationSelected) return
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

        schedule.prayers.forEachIndexed { idx, p ->
            val cfg = configMap[p.key.name] ?: return@forEachIndexed
            val baseReqCode = 1000 + idx * 10
            cancelAlarm(baseReqCode)
            cancelAlarm(baseReqCode + 1)
            cancelAlarm(baseReqCode + 2)

            if (cfg.adhanEnabled && p.adjustedEpochMillis > now) {
                setAlarm(
                    requestCode = baseReqCode,
                    triggerMillis = p.adjustedEpochMillis,
                    section = "PRAYER",
                    title = if (p.key.isSunrise) "وقت الشروق" else "حان وقت صلاة ${p.key.labelAr}",
                    subtitle = "حسب إعدادات الحساب المحلية",
                    alertMode = cfg.alertMode,
                    shakeEnabled = cfg.shakeToDismiss,
                    autoVibrate = cfg.autoVibrate,
                    snoozeAllowed = settings.prayerSnoozeEnabled,
                    soundKey = cfg.adhanSoundKey,
                    soundUri = cfg.adhanSoundUri,
                    volume = cfg.adhanVolume
                )
            }
            if (cfg.preReminderEnabled) {
                val preMillis = p.adjustedEpochMillis - cfg.preReminderMinutes * 60_000L
                if (preMillis > now) {
                    setAlarm(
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
                    )
                }
            }
            if (cfg.postReminderEnabled) {
                // Calculated from prayer adhan time, NOT end of audio playback
                val postMillis = p.adjustedEpochMillis + cfg.postReminderMinutes * 60_000L
                if (postMillis > now) {
                    setAlarm(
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
                    )
                }
            }
        }
    }

    fun scheduleSingleReminder(
        requestCode: Int,
        triggerMillis: Long,
        section: String,
        title: String,
        subtitle: String,
        alertMode: String = "POPUP",
        shakeEnabled: Boolean = false,
        autoVibrate: Boolean = true,
        snoozeAllowed: Boolean = true,
        soundKey: String = "SOFT_BELL",
        soundUri: String? = null,
        volume: Float = 0.85f,
        entityId: Long = 0L
    ) {
        if (triggerMillis <= System.currentTimeMillis()) return
        setAlarm(
            requestCode = requestCode,
            triggerMillis = triggerMillis,
            section = section,
            title = title,
            subtitle = subtitle,
            alertMode = alertMode,
            shakeEnabled = shakeEnabled,
            autoVibrate = autoVibrate,
            snoozeAllowed = snoozeAllowed,
            soundKey = soundKey,
            soundUri = soundUri,
            volume = volume,
            entityId = entityId
        )
    }

    fun cancelAlarm(requestCode: Int) {
        val intent = Intent(context, ReminderReceiver::class.java)
        val pi = PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pi != null) {
            alarmManager.cancel(pi)
            pi.cancel()
        }
    }

    private fun setAlarm(
        requestCode: Int,
        triggerMillis: Long,
        section: String,
        title: String,
        subtitle: String,
        alertMode: String,
        shakeEnabled: Boolean,
        autoVibrate: Boolean,
        snoozeAllowed: Boolean,
        soundKey: String,
        soundUri: String?,
        volume: Float,
        entityId: Long = 0L
    ) {
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            putExtra("req_code", requestCode)
            putExtra("section", section)
            putExtra("title", title)
            putExtra("subtitle", subtitle)
            putExtra("alert_mode", alertMode)
            putExtra("shake_enabled", shakeEnabled)
            putExtra("auto_vibrate", autoVibrate)
            putExtra("snooze_allowed", snoozeAllowed)
            putExtra("sound_key", soundKey)
            if (!soundUri.isNullOrBlank()) putExtra("sound_uri", soundUri)
            putExtra("volume", volume)
            putExtra("entity_id", entityId)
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

        if (canExact) {
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMillis, pi)
        } else {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMillis, pi)
        }
    }
}
