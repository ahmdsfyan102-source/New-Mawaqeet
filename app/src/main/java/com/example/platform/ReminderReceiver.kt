package com.example.platform

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.util.Log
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
        val shakeOnlyMode = intent.getStringExtra("shake_only_mode") ?: ShakePolicy.MODE_INHERIT
        val prayerShakeOnlyMode = intent.getStringExtra("prayer_shake_only_mode") ?: ShakePolicy.MODE_INHERIT
        val autoVibrate = intent.getBooleanExtra("auto_vibrate", true)
        val snoozeAllowed = intent.getBooleanExtra("snooze_allowed", true)
        val soundKey = intent.getStringExtra("sound_key") ?: "SOFT_BELL"
        val soundUri = intent.getStringExtra("sound_uri")
        val volume = intent.getFloatExtra("volume", 0.85f)
        val entityId = intent.getLongExtra("entity_id", 0L)
        val occurrenceDateIso = intent.getStringExtra("occurrence_date_iso")

        // Keep the delivered notification out of orphan pruning even on a cold start.
        (context.applicationContext as? MawaqeetApp)?.container?.reminderScheduler?.markDelivered(reqCode)
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val app = context.applicationContext as? MawaqeetApp
                val settings = app?.container?.repository?.getSettingsOnce()
                val groups = app?.container?.database?.systemMetaDao()?.observeNotificationGroups()?.first().orEmpty()
                val groupKey = when (section) {
                    "PRAYER" -> "PRAYER"
                    "ADHKAR" -> "ADHKAR"
                    "ALARM" -> "ALARMS"
                    "MEDICATION" -> "MEDICATION"
                    "OCCASION" -> "OCCASIONS"
                    "FINANCIAL" -> "FINANCIAL"
                    "STUDY" -> "STUDY"
                    "TRAVEL" -> "TRAVEL"
                    "TASK" -> "TASKS"
                    "SAKINAH" -> "SAKINAH"
                    "NOTE" -> "NOTES"
                    else -> "APPOINTMENTS"
                }
                val group = groups.firstOrNull { it.groupKey == groupKey }
                if (DailyReminderPreferences.isDailyCode(reqCode)) {
                    if (!DailyReminderPreferences.isEnabled(context, reqCode)) return@launch
                    DailyReminderPreferences.reschedule(context, reqCode)
                }

                // 1. Validate that the underlying record still exists and is NOT deleted, disabled, or tombstoned.
                var entityValid = true
                if (app != null && settings != null && entityId > 0L) {
                    val db = app.container.database
                    entityValid = when (section) {
                        "APPOINTMENT" -> {
                            val allEvents = db.calendarDao().getAllEventsIncludingTombstonesOnce()
                            val event = allEvents.firstOrNull { it.id == entityId }
                            if (event == null || !event.reminderEnabled || event.isDeletedOccurrence) {
                                false
                            } else if (!event.isExceptionOverride && !occurrenceDateIso.isNullOrBlank()) {
                                val skipped = ReminderReconciler.collectSkippedDateIsos(event, allEvents)
                                occurrenceDateIso !in skipped
                            } else true
                        }
                        "FINANCIAL" -> {
                            val ob = db.lifeModulesDao().getObligationOnce(entityId)
                            ob != null && ob.isEnabled && !ob.isSettled
                        }
                        "MEDICATION" -> {
                            val med = db.lifeModulesDao().getMedicationOnce(entityId)
                            med != null && (med.pausedUntilEpochMillis ?: 0L) <= System.currentTimeMillis() &&
                                (!ReminderReconciler.isCustomMedicationCode(reqCode) || db.lifeModulesDao().getAllMedicationRemindersOnce().any {
                                    it.medicationId == entityId && it.isEnabled && ReminderReconciler.medicationReminderRequestCode(it.id) == reqCode
                                })
                        }
                        "OCCASION" -> db.lifeModulesDao().getOccasionsOnce().any { it.id == entityId }
                        "STUDY" -> {
                            val item = db.studyDao().getItemsOnce().firstOrNull { it.id == entityId }
                            item != null && item.status != "COMPLETED" && item.status != "CANCELLED"
                        }
                        "TASK" -> {
                            val task = db.calendarDao().observeTasks().first().firstOrNull { it.id == entityId }
                            task != null && task.reminderEnabled && !task.isCompleted && task.status != "CANCELLED" && task.trashDeletedAtMillis == null
                        }
                        "NOTE" -> {
                            val note = db.calendarDao().observeNotes().first().firstOrNull { it.id == entityId }
                            note != null && note.reminderEnabled && !note.isArchived && note.trashDeletedAtMillis == null
                        }
                        else -> true
                    }
                    if (!entityValid) {
                        app.container.reminderScheduler.cancelAlarmAndNotification(reqCode)
                    }
                }

                // 2. Refresh countdown/widgets for prayer alerts regardless of suppression.
                if (section == "PRAYER" && app != null && settings != null) {
                    val prayerConfigs = runCatching { app.container.repository.getAllPrayerConfigsOnce() }.getOrDefault(emptyList())
                    runCatching { PrayerCountdownNotifier.update(context, settings, prayerConfigs) }
                    runCatching { MawaqeetPrayerWidget.requestRefresh(context) }
                }

                // 3. ALWAYS reschedule next recurring occurrence BEFORE suppression checks so quiet hours
                //    or temporary notification disabling NEVER terminate a recurrence chain!
                if (app != null && settings != null && entityId > 0L && entityValid) {
                    rescheduleNextOccurrenceIfNeeded(app, settings, section, entityId, reqCode)
                }

                // Abort display cleanly if the entity/occurrence was deleted or invalidated.
                if (!entityValid) return@launch

                // 4. Honor user notification toggles & quiet hours for DISPLAY only.
                if (settings != null && shouldSuppressDisplay(settings, group, groupKey)) {
                    return@launch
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
                    putExtra("shake_only_mode", shakeOnlyMode)
                    putExtra("prayer_shake_only_mode", prayerShakeOnlyMode)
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

                val isStandardMode = alertMode.equals("STANDARD", ignoreCase = true) || alertMode.equals("NOTIFICATION", ignoreCase = true)
                val canLaunchDirect = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || Settings.canDrawOverlays(context)
                val willLaunchAlertActivity = section == "PRAYER" && !isStandardMode && alertMode == "FULLSCREEN" && canLaunchDirect

                val channelId = if (app != null) {
                    app.container.reminderScheduler.ensureNotificationChannels()
                    app.container.reminderScheduler.ensureSoundChannel(
                        section = section,
                        soundKey = soundKey,
                        soundUri = soundUri,
                        silentForActivity = willLaunchAlertActivity
                    )
                } else {
                    NotificationChannels.baseChannelForSection(section)
                }

                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                // Respect explicit disabling of the feature’s base notification channel.
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                    nm.getNotificationChannel(NotificationChannels.baseChannelForSection(section))?.importance == NotificationManager.IMPORTANCE_NONE) return@launch
                val builder = NotificationCompat.Builder(context, channelId)
                    .setSmallIcon(R.mipmap.ic_launcher)
                    .setContentTitle(displayTitle)
                    .setContentText(displaySubtitle)
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setCategory(if (section == "PRAYER" || section == "MEDICATION" || section == "ALARM") NotificationCompat.CATEGORY_ALARM else NotificationCompat.CATEGORY_REMINDER)
                    .setAutoCancel(true)
                    .setContentIntent(if (isStandardMode) PendingIntent.getActivity(context, reqCode,
                        Intent(context, com.example.MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE) else fullScreenPi)

                if (!isStandardMode && alertMode == "FULLSCREEN") {
                    builder.setFullScreenIntent(fullScreenPi, true)
                }
                if (settings?.hideSensitiveNotifContent == true) {
                    builder.setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                }

                runCatching { nm.notify(reqCode, builder.build()) }
                    .onFailure { Log.w("ReminderReceiver", "Unable to post reminder section=$section", it) }

                if (willLaunchAlertActivity) {
                    runCatching { context.startActivity(alertIntent) }
                }
            } catch (error: Exception) {
                Log.e("ReminderReceiver", "Reminder processing failed section=$section", error)
            } finally {
                pendingResult.finish()
            }
        }
    }

    private suspend fun rescheduleNextOccurrenceIfNeeded(
        app: MawaqeetApp,
        settings: com.example.data.local.AppSettingsEntity,
        section: String,
        entityId: Long,
        reqCode: Int
    ) {
        val scheduler = app.container.reminderScheduler
        val db = app.container.database
        val nextNow = System.currentTimeMillis()
        runCatching {
            when (section) {
                "APPOINTMENT" -> {
                    val allEvents = db.calendarDao().getAllEventsIncludingTombstonesOnce()
                    allEvents.firstOrNull { it.id == entityId }?.let {
                        ReminderReconciler.scheduleEvent(scheduler, it, settings.timeZoneId, nextNow, allEvents)
                    }
                }
                "OCCASION" -> db.lifeModulesDao().getOccasionsOnce().firstOrNull { it.id == entityId }?.let {
                    ReminderReconciler.scheduleOccasion(scheduler, it, settings.timeZoneId, nextNow)
                }
                "FINANCIAL" -> db.lifeModulesDao().getObligationOnce(entityId)?.let {
                    ReminderReconciler.scheduleFinancial(scheduler, it, settings.timeZoneId, nextNow)
                }
                "MEDICATION" -> db.lifeModulesDao().getMedicationOnce(entityId)?.let { med ->
                    val custom = db.lifeModulesDao().getAllMedicationRemindersOnce().filter { it.medicationId == entityId }
                    if (ReminderReconciler.isCustomMedicationCode(reqCode)) {
                        custom.firstOrNull { ReminderReconciler.medicationReminderRequestCode(it.id) == reqCode }?.let {
                            ReminderReconciler.scheduleMedicationReminder(scheduler, it, med, settings.timeZoneId, nextNow)
                        }
                    } else if (custom.isEmpty()) {
                        ReminderReconciler.scheduleMedication(scheduler, med, settings.timeZoneId, nextNow)
                    } else Unit
                }
                "TRAVEL" -> if (ReminderReconciler.isTravelEventCode(reqCode)) {
                    val events = db.calendarDao().getAllEventsIncludingTombstonesOnce()
                    events.firstOrNull { it.id == entityId }?.let {
                        ReminderReconciler.scheduleEvent(scheduler, it, settings.timeZoneId, nextNow, events)
                    }
                } else Unit
                "STUDY" -> db.studyDao().getItemsOnce().firstOrNull { it.id == entityId }?.let {
                    ReminderReconciler.scheduleStudyItem(scheduler, it, settings.timeZoneId, nextNow)
                }
                "TASK" -> db.calendarDao().observeTasks().first().firstOrNull { it.id == entityId }?.let {
                    ReminderReconciler.scheduleTask(scheduler, it, settings.timeZoneId, nextNow)
                }
                else -> Unit
            }
        }
    }

    companion object {
        fun shouldSuppressDisplay(
            settings: com.example.data.local.AppSettingsEntity,
            group: com.example.data.local.NotificationGroupEntity?,
            groupKey: String,
            nowInstant: Instant = Instant.now()
        ): Boolean {
            if (!settings.globalNotifsEnabled) return true
            if (group != null && !group.inheritGlobal && !group.enabledOverride) return true
            if (settings.quietHoursEnabled) {
                val exempt = settings.quietHoursExemptCsv.split(',').map { it.trim() }.toSet()
                if (groupKey !in exempt && isInQuietHours(settings.quietHoursStart, settings.quietHoursEnd, settings.timeZoneId, nowInstant)) {
                    return true
                }
            }
            return false
        }

        fun isInQuietHours(
            startStr: String,
            endStr: String,
            timeZoneId: String,
            nowInstant: Instant = Instant.now()
        ): Boolean {
            val start = parseMinutes(startStr) ?: return false
            val end = parseMinutes(endStr) ?: return false
            val zone = runCatching { ZoneId.of(timeZoneId) }.getOrDefault(ZoneId.systemDefault())
            val now = nowInstant.atZone(zone)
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
}
