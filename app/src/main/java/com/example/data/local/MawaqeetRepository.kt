package com.example.data.local

import androidx.room.withTransaction
import com.example.domain.adhkar.DefaultAdhkarCatalog
import com.example.domain.recurrence.RecurrenceEngine
import com.example.domain.recurrence.RecurrenceScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

class MawaqeetRepository(private val db: MawaqeetDatabase) {
    private val settingsDao = db.settingsDao()
    private val customSoundDao = db.customSoundDao()
    private val dhikrDao = db.dhikrDao()
    private val tasbeehDao = db.tasbeehDao()
    private val calendarDao = db.calendarDao()
    private val lifeDao = db.lifeModulesDao()

    val settingsFlow: Flow<AppSettingsEntity> = settingsDao.observeSettings()
        .map { it ?: AppSettingsEntity() }
    val customSoundsFlow: Flow<List<CustomSoundEntity>> = customSoundDao.observeAll()

    val prayerConfigsFlow: Flow<List<PrayerConfigEntity>> = settingsDao.observePrayerConfigs()
    val sunnahProgressFlow: Flow<SunnahRawatibProgressEntity> = settingsDao.observeSunnahProgress()
        .map { it ?: SunnahRawatibProgressEntity() }

    val allDhikrsFlow: Flow<List<DhikrItemEntity>> = dhikrDao.observeAll()
    val tasbeehListFlow: Flow<List<TasbeehEntity>> = tasbeehDao.observeAll()
    val timeBlockCategoriesFlow: Flow<List<TimeBlockCategoryEntity>> = calendarDao.observeCategories()
    val calendarEventsFlow: Flow<List<CalendarEventEntity>> = calendarDao.observeAllEvents()
    val tasksFlow: Flow<List<TaskEntity>> = calendarDao.observeTasks()
    val notesFlow: Flow<List<NoteEntity>> = calendarDao.observeNotes()

    val occasionsFlow: Flow<List<OccasionEntity>> = lifeDao.observeOccasions()
    val medicationPeopleFlow: Flow<List<MedicationPersonEntity>> = lifeDao.observePeople()
    val medicationsFlow: Flow<List<MedicationEntity>> = lifeDao.observeMedications()
    val doseLogsFlow: Flow<List<MedicationDoseLogEntity>> = lifeDao.observeDoseLogs()
    val obligationsFlow: Flow<List<FinancialObligationEntity>> = lifeDao.observeObligations()
    val allInstallmentsFlow: Flow<List<FinancialInstallmentEntity>> = lifeDao.observeAllInstallments()
    val distinctPartiesFlow: Flow<List<String>> = lifeDao.observeDistinctPartyNames()
    val studyEventsFlow: Flow<List<StudyEventEntity>> = lifeDao.observeStudyEvents()

    suspend fun ensureInitialized() {
        db.withTransaction {
            if (settingsDao.getSettingsOnce() == null) {
                settingsDao.upsertSettings(AppSettingsEntity())
            }
            val defaults = listOf("FAJR", "SUNRISE", "DHUHR", "ASR", "MAGHRIB", "ISHA").map { key ->
                PrayerConfigEntity(
                    prayerKey = key,
                    adhanEnabled = key != "SUNRISE",
                    autoVibrate = key != "SUNRISE"
                )
            }
            settingsDao.insertAllPrayerConfigsIgnore(defaults)
            if (settingsDao.getSunnahProgressOnce() == null) {
                settingsDao.upsertSunnahProgress(
                    SunnahRawatibProgressEntity(currentDateIso = todayIso(TimeZone.getDefault().id))
                )
            }
            // Seed minimal universal short tasbih words for "واذكروا الله" only — zero fabricated sources or rulings
            val existingFloating = dhikrDao.getEnabledFloatingDhikrsOnce()
            if (existingFloating.isEmpty()) {
                val baseWords = listOf(
                    "سبحان الله",
                    "الحمد لله",
                    "لا إله إلا الله",
                    "الله أكبر",
                    "أستغفر الله",
                    "سبحان الله وبحمده"
                )
                dhikrDao.insertAllIgnore(
                    baseWords.mapIndexed { idx, txt ->
                        DhikrItemEntity(
                            categoryKey = "WADHKURU",
                            stableKey = "WADHKURU_${(idx + 1).toString().padStart(2, '0')}",
                            originalNumber = idx + 1,
                            text = txt,
                            targetCount = 1,
                            remainingCount = 1,
                            sortOrder = idx,
                            isUserAdded = false
                        )
                    }
                )
            }
            seedDefaultAdhkarIfMissingLocked()
        }
    }

