package com.example.ui

import android.app.Application
import android.content.Intent
import android.provider.Settings
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.MawaqeetApp
import com.example.data.local.*
import com.example.domain.home.ForgottenDhikrCard
import com.example.domain.home.observeUpcomingCarousel
import com.example.domain.home.UpcomingCarouselItem
import com.example.platform.FloatingDhikrService
import com.example.platform.LocalMediaStorage
import com.example.platform.MawaqeetPrayerWidget
import com.example.platform.MawaqeetWidgetRenderer
import com.example.platform.LocationAcquisitionResult
import com.example.platform.LocationTrackingManager
import com.example.platform.PrayerCountdownNotifier
import com.example.platform.ReminderReconciler
import com.example.platform.SakinahAuthorityState
import com.example.platform.SakinahGuardService
import com.example.platform.SakinahScheduler
import com.example.platform.SakinahSessionAuthority
import com.example.platform.SakinahUsageMonitor
import com.example.platform.StartupAppearanceCache
import android.util.Log
import com.example.domain.location.OfflineTimeZoneResolver
import com.example.domain.recurrence.RecurrenceScope
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.withContext

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as MawaqeetApp
    val repository: MawaqeetRepository = app.container.repository
    val extRepository: MawaqeetExtendedRepository = app.container.extendedRepository
    val scheduler = app.container.reminderScheduler
    private val settingsWriteMutex = Mutex()
    private val settingsWriteGeneration = AtomicLong(0L)

    private val _isLoaded = MutableStateFlow(false)
    val isLoaded: StateFlow<Boolean> = _isLoaded.asStateFlow()

    private val _initError = MutableStateFlow<String?>(null)
    val initError: StateFlow<String?> = _initError.asStateFlow()

    // No periodic UI clock work while no visible destination or carousel needs it.
    val nowMillis: StateFlow<Long> = flow {
        while (true) {
            val now = System.currentTimeMillis()
            emit(now)
            val msToNextQuarterMin = 15_000L - (now % 15_000L)
            delay(msToNextQuarterMin.coerceAtLeast(1_000L))
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(), System.currentTimeMillis())

    // The legacy progress surface now reports the one-time file preparation rather than row imports.
    val isImportingGeoNames: StateFlow<Boolean> = GeoNamesStore.isPreparing
    val geoImportedCount: StateFlow<Int> = GeoNamesStore.availableCount

    // Hydrate Frame-1 visual appearance from SharedPreferences before Room emits.
    private val initialCachedSettings = StartupAppearanceCache.applyTo(app, AppSettingsEntity())
    // Optimistic in-memory copy so theme, background, font, and corner radius apply on the very next frame.
    private val _optimisticSettings = MutableStateFlow<AppSettingsEntity?>(null)
    val settings: StateFlow<AppSettingsEntity> = combine(
        repository.settingsFlow,
        _optimisticSettings
    ) { dbSettings, optimistic ->
        optimistic ?: dbSettings
    }.stateIn(viewModelScope, SharingStarted.Eagerly, initialCachedSettings)

    val prayerConfigs: StateFlow<List<PrayerConfigEntity>> = repository.prayerConfigsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val prayerNotifications: StateFlow<List<PrayerNotificationEntity>> = repository.prayerNotificationsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val sunnahProgress: StateFlow<SunnahRawatibProgressEntity> = repository.sunnahProgressFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SunnahRawatibProgressEntity())

    val allDhikrs: StateFlow<List<DhikrItemEntity>> = repository.allDhikrsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val tasbeehList: StateFlow<List<TasbeehEntity>> = repository.tasbeehListFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val timeBlockCategories: StateFlow<List<TimeBlockCategoryEntity>> = repository.timeBlockCategoriesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val calendarEvents: StateFlow<List<CalendarEventEntity>> = repository.calendarEventsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val calendarEventsForExpansion: StateFlow<List<CalendarEventEntity>> = repository.calendarEventsForExpansionFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val tasks: StateFlow<List<TaskEntity>> = repository.tasksFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val notes: StateFlow<List<NoteEntity>> = repository.notesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val occasions: StateFlow<List<OccasionEntity>> = repository.occasionsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val medicationPeople: StateFlow<List<MedicationPersonEntity>> = repository.medicationPeopleFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val medications: StateFlow<List<MedicationEntity>> = repository.medicationsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val medicationReminders: StateFlow<List<MedicationReminderEntity>> = repository.medicationRemindersFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val doseLogs: StateFlow<List<MedicationDoseLogEntity>> = repository.doseLogsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val obligations: StateFlow<List<FinancialObligationEntity>> = repository.obligationsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allInstallments: StateFlow<List<FinancialInstallmentEntity>> = repository.allInstallmentsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val distinctParties: StateFlow<List<String>> = repository.distinctPartiesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // Extended Study
    val studySubjects: StateFlow<List<StudySubjectEntity>> = extRepository.studySubjectsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val studyItems: StateFlow<List<StudyItemEntity>> = extRepository.studyItemsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val studyCrossRefs: StateFlow<List<StudySubjectCrossRef>> = extRepository.studyCrossRefsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val studyStatHistory: StateFlow<List<StudyStatHistoryEntity>> = extRepository.studyStatHistoryFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // Extended Travel
    val trips: StateFlow<List<TripEntity>> = extRepository.tripsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val trashedTrips: StateFlow<List<TripEntity>> = extRepository.trashedTripsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val tripStops: StateFlow<List<TripStopEntity>> = extRepository.tripStopsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val tripBookings: StateFlow<List<TripBookingEntity>> = extRepository.tripBookingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val tripTravelers: StateFlow<List<TripTravelerEntity>> = extRepository.tripTravelersFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val tripAttachments: StateFlow<List<TripAttachmentEntity>> = extRepository.tripAttachmentsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val tripReminders: StateFlow<List<TripReminderEntity>> = extRepository.tripRemindersFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val tripPrepTasks: StateFlow<List<TripPrepTaskEntity>> = extRepository.tripPrepTasksFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // Extended Notes
    val noteFolders: StateFlow<List<NoteFolderEntity>> = extRepository.noteFoldersFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val noteFolderRefs: StateFlow<List<NoteFolderCrossRef>> = extRepository.noteFolderRefsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val noteLabels: StateFlow<List<NoteLabelEntity>> = extRepository.noteLabelsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val noteLabelRefs: StateFlow<List<NoteLabelCrossRef>> = extRepository.noteLabelRefsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val noteAttachments: StateFlow<List<NoteAttachmentEntity>> = extRepository.noteAttachmentsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // Extended Tasks
    val taskFolders: StateFlow<List<TaskFolderEntity>> = extRepository.taskFoldersFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val taskCategories: StateFlow<List<TaskCategoryEntity>> = extRepository.taskCategoriesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val taskProjects: StateFlow<List<TaskProjectEntity>> = extRepository.taskProjectsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val taskHistory: StateFlow<List<TaskHistoryEntity>> = extRepository.taskHistoryFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // Extended Sakinah
    val sakinahAppLists: StateFlow<List<SakinahAppListEntity>> = extRepository.sakinahAppListsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val sakinahPresets: StateFlow<List<SakinahPresetEntity>> = extRepository.sakinahPresetsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val sakinahSchedules: StateFlow<List<SakinahScheduleEntity>> = extRepository.sakinahSchedulesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val sakinahSessions: StateFlow<List<SakinahActiveSessionEntity>> = extRepository.sakinahSessionsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val sakinahBlockedWebsites: StateFlow<List<SakinahBlockedWebsiteEntity>> = extRepository.sakinahBlockedWebsitesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val sakinahDailyLimits: StateFlow<List<SakinahDailyLimitEntity>> = extRepository.sakinahDailyLimitsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val sakinahAuthorityState: StateFlow<SakinahAuthorityState> = SakinahSessionAuthority.state

    // System Meta & v3 Home/Occasion Extensions
    val notificationGroups: StateFlow<List<NotificationGroupEntity>> = extRepository.notificationGroupsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val backupHistory: StateFlow<List<BackupMetadataEntity>> = extRepository.backupsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val occasionAttachments: StateFlow<List<OccasionAttachmentEntity>> = extRepository.occasionAttachmentsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val ballighooItems: StateFlow<List<BallighooItemEntity>> = extRepository.ballighooItemsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val customSounds: StateFlow<List<CustomSoundEntity>> = repository.customSoundsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val quietHoursPeriods: StateFlow<List<QuietHoursPeriodEntity>> = extRepository.quietHoursPeriodsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // Subscription to persisted entries exists only when Home needs the carousel,
    // and only for categories selected by the user.
    val upcomingCarouselItems: StateFlow<List<UpcomingCarouselItem>> = observeUpcomingCarousel(
        settings = settings,
        nowMillis = nowMillis,
        tasks = tasks,
        events = calendarEvents,
        occasions = occasions,
        medications = medications,
        studyItems = studyItems,
        trips = trips
    ).flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(), emptyList())

    init {
        initializeApp()
    }

    fun retryInitialization() {
        _initError.value = null
        initializeApp()
    }

    private fun initializeApp() {
        viewModelScope.launch {
            try {
                repository.ensureInitialized()
                extRepository.ensureDefaults()
                val s = repository.getSettingsOnce()
                StartupAppearanceCache.save(app, s)
                repository.checkSunnahDayRollover(s.timeZoneId)
                repository.checkSalawatDayRollover(s.timeZoneId)
                _initError.value = null
                _isLoaded.value = true
                reschedulePrayers()
                val sessions = app.container.database.sakinahDao().observeSessions().first()
                if (s.sakinahEnabled && SakinahUsageMonitor.primaryActiveSession(sessions, System.currentTimeMillis()) != null) {
                    SakinahGuardService.ensureRunning(app)
                }
            } catch (error: Exception) {
                Log.e("MawaqeetInit", "Startup initialization failed", error)
                _initError.value = error.localizedMessage?.takeIf { it.isNotBlank() }
                    ?: "حدث خطأ غير متوقع أثناء تجهيز قاعدة البيانات المحلية."
            }
        }
    }

    // City queries wait for the shared importer; first-launch search must not race an empty table.
    suspend fun searchGeoPlaces(query: String, limit: Int = 50): List<GeoPlaceEntity> =
        withContext(Dispatchers.IO) {
            repository.ensureInitialized()
            extRepository.searchGeoPlaces(query, limit)
        }

    suspend fun findNearestGeoPlace(lat: Double, lon: Double): GeoPlaceEntity? =
        withContext(Dispatchers.IO) {
            repository.ensureInitialized()
            extRepository.findNearestGeoPlace(lat, lon)
        }

    suspend fun resolveTimeZoneId(
        latitude: Double,
        longitude: Double,
        fallbackTimeZoneId: String
    ): String = withContext(Dispatchers.IO) {
        val resolved = runCatching {
            OfflineTimeZoneResolver.resolve(latitude, longitude)
        }.getOrNull()
        resolved ?: runCatching { ZoneId.of(fallbackTimeZoneId).id }.getOrDefault("UTC")
    }

    private var lastForegroundLocationRefreshMillis = 0L
    private var lastForegroundRefreshAttemptMillis = 0L
    private var foregroundRefreshInFlight = false

    fun updateSettings(transform: (AppSettingsEntity) -> AppSettingsEntity) {
        // Optimistic UI remains immediate; persistence is serialized so rapid changes
        // cannot overwrite one another with stale snapshots.
        val optimisticBase = _optimisticSettings.value ?: settings.value
        val optimisticNext = transform(optimisticBase)
        val generation = settingsWriteGeneration.incrementAndGet()
        _optimisticSettings.value = optimisticNext
        StartupAppearanceCache.save(app, optimisticNext)

        viewModelScope.launch {
            settingsWriteMutex.withLock {
                val previousSettings = repository.getSettingsOnce()
                repository.updateSettings(transform)
                val updatedSettings = repository.getSettingsOnce()
                if (settingsWriteGeneration.get() == generation) {
                    StartupAppearanceCache.save(app, updatedSettings)
                    _optimisticSettings.value = null
                }

                val locationControlsChanged =
                    previousSettings.gpsEnabled != updatedSettings.gpsEnabled ||
                    previousSettings.autoCityUpdateEnabled != updatedSettings.autoCityUpdateEnabled ||
                    previousSettings.locationPinned != updatedSettings.locationPinned ||
                    previousSettings.latitude != updatedSettings.latitude ||
                    previousSettings.longitude != updatedSettings.longitude ||
                    previousSettings.manualTimeZoneEnabled != updatedSettings.manualTimeZoneEnabled

                if (locationControlsChanged) {
                    LocationTrackingManager.reconcile(app.applicationContext, updatedSettings)
                    if (updatedSettings.gpsEnabled && !updatedSettings.locationPinned) {
                        refreshLocationIfNeeded(force = true)
                    }
                }

                val notificationControlsChanged =
                    previousSettings.globalNotifsEnabled != updatedSettings.globalNotifsEnabled ||
                    previousSettings.timeZoneId != updatedSettings.timeZoneId ||
                    previousSettings.quietHoursEnabled != updatedSettings.quietHoursEnabled ||
                    previousSettings.quietHoursStart != updatedSettings.quietHoursStart ||
                    previousSettings.quietHoursEnd != updatedSettings.quietHoursEnd ||
                    previousSettings.quietHoursExemptCsv != updatedSettings.quietHoursExemptCsv ||
                    previousSettings.morningAdhkarReminderEnabled != updatedSettings.morningAdhkarReminderEnabled ||
                    previousSettings.morningAdhkarReminderTime != updatedSettings.morningAdhkarReminderTime ||
                    previousSettings.eveningAdhkarReminderEnabled != updatedSettings.eveningAdhkarReminderEnabled ||
                    previousSettings.eveningAdhkarReminderTime != updatedSettings.eveningAdhkarReminderTime

                if (notificationControlsChanged) {
                    ReminderReconciler.reconcileAll(app.applicationContext)
                }

                val prayerScheduleChanged =
                    previousSettings.latitude != updatedSettings.latitude ||
                    previousSettings.longitude != updatedSettings.longitude ||
                    previousSettings.timeZoneId != updatedSettings.timeZoneId ||
                    previousSettings.calculationMethod != updatedSettings.calculationMethod ||
                    previousSettings.madhhab != updatedSettings.madhhab ||
                    previousSettings.highLatitudeRule != updatedSettings.highLatitudeRule ||
                    previousSettings.globalNotifsEnabled != updatedSettings.globalNotifsEnabled ||
                    previousSettings.quietHoursEnabled != updatedSettings.quietHoursEnabled ||
                    previousSettings.quietHoursStart != updatedSettings.quietHoursStart ||
                    previousSettings.quietHoursEnd != updatedSettings.quietHoursEnd ||
                    previousSettings.quietHoursExemptCsv != updatedSettings.quietHoursExemptCsv ||
                    previousSettings.prayerSnoozeEnabled != updatedSettings.prayerSnoozeEnabled ||
                    previousSettings.defaultSnoozeMinutes != updatedSettings.defaultSnoozeMinutes ||
                    previousSettings.persistentPrayerNotifEnabled != updatedSettings.persistentPrayerNotifEnabled

                if (prayerScheduleChanged) {
                    reschedulePrayers()
                }

                val widgetAppearanceChanged =
                    previousSettings.fontKey != updatedSettings.fontKey ||
                    previousSettings.themeMode != updatedSettings.themeMode ||
                    previousSettings.isDarkMode != updatedSettings.isDarkMode ||
                    previousSettings.highContrast != updatedSettings.highContrast ||
                    previousSettings.cardStyle != updatedSettings.cardStyle ||
                    previousSettings.cornerRadiusDp != updatedSettings.cornerRadiusDp ||
                    previousSettings.appBgMode != updatedSettings.appBgMode ||
                    previousSettings.appBgColorHex != updatedSettings.appBgColorHex ||
                    previousSettings.widgetAccentKey != updatedSettings.widgetAccentKey ||
                    previousSettings.widgetTransparency != updatedSettings.widgetTransparency ||
                    previousSettings.widgetDesignKey != updatedSettings.widgetDesignKey ||
                    previousSettings.widgetBgColorHex != updatedSettings.widgetBgColorHex

                val prayerWidgetDataChanged = prayerScheduleChanged ||
                    previousSettings.hijriOffset != updatedSettings.hijriOffset ||
                    previousSettings.use24Hour != updatedSettings.use24Hour ||
                    previousSettings.cityNameAr != updatedSettings.cityNameAr

                if (widgetAppearanceChanged || prayerWidgetDataChanged) {
                    MawaqeetWidgetRenderer.updateAllWidgetsSuspend(app)
                }
                if (widgetAppearanceChanged) {
                    com.example.platform.MawaqeetTasksWidget.requestRefresh(app)
                    com.example.platform.MawaqeetNotesWidget.requestRefresh(app)
                    com.example.platform.MawaqeetAllNotesWidget.requestRefresh(app)
                    com.example.platform.MawaqeetCalendarWidget.requestRefresh(app)
                    com.example.platform.MawaqeetTasbihWidget.requestRefresh(app)
                } else if (previousSettings.primaryCalendarSystem != updatedSettings.primaryCalendarSystem ||
                    previousSettings.weekStartDay != updatedSettings.weekStartDay ||
                    previousSettings.hijriOffset != updatedSettings.hijriOffset
                ) {
                    com.example.platform.MawaqeetCalendarWidget.requestRefresh(app)
                }
            }
        }
    }

    /**
     * Called when the app becomes visible. Only stamps [lastForegroundLocationRefreshMillis]
     * after a real location fix is acquired, and does not require background auto-update
     * permission or toggle for foreground refreshes.
     */
    fun refreshLocationIfNeeded(force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - lastForegroundLocationRefreshMillis < 15L * 60L * 1_000L) return
        if (!force && (foregroundRefreshInFlight || now - lastForegroundRefreshAttemptMillis < 10_000L)) return

        viewModelScope.launch {
            try {
                repository.ensureInitialized()
                val current = repository.getSettingsOnce()
                LocationTrackingManager.reconcile(app.applicationContext, current)
                if (!current.gpsEnabled || current.locationPinned ||
                    !LocationTrackingManager.hasForegroundPermission(app.applicationContext)
                ) return@launch

                foregroundRefreshInFlight = true
                lastForegroundRefreshAttemptMillis = System.currentTimeMillis()
                LocationTrackingManager.requestForegroundRefresh(app.applicationContext) { result, _ ->
                    foregroundRefreshInFlight = false
                    if (result is LocationAcquisitionResult.Success) {
                        lastForegroundLocationRefreshMillis = System.currentTimeMillis()
                    }
                }
            } catch (error: Exception) {
                foregroundRefreshInFlight = false
                Log.w("MawaqeetLocation", "Foreground location refresh was skipped.", error)
            }
        }
    }

    /** Font changes now apply IMMEDIATELY without restarting the app (Prompt 2 override). */
    fun selectFontImmediate(fontKey: String) {
        updateSettings { it.copy(fontKey = fontKey) }
    }

    fun completeOnboarding() {
        viewModelScope.launch {
            repository.updateSettings { it.copy(onboardingCompleted = true, onboardingStep = 4) }
            val updated = repository.getSettingsOnce()
            StartupAppearanceCache.save(app, updated)
            LocationTrackingManager.reconcile(app.applicationContext, updated)
            reschedulePrayers()
            MawaqeetWidgetRenderer.updateAllWidgetsSuspend(app)
        }
    }

    fun savePrayerConfig(config: PrayerConfigEntity) {
        viewModelScope.launch {
            repository.upsertPrayerConfig(config)
            reschedulePrayers()
            MawaqeetWidgetRenderer.updateAllWidgetsSuspend(app)
        }
    }

    fun upsertPrayerNotification(notification: PrayerNotificationEntity) {
        viewModelScope.launch {
            repository.upsertPrayerNotification(notification)
            reschedulePrayers()
        }
    }

    fun deletePrayerNotification(notification: PrayerNotificationEntity) {
        viewModelScope.launch {
            val reqCode = 1500 + (notification.id.toInt() and 0x7FFF)
            scheduler.cancelAlarmAndNotification(reqCode)
            repository.deletePrayerNotification(notification)
            reschedulePrayers()
        }
    }

    private fun reschedulePrayers() {
        viewModelScope.launch {
            scheduler.ensureNotificationChannels()
            val s = repository.getSettingsOnce()
            val cfgs = repository.getAllPrayerConfigsOnce()
            val customNotifs = app.container.database.settingsDao().getAllPrayerNotificationsOnce()
            scheduler.schedulePrayerReminders(s, cfgs, customNotifs)
            PrayerCountdownNotifier.update(app.applicationContext, s, cfgs)
        }
    }

    fun tapSunnahCell(cellKey: String) = viewModelScope.launch {
        repository.tapSunnahCell(cellKey, settings.value.timeZoneId)
    }

    // Home Cards: Salawat daily counter & Ballighoo changeable items
    fun incrementSalawat() = viewModelScope.launch {
        repository.incrementSalawat(settings.value.timeZoneId)
    }
    fun resetSalawat() = viewModelScope.launch {
        repository.resetSalawatToday(settings.value.timeZoneId)
    }
    fun switchBallighooItem(index: Int) = viewModelScope.launch {
        repository.updateSettings { it.copy(ballighooItemIndex = index) }
    }
    fun addBallighooItem(text: String, sourceLabel: String) = viewModelScope.launch {
        val nextSort = (ballighooItems.value.maxOfOrNull { it.sortOrder } ?: -1) + 1
        extRepository.upsertBallighooItem(
            BallighooItemEntity(text = text, sourceLabel = sourceLabel, isUserAdded = true, sortOrder = nextSort)
        )
        repository.updateSettings { it.copy(ballighooItemIndex = ballighooItems.value.size) }
    }

    // Independent «واذكر ربك إذا نسيت» Home card (5 dhikrs × 10 taps each)
    fun advanceDhikrCard() {
        val base = _optimisticSettings.value ?: settings.value
        val nextState = ForgottenDhikrCard.advance(ForgottenDhikrCard.fromSettings(base))
        _optimisticSettings.value = base.copy(
            dhikrCardStepIndex = nextState.stepIndex,
            dhikrCardStepCount = nextState.stepCount,
            dhikrCardCompleted = nextState.completed
        )
        viewModelScope.launch {
            repository.updateSettings {
                val st = ForgottenDhikrCard.advance(ForgottenDhikrCard.fromSettings(it))
                it.copy(
                    dhikrCardStepIndex = st.stepIndex,
                    dhikrCardStepCount = st.stepCount,
                    dhikrCardCompleted = st.completed
                )
            }
            _optimisticSettings.value = null
        }
    }

    fun resetDhikrCard() {
        val base = _optimisticSettings.value ?: settings.value
        val resetState = ForgottenDhikrCard.reset()
        _optimisticSettings.value = base.copy(
            dhikrCardStepIndex = resetState.stepIndex,
            dhikrCardStepCount = resetState.stepCount,
            dhikrCardCompleted = resetState.completed
        )
        viewModelScope.launch {
            repository.updateSettings {
                val st = ForgottenDhikrCard.reset()
                it.copy(
                    dhikrCardStepIndex = st.stepIndex,
                    dhikrCardStepCount = st.stepCount,
                    dhikrCardCompleted = st.completed
                )
            }
            _optimisticSettings.value = null
        }
    }

    fun toggleFloatingDhikrService(enabled: Boolean) {
        viewModelScope.launch {
            repository.updateSettings { it.copy(overlayEnabled = enabled) }
            val intent = Intent(app, FloatingDhikrService::class.java)
            if (enabled && Settings.canDrawOverlays(app)) {
                runCatching {
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                        app.startForegroundService(intent)
                    } else app.startService(intent)
                }
            } else {
                runCatching { app.stopService(intent) }
            }
        }
    }

    // Dhikr & Tasbeeh
    fun decrementDhikr(item: DhikrItemEntity) = viewModelScope.launch { repository.advanceDhikr(item) }
    fun advanceDhikr(item: DhikrItemEntity) = viewModelScope.launch { repository.advanceDhikr(item) }
    fun upsertDhikr(item: DhikrItemEntity) = viewModelScope.launch { repository.upsertDhikr(item) }
    fun updateDhikr(item: DhikrItemEntity) = viewModelScope.launch { repository.updateDhikr(item) }
    fun addUserDhikr(categoryKey: String, text: String, hasRepeatCount: Boolean, repeatCount: Int, source: String) =
        viewModelScope.launch { repository.addUserDhikr(categoryKey, text, hasRepeatCount, repeatCount, source) }
    fun editDhikrItem(id: Long, newText: String, hasRepeatCount: Boolean, repeatCount: Int, source: String) =
        viewModelScope.launch { repository.editDhikrItem(id, newText, hasRepeatCount, repeatCount, source) }
    fun deleteDhikr(item: DhikrItemEntity) = viewModelScope.launch { repository.deleteDhikr(item) }
    fun moveDhikr(categoryKey: String, id: Long, moveUp: Boolean) =
        viewModelScope.launch { repository.moveDhikr(categoryKey, id, moveUp) }
    fun resetDhikrCategory(categoryKey: String) =
        viewModelScope.launch { repository.resetDhikrCategory(categoryKey) }
    fun upsertTasbeeh(item: TasbeehEntity) = viewModelScope.launch {
        repository.upsertTasbeeh(item)
        com.example.platform.MawaqeetTasbihWidget.requestRefresh(getApplication())
    }
    fun deleteTasbeeh(item: TasbeehEntity) = viewModelScope.launch {
        repository.deleteTasbeeh(item)
        com.example.platform.MawaqeetTasbihWidget.requestRefresh(getApplication())
    }
    fun incrementTasbeeh(id: Long, delta: Int) = viewModelScope.launch {
        repository.incrementTasbeeh(id, delta)
        com.example.platform.MawaqeetTasbihWidget.requestRefresh(getApplication())
    }
    fun resetTasbeehRound(id: Long) = viewModelScope.launch {
        repository.resetTasbeehRound(id)
        com.example.platform.MawaqeetTasbihWidget.requestRefresh(getApplication())
    }
    fun resetTasbeehAll(id: Long) = viewModelScope.launch {
        repository.resetTasbeehAll(id)
        com.example.platform.MawaqeetTasbihWidget.requestRefresh(getApplication())
    }
    fun applyTasbeehGroup(ids: List<Long>, sound: Boolean, haptic: Boolean, target: Int) =
        viewModelScope.launch {
            repository.applyTasbeehGroupSettings(ids, sound, haptic, target)
            com.example.platform.MawaqeetTasbihWidget.requestRefresh(getApplication())
        }

    // Calendar & Time Blocks
    fun upsertCategory(cat: TimeBlockCategoryEntity) = viewModelScope.launch { repository.upsertCategory(cat) }
    fun deleteCategory(cat: TimeBlockCategoryEntity) = viewModelScope.launch { repository.deleteCategory(cat) }
    fun changeBlockColorSingle(event: CalendarEventEntity, colorKey: String) =
        viewModelScope.launch { repository.changeBlockColorSingle(event, colorKey) }
    fun changeCategoryAndAllBlocksColor(categoryId: Long, colorKey: String) =
        viewModelScope.launch { repository.changeCategoryAndAllBlocksColor(categoryId, colorKey) }
    fun upsertCustomSound(sound: CustomSoundEntity) = viewModelScope.launch { repository.upsertCustomSound(sound) }
    fun deleteCustomSound(sound: CustomSoundEntity) = viewModelScope.launch { repository.deleteCustomSound(sound) }
    fun renameCustomSound(sound: CustomSoundEntity, newName: String) = viewModelScope.launch {
        repository.renameCustomSound(sound.id, newName)
    }
    suspend fun findSoundUsages(uriString: String): List<String> = withContext(Dispatchers.IO) {
        repository.findSoundUsages(uriString)
    }

    fun applyRecurringEdit(original: CalendarEventEntity, updated: CalendarEventEntity, scope: RecurrenceScope) =
        viewModelScope.launch {
            val deletedIds = repository.applyRecurringEdit(original, updated, scope, settings.value.timeZoneId)
            ReminderReconciler.cancelEventIds(scheduler, deletedIds)
            ReminderReconciler.reconcileAll(app.applicationContext)
        }

    fun applyRecurringDelete(occurrence: CalendarEventEntity, scope: RecurrenceScope) =
        viewModelScope.launch {
            val deletedIds = repository.applyRecurringDelete(occurrence, scope, settings.value.timeZoneId)
            ReminderReconciler.cancelEventIds(scheduler, deletedIds + occurrence.id)
            ReminderReconciler.reconcileAll(app.applicationContext)
        }

    fun upsertEvent(event: CalendarEventEntity) = viewModelScope.launch {
        val id = repository.upsertEvent(event)
        val saved = event.copy(id = if (event.id == 0L) id else event.id)
        val allEvents = repository.calendarEventsForExpansionFlow.first()
        ReminderReconciler.scheduleEvent(scheduler, saved, settings.value.timeZoneId, allEvents = allEvents)
    }
    fun deleteEvent(event: CalendarEventEntity) = viewModelScope.launch {
        repository.deleteEvent(event)
        ReminderReconciler.cancelEvent(scheduler, event.id)
        ReminderReconciler.reconcileAll(app.applicationContext)
    }
    fun deleteFutureOccurrences(seriesId: String, fromMillis: Long) = viewModelScope.launch {
        val deletedIds = repository.deleteFutureOccurrences(seriesId, fromMillis)
        ReminderReconciler.cancelEventIds(scheduler, deletedIds)
        ReminderReconciler.reconcileAll(app.applicationContext)
    }
    fun updateWholeSeries(event: CalendarEventEntity) = viewModelScope.launch {
        repository.updateWholeSeries(event)
        ReminderReconciler.reconcileAll(app.applicationContext)
    }

    // Occasions, Medications, Financial (wired to unified ReminderReconciler)
    fun upsertOccasion(item: OccasionEntity) = viewModelScope.launch {
        val id = repository.upsertOccasion(item)
        val saved = item.copy(id = if (item.id == 0L) id else item.id)
        ReminderReconciler.scheduleOccasion(scheduler, saved, settings.value.timeZoneId)
    }
    fun deleteOccasion(item: OccasionEntity) = viewModelScope.launch {
        ReminderReconciler.cancelOccasion(scheduler, item.id)
        // Clean up orphan local attachment files and cover image
        extRepository.getOccasionAttachmentsOnce(item.id).forEach { LocalMediaStorage.deleteLocalFile(it.localPath) }
        extRepository.deleteAllAttachmentsForOccasion(item.id)
        LocalMediaStorage.deleteLocalFile(item.coverImagePath)
        item.attachmentsCsv.split(',').forEach { LocalMediaStorage.deleteLocalFile(it.trim()) }
        repository.deleteOccasion(item)
    }
    fun upsertOccasionAttachment(att: OccasionAttachmentEntity) = viewModelScope.launch {
        extRepository.upsertOccasionAttachment(att)
    }
    fun deleteOccasionAttachment(att: OccasionAttachmentEntity) = viewModelScope.launch {
        LocalMediaStorage.deleteLocalFile(att.localPath)
        extRepository.deleteOccasionAttachment(att)
    }
    fun upsertPerson(person: MedicationPersonEntity) = viewModelScope.launch { repository.upsertPerson(person) }
    fun upsertMedication(med: MedicationEntity) = viewModelScope.launch {
        val id = repository.upsertMedication(med)
        val saved = med.copy(id = if (med.id == 0L) id else med.id)
        val customReminders = app.container.database.lifeModulesDao().getAllMedicationRemindersOnce()
            .filter { it.medicationId == saved.id }
        if (customReminders.isNotEmpty()) {
            ReminderReconciler.cancelMedication(scheduler, saved.id)
            customReminders.forEach { r ->
                ReminderReconciler.scheduleMedicationReminder(scheduler, r, saved, settings.value.timeZoneId)
            }
        } else {
            ReminderReconciler.scheduleMedication(scheduler, saved, settings.value.timeZoneId)
        }
    }
    fun deleteMedication(med: MedicationEntity) = viewModelScope.launch {
        ReminderReconciler.cancelMedication(scheduler, med.id)
        app.container.database.lifeModulesDao().getAllMedicationRemindersOnce()
            .filter { it.medicationId == med.id }
            .forEach { ReminderReconciler.cancelMedicationReminder(scheduler, it.id) }
        repository.deleteMedication(med)
    }
    fun upsertMedicationReminder(reminder: MedicationReminderEntity) = viewModelScope.launch {
        val id = repository.upsertMedicationReminder(reminder)
        val saved = reminder.copy(id = if (reminder.id == 0L) id else reminder.id)
        val med = app.container.database.lifeModulesDao().getMedicationOnce(saved.medicationId)
            ?: medications.value.firstOrNull { it.id == saved.medicationId }
        if (med != null) {
            ReminderReconciler.cancelMedication(scheduler, med.id)
            ReminderReconciler.scheduleMedicationReminder(scheduler, saved, med, settings.value.timeZoneId)
        } else {
            android.util.Log.w("MainViewModel", "Skipping medication reminder schedule: parent med=${saved.medicationId} not found yet")
        }
    }
    fun deleteMedicationReminder(reminder: MedicationReminderEntity) = viewModelScope.launch {
        ReminderReconciler.cancelMedicationReminder(scheduler, reminder.id)
        repository.deleteMedicationReminder(reminder)
    }
    fun recordDoseAction(log: MedicationDoseLogEntity, status: String) =
        viewModelScope.launch { repository.recordDoseAction(log, status) }
    fun saveObligation(ob: FinancialObligationEntity, installments: List<FinancialInstallmentEntity>) =
        viewModelScope.launch {
            val id = repository.saveObligationWithInstallments(ob, installments)
            ReminderReconciler.scheduleFinancial(scheduler, ob.copy(id = if (ob.id == 0L) id else ob.id), settings.value.timeZoneId)
        }
    fun upsertInstallment(installment: FinancialInstallmentEntity) = viewModelScope.launch {
        repository.upsertInstallment(installment)
    }
    fun deleteInstallment(installment: FinancialInstallmentEntity) = viewModelScope.launch {
        repository.deleteInstallment(installment)
    }
    fun markInstallmentPaid(installment: FinancialInstallmentEntity, paid: Boolean) = viewModelScope.launch {
        repository.markInstallmentPaid(installment, paid)
    }
    fun recordPayment(obligationId: Long, amount: Double, method: String, notes: String) =
        viewModelScope.launch { repository.recordPartialPayment(obligationId, amount, method, notes) }
    fun deleteObligation(ob: FinancialObligationEntity) = viewModelScope.launch {
        ReminderReconciler.cancelFinancial(scheduler, ob.id)
        repository.deleteObligation(ob)
    }

    // Study
    fun upsertStudySubject(s: StudySubjectEntity) = viewModelScope.launch { extRepository.upsertSubject(s) }
    fun deleteStudySubject(s: StudySubjectEntity, deleteLinked: Boolean) =
        viewModelScope.launch { extRepository.deleteSubject(s, deleteLinked) }
    fun upsertStudyItem(item: StudyItemEntity, subjectIds: List<Long>) = viewModelScope.launch {
        val id = extRepository.upsertStudyItemWithCalendar(item, subjectIds)
        ReminderReconciler.scheduleStudyItem(scheduler, item.copy(id = if (item.id == 0L) id else item.id), settings.value.timeZoneId)
    }
    fun deleteStudyItem(item: StudyItemEntity, deleteStats: Boolean) = viewModelScope.launch {
        ReminderReconciler.cancelStudyItem(scheduler, item.id)
        extRepository.deleteStudyItem(item, deleteStats)
    }

    // Travel
    fun upsertTrip(t: TripEntity) = viewModelScope.launch {
        val id = extRepository.upsertTripWithCalendar(t)
        val savedTrip = t.copy(id = if (t.id == 0L) id else t.id)
        val travelDao = app.container.database.travelDao()
        travelDao.observeAllReminders().first().filter { it.tripId == savedTrip.id }.forEach {
            ReminderReconciler.scheduleTripReminder(scheduler, it, savedTrip)
        }
        travelDao.observeAllPrepTasks().first().filter { it.tripId == savedTrip.id }.forEach {
            ReminderReconciler.scheduleTripPrepTaskReminder(scheduler, it, savedTrip)
        }
    }
    fun deleteTrip(t: TripEntity, deleteLinkedTasks: Boolean, softTrash: Boolean = true) = viewModelScope.launch {
        val travelDao = app.container.database.travelDao()
        travelDao.observeAllReminders().first().filter { it.tripId == t.id }.forEach {
            ReminderReconciler.cancelTripReminder(scheduler, it.id)
        }
        travelDao.observeAllPrepTasks().first().filter { it.tripId == t.id }.forEach {
            ReminderReconciler.cancelTripPrepTaskReminder(scheduler, it.id)
        }
        extRepository.deleteTrip(t, deleteLinkedTasks, softTrash)
    }
    fun restoreTrip(t: TripEntity, restoreLinkedTasks: Boolean) = viewModelScope.launch {
        extRepository.restoreTrip(t, restoreLinkedTasks)
        val restoredTrip = t.copy(trashDeletedAtMillis = null)
        val travelDao = app.container.database.travelDao()
        travelDao.observeAllReminders().first().filter { it.tripId == t.id }.forEach {
            ReminderReconciler.scheduleTripReminder(scheduler, it, restoredTrip)
        }
        travelDao.observeAllPrepTasks().first().filter { it.tripId == t.id }.forEach {
            ReminderReconciler.scheduleTripPrepTaskReminder(scheduler, it, restoredTrip)
        }
    }
    fun upsertTripStop(s: TripStopEntity) = viewModelScope.launch { extRepository.upsertTripStop(s) }
    fun deleteTripStop(s: TripStopEntity) = viewModelScope.launch { extRepository.deleteTripStop(s) }
    fun upsertTripBooking(b: TripBookingEntity) = viewModelScope.launch { extRepository.upsertTripBooking(b) }
    fun deleteTripBooking(b: TripBookingEntity) = viewModelScope.launch { extRepository.deleteTripBooking(b) }
    fun upsertTripTraveler(t: TripTravelerEntity) = viewModelScope.launch { extRepository.upsertTripTraveler(t) }
    fun deleteTripTraveler(t: TripTravelerEntity) = viewModelScope.launch { extRepository.deleteTripTraveler(t) }
    fun upsertTripAttachment(a: TripAttachmentEntity) = viewModelScope.launch { extRepository.upsertTripAttachment(a) }
    fun deleteTripAttachment(a: TripAttachmentEntity) = viewModelScope.launch {
        LocalMediaStorage.deleteLocalFile(a.localPath)
        extRepository.deleteTripAttachment(a)
    }
    fun upsertTripReminder(r: TripReminderEntity) = viewModelScope.launch {
        val id = extRepository.upsertTripReminder(r)
        val saved = r.copy(id = if (r.id == 0L) id else r.id)
        val trip = app.container.database.travelDao().observeTrips().first().firstOrNull { it.id == saved.tripId }
            ?: trips.value.firstOrNull { it.id == saved.tripId }
        if (trip != null) {
            ReminderReconciler.scheduleTripReminder(scheduler, saved, trip)
        } else {
            android.util.Log.w("MainViewModel", "Skipping trip reminder schedule: parent trip=${saved.tripId} not found")
        }
    }
    fun deleteTripReminder(r: TripReminderEntity) = viewModelScope.launch {
        ReminderReconciler.cancelTripReminder(scheduler, r.id)
        extRepository.deleteTripReminder(r)
    }
    fun upsertTripPrepTask(pt: TripPrepTaskEntity) = viewModelScope.launch {
        val id = extRepository.upsertTripPrepTask(pt)
        val saved = pt.copy(id = if (pt.id == 0L) id else pt.id)
        val trip = app.container.database.travelDao().observeTrips().first().firstOrNull { it.id == saved.tripId }
            ?: trips.value.firstOrNull { it.id == saved.tripId }
        if (trip != null) {
            ReminderReconciler.scheduleTripPrepTaskReminder(scheduler, saved, trip)
        } else {
            android.util.Log.w("MainViewModel", "Skipping trip prep reminder schedule: parent trip=${saved.tripId} not found")
        }
    }
    fun deleteTripPrepTask(pt: TripPrepTaskEntity) = viewModelScope.launch {
        ReminderReconciler.cancelTripPrepTaskReminder(scheduler, pt.id)
        extRepository.deleteTripPrepTask(pt)
    }

    // Notes
    fun upsertNote(note: NoteEntity) = viewModelScope.launch {
        upsertNoteReturningId(note)
    }
    suspend fun upsertNoteReturningId(note: NoteEntity): Long = withContext(Dispatchers.IO) {
        val id = repository.upsertNote(note)
        val finalId = if (note.id == 0L) id else note.id
        ReminderReconciler.scheduleNote(scheduler, note.copy(id = finalId))
        com.example.platform.MawaqeetNotesWidget.requestRefresh(getApplication())
        com.example.platform.MawaqeetAllNotesWidget.requestRefresh(getApplication())
        finalId
    }
    fun deleteNotePermanent(note: NoteEntity) = viewModelScope.launch {
        ReminderReconciler.cancelNote(scheduler, note.id)
        app.container.database.widgetNotePinDao().deletePinsForNote(note.id)
        repository.deleteNote(note)
        com.example.platform.MawaqeetNotesWidget.requestRefresh(getApplication())
        com.example.platform.MawaqeetAllNotesWidget.requestRefresh(getApplication())
    }
    fun trashNotes(ids: List<Long>) = viewModelScope.launch {
        ids.forEach { ReminderReconciler.cancelNote(scheduler, it) }
        extRepository.trashNotes(ids)
        com.example.platform.MawaqeetNotesWidget.requestRefresh(getApplication())
        com.example.platform.MawaqeetAllNotesWidget.requestRefresh(getApplication())
    }
    fun restoreNotes(ids: List<Long>) = viewModelScope.launch {
        extRepository.restoreNotes(ids)
        val restoredSet = ids.toSet()
        app.container.database.calendarDao().observeNotes().first()
            .filter { it.id in restoredSet }
            .forEach { ReminderReconciler.scheduleNote(scheduler, it) }
        com.example.platform.MawaqeetNotesWidget.requestRefresh(getApplication())
        com.example.platform.MawaqeetAllNotesWidget.requestRefresh(getApplication())
    }
    fun upsertNoteFolder(f: NoteFolderEntity) = viewModelScope.launch { extRepository.upsertNoteFolder(f) }
    fun deleteNoteFolder(f: NoteFolderEntity, trashNotes: Boolean) =
        viewModelScope.launch { extRepository.deleteNoteFolder(f, trashNotes) }
    fun toggleNoteFolder(noteId: Long, folderId: Long, add: Boolean) =
        viewModelScope.launch { extRepository.toggleNoteFolder(noteId, folderId, add) }
    fun upsertNoteLabel(l: NoteLabelEntity) = viewModelScope.launch { extRepository.upsertNoteLabel(l) }
    fun deleteNoteLabel(l: NoteLabelEntity) = viewModelScope.launch { extRepository.deleteNoteLabel(l) }
    fun toggleNoteLabel(noteId: Long, labelId: Long, add: Boolean) =
        viewModelScope.launch { extRepository.toggleNoteLabel(noteId, labelId, add) }
    fun upsertNoteAttachment(a: NoteAttachmentEntity) = viewModelScope.launch { extRepository.upsertNoteAttachment(a) }
    fun deleteNoteAttachment(a: NoteAttachmentEntity) = viewModelScope.launch { extRepository.deleteNoteAttachment(a) }

    // Tasks (enforce cycle prevention before persisting parent links)
    fun upsertTask(task: TaskEntity) = viewModelScope.launch {
        val existing = tasks.value.firstOrNull { it.id == task.id && task.id != 0L }
        val safeTask = if (MawaqeetExtendedRepository.wouldCreateTaskCycle(tasks.value, task.id, task.parentTaskId)) {
            task.copy(parentTaskId = existing?.parentTaskId)
        } else task
        val completionChanged = existing != null && existing.isCompleted != safeTask.isCompleted
        val id = repository.upsertTask(safeTask)
        val saved = safeTask.copy(id = if (safeTask.id == 0L) id else safeTask.id)
        if (completionChanged) {
            val affectedIds = extRepository.toggleTaskCompletionWithSnapshot(saved.id, saved.isCompleted)
            val allTasks = app.container.database.tasksExtendedDao().getAllActiveTasksOnce().associateBy { it.id }
            affectedIds.forEach { tid ->
                val t = allTasks[tid]
                if (t == null || t.isCompleted) ReminderReconciler.cancelTask(scheduler, tid)
                else ReminderReconciler.scheduleTask(scheduler, t, settings.value.timeZoneId)
            }
            extRepository.logTaskHistory(saved.id, saved.title, if (saved.isCompleted) "COMPLETED" else "REOPENED")
        } else {
            ReminderReconciler.scheduleTask(scheduler, saved, settings.value.timeZoneId)
            if (saved.isCompleted && existing == null) extRepository.logTaskHistory(saved.id, saved.title, "COMPLETED")
        }
        com.example.platform.MawaqeetTasksWidget.requestRefresh(getApplication())
    }
    fun toggleTaskCompletion(task: TaskEntity, markCompleted: Boolean = !task.isCompleted) = viewModelScope.launch {
        val affectedIds = extRepository.toggleTaskCompletionWithSnapshot(task.id, markCompleted)
        val allTasks = app.container.database.tasksExtendedDao().getAllActiveTasksOnce().associateBy { it.id }
        affectedIds.forEach { tid ->
            val t = allTasks[tid]
            if (t == null || t.isCompleted) ReminderReconciler.cancelTask(scheduler, tid)
            else ReminderReconciler.scheduleTask(scheduler, t, settings.value.timeZoneId)
        }
        extRepository.logTaskHistory(task.id, task.title, if (markCompleted) "COMPLETED" else "REOPENED")
        com.example.platform.MawaqeetTasksWidget.requestRefresh(getApplication())
    }
    fun upsertQuietHoursPeriod(period: QuietHoursPeriodEntity) = viewModelScope.launch {
        extRepository.upsertQuietHoursPeriod(period)
        ReminderReconciler.reconcileAll(app.applicationContext)
    }
    fun deleteQuietHoursPeriod(period: QuietHoursPeriodEntity) = viewModelScope.launch {
        extRepository.deleteQuietHoursPeriod(period)
        ReminderReconciler.reconcileAll(app.applicationContext)
    }
    fun deleteTaskPermanent(task: TaskEntity) = viewModelScope.launch {
        ReminderReconciler.cancelTask(scheduler, task.id)
        extRepository.clearTaskSnapshotsFor(task.id)
        repository.deleteTask(task)
        com.example.platform.MawaqeetTasksWidget.requestRefresh(getApplication())
    }
    fun deleteParentTask(task: TaskEntity, policy: String, softTrash: Boolean = true) =
        viewModelScope.launch {
            ReminderReconciler.cancelTask(scheduler, task.id)
            extRepository.deleteParentTask(task, policy, softTrash)
            com.example.platform.MawaqeetTasksWidget.requestRefresh(getApplication())
        }
    fun restoreTask(task: TaskEntity) = viewModelScope.launch {
        extRepository.restoreTask(task)
        val restored = app.container.database.calendarDao().observeTasks().first().firstOrNull { it.id == task.id }
            ?: task.copy(trashDeletedAtMillis = null)
        ReminderReconciler.scheduleTask(scheduler, restored, settings.value.timeZoneId)
        com.example.platform.MawaqeetTasksWidget.requestRefresh(getApplication())
    }
    fun upsertTaskFolder(f: TaskFolderEntity) = viewModelScope.launch { extRepository.upsertTaskFolder(f) }
    fun upsertTaskCategory(c: TaskCategoryEntity) = viewModelScope.launch { extRepository.upsertTaskCategory(c) }
    fun upsertTaskProject(p: TaskProjectEntity) = viewModelScope.launch { extRepository.upsertTaskProject(p) }

    // Sakinah
    fun upsertSakinahAppEntry(e: SakinahAppListEntity) = viewModelScope.launch { extRepository.upsertSakinahAppEntry(e) }
    fun deleteSakinahAppEntry(e: SakinahAppListEntity) = viewModelScope.launch { extRepository.deleteSakinahAppEntry(e) }
    fun upsertSakinahPreset(p: SakinahPresetEntity) = viewModelScope.launch { extRepository.upsertSakinahPreset(p) }
    fun deleteSakinahPreset(p: SakinahPresetEntity) = viewModelScope.launch { extRepository.deleteSakinahPreset(p) }
    fun upsertSakinahSchedule(s: SakinahScheduleEntity) = viewModelScope.launch {
        val savedId = extRepository.upsertSakinahSchedule(s)
        val effectiveId = if (s.id > 0L) s.id else savedId
        val tz = settings.value.timeZoneId
        val saved = s.copy(id = effectiveId)
        if (saved.isPaused || !settings.value.sakinahEnabled) {
            com.example.platform.SakinahScheduleAlarmManager.cancelOne(app.applicationContext, effectiveId)
        } else {
            com.example.platform.SakinahScheduleAlarmManager.scheduleOne(app.applicationContext, saved, tz)
        }
        SakinahScheduler.runImmediateSync(app.applicationContext)
    }
    fun deleteSakinahSchedule(s: SakinahScheduleEntity) = viewModelScope.launch {
        com.example.platform.SakinahScheduleAlarmManager.cancelOne(app.applicationContext, s.id)
        extRepository.deleteSakinahSchedule(s)
    }
    fun startSakinahSession(s: SakinahActiveSessionEntity) = viewModelScope.launch {
        SakinahSessionAuthority.startSession(app.applicationContext, s)
        SakinahScheduler.runImmediateSync(app.applicationContext)
    }
    fun stopSakinahSession(id: Long, reason: String) = viewModelScope.launch {
        SakinahSessionAuthority.stopSession(app.applicationContext, id, reason)
    }
    fun upsertBlockedWebsite(site: SakinahBlockedWebsiteEntity) = viewModelScope.launch {
        extRepository.upsertBlockedWebsite(site)
        SakinahSessionAuthority.reconcile(app.applicationContext, "WEBSITE_RULE_UPDATED")
    }
    fun deleteBlockedWebsite(site: SakinahBlockedWebsiteEntity) = viewModelScope.launch {
        extRepository.deleteBlockedWebsite(site)
        SakinahSessionAuthority.reconcile(app.applicationContext, "WEBSITE_RULE_DELETED")
    }
    fun toggleBlockedWebsite(id: Long, enabled: Boolean) = viewModelScope.launch {
        extRepository.setBlockedWebsiteEnabled(id, enabled)
        SakinahSessionAuthority.reconcile(app.applicationContext, "WEBSITE_RULE_TOGGLED")
    }
    fun upsertDailyLimit(l: SakinahDailyLimitEntity) = viewModelScope.launch {
        extRepository.upsertDailyLimit(l)
        SakinahScheduler.runImmediateSync(app.applicationContext)
    }
    fun deleteDailyLimit(l: SakinahDailyLimitEntity) = viewModelScope.launch { extRepository.deleteDailyLimit(l) }

    // System Meta & Reset
    fun upsertNotificationGroup(g: NotificationGroupEntity) = viewModelScope.launch {
        extRepository.upsertNotificationGroup(g)
        if (g.inheritGlobal || g.enabledOverride) {
            ReminderReconciler.reconcileAll(app.applicationContext)
        }
    }
    fun recordBackupMetadata(m: BackupMetadataEntity) = viewModelScope.launch { extRepository.recordBackupMetadata(m) }
    fun resetSettingsOnly() = viewModelScope.launch { extRepository.resetSettingsOnlyKeepingData() }
    fun fullResetPreservingBackups() = viewModelScope.launch {
        extRepository.fullResetPreservingGeoNamesAndExternalBackups()
        repository.invalidateInitialization()
        repository.ensureInitialized()
        extRepository.ensureDefaults()
    }
}
