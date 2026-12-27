package com.example.domain.home

import com.example.data.local.*
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Pure domain definition & state transitions for the independent
 * «واذكر ربك إذا نسيت» Home card.
 *
 * Exact 5-dhikr sequence, 10 taps per dhikr. Auto-advances and resets
 * the active step count to 0 after the 10th tap of each dhikr.
 */
object ForgottenDhikrCard {
    const val CARD_TITLE_AR = "واذكر ربك إذا نسيت"
    const val COMPLETION_MESSAGE_AR = "أحسنت، لقد أتممت الأذكار."
    const val TAPS_PER_DHIKR = 10

    val SEQUENCE: List<String> = listOf(
        "سبحان الله",
        "الحمد لله",
        "لا إله إلا الله",
        "الله أكبر",
        "لا حول ولا قوة إلا بالله"
    )

    data class State(
        val stepIndex: Int,
        val stepCount: Int,
        val completed: Boolean
    ) {
        val currentDhikr: String
            get() = SEQUENCE[stepIndex.coerceIn(0, SEQUENCE.lastIndex)]
    }

    fun fromSettings(settings: AppSettingsEntity): State {
        val safeIndex = settings.dhikrCardStepIndex.coerceIn(0, SEQUENCE.lastIndex)
        val safeCount = settings.dhikrCardStepCount.coerceIn(0, TAPS_PER_DHIKR - 1)
        return State(
            stepIndex = safeIndex,
            stepCount = if (settings.dhikrCardCompleted) 0 else safeCount,
            completed = settings.dhikrCardCompleted
        )
    }

    fun advance(current: State): State {
        if (current.completed) return current
        val nextCount = current.stepCount + 1
        return if (nextCount >= TAPS_PER_DHIKR) {
            if (current.stepIndex >= SEQUENCE.lastIndex) {
                State(stepIndex = SEQUENCE.lastIndex, stepCount = 0, completed = true)
            } else {
                State(stepIndex = current.stepIndex + 1, stepCount = 0, completed = false)
            }
        } else {
            current.copy(stepCount = nextCount, completed = false)
        }
    }

    fun reset(): State = State(stepIndex = 0, stepCount = 0, completed = false)
}

enum class CarouselCategory(val key: String, val labelAr: String, val route: String) {
    TASK("TASK", "المهام", "tasks"),
    APPOINTMENT("APPOINTMENT", "المواعيد", "normal_appointments"),
    OCCASION("OCCASION", "المناسبات", "occasions"),
    MEDICATION("MEDICATION", "الدواء", "medication"),
    STUDY("STUDY", "الدراسة", "study"),
    TRAVEL("TRAVEL", "السفر", "travel");

    companion object {
        val defaultCsv: String = entries.joinToString(",") { it.key }

        fun parseEnabled(csv: String): Set<CarouselCategory> {
            val byKey = entries.associateBy { it.key }
            return csv.split(',').mapNotNull { byKey[it.trim()] }.toSet()
        }

        fun toCsv(set: Set<CarouselCategory>): String =
            entries.filter { it in set }.joinToString(",") { it.key }
    }
}

data class UpcomingCarouselItem(
    val uniqueId: String,
    val category: CarouselCategory,
    val title: String,
    val subtitle: String,
    val triggerEpochMillis: Long,
    val destinationRoute: String
)

/**
 * Aggregates genuinely persisted, upcoming local entries across enabled categories.
 * Never invents or inserts placeholder content.
 */