    /**
     * Idempotent seeding for all 7 Adhkar sections (including 3 independent Mosque subsections).
     * Never duplicates rows, never overwrites user modifications, and never resurrects deleted defaults.
     */
    suspend fun seedDefaultAdhkarIfMissing() {
        db.withTransaction { seedDefaultAdhkarIfMissingLocked() }
    }

    private suspend fun seedDefaultAdhkarIfMissingLocked() {
        val existingStableKeys = dhikrDao.getAllStableKeysOnce().toHashSet()
        val missing = DefaultAdhkarCatalog.allDefaultItems()
            .filter { it.stableKey !in existingStableKeys }
        if (missing.isNotEmpty()) {
            dhikrDao.insertAllIgnore(missing)
        }
    }

    suspend fun getSettingsOnce(): AppSettingsEntity = settingsDao.getSettingsOnce() ?: AppSettingsEntity()
    suspend fun updateSettings(transform: (AppSettingsEntity) -> AppSettingsEntity) {
        db.withTransaction {
            val current = settingsDao.getSettingsOnce() ?: AppSettingsEntity()
            settingsDao.upsertSettings(transform(current).copy(updatedAtMillis = System.currentTimeMillis()))
        }
    }

    suspend fun upsertPrayerConfig(config: PrayerConfigEntity) = settingsDao.upsertPrayerConfig(config)
    suspend fun getAllPrayerConfigsOnce(): List<PrayerConfigEntity> = settingsDao.getAllPrayerConfigsOnce()

    // Sunnah Rawatib atomic daily reset & completion tracking
    suspend fun checkSunnahDayRollover(timeZoneId: String) {
        val today = todayIso(timeZoneId)
        db.withTransaction {
            val cur = settingsDao.getSunnahProgressOnce() ?: SunnahRawatibProgressEntity(currentDateIso = today)
            if (cur.currentDateIso != today) {
                val yesterday = yesterdayIso(timeZoneId)
                val keepStreak = cur.lastCompletedDateIso == yesterday
                settingsDao.upsertSunnahProgress(
                    cur.copy(
                        currentDateIso = today,
                        fajrBefore = 0,
                        dhuhrBefore = 0,
                        dhuhrAfter = 0,
                        maghribAfter = 0,
                        ishaAfter = 0,
                        consecutiveCompletedDays = if (keepStreak) cur.consecutiveCompletedDays else 0
                    )
                )
            }
        }
    }

    suspend fun tapSunnahCell(cellKey: String, timeZoneId: String) {
        val today = todayIso(timeZoneId)
        db.withTransaction {
            val cur = settingsDao.getSunnahProgressOnce() ?: SunnahRawatibProgressEntity(currentDateIso = today)
            val prevTotal = cur.dailyTotal
            val updated = when (cellKey) {
                "FAJR_BEFORE" -> cur.copy(fajrBefore = if (cur.fajrBefore >= 2) 0 else 2)
                "DHUHR_BEFORE" -> cur.copy(dhuhrBefore = when (cur.dhuhrBefore) { 0 -> 2; 2 -> 4; else -> 0 })
                "DHUHR_AFTER" -> cur.copy(dhuhrAfter = if (cur.dhuhrAfter >= 2) 0 else 2)
                "MAGHRIB_AFTER" -> cur.copy(maghribAfter = if (cur.maghribAfter >= 2) 0 else 2)
                "ISHA_AFTER" -> cur.copy(ishaAfter = if (cur.ishaAfter >= 2) 0 else 2)
                else -> cur
            }.copy(currentDateIso = today)

            val finalState = if (updated.dailyTotal == 12 && prevTotal < 12 && updated.lastCompletedDateIso != today) {
                val yesterday = yesterdayIso(timeZoneId)
                val newStreak = if (updated.lastCompletedDateIso == yesterday) updated.consecutiveCompletedDays + 1 else 1
                updated.copy(
                    totalCompletedDays = updated.totalCompletedDays + 1,
                    consecutiveCompletedDays = newStreak,
                    lastCompletedDateIso = today
                )
            } else updated
            settingsDao.upsertSunnahProgress(finalState)
        }
    }

