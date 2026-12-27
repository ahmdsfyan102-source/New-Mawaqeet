package com.example.platform

import android.content.Context
import com.example.MawaqeetApp
import com.example.data.local.*
import kotlinx.coroutines.flow.first
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Unified, deterministic local reminder scheduling & boot/time-change reconciliation engine
 * covering Prayer, Appointments (including recurring), Medications (EXACT_TIMES, FIXED_INTERVAL,
 * TIMES_PER_DAY), Occasions (multiple offsets), Trip reminders, and Study items.
 */
object ReminderReconciler {
    private const val EVENT_REQ_BASE = 10_000_000
    private const val OCCASION_REQ_BASE = 20_000_000
    private const val MED_REQ_BASE = 30_000_000
    private const val TRIP_REQ_BASE = 40_000_000
    private const val STUDY_REQ_BASE = 50_000_000
    private const val MAX_OCCASION_SLOTS = 8
    private const val MAX_MED_SLOTS = 12

    fun eventRequestCode(eventId: Long): Int = EVENT_REQ_BASE + (eventId.toInt().and(0xFFFFF))
    fun occasionRequestCode(occasionId: Long, slot: Int): Int =
        OCCASION_REQ_BASE + ((occasionId.toInt().and(0x7FFFF)) * 10) + slot.coerceIn(0, MAX_OCCASION_SLOTS - 1)
    fun medicationRequestCode(medId: Long, slot: Int): Int =
        MED_REQ_BASE + ((medId.toInt().and(0x3FFFF)) * 20) + slot.coerceIn(0, MAX_MED_SLOTS - 1)
    fun tripReminderRequestCode(reminderId: Long): Int = TRIP_REQ_BASE + (reminderId.toInt().and(0xFFFFF))
    fun studyRequestCode(studyItemId: Long): Int = STUDY_REQ_BASE + (studyItemId.toInt().and(0xFFFFF))