object UpcomingCarouselBuilder {
    fun build(
        nowMillis: Long,
        timeZoneId: String,
        enabledCategoriesCsv: String,
        maxItems: Int,
        tasks: List<TaskEntity>,
        events: List<CalendarEventEntity>,
        occasions: List<OccasionEntity>,
        medications: List<MedicationEntity>,
        studyItems: List<StudyItemEntity>,
        trips: List<TripEntity>
    ): List<UpcomingCarouselItem> {
        val enabled = CarouselCategory.parseEnabled(enabledCategoriesCsv)
        if (enabled.isEmpty() || maxItems <= 0) return emptyList()

        val zone = runCatching { ZoneId.of(timeZoneId) }.getOrDefault(ZoneId.of("UTC"))
        val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
        val result = mutableListOf<UpcomingCarouselItem>()

        if (CarouselCategory.TASK in enabled) {
            tasks.asSequence()
                .filter { !it.isCompleted && it.trashDeletedAtMillis == null && it.status != "CANCELLED" }
                .mapNotNull { t ->
                    val ts = t.dueEpochMillis ?: t.startEpochMillis ?: parseIsoStartOfDay(t.dueDateIso, zone)
                    if (ts != null && ts >= nowMillis - 60_000L) {
                        UpcomingCarouselItem(
                            uniqueId = "TASK_${t.id}",
                            category = CarouselCategory.TASK,
                            title = t.title,
                            subtitle = when (t.priority) {
                                "URGENT" -> "أولوية عاجلة"
                                "HIGH" -> "أولوية عالية"
                                "LOW" -> "أولوية منخفضة"
                                else -> "مهمة قادمة"
                            },
                            triggerEpochMillis = ts,
                            destinationRoute = CarouselCategory.TASK.route
                        )
                    } else null
                }
                .forEach(result::add)
        }

        if (CarouselCategory.APPOINTMENT in enabled) {
            events.asSequence()
                .filter {
                    !it.isDeletedOccurrence && !it.isHiddenFromCalendar &&
                        it.endEpochMillis >= nowMillis &&
                        it.sourceType !in setOf("TRIP", "TRIP_STOP", "OCCASION", "MEDICATION", "LESSON", "EXAM", "ASSIGNMENT", "STUDY_SESSION", "PROJECT")
                }
                .map { ev ->
                    UpcomingCarouselItem(
                        uniqueId = "APPT_${ev.id}",
                        category = CarouselCategory.APPOINTMENT,
                        title = ev.title,
                        subtitle = ev.location.ifBlank { if (ev.isTimeBlock) "كتلة زمنية" else "موعد قادم" },
                        triggerEpochMillis = ev.startEpochMillis.coerceAtLeast(nowMillis),
                        destinationRoute = if (ev.isTimeBlock) "calendar" else CarouselCategory.APPOINTMENT.route
                    )
                }
                .forEach(result::add)
        }

        if (CarouselCategory.OCCASION in enabled) {
            occasions.asSequence()
                .mapNotNull { occ ->
                    val nextMillis = nextOccasionMillis(occ, today, zone, nowMillis)
                    if (nextMillis != null) {
                        UpcomingCarouselItem(
                            uniqueId = "OCC_${occ.id}",
                            category = CarouselCategory.OCCASION,
                            title = occ.name,
                            subtitle = occ.location.ifBlank { occ.category.ifBlank { "مناسبة قادمة" } },
                            triggerEpochMillis = nextMillis,
                            destinationRoute = CarouselCategory.OCCASION.route
                        )
                    } else null
                }
                .forEach(result::add)
        }

        if (CarouselCategory.MEDICATION in enabled) {
            medications.asSequence()
                .filter { med ->
                    (med.pausedUntilEpochMillis == null || med.pausedUntilEpochMillis <= nowMillis) &&
                        (med.isOngoing || med.endDateIso == null || parseIsoLocalDate(med.endDateIso)?.let { !it.isBefore(today) } == true)
                }
                .mapNotNull { med ->
                    val nextDose = nextMedicationDoseMillis(med, nowMillis, zone)
                    if (nextDose != null) {
                        UpcomingCarouselItem(
                            uniqueId = "MED_${med.id}",
                            category = CarouselCategory.MEDICATION,
                            title = med.name,
                            subtitle = med.doseText.ifBlank { "موعد الدواء" },
                            triggerEpochMillis = nextDose,
                            destinationRoute = CarouselCategory.MEDICATION.route
                        )
                    } else null
                }
                .forEach(result::add)
        }

        if (CarouselCategory.STUDY in enabled) {
            studyItems.asSequence()
                .filter { it.status != "COMPLETED" && it.status != "CANCELLED" && it.endEpochMillis >= nowMillis }
                .map { item ->
                    val typeLabel = when (item.itemType) {
                        "EXAM" -> "اختبار"
                        "ASSIGNMENT" -> "واجب"
                        "LESSON" -> "درس"
                        "PROJECT" -> "مشروع"
                        else -> "جلسة دراسة"
                    }
                    UpcomingCarouselItem(
                        uniqueId = "STUDY_${item.id}",
                        category = CarouselCategory.STUDY,
                        title = item.title,
                        subtitle = item.location.ifBlank { typeLabel },
                        triggerEpochMillis = item.startEpochMillis.coerceAtLeast(nowMillis),
                        destinationRoute = CarouselCategory.STUDY.route
                    )
                }
                .forEach(result::add)
        }

        if (CarouselCategory.TRAVEL in enabled) {
            trips.asSequence()
                .filter { it.trashDeletedAtMillis == null && !it.isArchived && it.endEpochMillis >= nowMillis }
                .map { trip ->
                    val routeText = listOf(trip.origin, trip.destination).filter { it.isNotBlank() }.joinToString(" ← ")
                    UpcomingCarouselItem(
                        uniqueId = "TRIP_${trip.id}",
                        category = CarouselCategory.TRAVEL,
                        title = trip.title,
                        subtitle = routeText.ifBlank { "رحلة قادمة" },
                        triggerEpochMillis = trip.startEpochMillis.coerceAtLeast(nowMillis),
                        destinationRoute = CarouselCategory.TRAVEL.route
                    )
                }
                .forEach(result::add)
        }

        return result
            .sortedBy { it.triggerEpochMillis }
            .take(maxItems.coerceIn(1, 20))
    }

