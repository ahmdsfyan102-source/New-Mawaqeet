package com.example.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface StudyDao {
    @Query("SELECT * FROM study_subjects ORDER BY name ASC")
    fun observeSubjects(): Flow<List<StudySubjectEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSubject(item: StudySubjectEntity): Long

    @Delete
    suspend fun deleteSubject(item: StudySubjectEntity)

    @Query("SELECT * FROM study_items ORDER BY startEpochMillis ASC")
    fun observeItems(): Flow<List<StudyItemEntity>>

    @Query("SELECT * FROM study_items")
    suspend fun getItemsOnce(): List<StudyItemEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertItem(item: StudyItemEntity): Long

    @Delete
    suspend fun deleteItem(item: StudyItemEntity)

    @Query("SELECT * FROM study_subject_cross_ref")
    fun observeCrossRefs(): Flow<List<StudySubjectCrossRef>>

    @Query("DELETE FROM study_subject_cross_ref WHERE studyItemId = :itemId")
    suspend fun clearLinksForItem(itemId: Long)

    @Query("DELETE FROM study_subject_cross_ref WHERE subjectId = :subjectId")
    suspend fun clearLinksForSubject(subjectId: Long)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertCrossRefs(refs: List<StudySubjectCrossRef>)

    @Query("SELECT studyItemId FROM study_subject_cross_ref WHERE subjectId = :subjectId")
    suspend fun getItemIdsForSubject(subjectId: Long): List<Long>

    @Query("DELETE FROM study_items WHERE id IN (:ids)")
    suspend fun deleteItemsByIds(ids: List<Long>)

    @Query("SELECT * FROM study_stat_history ORDER BY recordedAtMillis DESC")
    fun observeStatHistory(): Flow<List<StudyStatHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertStatHistory(stat: StudyStatHistoryEntity): Long

    @Query("DELETE FROM study_stat_history WHERE titleSnapshot = :title AND itemType = :type")
    suspend fun deleteStatHistoryMatching(title: String, type: String)
}

@Dao
interface TravelDao {
    @Query("SELECT * FROM trips WHERE trashDeletedAtMillis IS NULL ORDER BY startEpochMillis ASC")
    fun observeTrips(): Flow<List<TripEntity>>

    @Query("SELECT * FROM trips WHERE trashDeletedAtMillis IS NOT NULL ORDER BY trashDeletedAtMillis DESC")
    fun observeTrashedTrips(): Flow<List<TripEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTrip(trip: TripEntity): Long

    @Delete
    suspend fun deleteTrip(trip: TripEntity)

    @Query("SELECT * FROM trip_stops WHERE tripId = :tripId ORDER BY sortOrder ASC, arrivalEpochMillis ASC")
    fun observeStopsForTrip(tripId: Long): Flow<List<TripStopEntity>>

    @Query("SELECT * FROM trip_stops ORDER BY sortOrder ASC")
    fun observeAllStops(): Flow<List<TripStopEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertStop(stop: TripStopEntity): Long

    @Delete
    suspend fun deleteStop(stop: TripStopEntity)

    @Query("SELECT * FROM trip_bookings ORDER BY id ASC")
    fun observeAllBookings(): Flow<List<TripBookingEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBooking(item: TripBookingEntity): Long

    @Delete
    suspend fun deleteBooking(item: TripBookingEntity)

    @Query("SELECT * FROM trip_travelers ORDER BY id ASC")
    fun observeAllTravelers(): Flow<List<TripTravelerEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTraveler(item: TripTravelerEntity): Long

    @Delete
    suspend fun deleteTraveler(item: TripTravelerEntity)

    @Query("SELECT * FROM trip_attachments ORDER BY addedAtMillis DESC")
    fun observeAllAttachments(): Flow<List<TripAttachmentEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAttachment(item: TripAttachmentEntity): Long

    @Delete
    suspend fun deleteAttachment(item: TripAttachmentEntity)

    @Query("SELECT * FROM trip_reminders ORDER BY minutesBefore DESC")
    fun observeAllReminders(): Flow<List<TripReminderEntity>>

    @Query("SELECT * FROM trip_reminders WHERE tripId = :tripId")
    suspend fun getRemindersForTripOnce(tripId: Long): List<TripReminderEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertReminder(item: TripReminderEntity): Long

