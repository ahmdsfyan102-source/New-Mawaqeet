package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "app_settings")
data class AppSettingsEntity(
    @PrimaryKey val id: Int = 1,
    val onboardingCompleted: Boolean = false,
    val onboardingStep: Int = 0,
    val isDarkMode: Boolean = false,
    val themeMode: String = "LIGHT", // LIGHT | DARK | SYSTEM
    val highContrast: Boolean = false,
    val cardStyle: String = "SOFT_SHADOWS", // SOFT_SHADOWS | GLASSMORPHISM
    val cornerRadiusDp: Float = 18f, // Global base corner radius (0..32dp)
    val appBgMode: String = "DEFAULT", // DEFAULT | PRESET | CUSTOM
    val appBgColorHex: String = "", // ARGB hex e.g. FFEEE7DC
    val fontKey: String = "THMANYAH", // CAIRO | TAJAWAL | IBM_PLEX | ALMARAI | AMIRI | THMANYAH
    val textSizeMode: String = "MEDIUM", // SMALL | MEDIUM | LARGE | VERY_LARGE
    val textScaleDelta: Float = 0f, // Fine +/- adjustment (-0.10f .. +0.20f)
    val spacingMode: String = "BALANCED", // COMPACT | BALANCED | SPACIOUS
    val hapticsEnabled: Boolean = true,
    val soundsEnabled: Boolean = true,
    val globalSoundVolume: Float = 0.85f,
    val customSoundUri: String? = null,
    val use24Hour: Boolean = false,
    val primaryCalendarSystem: String = "HIJRI", // HIJRI | GREGORIAN
    val dateFormatPattern: String = "d MMMM yyyy",
    val hijriOffset: Int = 0, // -1 | 0 | 1
    val weekStartDay: Int = 6, // java.time.DayOfWeek value: 6=SATURDAY, 7=SUNDAY, 1=MONDAY
    val cityNameAr: String = "",
    val cityNameEn: String = "",
    val countryNameAr: String = "",
    val countryNameEn: String = "",
    val adminRegion: String = "",
    val geoNameId: Long = 0L,
    val latitude: Double = 21.4225,
    val longitude: Double = 39.8262,
    val locationSelected: Boolean = false,
    val locationPinned: Boolean = false,
    val gpsEnabled: Boolean = false,
    val autoCityUpdateEnabled: Boolean = false,
    val manualTimeZoneEnabled: Boolean = false,
    val timeZoneId: String = "Asia/Riyadh",
    val calculationMethod: String = "UMM_AL_QURA",
    val madhhab: String = "SHAFI", // SHAFI | HANAFI
    val highLatitudeRule: String = "MIDDLE_OF_THE_NIGHT",
    val prayerSnoozeEnabled: Boolean = false,
    val defaultSnoozeMinutes: Int = 5,
    val persistentPrayerNotifEnabled: Boolean = true,
    val alarmShakeToDismissEnabled: Boolean = false,
    val alarmShakeCountRequired: Int = 10,
    val alarmShakeOnlyGlobal: Boolean = false,
    val globalNotifsEnabled: Boolean = true,
    val quietHoursEnabled: Boolean = false,
    val quietHoursStart: String = "22:00",
    val quietHoursEnd: String = "06:00",
    val quietHoursExemptCsv: String = "PRAYER,MEDICATION,SAKINAH",
    val hideSensitiveNotifContent: Boolean = false,
    val announcementsEnabled: Boolean = false,
    // Independent Morning & Evening Adhkar daily reminders
    val morningAdhkarReminderEnabled: Boolean = false,
    val morningAdhkarReminderTime: String = "06:00",
    val eveningAdhkarReminderEnabled: Boolean = false,
    val eveningAdhkarReminderTime: String = "17:00",
    // Home & Bottom Navigation customization
    val homeGridLayout: String = "THREE_COL", // THREE_COL | TWO_COL
    val homeOrderCsv: String = DEFAULT_HOME_ORDER_CSV,
    val bottomNavCsv: String = DEFAULT_BOTTOM_NAV_CSV,
    val homeCarouselEnabled: Boolean = true,
    val homeCarouselCategoriesCsv: String = DEFAULT_CAROUSEL_CATEGORIES_CSV,
    val homeCarouselShowIndicators: Boolean = true,
    val homeCarouselMaxItems: Int = 6,
    // Calendar preferences
    val lastCalendarType: Int = 0, // 0=TRADITIONAL, 1=TIME_BLOCKS
    val defaultCalendarType: Int = 0,
    val traditionalCalendarView: String = "MONTH", // DAY | WEEK | MONTH | YEAR
    val timeBlockCalendarView: String = "WEEK", // DAY | WEEK | MONTH | YEAR
    val showReligiousOccasions: Boolean = true,
    val calendarPastRetentionMode: String = "RETAIN_ALL", // RETAIN_ALL | AUTO_DELETE | MANUAL
    val calendarPastRetentionDays: Int = 90,
    val timeBlockStartHour: Int = 0,
    val timeBlockEndHour: Int = 24,
    val calendarSplitRatio: Float = 0.48f,
    val calendarSplitMode: String = "BOTH", // BOTH | CALENDAR_ONLY | TIMEBLOCK_ONLY
    // Appointments & Travel
    val appointmentViewStyle: String = "TIMELINE", // TIMELINE | SCHEDULE
    val retainOccasionHistory: Boolean = false,
    val occasionHistoryPromptShown: Boolean = false,
    val retainFinancialHistory: Boolean = false,
    val financialHistoryPromptShown: Boolean = false,
    val retainTravelHistory: Boolean = false,
    // Notes preferences
    val notesViewMode: String = "GRID", // GRID | LIST
    val notesSortMode: String = "MODIFIED", // MANUAL | CREATED | MODIFIED
    val showNotesTrashOnHome: Boolean = false,
    // Tasks preferences
    val tasksDefaultView: String = "LIST", // LIST | CARDS | CALENDAR | STATISTICS
    val tasksOverduePolicy: String = "KEEP_OVERDUE", // KEEP_OVERDUE | AUTO_MOVE_NEXT_DAY
    // Tasbeeh & Floating Dhikr
    val tasbeehDisplayStyle: String = "CIRCULAR", // CIRCULAR | AREA | BEADS
    val overlayEnabled: Boolean = false,
    val overlayPosition: String = "TOP",
    val overlayDirection: String = "FROM_TOP",
    val overlayIntervalMinutes: Int = 15,
    val overlayDurationSeconds: Int = 15,
    val overlayFontSizeStep: Int = 2,
    val overlayAlpha: Float = 0.92f,
    val overlayLongTextMode: String = "EXPAND",
    val overlaySoundEnabled: Boolean = false,
    val overlaySoundKey: String = "SOFT_CHIME",
    val overlaySoundUri: String? = null,
    val overlaySoundVolume: Float = 0.7f,
    val overlayHapticEnabled: Boolean = false,
    val overlayAllowFullscreen: Boolean = false,
    val overlayOrderMode: String = "APP_ORDER",
    val shakeMinCount: Int = 10,
    // Sakinah
    val sakinahEnabled: Boolean = true,
    val sakinahSessionDisplayStyle: String = "CARDS", // CARDS | MINIMAL | LIST
    val sakinahBlockDisplayStyle: String = "FULLSCREEN", // FULLSCREEN | POPUP
    val sakinahBlockPhrase: String = "توقف قليلاً وركّز على ما ينفعك",
    val sakinahFavAppsCsv: String = "",
    val sakinahSoundEnabled: Boolean = true,
    val sakinahHapticEnabled: Boolean = true,
    val sakinahEmergencyPinHash: String? = null,
    val sakinahLockName: String = "جلسة سكينة",
    val sakinahCountdownNotifEnabled: Boolean = false,
    val sakinahStartSoundEnabled: Boolean = true,
    val sakinahStartSoundKey: String = "GENTLE_FOCUS_START",
    val sakinahCompleteSoundEnabled: Boolean = true,
    val sakinahCompleteSoundKey: String = "GENTLE_FOCUS_COMPLETE",
    val sakinahCompletionMessage: String = "أحسنت، لقد التزمت بالمدة التي حددتها لنفسك. يمكنك الآن متابعة يومك.",
    val sakinahSingleAppPolicyEnabled: Boolean = true,
    val sakinahMultiWindowLockEnabled: Boolean = true,
    // Home Content Cards
    val salawatDailyCount: Int = 0,
    val salawatDateIso: String = "",
    val ballighooItemIndex: Int = 0,
    val dhikrCardStepIndex: Int = 0,
    val dhikrCardStepCount: Int = 0,
    val dhikrCardCompleted: Boolean = false,
    // App Lock & Privacy
    val appLockEnabled: Boolean = false,
    val appLockMethod: String = "PIN", // PIN | PATTERN | BIOMETRIC
    val appLockPinHash: String? = null,
    val appLockSalt: String? = null,
    val appLockPatternHash: String? = null,
    val appLockPatternSalt: String? = null,
    val appLockTimeoutSeconds: Int = 0, // 0=immediate
    val recentAppsPrivacyEnabled: Boolean = false, // Independent toggle; only active when appLockEnabled=true
    // Backup & Restore
    val autoBackupEnabled: Boolean = false,
    val autoBackupFreq: String = "WEEKLY", // DAILY | WEEKLY | MONTHLY | CUSTOM
    val autoBackupMode: String = "FIXED_TIME", // FIXED_TIME | INTERVAL
    val autoBackupTime: String = "03:00",
    val autoBackupIntervalDays: Int = 7,
    val autoBackupUri: String? = null,
    val autoBackupMaxCount: Int = 0, // 0 = unlimited
    val autoBackupLastStatus: String = "",
    val autoBackupLastError: String = "",
    val autoBackupLastRunMillis: Long = 0L,
    val lastBackupEpochMillis: Long = 0L,
    // Widgets
    val widgetDesignKey: String = "CLASSIC", // CLASSIC | MINIMAL | DETAILED
    val widgetTransparency: Float = 0.92f,
    val widgetAccentKey: String = "IDENTITY",
    val widgetBgColorHex: String = "", // Empty = follow app/theme background
    // Sakinah automatic device lock on new session start (biometric-friendly via Accessibility on API 28+)
    val sakinahAutoLockDeviceOnStart: Boolean = true,
    // Floating Ball ("كرة مواقيت") & Interactive Mini-Windows
    val floatingBallEnabled: Boolean = false,
    val floatingBallMode: String = "SMART", // SINGLE | MULTI | SMART
    val floatingBallSingleModule: String = "TASBEEH",
    val floatingBallSmartTapAction: String = "RADIAL", // RADIAL | LAST_MODULE | SINGLE_MODULE
    val floatingBallSmartDoubleTapAction: String = "LAST_MODULE", // NONE | LAST_MODULE | MINIMIZE_ALL | OPEN_APP | SINGLE_MODULE
    val floatingBallSmartLongPressAction: String = "HIDE_TEMP", // NONE | RADIAL | HIDE_TEMP | OPEN_APP | OPEN_SETTINGS
    val floatingBallModulesCsv: String = DEFAULT_FLOATING_BALL_MODULES_CSV,
    val floatingBallSizeDp: Float = 56f,
    val floatingBallNormalAlpha: Float = 0.94f,
    val floatingBallIdleAlpha: Float = 0.58f,
    val floatingBallActiveAlpha: Float = 1.0f,
    val floatingBallEdgeSnapEnabled: Boolean = true,
    val floatingBallPartialHideEnabled: Boolean = true,
    val floatingBallIdleDelaySeconds: Int = 5,
    val floatingBallHapticEnabled: Boolean = true,
    val floatingBallAppearanceMode: String = "FOLLOW_APP", // FOLLOW_APP | LIGHT | DARK | SYSTEM
    val floatingBallPerModuleStyle: Boolean = false,
    val floatingBallMultiWindowEnabled: Boolean = false,
    val floatingBallMaxWindows: Int = 2,
    val floatingBallMgmtNotifEnabled: Boolean = false,
    val floatingBallPosXFrac: Float = 1.0f,
    val floatingBallPosYFrac: Float = 0.45f,
    val floatingBallEdgeSide: String = "END", // START | END | FREE
    val floatingBallWindowConfigsJson: String = "",
    val floatingBallHiddenUntilMillis: Long = 0L,
    // Selective Backup remembered selection
    val backupLastSelectionJson: String = "",
    // Support & About
    val supportTelegramUrl: String = "",
    val aboutVersion: String = "1.0.0",
    val updatedAtMillis: Long = System.currentTimeMillis()
) {
    companion object {
        // Approved default RTL order from Prompt 2:
        // Row 1: الصلاة — الأذكار — المواعيد
        // Row 2: المهام — التقويم — الملاحظات
        // Row 3: سكينة — الإعدادات — السبحة
        const val DEFAULT_HOME_ORDER_CSV =
            "prayer_hub,adhkar_hub,appointments_hub,tasks,calendar,notes,sakinah,settings,tasbeeh"
        const val DEFAULT_BOTTOM_NAV_CSV =
            "home,prayer_hub,adhkar_hub,calendar,settings"
        const val DEFAULT_CAROUSEL_CATEGORIES_CSV =
            "TASK,APPOINTMENT,OCCASION,MEDICATION,STUDY,TRAVEL"
        const val DEFAULT_FLOATING_BALL_MODULES_CSV =
            "TASBEEH,NOTES,ADHKAR,PRAYER,TASKS,CALENDAR,SAKINAH,APPOINTMENTS"
    }
}

