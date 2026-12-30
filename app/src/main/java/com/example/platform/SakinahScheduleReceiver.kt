package com.example.platform

import android.Manifest
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.MawaqeetApp
import com.example.R
import com.example.data.local.SakinahActiveSessionEntity
import com.example.domain.format.FormatUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * BroadcastReceiver executing Sakinah Scheduled Locks automatically at their configured time
 * (NO confirmation required) and firing optional advance notifications before start.
 */
class SakinahScheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val scheduleId = intent.getLongExtra(SakinahScheduleAlarmManager.EXTRA_SCHEDULE_ID, 0L)
        if (scheduleId <= 0L) return

        val app = context.applicationContext as? MawaqeetApp ?: return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = app.container.database
                val settings = db.settingsDao().getSettingsOnce() ?: return@launch
                if (!settings.sakinahEnabled) return@launch
                val now = System.currentTimeMillis()

                when (action) {
                    SakinahScheduleAlarmManager.ACTION_SCHEDULE_END -> {
                        // End reconciliation must not depend on the schedule row still existing:
                        // a user may delete/pause the schedule while its already-started session runs.
                        SakinahSessionAuthority.reconcile(context, "SCHEDULE_END")
                    }
                    SakinahScheduleAlarmManager.ACTION_SCHEDULE_ADVANCE -> {
                        val schedule = db.sakinahDao().getScheduleByIdOnce(scheduleId) ?: return@launch
                        if (schedule.isPaused || schedule.advanceNotifyMinutes <= 0) return@launch
                        postAdvanceNotification(context, schedule.id, schedule.title, schedule.advanceNotifyMinutes)
                    }
                    SakinahScheduleAlarmManager.ACTION_SCHEDULE_START -> {
                        val schedule = db.sakinahDao().getScheduleByIdOnce(scheduleId) ?: return@launch
                        if (schedule.isPaused) return@launch
                        val endEpoch = intent.getLongExtra(SakinahScheduleAlarmManager.EXTRA_END_EPOCH_MS, 0L)
                            .takeIf { it > now }
                            ?: (now + SakinahScheduleAlarmManager.durationMinutes(
                                schedule.startMinutesOfDay, schedule.endMinutesOfDay
                            ) * 60_000L)

                        val appLists = db.sakinahDao().observeAppLists().first()
                        val blockedWebsites = db.sakinahDao().getEnabledBlockedWebsitesOnce()
                        val session = SakinahActiveSessionEntity(
                            title = schedule.title.ifBlank { settings.sakinahLockName },
                            sourceType = "SCHEDULED",
                            mode = schedule.mode,
                            restrictionScope = schedule.restrictionScope,
                            startEpochMillis = now,
                            endEpochMillis = endEpoch,
                            scheduledDurationMs = (endEpoch - now).coerceAtLeast(60_000L),
                            linkedEventId = schedule.id,
                            blockedPackagesCsv = appLists.filter { it.listScope == "GENERAL_BLOCKED" && !it.isAllowed }.joinToString(",") { it.packageName },
                            allowedPackagesCsv = appLists.filter { it.listScope == "GENERAL_ALLOWED" }.joinToString(",") { it.packageName },
                            blockedDomainsCsv = if (schedule.enableWebsiteBlocking) blockedWebsites.joinToString(",") { it.normalizedDomain } else "",
                            enableAppBlocking = schedule.enableAppBlocking || schedule.restrictionScope == SakinahUsageMonitor.SCOPE_FULL_PHONE,
                            enableWebsiteBlocking = schedule.enableWebsiteBlocking,
                            customMessage = schedule.customMessage.ifBlank { settings.sakinahBlockPhrase }
                        )
                        // Automatic execution: NO confirmation prompt!
                        SakinahSessionAuthority.startSession(context, session, nowWallMs = now)
                        SakinahScheduleAlarmManager.scheduleSessionEndAlarm(context, schedule.id, endEpoch)

                        if (schedule.repeatEnabled) {
                            SakinahScheduleAlarmManager.scheduleOne(context, schedule, settings.timeZoneId, now + 1_000L)
                        } else {
                            db.sakinahDao().upsertSchedule(schedule.copy(isPaused = true))
                        }

                        // Bring up mandatory lock screen cleanly if full-phone lock
                        if (schedule.restrictionScope == SakinahUsageMonitor.SCOPE_FULL_PHONE) {
                            val decision = SakinahBlockDecision(
                                shouldBlock = true,
                                title = session.title,
                                message = session.customMessage,
                                strict = session.mode == "STRICT",
                                fullPhone = true,
                                reasonType = "SCHEDULED",
                                endEpochMillis = endEpoch,
                                sessionId = SakinahSessionAuthority.state.value.primarySession?.id ?: 0L
                            )
                            runCatching { context.startActivity(SakinahBlockActivity.createIntent(context, decision)) }
                        }
                    }
                }
            } catch (e: Exception) {
                Log.e("SakinahScheduleReceiver", "Failed handling action=$action scheduleId=$scheduleId", e)
            } finally {
                pending.finish()
            }
        }
    }

    private fun postAdvanceNotification(context: Context, scheduleId: Long, title: String, minutesBefore: Int) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        ReminderScheduler(context).ensureNotificationChannels()
        val notifId = 7900 + (scheduleId.toInt() and 0xFFF)
        val openPi = PendingIntent.getActivity(
            context,
            notifId,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(PrayerCountdownNotifier.EXTRA_OPEN_ROUTE, "sakinah")
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val largeIcon = NotificationIconHelper.roundedLargeIcon(context)
        val notif = NotificationCompat.Builder(context, NotificationChannels.SAKINAH)
            .setSmallIcon(R.drawable.ic_notif_sakinah)
            .apply { if (largeIcon != null) setLargeIcon(largeIcon) }
            .setContentTitle("تذكير قبل بدء القفل المجدول")
            .setContentText("سيبدأ «${title.ifBlank { "جلسة سكينة" }}» تلقائياً خلال ${FormatUtils.ltr("$minutesBefore")} دقيقة.")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(openPi)
            .build()
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(notifId, notif)
    }
}