    @Delete
    suspend fun deleteReminder(item: TripReminderEntity)

    @Query("DELETE FROM trip_reminders WHERE tripId = :tripId")
    suspend fun deleteRemindersForTrip(tripId: Long)

    // v8 Travel preparation checklist tasks
    @Query("SELECT * FROM trip_prep_tasks ORDER BY sortOrder ASC, id ASC")
    fun observeAllPrepTasks(): Flow<List<TripPrepTaskEntity>>

    @Query("SELECT * FROM trip_prep_tasks WHERE tripId = :tripId ORDER BY sortOrder ASC, id ASC")
    suspend fun getPrepTasksForTripOnce(tripId: Long): List<TripPrepTaskEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPrepTask(item: TripPrepTaskEntity): Long

    @Delete
    suspend fun deletePrepTask(item: TripPrepTaskEntity)

    @Query("DELETE FROM trip_prep_tasks WHERE tripId = :tripId")
    suspend fun deletePrepTasksForTrip(tripId: Long)
}

@Dao
interface NotesExtendedDao {
    @Query("SELECT * FROM note_folders ORDER BY sortOrder ASC, name ASC")
    fun observeFolders(): Flow<List<NoteFolderEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFolder(folder: NoteFolderEntity): Long

    @Delete
    suspend fun deleteFolder(folder: NoteFolderEntity)

    @Query("SELECT * FROM note_folder_cross_ref")
    fun observeFolderRefs(): Flow<List<NoteFolderCrossRef>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertFolderRef(ref: NoteFolderCrossRef)

    @Query("DELETE FROM note_folder_cross_ref WHERE noteId = :noteId AND folderId = :folderId")
    suspend fun removeFolderRef(noteId: Long, folderId: Long)

    @Query("SELECT noteId FROM note_folder_cross_ref WHERE folderId = :folderId")
    suspend fun getNoteIdsInFolder(folderId: Long): List<Long>

    @Query("DELETE FROM note_folder_cross_ref WHERE folderId = :folderId")
    suspend fun clearRefsForFolder(folderId: Long)

    @Query("SELECT * FROM note_labels ORDER BY name ASC")
    fun observeLabels(): Flow<List<NoteLabelEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLabel(label: NoteLabelEntity): Long

    @Delete
    suspend fun deleteLabel(label: NoteLabelEntity)

    @Query("SELECT * FROM note_label_cross_ref")
    fun observeLabelRefs(): Flow<List<NoteLabelCrossRef>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertLabelRef(ref: NoteLabelCrossRef)

    @Query("DELETE FROM note_label_cross_ref WHERE noteId = :noteId AND labelId = :labelId")
    suspend fun removeLabelRef(noteId: Long, labelId: Long)

    @Query("SELECT * FROM note_attachments ORDER BY addedAtMillis DESC")
    fun observeAttachments(): Flow<List<NoteAttachmentEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAttachment(att: NoteAttachmentEntity): Long

    @Delete
    suspend fun deleteAttachment(att: NoteAttachmentEntity)

    @Query("DELETE FROM notes WHERE trashDeletedAtMillis IS NOT NULL AND trashDeletedAtMillis < :cutoffMillis")
    suspend fun purgeExpiredTrash(cutoffMillis: Long): Int

    @Query("UPDATE notes SET trashDeletedAtMillis = :nowMillis WHERE id IN (:ids)")
    suspend fun moveNotesToTrash(ids: List<Long>, nowMillis: Long)

    @Query("UPDATE notes SET trashDeletedAtMillis = NULL WHERE id IN (:ids)")
    suspend fun restoreNotesFromTrash(ids: List<Long>)
}

@Dao
interface TasksExtendedDao {
    @Query("SELECT * FROM task_folders ORDER BY name ASC")
    fun observeFolders(): Flow<List<TaskFolderEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFolder(folder: TaskFolderEntity): Long

    @Delete
    suspend fun deleteFolder(folder: TaskFolderEntity)

    @Query("SELECT * FROM task_categories ORDER BY name ASC")
    fun observeCategories(): Flow<List<TaskCategoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCategory(cat: TaskCategoryEntity): Long

