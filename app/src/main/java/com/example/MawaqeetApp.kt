package com.example

import android.app.Application
import android.util.Log
import com.example.data.local.GeoNamesImporter
import com.example.data.local.MawaqeetDatabase
import com.example.data.local.MawaqeetExtendedRepository
import com.example.data.local.MawaqeetRepository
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
    val extendedRepository: MawaqeetExtendedRepository by lazy { MawaqeetExtendedRepository(database) }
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
            // Complete Room schema opening, core defaults, and initial maintenance BEFORE starting
            // the large GeoNames import. This prevents the dataset writer racing first-run setup.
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

            // Only after Room initialization and defaults have completed may the large dataset
            // import start. Search calls share the same serialized importer and await readiness.
            appScope.launch {
                runCatching { GeoNamesImporter.ensureImported(applicationContext, container.database) }
                    .onFailure { Log.e("Mawaqeet", "Offline GeoNames import failed; screens can retry it.", it) }
            }
        }

        // The polygon timezone index is independent of Room and can initialize in parallel.
        appScope.launch {
            runCatching { OfflineTimeZoneResolver.prepare() }
                .onFailure { Log.e("Mawaqeet", "Offline timezone index initialization failed; it can retry on demand.", it) }
        }
    }
}
