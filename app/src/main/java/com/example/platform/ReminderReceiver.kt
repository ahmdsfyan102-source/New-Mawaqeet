package com.example.platform

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import com.example.MawaqeetApp
import com.example.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val reqCode = intent.getIntExtra("req_code", 100)
        val section = intent.getStringExtra("section") ?: "APPOINTMENT"
        val title = intent.getStringExtra("title") ?: "تذكير من مواقيت"
        val subtitle = intent.getStringExtra("subtitle") ?: ""
        val alertMode = intent.getStringExtra("alert_mode") ?: "POPUP"
        val shakeEnabled = intent.getBooleanExtra("shake_enabled", false)
        val autoVibrate = intent.getBooleanExtra("auto_vibrate", true)
        val snoozeAllowed = intent.getBooleanExtra("snooze_allowed", true)
        val soundKey = intent.getStringExtra("sound_key") ?: "SOFT_BELL"
        val soundUri = intent.getStringExtra("sound_uri")
        val volume = intent.getFloatExtra("volume", 0.85f)
        val entityId = intent.getLongExtra("entity_id", 0L)

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val app = context.applicationContext as? MawaqeetApp
                val settings = app?.container?.repository?.getSettingsOnce()
                val groups = app?.container?.database?.systemMetaDao()?.observeNotificationGroups()?.first().orEmpty()
                val groupKey = when (section) {
                    "PRAYER" -> "PRAYER"
                    "MEDICATION" -> "MEDICATION"
                    "OCCASION" -> "OCCASIONS"
                    "FINANCIAL" -> "FINANCIAL"
                    "STUDY" -> "STUDY"
                    "TRAVEL" -> "TRAVEL"
                    "TASK" -> "TASKS"
                    "SAKINAH" -> "SAKINAH"
                    else -> "APPOINTMENTS"
                }
                val group = groups.firstOrNull { it.groupKey == groupKey }

                if (section == "PRAYER" && app != null && settings != null) {
                    val prayerConfigs = runCatching { app.container.repository.getAllPrayerConfigsOnce() }.getOrDefault(emptyList())
                    runCatching { PrayerCountdownNotifier.update(context, settings, prayerConfigs) }
                    runCatching { MawaqeetPrayerWidget.requestRefresh(context) }
                }

                if (settings != null) {
                    if (!settings.globalNotifsEnabled) return@launch
                    if (group != null && !group.inheritGlobal && !group.enabledOverride) return@launch
                    // Respect quiet hours unless section is exempt
                    if (settings.quietHoursEnabled) {
                        val exempt = settings.quietHoursExemptCsv.split(',').map { it.trim() }.toSet()
                        if (groupKey !in exempt && isInQuietHours(settings.quietHoursStart, settings.quietHoursEnd, settings.timeZoneId)) {
                            return@launch
                        }
                    }
                }

                val displayTitle = if (settings?.hideSensitiveNotifContent == true && groupKey != "PRAYER") {
                    "تذكير من مواقيت"
                } else title
                val displaySubtitle = if (settings?.hideSensitiveNotifContent == true && groupKey != "PRAYER") {
                    "افتح التطبيق للاطلاع على التفاصيل"
                } else subtitle

                val alertIntent = Intent(context, AlertActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    putExtra("req_code", reqCode)
                    putExtra("section", section)
                    putExtra("title", displayTitle)
                    putExtra("subtitle", displaySubtitle)
                    putExtra("alert_mode", alertMode)
                    putExtra("shake_enabled", shakeEnabled)
                    putExtra("auto_vibrate", autoVibrate)
                    putExtra("snooze_allowed", snoozeAllowed)
                    putExtra("sound_key", soundKey)
                    if (!soundUri.isNullOrBlank()) putExtra("sound_uri", soundUri)
                    putExtra("volume", volume)
                }

                val fullScreenPi = PendingIntent.getActivity(
                    context,
                    reqCode,
                    alertIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )

                val channelId = when (section) {
                    "PRAYER" -> NotificationChannels.PRAYER
                    "MEDICATION" -> NotificationChannels.MEDICATION
                    "OCCASION" -> NotificationChannels.OCCASIONS
                    "FINANCIAL" -> NotificationChannels.FINANCIAL
                    "STUDY" -> NotificationChannels.STUDY
                    "TRAVEL" -> NotificationChannels.TRAVEL
                    "TASK" -> NotificationChannels.TASKS
                    "SAKINAH" -> NotificationChannels.SAKINAH
                    else -> NotificationChannels.APPOINTMENTS
                }

                app?.container?.reminderScheduler?.ensureNotificationChannels()
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                val builder = NotificationCompat.Builder(context, channelId)
                    .setSmallIcon(R.mipmap.ic_launcher)
                    .setContentTitle(displayTitle)
                    .setContentText(displaySubtitle)
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setCategory(if (section == "PRAYER" || section == "MEDICATION") NotificationCompat.CATEGORY_ALARM else NotificationCompat.CATEGORY_REMINDER)
                    .setAutoCancel(true)
                    .setContentIntent(fullScreenPi)

                if (alertMode == "FULLSCREEN") {
                    builder.setFullScreenIntent(fullScreenPi, true)
                }
                if (settings?.hideSensitiveNotifContent == true) {
                    builder.setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                }

                runCatching { nm.notify(reqCode, builder.build()) }

                // Only start AlertActivity directly when overlay permission is granted;
                // on Android 10+ background activity launches are otherwise silently blocked.
                val canLaunchDirect = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || Settings.canDrawOverlays(context)
                if (alertMode == "FULLSCREEN" && canLaunchDirect) {
                    runCatching { context.startActivity(alertIntent) }
                }

                // Re-schedule next occurrence for recurring alerts without waiting for app launch
                if (app != null && settings != null && entityId > 0L) {
                    val scheduler = app.container.reminderScheduler
                    val db = app.container.database
                    val nextNow = System.currentTimeMillis() + 2_000L
                    runCatching {
                        when (section) {
                            "APPOINTMENT" -> db.calendarDao().getEventByIdOnce(entityId)?.let {
                                ReminderReconciler.scheduleEvent(scheduler, it, settings.timeZoneId, nextNow)
                            }
                            "OCCASION" -> db.lifeModulesDao().getOccasionsOnce().firstOrNull { it.id == entityId }?.let {
                                ReminderReconciler.scheduleOccasion(scheduler, it, settings.timeZoneId, nextNow)
                            }
                            "FINANCIAL" -> db.lifeModulesDao().getObligationOnce(entityId)?.let {
                                ReminderReconciler.scheduleFinancial(scheduler, it, settings.timeZoneId, nextNow)
                            }
                            "MEDICATION" -> db.lifeModulesDao().getMedicationOnce(entityId)?.let {
                                ReminderReconciler.scheduleMedication(scheduler, it, settings.timeZoneId, nextNow)
                            }
                            "STUDY" -> db.studyDao().getItemsOnce().firstOrNull { it.id == entityId }?.let {
                                ReminderReconciler.scheduleStudyItem(scheduler, it, settings.timeZoneId, nextNow)
                            }
                            "TASK" -> db.calendarDao().observeTasks().first().firstOrNull { it.id == entityId }?.let {
                                ReminderReconciler.scheduleTask(scheduler, it, settings.timeZoneId, nextNow)
                            }
                        }
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    private fun isInQuietHours(startStr: String, endStr: String, timeZoneId: String): Boolean {
        val start = parseMinutes(startStr) ?: return false
        val end = parseMinutes(endStr) ?: return false
        val zone = runCatching { ZoneId.of(timeZoneId) }.getOrDefault(ZoneId.systemDefault())
        val now = Instant.now().atZone(zone)
        val cur = now.hour * 60 + now.minute
        return if (start <= end) {
            cur in start until end
        } else {
            cur >= start || cur < end
        }
    }

    private fun parseMinutes(hhmm: String): Int? {
        val p = hhmm.trim().split(':')
        if (p.size < 2) return null
        val h = p[0].toIntOrNull() ?: return null
        val m = p[1].toIntOrNull() ?: return null
        return if (h in 0..23 && m in 0..59) h * 60 + m else null
    }
}