    // Salawat daily counter (timezone-aware 00:00 rollover)
    suspend fun checkSalawatDayRollover(timeZoneId: String) {
        val today = todayIso(timeZoneId)
        db.withTransaction {
            val cur = settingsDao.getSettingsOnce() ?: return@withTransaction
            if (cur.salawatDateIso != today) {
                settingsDao.upsertSettings(
                    cur.copy(salawatDailyCount = 0, salawatDateIso = today, updatedAtMillis = System.currentTimeMillis())
                )
            }
        }
    }

    suspend fun incrementSalawat(timeZoneId: String): Int {
        val today = todayIso(timeZoneId)
        return db.withTransaction {
            val cur = settingsDao.getSettingsOnce() ?: AppSettingsEntity()
            val base = if (cur.salawatDateIso == today) cur.salawatDailyCount else 0
            val next = base + 1
            settingsDao.upsertSettings(
                cur.copy(salawatDailyCount = next, salawatDateIso = today, updatedAtMillis = System.currentTimeMillis())
            )
            next
        }
    }

    suspend fun resetSalawatToday(timeZoneId: String) {
        val today = todayIso(timeZoneId)
        db.withTransaction {
            val cur = settingsDao.getSettingsOnce() ?: AppSettingsEntity()
            settingsDao.upsertSettings(
                cur.copy(salawatDailyCount = 0, salawatDateIso = today, updatedAtMillis = System.currentTimeMillis())
            )
        }
    }

    // Dhikr
    fun observeDhikrsByCategory(category: String): Flow<List<DhikrItemEntity>> = dhikrDao.observeByCategory(category)
    suspend fun getDhikrsByCategoryOnce(category: String): List<DhikrItemEntity> = dhikrDao.getByCategoryOnce(category)
    suspend fun getEnabledFloatingDhikrsOnce(): List<DhikrItemEntity> = dhikrDao.getEnabledFloatingDhikrsOnce()
    suspend fun upsertDhikr(item: DhikrItemEntity) = dhikrDao.upsert(item)
    suspend fun updateDhikr(item: DhikrItemEntity) = dhikrDao.update(item)
    suspend fun deleteDhikr(item: DhikrItemEntity) {
        if (item.isUserAdded || item.stableKey.isBlank()) {
            dhikrDao.delete(item)
        } else {
            dhikrDao.markDeleted(item.id)
        }
    }

    suspend fun addUserDhikr(
        categoryKey: String,
        text: String,
        hasRepeatCount: Boolean,
        repeatCount: Int,
        source: String = ""
    ): Long {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return -1L
        val safeTarget = if (hasRepeatCount) repeatCount.coerceAtLeast(1) else 1
        return db.withTransaction {
            val currentItems = dhikrDao.getByCategoryOnce(categoryKey)
            val nextNumber = (currentItems.maxOfOrNull { it.originalNumber } ?: 0) + 1
            val nextSort = (currentItems.maxOfOrNull { it.sortOrder } ?: 0) + 10
            val subSectionKey = if (categoryKey.startsWith("MOSQUE_")) categoryKey else ""
            dhikrDao.upsert(
                DhikrItemEntity(
                    categoryKey = categoryKey,
                    subSectionKey = subSectionKey,
                    stableKey = "USER_${categoryKey}_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}",
                    originalNumber = nextNumber,
                    sortOrder = nextSort,
                    text = trimmed,
                    source = source.trim(),
                    targetCount = safeTarget,
                    remainingCount = safeTarget,
                    completedCount = 0,
                    hasRepeatCount = hasRepeatCount,
                    isCompleted = false,
                    isUserAdded = true,
                    isModifiedByUser = false,
                    isDeleted = false
                )
            )
        }
    }