/**
 * Persistent stable UUID identity mapping per Room table and row ID.
 * Enables deterministic, idempotent Merge & conflict detection across devices/backups
 * without altering existing table primary keys or breaking foreign-key relationships.
 */
@Entity(
    tableName = "backup_sync_identities",
    primaryKeys = ["tableName", "localId"],
    indices = [Index(value = ["tableName", "stableUuid"], unique = true)]
)
data class BackupSyncIdentityEntity(
    val tableName: String,
    val localId: String,
    val stableUuid: String,
    val updatedAtMillis: Long = 0L,
    val contentHash: String = ""
)

/**
 * Tracks pre-restore safety checkpoint & staged cross-storage recovery status.
 */
@Entity(tableName = "backup_recovery_journal")
data class BackupRecoveryJournalEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val operationType: String, // REPLACE | MERGE | SELECTIVE_RESTORE
    val checkpointPath: String,
    val status: String, // STAGED | COMMITTED | ROLLED_BACK | FAILED
    val details: String = "",
    val createdAtMillis: Long = System.currentTimeMillis()
)

@Entity(tableName = "prayer_configs")
data class PrayerConfigEntity(
    @PrimaryKey val prayerKey: String,
    val minuteOffset: Int = 0,
    val adhanEnabled: Boolean = true,
    val adhanSoundKey: String = "ADHAN_MOHAMMED_ALQASSAS",
    val adhanSoundUri: String? = null,
    val adhanVolume: Float = 0.85f,
    val preReminderEnabled: Boolean = false,
    val preReminderMinutes: Int = 15,
    val preReminderSoundKey: String = "SOFT_BELL",
    val preReminderSoundUri: String? = null,
    val postReminderEnabled: Boolean = false,
    val postReminderMinutes: Int = 10,
    val postReminderSoundKey: String = "SOFT_CHIME",
    val postReminderSoundUri: String? = null,
    val alertMode: String = "FULLSCREEN",
    val shakeToDismiss: Boolean = false,
    val shakeOnlyMode: String = "INHERIT", // INHERIT | ON | OFF
    val autoVibrate: Boolean = true
)

