package com.example.platform

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.MawaqeetApp
import com.example.R
import com.example.data.local.AppSettingsEntity
import com.example.data.local.PrayerConfigEntity
import com.example.domain.format.FormatUtils
import com.example.domain.prayer.PrayerCalculator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Persistent ongoing notification showing the next prayer name, exact local time,
 * and a native OS countdown chronometer (API 24+).
 *
 * Uses a dedicated silent low-importance channel so updates never buzz or interrupt.
 * Automatically reschedules itself right after the upcoming prayer passes.
 */
object PrayerCountdownNotifier {
    const val CHANNEL_ID = "ch_prayer_countdown"
    const val NOTIFICATION_ID = 7701
    private const val REFRESH_ALARM_REQ_CODE = 7702
    const val EXTRA_OPEN_ROUTE = "open_route"
    const val ROUTE_OBLIGATORY_PRAYERS = "obligatory_prayers"

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            "العدّاد التنازلي للصلاة القادمة",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "إشعار دائم يعرض الصلاة القادمة والوقت المتبقي لها دون إزعاج"
            setShowBadge(false)
            enableVibration(false)
            setSound(null, null)
        }
        nm.createNotificationChannel(channel)
    }

    fun buildNotification(
        context: Context,
        settings: AppSettingsEntity,
        prayerConfigs: List<PrayerConfigEntity>,
        nowMillis: Long = System.currentTimeMillis()
    ): Pair<Notification, Long> {
        ensureChannel(context)
        val schedule = PrayerCalculator.calculateDay(
            nowMillis = nowMillis,
            latitude = settings.latitude,
            longitude = settings.longitude,
            timeZoneId = settings.timeZoneId,
            methodId = settings.calculationMethod,
            madhhabId = settings.madhhab,
            highLatitudeRuleId = settings.highLatitudeRule,
            configs = prayerConfigs
        )
        val next = schedule.nextPrayer
        val nextTimeText = FormatUtils.formatTime(next.adjustedEpochMillis, settings.timeZoneId, settings.use24Hour)
        val remainingMillis = (next.adjustedEpochMillis - nowMillis).coerceAtLeast(1_000L)
        val cityLabel = settings.cityNameAr.takeIf { it.isNotBlank() }?.let { " • $it" }.orEmpty()

        val tapIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_ROUTE, ROUTE_OBLIGATORY_PRAYERS)
        }
        val tapPi = PendingIntent.getActivity(
            context,
            NOTIFICATION_ID,
            tapIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = "\u200Fالصلاة القادمة: ${next.key.labelAr} ($nextTimeText)"
        val body = "\u200Fالمتبقي لصلاة ${next.key.labelAr}$cityLabel"

        val notif = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setSubText(nextTimeText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(true)
            .setWhen(next.adjustedEpochMillis)
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(tapPi)
            .build()

        // Ensure native chronometer base aligns cleanly if available (API 24+ uses setWhen automatically).
        return notif to (nowMillis + remainingMillis)
    }

    fun update(
        context: Context,
        settings: AppSettingsEntity,
        prayerConfigs: List<PrayerConfigEntity>,
        nowMillis: Long = System.currentTimeMillis()
    ) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (!settings.persistentPrayerNotifEnabled || !settings.locationSelected) {
            cancel(context)
            return
        }
        val (notification, nextTriggerMillis) = buildNotification(context, settings, prayerConfigs, nowMillis)
        runCatching { nm.notify(NOTIFICATION_ID, notification) }
        // Refresh right after the upcoming prayer passes (+2 seconds guard)
        scheduleNextRefresh(context, nextTriggerMillis + 2_000L)
    }

    fun cancel(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        runCatching { nm.cancel(NOTIFICATION_ID) }
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pi = PendingIntent.getBroadcast(
            context,
            REFRESH_ALARM_REQ_CODE,
            Intent(context, PrayerCountdownRefreshReceiver::class.java),
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pi != null) {
            runCatching { am.cancel(pi) }
            pi.cancel()
        }
    }

    private fun scheduleNextRefresh(context: Context, triggerMillis: Long) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val intent = Intent(context, PrayerCountdownRefreshReceiver::class.java)
        val pi = PendingIntent.getBroadcast(
            context,
            REFRESH_ALARM_REQ_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val safeTrigger = triggerMillis.coerceAtLeast(System.currentTimeMillis() + 5_000L)
        val canExact = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) am.canScheduleExactAlarms() else true
        runCatching {
            if (canExact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, safeTrigger, pi)
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, safeTrigger, pi)
        }
    }

    // Utility kept for diagnostic tests confirming SystemClock reference isn't stale
    fun chronometerTargetElapsed(targetWallMillis: Long, nowWallMillis: Long): Long =
        SystemClock.elapsedRealtime() + (targetWallMillis - nowWallMillis).coerceAtLeast(0L)
}

class PrayerCountdownRefreshReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val app = context.applicationContext as? MawaqeetApp ?: return@launch
                val settings = app.container.repository.getSettingsOnce()
                val configs = app.container.repository.getAllPrayerConfigsOnce()
                PrayerCountdownNotifier.update(context, settings, configs)
                MawaqeetPrayerWidget.requestRefresh(context)
            } finally {
                pending.finish()
            }
        }
    }
}
