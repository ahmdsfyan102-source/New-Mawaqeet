package com.example.platform

import android.content.Context
import com.example.MawaqeetApp
import com.example.data.local.*
import com.example.domain.recurrence.RecurrenceEngine
import com.example.domain.recurrence.RecurrenceRule
import com.example.domain.recurrence.RecurrenceType
import kotlinx.coroutines.flow.first
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Unified, deterministic local reminder scheduling & boot/time-change reconciliation engine
 * covering Prayer, Appointments/Blocks, Tasks, Occasions, Financial Obligations,
 * Medications, Trip reminders, and Study items — all using calendar-date recurrence math
 * and honoring each alert's independent soundKey/soundUri.
 */
object ReminderReconciler {
    private const val EVENT_REQ_BASE = 10_000_000
    private const val OCCASION_REQ_BASE = 20_000_000
    private const val MED_REQ_BASE = 30_000_000
    private const val TRIP_REQ_BASE = 40_000_000
    private const val STUDY_REQ_BASE = 50_000_000
    private const val FINANCIAL_REQ_BASE = 60_000_000
    private const val TASK_REQ_BASE = 70_000_000
    private const val NOTE_REQ_BASE = 80_000_000
    private const val MED_REM_REQ_BASE = 90_000_000
    private const val TRIP_PREP_REQ_BASE = 95_000_000
    private const val MAX_OCCASION_SLOTS = 8
    private const val MAX_FINANCIAL_SLOTS = 6
    private const val MAX_MED_SLOTS = 12

    fun eventRequestCode(eventId: Long): Int = EVENT_REQ_BASE + (eventId.toInt().and(0xFFFFF))
    fun occasionRequestCode(occasionId: Long, slot: Int): Int =
        OCCASION_REQ_BASE + ((occasionId.toInt().and(0x7FFFF)) * 10) + slot.coerceIn(0, MAX_OCCASION_SLOTS - 1)
    fun medicationRequestCode(medId: Long, slot: Int): Int =
        MED_REQ_BASE + ((medId.toInt().and(0x3FFFF)) * 20) + slot.coerceIn(0, MAX_MED_SLOTS - 1)
    fun tripReminderRequestCode(reminderId: Long): Int = TRIP_REQ_BASE + (reminderId.toInt().and(0xFFFFF))
    fun studyRequestCode(studyItemId: Long): Int = STUDY_REQ_BASE + (studyItemId.toInt().and(0xFFFFF))
    fun financialRequestCode(obligationId: Long, slot: Int): Int =
        FINANCIAL_REQ_BASE + ((obligationId.toInt().and(0x7FFFF)) * 10) + slot.coerceIn(0, MAX_FINANCIAL_SLOTS - 1)
    fun taskRequestCode(taskId: Long): Int = TASK_REQ_BASE + (taskId.toInt().and(0xFFFFF))
    fun noteRequestCode(noteId: Long): Int = NOTE_REQ_BASE + (noteId.toInt().and(0xFFFFF))
    fun medicationReminderRequestCode(reminderId: Long): Int = MED_REM_REQ_BASE + (reminderId.toInt().and(0xFFFFF))
    fun tripPrepTaskRequestCode(prepTaskId: Long): Int = TRIP_PREP_REQ_BASE + (prepTaskId.toInt().and(0xFFFFF))

    fun scheduleEvent(
        scheduler: ReminderScheduler,
        event: CalendarEventEntity,
        timeZoneId: String,
        nowMillis: Long = System.currentTimeMillis(),
        allEvents: List<CalendarEventEntity> = emptyList()
    ): Int? {
        val reqCode = eventRequestCode(event.id)
        scheduler.cancelAlarmAndNotification(reqCode)
        scheduler.cancelAlarmAndNotification(40000 + event.id.toInt())
        if (!event.reminderEnabled || event.isDeletedOccurrence) return null

        val next = computeNextEventOccurrence(event, allEvents, nowMillis, timeZoneId) ?: return null
        val (occDateIso, trigger) = next
        val scheduled = scheduler.scheduleSingleReminder(
            requestCode = reqCode,
            triggerMillis = trigger,
            section = if (event.sourceType == "TRIP") "TRAVEL" else "APPOINTMENT",
            title = event.title,
            subtitle = event.location.ifBlank { if (event.isTimeBlock) "كتلة زمنية" else "موعد مسجل" },
            alertMode = event.alertMode,
            shakeEnabled = event.shakeToDismiss,
            shakeOnlyMode = event.shakeOnlyMode,
            autoVibrate = event.autoVibrate,
            snoozeAllowed = true,
            soundKey = event.alertSoundKey,
            soundUri = event.alertSoundUri,
            entityId = event.id,
            occurrenceDateIso = occDateIso
        )
        return if (scheduled) reqCode else null
    }

    fun cancelEvent(scheduler: ReminderScheduler, eventId: Long) {
        scheduler.cancelAlarmAndNotification(eventRequestCode(eventId))
        scheduler.cancelAlarmAndNotification(40000 + eventId.toInt())
    }

    fun cancelEventIds(scheduler: ReminderScheduler, eventIds: Collection<Long>) {
        eventIds.distinct().forEach { id -> cancelEvent(scheduler, id) }
    }