    fun scheduleEvent(scheduler: ReminderScheduler, event: CalendarEventEntity, timeZoneId: String, nowMillis: Long = System.currentTimeMillis()) {
        val reqCode = eventRequestCode(event.id)
        scheduler.cancelAlarm(reqCode)
        // Also cancel legacy v1 code if any
        scheduler.cancelAlarm(40000 + event.id.toInt())
        if (!event.reminderEnabled || event.isDeletedOccurrence) return

        val trigger = computeNextEventTrigger(event, nowMillis, timeZoneId) ?: return
        scheduler.scheduleSingleReminder(
            requestCode = reqCode,
            triggerMillis = trigger,
            section = if (event.sourceType == "TRIP") "TRAVEL" else "APPOINTMENT",
            title = event.title,
            subtitle = event.location.ifBlank { "موعد مسجل" },
            alertMode = event.alertMode,
            shakeEnabled = event.shakeToDismiss,
            autoVibrate = event.autoVibrate,
            snoozeAllowed = true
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
                snoozeAllowed = true
            )
        }
    }

    fun cancelOccasion(scheduler: ReminderScheduler, occasionId: Long) {
        for (slot in 0 until MAX_OCCASION_SLOTS) {
            scheduler.cancelAlarm(occasionRequestCode(occasionId, slot))
        }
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
                volume = med.alertVolume,
                snoozeAllowed = true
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
            alertMode = "POPUP",
            snoozeAllowed = true
        )
    }

    fun cancelTripReminder(scheduler: ReminderScheduler, reminderId: Long) {
        scheduler.cancelAlarm(tripReminderRequestCode(reminderId))
    }

    fun scheduleStudyItem(scheduler: ReminderScheduler, item: StudyItemEntity, nowMillis: Long = System.currentTimeMillis()) {
        val reqCode = studyRequestCode(item.id)
        scheduler.cancelAlarm(reqCode)
        if (item.status == "COMPLETED" || item.status == "CANCELLED") return
        val trigger = item.startEpochMillis - 15L * 60_000L
        if (trigger <= nowMillis) return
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
            alertMode = "POPUP",
            snoozeAllowed = true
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

        // Calendar events / Appointments
        db.calendarDao().getAllEventsOnce().forEach { scheduleEvent(scheduler, it, tz, now) }

        // Occasions
        db.lifeModulesDao().observeOccasions().first().forEach { scheduleOccasion(scheduler, it, tz, now) }

        // Medications
        db.lifeModulesDao().observeMedications().first().forEach { scheduleMedication(scheduler, it, tz, now) }

        // Trips + Trip reminders
        val tripsById = db.travelDao().observeTrips().first().associateBy { it.id }
        db.travelDao().observeAllReminders().first().forEach { r ->
            val trip = tripsById[r.tripId]
            if (trip != null) scheduleTripReminder(scheduler, r, trip, now) else cancelTripReminder(scheduler, r.id)
        }

        // Study items
        db.studyDao().getItemsOnce().forEach { scheduleStudyItem(scheduler, it, now) }
    }

    // ==================== PURE TRIGGER CALCULATORS (UNIT-TESTABLE) ====================

    fun computeNextEventTrigger(event: CalendarEventEntity, nowMillis: Long, timeZoneId: String): Long? {
        val offsetMs = event.reminderMinutesBefore.coerceAtLeast(0).toLong() * 60_000L
        val firstTrigger = event.startEpochMillis - offsetMs
        if (firstTrigger > nowMillis) return firstTrigger
        if (event.recurrenceType == "NONE") return null

        val zone = runCatching { ZoneId.of(timeZoneId) }.getOrDefault(ZoneId.systemDefault())
        var zdt = Instant.ofEpochMilli(event.startEpochMillis).atZone(zone)
        val interval = event.recurrenceInterval.coerceAtLeast(1).toLong()
        val endLimit = event.recurrenceEndEpochMillis ?: Long.MAX_VALUE

        for (step in 0 until 400) {
            zdt = when (event.recurrenceType) {
                "DAILY" -> zdt.plusDays(interval)
                "WEEKLY" -> zdt.plusWeeks(interval)
                "MONTHLY" -> zdt.plusMonths(interval)
                "ANNUAL", "YEARLY" -> zdt.plusYears(interval)
                else -> return null
            }
            val occStart = zdt.toInstant().toEpochMilli()
            if (occStart > endLimit) return null
            val candidate = occStart - offsetMs
            if (candidate > nowMillis) return candidate
        }
        return null
    }

    fun computeNextOccasionTriggers(occasion: OccasionEntity, nowMillis: Long, timeZoneId: String): List<Pair<Int, Long>> {
        val baseDate = runCatching { LocalDate.parse(occasion.dateIso) }.getOrNull() ?: return emptyList()
        val zone = runCatching { ZoneId.of(timeZoneId) }.getOrDefault(ZoneId.systemDefault())
        val baseTime = parseLocalTimeOrNull(occasion.timeText) ?: LocalTime.of(9, 0)
        val offsets = occasion.reminderOffsetsCsv
            .split(',')
            .mapNotNull { it.trim().toIntOrNull() }
            .filter { it >= 0 }
            .distinct()
            .sortedDescending()
        if (offsets.isEmpty()) return emptyList()

        val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
        var targetDate = baseDate
        if (occasion.recurrenceType == "ANNUAL") {
            targetDate = baseDate.withYear(today.year)
            if (targetDate.atTime(baseTime).atZone(zone).toInstant().toEpochMilli() <= nowMillis - 86_400_000L * 30L) {
                targetDate = baseDate.withYear(today.year + 1)
            }
        }

        val eventMs = targetDate.atTime(baseTime).atZone(zone).toInstant().toEpochMilli()
        val results = mutableListOf<Pair<Int, Long>>()
        offsets.forEach { offset ->
            val candidate = eventMs - offset.toLong() * 60_000L
            if (candidate > nowMillis) {
                results.add(offset to candidate)
            } else if (occasion.recurrenceType == "ANNUAL") {
                val nextYearMs = baseDate.withYear(targetDate.year + 1).atTime(baseTime).atZone(zone).toInstant().toEpochMilli()
                val nextCand = nextYearMs - offset.toLong() * 60_000L
                if (nextCand > nowMillis) results.add(offset to nextCand)
            }
        }
        return results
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