    suspend fun editDhikrItem(
        id: Long,
        newText: String,
        hasRepeatCount: Boolean,
        repeatCount: Int,
        source: String = ""
    ) {
        val trimmed = newText.trim()
        if (trimmed.isEmpty()) return
        val safeTarget = if (hasRepeatCount) repeatCount.coerceAtLeast(1) else 1
        db.withTransaction {
            val cur = dhikrDao.getById(id) ?: return@withTransaction
            val nextCompleted = if (hasRepeatCount) {
                cur.completedCount.coerceIn(0, safeTarget)
            } else {
                if (cur.isCompleted) 1 else 0
            }
            val nextRemaining = if (hasRepeatCount) {
                (safeTarget - nextCompleted).coerceAtLeast(0)
            } else {
                if (cur.isCompleted) 0 else 1
            }
            val nextIsCompleted = if (hasRepeatCount) nextRemaining == 0 else cur.isCompleted
            dhikrDao.update(
                cur.copy(
                    text = trimmed,
                    source = source.trim(),
                    hasRepeatCount = hasRepeatCount,
                    targetCount = safeTarget,
                    completedCount = nextCompleted,
                    remainingCount = nextRemaining,
                    isCompleted = nextIsCompleted,
                    isModifiedByUser = true
                )
            )
        }
    }

    suspend fun advanceDhikr(item: DhikrItemEntity) {
        db.withTransaction {
            val cur = dhikrDao.getById(item.id) ?: return@withTransaction
            if (cur.isCompleted || cur.isDeleted) return@withTransaction
            if (!cur.hasRepeatCount) {
                dhikrDao.updateProgress(cur.id, completed = 1, remaining = 0, isCompleted = true)
            } else {
                val safeTarget = cur.targetCount.coerceAtLeast(1)
                val nextCompleted = (cur.completedCount + 1).coerceAtMost(safeTarget)
                val nextRemaining = (safeTarget - nextCompleted).coerceAtLeast(0)
                val done = nextRemaining == 0
                dhikrDao.updateProgress(cur.id, completed = nextCompleted, remaining = nextRemaining, isCompleted = done)
            }
        }
    }

    suspend fun decrementDhikr(item: DhikrItemEntity) = advanceDhikr(item)

    suspend fun moveDhikr(categoryKey: String, id: Long, moveUp: Boolean) {
        db.withTransaction {
            val items = dhikrDao.getByCategoryOnce(categoryKey).toMutableList()
            val idx = items.indexOfFirst { it.id == id }
            if (idx == -1) return@withTransaction
            val targetIdx = if (moveUp) idx - 1 else idx + 1
            if (targetIdx !in items.indices) return@withTransaction
            val moved = items.removeAt(idx)
            items.add(targetIdx, moved)
            items.forEachIndexed { index, entry ->
                dhikrDao.updateSortOrder(entry.id, (index + 1) * 10)
            }
        }
    }

    suspend fun resetDhikrCategory(category: String) = dhikrDao.resetCategoryCounts(category)

    // Tasbeeh
    suspend fun upsertTasbeeh(item: TasbeehEntity) = tasbeehDao.upsert(item)
    suspend fun deleteTasbeeh(item: TasbeehEntity) = tasbeehDao.delete(item)
    suspend fun incrementTasbeeh(id: Long, delta: Int) {
        db.withTransaction {
            val cur = tasbeehDao.getById(id) ?: return@withTransaction
            if (delta > 0) {
                val next = cur.currentCount + 1
                if (cur.targetCount > 0 && next >= cur.targetCount) {
                    tasbeehDao.update(
                        cur.copy(currentCount = 0, completedRounds = cur.completedRounds + 1)
                    )
                } else {
                    tasbeehDao.update(cur.copy(currentCount = next))
                }
            } else if (delta < 0 && cur.currentCount > 0) {
                tasbeehDao.update(cur.copy(currentCount = cur.currentCount - 1))
            }
        }
    }
    suspend fun resetTasbeehRound(id: Long) {
        db.withTransaction {
            val cur = tasbeehDao.getById(id) ?: return@withTransaction
            tasbeehDao.update(cur.copy(currentCount = 0))
        }
    }
    suspend fun resetTasbeehAll(id: Long) {
        db.withTransaction {
            val cur = tasbeehDao.getById(id) ?: return@withTransaction
            tasbeehDao.update(cur.copy(currentCount = 0, completedRounds = 0))
        }
    }
    suspend fun applyTasbeehGroupSettings(ids: List<Long>, sound: Boolean, haptic: Boolean, target: Int) {
        if (ids.isNotEmpty()) tasbeehDao.updateGroupSettings(ids, sound, haptic, target)
    }