    private fun parseIsoLocalDate(iso: String?): LocalDate? {
        if (iso.isNullOrBlank()) return null
        return runCatching { LocalDate.parse(iso.trim()) }.getOrNull()
    }

    private fun parseIsoStartOfDay(iso: String?, zone: ZoneId): Long? {
        val d = parseIsoLocalDate(iso) ?: return null
        return d.atTime(9, 0).atZone(zone).toInstant().toEpochMilli()
    }

    private fun nextOccasionMillis(
        occ: OccasionEntity,
        today: LocalDate,
        zone: ZoneId,
        nowMillis: Long
    ): Long? {
        val baseDate = parseIsoLocalDate(occ.dateIso) ?: return null
        val time = occ.timeText.trim().split(":").let { parts ->
            if (parts.size >= 2) {
                runCatching { LocalTime.of(parts[0].toInt(), parts[1].toInt()) }.getOrNull()
            } else null
        } ?: LocalTime.of(9, 0)

        var candidate = baseDate
        if (occ.recurrenceType == "ANNUAL" && !occ.isHijriBased) {
            candidate = runCatching { baseDate.withYear(today.year) }.getOrElse { baseDate }
            if (candidate.isBefore(today)) {
                candidate = runCatching { baseDate.withYear(today.year + 1) }.getOrElse { baseDate }
            }
        }
        val millis = ZonedDateTime.of(candidate, time, zone).toInstant().toEpochMilli()
        return if (millis >= nowMillis - 60_000L) millis else null
    }

    private fun nextMedicationDoseMillis(
        med: MedicationEntity,
        nowMillis: Long,
        zone: ZoneId
    ): Long? {
        val times = med.exactTimesCsv.split(',')
            .mapNotNull { token ->
                val parts = token.trim().split(':')
                if (parts.size == 2) {
                    val h = parts[0].toIntOrNull()
                    val m = parts[1].toIntOrNull()
                    if (h != null && m != null && h in 0..23 && m in 0..59) LocalTime.of(h, m) else null
                } else null
            }
            .sorted()
        if (times.isEmpty()) return null
        val nowZdt = Instant.ofEpochMilli(nowMillis).atZone(zone)
        val today = nowZdt.toLocalDate()
        val allowedWeekdays = med.weekdaysCsv.split(',')
            .mapNotNull { it.trim().toIntOrNull() }
            .toSet()

        for (dayOffset in 0..7) {
            val d = today.plusDays(dayOffset.toLong())
            if (allowedWeekdays.isNotEmpty() && d.dayOfWeek.value !in allowedWeekdays) continue
            for (t in times) {
                val cand = ZonedDateTime.of(d, t, zone).toInstant().toEpochMilli()
                if (cand >= nowMillis - 60_000L) return cand
            }
        }
        return null
    }
}
