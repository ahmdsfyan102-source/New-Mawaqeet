package com.example.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface SettingsDao {
    @Query("SELECT * FROM app_settings WHERE id = 1")
    fun observeSettings(): Flow<AppSettingsEntity?>

    @Query("SELECT * FROM app_settings WHERE id = 1")
    suspend fun getSettingsOnce(): AppSettingsEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSettings(settings: AppSettingsEntity)

    @Query("SELECT * FROM prayer_configs")
    fun observePrayerConfigs(): Flow<List<PrayerConfigEntity>>

    @Query("SELECT * FROM prayer_configs WHERE prayerKey = :key")
    suspend fun getPrayerConfigOnce(key: String): PrayerConfigEntity?

    @Query("SELECT * FROM prayer_configs")
    suspend fun getAllPrayerConfigsOnce(): List<PrayerConfigEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPrayerConfig(config: PrayerConfigEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAllPrayerConfigsIgnore(configs: List<PrayerConfigEntity>)

    @Query("SELECT * FROM sunnah_rawatib_progress WHERE id = 1")
    fun observeSunnahProgress(): Flow<SunnahRawatibProgressEntity?>

    @Query("SELECT * FROM sunnah_rawatib_progress WHERE id = 1")
    suspend fun getSunnahProgressOnce(): SunnahRawatibProgressEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSunnahProgress(progress: SunnahRawatibProgressEntity)

    // v8 Multiple independent prayer notifications
    @Query("SELECT * FROM prayer_notifications ORDER BY prayerKey ASC, sortOrder ASC, id ASC")
    fun observePrayerNotifications(): Flow<List<PrayerNotificationEntity>>

    @Query("SELECT * FROM prayer_notifications WHERE prayerKey = :prayerKey ORDER BY sortOrder ASC, id ASC")
    suspend fun getPrayerNotificationsForKeyOnce(prayerKey: String): List<PrayerNotificationEntity>

    @Query("SELECT * FROM prayer_notifications ORDER BY prayerKey ASC, sortOrder ASC, id ASC")
    suspend fun getAllPrayerNotificationsOnce(): List<PrayerNotificationEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPrayerNotification(item: PrayerNotificationEntity): Long

    @Delete
    suspend fun deletePrayerNotification(item: PrayerNotificationEntity)

    @Query("DELETE FROM prayer_notifications WHERE prayerKey = :prayerKey")
    suspend fun deletePrayerNotificationsForKey(prayerKey: String)
}

@Dao
interface CustomSoundDao {
    @Query("SELECT * FROM custom_sounds WHERE scope = :scope ORDER BY addedAtMillis DESC")
    fun observeByScope(scope: String): Flow<List<CustomSoundEntity>>

    @Query("SELECT * FROM custom_sounds ORDER BY addedAtMillis DESC")
    fun observeAll(): Flow<List<CustomSoundEntity>>

    @Query("SELECT * FROM custom_sounds ORDER BY addedAtMillis DESC")
    suspend fun getAllOnce(): List<CustomSoundEntity>

    @Query("SELECT * FROM custom_sounds WHERE uriString = :uri LIMIT 1")
    suspend fun findByUri(uri: String): CustomSoundEntity?

    @Query("UPDATE custom_sounds SET displayName = :newName WHERE id = :id")
    suspend fun rename(id: Long, newName: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(sound: CustomSoundEntity): Long

    @Delete
    suspend fun delete(sound: CustomSoundEntity)
}

@Dao
interface DhikrDao {
    @Query("SELECT * FROM dhikr_items WHERE categoryKey = :category AND isDeleted = 0 ORDER BY sortOrder ASC, originalNumber ASC, id ASC")
    fun observeByCategory(category: String): Flow<List<DhikrItemEntity>>

    @Query("SELECT * FROM dhikr_items WHERE categoryKey = :category AND isDeleted = 0 ORDER BY sortOrder ASC, originalNumber ASC, id ASC")
    suspend fun getByCategoryOnce(category: String): List<DhikrItemEntity>

    @Query("SELECT * FROM dhikr_items WHERE categoryKey = 'WADHKURU' AND isEnabled = 1 AND isDeleted = 0 ORDER BY sortOrder ASC, id ASC")
    suspend fun getEnabledFloatingDhikrsOnce(): List<DhikrItemEntity>

    @Query("SELECT * FROM dhikr_items WHERE isDeleted = 0 ORDER BY sortOrder ASC, originalNumber ASC, id ASC")
    fun observeAll(): Flow<List<DhikrItemEntity>>

    @Query("SELECT stableKey FROM dhikr_items WHERE stableKey != ''")
    suspend fun getAllStableKeysOnce(): List<String>

    @Query("SELECT * FROM dhikr_items WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): DhikrItemEntity?

    @Query("SELECT * FROM dhikr_items WHERE stableKey = :stableKey LIMIT 1")
    suspend fun getByStableKey(stableKey: String): DhikrItemEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: DhikrItemEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAllIgnore(items: List<DhikrItemEntity>)

    @Update
    suspend fun update(item: DhikrItemEntity)

    @Delete
    suspend fun delete(item: DhikrItemEntity)

    @Query("UPDATE dhikr_items SET isDeleted = 1 WHERE id = :id")
    suspend fun markDeleted(id: Long)

    @Query("UPDATE dhikr_items SET remainingCount = :remaining WHERE id = :id")
    suspend fun updateRemaining(id: Long, remaining: Int)

    @Query("UPDATE dhikr_items SET completedCount = :completed, remainingCount = :remaining, isCompleted = :isCompleted WHERE id = :id")
    suspend fun updateProgress(id: Long, completed: Int, remaining: Int, isCompleted: Boolean)

    @Query("UPDATE dhikr_items SET completedCount = 0, remainingCount = CASE WHEN hasRepeatCount = 1 THEN targetCount ELSE 1 END, isCompleted = 0 WHERE categoryKey = :category AND isDeleted = 0")
    suspend fun resetCategoryCounts(category: String)

    @Query("UPDATE dhikr_items SET sortOrder = :sortOrder WHERE id = :id")
    suspend fun updateSortOrder(id: Long, sortOrder: Int)
}

@Dao
interface TasbeehDao {
    @Query("SELECT * FROM tasbeeh_items ORDER BY sortOrder ASC, id ASC")
    fun observeAll(): Flow<List<TasbeehEntity>>

    @Query("SELECT * FROM tasbeeh_items WHERE id = :id")
    suspend fun getById(id: Long): TasbeehEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: TasbeehEntity): Long

    @Update
    suspend fun update(item: TasbeehEntity)

    @Delete
    suspend fun delete(item: TasbeehEntity)

    @Query("UPDATE tasbeeh_items SET soundEnabled = :sound, hapticEnabled = :haptic, targetCount = :target WHERE id IN (:ids)")
    suspend fun updateGroupSettings(ids: List<Long>, sound: Boolean, haptic: Boolean, target: Int)
}

@Dao
interface CalendarDao {
    @Query("SELECT * FROM time_block_categories ORDER BY name ASC")
    fun observeCategories(): Flow<List<TimeBlockCategoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCategory(cat: TimeBlockCategoryEntity): Long

    @Delete
    suspend fun deleteCategory(cat: TimeBlockCategoryEntity)

    @Query("UPDATE time_block_categories SET colorKey = :colorKey WHERE id = :categoryId")
    suspend fun updateCategoryColor(categoryId: Long, colorKey: String)

    @Query("UPDATE calendar_events SET effectiveColorKey = :colorKey, colorOverrideKey = NULL WHERE categoryId = :categoryId")
    suspend fun updateEventsColorForCategory(categoryId: Long, colorKey: String)

    @Query("SELECT * FROM calendar_events WHERE isDeletedOccurrence = 0 ORDER BY startEpochMillis ASC")
    fun observeAllEvents(): Flow<List<CalendarEventEntity>>

    @Query("SELECT * FROM calendar_events ORDER BY startEpochMillis ASC")
    fun observeAllEventsIncludingTombstones(): Flow<List<CalendarEventEntity>>

    @Query("SELECT * FROM calendar_events WHERE isDeletedOccurrence = 0 AND isTimeBlock = 0 ORDER BY startEpochMillis ASC")
    fun observeAppointments(): Flow<List<CalendarEventEntity>>

    @Query("SELECT * FROM calendar_events WHERE isDeletedOccurrence = 0 ORDER BY startEpochMillis ASC")
    suspend fun getAllEventsOnce(): List<CalendarEventEntity>

    @Query("SELECT * FROM calendar_events ORDER BY startEpochMillis ASC")
    suspend fun getAllEventsIncludingTombstonesOnce(): List<CalendarEventEntity>

    @Query("SELECT id FROM calendar_events WHERE recurrenceSeriesId = :seriesId")
    suspend fun getSeriesEventIdsOnce(seriesId: String): List<Long>

    @Query("SELECT id FROM calendar_events WHERE recurrenceSeriesId = :seriesId AND startEpochMillis >= :fromMillis")
    suspend fun getFutureSeriesEventIdsOnce(seriesId: String, fromMillis: Long): List<Long>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEvent(event: CalendarEventEntity): Long

    @Update
    suspend fun updateEvent(event: CalendarEventEntity)

    @Delete
    suspend fun deleteEvent(event: CalendarEventEntity)

    @Query("DELETE FROM calendar_events WHERE recurrenceSeriesId = :seriesId AND startEpochMillis >= :fromMillis")
    suspend fun deleteFutureOccurrences(seriesId: String, fromMillis: Long)

    @Query("DELETE FROM calendar_events WHERE recurrenceSeriesId = :seriesId")
    suspend fun deleteWholeSeries(seriesId: String)

    @Query("SELECT * FROM calendar_events WHERE recurrenceSeriesId = :seriesId AND isExceptionOverride = 0 AND isDeletedOccurrence = 0 LIMIT 1")
    suspend fun getSeriesMasterOnce(seriesId: String): CalendarEventEntity?

    @Query("UPDATE calendar_events SET recurrenceEndDateIso = :endDateIso, recurrenceEndEpochMillis = :endMillis WHERE recurrenceSeriesId = :seriesId AND isExceptionOverride = 0 AND isDeletedOccurrence = 0")
    suspend fun truncateSeriesEnd(seriesId: String, endDateIso: String, endMillis: Long)

    @Query("UPDATE calendar_events SET title = :title, description = :desc, location = :location, effectiveColorKey = :colorKey, reminderMinutesBefore = :remMin WHERE recurrenceSeriesId = :seriesId")
    suspend fun updateWholeSeries(
        seriesId: String,
        title: String,
        desc: String,
        location: String,
        colorKey: String,
        remMin: Int
    )

    @Query("SELECT * FROM calendar_events WHERE id = :id LIMIT 1")
    suspend fun getEventByIdOnce(id: Long): CalendarEventEntity?

    @Query("SELECT * FROM tasks ORDER BY isCompleted ASC, dueDateIso ASC, id DESC")
    fun observeTasks(): Flow<List<TaskEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTask(task: TaskEntity): Long

    @Update
    suspend fun updateTask(task: TaskEntity)

    @Delete
    suspend fun deleteTask(task: TaskEntity)

    @Query("SELECT * FROM notes ORDER BY updatedAtMillis DESC")
    fun observeNotes(): Flow<List<NoteEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertNote(note: NoteEntity): Long

    @Delete
    suspend fun deleteNote(note: NoteEntity)
}

@Dao
interface LifeModulesDao {
    // Occasions
    @Query("SELECT * FROM occasions ORDER BY dateIso ASC")
    fun observeOccasions(): Flow<List<OccasionEntity>>

    @Query("SELECT * FROM occasions")
    suspend fun getOccasionsOnce(): List<OccasionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertOccasion(item: OccasionEntity): Long

    @Delete
    suspend fun deleteOccasion(item: OccasionEntity)

    // Medications
    @Query("SELECT * FROM medication_people ORDER BY name ASC")
    fun observePeople(): Flow<List<MedicationPersonEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPerson(person: MedicationPersonEntity): Long

    @Delete
    suspend fun deletePerson(person: MedicationPersonEntity)

    @Query("SELECT * FROM medications ORDER BY name ASC")
    fun observeMedications(): Flow<List<MedicationEntity>>

    @Query("SELECT * FROM medications WHERE id = :id")
    suspend fun getMedicationOnce(id: Long): MedicationEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMedication(med: MedicationEntity): Long

    @Update
    suspend fun updateMedication(med: MedicationEntity)

    @Delete
    suspend fun deleteMedication(med: MedicationEntity)

    @Query("SELECT * FROM medication_doses ORDER BY scheduledEpochMillis ASC")
    fun observeDoseLogs(): Flow<List<MedicationDoseLogEntity>>

    @Query("SELECT * FROM medication_doses WHERE medicationId = :medId ORDER BY scheduledEpochMillis DESC")
    fun observeDoseLogsForMed(medId: Long): Flow<List<MedicationDoseLogEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDoseLog(log: MedicationDoseLogEntity): Long

    @Query("DELETE FROM medication_doses WHERE medicationId = :medId AND status != 'PENDING'")
    suspend fun clearHistoryForMed(medId: Long)

    // v8 Multiple independent medication reminders
    @Query("SELECT * FROM medication_reminders ORDER BY medicationId ASC, hour24 ASC, minute ASC")
    fun observeAllMedicationReminders(): Flow<List<MedicationReminderEntity>>

    @Query("SELECT * FROM medication_reminders WHERE medicationId = :medId ORDER BY hour24 ASC, minute ASC")
    suspend fun getMedicationRemindersOnce(medId: Long): List<MedicationReminderEntity>

    @Query("SELECT * FROM medication_reminders ORDER BY medicationId ASC, hour24 ASC, minute ASC")
    suspend fun getAllMedicationRemindersOnce(): List<MedicationReminderEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMedicationReminder(item: MedicationReminderEntity): Long

    @Delete
    suspend fun deleteMedicationReminder(item: MedicationReminderEntity)

    @Query("DELETE FROM medication_reminders WHERE medicationId = :medId")
    suspend fun deleteRemindersForMedication(medId: Long)

    // Financial Obligations
    @Query("SELECT * FROM financial_obligations ORDER BY dueDateEpochMillis ASC")
    fun observeObligations(): Flow<List<FinancialObligationEntity>>

    @Query("SELECT * FROM financial_obligations WHERE id = :id")
    suspend fun getObligationOnce(id: Long): FinancialObligationEntity?

    @Query("SELECT DISTINCT partyName FROM financial_obligations WHERE partyName != '' ORDER BY partyName ASC")
    fun observeDistinctPartyNames(): Flow<List<String>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertObligation(item: FinancialObligationEntity): Long

    @Update
    suspend fun updateObligation(item: FinancialObligationEntity)

    @Delete
    suspend fun deleteObligation(item: FinancialObligationEntity)

    @Query("SELECT * FROM financial_installments WHERE obligationId = :obligationId ORDER BY installmentNumber ASC")
    fun observeInstallmentsFor(obligationId: Long): Flow<List<FinancialInstallmentEntity>>

    @Query("SELECT * FROM financial_installments ORDER BY dueDateEpochMillis ASC")
    fun observeAllInstallments(): Flow<List<FinancialInstallmentEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertInstallments(items: List<FinancialInstallmentEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertInstallment(item: FinancialInstallmentEntity): Long

    @Delete
    suspend fun deleteInstallment(item: FinancialInstallmentEntity)

    @Query("DELETE FROM financial_installments WHERE obligationId = :obligationId")
    suspend fun deleteInstallmentsFor(obligationId: Long)

    @Query("SELECT * FROM financial_payments WHERE obligationId = :obligationId ORDER BY paidAtMillis DESC")
    fun observePaymentsFor(obligationId: Long): Flow<List<FinancialPaymentEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPayment(payment: FinancialPaymentEntity): Long

    // Study Events
    @Query("SELECT * FROM study_events ORDER BY dateEpochMillis ASC")
    fun observeStudyEvents(): Flow<List<StudyEventEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertStudyEvent(item: StudyEventEntity): Long

    @Delete
    suspend fun deleteStudyEvent(item: StudyEventEntity)
}

@Dao
interface WidgetNotePinDao {
    @Query("SELECT * FROM widget_note_pins WHERE appWidgetId = :widgetId LIMIT 1")
    suspend fun getPin(widgetId: Int): WidgetNotePinEntity?

    @Query("SELECT * FROM widget_note_pins")
    suspend fun getAllPins(): List<WidgetNotePinEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPin(pin: WidgetNotePinEntity)

    @Query("DELETE FROM widget_note_pins WHERE appWidgetId = :widgetId")
    suspend fun deletePin(widgetId: Int)

    @Query("DELETE FROM widget_note_pins WHERE noteId = :noteId")
    suspend fun deletePinsForNote(noteId: Long)
}