    // Calendar & Time Blocks
    suspend fun upsertCategory(cat: TimeBlockCategoryEntity) = calendarDao.upsertCategory(cat)
    suspend fun deleteCategory(cat: TimeBlockCategoryEntity) = calendarDao.deleteCategory(cat)
    suspend fun changeBlockColorSingle(event: CalendarEventEntity, colorKey: String) {
        calendarDao.updateEvent(event.copy(colorOverrideKey = colorKey, effectiveColorKey = colorKey))
    }
    suspend fun changeCategoryAndAllBlocksColor(categoryId: Long, colorKey: String) {
        db.withTransaction {
            calendarDao.updateCategoryColor(categoryId, colorKey)
            calendarDao.updateEventsColorForCategory(categoryId, colorKey)
        }
    }
    suspend fun upsertEvent(event: CalendarEventEntity) = calendarDao.upsertEvent(event)
    suspend fun deleteEvent(event: CalendarEventEntity) = calendarDao.deleteEvent(event)
    suspend fun deleteFutureOccurrences(seriesId: String, fromMillis: Long) = calendarDao.deleteFutureOccurrences(seriesId, fromMillis)
    suspend fun updateWholeSeries(event: CalendarEventEntity) {
        val sid = event.recurrenceSeriesId ?: return calendarDao.updateEvent(event).let {}
        calendarDao.updateWholeSeries(sid, event.title, event.description, event.location, event.effectiveColorKey, event.reminderMinutesBefore)
    }

    // Custom Sounds Library (does NOT delete original device files)
    suspend fun upsertCustomSound(sound: CustomSoundEntity): Long = customSoundDao.upsert(sound)
    suspend fun deleteCustomSound(sound: CustomSoundEntity) = customSoundDao.delete(sound)
    suspend fun getAllCustomSoundsOnce(): List<CustomSoundEntity> = customSoundDao.getAllOnce()

    // Transactional 3-scope recurring edit & delete for Calendar events and Time Blocks
    suspend fun applyRecurringEdit(
        originalOccurrence: CalendarEventEntity,
        updated: CalendarEventEntity,
        scope: RecurrenceScope,
        timeZoneId: String
    ) {
        val zone = runCatching { ZoneId.of(timeZoneId) }.getOrDefault(ZoneId.systemDefault())
        val occDateIso = originalOccurrence.exceptionOriginalDateIso?.takeIf { it.isNotBlank() }
            ?: Instant.ofEpochMilli(originalOccurrence.startEpochMillis).atZone(zone).toLocalDate().toString()
        val seriesId = originalOccurrence.recurrenceSeriesId

        db.withTransaction {
            if (seriesId.isNullOrBlank()) {
                calendarDao.upsertEvent(updated)
                return@withTransaction
            }
            when (scope) {
                RecurrenceScope.THIS_ONLY -> {
                    val override = updated.copy(
                        id = if (originalOccurrence.isExceptionOverride) originalOccurrence.id else 0L,
                        recurrenceType = "NONE",
                        recurrenceSeriesId = seriesId,
                        isExceptionOverride = true,
                        exceptionOriginalDateIso = occDateIso,
                        isDeletedOccurrence = false
                    )
                    calendarDao.upsertEvent(override)
                }
                RecurrenceScope.THIS_AND_FUTURE -> {
                    val occDate = runCatching { LocalDate.parse(occDateIso) }
                        .getOrDefault(Instant.ofEpochMilli(originalOccurrence.startEpochMillis).atZone(zone).toLocalDate())
                    val prevDay = occDate.minusDays(1)
                    val master = calendarDao.getSeriesMasterOnce(seriesId)
                    val masterStartDate = master?.let {
                        it.recurrenceStartDateIso?.takeIf { s -> s.isNotBlank() }
                            ?.let { s -> runCatching { LocalDate.parse(s) }.getOrNull() }
                            ?: Instant.ofEpochMilli(it.startEpochMillis).atZone(zone).toLocalDate()
                    }
                    if (master != null && masterStartDate != null && !prevDay.isBefore(masterStartDate)) {
                        val endOfPrevDay = prevDay.atTime(23, 59, 59).atZone(zone).toInstant().toEpochMilli()
                        calendarDao.truncateSeriesEnd(seriesId, prevDay.toString(), endOfPrevDay)
                    } else if (master != null) {
                        calendarDao.deleteEvent(master)
                    }
                    // Delete any materialized overrides/tombstones on or after occDate
                    calendarDao.deleteFutureOccurrences(seriesId, originalOccurrence.startEpochMillis)
                    val newSeriesId = if (updated.recurrenceType != "NONE") UUID.randomUUID().toString() else null
                    calendarDao.upsertEvent(
                        updated.copy(
                            id = 0L,
                            recurrenceSeriesId = newSeriesId,
                            recurrenceStartDateIso = if (updated.recurrenceType != "NONE") occDate.toString() else null,
                            isExceptionOverride = false,
                            exceptionOriginalDateIso = null,
                            isDeletedOccurrence = false
                        )
                    )
                }
                RecurrenceScope.ENTIRE_SERIES -> {
                    val master = calendarDao.getSeriesMasterOnce(seriesId)
                    if (master != null) {
                        val masterStartZdt = Instant.ofEpochMilli(master.startEpochMillis).atZone(zone)
                        val updatedStartZdt = Instant.ofEpochMilli(updated.startEpochMillis).atZone(zone)
                        val updatedDurationMs = (updated.endEpochMillis - updated.startEpochMillis).coerceAtLeast(15L * 60_000L)
                        val preservedStartMs = java.time.ZonedDateTime.of(
                            masterStartZdt.toLocalDate(),
                            updatedStartZdt.toLocalTime(),
                            zone
                        ).toInstant().toEpochMilli()
                        val preservedStartIso = if (updated.recurrenceType != "NONE") {
                            master.recurrenceStartDateIso?.takeIf { it.isNotBlank() }
                                ?: masterStartZdt.toLocalDate().toString()
                        } else null
                        calendarDao.upsertEvent(
                            updated.copy(
                                id = master.id,
                                startEpochMillis = preservedStartMs,
                                endEpochMillis = preservedStartMs + updatedDurationMs,
                                recurrenceStartDateIso = preservedStartIso,
                                recurrenceSeriesId = if (updated.recurrenceType != "NONE") seriesId else null,
                                isExceptionOverride = false,
                                exceptionOriginalDateIso = null,
                                isDeletedOccurrence = false
                            )
                        )
                    } else {
                        calendarDao.upsertEvent(updated)
                    }
                }
            }
        }
    }