    fun scheduleOccasion(scheduler: ReminderScheduler, occasion: OccasionEntity, timeZoneId: String, nowMillis: Long = System.currentTimeMillis()): Set<Int> {
        cancelOccasion(scheduler, occasion.id)
        val activeCodes = mutableSetOf<Int>()
        val triggers = computeNextOccasionTriggers(occasion, nowMillis, timeZoneId)
        triggers.take(MAX_OCCASION_SLOTS).forEachIndexed { slot, (offsetMinutes, triggerMs) ->
            val label = when {
                offsetMinutes <= 0 -> "اليوم موعد المناسبة"
                offsetMinutes >= 1440 -> "متبقٍ ${offsetMinutes / 1440} يوم"
                offsetMinutes >= 60 -> "متبقٍ ${offsetMinutes / 60} ساعة"
                else -> "متبقٍ $offsetMinutes دقيقة"
            }
            val code = occasionRequestCode(occasion.id, slot)
            if (scheduler.scheduleSingleReminder(
                    requestCode = code,
                    triggerMillis = triggerMs,
                    section = "OCCASION",
                    title = occasion.name,
                    subtitle = label,
                    alertMode = occasion.alertMode,
                    soundKey = occasion.alertSoundKey,
                    soundUri = occasion.alertSoundUri,
                    snoozeAllowed = true,
                    entityId = occasion.id
                )
            ) {
                activeCodes += code
            }
        }
        return activeCodes
    }

    fun cancelOccasion(scheduler: ReminderScheduler, occasionId: Long) {
        for (slot in 0 until MAX_OCCASION_SLOTS) {
            scheduler.cancelAlarmAndNotification(occasionRequestCode(occasionId, slot))
        }
    }

    fun scheduleFinancial(scheduler: ReminderScheduler, ob: FinancialObligationEntity, timeZoneId: String, nowMillis: Long = System.currentTimeMillis()): Set<Int> {
        cancelFinancial(scheduler, ob.id)
        if (ob.isSettled || !ob.isEnabled) return emptySet()
        val activeCodes = mutableSetOf<Int>()
        val triggers = computeNextFinancialTriggers(ob, nowMillis, timeZoneId)
        triggers.take(MAX_FINANCIAL_SLOTS).forEachIndexed { slot, (offsetMinutes, triggerMs) ->
            val label = when {
                offsetMinutes <= 0 -> "حان موعد استحقاق الالتزام المالي"
                offsetMinutes >= 1440 -> "متبقٍ ${offsetMinutes / 1440} يوم على الاستحقاق"
                offsetMinutes >= 60 -> "متبقٍ ${offsetMinutes / 60} ساعة على الاستحقاق"
                else -> "متبقٍ $offsetMinutes دقيقة على الاستحقاق"
            }
            val code = financialRequestCode(ob.id, slot)
            if (scheduler.scheduleSingleReminder(
                    requestCode = code,
                    triggerMillis = triggerMs,
                    section = "FINANCIAL",
                    title = ob.title,
                    subtitle = label,
                    alertMode = ob.alertMode,
                    soundKey = ob.alertSoundKey,
                    soundUri = ob.alertSoundUri,
                    snoozeAllowed = true,
                    entityId = ob.id
                )
            ) {
                activeCodes += code
            }
        }
        return activeCodes
    }

    fun cancelFinancial(scheduler: ReminderScheduler, obligationId: Long) {
        for (slot in 0 until MAX_FINANCIAL_SLOTS) {
            scheduler.cancelAlarmAndNotification(financialRequestCode(obligationId, slot))
        }
    }

    fun scheduleTask(scheduler: ReminderScheduler, task: TaskEntity, timeZoneId: String, nowMillis: Long = System.currentTimeMillis()): Int? {
        val reqCode = taskRequestCode(task.id)
        scheduler.cancelAlarmAndNotification(reqCode)
        if (!task.reminderEnabled || task.isCompleted || task.trashDeletedAtMillis != null) return null
        val trigger = computeNextTaskTrigger(task, nowMillis, timeZoneId) ?: return null
        val ok = scheduler.scheduleSingleReminder(
            requestCode = reqCode,
            triggerMillis = trigger,
            section = "TASK",
            title = task.title,
            subtitle = task.notes.ifBlank { "موعد المهمة" },
            alertMode = "POPUP",
            soundKey = task.alertSoundKey,
            soundUri = task.alertSoundUri,
            snoozeAllowed = true,
            entityId = task.id
        )
        return if (ok) reqCode else null
    }

    fun cancelTask(scheduler: ReminderScheduler, taskId: Long) {
        scheduler.cancelAlarmAndNotification(taskRequestCode(taskId))
    }

    fun scheduleMedication(scheduler: ReminderScheduler, med: MedicationEntity, timeZoneId: String, nowMillis: Long = System.currentTimeMillis()): Set<Int> {
        cancelMedication(scheduler, med.id)
        val activeCodes = mutableSetOf<Int>()
        val triggers = computeNextMedicationTriggers(med, nowMillis, timeZoneId)
        triggers.take(MAX_MED_SLOTS).forEachIndexed { slot, triggerMs ->
            val code = medicationRequestCode(med.id, slot)
            if (scheduler.scheduleSingleReminder(
                    requestCode = code,
                    triggerMillis = triggerMs,
                    section = "MEDICATION",
                    title = "موعد جرعة: ${med.name}",
                    subtitle = med.doseText.ifBlank { med.instructions.ifBlank { "التزم بتعليمات الطبيب" } },
                    alertMode = med.alertMode,
                    soundKey = med.alertSoundKey,
                    soundUri = med.alertSoundUri,
                    volume = med.alertVolume,
                    snoozeAllowed = true,
                    entityId = med.id
                )
            ) {
                activeCodes += code
            }
        }
        return activeCodes
    }

    fun cancelMedication(scheduler: ReminderScheduler, medId: Long) {
        for (slot in 0 until MAX_MED_SLOTS) {
            scheduler.cancelAlarmAndNotification(medicationRequestCode(medId, slot))
        }
    }

