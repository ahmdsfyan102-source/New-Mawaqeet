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

    fun scheduleEvent(scheduler: ReminderScheduler, event: CalendarEventEntity, timeZoneId: String, nowMillis: Long = System.currentTimeMillis()) {
        val reqCode = eventRequestCode(event.id)
        scheduler.cancelAlarm(reqCode)
        scheduler.cancelAlarm(40000 + event.id.toInt())
        if (!event.reminderEnabled || event.isDeletedOccurrence) return

        val trigger = computeNextEventTrigger(event, nowMillis, timeZoneId) ?: return
        scheduler.scheduleSingleReminder(
            requestCode = reqCode,
            triggerMillis = trigger,
            section = if (event.sourceType == "TRIP") "TRAVEL" else "APPOINTMENT",
            title = event.title,
            subtitle = event.location.ifBlank { if (event.isTimeBlock) "كتلة زمنية" else "موعد مسجل" },
            alertMode = event.alertMode,
            shakeEnabled = event.shakeToDismiss,
            autoVibrate = event.autoVibrate,
            snoozeAllowed = true,
            soundKey = event.alertSoundKey,
            soundUri = event.alertSoundUri,
            entityId = event.id
        )
    }

    fun cancelEvent(scheduler: ReminderScheduler, eventId: Long) {
        scheduler.cancelAlarm(eventRequestCode(eventId))
        scheduler.cancelAlarm(40000 + eventId.toInt())
    }

    fun scheduleOccasion(scheduler: ReminderScheduler, occasion: OccasionEntity, timeZoneId: String, nowMillis: Long = System.currentTimeMillis()) {
        cancelOccasion(scheduler, occasion.id)
        val triggers = computeNextOccasionTriggers(occasion, nowMillis, timeZoneId)
        triggers.take(MAX_OCCASION_SLOTS).forEachIndexed { slot, (offsetMinutes, triggerMs) ->
            val label = when {
                offsetMinutes <= 0 -> "اليوم موعد المناسبة"
                offsetMinutes >= 1440 -> "متبقٍ ${offsetMinutes / 1440} يوم"
                offsetMinutes >= 60 -> "متبقٍ ${offsetMinutes / 60} ساعة"
                else -> "متبقٍ $offsetMinutes دقيقة"
            }
            scheduler.scheduleSingleReminder(
                requestCode = occasionRequestCode(occasion.id, slot),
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
        }
    }

    fun cancelOccasion(scheduler: ReminderScheduler, occasionId: Long) {
        for (slot in 0 until MAX_OCCASION_SLOTS) {
            scheduler.cancelAlarm(occasionRequestCode(occasionId, slot))
        }
    }

    fun scheduleFinancial(scheduler: ReminderScheduler, ob: FinancialObligationEntity, timeZoneId: String, nowMillis: Long = System.currentTimeMillis()) {
        cancelFinancial(scheduler, ob.id)
        if (ob.isSettled) return
        val triggers = computeNextFinancialTriggers(ob, nowMillis, timeZoneId)
        triggers.take(MAX_FINANCIAL_SLOTS).forEachIndexed { slot, (offsetMinutes, triggerMs) ->
            val label = when {
                offsetMinutes <= 0 -> "حان موعد استحقاق الالتزام المالي"
                offsetMinutes >= 1440 -> "متبقٍ ${offsetMinutes / 1440} يوم على الاستحقاق"
                offsetMinutes >= 60 -> "متبقٍ ${offsetMinutes / 60} ساعة على الاستحقاق"
                else -> "متبقٍ $offsetMinutes دقيقة على الاستحقاق"
            }
            scheduler.scheduleSingleReminder(
                requestCode = financialRequestCode(ob.id, slot),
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
        }
    }

    fun cancelFinancial(scheduler: ReminderScheduler, obligationId: Long) {
        for (slot in 0 until MAX_FINANCIAL_SLOTS) {
            scheduler.cancelAlarm(financialRequestCode(obligationId, slot))
        }
    }

    fun scheduleTask(scheduler: ReminderScheduler, task: TaskEntity, timeZoneId: String, nowMillis: Long = System.currentTimeMillis()) {
        val reqCode = taskRequestCode(task.id)
        scheduler.cancelAlarm(reqCode)
        if (!task.reminderEnabled || task.isCompleted || task.trashDeletedAtMillis != null) return
        val trigger = computeNextTaskTrigger(task, nowMillis, timeZoneId) ?: return
        scheduler.scheduleSingleReminder(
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
    }

    fun cancelTask(scheduler: ReminderScheduler, taskId: Long) {
        scheduler.cancelAlarm(taskRequestCode(taskId))
    }

    fun scheduleMedication(scheduler: ReminderScheduler, med: MedicationEntity, timeZoneId: String, nowMillis: Long = System.currentTimeMillis()) {
        cancelMedication(scheduler, med.id)
        val triggers = computeNextMedicationTriggers(med, nowMillis, timeZoneId)
        triggers.take(MAX_MED_SLOTS).forEachIndexed { slot, triggerMs ->
            scheduler.scheduleSingleReminder(
                requestCode = medicationRequestCode(med.id, slot),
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
        }
    }

    fun cancelMedication(scheduler: ReminderScheduler, medId: Long) {
        for (slot in 0 until MAX_MED_SLOTS) {
            scheduler.cancelAlarm(medicationRequestCode(medId, slot))
        }
    }

    fun scheduleTripReminder(scheduler: ReminderScheduler, reminder: TripReminderEntity, trip: TripEntity, nowMillis: Long = System.currentTimeMillis()) {
        val reqCode = tripReminderRequestCode(reminder.id)
        scheduler.cancelAlarm(reqCode)
        if (!reminder.isEnabled || trip.trashDeletedAtMillis != null || trip.isArchived) return
        val trigger = trip.startEpochMillis - reminder.minutesBefore.toLong() * 60_000L
        if (trigger <= nowMillis) return
        scheduler.scheduleSingleReminder(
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
    }

    fun cancelTripReminder(scheduler: ReminderScheduler, reminderId: Long) {
        scheduler.cancelAlarm(tripReminderRequestCode(reminderId))
    }

    fun scheduleStudyItem(scheduler: ReminderScheduler, item: StudyItemEntity, timeZoneId: String = ZoneId.systemDefault().id, nowMillis: Long = System.currentTimeMillis()) {
        val reqCode = studyRequestCode(item.id)
        scheduler.cancelAlarm(reqCode)
        if (item.status == "COMPLETED" || item.status == "CANCELLED") return
        val trigger = computeNextStudyTrigger(item, nowMillis, timeZoneId) ?: return
        val prefix = when (item.itemType) {
            "EXAM" -> "اختبار"
            "ASSIGNMENT" -> "واجب"
            "PROJECT" -> "مشروع"
            "SESSION" -> "جلسة مذاكرة"
            else -> "درس"
        }
        scheduler.scheduleSingleReminder(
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
    }

    fun cancelStudyItem(scheduler: ReminderScheduler, studyItemId: Long) {
        scheduler.cancelAlarm(studyRequestCode(studyItemId))
    }

    /** Rebuilds ALL domain reminders cleanly after boot, time/timezone change, or package update. */
    suspend fun reconcileAll(context: Context) {
        val app = context.applicationContext as? MawaqeetApp ?: return
        val repo = app.container.repository
        val db = app.container.database
        val scheduler = app.container.reminderScheduler
        val settings = repo.getSettingsOnce()
        val now = System.currentTimeMillis()
        val tz = settings.timeZoneId

        scheduler.ensureNotificationChannels()
        scheduler.schedulePrayerReminders(settings, repo.getAllPrayerConfigsOnce())

        // Calendar events / Appointments / Time Blocks
        db.calendarDao().getAllEventsOnce().forEach { scheduleEvent(scheduler, it, tz, now) }

        // Tasks with reminders enabled
        db.calendarDao().observeTasks().first().forEach { scheduleTask(scheduler, it, tz, now) }

        // Occasions
        db.lifeModulesDao().observeOccasions().first().forEach { scheduleOccasion(scheduler, it, tz, now) }

        // Financial Obligations
        db.lifeModulesDao().observeObligations().first().forEach { scheduleFinancial(scheduler, it, tz, now) }

        // Medications
        db.lifeModulesDao().observeMedications().first().forEach { scheduleMedication(scheduler, it, tz, now) }

        // Trips + Trip reminders
        val tripsById = db.travelDao().observeTrips().first().associateBy { it.id }
        db.travelDao().observeAllReminders().first().forEach { r ->
            val trip = tripsById[r.tripId]
            if (trip != null) scheduleTripReminder(scheduler, r, trip, now) else cancelTripReminder(scheduler, r.id)
        }

        // Study items
        db.studyDao().getItemsOnce().forEach { scheduleStudyItem(scheduler, it, tz, now) }
    }

    // ==================== PURE TRIGGER CALCULATORS (UNIT-TESTABLE) ====================

    fun computeNextEventTrigger(event: CalendarEventEntity, nowMillis: Long, timeZoneId: String): Long? {
        val zone = runCatching { ZoneId.of(timeZoneId) }.getOrDefault(ZoneId.systemDefault())
        val startZdt = Instant.ofEpochMilli(event.startEpochMillis).atZone(zone)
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
        return RecurrenceEngine.computeNextOccurrenceTrigger(
            rule = rule,
            baseDate = anchorDate,
            baseTime = startZdt.toLocalTime(),
            reminderOffsetMinutes = event.reminderMinutesBefore,
            nowMillis = nowMillis,
            timeZoneId = timeZoneId
        )
    }

    fun computeNextTaskTrigger(task: TaskEntity, nowMillis: Long, timeZoneId: String): Long? {
        val zone = runCatching { ZoneId.of(timeZoneId) }.getOrDefault(ZoneId.systemDefault())
        val baseDate = task.recurrenceStartDateIso?.takeIf { it.isNotBlank() }
            ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            ?: task.dueDateIso?.takeIf { it.isNotBlank() }?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            ?: task.dueEpochMillis?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }
            ?: return null
        val baseTime = task.dueEpochMillis?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalTime() }
            ?: LocalTime.of(9, 0)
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