    suspend fun applyRecurringDelete(
        occurrence: CalendarEventEntity,
        scope: RecurrenceScope,
        timeZoneId: String
    ) {
        val zone = runCatching { ZoneId.of(timeZoneId) }.getOrDefault(ZoneId.systemDefault())
        val occDateIso = occurrence.exceptionOriginalDateIso?.takeIf { it.isNotBlank() }
            ?: Instant.ofEpochMilli(occurrence.startEpochMillis).atZone(zone).toLocalDate().toString()
        val seriesId = occurrence.recurrenceSeriesId

        db.withTransaction {
            if (seriesId.isNullOrBlank()) {
                calendarDao.deleteEvent(occurrence)
                return@withTransaction
            }
            when (scope) {
                RecurrenceScope.THIS_ONLY -> {
                    if (occurrence.isExceptionOverride) {
                        calendarDao.updateEvent(occurrence.copy(isDeletedOccurrence = true))
                    } else {
                        calendarDao.upsertEvent(
                            occurrence.copy(
                                id = 0L,
                                recurrenceType = "NONE",
                                recurrenceSeriesId = seriesId,
                                isExceptionOverride = false,
                                exceptionOriginalDateIso = occDateIso,
                                isDeletedOccurrence = true
                            )
                        )
                    }
                }
                RecurrenceScope.THIS_AND_FUTURE -> {
                    val occDate = runCatching { LocalDate.parse(occDateIso) }
                        .getOrDefault(Instant.ofEpochMilli(occurrence.startEpochMillis).atZone(zone).toLocalDate())
                    val prevDay = occDate.minusDays(1)
                    val master = calendarDao.getSeriesMasterOnce(seriesId)
                    val masterStartDate = master?.let {
                        it.recurrenceStartDateIso?.takeIf { s -> s.isNotBlank() }
                            ?.let { s -> runCatching { LocalDate.parse(s) }.getOrNull() }
                            ?: Instant.ofEpochMilli(it.startEpochMillis).atZone(zone).toLocalDate()
                    }
                    if (master != null && masterStartDate != null && !prevDay.isBefore(masterStartDate)) {
                        val endOfPrevDay = prevDay.atTime(23, 59, 59).atZone(zone).toInstant().toEpochMilli()
                        calendarDao.truncateSeriesEnd(seriesId, prevDay.toString(), endOfPrevDay)
                        calendarDao.deleteFutureOccurrences(seriesId, occurrence.startEpochMillis)
                    } else {
                        calendarDao.deleteWholeSeries(seriesId)
                    }
                }
                RecurrenceScope.ENTIRE_SERIES -> {
                    calendarDao.deleteWholeSeries(seriesId)
                }
            }
        }
    }

