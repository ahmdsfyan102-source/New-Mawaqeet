package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        // Core v1 tables (extended cleanly in v2)
        AppSettingsEntity::class,
        PrayerConfigEntity::class,
        SunnahRawatibProgressEntity::class,
        DhikrItemEntity::class,
        TasbeehEntity::class,
        TimeBlockCategoryEntity::class,
        CalendarEventEntity::class,
        TaskEntity::class,
        NoteEntity::class,
        OccasionEntity::class,
        MedicationPersonEntity::class,
        MedicationEntity::class,
        MedicationDoseLogEntity::class,
        FinancialObligationEntity::class,
        FinancialInstallmentEntity::class,
        FinancialPaymentEntity::class,
        StudyEventEntity::class,
        // v2 GeoNames offline database
        // v2 Study (6 subsections)
        StudySubjectEntity::class,
        StudyItemEntity::class,
        StudySubjectCrossRef::class,
        StudyStatHistoryEntity::class,
        // v2 Travel & Trips
        TripEntity::class,
        TripStopEntity::class,
        TripBookingEntity::class,
        TripTravelerEntity::class,
        TripAttachmentEntity::class,
        TripReminderEntity::class,
        // v2 Notes extensions
        NoteFolderEntity::class,
        NoteFolderCrossRef::class,
        NoteLabelEntity::class,
        NoteLabelCrossRef::class,
        NoteAttachmentEntity::class,
        // v2 Tasks extensions
        TaskFolderEntity::class,
        TaskCategoryEntity::class,
        TaskCategoryCrossRef::class,
        TaskProjectEntity::class,
        TaskHistoryEntity::class,
        // v2 Sakinah
        SakinahAppListEntity::class,
        SakinahPresetEntity::class,
        SakinahScheduleEntity::class,
        SakinahActiveSessionEntity::class,
        SakinahBlockedWebsiteEntity::class,
        SakinahDailyLimitEntity::class,
        // v2 Notification Groups & Local Backups
        NotificationGroupEntity::class,
        BackupMetadataEntity::class,
        // v3 Occasion attachments & changeable Home card items
        OccasionAttachmentEntity::class,
        BallighooItemEntity::class,
        // v7 Custom imported sounds
        CustomSoundEntity::class,
        // v8 Multiple prayer/medication notifications & travel prep checklist tasks
        PrayerNotificationEntity::class,
        MedicationReminderEntity::class,
        TripPrepTaskEntity::class,
        // v11 Home-screen Notes widget pin mapping
        WidgetNotePinEntity::class,
        // v12 Exact parent-task completion rollback snapshots & multi-period quiet hours
        TaskCompletionSnapshotEntity::class,
        QuietHoursPeriodEntity::class,
        // v15 Stable UUID identity mapping & recovery journal for Advanced Selective Backup
        BackupSyncIdentityEntity::class,
        BackupRecoveryJournalEntity::class
    ],
    version = 17,
    exportSchema = false
)
abstract class MawaqeetDatabase : RoomDatabase() {
    abstract fun settingsDao(): SettingsDao
    abstract fun customSoundDao(): CustomSoundDao
    abstract fun dhikrDao(): DhikrDao
    abstract fun tasbeehDao(): TasbeehDao
    abstract fun calendarDao(): CalendarDao
    abstract fun lifeModulesDao(): LifeModulesDao
    abstract fun studyDao(): StudyDao
    abstract fun travelDao(): TravelDao
    abstract fun notesExtendedDao(): NotesExtendedDao
    abstract fun tasksExtendedDao(): TasksExtendedDao
    abstract fun sakinahDao(): SakinahDao
    abstract fun systemMetaDao(): SystemMetaDao
    abstract fun occasionAttachmentDao(): OccasionAttachmentDao
    abstract fun ballighooDao(): BallighooDao
    abstract fun widgetNotePinDao(): WidgetNotePinDao
    abstract fun quietHoursDao(): QuietHoursDao