@Entity(tableName = "prayer_notifications", indices = [Index("prayerKey")])
data class PrayerNotificationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val prayerKey: String,
    val triggerType: String = "AT_TIME", // BEFORE | AT_TIME | AFTER
    val offsetMinutes: Int = 0,
    val isEnabled: Boolean = true,
    val soundKey: String = "ADHAN_MOHAMMED_ALQASSAS",
    val soundUri: String? = null,
    val alertMode: String = "FULLSCREEN", // POPUP | FULLSCREEN | STANDARD
    val label: String = "",
    val volume: Float = 0.85f,
    val shakeToDismiss: Boolean = false,
    val shakeOnlyMode: String = "INHERIT", // INHERIT | ON | OFF
    val autoVibrate: Boolean = true,
    val sortOrder: Int = 0
)

@Entity(tableName = "custom_sounds", indices = [Index("scope")])
data class CustomSoundEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val displayName: String,
    val uriString: String,
    val scope: String = "ALERT", // ADHAN | ALERT
    val addedAtMillis: Long = System.currentTimeMillis()
)

@Entity(tableName = "sunnah_rawatib_progress")
data class SunnahRawatibProgressEntity(
    @PrimaryKey val id: Int = 1,
    val currentDateIso: String = "",
    val fajrBefore: Int = 0,
    val dhuhrBefore: Int = 0,
    val dhuhrAfter: Int = 0,
    val maghribAfter: Int = 0,
    val ishaAfter: Int = 0,
    val totalCompletedDays: Int = 0,
    val consecutiveCompletedDays: Int = 0,
    val lastCompletedDateIso: String = ""
) {
    val dailyTotal: Int get() = fajrBefore + dhuhrBefore + dhuhrAfter + maghribAfter + ishaAfter
}

