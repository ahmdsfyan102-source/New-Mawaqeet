package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

// ==================== GEONAMES OFFLINE WORLDWIDE DATABASE ====================

data class GeoPlaceEntity(
    @PrimaryKey val geoNameId: Long,
    val name: String,
    val asciiName: String,
    val countryName: String,
    val countryIso: String,
    val admin1: String,
    val admin2: String,
    val latitude: Double,
    val longitude: Double,
    val featureClass: String,
    val featureCode: String,
    val population: Long,
    val timeZoneId: String,
    val alternateNames: String = "",
    val arabicName: String = ""
) {
    fun displayLabel(): String {
        val displayName = arabicName.ifBlank { name }
        val region = admin1.takeIf { it.isNotBlank() && it != displayName }
        return listOfNotNull(displayName, region, countryName).joinToString(" — ")
    }
}

// ==================== STUDY (6 SUBSECTIONS — NO TIMETABLE, NO ATTACHMENTS) ====================

@Entity(tableName = "study_subjects")
data class StudySubjectEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val colorKey: String = "EMERALD",
    val iconKey: String = "BOOK",
    val emoji: String = "",
    val notes: String = "",
    val createdAtMillis: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "study_items",
    indices = [Index("itemType"), Index("startEpochMillis"), Index("calendarEventId")]
)
data class StudyItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val itemType: String, // LESSON | EXAM | ASSIGNMENT | SESSION | PROJECT
    val title: String,
    val description: String = "",
    val location: String = "",
    val startEpochMillis: Long,
    val endEpochMillis: Long,
    val status: String = "UPCOMING", // UPCOMING | IN_PROGRESS | COMPLETED | CANCELLED
    val scoreText: String = "",
    val maxScoreText: String = "",
    val colorKey: String = "ROYAL_BLUE",
    val calendarEventId: Long? = null,
    val sakinahPresetId: Long? = null,
    val recurrenceType: String = "NONE",
    val recurrenceInterval: Int = 1,
    val recurrenceUnit: String = "WEEK",
    val recurrenceWeekdaysCsv: String = "",
    val recurrenceStartDateIso: String? = null,
    val recurrenceEndDateIso: String? = null,
    val alertSoundKey: String = "DEFAULT",
    val alertSoundUri: String? = null,
    val alertMode: String = "POPUP",
    val createdAtMillis: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "study_subject_cross_ref",
    primaryKeys = ["studyItemId", "subjectId"],
    indices = [Index("subjectId")]
)
data class StudySubjectCrossRef(
    val studyItemId: Long,
    val subjectId: Long
)

@Entity(tableName = "study_stat_history", indices = [Index("itemType"), Index("recordedAtMillis")])
data class StudyStatHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val itemType: String, // LESSON | EXAM | ASSIGNMENT | SESSION | PROJECT
    val titleSnapshot: String,
    val subjectNamesSnapshot: String = "",
    val durationMinutes: Int = 0,
    val status: String = "COMPLETED",
    val scoreValue: Double? = null,
    val recordedAtMillis: Long = System.currentTimeMillis()
)

// ==================== TRAVEL & TRIPS ====================

@Entity(tableName = "trips", indices = [Index("startEpochMillis"), Index("trashDeletedAtMillis")])
data class TripEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val tripType: String = "PLANE", // PLANE | TRAIN | BUS | CAR | ENTERTAINMENT | DAY_TRIP | LOCAL | LONG_DISTANCE | ACCOMMODATION
    val origin: String = "",
    val destination: String = "",
    val startEpochMillis: Long,
    val endEpochMillis: Long,
    val notes: String = "",
    val budgetTickets: Double = 0.0,
    val budgetAccommodation: Double = 0.0,
    val budgetTransport: Double = 0.0,
    val budgetOther: Double = 0.0,
    val currencyCode: String = "SAR",
    val calendarEventId: Long? = null,
    val isArchived: Boolean = false,
    val trashDeletedAtMillis: Long? = null,
    val createdAtMillis: Long = System.currentTimeMillis()
) {
    val totalBudget: Double get() = budgetTickets + budgetAccommodation + budgetTransport + budgetOther
}