    companion object {
        const val DB_NAME = "mawaqeet_local.db"

        /**
         * Explicit non-destructive migration preserving ALL v1 user rows.
         */
        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // 1. Extend app_settings with Prompt 2 columns (keeping all existing values!)
                val settingsCols = listOf(
                    "themeMode TEXT NOT NULL DEFAULT 'LIGHT'",
                    "highContrast INTEGER NOT NULL DEFAULT 0",
                    "textScaleDelta REAL NOT NULL DEFAULT 0.0",
                    "globalSoundVolume REAL NOT NULL DEFAULT 0.85",
                    "customSoundUri TEXT",
                    "primaryCalendarSystem TEXT NOT NULL DEFAULT 'HIJRI'",
                    "dateFormatPattern TEXT NOT NULL DEFAULT 'd MMMM yyyy'",
                    "adminRegion TEXT NOT NULL DEFAULT ''",
                    "geoNameId INTEGER NOT NULL DEFAULT 0",
                    "globalNotifsEnabled INTEGER NOT NULL DEFAULT 1",
                    "quietHoursEnabled INTEGER NOT NULL DEFAULT 0",
                    "quietHoursStart TEXT NOT NULL DEFAULT '22:00'",
                    "quietHoursEnd TEXT NOT NULL DEFAULT '06:00'",
                    "quietHoursExemptCsv TEXT NOT NULL DEFAULT 'PRAYER,MEDICATION,SAKINAH'",
                    "hideSensitiveNotifContent INTEGER NOT NULL DEFAULT 0",
                    "homeGridLayout TEXT NOT NULL DEFAULT 'THREE_COL'",
                    "homeOrderCsv TEXT NOT NULL DEFAULT '${AppSettingsEntity.DEFAULT_HOME_ORDER_CSV}'",
                    "bottomNavCsv TEXT NOT NULL DEFAULT '${AppSettingsEntity.DEFAULT_BOTTOM_NAV_CSV}'",
                    "lastCalendarType INTEGER NOT NULL DEFAULT 0",
                    "defaultCalendarType INTEGER NOT NULL DEFAULT 0",
                    "showReligiousOccasions INTEGER NOT NULL DEFAULT 1",
                    "calendarPastRetentionMode TEXT NOT NULL DEFAULT 'RETAIN_ALL'",
                    "calendarPastRetentionDays INTEGER NOT NULL DEFAULT 90",
                    "timeBlockStartHour INTEGER NOT NULL DEFAULT 0",
                    "timeBlockEndHour INTEGER NOT NULL DEFAULT 24",
                    "retainTravelHistory INTEGER NOT NULL DEFAULT 0",
                    "notesViewMode TEXT NOT NULL DEFAULT 'GRID'",
                    "notesSortMode TEXT NOT NULL DEFAULT 'MODIFIED'",
                    "showNotesTrashOnHome INTEGER NOT NULL DEFAULT 0",
                    "tasksDefaultView TEXT NOT NULL DEFAULT 'LIST'",
                    "tasksOverduePolicy TEXT NOT NULL DEFAULT 'KEEP_OVERDUE'",
                    "sakinahEnabled INTEGER NOT NULL DEFAULT 1",
                    "sakinahSessionDisplayStyle TEXT NOT NULL DEFAULT 'CARDS'",
                    "sakinahBlockDisplayStyle TEXT NOT NULL DEFAULT 'FULLSCREEN'",
                    "sakinahBlockPhrase TEXT NOT NULL DEFAULT 'توقف قليلاً وركّز على ما ينفعك'",
                    "sakinahFavAppsCsv TEXT NOT NULL DEFAULT ''",
                    "sakinahSoundEnabled INTEGER NOT NULL DEFAULT 1",
                    "sakinahHapticEnabled INTEGER NOT NULL DEFAULT 1",
                    "sakinahEmergencyPinHash TEXT",
                    "appLockEnabled INTEGER NOT NULL DEFAULT 0",
                    "appLockMethod TEXT NOT NULL DEFAULT 'PIN'",
                    "appLockPinHash TEXT",
                    "appLockSalt TEXT",
                    "appLockTimeoutSeconds INTEGER NOT NULL DEFAULT 0",
                    "recentAppsPrivacyEnabled INTEGER NOT NULL DEFAULT 0",
                    "autoBackupEnabled INTEGER NOT NULL DEFAULT 0",
                    "autoBackupFreq TEXT NOT NULL DEFAULT 'WEEKLY'",
                    "autoBackupMode TEXT NOT NULL DEFAULT 'FIXED_TIME'",
                    "autoBackupTime TEXT NOT NULL DEFAULT '03:00'",
                    "autoBackupIntervalDays INTEGER NOT NULL DEFAULT 7",
                    "autoBackupUri TEXT",
                    "autoBackupMaxCount INTEGER NOT NULL DEFAULT 0",
                    "lastBackupEpochMillis INTEGER NOT NULL DEFAULT 0",
                    "widgetDesignKey TEXT NOT NULL DEFAULT 'CLASSIC'",
                    "widgetTransparency REAL NOT NULL DEFAULT 0.92",
                    "widgetAccentKey TEXT NOT NULL DEFAULT 'IDENTITY'",
                    "supportTelegramUrl TEXT NOT NULL DEFAULT ''",
                    "aboutVersion TEXT NOT NULL DEFAULT '1.0.0'"
                )
                settingsCols.forEach { col ->
                    db.execSQL("ALTER TABLE app_settings ADD COLUMN $col")
                }
                db.execSQL("UPDATE app_settings SET themeMode = CASE WHEN isDarkMode = 1 THEN 'DARK' ELSE 'LIGHT' END")

                // 2. Extend calendar_events
                listOf(
                    "sourceType TEXT NOT NULL DEFAULT 'MANUAL'",
                    "sourceId INTEGER",
                    "sakinahSessionId INTEGER",
                    "sakinahCreatedForEvent INTEGER NOT NULL DEFAULT 0",
                    "isHiddenFromCalendar INTEGER NOT NULL DEFAULT 0"
                ).forEach { db.execSQL("ALTER TABLE calendar_events ADD COLUMN $it") }
                db.execSQL("CREATE INDEX IF NOT EXISTS index_calendar_events_sourceType ON calendar_events(sourceType)")

                // 3. Extend tasks
                listOf(
                    "startEpochMillis INTEGER",
                    "dueEpochMillis INTEGER",
                    "originalDueDateIso TEXT",
                    "priority TEXT NOT NULL DEFAULT 'MEDIUM'",
                    "status TEXT NOT NULL DEFAULT 'NOT_STARTED'",
                    "colorKey TEXT NOT NULL DEFAULT 'ROYAL_BLUE'",
                    "parentTaskId INTEGER",
                    "folderId INTEGER",
                    "projectId INTEGER",
                    "linkedAppointmentId INTEGER",
                    "linkedStudyItemId INTEGER",
                    "linkedTripId INTEGER",
                    "linkedOccasionId INTEGER",
                    "linkedSakinahPresetId INTEGER",
                    "recurrenceType TEXT NOT NULL DEFAULT 'NONE'",
                    "recurrenceInterval INTEGER NOT NULL DEFAULT 1",
                    "reminderOffsetsCsv TEXT NOT NULL DEFAULT ''",
                    "trashDeletedAtMillis INTEGER",
                    "sortOrder INTEGER NOT NULL DEFAULT 0"
                ).forEach { db.execSQL("ALTER TABLE tasks ADD COLUMN $it") }
                db.execSQL("UPDATE tasks SET status = CASE WHEN isCompleted = 1 THEN 'COMPLETED' ELSE 'NOT_STARTED' END")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_tasks_parentTaskId ON tasks(parentTaskId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_tasks_trashDeletedAtMillis ON tasks(trashDeletedAtMillis)")

                // 4. Extend notes
                listOf(
                    "richSpansJson TEXT NOT NULL DEFAULT ''",
                    "tableJson TEXT NOT NULL DEFAULT ''",
                    "drawingJson TEXT NOT NULL DEFAULT ''",
                    "colorKey TEXT NOT NULL DEFAULT 'DEFAULT'",
                    "isPinned INTEGER NOT NULL DEFAULT 0",
                    "isArchived INTEGER NOT NULL DEFAULT 0",
                    "sortOrder INTEGER NOT NULL DEFAULT 0",
                    "isLocked INTEGER NOT NULL DEFAULT 0",
                    "passwordSalt TEXT",
                    "passwordHash TEXT",
                    "lockedCipherText TEXT",
                    "lockVisibilityMode TEXT NOT NULL DEFAULT 'TITLE_ONLY'",
                    "trashDeletedAtMillis INTEGER",
                    "createdAtMillis INTEGER NOT NULL DEFAULT 0"
                ).forEach { db.execSQL("ALTER TABLE notes ADD COLUMN $it") }
                db.execSQL("UPDATE notes SET createdAtMillis = updatedAtMillis WHERE createdAtMillis = 0")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_notes_isPinned ON notes(isPinned)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_notes_isArchived ON notes(isArchived)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_notes_trashDeletedAtMillis ON notes(trashDeletedAtMillis)")

                // 5. GeoNames table & indexes
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS geonames_places (
                        geoNameId INTEGER NOT NULL PRIMARY KEY,
                        name TEXT NOT NULL,
                        asciiName TEXT NOT NULL,
                        countryName TEXT NOT NULL,
                        countryIso TEXT NOT NULL,
                        admin1 TEXT NOT NULL,
                        admin2 TEXT NOT NULL,
                        latitude REAL NOT NULL,
                        longitude REAL NOT NULL,
                        featureClass TEXT NOT NULL,
                        featureCode TEXT NOT NULL,
                        population INTEGER NOT NULL,
                        timeZoneId TEXT NOT NULL,
                        alternateNames TEXT NOT NULL
                    )"""
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_geonames_places_name ON geonames_places(name)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_geonames_places_asciiName ON geonames_places(asciiName)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_geonames_places_countryIso ON geonames_places(countryIso)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_geonames_places_population ON geonames_places(population)")

                // 6. Study tables
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS study_subjects (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        name TEXT NOT NULL,
                        colorKey TEXT NOT NULL,
                        iconKey TEXT NOT NULL,
                        emoji TEXT NOT NULL,
                        notes TEXT NOT NULL,
                        createdAtMillis INTEGER NOT NULL
                    )"""
                )
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS study_items (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        itemType TEXT NOT NULL,
                        title TEXT NOT NULL,
                        description TEXT NOT NULL,
                        location TEXT NOT NULL,
                        startEpochMillis INTEGER NOT NULL,
                        endEpochMillis INTEGER NOT NULL,
                        status TEXT NOT NULL,
                        scoreText TEXT NOT NULL,
                        maxScoreText TEXT NOT NULL,
                        colorKey TEXT NOT NULL,
                        calendarEventId INTEGER,
                        sakinahPresetId INTEGER,
                        createdAtMillis INTEGER NOT NULL
                    )"""
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_study_items_itemType ON study_items(itemType)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_study_items_startEpochMillis ON study_items(startEpochMillis)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_study_items_calendarEventId ON study_items(calendarEventId)")
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS study_subject_cross_ref (
                        studyItemId INTEGER NOT NULL,
                        subjectId INTEGER NOT NULL,
                        PRIMARY KEY(studyItemId, subjectId)
                    )"""
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_study_subject_cross_ref_subjectId ON study_subject_cross_ref(subjectId)")
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS study_stat_history (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        itemType TEXT NOT NULL,
                        titleSnapshot TEXT NOT NULL,
                        subjectNamesSnapshot TEXT NOT NULL,
                        durationMinutes INTEGER NOT NULL,
                        status TEXT NOT NULL,
                        scoreValue REAL,
                        recordedAtMillis INTEGER NOT NULL
                    )"""
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_study_stat_history_itemType ON study_stat_history(itemType)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_study_stat_history_recordedAtMillis ON study_stat_history(recordedAtMillis)")

                // 7. Travel tables
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS trips (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        title TEXT NOT NULL,
                        tripType TEXT NOT NULL,
                        origin TEXT NOT NULL,
                        destination TEXT NOT NULL,
                        startEpochMillis INTEGER NOT NULL,
                        endEpochMillis INTEGER NOT NULL,
                        notes TEXT NOT NULL,
                        budgetTickets REAL NOT NULL,
                        budgetAccommodation REAL NOT NULL,
                        budgetTransport REAL NOT NULL,
                        budgetOther REAL NOT NULL,
                        currencyCode TEXT NOT NULL,
                        calendarEventId INTEGER,
                        isArchived INTEGER NOT NULL,
                        trashDeletedAtMillis INTEGER,
                        createdAtMillis INTEGER NOT NULL
                    )"""
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_trips_startEpochMillis ON trips(startEpochMillis)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_trips_trashDeletedAtMillis ON trips(trashDeletedAtMillis)")
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS trip_stops (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        tripId INTEGER NOT NULL,
                        name TEXT NOT NULL,
                        arrivalEpochMillis INTEGER NOT NULL,
                        departureEpochMillis INTEGER NOT NULL,
                        locationNotes TEXT NOT NULL,
                        sortOrder INTEGER NOT NULL,
                        calendarEventId INTEGER
                    )"""
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_trip_stops_tripId ON trip_stops(tripId)")
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS trip_bookings (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        tripId INTEGER NOT NULL,
                        bookingType TEXT NOT NULL,
                        providerName TEXT NOT NULL,
                        referenceCode TEXT NOT NULL,
                        details TEXT NOT NULL,
                        cost REAL NOT NULL
                    )"""
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_trip_bookings_tripId ON trip_bookings(tripId)")
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS trip_travelers (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        tripId INTEGER NOT NULL,
                        fullName TEXT NOT NULL,
                        roleOrNote TEXT NOT NULL
                    )"""
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_trip_travelers_tripId ON trip_travelers(tripId)")
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS trip_attachments (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        tripId INTEGER NOT NULL,
                        displayName TEXT NOT NULL,
                        localPath TEXT NOT NULL,
                        mimeType TEXT NOT NULL,
                        sizeBytes INTEGER NOT NULL,
                        addedAtMillis INTEGER NOT NULL
                    )"""
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_trip_attachments_tripId ON trip_attachments(tripId)")
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS trip_reminders (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        tripId INTEGER NOT NULL,
                        minutesBefore INTEGER NOT NULL,
                        label TEXT NOT NULL,
                        isEnabled INTEGER NOT NULL
                    )"""
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_trip_reminders_tripId ON trip_reminders(tripId)")

                // 8. Notes extended tables
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS note_folders (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        name TEXT NOT NULL,
                        parentFolderId INTEGER,
                        colorKey TEXT NOT NULL,
                        sortOrder INTEGER NOT NULL
                    )"""
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_note_folders_parentFolderId ON note_folders(parentFolderId)")
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS note_folder_cross_ref (
                        noteId INTEGER NOT NULL,
                        folderId INTEGER NOT NULL,
                        PRIMARY KEY(noteId, folderId)
                    )"""
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_note_folder_cross_ref_folderId ON note_folder_cross_ref(folderId)")
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS note_labels (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        name TEXT NOT NULL,
                        colorKey TEXT NOT NULL
                    )"""
                )
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS note_label_cross_ref (
                        noteId INTEGER NOT NULL,
                        labelId INTEGER NOT NULL,
                        PRIMARY KEY(noteId, labelId)
                    )"""
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_note_label_cross_ref_labelId ON note_label_cross_ref(labelId)")
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS note_attachments (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        noteId INTEGER NOT NULL,
                        attachmentType TEXT NOT NULL,
                        displayName TEXT NOT NULL,
                        localPath TEXT NOT NULL,
                        mimeType TEXT NOT NULL,
                        sizeBytes INTEGER NOT NULL,
                        durationMs INTEGER NOT NULL,
                        addedAtMillis INTEGER NOT NULL
                    )"""
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_note_attachments_noteId ON note_attachments(noteId)")