@Entity(
    tableName = "dhikr_items",
    indices = [Index("categoryKey"), Index("stableKey")]
)
data class DhikrItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val categoryKey: String,
    val text: String,
    val source: String = "",
    val reference: String = "",
    val targetCount: Int = 1,
    val remainingCount: Int = 1,
    val isEnabled: Boolean = true,
    val sortOrder: Int = 0,
    val isUserAdded: Boolean = false,
    val stableKey: String = "",
    val originalNumber: Int = 0,
    val hasRepeatCount: Boolean = true,
    val completedCount: Int = 0,
    val isCompleted: Boolean = false,
    val isModifiedByUser: Boolean = false,
    val isDeleted: Boolean = false,
    val sectionTitleLabel: String = "",
    val subSectionKey: String = ""
)

@Entity(tableName = "tasbeeh_items")
data class TasbeehEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val dhikrText: String,
    val currentCount: Int = 0,
    val targetCount: Int = 33,
    val completedRounds: Int = 0,
    val colorKey: String = "IDENTITY",
    val soundEnabled: Boolean = false,
    val hapticEnabled: Boolean = true,
    val sortOrder: Int = 0,
    val createdAtMillis: Long = System.currentTimeMillis()
)

@Entity(tableName = "time_block_categories")
data class TimeBlockCategoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val colorKey: String = "EMERALD"
)