@Entity(tableName = "trip_stops", indices = [Index("tripId")])
data class TripStopEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val tripId: Long,
    val name: String,
    val arrivalEpochMillis: Long,
    val departureEpochMillis: Long,
    val locationNotes: String = "",
    val sortOrder: Int = 0,
    val calendarEventId: Long? = null
)

@Entity(tableName = "trip_bookings", indices = [Index("tripId")])
data class TripBookingEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val tripId: Long,
    val bookingType: String = "FLIGHT", // FLIGHT | HOTEL | TRAIN | CAR | TICKET | OTHER
    val providerName: String = "",
    val referenceCode: String = "",
    val details: String = "",
    val cost: Double = 0.0
)

@Entity(tableName = "trip_travelers", indices = [Index("tripId")])
data class TripTravelerEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val tripId: Long,
    val fullName: String,
    val roleOrNote: String = ""
)

@Entity(tableName = "trip_attachments", indices = [Index("tripId")])
data class TripAttachmentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val tripId: Long,
    val displayName: String,
    val localPath: String,
    val mimeType: String = "",
    val sizeBytes: Long = 0L,
    val addedAtMillis: Long = System.currentTimeMillis()
)

@Entity(tableName = "trip_reminders", indices = [Index("tripId")])
data class TripReminderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val tripId: Long,
    val minutesBefore: Int,
    val label: String = "",
    val triggerEpochMillis: Long? = null,
    val isEnabled: Boolean = true,
    val alertMode: String = "POPUP", // POPUP | FULLSCREEN | STANDARD
    val alertSoundKey: String = "DEFAULT",
    val alertSoundUri: String? = null
)

@Entity(tableName = "trip_prep_tasks", indices = [Index("tripId")])
data class TripPrepTaskEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val tripId: Long,
    val title: String,
    val description: String = "",
    val dueEpochMillis: Long? = null,
    val hasTime: Boolean = false,
    val isCompleted: Boolean = false,
    val reminderEnabled: Boolean = false,
    val alertSoundKey: String = "DEFAULT",
    val alertSoundUri: String? = null,
    val alertMode: String = "POPUP",
    val sortOrder: Int = 0
)

// ==================== NOTES EXTENSIONS (NO NOTE REMINDERS, NO OCR/STT) ====================

@Entity(tableName = "note_folders", indices = [Index("parentFolderId")])
data class NoteFolderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val parentFolderId: Long? = null,
    val colorKey: String = "ROYAL_BLUE",
    val sortOrder: Int = 0
)

@Entity(
    tableName = "note_folder_cross_ref",
    primaryKeys = ["noteId", "folderId"],
    indices = [Index("folderId")]
)
data class NoteFolderCrossRef(
    val noteId: Long,
    val folderId: Long
)

@Entity(tableName = "note_labels")
data class NoteLabelEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val colorKey: String = "EMERALD"
)

@Entity(
    tableName = "note_label_cross_ref",
    primaryKeys = ["noteId", "labelId"],
    indices = [Index("labelId")]
)
data class NoteLabelCrossRef(
    val noteId: Long,
    val labelId: Long
)

@Entity(tableName = "note_attachments", indices = [Index("noteId")])
data class NoteAttachmentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val noteId: Long,
    val attachmentType: String, // IMAGE | VIDEO | AUDIO | DOCUMENT
    val displayName: String,
    val localPath: String,
    val mimeType: String = "",
    val sizeBytes: Long = 0L,
    val durationMs: Long = 0L,
    val addedAtMillis: Long = System.currentTimeMillis()
)

// ==================== TASKS EXTENSIONS (NO ATTACHMENTS) ====================

@Entity(tableName = "task_folders")
data class TaskFolderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val colorKey: String = "ROYAL_BLUE"
)

@Entity(tableName = "task_categories")
data class TaskCategoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val colorKey: String = "EMERALD"
)

