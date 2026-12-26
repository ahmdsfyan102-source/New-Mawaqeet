package com.example

import android.app.Application
import com.example.data.local.GeoNamesImporter
import com.example.data.local.MawaqeetDatabase
import com.example.data.local.MawaqeetExtendedRepository
import com.example.data.local.MawaqeetRepository
import com.example.platform.ReminderScheduler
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
        }
        // Background non-blocking idempotent import of 238,006 real GeoNames places
        appScope.launch {
            GeoNamesImporter.ensureImported(applicationContext, container.database)
        }
    }
}
