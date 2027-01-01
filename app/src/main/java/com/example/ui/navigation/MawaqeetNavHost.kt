package com.example.ui.navigation

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.example.MawaqeetApp
import com.example.data.local.AppSettingsEntity
import com.example.ui.MainViewModel
import com.example.ui.screens.adhkar.AdhkarHubScreen
import com.example.ui.screens.adhkar.AdhkarListScreen
import com.example.ui.screens.adhkar.MosqueAdhkarHubScreen
import com.example.ui.screens.adhkar.WadhkuruAllahScreen
import com.example.ui.screens.appointments.*
import com.example.ui.screens.calendar.CalendarScreen
import com.example.ui.screens.home.HomeScreen
import com.example.ui.screens.notes.NotesScreen
import com.example.ui.screens.prayer.*
import com.example.ui.screens.sakinah.SakinahScreen
import com.example.ui.screens.settings.SettingsDestination
import com.example.ui.screens.settings.SettingsScreen
import com.example.ui.screens.settings.TrashHubScreen
import com.example.ui.screens.study.StudyScreen
import com.example.ui.screens.tasbeeh.TasbeehScreen
import com.example.ui.screens.tasks.TasksScreen

/**
 * Screen-owned state collection. Each NavBackStackEntry supplies its own LifecycleOwner:
 * its flows collect only while STARTED (including exit/enter transitions) and stop when
 * the destination leaves composition or the Activity goes to the background.
 * No screen-specific State is read by the root/theme or by the navigation chrome.
 */