@Entity(
    tableName = "task_category_cross_ref",
    primaryKeys = ["taskId", "categoryId"],
    indices = [Index("categoryId")]
)
data class TaskCategoryCrossRef(
    val taskId: Long,
    val categoryId: Long
)

@Entity(tableName = "task_projects")
data class TaskProjectEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val description: String = "",
    val colorKey: String = "TURQUOISE"
)

@Entity(tableName = "task_history", indices = [Index("taskId"), Index("recordedAtMillis")])
data class TaskHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val taskId: Long,
    val titleSnapshot: String,
    val action: String, // COMPLETED | POSTPONED | RESTORED | CANCELLED | STATUS_CHANGED
    val details: String = "",
    val recordedAtMillis: Long = System.currentTimeMillis()
)

// ==================== SAKINAH (FOCUS & DEVICE USAGE) ====================

@Entity(tableName = "sakinah_app_lists", primaryKeys = ["packageName", "listScope"])
data class SakinahAppListEntity(
    val packageName: String,
    val appLabel: String,
    val listScope: String, // GENERAL_BLOCKED | GENERAL_ALLOWED | PRESET_<id>_BLOCK | PRESET_<id>_ALLOW
    val isAllowed: Boolean = false
)

@Entity(tableName = "sakinah_presets")
data class SakinahPresetEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val iconKey: String = "SELF_IMPROVEMENT",
    val colorKey: String = "EMERALD",
    val durationMinutes: Int = 30, // 0 = open-ended
    val mode: String = "NORMAL", // NORMAL | STRICT
    val customMessage: String = "وقتك أمانة — استمر في تركيزك",
    val soundEnabled: Boolean = true,
    val hapticEnabled: Boolean = true,
    val blockedPackagesCsv: String = "",
    val allowedPackagesCsv: String = "",
    val restrictionScope: String = "SELECTED_APPS", // SELECTED_APPS | FULL_PHONE
    val sortOrder: Int = 0,
    val blockedDomainsCsv: String = "",
    val enableAppBlocking: Boolean = true,
    val enableWebsiteBlocking: Boolean = false
)

@Entity(tableName = "sakinah_schedules")
data class SakinahScheduleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val startMinutesOfDay: Int, // 0..1439
    val endMinutesOfDay: Int,
    val weekdaysCsv: String = "1,2,3,4,5,6,7", // java.time 1=Mon..7=Sun
    val mode: String = "NORMAL", // NORMAL | STRICT
    val presetId: Long? = null,
    val isPaused: Boolean = false,
    val skippedDateIso: String? = null,
    val sourceType: String = "INDEPENDENT", // INDEPENDENT | IMMEDIATE | CALENDAR_EVENT
    val linkedEventId: Long? = null,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val advanceNotifyMinutes: Int = 0,
    val repeatEnabled: Boolean = true,
    val restrictionScope: String = "FULL_PHONE",
    val enableAppBlocking: Boolean = true,
    val enableWebsiteBlocking: Boolean = false,
    val customMessage: String = ""
)

@Entity(tableName = "sakinah_active_sessions")
data class SakinahActiveSessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val sourceType: String = "IMMEDIATE", // IMMEDIATE | SCHEDULED | DAILY_LIMIT | CALENDAR_EVENT
    val mode: String = "NORMAL", // NORMAL | STRICT
    val startEpochMillis: Long,
    val endEpochMillis: Long?, // null = open-ended
    val isActive: Boolean = true,
    val endReason: String = "", // COMPLETED | MANUAL_STOP | REBOOT_EXPIRED | OVERRIDDEN
    val linkedEventId: Long? = null,
    val blockedPackagesCsv: String = "",
    val allowedPackagesCsv: String = "",
    val restrictionScope: String = "SELECTED_APPS", // SELECTED_APPS | FULL_PHONE
    val customMessage: String = "توقف قليلاً وركّز على ما ينفعك",
    val blockedDomainsCsv: String = "",
    val enableAppBlocking: Boolean = true,
    val enableWebsiteBlocking: Boolean = false,
    val scheduledDurationMs: Long? = null,
    val wallClockAnchorMs: Long = 0L,
    val elapsedRealtimeAnchorMs: Long = 0L,
    val bootCount: Int = -1,
    val restoredAfterReboot: Boolean = false,
    val clockTamperDetected: Boolean = false,
    val activeAuthorizedPackage: String? = null,
    val startSoundPlayed: Boolean = false,
    val completionSoundPlayed: Boolean = false,
    val completionAnimationShown: Boolean = false,
    val completionNotificationSent: Boolean = false,
    val violationGuardLatched: Boolean = false,
    val violationGuardAtMs: Long = 0L,
    val violationTargetPkg: String? = null
)

