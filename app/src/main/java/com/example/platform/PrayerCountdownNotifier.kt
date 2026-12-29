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
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.MawaqeetApp
import com.example.R
import com.example.data.local.AppSettingsEntity
import com.example.data.local.PrayerConfigEntity
import com.example.domain.format.FormatUtils
import com.example.domain.prayer.PrayerCalculator
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Persistent silent ongoing notification showing the next prayer name, exact local time,
 * live OS countdown chronometer, official MAWAQEET logo, and 3 quick shortcuts in exact order:
 * 1. Sakinah (`sakinah`)
 * 2. Adhkar (`adhkar_hub`)
 * 3. Calendar (`calendar`)
 *
 * Uses DecoratedCustomViewStyle so the notification remains manually collapsible/expandable
 * while keeping compact and rich layouts coherent across light and dark notification shades.
 */
object PrayerCountdownNotifier {
    const val CHANNEL_ID = "ch_prayer_countdown"
    const val NOTIFICATION_ID = 7701
    private const val REFRESH_ALARM_REQ_CODE = 7702
    const val REQ_CODE_SAKINAH = 7711
    const val REQ_CODE_ADHKAR = 7712
    const val REQ_CODE_CALENDAR = 7713

    const val EXTRA_OPEN_ROUTE = "open_route"
    const val ROUTE_OBLIGATORY_PRAYERS = "obligatory_prayers"
    const val ROUTE_SAKINAH = "sakinah"
    const val ROUTE_ADHKAR = "adhkar_hub"
    const val ROUTE_CALENDAR = "calendar"

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            "العدّاد التنازلي للصلاة القادمة",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "إشعار دائم يعرض الصلاة القادمة والوقت المتبقي لها واختصارات سريعة دون إزعاج"
            setShowBadge(false)
            enableVibration(false)
            setSound(null, null)
        }
        nm.createNotificationChannel(channel)
    }

    private fun routePendingIntent(context: Context, requestCode: Int, route: String): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            action = "com.mawaqeet.app.ACTION_OPEN_$route"
            putExtra(EXTRA_OPEN_ROUTE, route)
        }
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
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
        val chronoBase = chronometerTargetElapsed(next.adjustedEpochMillis, nowMillis)
        val citySuffix = settings.cityNameAr.takeIf { it.isNotBlank() }?.let { " • $it" }.orEmpty()

        val openPrayersPi = routePendingIntent(context, NOTIFICATION_ID, ROUTE_OBLIGATORY_PRAYERS)
        val sakinahPi = routePendingIntent(context, REQ_CODE_SAKINAH, ROUTE_SAKINAH)
        val adhkarPi = routePendingIntent(context, REQ_CODE_ADHKAR, ROUTE_ADHKAR)
        val calendarPi = routePendingIntent(context, REQ_CODE_CALENDAR, ROUTE_CALENDAR)

        val prayerHeadline = "الصلاة القادمة: ${next.key.labelAr}"
        val prayerMeta = "$nextTimeText$citySuffix"

        val collapsedViews = RemoteViews(context.packageName, R.layout.notif_prayer_collapsed).apply {
            setTextViewText(R.id.notif_collapsed_prayer, prayerHeadline)
            setTextViewText(R.id.notif_collapsed_time, prayerMeta)
            setChronometer(R.id.notif_collapsed_chronometer, chronoBase, null, true)
            setChronometerCountDown(R.id.notif_collapsed_chronometer, true)
        }

        val roundedLogo = NotificationIconHelper.roundedExpandedLogo(context)

        val expandedViews = RemoteViews(context.packageName, R.layout.notif_prayer_expanded).apply {
            if (roundedLogo != null) {
                setImageViewBitmap(R.id.notif_logo, roundedLogo)
            } else {
                setImageViewResource(R.id.notif_logo, R.drawable.mawaqeet_logo)
            }
            setTextViewText(R.id.notif_expanded_prayer, prayerHeadline)
            setTextViewText(R.id.notif_expanded_time, prayerMeta)
            setChronometer(R.id.notif_expanded_chronometer, chronoBase, null, true)
            setChronometerCountDown(R.id.notif_expanded_chronometer, true)
            setOnClickPendingIntent(R.id.notif_header_click, openPrayersPi)
            setOnClickPendingIntent(R.id.notif_shortcut_sakinah, sakinahPi)
            setOnClickPendingIntent(R.id.notif_shortcut_adhkar, adhkarPi)
            setOnClickPendingIntent(R.id.notif_shortcut_calendar, calendarPi)
        }

        val notif = NotificationCompat.Builder(context, CHANNEL_ID)
            // Android requires a valid small-icon resource; this transparent vector keeps the
            // collapsed notification free of the old crescent-and-star artwork.
            .setSmallIcon(R.drawable.ic_notif_transparent)
            .setContentTitle("$prayerHeadline ($nextTimeText)")
            .setContentText("المتبقي لصلاة ${next.key.labelAr}$citySuffix")
            .setStyle(NotificationCompat.DecoratedCustomViewStyle())
            .setCustomContentView(collapsedViews)
            .setCustomBigContentView(expandedViews)
            .setOngoing(true)
            .setAutoCancel(false)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(true)
            .setWhen(next.adjustedEpochMillis)
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(openPrayersPi)
            .build()

        // Ensure accurate refresh at the earlier of next prayer transition or next local midnight rollover
        val nextMidnightMillis = runCatching {
            val zone = ZoneId.of(settings.timeZoneId)
            Instant.ofEpochMilli(nowMillis)
                .atZone(zone)
                .toLocalDate()
                .plusDays(1)
                .atStartOfDay(zone)
                .toInstant()
                .toEpochMilli()
        }.getOrDefault(nowMillis + remainingMillis)

        val nextRefreshMillis = minOf(nowMillis + remainingMillis, nextMidnightMillis)
        return notif to nextRefreshMillis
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
        // Refresh right after the upcoming prayer passes or midnight rolls over (+2s guard)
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
                MawaqeetWidgetRenderer.updateAllWidgetsSuspend(context.applicationContext)
            } finally {
                pending.finish()
            }
        }
    }
}
