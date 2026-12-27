package com.example.data.local

import androidx.room.withTransaction
import kotlinx.coroutines.flow.Flow
import java.util.Calendar
import java.util.TimeZone

/**
 * Extended offline repository handling GeoNames search, Study (6 subsections),
 * Travel & Trips, Notes workspace, Tasks workspace, Sakinah, Notification Groups,
 * Backups, Trash management, and 3-level Reset.
 */
class MawaqeetExtendedRepository(
    private val db: MawaqeetDatabase,
    private val geoNamesStore: GeoNamesStore
) {
    private val geoDao = geoNamesStore
    private val studyDao = db.studyDao()
    private val travelDao = db.travelDao()
    private val notesExtDao = db.notesExtendedDao()
    private val tasksExtDao = db.tasksExtendedDao()
    private val sakinahDao = db.sakinahDao()
    private val sysDao = db.systemMetaDao()
    private val calDao = db.calendarDao()
    private val settingsDao = db.settingsDao()
    private val occasionAttDao = db.occasionAttachmentDao()
    private val ballighooDao = db.ballighooDao()

    // Streams
    val studySubjectsFlow: Flow<List<StudySubjectEntity>> = studyDao.observeSubjects()
    val studyItemsFlow: Flow<List<StudyItemEntity>> = studyDao.observeItems()
    val studyCrossRefsFlow: Flow<List<StudySubjectCrossRef>> = studyDao.observeCrossRefs()
    val studyStatHistoryFlow: Flow<List<StudyStatHistoryEntity>> = studyDao.observeStatHistory()

    val tripsFlow: Flow<List<TripEntity>> = travelDao.observeTrips()
    val trashedTripsFlow: Flow<List<TripEntity>> = travelDao.observeTrashedTrips()
    val tripStopsFlow: Flow<List<TripStopEntity>> = travelDao.observeAllStops()
    val tripBookingsFlow: Flow<List<TripBookingEntity>> = travelDao.observeAllBookings()
    val tripTravelersFlow: Flow<List<TripTravelerEntity>> = travelDao.observeAllTravelers()
    val tripAttachmentsFlow: Flow<List<TripAttachmentEntity>> = travelDao.observeAllAttachments()
    val tripRemindersFlow: Flow<List<TripReminderEntity>> = travelDao.observeAllReminders()

    val noteFoldersFlow: Flow<List<NoteFolderEntity>> = notesExtDao.observeFolders()
    val noteFolderRefsFlow: Flow<List<NoteFolderCrossRef>> = notesExtDao.observeFolderRefs()
    val noteLabelsFlow: Flow<List<NoteLabelEntity>> = notesExtDao.observeLabels()
    val noteLabelRefsFlow: Flow<List<NoteLabelCrossRef>> = notesExtDao.observeLabelRefs()
    val noteAttachmentsFlow: Flow<List<NoteAttachmentEntity>> = notesExtDao.observeAttachments()

    val taskFoldersFlow: Flow<List<TaskFolderEntity>> = tasksExtDao.observeFolders()
    val taskCategoriesFlow: Flow<List<TaskCategoryEntity>> = tasksExtDao.observeCategories()
    val taskCategoryRefsFlow: Flow<List<TaskCategoryCrossRef>> = tasksExtDao.observeCategoryRefs()
    val taskProjectsFlow: Flow<List<TaskProjectEntity>> = tasksExtDao.observeProjects()
    val taskHistoryFlow: Flow<List<TaskHistoryEntity>> = tasksExtDao.observeHistory()

    val sakinahAppListsFlow: Flow<List<SakinahAppListEntity>> = sakinahDao.observeAppLists()
    val sakinahPresetsFlow: Flow<List<SakinahPresetEntity>> = sakinahDao.observePresets()
    val sakinahSchedulesFlow: Flow<List<SakinahScheduleEntity>> = sakinahDao.observeSchedules()
    val sakinahSessionsFlow: Flow<List<SakinahActiveSessionEntity>> = sakinahDao.observeSessions()
    val sakinahGeofencesFlow: Flow<List<SakinahGeofenceEntity>> = sakinahDao.observeGeofences()
    val sakinahGeofenceLogsFlow: Flow<List<SakinahGeofenceLogEntity>> = sakinahDao.observeGeofenceLogs()
    val sakinahDailyLimitsFlow: Flow<List<SakinahDailyLimitEntity>> = sakinahDao.observeDailyLimits()

    val notificationGroupsFlow: Flow<List<NotificationGroupEntity>> = sysDao.observeNotificationGroups()
    val backupsFlow: Flow<List<BackupMetadataEntity>> = sysDao.observeBackups()
    val occasionAttachmentsFlow: Flow<List<OccasionAttachmentEntity>> = occasionAttDao.observeAll()
    val ballighooItemsFlow: Flow<List<BallighooItemEntity>> = ballighooDao.observeAll()

    suspend fun ensureDefaults() {
        val defaultGroups = listOf(
            NotificationGroupEntity("PRAYER", "الصلاة والأذان"),
            NotificationGroupEntity("ADHKAR", "الأذكار وواذكروا الله"),
            NotificationGroupEntity("APPOINTMENTS", "المواعيد العادية"),
            NotificationGroupEntity("OCCASIONS", "المناسبات"),
            NotificationGroupEntity("MEDICATION", "الأدوية والجرعات"),
            NotificationGroupEntity("FINANCIAL", "الالتزامات المالية"),
            NotificationGroupEntity("STUDY", "الدراسة والاختبارات"),
            NotificationGroupEntity("TRAVEL", "السفر والرحلات"),
            NotificationGroupEntity("TASKS", "المهام"),
            NotificationGroupEntity("SAKINAH", "سكينة والتركيز")
        )
        sysDao.insertDefaultGroupsIgnore(defaultGroups)
        // Seed only authentic universal short adhkar words already approved in the base app;
        // zero fabricated verses, hadith, or scholarly attributions.
        if (ballighooDao.count() == 0) {
            val baseItems = listOf(
                BallighooItemEntity(text = "سبحان الله وبحمده، سبحان الله العظيم", sourceLabel = "ذكر مأثور عام", sortOrder = 0),
                BallighooItemEntity(text = "لا إله إلا الله وحده لا شريك له، له الملك وله الحمد وهو على كل شيء قدير", sourceLabel = "ذكر مأثور عام", sortOrder = 1),
                BallighooItemEntity(text = "لا حول ولا قوة إلا بالله", sourceLabel = "ذكر مأثور عام", sortOrder = 2),
                BallighooItemEntity(text = "أستغفر الله العظيم وأتوب إليه", sourceLabel = "استغفار عام", sortOrder = 3),
                BallighooItemEntity(text = "سبحان الله، والحمد لله، ولا إله إلا الله، والله أكبر", sourceLabel = "الباقيات الصالحات", sortOrder = 4)
            )
            ballighooDao.insertAllIgnore(baseItems)
        }
    }

    suspend fun runDailyMaintenance(timeZoneId: String) {
        val today = MawaqeetRepository.todayIso(timeZoneId)
        val now = System.currentTimeMillis()
        // Auto-purge 30-day expired notes Trash
        notesExtDao.purgeExpiredTrash(now - 30L * 86_400_000L)
        // Auto-clean 7-day geofence logs
        sakinahDao.purgeOldGeofenceLogs(now - 7L * 86_400_000L)
        // Midnight reset for Sakinah daily usage limits
        sakinahDao.resetDailyLimitsForNewDay(today)
        // Apply overdue tasks policy (ONLY move if user explicitly opted into AUTO_MOVE_NEXT_DAY)
        val s = settingsDao.getSettingsOnce()
        if (s?.tasksOverduePolicy == "AUTO_MOVE_NEXT_DAY") {
            tasksExtDao.moveOverdueTasksToDate(today, today)
        }
        // Apply calendar past retention policy ONLY if AUTO_DELETE
        if (s?.calendarPastRetentionMode == "AUTO_DELETE" && (s.calendarPastRetentionDays > 0)) {
            val cutoff = now - s.calendarPastRetentionDays.toLong() * 86_400_000L
            calDao.getAllEventsOnce()
                .filter { it.recurrenceType == "NONE" && it.endEpochMillis < cutoff }
                .forEach { calDao.deleteEvent(it) }
        }
    }

    // ==================== GEONAMES OFFLINE SEARCH ====================
    suspend fun ensureGeoNamesReady() = geoNamesStore.ensureReady()

    suspend fun searchGeoPlaces(query: String, limit: Int = 50): List<GeoPlaceEntity> {
        geoNamesStore.ensureReady()
        val q = query.trim()
        if (q.isEmpty()) return geoDao.topPlaces(limit)

        val variants = ArabicSearchNormalizer.buildQueryVariants(q)
        val normQuery = ArabicSearchNormalizer.normalize(q)
        val collected = LinkedHashMap<Long, GeoPlaceEntity>()

        // Fast indexed prefix search first across spelling variants
        for (variant in variants) {
            if (collected.size >= limit * 2) break
            geoDao.searchByPrefix(variant, limit).forEach { collected.putIfAbsent(it.geoNameId, it) }
        }

        // Broad search across alternateNames (Arabic names like القاهرة / الإسكندرية / لندن),
        // countryName, and admin1 whenever prefix results are sparse or query contains Arabic script.
        val hasArabic = q.any { it in '\u0600'..'\u06FF' }
        if (collected.size < 12 || hasArabic) {
            for (variant in variants) {
                if (collected.size >= limit * 3) break
                geoDao.searchBroad(variant, limit).forEach { collected.putIfAbsent(it.geoNameId, it) }
            }
        }

        return collected.values
            .sortedWith(
                compareByDescending<GeoPlaceEntity> { ArabicSearchNormalizer.rankScore(it, normQuery) }
                    .thenByDescending { it.population }
            )
            .take(limit)
    }

    suspend fun findNearestGeoPlace(lat: Double, lon: Double): GeoPlaceEntity? {
        geoNamesStore.ensureReady()
        if (!lat.isFinite() || !lon.isFinite() || lat !in -90.0..90.0) return null

        // Expand the search box only until a nearby populated place is found. Never return an
        // unrelated high-population city elsewhere in the world as a fake GPS match.
        val latitudeRadii = listOf(0.5, 1.0, 3.0, 10.0)
        val cosLatitude = kotlin.math.abs(kotlin.math.cos(Math.toRadians(lat))).coerceAtLeast(0.000001)
        val maximumAcceptedDistanceKm = 100.0

        for (radius in latitudeRadii) {
            val minLat = (lat - radius).coerceAtLeast(-90.0)
            val maxLat = (lat + radius).coerceAtMost(90.0)
            val longitudeRadius = (radius / cosLatitude).coerceAtMost(180.0)
            fun normalizeLongitude(value: Double): Double {
                var normalized = (value + 180.0) % 360.0
                if (normalized < 0.0) normalized += 360.0
                return normalized - 180.0
            }
            val minLon = if (longitudeRadius >= 180.0) -180.0 else normalizeLongitude(lon - longitudeRadius)
            val maxLon = if (longitudeRadius >= 180.0) 180.0 else normalizeLongitude(lon + longitudeRadius)

            val candidates = geoDao.findNearestCandidates(
                lat = lat,
                lon = lon,
                minLat = minLat,
                maxLat = maxLat,
                minLon = minLon,
                maxLon = maxLon,
                longitudeScale = cosLatitude
            )
            if (candidates.isNotEmpty()) {
                fun distanceKm(place: GeoPlaceEntity): Double {
                    val earthRadiusKm = 6_371.0088
                    val lat1 = Math.toRadians(lat)
                    val lat2 = Math.toRadians(place.latitude)
                    val deltaLat = Math.toRadians(place.latitude - lat)
                    val deltaLon = Math.toRadians(place.longitude - lon)
                    val sinLat = kotlin.math.sin(deltaLat / 2.0)
                    val sinLon = kotlin.math.sin(deltaLon / 2.0)
                    val a = (sinLat * sinLat +
                        kotlin.math.cos(lat1) * kotlin.math.cos(lat2) * sinLon * sinLon)
                        .coerceIn(0.0, 1.0)
                    return earthRadiusKm * 2.0 * kotlin.math.atan2(
                        kotlin.math.sqrt(a),
                        kotlin.math.sqrt(1.0 - a)
                    )
                }
                val nearest = candidates.minByOrNull(::distanceKm)
                if (nearest != null && distanceKm(nearest) <= maximumAcceptedDistanceKm) {
                    return nearest
                }
                // A result outside the acceptable radius is not a valid GPS city match. Expand
                // the candidate box, and ultimately return null rather than inventing a city.
            }
        }
        return null
    }

    suspend fun geoPlaceCount(): Int = geoDao.countPlaces()
    suspend fun geoCountryCount(): Int = geoDao.countCountries()
    suspend fun geoNonCapitalCount(): Int = geoDao.countNonCapitals()

    // ==================== STUDY (BIDIRECTIONAL CALENDAR SYNC) ====================
    suspend fun upsertSubject(subject: StudySubjectEntity): Long = studyDao.upsertSubject(subject)

    suspend fun deleteSubject(subject: StudySubjectEntity, deleteLinkedItems: Boolean) {
        db.withTransaction {
            val linkedIds = studyDao.getItemIdsForSubject(subject.id)
            studyDao.clearLinksForSubject(subject.id)
            if (deleteLinkedItems && linkedIds.isNotEmpty()) {
                val all = studyDao.getItemsOnce().filter { it.id in linkedIds }
                all.forEach { item ->
                    item.calendarEventId?.let { cid ->
                        calDao.getAllEventsOnce().firstOrNull { it.id == cid }?.let { calDao.deleteEvent(it) }
                    }
                }
                studyDao.deleteItemsByIds(linkedIds)
            }
            studyDao.deleteSubject(subject)
        }
    }

    suspend fun upsertStudyItemWithCalendar(item: StudyItemEntity, subjectIds: List<Long>): Long {
        return db.withTransaction {
            val calSourceType = when (item.itemType) {
                "EXAM" -> "EXAM"
                "ASSIGNMENT" -> "ASSIGNMENT"
                "SESSION" -> "STUDY_SESSION"
                "PROJECT" -> "PROJECT"
                else -> "LESSON"
            }
            val calEventId = calDao.upsertEvent(
                CalendarEventEntity(
                    id = item.calendarEventId ?: 0L,
                    title = item.title,
                    description = item.description,
                    location = item.location,
                    startEpochMillis = item.startEpochMillis,
                    endEpochMillis = item.endEpochMillis.coerceAtLeast(item.startEpochMillis + 30 * 60_000L),
                    isTimeBlock = (item.itemType == "LESSON" || item.itemType == "SESSION"),
                    effectiveColorKey = item.colorKey,
                    sourceType = calSourceType,
                    sourceId = item.id.takeIf { it > 0L },
                    sakinahSessionId = item.sakinahPresetId
                )
            )
            val savedId = studyDao.upsertItem(item.copy(calendarEventId = calEventId))
            val realId = if (item.id == 0L) savedId else item.id
            // Keep canonical sourceId synced
            calDao.getAllEventsOnce().firstOrNull { it.id == calEventId }?.let { ev ->
                if (ev.sourceId != realId) calDao.updateEvent(ev.copy(sourceId = realId))
            }
            studyDao.clearLinksForItem(realId)
            if (subjectIds.isNotEmpty()) {
                studyDao.insertCrossRefs(subjectIds.distinct().map { StudySubjectCrossRef(realId, it) })
            }
            if (item.status == "COMPLETED") {
                val mins = ((item.endEpochMillis - item.startEpochMillis) / 60_000L).toInt().coerceAtLeast(0)
                studyDao.insertStatHistory(
                    StudyStatHistoryEntity(
                        itemType = item.itemType,
                        titleSnapshot = item.title,
                        durationMinutes = mins,
                        status = item.status,
                        scoreValue = item.scoreText.toDoubleOrNull()
                    )
                )
            }
            realId
        }
    }

    suspend fun deleteStudyItem(item: StudyItemEntity, deleteStatsHistory: Boolean) {
        db.withTransaction {
            item.calendarEventId?.let { cid ->
                calDao.getAllEventsOnce().firstOrNull { it.id == cid }?.let { calDao.deleteEvent(it) }
            }
            studyDao.clearLinksForItem(item.id)
            if (deleteStatsHistory) {
                studyDao.deleteStatHistoryMatching(item.title, item.itemType)
            }
            studyDao.deleteItem(item)
        }
    }

    // ==================== TRAVEL & TRIPS ====================
    suspend fun upsertTripWithCalendar(trip: TripEntity): Long {
        return db.withTransaction {
            val calId = calDao.upsertEvent(
                CalendarEventEntity(
                    id = trip.calendarEventId ?: 0L,
                    title = "رحلة: ${trip.title}",
                    description = trip.notes,
                    location = trip.destination,
                    startEpochMillis = trip.startEpochMillis,
                    endEpochMillis = trip.endEpochMillis.coerceAtLeast(trip.startEpochMillis + 3_600_000L),
                    isTimeBlock = false,
                    effectiveColorKey = "PETROL_BLUE",
                    sourceType = "TRIP",
                    sourceId = trip.id.takeIf { it > 0L }
                )
            )
            val savedId = travelDao.upsertTrip(trip.copy(calendarEventId = calId))
            val realId = if (trip.id == 0L) savedId else trip.id
            calDao.getAllEventsOnce().firstOrNull { it.id == calId }?.let { ev ->
                if (ev.sourceId != realId) calDao.updateEvent(ev.copy(sourceId = realId))
            }
            realId
        }
    }

    suspend fun deleteTrip(trip: TripEntity, deleteLinkedTasks: Boolean, softTrash: Boolean = true) {
        db.withTransaction {
            if (softTrash) {
                travelDao.upsertTrip(trip.copy(trashDeletedAtMillis = System.currentTimeMillis()))
            } else {
                trip.calendarEventId?.let { cid ->
                    calDao.getAllEventsOnce().firstOrNull { it.id == cid }?.let { calDao.deleteEvent(it) }
                }
                travelDao.deleteTrip(trip)
            }
            if (deleteLinkedTasks) {
                val now = System.currentTimeMillis()
                db.openHelper.writableDatabase.execSQL(
                    "UPDATE tasks SET trashDeletedAtMillis = ? WHERE linkedTripId = ?",
                    arrayOf(now, trip.id)
                )
            }
        }
    }

    suspend fun restoreTrip(trip: TripEntity, restoreLinkedTasks: Boolean) {
        db.withTransaction {
            travelDao.upsertTrip(trip.copy(trashDeletedAtMillis = null))
            if (restoreLinkedTasks) {
                db.openHelper.writableDatabase.execSQL(
                    "UPDATE tasks SET trashDeletedAtMillis = NULL WHERE linkedTripId = ?",
                    arrayOf(trip.id)
                )
            }
        }
    }

    suspend fun upsertTripStop(stop: TripStopEntity) = travelDao.upsertStop(stop)
    suspend fun deleteTripStop(stop: TripStopEntity) = travelDao.deleteStop(stop)
    suspend fun upsertTripBooking(b: TripBookingEntity) = travelDao.upsertBooking(b)
    suspend fun deleteTripBooking(b: TripBookingEntity) = travelDao.deleteBooking(b)
    suspend fun upsertTripTraveler(t: TripTravelerEntity) = travelDao.upsertTraveler(t)
    suspend fun deleteTripTraveler(t: TripTravelerEntity) = travelDao.deleteTraveler(t)
    suspend fun upsertTripAttachment(a: TripAttachmentEntity) = travelDao.upsertAttachment(a)
    suspend fun deleteTripAttachment(a: TripAttachmentEntity) = travelDao.deleteAttachment(a)
    suspend fun upsertTripReminder(r: TripReminderEntity) = travelDao.upsertReminder(r)
    suspend fun deleteTripReminder(r: TripReminderEntity) = travelDao.deleteReminder(r)

    // ==================== NOTES EXTENSIONS ====================
    suspend fun upsertNoteFolder(f: NoteFolderEntity) = notesExtDao.upsertFolder(f)
    suspend fun deleteNoteFolder(folder: NoteFolderEntity, trashNotesInside: Boolean) {
        db.withTransaction {
            val noteIds = notesExtDao.getNoteIdsInFolder(folder.id)
            notesExtDao.clearRefsForFolder(folder.id)
            if (trashNotesInside && noteIds.isNotEmpty()) {
                notesExtDao.moveNotesToTrash(noteIds, System.currentTimeMillis())
            }
            notesExtDao.deleteFolder(folder)
        }
    }
    suspend fun toggleNoteFolder(noteId: Long, folderId: Long, add: Boolean) {
        if (add) notesExtDao.insertFolderRef(NoteFolderCrossRef(noteId, folderId))
        else notesExtDao.removeFolderRef(noteId, folderId)
    }
    suspend fun upsertNoteLabel(l: NoteLabelEntity) = notesExtDao.upsertLabel(l)
    suspend fun deleteNoteLabel(l: NoteLabelEntity) = notesExtDao.deleteLabel(l)
    suspend fun toggleNoteLabel(noteId: Long, labelId: Long, add: Boolean) {
        if (add) notesExtDao.insertLabelRef(NoteLabelCrossRef(noteId, labelId))
        else notesExtDao.removeLabelRef(noteId, labelId)
    }
    suspend fun upsertNoteAttachment(a: NoteAttachmentEntity) = notesExtDao.upsertAttachment(a)
    suspend fun deleteNoteAttachment(a: NoteAttachmentEntity) = notesExtDao.deleteAttachment(a)
    suspend fun trashNotes(ids: List<Long>) { if (ids.isNotEmpty()) notesExtDao.moveNotesToTrash(ids, System.currentTimeMillis()) }
    suspend fun restoreNotes(ids: List<Long>) { if (ids.isNotEmpty()) notesExtDao.restoreNotesFromTrash(ids) }

    // ==================== TASKS EXTENSIONS (3-OPTION PARENT DELETE) ====================
    suspend fun upsertTaskFolder(f: TaskFolderEntity) = tasksExtDao.upsertFolder(f)
    suspend fun upsertTaskCategory(c: TaskCategoryEntity) = tasksExtDao.upsertCategory(c)
    suspend fun upsertTaskProject(p: TaskProjectEntity) = tasksExtDao.upsertProject(p)
    suspend fun logTaskHistory(taskId: Long, title: String, action: String, details: String = "") {
        tasksExtDao.insertHistory(TaskHistoryEntity(taskId = taskId, titleSnapshot = title, action = action, details = details))
    }

    /**
     * Delete parent task with the 3 approved user choices:
     * - "PROMOTE": move children up 1 level to parent's parentTaskId
     * - "INDEPENDENT": detach children (parentTaskId = null)
     * - "DELETE_ALL": recursively move/delete descendants
     */
    suspend fun deleteParentTask(task: TaskEntity, policy: String, softTrash: Boolean = true) {
        db.withTransaction {
            val now = System.currentTimeMillis()
            when (policy) {
                "PROMOTE" -> tasksExtDao.reparentChildren(task.id, task.parentTaskId)
                "INDEPENDENT" -> tasksExtDao.reparentChildren(task.id, null)
                "DELETE_ALL" -> {
                    val queue = ArrayDeque<Long>()
                    queue.addAll(tasksExtDao.getChildrenOnce(task.id).map { it.id })
                    while (queue.isNotEmpty()) {
                        val cid = queue.removeFirst()
                        queue.addAll(tasksExtDao.getChildrenOnce(cid).map { it.id })
                        if (softTrash) tasksExtDao.trashTask(cid, now)
                        else tasksExtDao.getTaskByIdOnce(cid)?.let { calDao.deleteTask(it) }
                    }
                }
            }
            if (softTrash) tasksExtDao.trashTask(task.id, now) else calDao.deleteTask(task)
        }
    }

    suspend fun restoreTask(task: TaskEntity) = tasksExtDao.restoreTask(task.id)

    // ==================== SAKINAH ====================
    suspend fun upsertSakinahAppEntry(item: SakinahAppListEntity) = sakinahDao.upsertAppListEntry(item)
    suspend fun deleteSakinahAppEntry(item: SakinahAppListEntity) = sakinahDao.deleteAppListEntry(item)
    suspend fun upsertSakinahPreset(preset: SakinahPresetEntity) = sakinahDao.upsertPreset(preset)
    suspend fun deleteSakinahPreset(preset: SakinahPresetEntity) = sakinahDao.deletePreset(preset)
    suspend fun upsertSakinahSchedule(sched: SakinahScheduleEntity) = sakinahDao.upsertSchedule(sched)
    suspend fun deleteSakinahSchedule(sched: SakinahScheduleEntity) = sakinahDao.deleteSchedule(sched)
    suspend fun startSakinahSession(session: SakinahActiveSessionEntity): Long = sakinahDao.upsertSession(session)
    suspend fun stopSakinahSession(id: Long, reason: String) = sakinahDao.finishSession(id, reason, System.currentTimeMillis())
    suspend fun upsertSakinahGeofence(g: SakinahGeofenceEntity) = sakinahDao.upsertGeofence(g)
    suspend fun deleteSakinahGeofence(g: SakinahGeofenceEntity) = sakinahDao.deleteGeofence(g)
    suspend fun logGeofenceEvent(gId: Long, name: String, type: String, details: String = "") {
        sakinahDao.insertGeofenceLog(SakinahGeofenceLogEntity(geofenceId = gId, geofenceName = name, eventType = type, details = details))
    }
    suspend fun upsertDailyLimit(limit: SakinahDailyLimitEntity) = sakinahDao.upsertDailyLimit(limit)
    suspend fun deleteDailyLimit(limit: SakinahDailyLimitEntity) = sakinahDao.deleteDailyLimit(limit)

    // ==================== NOTIFICATION GROUPS, OCCASIONS & BALLIGHOO ====================
    suspend fun upsertNotificationGroup(group: NotificationGroupEntity) = sysDao.upsertNotificationGroup(group)
    suspend fun recordBackupMetadata(meta: BackupMetadataEntity) = sysDao.insertBackup(meta)
    suspend fun upsertOccasionAttachment(att: OccasionAttachmentEntity) = occasionAttDao.upsert(att)
    suspend fun deleteOccasionAttachment(att: OccasionAttachmentEntity) = occasionAttDao.delete(att)
    suspend fun getOccasionAttachmentsOnce(occasionId: Long): List<OccasionAttachmentEntity> =
        occasionAttDao.getForOccasionOnce(occasionId)
    suspend fun deleteAllAttachmentsForOccasion(occasionId: Long) = occasionAttDao.deleteAllForOccasion(occasionId)
    suspend fun upsertBallighooItem(item: BallighooItemEntity) = ballighooDao.upsert(item)
    suspend fun deleteBallighooItem(item: BallighooItemEntity) = ballighooDao.delete(item)

    // ==================== 3-LEVEL RESET (ALWAYS PRESERVES EXTERNAL BACKUPS) ====================
    suspend fun resetSettingsOnlyKeepingData() {
        db.withTransaction {
            val cur = settingsDao.getSettingsOnce() ?: AppSettingsEntity()
            settingsDao.upsertSettings(
                AppSettingsEntity(
                    onboardingCompleted = cur.onboardingCompleted,
                    onboardingStep = cur.onboardingStep,
                    cityNameAr = cur.cityNameAr,
                    cityNameEn = cur.cityNameEn,
                    countryNameAr = cur.countryNameAr,
                    countryNameEn = cur.countryNameEn,
                    adminRegion = cur.adminRegion,
                    geoNameId = cur.geoNameId,
                    latitude = cur.latitude,
                    longitude = cur.longitude,
                    locationSelected = cur.locationSelected,
                    timeZoneId = cur.timeZoneId
                )
            )
        }
    }

    suspend fun fullResetPreservingGeoNamesAndExternalBackups() {
        db.withTransaction {
            val tables = listOf(
                "calendar_events", "time_block_categories", "tasks", "task_folders",
                "task_categories", "task_category_cross_ref", "task_projects", "task_history",
                "notes", "note_folders", "note_folder_cross_ref", "note_labels", "note_label_cross_ref", "note_attachments",
                "occasions", "occasion_attachments", "medication_people", "medications", "medication_doses",
                "financial_obligations", "financial_installments", "financial_payments",
                "study_events", "study_subjects", "study_items", "study_subject_cross_ref", "study_stat_history",
                "trips", "trip_stops", "trip_bookings", "trip_travelers", "trip_attachments", "trip_reminders",
                "sakinah_app_lists", "sakinah_presets", "sakinah_schedules", "sakinah_active_sessions",
                "sakinah_geofences", "sakinah_geofence_logs", "sakinah_daily_limits",
                "tasbeeh_items", "dhikr_items", "ballighoo_items", "notification_groups"
            )
            val sdb = db.openHelper.writableDatabase
            tables.forEach { sdb.execSQL("DELETE FROM $it") }
            settingsDao.upsertSettings(AppSettingsEntity())
        }
    }

    companion object {
        /** Detects overlap between two weekly minute-of-day Sakinah schedules. */
        fun schedulesOverlap(a: SakinahScheduleEntity, b: SakinahScheduleEntity): Boolean {
            if (a.id == b.id && a.id != 0L) return false
            if (a.isPaused || b.isPaused) return false
            val daysA = a.weekdaysCsv.split(',').filter { it.isNotBlank() }.toSet()
            val daysB = b.weekdaysCsv.split(',').filter { it.isNotBlank() }.toSet()
            if (daysA.intersect(daysB).isEmpty()) return false
            return a.startMinutesOfDay < b.endMinutesOfDay && b.startMinutesOfDay < a.endMinutesOfDay
        }

        /** Returns true if assigning [newParentId] as the parent of [taskId] would create a cycle. */
        fun wouldCreateTaskCycle(tasks: List<TaskEntity>, taskId: Long, newParentId: Long?): Boolean {
            if (newParentId == null) return false
            if (taskId == 0L) return false
            if (newParentId == taskId) return true
            val parentById = tasks.associate { it.id to it.parentTaskId }
            var current: Long? = newParentId
            val visited = HashSet<Long>()
            while (current != null) {
                if (current == taskId) return true
                if (!visited.add(current)) return true // already cyclic
                current = parentById[current]
            }
            return false
        }

        /** Next 00:00 midnight timestamp in the app's configured timezone. */
        fun nextMidnightMillis(nowMillis: Long, timeZoneId: String): Long {
            val c = Calendar.getInstance(TimeZone.getTimeZone(timeZoneId)).apply {
                timeInMillis = nowMillis
                add(Calendar.DAY_OF_MONTH, 1)
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            return c.timeInMillis
        }
    }
}