    @Delete
    suspend fun deleteCategory(cat: TaskCategoryEntity)

    @Query("SELECT * FROM task_category_cross_ref")
    fun observeCategoryRefs(): Flow<List<TaskCategoryCrossRef>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertCategoryRef(ref: TaskCategoryCrossRef)

    @Query("DELETE FROM task_category_cross_ref WHERE taskId = :taskId")
    suspend fun clearCategoriesForTask(taskId: Long)

    @Query("SELECT * FROM task_projects ORDER BY name ASC")
    fun observeProjects(): Flow<List<TaskProjectEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProject(project: TaskProjectEntity): Long

    @Delete
    suspend fun deleteProject(project: TaskProjectEntity)

    @Query("SELECT * FROM task_history ORDER BY recordedAtMillis DESC LIMIT 200")
    fun observeHistory(): Flow<List<TaskHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertHistory(item: TaskHistoryEntity): Long

    @Query("SELECT * FROM tasks WHERE parentTaskId = :parentId")
    suspend fun getChildrenOnce(parentId: Long): List<TaskEntity>

    @Query("SELECT * FROM tasks WHERE id = :id")
    suspend fun getTaskByIdOnce(id: Long): TaskEntity?

    @Query("SELECT * FROM tasks WHERE trashDeletedAtMillis IS NULL")
    suspend fun getAllActiveTasksOnce(): List<TaskEntity>

    @Query("SELECT * FROM task_completion_snapshots WHERE parentTaskId = :parentId")
    suspend fun getSnapshotsForParentOnce(parentId: Long): List<TaskCompletionSnapshotEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSnapshots(snapshots: List<TaskCompletionSnapshotEntity>)

    @Query("DELETE FROM task_completion_snapshots WHERE parentTaskId = :parentId")
    suspend fun clearSnapshotsForParent(parentId: Long)

    @Query("DELETE FROM task_completion_snapshots WHERE childTaskId = :taskId OR parentTaskId = :taskId")
    suspend fun clearSnapshotsTouchingTask(taskId: Long)

    @Query("UPDATE tasks SET isCompleted = :isCompleted, status = :status, completedAtMillis = :completedAtMillis WHERE id = :taskId")
    suspend fun updateTaskCompletionState(taskId: Long, isCompleted: Boolean, status: String, completedAtMillis: Long?)

    @Query("UPDATE tasks SET parentTaskId = :newParentId WHERE parentTaskId = :oldParentId")
    suspend fun reparentChildren(oldParentId: Long, newParentId: Long?)

    @Query("UPDATE tasks SET trashDeletedAtMillis = :nowMillis WHERE id = :id")
    suspend fun trashTask(id: Long, nowMillis: Long)

    @Query("UPDATE tasks SET trashDeletedAtMillis = NULL WHERE id = :id")
    suspend fun restoreTask(id: Long)

    @Query("UPDATE tasks SET dueDateIso = :newDateIso WHERE trashDeletedAtMillis IS NULL AND isCompleted = 0 AND dueDateIso IS NOT NULL AND dueDateIso < :todayIso")
    suspend fun moveOverdueTasksToDate(todayIso: String, newDateIso: String): Int
}

@Dao
interface SakinahDao {
    @Query("SELECT * FROM sakinah_app_lists ORDER BY appLabel ASC")
    fun observeAppLists(): Flow<List<SakinahAppListEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAppListEntry(item: SakinahAppListEntity)

    @Delete
    suspend fun deleteAppListEntry(item: SakinahAppListEntity)

    @Query("SELECT * FROM sakinah_presets ORDER BY sortOrder ASC, id ASC")
    fun observePresets(): Flow<List<SakinahPresetEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPreset(preset: SakinahPresetEntity): Long

    @Delete
    suspend fun deletePreset(preset: SakinahPresetEntity)

    @Query("SELECT * FROM sakinah_schedules ORDER BY startMinutesOfDay ASC")
    fun observeSchedules(): Flow<List<SakinahScheduleEntity>>

    @Query("SELECT * FROM sakinah_schedules WHERE isPaused = 0")
    suspend fun getActiveSchedulesOnce(): List<SakinahScheduleEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSchedule(schedule: SakinahScheduleEntity): Long