    fun scheduleMedicationReminder(
        scheduler: ReminderScheduler,
        reminder: MedicationReminderEntity,
        med: MedicationEntity,
        timeZoneId: String,
        nowMillis: Long = System.currentTimeMillis()
    ): Int? {
        val reqCode = medicationReminderRequestCode(reminder.id)
        scheduler.cancelAlarmAndNotification(reqCode)
        if (!reminder.isEnabled) return null
        if (med.pausedUntilEpochMillis != null && med.pausedUntilEpochMillis > nowMillis) return null
        val trigger = computeNextMedicationReminderTrigger(reminder, nowMillis, timeZoneId) ?: return null
        val ok = scheduler.scheduleSingleReminder(
            requestCode = reqCode,
            triggerMillis = trigger,
            section = "MEDICATION",
            title = reminder.label.ifBlank { "موعد جرعة: ${med.name}" },
            subtitle = med.instructions.ifBlank { med.doseText.ifBlank { "تذكير الدواء" } },
            alertMode = reminder.alertMode,
            soundKey = reminder.soundKey,
            soundUri = reminder.soundUri,
            volume = reminder.volume,
            snoozeAllowed = true,
            entityId = med.id
        )
        return if (ok) reqCode else null
    }

    fun cancelMedicationReminder(scheduler: ReminderScheduler, reminderId: Long) {
        scheduler.cancelAlarmAndNotification(medicationReminderRequestCode(reminderId))
    }

    fun scheduleNote(
        scheduler: ReminderScheduler,
        note: NoteEntity,
        nowMillis: Long = System.currentTimeMillis()
    ): Int? {
        val reqCode = noteRequestCode(note.id)
        scheduler.cancelAlarmAndNotification(reqCode)
        if (!note.reminderEnabled || note.isArchived || note.trashDeletedAtMillis != null) return null
        val trigger = note.reminderEpochMillis ?: return null
        if (trigger <= nowMillis) return null
        val title = if (note.isLocked && note.lockVisibilityMode != "SHOW_TITLE") "تذكير لملاحظة مقفلة" else note.title.ifBlank { "تذكير ملاحظة" }
        val ok = scheduler.scheduleSingleReminder(
            requestCode = reqCode,
            triggerMillis = trigger,
            section = "NOTE",
            title = title,
            subtitle = if (note.isLocked) "افتح الملاحظة لعرض التفاصيل" else "تذكير ملاحظة",
            alertMode = "POPUP",
            soundKey = note.reminderSoundKey,
            soundUri = note.reminderSoundUri,
            snoozeAllowed = true,
            entityId = note.id
        )
        return if (ok) reqCode else null
    }

    fun cancelNote(scheduler: ReminderScheduler, noteId: Long) {
        scheduler.cancelAlarmAndNotification(noteRequestCode(noteId))
    }

    fun scheduleTripReminder(scheduler: ReminderScheduler, reminder: TripReminderEntity, trip: TripEntity, nowMillis: Long = System.currentTimeMillis()): Int? {
        val reqCode = tripReminderRequestCode(reminder.id)
        scheduler.cancelAlarmAndNotification(reqCode)
        if (!reminder.isEnabled || trip.trashDeletedAtMillis != null || trip.isArchived) return null
        val trigger = reminder.triggerEpochMillis ?: (trip.startEpochMillis - reminder.minutesBefore.toLong() * 60_000L)
        if (trigger <= nowMillis) return null
        val ok = scheduler.scheduleSingleReminder(
            requestCode = reqCode,
            triggerMillis = trigger,
            section = "TRAVEL",
            title = "تذكير رحلة: ${trip.title}",
            subtitle = reminder.label.ifBlank { trip.destination.ifBlank { "استعد للرحلة" } },
            alertMode = reminder.alertMode,
            soundKey = reminder.alertSoundKey,
            soundUri = reminder.alertSoundUri,
            snoozeAllowed = true,
            entityId = reminder.id
        )
        return if (ok) reqCode else null
    }

    fun cancelTripReminder(scheduler: ReminderScheduler, reminderId: Long) {
        scheduler.cancelAlarmAndNotification(tripReminderRequestCode(reminderId))
    }

    fun scheduleTripPrepTaskReminder(
        scheduler: ReminderScheduler,
        prepTask: TripPrepTaskEntity,
        trip: TripEntity,
        nowMillis: Long = System.currentTimeMillis()
    ): Int? {
        val reqCode = tripPrepTaskRequestCode(prepTask.id)
        scheduler.cancelAlarmAndNotification(reqCode)
        if (!prepTask.reminderEnabled || prepTask.isCompleted || trip.trashDeletedAtMillis != null || trip.isArchived) return null
        val trigger = prepTask.dueEpochMillis ?: return null
        if (trigger <= nowMillis) return null
        val ok = scheduler.scheduleSingleReminder(
            requestCode = reqCode,
            triggerMillis = trigger,
            section = "TRAVEL",
            title = "تجهيز رحلة: ${prepTask.title}",
            subtitle = prepTask.description.ifBlank { trip.title },
            alertMode = "POPUP",
            soundKey = prepTask.alertSoundKey,
            soundUri = prepTask.alertSoundUri,
            snoozeAllowed = true,
            entityId = prepTask.id
        )
        return if (ok) reqCode else null
    }

    fun cancelTripPrepTaskReminder(scheduler: ReminderScheduler, prepTaskId: Long) {
        scheduler.cancelAlarmAndNotification(tripPrepTaskRequestCode(prepTaskId))
    }