@Composable
internal fun MawaqeetNavHost(
    navController: NavHostController,
    vm: MainViewModel,
    settingsState: State<AppSettingsEntity>,
    innerPadding: PaddingValues,
    onEditorOpenChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    // Navigation remembers its graph builder. Read these values through stable state
    // holders so retained destination lambdas never capture stale padding/callbacks.
    val currentInnerPadding by rememberUpdatedState(innerPadding)
    val currentOnEditorOpenChanged by rememberUpdatedState(onEditorOpenChanged)
    NavHost(
        navController = navController,
        startDestination = HOME_ROUTE,
        modifier = modifier
    ) {
        composable("home") {
            val settings by settingsState
            val nowMillis by vm.nowMillis.collectAsStateWithLifecycle()
            val prayerConfigs by vm.prayerConfigs.collectAsStateWithLifecycle()
            val carouselItems by vm.upcomingCarouselItems.collectAsStateWithLifecycle()
            HomeScreen(
                settings = settings,
                prayerConfigs = prayerConfigs,
                carouselItems = carouselItems,
                nowMillis = nowMillis,
                onOpenObligatoryPrayers = { navController.navigate("obligatory_prayers") { launchSingleTop = true } },
                onNavigateSection = { dest -> navController.navigate(dest) { launchSingleTop = true } },
                onIncrementSalawat = vm::incrementSalawat,
                onResetSalawat = vm::resetSalawat,
                onAdvanceDhikrCard = vm::advanceDhikrCard,
                onResetDhikrCard = vm::resetDhikrCard,
                bottomBarHeight = currentInnerPadding
            )
        }
        composable("prayer_hub") {
            PrayerHubScreen(onOpenDestination = { navController.navigate(it) })
        }
        composable("obligatory_prayers") {
            val settings by settingsState
            val nowMillis by vm.nowMillis.collectAsStateWithLifecycle()
            val prayerConfigs by vm.prayerConfigs.collectAsStateWithLifecycle()
            val prayerNotifications by vm.prayerNotifications.collectAsStateWithLifecycle()
            val customSounds by vm.customSounds.collectAsStateWithLifecycle()
            ObligatoryPrayersScreen(
                settings = settings,
                prayerConfigs = prayerConfigs,
                nowMillis = nowMillis,
                prayerNotifications = prayerNotifications,
                customSounds = customSounds,
                onSaveConfig = vm::savePrayerConfig,
                onTogglePrayerSnooze = { enabled -> vm.updateSettings { it.copy(prayerSnoozeEnabled = enabled) } },
                onUpsertPrayerNotification = vm::upsertPrayerNotification,
                onDeletePrayerNotification = vm::deletePrayerNotification,
                onAddCustomSound = vm::upsertCustomSound,
                onRemoveCustomSound = vm::deleteCustomSound,
                onRenameCustomSound = vm::renameCustomSound,
                onCheckSoundUsages = vm::findSoundUsages
            )
        }
        composable("sunnah_rawatib") {
            val sunnahProgress by vm.sunnahProgress.collectAsStateWithLifecycle()
            SunnahRawatibScreen(progress = sunnahProgress, onTapCell = vm::tapSunnahCell)
        }
        composable("eclipse_prayer") { PrayerArticleScreen("صلاة الخسوف والكسوف") }
        composable("istikhara_prayer") { PrayerArticleScreen("صلاة الاستخارة") }
        composable("duha_prayer") { PrayerArticleScreen("صلاة الضحى") }

        composable("adhkar_hub") {
            val allDhikrs by vm.allDhikrs.collectAsStateWithLifecycle()
            val settings by settingsState
            AdhkarHubScreen(
                allDhikrs = allDhikrs,
                settings = settings,
                onUpdateSettings = vm::updateSettings,
                onOpenCategory = { key, title -> navController.navigate("adhkar_list/$key/$title") },
                onOpenMosqueHub = { navController.navigate("mosque_adhkar_hub") },
                onOpenWadhkuru = { navController.navigate("wadhkuru_allah") }
            )
        }
        composable("mosque_adhkar_hub") {
            val allDhikrs by vm.allDhikrs.collectAsStateWithLifecycle()
            MosqueAdhkarHubScreen(
                allDhikrs = allDhikrs,
                onOpenSubSection = { key, title -> navController.navigate("adhkar_list/$key/$title") }
            )
        }
        composable(
            route = "adhkar_list/{key}/{title}",
            arguments = listOf(
                navArgument("key") { type = NavType.StringType },
                navArgument("title") { type = NavType.StringType }
            )
        ) { entry ->
            val allDhikrs by vm.allDhikrs.collectAsStateWithLifecycle()
            val k = entry.arguments?.getString("key") ?: "MORNING"
            val t = entry.arguments?.getString("title") ?: "الأذكار"
            AdhkarListScreen(
                categoryKey = k,
                categoryTitle = t,
                allDhikrs = allDhikrs,
                onAdvance = vm::advanceDhikr,
                onAddUserDhikr = vm::addUserDhikr,
                onEditDhikr = vm::editDhikrItem,
                onDeleteDhikr = vm::deleteDhikr,
                onMoveDhikr = vm::moveDhikr,
                onResetCategory = vm::resetDhikrCategory
            )
        }
        composable("wadhkuru_allah") {
            val settings by settingsState
            val allDhikrs by vm.allDhikrs.collectAsStateWithLifecycle()
            val customSounds by vm.customSounds.collectAsStateWithLifecycle()
            WadhkuruAllahScreen(
                settings = settings,
                allDhikrs = allDhikrs,
                customSounds = customSounds,
                onUpdateSettings = vm::updateSettings,
                onToggleOverlayService = vm::toggleFloatingDhikrService,
                onUpsertDhikr = vm::upsertDhikr,
                onUpdateDhikr = vm::updateDhikr,
                onAddCustomSound = vm::upsertCustomSound,
                onRemoveCustomSound = vm::deleteCustomSound
            )
        }
        composable("tasbeeh") {
            val settings by settingsState
            val tasbeehList by vm.tasbeehList.collectAsStateWithLifecycle()
            TasbeehScreen(
                settings = settings,
                tasbeehList = tasbeehList,
                onUpdateSettings = vm::updateSettings,
                onUpsert = vm::upsertTasbeeh,
                onDelete = vm::deleteTasbeeh,
                onCountDelta = vm::incrementTasbeeh,
                onResetRound = vm::resetTasbeehRound,
                onResetAll = vm::resetTasbeehAll,
                onApplyGroup = vm::applyTasbeehGroup
            )
        }
        composable(
            route = "calendar?dateMillis={dateMillis}",
            arguments = listOf(
                navArgument("dateMillis") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                }
            )
        ) { entry ->
            val initialSelectedDateMillis = entry.arguments?.getString("dateMillis")?.toLongOrNull()
            val settings by settingsState
            val categories by vm.timeBlockCategories.collectAsStateWithLifecycle()
            val eventsForExpansion by vm.calendarEventsForExpansion.collectAsStateWithLifecycle()
            val tasks by vm.tasks.collectAsStateWithLifecycle()
            val customSounds by vm.customSounds.collectAsStateWithLifecycle()
            CalendarScreen(
                settings = settings,
                events = eventsForExpansion,
                categories = categories,
                tasks = tasks,
                customSounds = customSounds,
                initialSelectedDateMillis = initialSelectedDateMillis,
                onUpdateSettings = vm::updateSettings,
                onUpsertEvent = vm::upsertEvent,
                onDeleteEvent = vm::deleteEvent,
                onRecurringEdit = vm::applyRecurringEdit,
                onRecurringDelete = vm::applyRecurringDelete,
                onUpsertCategory = vm::upsertCategory,
                onDeleteCategory = vm::deleteCategory,
                onChangeBlockColorSingle = vm::changeBlockColorSingle,
                onChangeCategoryAndAllBlocksColor = vm::changeCategoryAndAllBlocksColor,
                onToggleTask = { t -> vm.toggleTaskCompletion(t) },
                onAddCustomSound = vm::upsertCustomSound,
                onRemoveCustomSound = vm::deleteCustomSound
            )
        }
        composable("tasks") {
            val settings by settingsState
            val tasks by vm.tasks.collectAsStateWithLifecycle()
            val taskFolders by vm.taskFolders.collectAsStateWithLifecycle()
            val taskCategories by vm.taskCategories.collectAsStateWithLifecycle()
            val taskProjects by vm.taskProjects.collectAsStateWithLifecycle()
            val taskHistory by vm.taskHistory.collectAsStateWithLifecycle()
            val customSounds by vm.customSounds.collectAsStateWithLifecycle()
            TasksScreen(
                settings = settings,
                tasks = tasks,
                folders = taskFolders,
                categories = taskCategories,
                projects = taskProjects,
                history = taskHistory,
                customSounds = customSounds,
                onUpdateSettings = vm::updateSettings,
                onUpsertTask = vm::upsertTask,
                onToggleTaskCompletion = { t -> vm.toggleTaskCompletion(t) },
                onDeleteParentTask = vm::deleteParentTask,
                onRestoreTask = vm::restoreTask,
                onDeleteTaskPermanent = vm::deleteTaskPermanent,
                onUpsertFolder = vm::upsertTaskFolder,
                onUpsertProject = vm::upsertTaskProject,
                onAddCustomSound = vm::upsertCustomSound,
                onRemoveCustomSound = vm::deleteCustomSound,
                onRenameCustomSound = vm::renameCustomSound,
                onCheckSoundUsages = vm::findSoundUsages
            )
        }
        composable(
            route = "notes?noteId={noteId}",
            arguments = listOf(
                navArgument("noteId") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                }
            )
        ) { entry ->
            val initialNoteId = entry.arguments?.getString("noteId")?.toLongOrNull()
            val settings by settingsState
            val notes by vm.notes.collectAsStateWithLifecycle()
            val noteFolders by vm.noteFolders.collectAsStateWithLifecycle()
            val noteFolderRefs by vm.noteFolderRefs.collectAsStateWithLifecycle()
            val noteLabels by vm.noteLabels.collectAsStateWithLifecycle()
            val noteLabelRefs by vm.noteLabelRefs.collectAsStateWithLifecycle()
            val noteAttachments by vm.noteAttachments.collectAsStateWithLifecycle()
            val customSounds by vm.customSounds.collectAsStateWithLifecycle()
            NotesScreen(
                settings = settings,
                notes = notes,
                folders = noteFolders,
                folderRefs = noteFolderRefs,
                labels = noteLabels,
                labelRefs = noteLabelRefs,
                attachments = noteAttachments,
                customSounds = customSounds,
                initialNoteId = initialNoteId,
                onUpdateSettings = vm::updateSettings,
                onUpsertNote = vm::upsertNote,
                onUpsertNoteReturningId = vm::upsertNoteReturningId,
                onEditorOpenChanged = { currentOnEditorOpenChanged(it) },
                onDeleteNotePermanent = vm::deleteNotePermanent,
                onTrashNotes = vm::trashNotes,
                onRestoreNotes = vm::restoreNotes,
                onUpsertFolder = vm::upsertNoteFolder,
                onDeleteFolder = vm::deleteNoteFolder,
                onToggleNoteFolder = vm::toggleNoteFolder,
                onUpsertLabel = vm::upsertNoteLabel,
                onDeleteLabel = vm::deleteNoteLabel,
                onToggleNoteLabel = vm::toggleNoteLabel,
                onUpsertAttachment = vm::upsertNoteAttachment,
                onDeleteAttachment = vm::deleteNoteAttachment,
                onAddCustomSound = vm::upsertCustomSound,
                onRemoveCustomSound = vm::deleteCustomSound,
                onRenameCustomSound = vm::renameCustomSound,
                onCheckSoundUsages = vm::findSoundUsages
            )
        }
        composable("sakinah") {
            val settings by settingsState
            val nowMillis by vm.nowMillis.collectAsStateWithLifecycle()
            val sakinahAppLists by vm.sakinahAppLists.collectAsStateWithLifecycle()
            val sakinahPresets by vm.sakinahPresets.collectAsStateWithLifecycle()
            val sakinahSchedules by vm.sakinahSchedules.collectAsStateWithLifecycle()
            val sakinahSessions by vm.sakinahSessions.collectAsStateWithLifecycle()
            val sakinahDailyLimits by vm.sakinahDailyLimits.collectAsStateWithLifecycle()
            val sakinahBlockedWebsites by vm.sakinahBlockedWebsites.collectAsStateWithLifecycle()
            val sakinahAuthorityState by vm.sakinahAuthorityState.collectAsStateWithLifecycle()
            SakinahScreen(
                settings = settings,
                appLists = sakinahAppLists,
                presets = sakinahPresets,
                schedules = sakinahSchedules,
                sessions = sakinahSessions,
                blockedWebsites = sakinahBlockedWebsites,
                authorityState = sakinahAuthorityState,
                dailyLimits = sakinahDailyLimits,
                nowMillis = nowMillis,
                onUpdateSettings = vm::updateSettings,
                onUpsertAppEntry = vm::upsertSakinahAppEntry,
                onDeleteAppEntry = vm::deleteSakinahAppEntry,
                onUpsertPreset = vm::upsertSakinahPreset,
                onDeletePreset = vm::deleteSakinahPreset,
                onUpsertSchedule = vm::upsertSakinahSchedule,
                onDeleteSchedule = vm::deleteSakinahSchedule,
                onStartSession = vm::startSakinahSession,
                onStopSession = vm::stopSakinahSession,
                onUpsertBlockedWebsite = vm::upsertBlockedWebsite,
                onDeleteBlockedWebsite = vm::deleteBlockedWebsite,
                onToggleBlockedWebsite = vm::toggleBlockedWebsite,
                onUpsertDailyLimit = vm::upsertDailyLimit,
                onDeleteDailyLimit = vm::deleteDailyLimit
            )
        }
        composable(
            route = SettingsDestination.ROUTE_PATTERN,
            arguments = listOf(
                navArgument(SettingsDestination.ARG_DEST) {
                    type = NavType.StringType
                    defaultValue = SettingsDestination.HOME.routeKey
                }
            )
        ) { entry ->
            val destKey = entry.arguments?.getString(SettingsDestination.ARG_DEST)
            val initialDest = remember(destKey) { SettingsDestination.fromRouteKey(destKey) }
            val settings by settingsState
            val tasks by vm.tasks.collectAsStateWithLifecycle()
            val notes by vm.notes.collectAsStateWithLifecycle()
            val trashedTrips by vm.trashedTrips.collectAsStateWithLifecycle()
            val notificationGroups by vm.notificationGroups.collectAsStateWithLifecycle()
            val backupHistory by vm.backupHistory.collectAsStateWithLifecycle()
            val customSounds by vm.customSounds.collectAsStateWithLifecycle()
            val quietHoursPeriods by vm.quietHoursPeriods.collectAsStateWithLifecycle()
            val sakinahAppLists by vm.sakinahAppLists.collectAsStateWithLifecycle()
            val sakinahSessions by vm.sakinahSessions.collectAsStateWithLifecycle()
            val sakinahBlockedWebsites by vm.sakinahBlockedWebsites.collectAsStateWithLifecycle()
            val context = LocalContext.current
            val db = remember(context) { (context.applicationContext as MawaqeetApp).container.database }
            SettingsScreen(
                settings = settings,
                notificationGroups = notificationGroups,
                notes = notes,
                tasks = tasks,
                trashedTrips = trashedTrips,
                backupHistory = backupHistory,
                db = db,
                onSelectFontImmediate = vm::selectFontImmediate,
                onUpdateSettings = vm::updateSettings,
                onSearchCities = { q -> vm.searchGeoPlaces(q) },
                onResolveTimeZone = { lat, lon, fallback -> vm.resolveTimeZoneId(lat, lon, fallback) },
                onUpsertNotificationGroup = vm::upsertNotificationGroup,
                onRecordBackupMetadata = vm::recordBackupMetadata,
                onRestoreNotes = vm::restoreNotes,
                onDeleteNotePermanent = vm::deleteNotePermanent,
                onRestoreTask = vm::restoreTask,
                onDeleteTaskPermanent = vm::deleteTaskPermanent,
                onRestoreTrip = vm::restoreTrip,
                onDeleteTripPermanent = vm::deleteTrip,
                onResetSettingsOnly = vm::resetSettingsOnly,
                onFullResetPreservingBackups = vm::fullResetPreservingBackups,
                customSounds = customSounds,
                onAddCustomSound = vm::upsertCustomSound,
                onRemoveCustomSound = vm::deleteCustomSound,
                quietHoursPeriods = quietHoursPeriods,
                onUpsertQuietHoursPeriod = vm::upsertQuietHoursPeriod,
                onDeleteQuietHoursPeriod = vm::deleteQuietHoursPeriod,
                sakinahAppLists = sakinahAppLists,
                sakinahSessions = sakinahSessions,
                sakinahBlockedWebsites = sakinahBlockedWebsites,
                onUpsertSakinahAppEntry = vm::upsertSakinahAppEntry,
                onDeleteSakinahAppEntry = vm::deleteSakinahAppEntry,
                onOpenSakinahModule = { navController.navigatePrimaryTab("sakinah") },
                initialDestination = initialDest,
                onExitSettings = { navController.popBackStack() }
            )
        }
        composable("trash_hub") {
            val tasks by vm.tasks.collectAsStateWithLifecycle()
            val notes by vm.notes.collectAsStateWithLifecycle()
            val trashedTrips by vm.trashedTrips.collectAsStateWithLifecycle()
            TrashHubScreen(
                notes = notes,
                tasks = tasks,
                trashedTrips = trashedTrips,
                onRestoreNotes = vm::restoreNotes,
                onDeleteNotePermanent = vm::deleteNotePermanent,
                onRestoreTask = vm::restoreTask,
                onDeleteTaskPermanent = vm::deleteTaskPermanent,
                onRestoreTrip = vm::restoreTrip,
                onDeleteTripPermanent = vm::deleteTrip,
                onBack = { navController.popBackStack() }
            )
        }
        composable("appointments_hub") {
            AppointmentsHubScreen(onOpenSubsection = { navController.navigate(it) })
        }
        composable("normal_appointments") {
            val settings by settingsState
            val nowMillis by vm.nowMillis.collectAsStateWithLifecycle()
            val events by vm.calendarEvents.collectAsStateWithLifecycle()
            val customSounds by vm.customSounds.collectAsStateWithLifecycle()
            NormalAppointmentsScreen(
                settings = settings,
                events = events,
                nowMillis = nowMillis,
                customSounds = customSounds,
                onUpdateSettings = vm::updateSettings,
                onUpsert = vm::upsertEvent,
                onDelete = vm::deleteEvent,
                onDeleteFuture = vm::deleteFutureOccurrences,
                onUpdateSeries = vm::updateWholeSeries,
                onRecurringEdit = vm::applyRecurringEdit,
                onRecurringDelete = vm::applyRecurringDelete,
                onAddCustomSound = vm::upsertCustomSound,
                onRemoveCustomSound = vm::deleteCustomSound,
                onRenameCustomSound = vm::renameCustomSound,
                onCheckSoundUsages = vm::findSoundUsages
            )
        }
        composable("occasions") {
            val settings by settingsState
            val occasions by vm.occasions.collectAsStateWithLifecycle()
            val occasionAttachments by vm.occasionAttachments.collectAsStateWithLifecycle()
            val customSounds by vm.customSounds.collectAsStateWithLifecycle()
            OccasionsScreen(
                settings = settings,
                occasions = occasions,
                attachments = occasionAttachments,
                customSounds = customSounds,
                onUpdateSettings = vm::updateSettings,
                onUpsert = vm::upsertOccasion,
                onDelete = vm::deleteOccasion,
                onUpsertAttachment = vm::upsertOccasionAttachment,
                onDeleteAttachment = vm::deleteOccasionAttachment,
                onAddCustomSound = vm::upsertCustomSound,
                onRemoveCustomSound = vm::deleteCustomSound
            )
        }
        composable("medication") {
            val settings by settingsState
            val medPeople by vm.medicationPeople.collectAsStateWithLifecycle()
            val medications by vm.medications.collectAsStateWithLifecycle()
            val medicationReminders by vm.medicationReminders.collectAsStateWithLifecycle()
            val doseLogs by vm.doseLogs.collectAsStateWithLifecycle()
            val customSounds by vm.customSounds.collectAsStateWithLifecycle()
            MedicationScreen(
                medications = medications,
                people = medPeople,
                doseLogs = doseLogs,
                medicationReminders = medicationReminders,
                customSounds = customSounds,
                primaryCalendarSystem = settings.primaryCalendarSystem,
                hijriOffsetDays = settings.hijriOffset,
                weekStartDay = settings.weekStartDay,
                use24Hour = settings.use24Hour,
                fontKey = settings.fontKey,
                onUpsertPerson = vm::upsertPerson,
                onUpsertMed = vm::upsertMedication,
                onDeleteMed = vm::deleteMedication,
                onUpsertMedicationReminder = vm::upsertMedicationReminder,
                onDeleteMedicationReminder = vm::deleteMedicationReminder,
                onRecordDose = vm::recordDoseAction,
                onAddCustomSound = vm::upsertCustomSound,
                onRemoveCustomSound = vm::deleteCustomSound,
                onRenameCustomSound = vm::renameCustomSound,
                onCheckSoundUsages = vm::findSoundUsages
            )
        }
        composable("financial") {
            val settings by settingsState
            val nowMillis by vm.nowMillis.collectAsStateWithLifecycle()
            val obligations by vm.obligations.collectAsStateWithLifecycle()
            val allInstallments by vm.allInstallments.collectAsStateWithLifecycle()
            val distinctParties by vm.distinctParties.collectAsStateWithLifecycle()
            val customSounds by vm.customSounds.collectAsStateWithLifecycle()
            FinancialScreen(
                settings = settings,
                obligations = obligations,
                allInstallments = allInstallments,
                distinctParties = distinctParties,
                nowMillis = nowMillis,
                customSounds = customSounds,
                onUpdateSettings = vm::updateSettings,
                onSaveObligation = vm::saveObligation,
                onRecordPayment = vm::recordPayment,
                onDeleteObligation = vm::deleteObligation,
                onUpsertInstallment = vm::upsertInstallment,
                onDeleteInstallment = vm::deleteInstallment,
                onMarkInstallmentPaid = vm::markInstallmentPaid,
                onAddCustomSound = vm::upsertCustomSound,
                onRemoveCustomSound = vm::deleteCustomSound,
                onRenameCustomSound = vm::renameCustomSound,
                onCheckSoundUsages = vm::findSoundUsages
            )
        }
        composable("study") {
            val settings by settingsState
            val nowMillis by vm.nowMillis.collectAsStateWithLifecycle()
            val events by vm.calendarEvents.collectAsStateWithLifecycle()
            val studySubjects by vm.studySubjects.collectAsStateWithLifecycle()
            val studyItems by vm.studyItems.collectAsStateWithLifecycle()
            val studyCrossRefs by vm.studyCrossRefs.collectAsStateWithLifecycle()
            val studyStatHistory by vm.studyStatHistory.collectAsStateWithLifecycle()
            val sakinahPresets by vm.sakinahPresets.collectAsStateWithLifecycle()
            val customSounds by vm.customSounds.collectAsStateWithLifecycle()
            StudyScreen(
                settings = settings,
                subjects = studySubjects,
                studyItems = studyItems,
                crossRefs = studyCrossRefs,
                statHistory = studyStatHistory,
                calendarEvents = events,
                sakinahPresets = sakinahPresets,
                nowMillis = nowMillis,
                customSounds = customSounds,
                onUpsertSubject = vm::upsertStudySubject,
                onDeleteSubject = vm::deleteStudySubject,
                onUpsertItem = vm::upsertStudyItem,
                onDeleteItem = vm::deleteStudyItem,
                onNavigateToCalendar = { navController.navigate("calendar") },
                onAddCustomSound = vm::upsertCustomSound,
                onRemoveCustomSound = vm::deleteCustomSound
            )
        }
        composable("travel") {
            val settings by settingsState
            val nowMillis by vm.nowMillis.collectAsStateWithLifecycle()
            val tasks by vm.tasks.collectAsStateWithLifecycle()
            val trips by vm.trips.collectAsStateWithLifecycle()
            val trashedTrips by vm.trashedTrips.collectAsStateWithLifecycle()
            val tripStops by vm.tripStops.collectAsStateWithLifecycle()
            val tripBookings by vm.tripBookings.collectAsStateWithLifecycle()
            val tripTravelers by vm.tripTravelers.collectAsStateWithLifecycle()
            val tripAttachments by vm.tripAttachments.collectAsStateWithLifecycle()
            val tripReminders by vm.tripReminders.collectAsStateWithLifecycle()
            val tripPrepTasks by vm.tripPrepTasks.collectAsStateWithLifecycle()
            val customSounds by vm.customSounds.collectAsStateWithLifecycle()
            TravelScreen(
                settings = settings,
                trips = trips,
                trashedTrips = trashedTrips,
                stops = tripStops,
                bookings = tripBookings,
                travelers = tripTravelers,
                attachments = tripAttachments,
                reminders = tripReminders,
                tripPrepTasks = tripPrepTasks,
                tasks = tasks,
                nowMillis = nowMillis,
                customSounds = customSounds,
                onUpdateSettings = vm::updateSettings,
                onUpsertTrip = vm::upsertTrip,
                onDeleteTrip = vm::deleteTrip,
                onRestoreTrip = vm::restoreTrip,
                onUpsertStop = vm::upsertTripStop,
                onDeleteStop = vm::deleteTripStop,
                onUpsertBooking = vm::upsertTripBooking,
                onDeleteBooking = vm::deleteTripBooking,
                onUpsertTraveler = vm::upsertTripTraveler,
                onDeleteTraveler = vm::deleteTripTraveler,
                onUpsertAttachment = vm::upsertTripAttachment,
                onDeleteAttachment = vm::deleteTripAttachment,
                onUpsertReminder = vm::upsertTripReminder,
                onDeleteReminder = vm::deleteTripReminder,
                onUpsertPrepTask = vm::upsertTripPrepTask,
                onDeletePrepTask = vm::deleteTripPrepTask,
                onUpsertTask = vm::upsertTask,
                onAddCustomSound = vm::upsertCustomSound,
                onRemoveCustomSound = vm::deleteCustomSound,
                onRenameCustomSound = vm::renameCustomSound,
                onCheckSoundUsages = vm::findSoundUsages
            )
        }
    }
}
