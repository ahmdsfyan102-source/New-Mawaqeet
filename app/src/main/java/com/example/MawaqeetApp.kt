package com.example

import android.app.Application
import android.util.Log
import com.example.data.local.MawaqeetDatabase
import com.example.data.local.MawaqeetExtendedRepository
import com.example.data.local.MawaqeetRepository
import com.example.data.local.GeoNamesStore
import com.example.domain.location.OfflineTimeZoneResolver
import com.example.platform.LocationTrackingManager
import com.example.platform.PrayerCountdownNotifier
import com.example.platform.ReminderScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class AppContainer(val application: Application) {
    val database: MawaqeetDatabase by lazy { MawaqeetDatabase.getInstance(application) }
    val repository: MawaqeetRepository by lazy { MawaqeetRepository(database) }
    val geoNamesStore: GeoNamesStore by lazy { GeoNamesStore(application) }
    val extendedRepository: MawaqeetExtendedRepository by lazy { MawaqeetExtendedRepository(database, geoNamesStore) }
    val reminderScheduler: ReminderScheduler by lazy { ReminderScheduler(application) }
}

class MawaqeetApp : Application() {
    lateinit var container: AppContainer
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        appScope.launch {
            // Fast critical path: Room init + notification channels + persistent prayer countdown
            container.repository.ensureInitialized()
            container.extendedRepository.ensureDefaults()
            val settings = container.repository.getSettingsOnce()
            val configs = container.repository.getAllPrayerConfigsOnce()
            container.reminderScheduler.ensureNotificationChannels()
            PrayerCountdownNotifier.ensureChannel(applicationContext)
            runCatching { PrayerCountdownNotifier.update(applicationContext, settings, configs) }

            // Defer heavy non-critical startup tasks so first frame renders immediately
            delay(1_200L)
            container.extendedRepository.runDailyMaintenance(settings.timeZoneId)
            LocationTrackingManager.reconcile(applicationContext, settings)
            runCatching { com.example.platform.ReminderReconciler.reconcileAll(applicationContext) }
            runCatching { com.example.platform.SakinahGeofenceManager.reconcileGeofences(applicationContext) }
            runCatching { com.example.platform.SakinahScheduler.ensurePeriodicSync(applicationContext) }
                .onFailure { Log.w("Mawaqeet", "Sakinah periodic sync skipped: WorkManager unavailable.", it) }
            runCatching { com.example.platform.SakinahScheduler.runImmediateSync(applicationContext) }
                .onFailure { Log.w("Mawaqeet", "Sakinah immediate sync skipped: WorkManager unavailable.", it) }
            runCatching { com.example.platform.AutoBackupWorker.reconcile(applicationContext, settings.autoBackupEnabled, settings.autoBackupFreq) }
                .onFailure { Log.w("Mawaqeet", "AutoBackup reconcile skipped: WorkManager unavailable.", it) }
        }

        // Heavy reference catalogues start slightly after first-frame UI work settles
        appScope.launch {
            delay(2_000L)
            runCatching { OfflineTimeZoneResolver.prepare() }
                .onFailure { Log.e("Mawaqeet", "Offline timezone index initialization failed; it can retry on demand.", it) }
            runCatching { container.extendedRepository.ensureGeoNamesReady() }
                .onFailure { Log.e("Mawaqeet", "Offline GeoNames reference database could not be prepared; searches can retry it.", it) }
        }
    }
}