    fun scheduleStudyItem(scheduler: ReminderScheduler, item: StudyItemEntity, timeZoneId: String = ZoneId.systemDefault().id, nowMillis: Long = System.currentTimeMillis()): Int? {
        val reqCode = studyRequestCode(item.id)
        scheduler.cancelAlarmAndNotification(reqCode)
        if (item.status == "COMPLETED" || item.status == "CANCELLED") return null
        val trigger = computeNextStudyTrigger(item, nowMillis, timeZoneId) ?: return null
        val prefix = when (item.itemType) {
            "EXAM" -> "اختبار"
            "ASSIGNMENT" -> "واجب"
            "PROJECT" -> "مشروع"
            "SESSION" -> "جلسة مذاكرة"
            else -> "درس"
        }
        val ok = scheduler.scheduleSingleReminder(
            requestCode = reqCode,
            triggerMillis = trigger,
            section = "STUDY",
            title = "$prefix: ${item.title}",
            subtitle = item.location.ifBlank { "متبقٍ 15 دقيقة" },
            alertMode = item.alertMode,
            soundKey = item.alertSoundKey,
            soundUri = item.alertSoundUri,
            snoozeAllowed = true,
            entityId = item.id
        )
        return if (ok) reqCode else null
    }

    fun cancelStudyItem(scheduler: ReminderScheduler, studyItemId: Long) {
        scheduler.cancelAlarmAndNotification(studyRequestCode(studyItemId))
    }

    /** Rebuilds ALL domain reminders cleanly and prunes orphaned alarms/notifications for deleted items. */
    suspend fun reconcileAll(context: Context) {
        val app = context.applicationContext as? MawaqeetApp ?: return
        val repo = app.container.repository
        val db = app.container.database
        val scheduler = app.container.reminderScheduler
        val settings = repo.getSettingsOnce()
        val now = System.currentTimeMillis()
        val tz = settings.timeZoneId
        val activeRequestCodes = mutableSetOf<Int>()

        scheduler.ensureNotificationChannels()
        activeRequestCodes += scheduler.schedulePrayerReminders(
            settings,
            repo.getAllPrayerConfigsOnce(),
            db.settingsDao().getAllPrayerNotificationsOnce()
        )

        // Calendar events / Appointments / Time Blocks — load WITH tombstones so deleted/overridden dates are skipped!
        val allCalendarEvents = db.calendarDao().getAllEventsIncludingTombstonesOnce()
        allCalendarEvents.forEach { ev ->
            scheduleEvent(scheduler, ev, tz, now, allCalendarEvents)?.let { activeRequestCodes += it }
        }

        // Tasks with reminders enabled
        db.calendarDao().observeTasks().first().forEach {
            scheduleTask(scheduler, it, tz, now)?.let { code -> activeRequestCodes += code }
        }

        // Notes with reminders enabled
        db.calendarDao().observeNotes().first().forEach {
            scheduleNote(scheduler, it, now)?.let { code -> activeRequestCodes += code }
        }

        // Occasions
        db.lifeModulesDao().observeOccasions().first().forEach {
            activeRequestCodes += scheduleOccasion(scheduler, it, tz, now)
        }

        // Financial Obligations
        db.lifeModulesDao().observeObligations().first().forEach {
            activeRequestCodes += scheduleFinancial(scheduler, it, tz, now)
        }

        // Medications & independent per-medication reminders
        val meds = db.lifeModulesDao().observeMedications().first()
        val medsById = meds.associateBy { it.id }
        val medReminders = db.lifeModulesDao().getAllMedicationRemindersOnce()
        val medIdsWithCustomReminders = medReminders.map { it.medicationId }.toSet()
        meds.forEach { med ->
            if (med.id !in medIdsWithCustomReminders) {
                activeRequestCodes += scheduleMedication(scheduler, med, tz, now)
            } else {
                cancelMedication(scheduler, med.id)
            }
        }
        medReminders.forEach { r ->
            val med = medsById[r.medicationId]
            if (med != null) {
                scheduleMedicationReminder(scheduler, r, med, tz, now)?.let { code -> activeRequestCodes += code }
            } else {
                cancelMedicationReminder(scheduler, r.id)
            }
        }

        // Trips + Trip reminders + Prep tasks
        val tripsById = db.travelDao().observeTrips().first().associateBy { it.id }
        db.travelDao().observeAllReminders().first().forEach { r ->
            val trip = tripsById[r.tripId]
            if (trip != null) {
                scheduleTripReminder(scheduler, r, trip, now)?.let { code -> activeRequestCodes += code }
            } else {
                cancelTripReminder(scheduler, r.id)
            }
        }
        db.travelDao().observeAllPrepTasks().first().forEach { pt ->
            val trip = tripsById[pt.tripId]
            if (trip != null) {
                scheduleTripPrepTaskReminder(scheduler, pt, trip, now)?.let { code -> activeRequestCodes += code }
            } else {
                cancelTripPrepTaskReminder(scheduler, pt.id)
            }
        }

        // Study items
        db.studyDao().getItemsOnce().forEach {
            scheduleStudyItem(scheduler, it, tz, now)?.let { code -> activeRequestCodes += code }
        }

        // Cancel any previously scheduled alarms & notifications whose records no longer exist or are disabled
        scheduler.pruneOrphanedAlarms(activeRequestCodes)
        android.util.Log.i("ReminderReconciler", "Reconciled ${activeRequestCodes.size} active reminders across all domains")
    }