    @Delete
    suspend fun deleteSchedule(schedule: SakinahScheduleEntity)

    @Query("SELECT * FROM sakinah_active_sessions ORDER BY startEpochMillis DESC")
    fun observeSessions(): Flow<List<SakinahActiveSessionEntity>>

    @Query("SELECT * FROM sakinah_active_sessions WHERE isActive = 1 LIMIT 1")
    suspend fun getCurrentActiveSession(): SakinahActiveSessionEntity?

    @Query("SELECT * FROM sakinah_active_sessions WHERE isActive = 1 ORDER BY startEpochMillis DESC")
    suspend fun getActiveSessionsOnce(): List<SakinahActiveSessionEntity>

    @Query("SELECT * FROM sakinah_active_sessions WHERE isActive = 0 AND completionNotificationSent = 0 AND endReason IN ('COMPLETED', 'REBOOT_EXPIRED') ORDER BY endEpochMillis DESC")
    suspend fun getCompletedSessionsPendingNotification(): List<SakinahActiveSessionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSession(session: SakinahActiveSessionEntity): Long

    @Query("UPDATE sakinah_active_sessions SET isActive = 0, endReason = :reason, endEpochMillis = :endMs WHERE id = :id")
    suspend fun finishSession(id: Long, reason: String, endMs: Long)

    @Query("SELECT * FROM sakinah_schedules WHERE id = :id LIMIT 1")
    suspend fun getScheduleByIdOnce(id: Long): SakinahScheduleEntity?

    @Query("SELECT * FROM sakinah_schedules")
    suspend fun getAllSchedulesOnce(): List<SakinahScheduleEntity>

    @Query("SELECT * FROM sakinah_active_sessions WHERE id = :id LIMIT 1")
    suspend fun getSessionByIdOnce(id: Long): SakinahActiveSessionEntity?

    @Query("SELECT * FROM sakinah_active_sessions ORDER BY startEpochMillis DESC LIMIT 1")
    suspend fun getLatestSessionOnce(): SakinahActiveSessionEntity?

    @Query("UPDATE sakinah_active_sessions SET activeAuthorizedPackage = :pkg WHERE id = :id")
    suspend fun updateActiveAuthorizedPackage(id: Long, pkg: String?)

    @Query("UPDATE sakinah_active_sessions SET startSoundPlayed = 1 WHERE id = :id")
    suspend fun markStartSoundPlayed(id: Long)

    @Query("UPDATE sakinah_active_sessions SET completionSoundPlayed = 1 WHERE id = :id")
    suspend fun markCompletionSoundPlayed(id: Long)

    @Query("UPDATE sakinah_active_sessions SET completionAnimationShown = 1 WHERE id = :id")
    suspend fun markCompletionAnimationShown(id: Long)

    @Query("UPDATE sakinah_active_sessions SET completionNotificationSent = 1 WHERE id = :id")
    suspend fun markCompletionNotificationSent(id: Long)

    @Query("UPDATE sakinah_active_sessions SET violationGuardLatched = :latched, violationGuardAtMs = :atMs, violationTargetPkg = :targetPkg WHERE id = :id")
    suspend fun updateViolationGuardState(id: Long, latched: Boolean, atMs: Long, targetPkg: String?)

    @Query(
        "UPDATE sakinah_active_sessions SET " +
            "wallClockAnchorMs = :wallClockAnchorMs, " +
            "elapsedRealtimeAnchorMs = :elapsedRealtimeAnchorMs, " +
            "bootCount = :bootCount, " +
            "restoredAfterReboot = :restoredAfterReboot, " +
            "clockTamperDetected = :clockTamperDetected " +
            "WHERE id = :id"
    )
    suspend fun updateSessionRecoveryFlags(
        id: Long,
        wallClockAnchorMs: Long,
        elapsedRealtimeAnchorMs: Long,
        bootCount: Int,
        restoredAfterReboot: Boolean,
        clockTamperDetected: Boolean
    )

    @Query("SELECT * FROM sakinah_blocked_websites ORDER BY normalizedDomain ASC")
    fun observeBlockedWebsites(): Flow<List<SakinahBlockedWebsiteEntity>>

