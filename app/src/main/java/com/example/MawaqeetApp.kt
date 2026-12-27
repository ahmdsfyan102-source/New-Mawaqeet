package com.example

import android.app.Application
import android.util.Log
import com.example.data.local.MawaqeetDatabase
import com.example.data.local.MawaqeetExtendedRepository
import com.example.data.local.MawaqeetRepository
import com.example.data.local.GeoNamesStore
import com.example.domain.location.OfflineTimeZoneResolver
import com.example.platform.ReminderScheduler
import com.example.platform.LocationTrackingManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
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
            // Initialize user-owned Room data first. The separate GeoNames reference catalogue is
            // prepared read-only afterward and never writes into the user's database.
            container.repository.ensureInitialized()
            container.extendedRepository.ensureDefaults()
            val settings = container.repository.getSettingsOnce()
            container.extendedRepository.runDailyMaintenance(settings.timeZoneId)
            container.reminderScheduler.ensureNotificationChannels()
            LocationTrackingManager.reconcile(applicationContext, settings)
            runCatching { com.example.platform.ReminderReconciler.reconcileAll(applicationContext) }
            runCatching { com.example.platform.SakinahGeofenceManager.reconcileGeofences(applicationContext) }
            runCatching { com.example.platform.SakinahScheduler.ensurePeriodicSync(applicationContext) }
                .onFailure { Log.w("Mawaqeet", "Sakinah periodic sync skipped: WorkManager unavailable.", it) }
            runCatching { com.example.platform.SakinahScheduler.runImmediateSync(applicationContext) }
                .onFailure { Log.w("Mawaqeet", "Sakinah immediate sync skipped: WorkManager unavailable.", it) }
            runCatching { com.example.platform.AutoBackupWorker.reconcile(applicationContext, settings.autoBackupEnabled, settings.autoBackupFreq) }
                .onFailure { Log.w("Mawaqeet", "AutoBackup reconcile skipped: WorkManager unavailable.", it) }

            runCatching { container.extendedRepository.ensureGeoNamesReady() }
                .onFailure { Log.e("Mawaqeet", "Offline GeoNames reference database could not be prepared; searches can retry it.", it) }
        }

        // The polygon timezone index is independent of Room and can initialize in parallel.
        appScope.launch {
            runCatching { OfflineTimeZoneResolver.prepare() }
                .onFailure { Log.e("Mawaqeet", "Offline timezone index initialization failed; it can retry on demand.", it) }
        }
    }
}