    /**
     * Full local state recovery invoked after backup restore (Replace or Merge) so all
     * reminders, prayer countdown, Sakinah sessions, and all 6 home-screen widgets stay in sync.
     */
    suspend fun reconcileAllAfterRestore(context: Context) {
        val appContext = context.applicationContext
        val app = appContext as? MawaqeetApp ?: return
        runCatching {
            app.container.repository.invalidateInitialization()
            app.container.repository.ensureInitialized()
        }.onFailure { android.util.Log.e("ReminderReconciler", "Post-restore ensureInitialized failed", it) }
        runCatching {
            app.container.extendedRepository.invalidateDefaultsInitialization()
            app.container.extendedRepository.ensureDefaults()
        }.onFailure { android.util.Log.e("ReminderReconciler", "Post-restore ensureDefaults failed", it) }
        val settings = runCatching { app.container.repository.getSettingsOnce() }.getOrNull()
        val configs = runCatching { app.container.repository.getAllPrayerConfigsOnce() }.getOrDefault(emptyList())
        runCatching { reconcileAll(appContext) }
            .onFailure { android.util.Log.e("ReminderReconciler", "Post-restore reconcileAll failed", it) }
        if (settings != null) {
            runCatching { PrayerCountdownNotifier.update(appContext, settings, configs) }
                .onFailure { android.util.Log.e("ReminderReconciler", "Post-restore countdown update failed", it) }
            runCatching { LocationTrackingManager.reconcile(appContext, settings) }
                .onFailure { android.util.Log.e("ReminderReconciler", "Post-restore location reconcile failed", it) }
        }
        runCatching { SakinahSessionAuthority.reconcile(appContext, "BACKUP_RESTORED") }
            .onFailure { android.util.Log.e("ReminderReconciler", "Post-restore Sakinah reconcile failed", it) }
        runCatching { SakinahScheduler.runImmediateSync(appContext) }
        runCatching { MawaqeetWidgetRenderer.updateAllWidgetsSuspend(appContext) }
        runCatching { MawaqeetTasksWidget.updateAllWidgetsSuspend(appContext) }
        runCatching { MawaqeetNotesWidget.updateAllWidgetsSuspend(appContext) }
        runCatching { MawaqeetTasbihWidget.updateAllWidgetsSuspend(appContext) }
        runCatching { MawaqeetTasksWidget.requestRefresh(appContext) }
        runCatching { MawaqeetNotesWidget.requestRefresh(appContext) }
        runCatching { MawaqeetTasbihWidget.requestRefresh(appContext) }
    }

    // ==================== PURE TRIGGER CALCULATORS (UNIT-TESTABLE) ====================

    /**
     * Collects date ISO strings that a recurring master event MUST skip because they are
     * either tombstoned (deleted single occurrence) or replaced by an exception override row.
     */
    fun collectSkippedDateIsos(
        masterEvent: CalendarEventEntity,
        allEvents: List<CalendarEventEntity>
    ): Set<String> {
        val seriesId = masterEvent.recurrenceSeriesId?.takeIf { it.isNotBlank() } ?: return emptySet()
        if (allEvents.isEmpty()) return emptySet()
        return allEvents
            .asSequence()
            .filter { it.recurrenceSeriesId == seriesId && (it.isDeletedOccurrence || it.isExceptionOverride) }
            .mapNotNull { it.exceptionOriginalDateIso?.takeIf { iso -> iso.isNotBlank() } }
            .toSet()
    }

    /**
     * Computes (occurrenceDateIso, triggerEpochMillis) honoring recurrence tombstones and overrides.
     * Exception overrides are strictly treated as single non-recurring alerts at their own time & sound.
     */
    fun computeNextEventOccurrence(
        event: CalendarEventEntity,
        allEvents: List<CalendarEventEntity>,
        nowMillis: Long,
        timeZoneId: String
    ): Pair<String, Long>? {
        if (!event.reminderEnabled || event.isDeletedOccurrence) return null
        val zone = runCatching { ZoneId.of(timeZoneId) }.getOrDefault(ZoneId.systemDefault())
        val startZdt = Instant.ofEpochMilli(event.startEpochMillis).atZone(zone)
        val offsetMs = event.reminderMinutesBefore.coerceAtLeast(0).toLong() * 60_000L

        // Exception override or non-recurring event: single non-recurring trigger
        if (event.isExceptionOverride || RecurrenceType.fromId(event.recurrenceType) == RecurrenceType.NONE) {
            val triggerMs = event.startEpochMillis - offsetMs
            if (triggerMs <= nowMillis) return null
            val dateIso = event.exceptionOriginalDateIso?.takeIf { it.isNotBlank() }
                ?: startZdt.toLocalDate().toString()
            return dateIso to triggerMs
        }

        val anchorDate = event.recurrenceStartDateIso?.takeIf { it.isNotBlank() }
            ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            ?: startZdt.toLocalDate()
        val endDateIso = event.recurrenceEndDateIso?.takeIf { it.isNotBlank() }
            ?: event.recurrenceEndEpochMillis?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate().toString() }