@Entity(
    tableName = "calendar_events",
    indices = [Index("startEpochMillis"), Index("categoryId"), Index("recurrenceSeriesId"), Index("sourceType")]
)
data class CalendarEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val description: String = "",
    val location: String = "",
    val startEpochMillis: Long,
    val endEpochMillis: Long,
    val isTimeBlock: Boolean = false,
    val categoryId: Long? = null,
    val colorOverrideKey: String? = null,
    val effectiveColorKey: String = "ROYAL_BLUE",
    val recurrenceType: String = "NONE",
    val recurrenceInterval: Int = 1,
    val recurrenceUnit: String = "DAY", // DAY | WEEK | MONTH | YEAR
    val recurrenceWeekdaysCsv: String = "",
    val recurrenceStartDateIso: String? = null,
    val recurrenceEndDateIso: String? = null,
    val recurrenceOrdinal: Int = 1,
    val recurrenceMissingDayPolicy: String = "LAST_DAY",
    val recurrenceEndEpochMillis: Long? = null,
    val recurrenceCount: Int? = null,
    val recurrenceSeriesId: String? = null,
    val isExceptionOverride: Boolean = false,
    val exceptionOriginalDateIso: String? = null,
    val isDeletedOccurrence: Boolean = false,
    val reminderMinutesBefore: Int = 15,
    val reminderEnabled: Boolean = true,
    val alertMode: String = "POPUP",
    val alertSoundKey: String = "DEFAULT",
    val alertSoundUri: String? = null,
    val shakeToDismiss: Boolean = false,
    val shakeOnlyMode: String = "INHERIT", // INHERIT | ON | OFF
    val autoVibrate: Boolean = true,
    // Bidirectional canonical source link
    val sourceType: String = "MANUAL", // MANUAL | LESSON | EXAM | ASSIGNMENT | STUDY_SESSION | PROJECT | APPOINTMENT | OCCASION | MEDICATION | FINANCIAL | TRIP | TRIP_STOP | TASK
    val sourceId: Long? = null,
    val sakinahSessionId: Long? = null,
    val sakinahCreatedForEvent: Boolean = false,
    val isHiddenFromCalendar: Boolean = false
)