@Entity(
    tableName = "sakinah_blocked_websites",
    indices = [Index(value = ["normalizedDomain"], unique = true)]
)
data class SakinahBlockedWebsiteEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val rawInput: String,
    val normalizedDomain: String,
    val includeSubdomains: Boolean = true,
    val label: String = "",
    val isEnabled: Boolean = true,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis()
)

@Entity(tableName = "sakinah_daily_limits")
data class SakinahDailyLimitEntity(
    @PrimaryKey val targetKey: String, // "GENERAL_PHONE" or app packageName
    val displayLabel: String,
    val limitMinutes: Int,
    val usedMinutesToday: Int = 0,
    val isEnabled: Boolean = true,
    val isLockedToday: Boolean = false, // Locked once active until 00:00 reset
    val isExceptionAllowed: Boolean = false,
    val lastResetDateIso: String = ""
)

// ==================== NOTIFICATION GROUPS & LOCAL BACKUP METADATA ====================

@Entity(tableName = "notification_groups")
data class NotificationGroupEntity(
    @PrimaryKey val groupKey: String, // PRAYER | ADHKAR | APPOINTMENTS | OCCASIONS | MEDICATION | FINANCIAL | STUDY | TRAVEL | TASKS | SAKINAH
    val labelAr: String,
    val inheritGlobal: Boolean = true,
    val enabledOverride: Boolean = true,
    val soundOverride: Boolean = true,
    val hapticOverride: Boolean = true,
    val alertModeOverride: String = "POPUP" // FULLSCREEN | POPUP
)

@Entity(tableName = "backup_metadata")
data class BackupMetadataEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val displayName: String,
    val uriString: String,
    val sizeBytes: Long,
    val isEncrypted: Boolean,
    val schemaVersion: Int,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val status: String = "SUCCESS" // SUCCESS | FAILED
)

@Entity(tableName = "occasion_attachments", indices = [Index("occasionId")])
data class OccasionAttachmentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val occasionId: Long,
    val displayName: String,
    val localPath: String,
    val mimeType: String = "",
    val sizeBytes: Long = 0L,
    val addedAtMillis: Long = System.currentTimeMillis()
)

@Entity(tableName = "ballighoo_items")
data class BallighooItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val text: String,
    val sourceLabel: String = "",
    val isUserAdded: Boolean = false,
    val sortOrder: Int = 0,
    val createdAtMillis: Long = System.currentTimeMillis()
)

// ==================== TASK COMPLETION SNAPSHOTS (EXACT ROLLBACK) ====================

@Entity(
    tableName = "task_completion_snapshots",
    primaryKeys = ["parentTaskId", "childTaskId"],
    indices = [Index("parentTaskId"), Index("childTaskId")]
)
data class TaskCompletionSnapshotEntity(
    val parentTaskId: Long,
    val childTaskId: Long,
    val wasCompleted: Boolean,
    val previousStatus: String,
    val previousCompletedAtMillis: Long?,
    val capturedAtMillis: Long = System.currentTimeMillis()
)

// ==================== MULTI-PERIOD QUIET HOURS ====================

@Entity(tableName = "quiet_hours_periods")
data class QuietHoursPeriodEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val label: String = "",
    val startTime: String = "22:00", // HH:mm (24h)
    val endTime: String = "06:00",   // HH:mm (24h); may cross midnight
    val isEnabled: Boolean = true,
    val sortOrder: Int = 0,
    val createdAtMillis: Long = System.currentTimeMillis()
)