        val rule = RecurrenceRule(
            type = event.recurrenceType,
            interval = event.recurrenceInterval.coerceAtLeast(1),
            unit = event.recurrenceUnit.ifBlank { "DAY" },
            weekdaysCsv = event.recurrenceWeekdaysCsv,
            startDateIso = anchorDate.toString(),
            endDateIso = endDateIso,
            missingDayPolicy = event.recurrenceMissingDayPolicy,
            ordinal = event.recurrenceOrdinal
        )
        val skipped = collectSkippedDateIsos(event, allEvents)
        val next = RecurrenceEngine.computeNextOccurrenceDateAndTrigger(
            rule = rule,
            baseDate = anchorDate,
            baseTime = startZdt.toLocalTime(),
            reminderOffsetMinutes = event.reminderMinutesBefore,
            nowMillis = nowMillis,
            timeZoneId = timeZoneId,
            skipDateIsos = skipped,
            maxOccurrences = event.recurrenceCount
        ) ?: return null
        return next.first.toString() to next.second
    }

    fun computeNextEventTrigger(
        event: CalendarEventEntity,
        allEvents: List<CalendarEventEntity>,
        nowMillis: Long,
        timeZoneId: String
    ): Long? = computeNextEventOccurrence(event, allEvents, nowMillis, timeZoneId)?.second

    fun computeNextEventTrigger(
        event: CalendarEventEntity,
        nowMillis: Long,
        timeZoneId: String
    ): Long? = computeNextEventOccurrence(event, emptyList(), nowMillis, timeZoneId)?.second

    fun computeNextTaskTrigger(task: TaskEntity, nowMillis: Long, timeZoneId: String): Long? {
        val zone = runCatching { ZoneId.of(timeZoneId) }.getOrDefault(ZoneId.systemDefault())
        val baseDate = task.recurrenceStartDateIso?.takeIf { it.isNotBlank() }
            ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            ?: task.dueDateIso?.takeIf { it.isNotBlank() }?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            ?: task.dueEpochMillis?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }
            ?: return null
        val baseTime = when {
            task.hasTime && task.dueTimeHour != null && task.dueTimeMinute != null ->
                LocalTime.of(task.dueTimeHour.coerceIn(0, 23), task.dueTimeMinute.coerceIn(0, 59))
            task.hasTime && task.dueEpochMillis != null ->
                Instant.ofEpochMilli(task.dueEpochMillis).atZone(zone).toLocalTime()
            else -> LocalTime.of(9, 0)
        }
        val firstOffset = task.reminderOffsetsCsv.split(',').mapNotNull { it.trim().toIntOrNull() }.firstOrNull() ?: 0
        val rule = RecurrenceRule(
            type = task.recurrenceType,
            interval = task.recurrenceInterval.coerceAtLeast(1),
            unit = task.recurrenceUnit.ifBlank { "DAY" },
            weekdaysCsv = task.recurrenceWeekdaysCsv,
            startDateIso = baseDate.toString(),
            endDateIso = task.recurrenceEndDateIso?.takeIf { it.isNotBlank() }
        )
        return RecurrenceEngine.computeNextOccurrenceTrigger(
            rule = rule,
            baseDate = baseDate,
            baseTime = baseTime,
            reminderOffsetMinutes = firstOffset,
            nowMillis = nowMillis,
            timeZoneId = timeZoneId
        )
    }

    fun computeNextOccasionTriggers(occasion: OccasionEntity, nowMillis: Long, timeZoneId: String): List<Pair<Int, Long>> {
        val baseDate = runCatching { LocalDate.parse(occasion.dateIso) }.getOrNull() ?: return emptyList()
        val baseTime = parseLocalTimeOrNull(occasion.timeText) ?: LocalTime.of(9, 0)
        val offsets = occasion.reminderOffsetsCsv
            .split(',')
            .mapNotNull { it.trim().toIntOrNull() }
            .filter { it >= 0 }
            .distinct()
            .sortedDescending()
        if (offsets.isEmpty()) return emptyList()

        val startDateIso = occasion.recurrenceStartDateIso?.takeIf { it.isNotBlank() } ?: baseDate.toString()
        val rule = RecurrenceRule(
            type = occasion.recurrenceType,
            interval = occasion.recurrenceInterval.coerceAtLeast(1),
            unit = occasion.recurrenceUnit.ifBlank { "YEAR" },
            weekdaysCsv = occasion.recurrenceWeekdaysCsv,
            startDateIso = startDateIso,
            endDateIso = occasion.recurrenceEndDateIso?.takeIf { it.isNotBlank() }
        )

        return offsets.mapNotNull { offset ->
            val trig = RecurrenceEngine.computeNextOccurrenceTrigger(
                rule = rule,
                baseDate = baseDate,
                baseTime = baseTime,
                reminderOffsetMinutes = offset,
                nowMillis = nowMillis,
                timeZoneId = timeZoneId
            )
            trig?.let { offset to it }
        }
    }

    fun computeNextFinancialTriggers(ob: FinancialObligationEntity, nowMillis: Long, timeZoneId: String): List<Pair<Int, Long>> {
        if (!ob.isEnabled || ob.isSettled) return emptyList()
        val zone = runCatching { ZoneId.of(timeZoneId) }.getOrDefault(ZoneId.systemDefault())
        val dueZdt = Instant.ofEpochMilli(ob.dueDateEpochMillis).atZone(zone)
        val baseDate = ob.recurrenceStartDateIso?.takeIf { it.isNotBlank() }
            ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            ?: dueZdt.toLocalDate()
        val offsets = ob.reminderOffsetsCsv
            .split(',')
            .mapNotNull { it.trim().toIntOrNull() }
            .filter { it >= 0 }
            .distinct()
            .sortedDescending()
            .ifEmpty { listOf(1440, 0) }
        val customDays = ob.recurrenceDaysOfMonthCsv.split(',').mapNotNull { it.trim().toIntOrNull() }.filter { it in 1..31 }.distinct().sorted()
        val customMonths = ob.recurrenceMonthsCsv.split(',').mapNotNull { it.trim().toIntOrNull() }.filter { it in 1..12 }.distinct().sorted()

        if (customDays.isNotEmpty() || customMonths.isNotEmpty()) {
            val endDate = ob.recurrenceEndDateIso?.takeIf { it.isNotBlank() }?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            val nextDate = computeNextFlexibleFinancialDate(
                baseDate = baseDate,
                endDate = endDate,
                daysOfMonth = customDays.ifEmpty { listOf(baseDate.dayOfMonth) },
                monthsOfYear = customMonths.ifEmpty { (1..12).toList() },
                missingDayPolicy = ob.missingDayPolicy,
                nowDate = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate(),
                dueTime = dueZdt.toLocalTime(),
                zone = zone,
                nowMillis = nowMillis,
                maxOffsetMinutes = offsets.minOrNull() ?: 0
            )
            return if (nextDate != null) {
                offsets.mapNotNull { offset ->
                    val trig = nextDate.atTime(dueZdt.toLocalTime()).atZone(zone).toInstant().toEpochMilli() - offset.toLong() * 60_000L
                    if (trig > nowMillis) offset to trig else null
                }
            } else emptyList()
        }

        val rule = RecurrenceRule(
            type = ob.recurrenceType,
            interval = ob.recurrenceInterval.coerceAtLeast(1),
            unit = ob.recurrenceUnit.ifBlank { "MONTH" },
            weekdaysCsv = ob.recurrenceWeekdaysCsv,
            startDateIso = baseDate.toString(),
            endDateIso = ob.recurrenceEndDateIso?.takeIf { it.isNotBlank() },
            missingDayPolicy = ob.missingDayPolicy
        )
        return offsets.mapNotNull { offset ->
            val trig = RecurrenceEngine.computeNextOccurrenceTrigger(
                rule = rule,
                baseDate = baseDate,
                baseTime = dueZdt.toLocalTime(),
                reminderOffsetMinutes = offset,
                nowMillis = nowMillis,
                timeZoneId = timeZoneId
            )
            trig?.let { offset to it }
        }
    }

    /**
     * Resolves the next occurrence date for flexible financial commitments supporting
     * multiple days per month and selected months per year, clamping or skipping on short months/leap years.
     */
    fun computeNextFlexibleFinancialDate(
        baseDate: LocalDate,
        endDate: LocalDate?,
        daysOfMonth: List<Int>,
        monthsOfYear: List<Int>,
        missingDayPolicy: String = "LAST_DAY",
        nowDate: LocalDate = baseDate,
        dueTime: LocalTime = LocalTime.of(9, 0),
        zone: ZoneId = ZoneId.systemDefault(),
        nowMillis: Long = System.currentTimeMillis(),
        maxOffsetMinutes: Int = 0
    ): LocalDate? {
        val searchStart = if (baseDate.isAfter(nowDate)) baseDate else nowDate
        val validMonths = monthsOfYear.filter { it in 1..12 }.distinct().sorted()
        val validDays = daysOfMonth.filter { it in 1..31 }.distinct().sorted()
        if (validMonths.isEmpty() || validDays.isEmpty()) return null
        val skipMissing = missingDayPolicy.equals("SKIP", ignoreCase = true)

        for (yearDelta in 0..4) {
            val year = searchStart.year + yearDelta
            for (month in validMonths) {
                if (year == searchStart.year && month < searchStart.monthValue) continue
                val monthLength = LocalDate.of(year, month, 1).lengthOfMonth()
                for (targetDay in validDays) {
                    if (skipMissing && targetDay > monthLength) continue
                    val resolvedDay = targetDay.coerceAtMost(monthLength)
                    val candidate = LocalDate.of(year, month, resolvedDay)
                    if (candidate.isBefore(baseDate)) continue
                    if (endDate != null && candidate.isAfter(endDate)) return null
                    val trigMs = candidate.atTime(dueTime).atZone(zone).toInstant().toEpochMilli() - maxOffsetMinutes.toLong() * 60_000L
                    if (trigMs > nowMillis) return candidate
                }
            }
        }
        return null
    }

    /** Generates upcoming occurrence dates for a flexible financial commitment within a window. */
    fun generateFinancialOccurrenceDates(
        ob: FinancialObligationEntity,
        fromDate: LocalDate,
        toDate: LocalDate,
        maxCount: Int = 24
    ): List<LocalDate> {
        val baseDate = ob.recurrenceStartDateIso?.takeIf { it.isNotBlank() }
            ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            ?: Instant.ofEpochMilli(ob.dueDateEpochMillis).atZone(ZoneId.systemDefault()).toLocalDate()
        val endDate = ob.recurrenceEndDateIso?.takeIf { it.isNotBlank() }?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        val customDays = ob.recurrenceDaysOfMonthCsv.split(',').mapNotNull { it.trim().toIntOrNull() }.filter { it in 1..31 }.distinct().sorted()
        val customMonths = ob.recurrenceMonthsCsv.split(',').mapNotNull { it.trim().toIntOrNull() }.filter { it in 1..12 }.distinct().sorted()

        if (ob.recurrenceType == "NONE" && customDays.isEmpty() && customMonths.isEmpty()) {
            return if (!baseDate.isBefore(fromDate) && !baseDate.isAfter(toDate)) listOf(baseDate) else emptyList()
        }

        val effectiveMonths = customMonths.ifEmpty {
            if (ob.recurrenceType == "YEARLY") listOf(baseDate.monthValue) else (1..12).toList()
        }
        val effectiveDays = customDays.ifEmpty { listOf(baseDate.dayOfMonth) }
        val skipMissing = ob.missingDayPolicy.equals("SKIP", ignoreCase = true)
        val out = mutableListOf<LocalDate>()

        val startY = maxOf(baseDate.year, fromDate.year)
        val endY = minOf(endDate?.year ?: toDate.year, toDate.year)
        for (y in startY..endY) {
            for (m in effectiveMonths) {
                val monthLen = LocalDate.of(y, m, 1).lengthOfMonth()
                for (d in effectiveDays) {
                    if (skipMissing && d > monthLen) continue
                    val candidate = LocalDate.of(y, m, d.coerceAtMost(monthLen))
                    if (candidate.isBefore(baseDate) || candidate.isBefore(fromDate)) continue
                    if (candidate.isAfter(toDate) || (endDate != null && candidate.isAfter(endDate))) continue
                    out.add(candidate)
                    if (out.size >= maxCount) return out
                }
            }
        }
        return out
    }

    /** Computes the next trigger timestamp for a single independent [MedicationReminderEntity]. */
    fun computeNextMedicationReminderTrigger(
        reminder: MedicationReminderEntity,
        nowMillis: Long,
        timeZoneId: String
    ): Long? {
        if (!reminder.isEnabled) return null
        val zone = runCatching { ZoneId.of(timeZoneId) }.getOrDefault(ZoneId.systemDefault())
        val baseDate = reminder.startDateIso.takeIf { it.isNotBlank() }
            ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            ?: Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
        val time = LocalTime.of(reminder.hour24.coerceIn(0, 23), reminder.minute.coerceIn(0, 59))
        if (reminder.recurrenceType.equals("NONE", ignoreCase = true)) {
            val ms = baseDate.atTime(time).atZone(zone).toInstant().toEpochMilli()
            return if (ms > nowMillis) ms else null
        }
        val rule = RecurrenceRule(
            type = reminder.recurrenceType,
            interval = reminder.recurrenceInterval.coerceAtLeast(1),
            unit = reminder.recurrenceUnit.ifBlank { "DAY" },
            weekdaysCsv = reminder.weekdaysCsv,
            startDateIso = baseDate.toString(),
            endDateIso = reminder.endDateIso?.takeIf { it.isNotBlank() }
        )
        return RecurrenceEngine.computeNextOccurrenceTrigger(
            rule = rule,
            baseDate = baseDate,
            baseTime = time,
            reminderOffsetMinutes = 0,
            nowMillis = nowMillis,
            timeZoneId = timeZoneId
        )
    }

    fun computeNextStudyTrigger(item: StudyItemEntity, nowMillis: Long, timeZoneId: String): Long? {
        val zone = runCatching { ZoneId.of(timeZoneId) }.getOrDefault(ZoneId.systemDefault())
        val startZdt = Instant.ofEpochMilli(item.startEpochMillis).atZone(zone)
        val baseDate = item.recurrenceStartDateIso?.takeIf { it.isNotBlank() }
            ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            ?: startZdt.toLocalDate()
        val rule = RecurrenceRule(
            type = item.recurrenceType,
            interval = item.recurrenceInterval.coerceAtLeast(1),
            unit = item.recurrenceUnit.ifBlank { "WEEK" },
            weekdaysCsv = item.recurrenceWeekdaysCsv,
            startDateIso = baseDate.toString(),
            endDateIso = item.recurrenceEndDateIso?.takeIf { it.isNotBlank() }
        )
        return RecurrenceEngine.computeNextOccurrenceTrigger(
            rule = rule,
            baseDate = baseDate,
            baseTime = startZdt.toLocalTime(),
            reminderOffsetMinutes = 15,
            nowMillis = nowMillis,
            timeZoneId = timeZoneId
        )
    }

    fun computeNextMedicationTriggers(med: MedicationEntity, nowMillis: Long, timeZoneId: String, maxCount: Int = 6): List<Long> {
        if (med.pausedUntilEpochMillis != null && med.pausedUntilEpochMillis > nowMillis) return emptyList()
        val zone = runCatching { ZoneId.of(timeZoneId) }.getOrDefault(ZoneId.systemDefault())
        val startDate = runCatching { LocalDate.parse(med.startDateIso) }.getOrDefault(Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate())
        val endDate = if (!med.isOngoing && !med.endDateIso.isNullOrBlank()) {
            runCatching { LocalDate.parse(med.endDateIso) }.getOrNull()
        } else null
        val allowedWeekdays = med.weekdaysCsv.split(',').mapNotNull { it.trim().toIntOrNull() }.toSet()

        val timesOfDay: List<LocalTime> = when (med.schedulePattern) {
            "FIXED_INTERVAL" -> {
                val step = med.intervalHours.coerceIn(1, 24)
                val first = parseLocalTimeOrNull(med.exactTimesCsv.substringBefore(',')) ?: LocalTime.of(8, 0)
                val list = mutableListOf<LocalTime>()
                var h = first.hour
                var seen = 0
                while (seen < 24 / step + 1) {
                    val t = LocalTime.of(h % 24, first.minute)
                    if (t !in list) list.add(t)
                    h += step
                    seen++
                    if (h % 24 == first.hour) break
                }
                list.sorted()
            }
            "TIMES_PER_DAY" -> {
                val n = med.timesPerDay.coerceIn(1, 6)
                when (n) {
                    1 -> listOf(LocalTime.of(9, 0))
                    2 -> listOf(LocalTime.of(8, 0), LocalTime.of(20, 0))
                    3 -> listOf(LocalTime.of(8, 0), LocalTime.of(14, 0), LocalTime.of(20, 0))
                    4 -> listOf(LocalTime.of(6, 0), LocalTime.of(12, 0), LocalTime.of(18, 0), LocalTime.of(23, 0))
                    else -> {
                        val interval = 16 / n
                        (0 until n).map { LocalTime.of((7 + it * interval).coerceAtMost(23), 0) }
                    }
                }
            }
            else -> { // EXACT_TIMES
                med.exactTimesCsv.split(',')
                    .mapNotNull { parseLocalTimeOrNull(it.trim()) }
                    .distinct()
                    .sorted()
                    .ifEmpty { listOf(LocalTime.of(8, 0)) }
            }
        }

        val results = mutableListOf<Long>()
        val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
        var day = if (startDate.isAfter(today)) startDate else today
        for (offset in 0..14) {
            if (endDate != null && day.isAfter(endDate)) break
            if (allowedWeekdays.isEmpty() || day.dayOfWeek.value in allowedWeekdays) {
                for (t in timesOfDay) {
                    val zdt: ZonedDateTime = day.atTime(t).atZone(zone)
                    val ms = zdt.toInstant().toEpochMilli()
                    if (ms > nowMillis) {
                        results.add(ms)
                        if (results.size >= maxCount) return results
                    }
                }
            }
            day = day.plusDays(1)
        }
        return results
    }

    private fun parseLocalTimeOrNull(raw: String): LocalTime? {
        val clean = raw.trim()
        if (clean.isEmpty()) return null
        val parts = clean.split(':')
        if (parts.size < 2) return null
        val h = parts[0].toIntOrNull() ?: return null
        val m = parts[1].toIntOrNull() ?: return null
        if (h !in 0..23 || m !in 0..59) return null
        return LocalTime.of(h, m)
    }
}