    @Query("SELECT * FROM sakinah_blocked_websites WHERE isEnabled = 1 ORDER BY normalizedDomain ASC")
    suspend fun getEnabledBlockedWebsitesOnce(): List<SakinahBlockedWebsiteEntity>

    @Query("SELECT * FROM sakinah_blocked_websites ORDER BY normalizedDomain ASC")
    suspend fun getAllBlockedWebsitesOnce(): List<SakinahBlockedWebsiteEntity>

    @Query("SELECT * FROM sakinah_blocked_websites WHERE normalizedDomain = :domain LIMIT 1")
    suspend fun findBlockedWebsiteByDomain(domain: String): SakinahBlockedWebsiteEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBlockedWebsite(item: SakinahBlockedWebsiteEntity): Long

    @Delete
    suspend fun deleteBlockedWebsite(item: SakinahBlockedWebsiteEntity)

    @Query("UPDATE sakinah_blocked_websites SET isEnabled = :enabled, updatedAtMillis = :updatedAt WHERE id = :id")
    suspend fun setBlockedWebsiteEnabled(id: Long, enabled: Boolean, updatedAt: Long)

    @Query("SELECT * FROM sakinah_daily_limits ORDER BY targetKey ASC")
    fun observeDailyLimits(): Flow<List<SakinahDailyLimitEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDailyLimit(item: SakinahDailyLimitEntity)

    @Delete
    suspend fun deleteDailyLimit(item: SakinahDailyLimitEntity)

    @Query("UPDATE sakinah_daily_limits SET usedMinutesToday = 0, isLockedToday = 0, lastResetDateIso = :todayIso WHERE lastResetDateIso != :todayIso")
    suspend fun resetDailyLimitsForNewDay(todayIso: String): Int
}

@Dao
interface SystemMetaDao {
    @Query("SELECT * FROM notification_groups ORDER BY groupKey ASC")
    fun observeNotificationGroups(): Flow<List<NotificationGroupEntity>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertDefaultGroupsIgnore(groups: List<NotificationGroupEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertNotificationGroup(group: NotificationGroupEntity)

    @Query("SELECT * FROM backup_metadata ORDER BY createdAtMillis DESC")
    fun observeBackups(): Flow<List<BackupMetadataEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBackup(meta: BackupMetadataEntity): Long

    @Delete
    suspend fun deleteBackup(meta: BackupMetadataEntity)

    @Query("DELETE FROM backup_metadata")
    suspend fun clearBackupMetadata()
}

@Dao
interface OccasionAttachmentDao {
    @Query("SELECT * FROM occasion_attachments ORDER BY addedAtMillis DESC")
    fun observeAll(): Flow<List<OccasionAttachmentEntity>>

    @Query("SELECT * FROM occasion_attachments WHERE occasionId = :occasionId ORDER BY addedAtMillis DESC")
    suspend fun getForOccasionOnce(occasionId: Long): List<OccasionAttachmentEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(att: OccasionAttachmentEntity): Long

    @Delete
    suspend fun delete(att: OccasionAttachmentEntity)

    @Query("DELETE FROM occasion_attachments WHERE occasionId = :occasionId")
    suspend fun deleteAllForOccasion(occasionId: Long)
}

@Dao
interface BallighooDao {
    @Query("SELECT * FROM ballighoo_items ORDER BY sortOrder ASC, id ASC")
    fun observeAll(): Flow<List<BallighooItemEntity>>

    @Query("SELECT COUNT(*) FROM ballighoo_items")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: BallighooItemEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAllIgnore(items: List<BallighooItemEntity>)

    @Delete
    suspend fun delete(item: BallighooItemEntity)
}

@Dao
interface QuietHoursDao {
    @Query("SELECT * FROM quiet_hours_periods ORDER BY sortOrder ASC, id ASC")
    fun observeAll(): Flow<List<QuietHoursPeriodEntity>>

    @Query("SELECT * FROM quiet_hours_periods ORDER BY sortOrder ASC, id ASC")
    suspend fun getAllOnce(): List<QuietHoursPeriodEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(period: QuietHoursPeriodEntity): Long

    @Delete
    suspend fun delete(period: QuietHoursPeriodEntity)

    @Query("DELETE FROM quiet_hours_periods WHERE id = :id")
    suspend fun deleteById(id: Long)
}