@Entity(tableName = "tasks", indices = [Index("dueDateIso"), Index("parentTaskId"), Index("trashDeletedAtMillis")])
data class TaskEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val notes: String = "",
    val dueDateIso: String? = null,
    val hasTime: Boolean = false,
    val dueTimeHour: Int? = null,
    val dueTimeMinute: Int? = null,
    val startEpochMillis: Long? = null,
    val dueEpochMillis: Long? = null,
    val originalDueDateIso: String? = null,
    val priority: String = "MEDIUM", // LOW | MEDIUM | HIGH | URGENT
    val status: String = "NOT_STARTED", // NOT_STARTED | IN_PROGRESS | COMPLETED | POSTPONED | CANCELLED
    val colorKey: String = "ROYAL_BLUE",
    val parentTaskId: Long? = null,
    val folderId: Long? = null,
    val projectId: Long? = null,
    val linkedAppointmentId: Long? = null,
    val linkedStudyItemId: Long? = null,
    val linkedTripId: Long? = null,
    val linkedOccasionId: Long? = null,
    val linkedSakinahPresetId: Long? = null,
    val recurrenceType: String = "NONE",
    val recurrenceInterval: Int = 1,
    val recurrenceUnit: String = "DAY",
    val recurrenceWeekdaysCsv: String = "",
    val recurrenceStartDateIso: String? = null,
    val recurrenceEndDateIso: String? = null,
    val reminderOffsetsCsv: String = "",
    val reminderEnabled: Boolean = false,
    val alertSoundKey: String = "DEFAULT",
    val alertSoundUri: String? = null,
    val isCompleted: Boolean = false,
    val completedAtMillis: Long? = null,
    val trashDeletedAtMillis: Long? = null,
    val sortOrder: Int = 0,
    val createdAtMillis: Long = System.currentTimeMillis()
)

@Entity(tableName = "notes", indices = [Index("isPinned"), Index("isArchived"), Index("trashDeletedAtMillis")])
data class NoteEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val content: String,
    val noteType: String = "TEXT",      // TEXT | CHECKLIST
    val checklistJson: String = "",     // Optional checklist items JSON/lines
    val richSpansJson: String = "",     // Optional rich text formatting spans
    val tableJson: String = "",         // Optional editable table data
    val drawingJson: String = "",       // Optional freehand drawing paths (no OCR)
    val colorKey: String = "DEFAULT",
    val isPinned: Boolean = false,
    val isArchived: Boolean = false,
    val sortOrder: Int = 0,
    val isLocked: Boolean = false,
    val lockMethod: String = "NONE",    // NONE | PASSWORD | BIOMETRIC_PIN
    val passwordSalt: String? = null,
    val passwordHash: String? = null,
    val lockedCipherText: String? = null,
    val lockVisibilityMode: String = "TITLE_ONLY", // HIDDEN | TITLE_ONLY | ANONYMOUS
    val reminderEnabled: Boolean = false,
    val reminderEpochMillis: Long? = null,
    val reminderSoundKey: String = "DEFAULT",
    val reminderSoundUri: String? = null,
    val trashDeletedAtMillis: Long? = null,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis()
)

@Entity(tableName = "occasions")
data class OccasionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val category: String,
    val dateIso: String,
    val isHijriBased: Boolean = false,
    val hijriYear: Int? = null,
    val hijriMonth: Int? = null,
    val hijriDay: Int? = null,
    val timeText: String = "",
    val description: String = "",
    val coverImagePath: String? = null,
    val relatedPeople: String = "",
    val location: String = "",
    val locationLink: String = "",
    val highlightColorKey: String? = null,
    val attachmentsCsv: String = "",
    val checklistText: String = "",
    val budgetText: String = "",
    val privateNotes: String = "",
    val recurrenceType: String = "ANNUAL",
    val recurrenceInterval: Int = 1,
    val recurrenceUnit: String = "YEAR",
    val recurrenceWeekdaysCsv: String = "",
    val recurrenceStartDateIso: String? = null,
    val recurrenceEndDateIso: String? = null,
    val showAgeOrYears: Boolean = false,
    val baseYear: Int? = null,
    val reminderOffsetsCsv: String = "1440,0",
    val alertMode: String = "POPUP",
    val alertSoundKey: String = "DEFAULT",
    val alertSoundUri: String? = null
)

@Entity(tableName = "medication_people")
data class MedicationPersonEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String
)

@Entity(tableName = "medications")
data class MedicationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val photoPath: String? = null,
    val form: String = "TABLET",
    val doseText: String,
    val personIdsCsv: String = "",
    val startDateIso: String,
    val endDateIso: String? = null,
    val isOngoing: Boolean = true,
    val schedulePattern: String = "EXACT_TIMES",
    val intervalHours: Int = 8,
    val timesPerDay: Int = 2,
    val exactTimesCsv: String = "08:00,20:00",
    val weekdaysCsv: String = "",
    val instructions: String = "",
    val prescriber: String = "",
    val notes: String = "",
    val alertSoundKey: String = "SOFT_BELL",
    val alertSoundUri: String? = null,
    val alertVolume: Float = 0.85f,
    val alertMode: String = "FULLSCREEN",
    val keepOverdueUntilAction: Boolean = true,
    val historyEnabled: Boolean = true,
    val pausedUntilEpochMillis: Long? = null,
    val stockEnabled: Boolean = false,
    val currentStock: Int = 0,
    val lowStockThreshold: Int = 5,
    val attachmentsCsv: String = ""
)