    // Tasks & Notes
    suspend fun upsertTask(task: TaskEntity) = calendarDao.upsertTask(task)
    suspend fun deleteTask(task: TaskEntity) = calendarDao.deleteTask(task)
    suspend fun upsertNote(note: NoteEntity) = calendarDao.upsertNote(note)
    suspend fun deleteNote(note: NoteEntity) = calendarDao.deleteNote(note)

    // Occasions
    suspend fun upsertOccasion(item: OccasionEntity) = lifeDao.upsertOccasion(item)
    suspend fun deleteOccasion(item: OccasionEntity) = lifeDao.deleteOccasion(item)

    // Medications
    suspend fun upsertPerson(person: MedicationPersonEntity) = lifeDao.upsertPerson(person)
    suspend fun deletePerson(person: MedicationPersonEntity) = lifeDao.deletePerson(person)
    suspend fun upsertMedication(med: MedicationEntity) = lifeDao.upsertMedication(med)
    suspend fun deleteMedication(med: MedicationEntity) = lifeDao.deleteMedication(med)
    suspend fun recordDoseAction(log: MedicationDoseLogEntity, newStatus: String) {
        db.withTransaction {
            val med = lifeDao.getMedicationOnce(log.medicationId)
            if (med == null || med.historyEnabled || newStatus == "PENDING" || newStatus == "SNOOZED") {
                lifeDao.upsertDoseLog(log.copy(status = newStatus, recordedAtMillis = System.currentTimeMillis()))
            } else {
                lifeDao.upsertDoseLog(log.copy(status = newStatus, recordedAtMillis = System.currentTimeMillis()))
            }
            if (newStatus == "TAKEN" && med != null && med.stockEnabled && med.currentStock > 0) {
                lifeDao.updateMedication(med.copy(currentStock = med.currentStock - 1))
            }
        }
    }

    // Financial Obligations
    suspend fun saveObligationWithInstallments(
        obligation: FinancialObligationEntity,
        installments: List<FinancialInstallmentEntity>
    ): Long {
        return db.withTransaction {
            val id = lifeDao.upsertObligation(obligation)
            val realId = if (obligation.id == 0L) id else obligation.id
            lifeDao.deleteInstallmentsFor(realId)
            if (installments.isNotEmpty()) {
                lifeDao.insertInstallments(installments.map { it.copy(obligationId = realId) })
            }
            realId
        }
    }

    suspend fun recordPartialPayment(obligationId: Long, amount: Double, method: String, notes: String) {
        db.withTransaction {
            val ob = lifeDao.getObligationOnce(obligationId) ?: return@withTransaction
            lifeDao.insertPayment(
                FinancialPaymentEntity(
                    obligationId = obligationId,
                    amount = amount,
                    paidAtMillis = System.currentTimeMillis(),
                    method = method,
                    notes = notes
                )
            )
            val newPaid = (ob.paidAmount + amount).coerceAtMost(ob.totalAmount)
            val settled = newPaid >= ob.totalAmount - 0.001
            lifeDao.updateObligation(ob.copy(paidAmount = newPaid, isSettled = settled))
        }
    }

    fun observePaymentsFor(obligationId: Long): Flow<List<FinancialPaymentEntity>> = lifeDao.observePaymentsFor(obligationId)
    suspend fun deleteObligation(item: FinancialObligationEntity) = lifeDao.deleteObligation(item)

    // Study
    suspend fun upsertStudyEvent(item: StudyEventEntity) = lifeDao.upsertStudyEvent(item)
    suspend fun deleteStudyEvent(item: StudyEventEntity) = lifeDao.deleteStudyEvent(item)

    companion object {
        fun todayIso(timeZoneId: String): String {
            val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
            sdf.timeZone = TimeZone.getTimeZone(timeZoneId)
            return sdf.format(Date())
        }

        fun yesterdayIso(timeZoneId: String): String {
            val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
            sdf.timeZone = TimeZone.getTimeZone(timeZoneId)
            return sdf.format(Date(System.currentTimeMillis() - 86_400_000L))
        }
    }
}
