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
        val shakeOnlyMode = intent.getStringExtra("shake_only_mode") ?: ShakePolicy.MODE_INHERIT
        val prayerShakeOnlyMode = intent.getStringExtra("prayer_shake_only_mode") ?: ShakePolicy.MODE_INHERIT
        val autoVibrate = intent.getBooleanExtra("auto_vibrate", true)
        val snoozeAllowed = intent.getBooleanExtra("snooze_allowed", true)
        val soundKey = intent.getStringExtra("sound_key") ?: "SOFT_BELL"
        val soundUri = intent.getStringExtra("sound_uri")
        val volume = intent.getFloatExtra("volume", 0.85f)
        val entityId = intent.getLongExtra("entity_id", 0L)
        val entitySubtype = intent.getStringExtra("entity_subtype")?.takeIf { it.isNotBlank() }
            ?: ReminderReconciler.inferSubtypeFromRequestCode(reqCode)
        val occurrenceDateIso = intent.getStringExtra("occurrence_date_iso")
        val hasRepeatDur = intent.hasExtra("repeat_duration_minutes")
        val repeatDurationMinutes = intent.getIntExtra("repeat_duration_minutes", -1)
        val hasRepeatCount = intent.hasExtra("repeat_count")
        val repeatCount = intent.getIntExtra("repeat_count", -1)
        val hasSnoozeMin = intent.hasExtra("snooze_minutes")
        val snoozeMinutes = intent.getIntExtra("snooze_minutes", -1)
        val hasSnoozeMax = intent.hasExtra("snooze_max_count")
        val snoozeMaxCount = intent.getIntExtra("snooze_max_count", -1)
        val snoozeAttempt = intent.getIntExtra("snooze_attempt", 0)

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val app = context.applicationContext as? MawaqeetApp
                val settings = app?.container?.repository?.getSettingsOnce()
                val groups = app?.container?.database?.systemMetaDao()?.observeNotificationGroups()?.first().orEmpty()
                val quietPeriods = runCatching {
                    app?.container?.database?.quietHoursDao()?.getAllOnce()
                }.getOrNull().orEmpty()
                val groupKey = when (section) {
                    "PRAYER" -> "PRAYER"
                    "ADHKAR" -> "ADHKAR"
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

                // 1. Validate that the underlying record still exists and is NOT deleted, disabled, or tombstoned.
                var entityValid = true
                if (app != null && settings != null && entityId > 0L) {
                    val db = app.container.database
                    val nowMs = System.currentTimeMillis()
                    entityValid = when (section) {
                        "ADHKAR" -> when (entitySubtype) {
                            ReminderReconciler.SUBTYPE_ADHKAR_MORNING -> settings.morningAdhkarReminderEnabled
                            ReminderReconciler.SUBTYPE_ADHKAR_EVENING -> settings.eveningAdhkarReminderEnabled
                            else -> true
                        }
                        "APPOINTMENT" -> validateEvent(db, entityId, occurrenceDateIso)
                        "FINANCIAL" -> {
                            val ob = db.lifeModulesDao().getObligationOnce(entityId)
                            ob != null && !ob.isSettled && ob.isEnabled
                        }
                        "MEDICATION" -> {
                            val med = db.lifeModulesDao().getMedicationOnce(entityId)
                            if (med == null || (med.pausedUntilEpochMillis != null && med.pausedUntilEpochMillis > nowMs)) {
                                false
                            } else if (entitySubtype == ReminderReconciler.SUBTYPE_MED_REMINDER) {
                                val remId = ReminderReconciler.medicationReminderIdFromRequestCode(reqCode)
                                if (remId != null) {
                                    val rem = db.lifeModulesDao().getAllMedicationRemindersOnce().firstOrNull { it.id == remId }
                                    rem != null && rem.isEnabled
                                } else true
                            } else true
                        }
                        "OCCASION" -> db.lifeModulesDao().getOccasionsOnce().any { it.id == entityId }
                        "STUDY" -> {
                            val item = db.studyDao().getItemsOnce().firstOrNull { it.id == entityId }
                            item != null && item.status != "COMPLETED" && item.status != "CANCELLED"
                        }
                        "TASK" -> {
                            val task = db.calendarDao().observeTasks().first().firstOrNull { it.id == entityId }
                            task != null && task.reminderEnabled && !task.isCompleted && task.trashDeletedAtMillis == null
                        }
                        "NOTE" -> {
                            val note = db.calendarDao().observeNotes().first().firstOrNull { it.id == entityId }
                            note != null && note.reminderEnabled && !note.isArchived && note.trashDeletedAtMillis == null
                        }
                        "TRAVEL" -> {
                            val tripsById = db.travelDao().observeTrips().first().associateBy { it.id }
                            when (entitySubtype) {
                                ReminderReconciler.SUBTYPE_EVENT -> validateEvent(db, entityId, occurrenceDateIso)
                                ReminderReconciler.SUBTYPE_TRIP_PREP -> {
                                    val prep = db.travelDao().observeAllPrepTasks().first().firstOrNull { it.id == entityId }
                                    val trip = prep?.let { tripsById[it.tripId] }
                                    prep != null && prep.reminderEnabled && !prep.isCompleted &&
                                        trip != null && !trip.isArchived && trip.trashDeletedAtMillis == null
                                }
                                ReminderReconciler.SUBTYPE_TRIP_REMINDER -> {
                                    val rem = db.travelDao().observeAllReminders().first().firstOrNull { it.id == entityId }
                                    val trip = rem?.let { tripsById[it.tripId] }
                                    rem != null && rem.isEnabled &&
                                        trip != null && !trip.isArchived && trip.trashDeletedAtMillis == null
                                }
                                else -> true
                            }
                        }
                        else -> true
                    }
                    if (!entityValid) {
                        android.util.Log.i(TAG, "Skipping invalidated alarm req=$reqCode section=$section entity=$entityId")
                        app.container.reminderScheduler.cancelAlarmAndNotification(reqCode)
                    }
                }

                // 2. Refresh countdown/widgets for prayer alerts regardless of suppression.
                if (section == "PRAYER" && app != null && settings != null) {
                    val prayerConfigs = runCatching { app.container.repository.getAllPrayerConfigsOnce() }.getOrDefault(emptyList())
                    runCatching { PrayerCountdownNotifier.update(context, settings, prayerConfigs) }
                        .onFailure { android.util.Log.e(TAG, "Failed updating prayer countdown", it) }
                    runCatching { MawaqeetPrayerWidget.requestRefresh(context) }
                        .onFailure { android.util.Log.e(TAG, "Failed refreshing prayer widgets", it) }
                }

                // 3. ALWAYS reschedule next recurring occurrence BEFORE suppression checks so quiet hours
                //    or temporary notification disabling NEVER terminate a recurrence chain!
                if (app != null && settings != null && entityId > 0L) {
                    rescheduleNextOccurrenceIfNeeded(app, settings, section, entityId, entitySubtype, reqCode)
                }

                // Abort display cleanly if the entity/occurrence was deleted or invalidated.
                if (!entityValid) return@launch

                // 4. Honor user notification toggles & quiet hours for DISPLAY only.
                if (settings != null && shouldSuppressDisplay(settings, group, groupKey, quietPeriods = quietPeriods)) {
                    android.util.Log.i(TAG, "Suppressed display req=$reqCode section=$section group=$groupKey")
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
                    if (hasRepeatDur) putExtra("repeat_duration_minutes", repeatDurationMinutes)
                    if (hasRepeatCount) putExtra("repeat_count", repeatCount)
                    if (hasSnoozeMin) putExtra("snooze_minutes", snoozeMinutes)
                    if (hasSnoozeMax) putExtra("snooze_max_count", snoozeMaxCount)
                    if (snoozeAttempt > 0) putExtra("snooze_attempt", snoozeAttempt)
                }

                val fullScreenPi = PendingIntent.getActivity(
                    context,
                    reqCode,
                    alertIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )

                val isStandardMode = alertMode.equals("STANDARD", ignoreCase = true)
                val isFullscreenMode = alertMode.equals("FULLSCREEN", ignoreCase = true)
                val isPopupMode = alertMode.equals("POPUP", ignoreCase = true)
                val isAppointmentAlarm = section.equals("APPOINTMENT", ignoreCase = true)
                val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                val fullScreenIntentGranted = Build.VERSION.SDK_INT < 34 ||
                    runCatching { notificationManager.canUseFullScreenIntent() }.getOrDefault(false)
                val shouldAttachFullScreenIntent = (isFullscreenMode || isPopupMode) && fullScreenIntentGranted
                val canLaunchDirect = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || Settings.canDrawOverlays(context)
                val shouldLaunchActivity = !isAppointmentAlarm && !isStandardMode &&
                    (isFullscreenMode || isPopupMode) && canLaunchDirect
                val appointmentServiceStarted = if (isAppointmentAlarm) {
                    ActiveAlarmService.startAlarm(context, alertIntent)
                } else false
                val serviceOwnsAudio = appointmentServiceStarted || shouldLaunchActivity

                val channelId = if (app != null) {
                    app.container.reminderScheduler.ensureNotificationChannels()
                    app.container.reminderScheduler.ensureSoundChannel(
                        section = section,
                        soundKey = soundKey,
                        soundUri = soundUri,
                        silentForActivity = serviceOwnsAudio
                    )
                } else {
                    NotificationChannels.baseChannelForSection(section)
                }

                if (app != null) {
                    val diag = app.container.reminderScheduler.diagnoseChannel(channelId)
                    if (diag.isBlocked) {
                        android.util.Log.w(
                            TAG,
                            "Channel diagnostic WARNING req=$reqCode section=$section channel=$channelId appEnabled=${diag.appNotificationsEnabled} importance=${diag.importance}"
                        )
                    } else if (!shouldLaunchActivity && soundKey != BuiltInSounds.KEY_SILENT && !diag.hasSound) {
                        android.util.Log.w(
                            TAG,
                            "Channel diagnostic WARNING req=$reqCode section=$section channel=$channelId hasSound=false (expected audible)"
                        )
                    }
                }

                val nm = notificationManager
                val largeIcon = NotificationIconHelper.roundedLargeIcon(context)
                val smallIcon = smallIconForSection(section)

                fun buildNotification(targetChannelId: String) = NotificationCompat.Builder(context, targetChannelId)
                    .setSmallIcon(smallIcon)
                    .apply { if (largeIcon != null) setLargeIcon(largeIcon) }
                    .setContentTitle(displayTitle)
                    .setContentText(displaySubtitle)
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setCategory(
                        if (section == "PRAYER" || section == "MEDICATION" || isAppointmentAlarm) {
                            NotificationCompat.CATEGORY_ALARM
                        } else {
                            NotificationCompat.CATEGORY_REMINDER
                        }
                    )
                    .setAutoCancel(true)
                    .setContentIntent(fullScreenPi)
                    .apply {
                        if (shouldAttachFullScreenIntent) {
                            setFullScreenIntent(fullScreenPi, true)
                        }
                        if (settings?.hideSensitiveNotifContent == true) {
                            setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                        }
                    }
                    .build()

                var posted = false
                try {
                    nm.notify(reqCode, buildNotification(channelId))
                    posted = true
                    android.util.Log.i(TAG, "Posted notification req=$reqCode section=$section mode=$alertMode channel=$channelId activityLaunch=$shouldLaunchActivity")
                } catch (se: SecurityException) {
                    android.util.Log.w(TAG, "POST_NOTIFICATIONS permission denied for req=$reqCode section=$section", se)
                } catch (e: Exception) {
                    android.util.Log.e(TAG, "Failed posting notification req=$reqCode section=$section channel=$channelId", e)
                }

                if (shouldLaunchActivity) {
                    val serviceStarted = ActiveAlarmService.startAlarm(context, alertIntent)
                    val launched = try {
                        context.startActivity(alertIntent)
                        true
                    } catch (e: Exception) {
                        android.util.Log.e(TAG, "AlertActivity direct launch failed for req=$reqCode; ActiveAlarmService remains active", e)
                        false
                    }
                    if ((!launched || !serviceStarted) && app != null) {
                        val audibleChannel = app.container.reminderScheduler.ensureSoundChannel(
                            section = section,
                            soundKey = soundKey,
                            soundUri = soundUri,
                            silentForActivity = false
                        )
                        try {
                            nm.notify(reqCode, buildNotification(audibleChannel))
                            android.util.Log.i(TAG, "Posted audible fallback notification req=$reqCode channel=$audibleChannel")
                        } catch (se: SecurityException) {
                            android.util.Log.w(TAG, "POST_NOTIFICATIONS denied for audible fallback req=$reqCode", se)
                        } catch (e: Exception) {
                            android.util.Log.e(TAG, "Failed posting audible fallback notification req=$reqCode", e)
                        }
                    }
                } else if (isAppointmentAlarm && !appointmentServiceStarted) {
                    android.util.Log.e(TAG, "Appointment alarm service did not start req=$reqCode; audible notification channel remains enabled")
                } else if (!posted) {
                    android.util.Log.e(TAG, "Notification req=$reqCode section=$section was NOT delivered")
                }
            } catch (e: Exception) {
                android.util.Log.e(TAG, "Unhandled error in ReminderReceiver req=$reqCode section=$section", e)
            } finally {
                pendingResult.finish()
            }
        }
    }

    private suspend fun validateEvent(
        db: com.example.data.local.MawaqeetDatabase,
        entityId: Long,
        occurrenceDateIso: String?
    ): Boolean {
        val allEvents = db.calendarDao().getAllEventsIncludingTombstonesOnce()
        val event = allEvents.firstOrNull { it.id == entityId }
        return if (event == null || !event.reminderEnabled || event.isDeletedOccurrence) {
            false
        } else if (!event.isExceptionOverride && !occurrenceDateIso.isNullOrBlank()) {
            val skipped = ReminderReconciler.collectSkippedDateIsos(event, allEvents)
            occurrenceDateIso !in skipped
        } else true
    }

    private suspend fun rescheduleNextOccurrenceIfNeeded(
        app: MawaqeetApp,
        settings: com.example.data.local.AppSettingsEntity,
        section: String,
        entityId: Long,
        entitySubtype: String,
        reqCode: Int
    ) {
        val scheduler = app.container.reminderScheduler
        val db = app.container.database
        val nextNow = System.currentTimeMillis() + 2_000L
        try {
            when (section) {
                "ADHKAR" -> when (entitySubtype) {
                    ReminderReconciler.SUBTYPE_ADHKAR_MORNING ->
                        ReminderReconciler.scheduleMorningAdhkar(scheduler, settings, nextNow)
                    ReminderReconciler.SUBTYPE_ADHKAR_EVENING ->
                        ReminderReconciler.scheduleEveningAdhkar(scheduler, settings, nextNow)
                }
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
                "MEDICATION" -> {
                    val med = db.lifeModulesDao().getMedicationOnce(entityId) ?: return
                    val customReminders = db.lifeModulesDao().getAllMedicationRemindersOnce()
                        .filter { it.medicationId == entityId }
                    if (entitySubtype == ReminderReconciler.SUBTYPE_MED_REMINDER) {
                        val remId = ReminderReconciler.medicationReminderIdFromRequestCode(reqCode)
                        val matching = customReminders.firstOrNull { it.id == remId }
                        if (matching != null) {
                            ReminderReconciler.scheduleMedicationReminder(scheduler, matching, med, settings.timeZoneId, nextNow)
                        }
                    } else if (customReminders.isEmpty()) {
                        ReminderReconciler.scheduleMedication(scheduler, med, settings.timeZoneId, nextNow)
                    }
                }
                "STUDY" -> db.studyDao().getItemsOnce().firstOrNull { it.id == entityId }?.let {
                    ReminderReconciler.scheduleStudyItem(scheduler, it, settings.timeZoneId, nextNow)
                }
                "TASK" -> db.calendarDao().observeTasks().first().firstOrNull { it.id == entityId }?.let {
                    ReminderReconciler.scheduleTask(scheduler, it, settings.timeZoneId, nextNow)
                }
                "NOTE" -> db.calendarDao().observeNotes().first().firstOrNull { it.id == entityId }?.let {
                    ReminderReconciler.scheduleNote(scheduler, it, nextNow)
                }
                "TRAVEL" -> {
                    when (entitySubtype) {
                        ReminderReconciler.SUBTYPE_EVENT -> {
                            val allEvents = db.calendarDao().getAllEventsIncludingTombstonesOnce()
                            allEvents.firstOrNull { it.id == entityId }?.let {
                                ReminderReconciler.scheduleEvent(scheduler, it, settings.timeZoneId, nextNow, allEvents)
                            }
                        }
                        ReminderReconciler.SUBTYPE_TRIP_REMINDER -> {
                            val tripsById = db.travelDao().observeTrips().first().associateBy { it.id }
                            db.travelDao().observeAllReminders().first().firstOrNull { it.id == entityId }?.let { r ->
                                tripsById[r.tripId]?.let { t -> ReminderReconciler.scheduleTripReminder(scheduler, r, t, nextNow) }
                            }
                        }
                    }
                }
            }
        } catch (e: Exception) {
            android.util.Log.e(TAG, "Failed rescheduling next occurrence req=$reqCode section=$section entity=$entityId", e)
        }
    }

    companion object {
        private const val TAG = "ReminderReceiver"

        fun smallIconForSection(section: String): Int = when (section) {
            "PRAYER" -> R.drawable.ic_notif_prayer_mark
            "ADHKAR" -> R.drawable.ic_notif_adhkar
            "SAKINAH" -> R.drawable.ic_notif_sakinah
            "APPOINTMENT", "OCCASION", "STUDY", "TRAVEL", "TASK", "NOTE" -> R.drawable.ic_notif_calendar
            else -> R.drawable.ic_notif_prayer_mark
        }

        fun shouldSuppressDisplay(
            settings: com.example.data.local.AppSettingsEntity,
            group: com.example.data.local.NotificationGroupEntity?,
            groupKey: String,
            nowInstant: Instant = Instant.now(),
            quietPeriods: List<com.example.data.local.QuietHoursPeriodEntity> = emptyList()
        ): Boolean {
            if (!settings.globalNotifsEnabled) return true
            if (group != null && !group.inheritGlobal && !group.enabledOverride) return true
            if (settings.quietHoursEnabled) {
                val exempt = settings.quietHoursExemptCsv.split(',').map { it.trim() }.toSet()
                if (groupKey !in exempt) {
                    val inQuiet = if (quietPeriods.isNotEmpty()) {
                        QuietHoursEvaluator.isInQuietHours(quietPeriods, settings.timeZoneId, nowInstant)
                    } else {
                        isInQuietHours(settings.quietHoursStart, settings.quietHoursEnd, settings.timeZoneId, nowInstant)
                    }
                    if (inQuiet) return true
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