@Entity(
    tableName = "medication_doses",
    indices = [Index("medicationId"), Index("personId"), Index("scheduledEpochMillis")]
)
data class MedicationDoseLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val medicationId: Long,
    val medicationName: String,
    val personId: Long,
    val personName: String,
    val scheduledEpochMillis: Long,
    val status: String = "PENDING",
    val recordedAtMillis: Long? = null
)

@Entity(tableName = "medication_reminders", indices = [Index("medicationId")])
data class MedicationReminderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val medicationId: Long,
    val label: String = "",
    val hour24: Int = 8,
    val minute: Int = 0,
    val isEnabled: Boolean = true,
    val recurrenceType: String = "DAILY", // NONE | DAILY | WEEKLY | MONTHLY | YEARLY | CUSTOM
    val recurrenceInterval: Int = 1,
    val recurrenceUnit: String = "DAY",
    val weekdaysCsv: String = "", // 1=Mon..7=Sun
    val dayOfMonth: Int = 1,
    val startDateIso: String = "",
    val endDateIso: String? = null,
    val soundKey: String = "SOFT_BELL",
    val soundUri: String? = null,
    val alertMode: String = "FULLSCREEN", // POPUP | FULLSCREEN | STANDARD
    val volume: Float = 0.85f
)

@Entity(tableName = "financial_obligations")
data class FinancialObligationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val typeKey: String = "BILLS",
    val direction: String = "OWED_BY_ME",
    val partyName: String = "",
    val partyPhone: String = "",
    val accountOrWallet: String = "",
    val paymentMethod: String = "",
    val paymentDetails: String = "",
    val paymentLink: String = "",
    val currencyCode: String = "SAR",
    val totalAmount: Double,
    val paidAmount: Double = 0.0,
    val installmentCount: Int = 1,
    val installmentDistribution: String = "EQUAL",
    val dueDateEpochMillis: Long,
    val recurrenceType: String = "NONE",
    val recurrenceInterval: Int = 1,
    val recurrenceUnit: String = "MONTH",
    val recurrenceWeekdaysCsv: String = "",
    val recurrenceStartDateIso: String? = null,
    val recurrenceEndDateIso: String? = null,
    val recurrenceDaysOfMonthCsv: String = "",
    val recurrenceMonthsCsv: String = "",
    val missingDayPolicy: String = "LAST_DAY",
    val reminderOffsetsCsv: String = "1440,0",
    val isSettled: Boolean = false,
    val isEnabled: Boolean = true,
    val alertMode: String = "POPUP",
    val alertSoundKey: String = "DEFAULT",
    val alertSoundUri: String? = null
)

@Entity(
    tableName = "financial_installments",
    indices = [Index("obligationId")]
)
data class FinancialInstallmentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val obligationId: Long,
    val installmentNumber: Int,
    val amount: Double,
    val paidAmount: Double = 0.0,
    val dueDateEpochMillis: Long,
    val occurrenceDateIso: String? = null,
    val isPaid: Boolean = false,
    val isSkipped: Boolean = false,
    val notes: String = "",
    val paidAtMillis: Long? = null
)

@Entity(
    tableName = "financial_payments",
    indices = [Index("obligationId")]
)
data class FinancialPaymentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val obligationId: Long,
    val amount: Double,
    val paidAtMillis: Long,
    val method: String = "",
    val notes: String = ""
)

@Entity(tableName = "study_events")
data class StudyEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val subject: String = "",
    val type: String = "STUDY",
    val dateEpochMillis: Long,
    val notes: String = ""
)

/**
 * Per-instance pinned note mapping for the Notes home-screen widget.
 * Never exposes unrelated notes when unconfigured or deleted.
 */
@Entity(tableName = "widget_note_pins")
data class WidgetNotePinEntity(
    @PrimaryKey val appWidgetId: Int,
    val noteId: Long,
    val updatedAtMillis: Long = System.currentTimeMillis()
)