                // 9. Tasks extended tables
                db.execSQL("CREATE TABLE IF NOT EXISTS task_folders (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, name TEXT NOT NULL, colorKey TEXT NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS task_categories (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, name TEXT NOT NULL, colorKey TEXT NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS task_category_cross_ref (taskId INTEGER NOT NULL, categoryId INTEGER NOT NULL, PRIMARY KEY(taskId, categoryId))")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_task_category_cross_ref_categoryId ON task_category_cross_ref(categoryId)")
                db.execSQL("CREATE TABLE IF NOT EXISTS task_projects (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, name TEXT NOT NULL, description TEXT NOT NULL, colorKey TEXT NOT NULL)")
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS task_history (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        taskId INTEGER NOT NULL,
                        titleSnapshot TEXT NOT NULL,
                        action TEXT NOT NULL,
                        details TEXT NOT NULL,
                        recordedAtMillis INTEGER NOT NULL
                    )"""
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_task_history_taskId ON task_history(taskId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_task_history_recordedAtMillis ON task_history(recordedAtMillis)")

                // 10. Sakinah tables
                db.execSQL("CREATE TABLE IF NOT EXISTS sakinah_app_lists (packageName TEXT NOT NULL, appLabel TEXT NOT NULL, listScope TEXT NOT NULL, isAllowed INTEGER NOT NULL, PRIMARY KEY(packageName, listScope))")
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS sakinah_presets (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        name TEXT NOT NULL,
                        iconKey TEXT NOT NULL,
                        colorKey TEXT NOT NULL,
                        durationMinutes INTEGER NOT NULL,
                        mode TEXT NOT NULL,
                        customMessage TEXT NOT NULL,
                        soundEnabled INTEGER NOT NULL,
                        hapticEnabled INTEGER NOT NULL,
                        blockedPackagesCsv TEXT NOT NULL,
                        allowedPackagesCsv TEXT NOT NULL,
                        sortOrder INTEGER NOT NULL
                    )"""
                )
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS sakinah_schedules (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        title TEXT NOT NULL,
                        startMinutesOfDay INTEGER NOT NULL,
                        endMinutesOfDay INTEGER NOT NULL,
                        weekdaysCsv TEXT NOT NULL,
                        mode TEXT NOT NULL,
                        presetId INTEGER,
                        isPaused INTEGER NOT NULL,
                        skippedDateIso TEXT,
                        sourceType TEXT NOT NULL,
                        linkedEventId INTEGER,
                        createdAtMillis INTEGER NOT NULL
                    )"""
                )
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS sakinah_active_sessions (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        title TEXT NOT NULL,
                        sourceType TEXT NOT NULL,
                        mode TEXT NOT NULL,
                        startEpochMillis INTEGER NOT NULL,
                        endEpochMillis INTEGER,
                        isActive INTEGER NOT NULL,
                        endReason TEXT NOT NULL,
                        linkedEventId INTEGER,
                        blockedPackagesCsv TEXT NOT NULL,
                        allowedPackagesCsv TEXT NOT NULL,
                        customMessage TEXT NOT NULL
                    )"""
                )
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS sakinah_geofences (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        name TEXT NOT NULL,
                        iconKey TEXT NOT NULL,
                        colorKey TEXT NOT NULL,
                        latitude REAL NOT NULL,
                        longitude REAL NOT NULL,
                        radiusMeters REAL NOT NULL,
                        triggerType TEXT NOT NULL,
                        extensionMinutes INTEGER NOT NULL,
                        extensionAnchor TEXT NOT NULL,
                        mode TEXT NOT NULL,
                        blockedPackagesCsv TEXT NOT NULL,
                        allowedPackagesCsv TEXT NOT NULL,
                        isEnabled INTEGER NOT NULL,
                        lastConfirmedInside INTEGER NOT NULL
                    )"""
                )
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS sakinah_geofence_logs (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        geofenceId INTEGER NOT NULL,
                        geofenceName TEXT NOT NULL,
                        eventType TEXT NOT NULL,
                        details TEXT NOT NULL,
                        timestampMillis INTEGER NOT NULL
                    )"""
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_sakinah_geofence_logs_timestampMillis ON sakinah_geofence_logs(timestampMillis)")
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS sakinah_daily_limits (
                        targetKey TEXT NOT NULL PRIMARY KEY,
                        displayLabel TEXT NOT NULL,
                        limitMinutes INTEGER NOT NULL,
                        usedMinutesToday INTEGER NOT NULL,
                        isEnabled INTEGER NOT NULL,
                        isLockedToday INTEGER NOT NULL,
                        isExceptionAllowed INTEGER NOT NULL,
                        lastResetDateIso TEXT NOT NULL
                    )"""
                )

                // 11. System meta tables
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS notification_groups (
                        groupKey TEXT NOT NULL PRIMARY KEY,
                        labelAr TEXT NOT NULL,
                        inheritGlobal INTEGER NOT NULL,
                        enabledOverride INTEGER NOT NULL,
                        soundOverride INTEGER NOT NULL,
                        hapticOverride INTEGER NOT NULL,
                        alertModeOverride TEXT NOT NULL
                    )"""
                )
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS backup_metadata (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        displayName TEXT NOT NULL,
                        uriString TEXT NOT NULL,
                        sizeBytes INTEGER NOT NULL,
                        isEncrypted INTEGER NOT NULL,
                        schemaVersion INTEGER NOT NULL,
                        createdAtMillis INTEGER NOT NULL,
                        status TEXT NOT NULL
                    )"""
                )
            }
        }

        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val newSettingsCols = listOf(
                    "salawatDailyCount INTEGER NOT NULL DEFAULT 0",
                    "salawatDateIso TEXT NOT NULL DEFAULT ''",
                    "ballighooItemIndex INTEGER NOT NULL DEFAULT 0",
                    "appLockPatternHash TEXT",
                    "appLockPatternSalt TEXT",
                    "autoBackupLastStatus TEXT NOT NULL DEFAULT ''",
                    "autoBackupLastError TEXT NOT NULL DEFAULT ''",
                    "autoBackupLastRunMillis INTEGER NOT NULL DEFAULT 0"
                )
                newSettingsCols.forEach { col ->
                    db.execSQL("ALTER TABLE app_settings ADD COLUMN $col")
                }

                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS occasion_attachments (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        occasionId INTEGER NOT NULL,
                        displayName TEXT NOT NULL,
                        localPath TEXT NOT NULL,
                        mimeType TEXT NOT NULL,
                        sizeBytes INTEGER NOT NULL,
                        addedAtMillis INTEGER NOT NULL
                    )"""
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_occasion_attachments_occasionId ON occasion_attachments(occasionId)")

                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS ballighoo_items (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        text TEXT NOT NULL,
                        sourceLabel TEXT NOT NULL,
                        isUserAdded INTEGER NOT NULL,
                        sortOrder INTEGER NOT NULL,
                        createdAtMillis INTEGER NOT NULL
                    )"""
                )
            }
        }

        /**
         * GeoNames is a rebuildable reference catalogue, not user data. Version 4 moves it to a
         * separate read-only SQLite asset and drops only the old derived cache. All user tables
         * and their rows are left untouched.
         */
        val MIGRATION_3_4: Migration = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DROP TABLE IF EXISTS geonames_places")
            }
        }

        /**
         * Non-destructive v4 -> v5 migration adding appearance customization, Home carousel config,
         * independent dhikr card progress, persistent prayer notification toggle, global alarm
         * shake-to-dismiss toggle, and Calendar draggable split-bar persistence.
         */
        val MIGRATION_4_5: Migration = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val cols = listOf(
                    "cornerRadiusDp REAL NOT NULL DEFAULT 18.0",
                    "appBgMode TEXT NOT NULL DEFAULT 'DEFAULT'",
                    "appBgColorHex TEXT NOT NULL DEFAULT ''",
                    "persistentPrayerNotifEnabled INTEGER NOT NULL DEFAULT 1",
                    "alarmShakeToDismissEnabled INTEGER NOT NULL DEFAULT 0",
                    "homeCarouselEnabled INTEGER NOT NULL DEFAULT 1",
                    "homeCarouselCategoriesCsv TEXT NOT NULL DEFAULT '${AppSettingsEntity.DEFAULT_CAROUSEL_CATEGORIES_CSV}'",
                    "homeCarouselShowIndicators INTEGER NOT NULL DEFAULT 1",
                    "homeCarouselMaxItems INTEGER NOT NULL DEFAULT 6",
                    "calendarSplitRatio REAL NOT NULL DEFAULT 0.48",
                    "calendarSplitMode TEXT NOT NULL DEFAULT 'BOTH'",
                    "dhikrCardStepIndex INTEGER NOT NULL DEFAULT 0",
                    "dhikrCardStepCount INTEGER NOT NULL DEFAULT 0",
                    "dhikrCardCompleted INTEGER NOT NULL DEFAULT 0"
                )
                cols.forEach { col ->
                    db.execSQL("ALTER TABLE app_settings ADD COLUMN $col")
                }
            }
        }

        /**
         * Non-destructive v5 -> v6 migration extending dhikr_items for full Adhkar sections,
         * stable idempotent keys, optional repeat counts, progress/completion tracking,
         * user modification markers, tombstone deletion, and Mosque independent subsections.
         */
        val MIGRATION_5_6: Migration = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val cols = listOf(
                    "stableKey TEXT NOT NULL DEFAULT ''",
                    "originalNumber INTEGER NOT NULL DEFAULT 0",
                    "hasRepeatCount INTEGER NOT NULL DEFAULT 1",
                    "completedCount INTEGER NOT NULL DEFAULT 0",
                    "isCompleted INTEGER NOT NULL DEFAULT 0",
                    "isModifiedByUser INTEGER NOT NULL DEFAULT 0",
                    "isDeleted INTEGER NOT NULL DEFAULT 0",
                    "sectionTitleLabel TEXT NOT NULL DEFAULT ''",
                    "subSectionKey TEXT NOT NULL DEFAULT ''"
                )
                cols.forEach { col ->
                    db.execSQL("ALTER TABLE dhikr_items ADD COLUMN $col")
                }
                db.execSQL("CREATE INDEX IF NOT EXISTS index_dhikr_items_categoryKey ON dhikr_items(categoryKey)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_dhikr_items_stableKey ON dhikr_items(stableKey)")
            }
        }

        /**
         * Non-destructive v6 -> v7 migration adding custom_sounds library table and per-alert
         * sound URI/key + full calendar-date recurrence rule columns across alert-bearing entities.
         */
        val MIGRATION_6_7: Migration = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS custom_sounds (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        displayName TEXT NOT NULL,
                        uriString TEXT NOT NULL,
                        scope TEXT NOT NULL,
                        addedAtMillis INTEGER NOT NULL
                    )"""
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_custom_sounds_scope ON custom_sounds(scope)")

                listOf(
                    "adhanSoundUri TEXT",
                    "preReminderSoundUri TEXT",
                    "postReminderSoundUri TEXT"
                ).forEach { db.execSQL("ALTER TABLE prayer_configs ADD COLUMN $it") }

                listOf(
                    "recurrenceUnit TEXT NOT NULL DEFAULT 'DAY'",
                    "recurrenceStartDateIso TEXT",
                    "recurrenceEndDateIso TEXT",
                    "alertSoundKey TEXT NOT NULL DEFAULT 'DEFAULT'",
                    "alertSoundUri TEXT"
                ).forEach { db.execSQL("ALTER TABLE calendar_events ADD COLUMN $it") }

                listOf(
                    "recurrenceUnit TEXT NOT NULL DEFAULT 'DAY'",
                    "recurrenceWeekdaysCsv TEXT NOT NULL DEFAULT ''",
                    "recurrenceStartDateIso TEXT",
                    "recurrenceEndDateIso TEXT",
                    "reminderEnabled INTEGER NOT NULL DEFAULT 0",
                    "alertSoundKey TEXT NOT NULL DEFAULT 'DEFAULT'",
                    "alertSoundUri TEXT"
                ).forEach { db.execSQL("ALTER TABLE tasks ADD COLUMN $it") }

                listOf(
                    "recurrenceInterval INTEGER NOT NULL DEFAULT 1",
                    "recurrenceUnit TEXT NOT NULL DEFAULT 'YEAR'",
                    "recurrenceWeekdaysCsv TEXT NOT NULL DEFAULT ''",
                    "recurrenceStartDateIso TEXT",
                    "recurrenceEndDateIso TEXT",
                    "alertSoundKey TEXT NOT NULL DEFAULT 'DEFAULT'",
                    "alertSoundUri TEXT"
                ).forEach { db.execSQL("ALTER TABLE occasions ADD COLUMN $it") }

                db.execSQL("ALTER TABLE medications ADD COLUMN alertSoundUri TEXT")

                listOf(
                    "recurrenceUnit TEXT NOT NULL DEFAULT 'MONTH'",
                    "recurrenceWeekdaysCsv TEXT NOT NULL DEFAULT ''",
                    "recurrenceStartDateIso TEXT",
                    "recurrenceEndDateIso TEXT",
                    "alertSoundKey TEXT NOT NULL DEFAULT 'DEFAULT'",
                    "alertSoundUri TEXT"
                ).forEach { db.execSQL("ALTER TABLE financial_obligations ADD COLUMN $it") }

                listOf(
                    "recurrenceType TEXT NOT NULL DEFAULT 'NONE'",
                    "recurrenceInterval INTEGER NOT NULL DEFAULT 1",
                    "recurrenceUnit TEXT NOT NULL DEFAULT 'WEEK'",
                    "recurrenceWeekdaysCsv TEXT NOT NULL DEFAULT ''",
                    "recurrenceStartDateIso TEXT",
                    "recurrenceEndDateIso TEXT",
                    "alertSoundKey TEXT NOT NULL DEFAULT 'DEFAULT'",
                    "alertSoundUri TEXT",
                    "alertMode TEXT NOT NULL DEFAULT 'POPUP'"
                ).forEach { db.execSQL("ALTER TABLE study_items ADD COLUMN $it") }

                listOf(
                    "alertMode TEXT NOT NULL DEFAULT 'POPUP'",
                    "alertSoundKey TEXT NOT NULL DEFAULT 'DEFAULT'",
                    "alertSoundUri TEXT"
                ).forEach { db.execSQL("ALTER TABLE trip_reminders ADD COLUMN $it") }
            }
        }

        /**
         * Non-destructive v7 -> v8 migration:
         * - Creates prayer_notifications, medication_reminders, trip_prep_tasks tables.
         * - Extends tasks (optional time), notes (checklist/reminders/lockMethod),
         *   financial_obligations/installments (flexible recurrence & per-occurrence tracking),
         *   and trip_reminders (exact triggerEpochMillis).
         * - Seeds prayer_notifications from existing prayer_configs and medication_reminders from medications.
         * - Migrates bottomNavCsv (obligatory_prayers -> prayer_hub), appointmentViewStyle (CARDS -> TIMELINE),
         *   tasksDefaultView (KANBAN -> STATISTICS), and overlayOrderMode (USER_ORDER -> APP_ORDER).
         */
        val MIGRATION_7_8: Migration = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // 1. prayer_notifications
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS prayer_notifications (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        prayerKey TEXT NOT NULL,
                        triggerType TEXT NOT NULL,
                        offsetMinutes INTEGER NOT NULL,
                        isEnabled INTEGER NOT NULL,
                        soundKey TEXT NOT NULL,
                        soundUri TEXT,
                        alertMode TEXT NOT NULL,
                        label TEXT NOT NULL,
                        volume REAL NOT NULL,
                        shakeToDismiss INTEGER NOT NULL,
                        autoVibrate INTEGER NOT NULL,
                        sortOrder INTEGER NOT NULL
                    )"""
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_prayer_notifications_prayerKey ON prayer_notifications(prayerKey)")

                // Seed prayer_notifications from existing prayer_configs so zero settings are lost
                db.query(
                    "SELECT prayerKey, adhanEnabled, adhanSoundKey, adhanSoundUri, adhanVolume, " +
                        "preReminderEnabled, preReminderMinutes, preReminderSoundKey, preReminderSoundUri, " +
                        "postReminderEnabled, postReminderMinutes, postReminderSoundKey, postReminderSoundUri, " +
                        "alertMode, shakeToDismiss, autoVibrate FROM prayer_configs"
                ).use { cursor ->
                    while (cursor.moveToNext()) {
                        val key = cursor.getString(0)
                        val adhanEnabled = cursor.getInt(1)
                        val adhanSoundKey = cursor.getString(2)
                        val adhanSoundUri = if (cursor.isNull(3)) null else cursor.getString(3)
                        val adhanVol = cursor.getFloat(4)
                        val preEnabled = cursor.getInt(5)
                        val preMin = cursor.getInt(6)
                        val preSoundKey = cursor.getString(7)
                        val preSoundUri = if (cursor.isNull(8)) null else cursor.getString(8)
                        val postEnabled = cursor.getInt(9)
                        val postMin = cursor.getInt(10)
                        val postSoundKey = cursor.getString(11)
                        val postSoundUri = if (cursor.isNull(12)) null else cursor.getString(12)
                        val mode = cursor.getString(13)
                        val shake = cursor.getInt(14)
                        val vib = cursor.getInt(15)

                        db.execSQL(
                            "INSERT INTO prayer_notifications (prayerKey, triggerType, offsetMinutes, isEnabled, soundKey, soundUri, alertMode, label, volume, shakeToDismiss, autoVibrate, sortOrder) VALUES (?, 'AT_TIME', 0, ?, ?, ?, ?, ?, ?, ?, ?, 0)",
                            arrayOf<Any?>(key, adhanEnabled, adhanSoundKey, adhanSoundUri, mode, if (key == "SUNRISE") "وقت الشروق" else "الأذان", adhanVol, shake, vib)
                        )
                        if (preEnabled == 1) {
                            db.execSQL(
                                "INSERT INTO prayer_notifications (prayerKey, triggerType, offsetMinutes, isEnabled, soundKey, soundUri, alertMode, label, volume, shakeToDismiss, autoVibrate, sortOrder) VALUES (?, 'BEFORE', ?, 1, ?, ?, 'POPUP', 'تذكير قبل الأذان', ?, 0, ?, 1)",
                                arrayOf<Any?>(key, preMin, preSoundKey, preSoundUri, adhanVol, vib)
                            )
                        }
                        if (postEnabled == 1) {
                            db.execSQL(
                                "INSERT INTO prayer_notifications (prayerKey, triggerType, offsetMinutes, isEnabled, soundKey, soundUri, alertMode, label, volume, shakeToDismiss, autoVibrate, sortOrder) VALUES (?, 'AFTER', ?, 1, ?, ?, 'POPUP', 'تذكير بعد الأذان', ?, 0, ?, 2)",
                                arrayOf<Any?>(key, postMin, postSoundKey, postSoundUri, adhanVol, vib)
                            )
                        }
                    }
                }

                // 2. medication_reminders
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS medication_reminders (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        medicationId INTEGER NOT NULL,
                        label TEXT NOT NULL,
                        hour24 INTEGER NOT NULL,
                        minute INTEGER NOT NULL,
                        isEnabled INTEGER NOT NULL,
                        recurrenceType TEXT NOT NULL,
                        recurrenceInterval INTEGER NOT NULL,
                        recurrenceUnit TEXT NOT NULL,
                        weekdaysCsv TEXT NOT NULL,
                        dayOfMonth INTEGER NOT NULL,
                        startDateIso TEXT NOT NULL,
                        endDateIso TEXT,
                        soundKey TEXT NOT NULL,
                        soundUri TEXT,
                        alertMode TEXT NOT NULL,
                        volume REAL NOT NULL
                    )"""
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_medication_reminders_medicationId ON medication_reminders(medicationId)")

                // Migrate existing medications exactTimesCsv -> medication_reminders rows
                db.query(
                    "SELECT id, exactTimesCsv, weekdaysCsv, startDateIso, endDateIso, isOngoing, " +
                        "alertSoundKey, alertSoundUri, alertMode, alertVolume FROM medications"
                ).use { cursor ->
                    while (cursor.moveToNext()) {
                        val medId = cursor.getLong(0)
                        val timesCsv = cursor.getString(1).orEmpty()
                        val weekdaysCsv = cursor.getString(2).orEmpty()
                        val startIso = cursor.getString(3).orEmpty()
                        val isOngoing = cursor.getInt(5) == 1
                        val endIso = if (isOngoing || cursor.isNull(4)) null else cursor.getString(4)
                        val soundKey = cursor.getString(6) ?: "SOFT_BELL"
                        val soundUri = if (cursor.isNull(7)) null else cursor.getString(7)
                        val mode = cursor.getString(8) ?: "FULLSCREEN"
                        val vol = cursor.getFloat(9)
                        val recType = if (weekdaysCsv.isNotBlank()) "WEEKLY" else "DAILY"
                        val parsedTimes = timesCsv.split(',').mapNotNull { raw ->
                            val p = raw.trim().split(':')
                            if (p.size >= 2) {
                                val h = p[0].toIntOrNull()
                                val m = p[1].toIntOrNull()
                                if (h != null && m != null && h in 0..23 && m in 0..59) h to m else null
                            } else null
                        }.ifEmpty { listOf(8 to 0) }
                        parsedTimes.forEach { (h, m) ->
                            db.execSQL(
                                "INSERT INTO medication_reminders (medicationId, label, hour24, minute, isEnabled, recurrenceType, recurrenceInterval, recurrenceUnit, weekdaysCsv, dayOfMonth, startDateIso, endDateIso, soundKey, soundUri, alertMode, volume) VALUES (?, '', ?, ?, 1, ?, 1, 'DAY', ?, 1, ?, ?, ?, ?, ?, ?)",
                                arrayOf<Any?>(medId, h, m, recType, weekdaysCsv, startIso, endIso, soundKey, soundUri, mode, vol)
                            )
                        }
                    }
                }

                // 3. trip_prep_tasks + trip_reminders extension
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS trip_prep_tasks (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        tripId INTEGER NOT NULL,
                        title TEXT NOT NULL,
                        description TEXT NOT NULL,
                        dueEpochMillis INTEGER,
                        hasTime INTEGER NOT NULL,
                        isCompleted INTEGER NOT NULL,
                        reminderEnabled INTEGER NOT NULL,
                        alertSoundKey TEXT NOT NULL,
                        alertSoundUri TEXT,
                        alertMode TEXT NOT NULL,
                        sortOrder INTEGER NOT NULL
                    )"""
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_trip_prep_tasks_tripId ON trip_prep_tasks(tripId)")
                db.execSQL("ALTER TABLE trip_reminders ADD COLUMN triggerEpochMillis INTEGER")

                // 4. tasks optional time
                listOf(
                    "hasTime INTEGER NOT NULL DEFAULT 0",
                    "dueTimeHour INTEGER",
                    "dueTimeMinute INTEGER"
                ).forEach { db.execSQL("ALTER TABLE tasks ADD COLUMN $it") }

                // 5. notes extensions (checklist, reminders, lockMethod)
                listOf(
                    "noteType TEXT NOT NULL DEFAULT 'TEXT'",
                    "checklistJson TEXT NOT NULL DEFAULT ''",
                    "lockMethod TEXT NOT NULL DEFAULT 'NONE'",
                    "reminderEnabled INTEGER NOT NULL DEFAULT 0",
                    "reminderEpochMillis INTEGER",
                    "reminderSoundKey TEXT NOT NULL DEFAULT 'DEFAULT'",
                    "reminderSoundUri TEXT"
                ).forEach { db.execSQL("ALTER TABLE notes ADD COLUMN $it") }
                db.execSQL("UPDATE notes SET lockMethod = 'PASSWORD' WHERE isLocked = 1")

                // 6. financial_obligations & financial_installments extensions
                listOf(
                    "recurrenceDaysOfMonthCsv TEXT NOT NULL DEFAULT ''",
                    "recurrenceMonthsCsv TEXT NOT NULL DEFAULT ''",
                    "isEnabled INTEGER NOT NULL DEFAULT 1"
                ).forEach { db.execSQL("ALTER TABLE financial_obligations ADD COLUMN $it") }
                listOf(
                    "occurrenceDateIso TEXT",
                    "isSkipped INTEGER NOT NULL DEFAULT 0",
                    "notes TEXT NOT NULL DEFAULT ''",
                    "paidAtMillis INTEGER"
                ).forEach { db.execSQL("ALTER TABLE financial_installments ADD COLUMN $it") }

                // 7. app_settings safe upgrades
                db.execSQL("UPDATE app_settings SET bottomNavCsv = REPLACE(bottomNavCsv, 'obligatory_prayers', 'prayer_hub')")
                db.execSQL("UPDATE app_settings SET appointmentViewStyle = 'TIMELINE' WHERE appointmentViewStyle = 'CARDS'")
                db.execSQL("UPDATE app_settings SET tasksDefaultView = 'STATISTICS' WHERE tasksDefaultView = 'KANBAN'")
                db.execSQL("UPDATE app_settings SET overlayOrderMode = 'APP_ORDER' WHERE overlayOrderMode = 'USER_ORDER'")
            }
        }

        /**
         * v8 -> v9: Adds full-phone Sakinah restriction scope and multi-reading geofence
         * hysteresis/address metadata without altering or dropping any existing user row.
         */
        val MIGRATION_8_9: Migration = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE sakinah_presets ADD COLUMN restrictionScope TEXT NOT NULL DEFAULT 'SELECTED_APPS'")
                db.execSQL("ALTER TABLE sakinah_active_sessions ADD COLUMN restrictionScope TEXT NOT NULL DEFAULT 'SELECTED_APPS'")
                db.execSQL("ALTER TABLE sakinah_geofences ADD COLUMN addressLabel TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE sakinah_geofences ADD COLUMN pendingState TEXT NOT NULL DEFAULT 'UNKNOWN'")
                db.execSQL("ALTER TABLE sakinah_geofences ADD COLUMN pendingCount INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE sakinah_geofences ADD COLUMN lastFixMillis INTEGER")
            }
        }

        /**
         * v9 -> v10: Functionally replaces Sakinah geographic locking with website domain blocking
         * and adds clock-tamper-safe reboot recovery anchor columns to active sessions.
         * Preserves all existing presets, schedules, active sessions, app lists, daily limits,
         * and unrelated MAWAQEET data.
         */
        val MIGRATION_9_10: Migration = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS sakinah_blocked_websites (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        rawInput TEXT NOT NULL,
                        normalizedDomain TEXT NOT NULL,
                        includeSubdomains INTEGER NOT NULL DEFAULT 1,
                        label TEXT NOT NULL DEFAULT '',
                        isEnabled INTEGER NOT NULL DEFAULT 1,
                        createdAtMillis INTEGER NOT NULL,
                        updatedAtMillis INTEGER NOT NULL
                    )"""
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS index_sakinah_blocked_websites_normalizedDomain " +
                        "ON sakinah_blocked_websites(normalizedDomain)"
                )

                db.execSQL("ALTER TABLE sakinah_presets ADD COLUMN blockedDomainsCsv TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE sakinah_presets ADD COLUMN enableAppBlocking INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE sakinah_presets ADD COLUMN enableWebsiteBlocking INTEGER NOT NULL DEFAULT 0")

                db.execSQL("ALTER TABLE sakinah_active_sessions ADD COLUMN blockedDomainsCsv TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE sakinah_active_sessions ADD COLUMN enableAppBlocking INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE sakinah_active_sessions ADD COLUMN enableWebsiteBlocking INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE sakinah_active_sessions ADD COLUMN scheduledDurationMs INTEGER")
                db.execSQL("ALTER TABLE sakinah_active_sessions ADD COLUMN wallClockAnchorMs INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE sakinah_active_sessions ADD COLUMN elapsedRealtimeAnchorMs INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE sakinah_active_sessions ADD COLUMN bootCount INTEGER NOT NULL DEFAULT -1")
                db.execSQL("ALTER TABLE sakinah_active_sessions ADD COLUMN restoredAfterReboot INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE sakinah_active_sessions ADD COLUMN clockTamperDetected INTEGER NOT NULL DEFAULT 0")

                db.execSQL("DROP TABLE IF EXISTS sakinah_geofences")
                db.execSQL("DROP TABLE IF EXISTS sakinah_geofence_logs")
            }
        }

        /**
         * v10 -> v11: Adds configurable shake count (min/default 10), global + per-prayer +
         * per-notification + per-alarm shake-only dismissal overrides, widget_note_pins table,
         * and normalizes legacy generic "الأذان" AT_TIME notification labels to exact prayer titles.
         * Never overwrites any user's intentional custom Adhan sound selection.
         */
        val MIGRATION_10_11: Migration = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE app_settings ADD COLUMN alarmShakeCountRequired INTEGER NOT NULL DEFAULT 10")
                db.execSQL("ALTER TABLE app_settings ADD COLUMN alarmShakeOnlyGlobal INTEGER NOT NULL DEFAULT 0")
                db.execSQL("UPDATE app_settings SET shakeMinCount = 10 WHERE shakeMinCount < 10")

                db.execSQL("ALTER TABLE prayer_configs ADD COLUMN shakeOnlyMode TEXT NOT NULL DEFAULT 'INHERIT'")
                db.execSQL("ALTER TABLE prayer_notifications ADD COLUMN shakeOnlyMode TEXT NOT NULL DEFAULT 'INHERIT'")
                db.execSQL("ALTER TABLE calendar_events ADD COLUMN shakeOnlyMode TEXT NOT NULL DEFAULT 'INHERIT'")

                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS widget_note_pins (
                        appWidgetId INTEGER NOT NULL PRIMARY KEY,
                        noteId INTEGER NOT NULL,
                        updatedAtMillis INTEGER NOT NULL
                    )"""
                )

                // Replace only the old auto-seeded generic "الأذان" AT_TIME labels with exact prayer titles.
                val prayerTitles = mapOf(
                    "FAJR" to "حان وقت صلاة الفجر",
                    "DHUHR" to "حان وقت صلاة الظهر",
                    "ASR" to "حان وقت صلاة العصر",
                    "MAGHRIB" to "حان وقت صلاة المغرب",
                    "ISHA" to "حان وقت صلاة العشاء"
                )
                prayerTitles.forEach { (key, exactTitle) ->
                    db.execSQL(
                        "UPDATE prayer_notifications SET label = ? WHERE prayerKey = ? AND triggerType = 'AT_TIME' AND (label = 'الأذان' OR TRIM(label) = '')",
                        arrayOf<Any?>(exactTitle, key)
                    )
                }
            }
        }

        /**
         * v11 -> v12: Adds independent Morning/Evening Adhkar daily reminder columns,
         * exact parent-task completion rollback snapshots (`task_completion_snapshots`),
         * and user-customizable multi-period quiet hours (`quiet_hours_periods`).
         * Migrates any pre-existing quiet hours schedule into `quiet_hours_periods`.
         */
        val MIGRATION_11_12: Migration = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE app_settings ADD COLUMN morningAdhkarReminderEnabled INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE app_settings ADD COLUMN morningAdhkarReminderTime TEXT NOT NULL DEFAULT '06:00'")
                db.execSQL("ALTER TABLE app_settings ADD COLUMN eveningAdhkarReminderEnabled INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE app_settings ADD COLUMN eveningAdhkarReminderTime TEXT NOT NULL DEFAULT '17:00'")

                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS task_completion_snapshots (
                        parentTaskId INTEGER NOT NULL,
                        childTaskId INTEGER NOT NULL,
                        wasCompleted INTEGER NOT NULL,
                        previousStatus TEXT NOT NULL,
                        previousCompletedAtMillis INTEGER,
                        capturedAtMillis INTEGER NOT NULL,
                        PRIMARY KEY(parentTaskId, childTaskId)
                    )"""
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_task_completion_snapshots_parentTaskId ON task_completion_snapshots(parentTaskId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_task_completion_snapshots_childTaskId ON task_completion_snapshots(childTaskId)")

                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS quiet_hours_periods (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        label TEXT NOT NULL,
                        startTime TEXT NOT NULL,
                        endTime TEXT NOT NULL,
                        isEnabled INTEGER NOT NULL,
                        sortOrder INTEGER NOT NULL,
                        createdAtMillis INTEGER NOT NULL
                    )"""
                )
                // Preserve any existing single quiet-hours configuration as the first editable period.
                db.execSQL(
                    """INSERT INTO quiet_hours_periods (label, startTime, endTime, isEnabled, sortOrder, createdAtMillis)
                       SELECT 'فترة الهدوء الأساسية', quietHoursStart, quietHoursEnd, 1, 0, 0
                       FROM app_settings WHERE id = 1"""
                )
            }
        }

        /**
         * v12 -> v13: Adds Sakinah redesign settings, scheduled lock advance notification/repeat fields,
         * single visible application authorization tracking, one-shot sound/animation/notification flags,
         * and persistent violation guard columns. Preserves 100% of existing user data.
         */
        val MIGRATION_12_13: Migration = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE app_settings ADD COLUMN sakinahLockName TEXT NOT NULL DEFAULT 'جلسة سكينة'")
                db.execSQL("ALTER TABLE app_settings ADD COLUMN sakinahCountdownNotifEnabled INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE app_settings ADD COLUMN sakinahStartSoundEnabled INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE app_settings ADD COLUMN sakinahStartSoundKey TEXT NOT NULL DEFAULT 'GENTLE_FOCUS_START'")
                db.execSQL("ALTER TABLE app_settings ADD COLUMN sakinahCompleteSoundEnabled INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE app_settings ADD COLUMN sakinahCompleteSoundKey TEXT NOT NULL DEFAULT 'GENTLE_FOCUS_COMPLETE'")
                db.execSQL("ALTER TABLE app_settings ADD COLUMN sakinahCompletionMessage TEXT NOT NULL DEFAULT 'أحسنت، لقد التزمت بالمدة التي حددتها لنفسك. يمكنك الآن متابعة يومك.'")
                db.execSQL("ALTER TABLE app_settings ADD COLUMN sakinahSingleAppPolicyEnabled INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE app_settings ADD COLUMN sakinahMultiWindowLockEnabled INTEGER NOT NULL DEFAULT 1")

                db.execSQL("ALTER TABLE sakinah_schedules ADD COLUMN advanceNotifyMinutes INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE sakinah_schedules ADD COLUMN repeatEnabled INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE sakinah_schedules ADD COLUMN restrictionScope TEXT NOT NULL DEFAULT 'FULL_PHONE'")
                db.execSQL("ALTER TABLE sakinah_schedules ADD COLUMN enableAppBlocking INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE sakinah_schedules ADD COLUMN enableWebsiteBlocking INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE sakinah_schedules ADD COLUMN customMessage TEXT NOT NULL DEFAULT ''")

                db.execSQL("ALTER TABLE sakinah_active_sessions ADD COLUMN activeAuthorizedPackage TEXT")
                db.execSQL("ALTER TABLE sakinah_active_sessions ADD COLUMN startSoundPlayed INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE sakinah_active_sessions ADD COLUMN completionSoundPlayed INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE sakinah_active_sessions ADD COLUMN completionAnimationShown INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE sakinah_active_sessions ADD COLUMN completionNotificationSent INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE sakinah_active_sessions ADD COLUMN violationGuardLatched INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE sakinah_active_sessions ADD COLUMN violationGuardAtMs INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE sakinah_active_sessions ADD COLUMN violationTargetPkg TEXT")
            }
        }

        /**
         * v13 -> v14: Add dedicated widgetBgColorHex column for home-screen widget background
         * customization without altering app-wide background or losing existing user data.
         */
        val MIGRATION_13_14: Migration = object : Migration(13, 14) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE app_settings ADD COLUMN widgetBgColorHex TEXT NOT NULL DEFAULT ''")
            }
        }

        /**
         * v14 -> v15: Non-destructive migration adding:
         * - Sakinah automatic device lock toggle (biometric-safe via Accessibility on API 28+)
         * - Mawaqeet Floating Ball ("كرة مواقيت") & Interactive Mini-Windows preferences
         * - Selective backup remembered selection
         * - backup_sync_identities table (stable UUID mapping for idempotent Merge & conflict detection)
         * - backup_recovery_journal table (recovery checkpoint tracking)
         * Preserves 100% of existing user data across all tables.
         */
        val MIGRATION_14_15: Migration = object : Migration(14, 15) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val cols = listOf(
                    "sakinahAutoLockDeviceOnStart INTEGER NOT NULL DEFAULT 1",
                    "floatingBallEnabled INTEGER NOT NULL DEFAULT 0",
                    "floatingBallMode TEXT NOT NULL DEFAULT 'SMART'",
                    "floatingBallSingleModule TEXT NOT NULL DEFAULT 'TASBEEH'",
                    "floatingBallSmartTapAction TEXT NOT NULL DEFAULT 'RADIAL'",
                    "floatingBallSmartDoubleTapAction TEXT NOT NULL DEFAULT 'LAST_MODULE'",
                    "floatingBallSmartLongPressAction TEXT NOT NULL DEFAULT 'HIDE_TEMP'",
                    "floatingBallModulesCsv TEXT NOT NULL DEFAULT 'TASBEEH,NOTES,ADHKAR,PRAYER,TASKS,CALENDAR,SAKINAH,APPOINTMENTS'",
                    "floatingBallSizeDp REAL NOT NULL DEFAULT 56.0",
                    "floatingBallNormalAlpha REAL NOT NULL DEFAULT 0.94",
                    "floatingBallIdleAlpha REAL NOT NULL DEFAULT 0.58",
                    "floatingBallActiveAlpha REAL NOT NULL DEFAULT 1.0",
                    "floatingBallEdgeSnapEnabled INTEGER NOT NULL DEFAULT 1",
                    "floatingBallPartialHideEnabled INTEGER NOT NULL DEFAULT 1",
                    "floatingBallIdleDelaySeconds INTEGER NOT NULL DEFAULT 5",
                    "floatingBallHapticEnabled INTEGER NOT NULL DEFAULT 1",
                    "floatingBallAppearanceMode TEXT NOT NULL DEFAULT 'FOLLOW_APP'",
                    "floatingBallPerModuleStyle INTEGER NOT NULL DEFAULT 0",
                    "floatingBallMultiWindowEnabled INTEGER NOT NULL DEFAULT 0",
                    "floatingBallMaxWindows INTEGER NOT NULL DEFAULT 2",
                    "floatingBallMgmtNotifEnabled INTEGER NOT NULL DEFAULT 0",
                    "floatingBallPosXFrac REAL NOT NULL DEFAULT 1.0",
                    "floatingBallPosYFrac REAL NOT NULL DEFAULT 0.45",
                    "floatingBallEdgeSide TEXT NOT NULL DEFAULT 'END'",
                    "floatingBallWindowConfigsJson TEXT NOT NULL DEFAULT ''",
                    "floatingBallHiddenUntilMillis INTEGER NOT NULL DEFAULT 0",
                    "backupLastSelectionJson TEXT NOT NULL DEFAULT ''"
                )
                cols.forEach { col ->
                    db.execSQL("ALTER TABLE app_settings ADD COLUMN $col")
                }

                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS backup_sync_identities (
                        tableName TEXT NOT NULL,
                        localId TEXT NOT NULL,
                        stableUuid TEXT NOT NULL,
                        updatedAtMillis INTEGER NOT NULL,
                        contentHash TEXT NOT NULL,
                        PRIMARY KEY(tableName, localId)
                    )"""
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS index_backup_sync_identities_tableName_stableUuid ON backup_sync_identities(tableName, stableUuid)"
                )

                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS backup_recovery_journal (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        operationType TEXT NOT NULL,
                        checkpointPath TEXT NOT NULL,
                        status TEXT NOT NULL,
                        details TEXT NOT NULL,
                        createdAtMillis INTEGER NOT NULL
                    )"""
                )
            }
        }

        /**
         * v15 -> v16: Non-destructive migration adding floatingBallScope so users can run
         * Mawaqeet Floating Ball strictly inside the app (no overlay permission needed) or
         * outside the app via SYSTEM_ALERT_WINDOW.
         */
        val MIGRATION_15_16: Migration = object : Migration(15, 16) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE app_settings ADD COLUMN floatingBallScope TEXT NOT NULL DEFAULT 'OUTSIDE_APP'")
            }
        }

        /**
         * v16 -> v17: Non-destructive API 26+ (SQLite 3.18 safe, no DROP COLUMN) migration:
         * - Completely removes legacy Floating Ball columns from `app_settings` via table recreation
         *   while preserving 100% of all retained user settings and data across every table.
         * - Adds global alarm repeat duration, repeat count, snooze interval/count, volume-button
         *   snooze, default presentation mode, and default vibrate columns.
         * - Adds per-reminder override columns on `calendar_events`, `occasions`, `medications`,
         *   and `medication_reminders`.
         */
        val MIGRATION_16_17: Migration = object : Migration(16, 17) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val existingCols = mutableSetOf<String>()
                db.query("PRAGMA table_info(app_settings)").use { cursor ->
                    val nameIdx = cursor.getColumnIndex("name")
                    while (cursor.moveToNext()) {
                        if (nameIdx >= 0) existingCols += cursor.getString(nameIdx)
                    }
                }

                val targetCols = listOf(
                    "id", "onboardingCompleted", "onboardingStep", "isDarkMode", "themeMode",
                    "highContrast", "cardStyle", "cornerRadiusDp", "appBgMode", "appBgColorHex",
                    "fontKey", "textSizeMode", "textScaleDelta", "spacingMode", "hapticsEnabled",
                    "soundsEnabled", "globalSoundVolume", "customSoundUri", "use24Hour",
                    "primaryCalendarSystem", "dateFormatPattern", "hijriOffset", "weekStartDay",
                    "cityNameAr", "cityNameEn", "countryNameAr", "countryNameEn", "adminRegion",
                    "geoNameId", "latitude", "longitude", "locationSelected", "locationPinned",
                    "gpsEnabled", "autoCityUpdateEnabled", "manualTimeZoneEnabled", "timeZoneId",
                    "calculationMethod", "madhhab", "highLatitudeRule", "prayerSnoozeEnabled",
                    "defaultSnoozeMinutes", "persistentPrayerNotifEnabled",
                    "alarmShakeToDismissEnabled", "alarmShakeCountRequired", "alarmShakeOnlyGlobal",
                    "alarmRepeatDurationMinutes", "alarmRepeatCount", "alarmSnoozeMinutes",
                    "alarmSnoozeMaxCount", "alarmVolumeButtonSnoozeEnabled",
                    "alarmVolumeButtonSnoozeMinutes", "alarmDefaultPresentationMode",
                    "alarmDefaultVibrateEnabled", "globalNotifsEnabled", "quietHoursEnabled",
                    "quietHoursStart", "quietHoursEnd", "quietHoursExemptCsv",
                    "hideSensitiveNotifContent", "announcementsEnabled",
                    "morningAdhkarReminderEnabled", "morningAdhkarReminderTime",
                    "eveningAdhkarReminderEnabled", "eveningAdhkarReminderTime",
                    "homeGridLayout", "homeOrderCsv", "bottomNavCsv", "homeCarouselEnabled",
                    "homeCarouselCategoriesCsv", "homeCarouselShowIndicators", "homeCarouselMaxItems",
                    "lastCalendarType", "defaultCalendarType", "traditionalCalendarView",
                    "timeBlockCalendarView", "showReligiousOccasions", "calendarPastRetentionMode",
                    "calendarPastRetentionDays", "timeBlockStartHour", "timeBlockEndHour",
                    "calendarSplitRatio", "calendarSplitMode", "appointmentViewStyle",
                    "retainOccasionHistory", "occasionHistoryPromptShown", "retainFinancialHistory",
                    "financialHistoryPromptShown", "retainTravelHistory", "notesViewMode",
                    "notesSortMode", "showNotesTrashOnHome", "tasksDefaultView",
                    "tasksOverduePolicy", "tasbeehDisplayStyle", "overlayEnabled",
                    "overlayPosition", "overlayDirection", "overlayIntervalMinutes",
                    "overlayDurationSeconds", "overlayFontSizeStep", "overlayAlpha",
                    "overlayLongTextMode", "overlaySoundEnabled", "overlaySoundKey",
                    "overlaySoundUri", "overlaySoundVolume", "overlayHapticEnabled",
                    "overlayAllowFullscreen", "overlayOrderMode", "shakeMinCount",
                    "sakinahEnabled", "sakinahSessionDisplayStyle", "sakinahBlockDisplayStyle",
                    "sakinahBlockPhrase", "sakinahFavAppsCsv", "sakinahSoundEnabled",
                    "sakinahHapticEnabled", "sakinahEmergencyPinHash", "sakinahLockName",
                    "sakinahCountdownNotifEnabled", "sakinahStartSoundEnabled",
                    "sakinahStartSoundKey", "sakinahCompleteSoundEnabled",
                    "sakinahCompleteSoundKey", "sakinahCompletionMessage",
                    "sakinahSingleAppPolicyEnabled", "sakinahMultiWindowLockEnabled",
                    "salawatDailyCount", "salawatDateIso", "ballighooItemIndex",
                    "dhikrCardStepIndex", "dhikrCardStepCount", "dhikrCardCompleted",
                    "appLockEnabled", "appLockMethod", "appLockPinHash", "appLockSalt",
                    "appLockPatternHash", "appLockPatternSalt", "appLockTimeoutSeconds",
                    "recentAppsPrivacyEnabled", "autoBackupEnabled", "autoBackupFreq",
                    "autoBackupMode", "autoBackupTime", "autoBackupIntervalDays",
                    "autoBackupUri", "autoBackupMaxCount", "autoBackupLastStatus",
                    "autoBackupLastError", "autoBackupLastRunMillis", "lastBackupEpochMillis",
                    "widgetDesignKey", "widgetTransparency", "widgetAccentKey",
                    "widgetBgColorHex", "sakinahAutoLockDeviceOnStart", "backupLastSelectionJson",
                    "supportTelegramUrl", "aboutVersion", "updatedAtMillis"
                )

                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS app_settings_new (
                        id INTEGER NOT NULL PRIMARY KEY,
                        onboardingCompleted INTEGER NOT NULL DEFAULT 0,
                        onboardingStep INTEGER NOT NULL DEFAULT 0,
                        isDarkMode INTEGER NOT NULL DEFAULT 0,
                        themeMode TEXT NOT NULL DEFAULT 'LIGHT',
                        highContrast INTEGER NOT NULL DEFAULT 0,
                        cardStyle TEXT NOT NULL DEFAULT 'SOFT_SHADOWS',
                        cornerRadiusDp REAL NOT NULL DEFAULT 18.0,
                        appBgMode TEXT NOT NULL DEFAULT 'DEFAULT',
                        appBgColorHex TEXT NOT NULL DEFAULT '',
                        fontKey TEXT NOT NULL DEFAULT 'THMANYAH',
                        textSizeMode TEXT NOT NULL DEFAULT 'MEDIUM',
                        textScaleDelta REAL NOT NULL DEFAULT 0.0,
                        spacingMode TEXT NOT NULL DEFAULT 'BALANCED',
                        hapticsEnabled INTEGER NOT NULL DEFAULT 1,
                        soundsEnabled INTEGER NOT NULL DEFAULT 1,
                        globalSoundVolume REAL NOT NULL DEFAULT 0.85,
                        customSoundUri TEXT,
                        use24Hour INTEGER NOT NULL DEFAULT 0,
                        primaryCalendarSystem TEXT NOT NULL DEFAULT 'HIJRI',
                        dateFormatPattern TEXT NOT NULL DEFAULT 'd MMMM yyyy',
                        hijriOffset INTEGER NOT NULL DEFAULT 0,
                        weekStartDay INTEGER NOT NULL DEFAULT 6,
                        cityNameAr TEXT NOT NULL DEFAULT '',
                        cityNameEn TEXT NOT NULL DEFAULT '',
                        countryNameAr TEXT NOT NULL DEFAULT '',
                        countryNameEn TEXT NOT NULL DEFAULT '',
                        adminRegion TEXT NOT NULL DEFAULT '',
                        geoNameId INTEGER NOT NULL DEFAULT 0,
                        latitude REAL NOT NULL DEFAULT 21.4225,
                        longitude REAL NOT NULL DEFAULT 39.8262,
                        locationSelected INTEGER NOT NULL DEFAULT 0,
                        locationPinned INTEGER NOT NULL DEFAULT 0,
                        gpsEnabled INTEGER NOT NULL DEFAULT 0,
                        autoCityUpdateEnabled INTEGER NOT NULL DEFAULT 0,
                        manualTimeZoneEnabled INTEGER NOT NULL DEFAULT 0,
                        timeZoneId TEXT NOT NULL DEFAULT 'Asia/Riyadh',
                        calculationMethod TEXT NOT NULL DEFAULT 'UMM_AL_QURA',
                        madhhab TEXT NOT NULL DEFAULT 'SHAFI',
                        highLatitudeRule TEXT NOT NULL DEFAULT 'MIDDLE_OF_THE_NIGHT',
                        prayerSnoozeEnabled INTEGER NOT NULL DEFAULT 0,
                        defaultSnoozeMinutes INTEGER NOT NULL DEFAULT 5,
                        persistentPrayerNotifEnabled INTEGER NOT NULL DEFAULT 1,
                        alarmShakeToDismissEnabled INTEGER NOT NULL DEFAULT 0,
                        alarmShakeCountRequired INTEGER NOT NULL DEFAULT 10,
                        alarmShakeOnlyGlobal INTEGER NOT NULL DEFAULT 0,
                        alarmRepeatDurationMinutes INTEGER NOT NULL DEFAULT 10,
                        alarmRepeatCount INTEGER NOT NULL DEFAULT 0,
                        alarmSnoozeMinutes INTEGER NOT NULL DEFAULT 5,
                        alarmSnoozeMaxCount INTEGER NOT NULL DEFAULT 3,
                        alarmVolumeButtonSnoozeEnabled INTEGER NOT NULL DEFAULT 1,
                        alarmVolumeButtonSnoozeMinutes INTEGER NOT NULL DEFAULT 5,
                        alarmDefaultPresentationMode TEXT NOT NULL DEFAULT 'FULLSCREEN',
                        alarmDefaultVibrateEnabled INTEGER NOT NULL DEFAULT 1,
                        globalNotifsEnabled INTEGER NOT NULL DEFAULT 1,
                        quietHoursEnabled INTEGER NOT NULL DEFAULT 0,
                        quietHoursStart TEXT NOT NULL DEFAULT '22:00',
                        quietHoursEnd TEXT NOT NULL DEFAULT '06:00',
                        quietHoursExemptCsv TEXT NOT NULL DEFAULT 'PRAYER,MEDICATION,SAKINAH',
                        hideSensitiveNotifContent INTEGER NOT NULL DEFAULT 0,
                        announcementsEnabled INTEGER NOT NULL DEFAULT 0,
                        morningAdhkarReminderEnabled INTEGER NOT NULL DEFAULT 0,
                        morningAdhkarReminderTime TEXT NOT NULL DEFAULT '06:00',
                        eveningAdhkarReminderEnabled INTEGER NOT NULL DEFAULT 0,
                        eveningAdhkarReminderTime TEXT NOT NULL DEFAULT '17:00',
                        homeGridLayout TEXT NOT NULL DEFAULT 'THREE_COL',
                        homeOrderCsv TEXT NOT NULL DEFAULT '${AppSettingsEntity.DEFAULT_HOME_ORDER_CSV}',
                        bottomNavCsv TEXT NOT NULL DEFAULT '${AppSettingsEntity.DEFAULT_BOTTOM_NAV_CSV}',
                        homeCarouselEnabled INTEGER NOT NULL DEFAULT 1,
                        homeCarouselCategoriesCsv TEXT NOT NULL DEFAULT '${AppSettingsEntity.DEFAULT_CAROUSEL_CATEGORIES_CSV}',
                        homeCarouselShowIndicators INTEGER NOT NULL DEFAULT 1,
                        homeCarouselMaxItems INTEGER NOT NULL DEFAULT 6,
                        lastCalendarType INTEGER NOT NULL DEFAULT 0,
                        defaultCalendarType INTEGER NOT NULL DEFAULT 0,
                        traditionalCalendarView TEXT NOT NULL DEFAULT 'MONTH',
                        timeBlockCalendarView TEXT NOT NULL DEFAULT 'WEEK',
                        showReligiousOccasions INTEGER NOT NULL DEFAULT 1,
                        calendarPastRetentionMode TEXT NOT NULL DEFAULT 'RETAIN_ALL',
                        calendarPastRetentionDays INTEGER NOT NULL DEFAULT 90,
                        timeBlockStartHour INTEGER NOT NULL DEFAULT 0,
                        timeBlockEndHour INTEGER NOT NULL DEFAULT 24,
                        calendarSplitRatio REAL NOT NULL DEFAULT 0.48,
                        calendarSplitMode TEXT NOT NULL DEFAULT 'BOTH',
                        appointmentViewStyle TEXT NOT NULL DEFAULT 'TIMELINE',
                        retainOccasionHistory INTEGER NOT NULL DEFAULT 0,
                        occasionHistoryPromptShown INTEGER NOT NULL DEFAULT 0,
                        retainFinancialHistory INTEGER NOT NULL DEFAULT 0,
                        financialHistoryPromptShown INTEGER NOT NULL DEFAULT 0,
                        retainTravelHistory INTEGER NOT NULL DEFAULT 0,
                        notesViewMode TEXT NOT NULL DEFAULT 'GRID',
                        notesSortMode TEXT NOT NULL DEFAULT 'MODIFIED',
                        showNotesTrashOnHome INTEGER NOT NULL DEFAULT 0,
                        tasksDefaultView TEXT NOT NULL DEFAULT 'LIST',
                        tasksOverduePolicy TEXT NOT NULL DEFAULT 'KEEP_OVERDUE',
                        tasbeehDisplayStyle TEXT NOT NULL DEFAULT 'CIRCULAR',
                        overlayEnabled INTEGER NOT NULL DEFAULT 0,
                        overlayPosition TEXT NOT NULL DEFAULT 'TOP',
                        overlayDirection TEXT NOT NULL DEFAULT 'FROM_TOP',
                        overlayIntervalMinutes INTEGER NOT NULL DEFAULT 15,
                        overlayDurationSeconds INTEGER NOT NULL DEFAULT 15,
                        overlayFontSizeStep INTEGER NOT NULL DEFAULT 2,
                        overlayAlpha REAL NOT NULL DEFAULT 0.92,
                        overlayLongTextMode TEXT NOT NULL DEFAULT 'EXPAND',
                        overlaySoundEnabled INTEGER NOT NULL DEFAULT 0,
                        overlaySoundKey TEXT NOT NULL DEFAULT 'SOFT_CHIME',
                        overlaySoundUri TEXT,
                        overlaySoundVolume REAL NOT NULL DEFAULT 0.7,
                        overlayHapticEnabled INTEGER NOT NULL DEFAULT 0,
                        overlayAllowFullscreen INTEGER NOT NULL DEFAULT 0,
                        overlayOrderMode TEXT NOT NULL DEFAULT 'APP_ORDER',
                        shakeMinCount INTEGER NOT NULL DEFAULT 10,
                        sakinahEnabled INTEGER NOT NULL DEFAULT 1,
                        sakinahSessionDisplayStyle TEXT NOT NULL DEFAULT 'CARDS',
                        sakinahBlockDisplayStyle TEXT NOT NULL DEFAULT 'FULLSCREEN',
                        sakinahBlockPhrase TEXT NOT NULL DEFAULT 'توقف قليلاً وركّز على ما ينفعك',
                        sakinahFavAppsCsv TEXT NOT NULL DEFAULT '',
                        sakinahSoundEnabled INTEGER NOT NULL DEFAULT 1,
                        sakinahHapticEnabled INTEGER NOT NULL DEFAULT 1,
                        sakinahEmergencyPinHash TEXT,
                        sakinahLockName TEXT NOT NULL DEFAULT 'جلسة سكينة',
                        sakinahCountdownNotifEnabled INTEGER NOT NULL DEFAULT 0,
                        sakinahStartSoundEnabled INTEGER NOT NULL DEFAULT 1,
                        sakinahStartSoundKey TEXT NOT NULL DEFAULT 'GENTLE_FOCUS_START',
                        sakinahCompleteSoundEnabled INTEGER NOT NULL DEFAULT 1,
                        sakinahCompleteSoundKey TEXT NOT NULL DEFAULT 'GENTLE_FOCUS_COMPLETE',
                        sakinahCompletionMessage TEXT NOT NULL DEFAULT 'أحسنت، لقد التزمت بالمدة التي حددتها لنفسك. يمكنك الآن متابعة يومك.',
                        sakinahSingleAppPolicyEnabled INTEGER NOT NULL DEFAULT 1,
                        sakinahMultiWindowLockEnabled INTEGER NOT NULL DEFAULT 1,
                        salawatDailyCount INTEGER NOT NULL DEFAULT 0,
                        salawatDateIso TEXT NOT NULL DEFAULT '',
                        ballighooItemIndex INTEGER NOT NULL DEFAULT 0,
                        dhikrCardStepIndex INTEGER NOT NULL DEFAULT 0,
                        dhikrCardStepCount INTEGER NOT NULL DEFAULT 0,
                        dhikrCardCompleted INTEGER NOT NULL DEFAULT 0,
                        appLockEnabled INTEGER NOT NULL DEFAULT 0,
                        appLockMethod TEXT NOT NULL DEFAULT 'PIN',
                        appLockPinHash TEXT,
                        appLockSalt TEXT,
                        appLockPatternHash TEXT,
                        appLockPatternSalt TEXT,
                        appLockTimeoutSeconds INTEGER NOT NULL DEFAULT 0,
                        recentAppsPrivacyEnabled INTEGER NOT NULL DEFAULT 0,
                        autoBackupEnabled INTEGER NOT NULL DEFAULT 0,
                        autoBackupFreq TEXT NOT NULL DEFAULT 'WEEKLY',
                        autoBackupMode TEXT NOT NULL DEFAULT 'FIXED_TIME',
                        autoBackupTime TEXT NOT NULL DEFAULT '03:00',
                        autoBackupIntervalDays INTEGER NOT NULL DEFAULT 7,
                        autoBackupUri TEXT,
                        autoBackupMaxCount INTEGER NOT NULL DEFAULT 0,
                        autoBackupLastStatus TEXT NOT NULL DEFAULT '',
                        autoBackupLastError TEXT NOT NULL DEFAULT '',
                        autoBackupLastRunMillis INTEGER NOT NULL DEFAULT 0,
                        lastBackupEpochMillis INTEGER NOT NULL DEFAULT 0,
                        widgetDesignKey TEXT NOT NULL DEFAULT 'CLASSIC',
                        widgetTransparency REAL NOT NULL DEFAULT 0.92,
                        widgetAccentKey TEXT NOT NULL DEFAULT 'IDENTITY',
                        widgetBgColorHex TEXT NOT NULL DEFAULT '',
                        sakinahAutoLockDeviceOnStart INTEGER NOT NULL DEFAULT 1,
                        backupLastSelectionJson TEXT NOT NULL DEFAULT '',
                        supportTelegramUrl TEXT NOT NULL DEFAULT '',
                        aboutVersion TEXT NOT NULL DEFAULT '1.0.0',
                        updatedAtMillis INTEGER NOT NULL DEFAULT 0
                    )"""
                )

                val copyCols = targetCols.filter { it in existingCols }
                if (copyCols.isNotEmpty()) {
                    val csv = copyCols.joinToString(", ")
                    db.execSQL("INSERT INTO app_settings_new ($csv) SELECT $csv FROM app_settings")
                }
                db.execSQL("DROP TABLE app_settings")
                db.execSQL("ALTER TABLE app_settings_new RENAME TO app_settings")

                // Per-reminder override columns (safe ALTER ADD COLUMN)
                val tableAdds = listOf(
                    "calendar_events" to "repeatDurationMinutes INTEGER",
                    "calendar_events" to "repeatCount INTEGER",
                    "calendar_events" to "snoozeMinutes INTEGER",
                    "calendar_events" to "snoozeMaxCount INTEGER",
                    "occasions" to "shakeOnlyMode TEXT NOT NULL DEFAULT 'INHERIT'",
                    "medications" to "shakeOnlyMode TEXT NOT NULL DEFAULT 'INHERIT'",
                    "medication_reminders" to "shakeOnlyMode TEXT NOT NULL DEFAULT 'INHERIT'"
                )
                tableAdds.forEach { (table, colDef) ->
                    val colName = colDef.substringBefore(" ")
                    val hasTable = db.query("SELECT name FROM sqlite_master WHERE type='table' AND name=?", arrayOf(table)).use { it.moveToFirst() }
                    if (hasTable) {
                        val cols = mutableSetOf<String>()
                        db.query("PRAGMA table_info($table)").use { c ->
                            val idx = c.getColumnIndex("name")
                            while (c.moveToNext()) if (idx >= 0) cols += c.getString(idx)
                        }
                        if (colName !in cols) {
                            db.execSQL("ALTER TABLE $table ADD COLUMN $colDef")
                        }
                    }
                }
            }
        }

        @Volatile
        private var INSTANCE: MawaqeetDatabase? = null

        fun getInstance(context: Context): MawaqeetDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    MawaqeetDatabase::class.java,
                    DB_NAME
                )
                    .addMigrations(
                        MIGRATION_1_2,
                        MIGRATION_2_3,
                        MIGRATION_3_4,
                        MIGRATION_4_5,
                        MIGRATION_5_6,
                        MIGRATION_6_7,
                        MIGRATION_7_8,
                        MIGRATION_8_9,
                        MIGRATION_9_10,
                        MIGRATION_10_11,
                        MIGRATION_11_12,
                        MIGRATION_12_13,
                        MIGRATION_13_14,
                        MIGRATION_14_15,
                        MIGRATION_15_16,
                        MIGRATION_16_17
                    )
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
