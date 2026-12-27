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
            container.repository.ensureInitialized()
            container.extendedRepository.ensureDefaults()
            val s = container.repository.getSettingsOnce()
            container.extendedRepository.runDailyMaintenance(s.timeZoneId)
            container.reminderScheduler.ensureNotificationChannels()
            LocationTrackingManager.reconcile(applicationContext, s)
        }
        // Initialize the offline timezone boundary index in the background only once.
        appScope.launch {
            runCatching { OfflineTimeZoneResolver.prepare() }
                .onFailure { Log.e("Mawaqeet", "Offline timezone index initialization failed; it can retry on demand.", it) }
        }
        // GeoNames import is idempotent and serialized with any search-triggered import.
        appScope.launch {
            runCatching { GeoNamesImporter.ensureImported(applicationContext, container.database) }
                .onFailure { Log.e("Mawaqeet", "Offline GeoNames import failed; screens can retry it.", it) }
        }
    }
}
