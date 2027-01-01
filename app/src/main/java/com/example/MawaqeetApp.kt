package com.example

import android.app.Application
import android.os.UserManager
import android.util.Log
import com.example.data.local.GeoNamesStore
import com.example.data.local.MawaqeetDatabase
import com.example.data.local.MawaqeetExtendedRepository
import com.example.data.local.MawaqeetRepository
import com.example.domain.location.OfflineTimeZoneResolver
import com.example.platform.LocationTrackingManager
import com.example.platform.PrayerCountdownNotifier
import com.example.platform.ReminderScheduler
import com.example.platform.SakinahSessionAuthority
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.cancel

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

    @Volatile
    private var unlockedStartupExecuted = false

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        // Guard against Direct Boot (LOCKED_BOOT_COMPLETED) where credential-protected
        // Room storage is not yet accessible. BootRecoveryReceiver triggers reconciliation
        // once ACTION_USER_UNLOCKED / ACTION_BOOT_COMPLETED fires.
        if (isUserUnlockedSafely()) {
            startUnlockedInitialization()
        }
    }

    override fun onTerminate() {
        appScope.cancel()
        if (::container.isInitialized) {
            runCatching { container.geoNamesStore.close() }
                .onFailure { Log.w("Mawaqeet", "Could not close GeoNames reference database during process teardown.", it) }
        }
        super.onTerminate()
    }

    fun isUserUnlockedSafely(): Boolean {
        val um = getSystemService(UserManager::class.java) ?: return true
        return runCatching { um.isUserUnlocked }.getOrDefault(true)
    }

    fun startUnlockedInitialization() {
        if (unlockedStartupExecuted) return
        synchronized(this) {
            if (unlockedStartupExecuted) return
            unlockedStartupExecuted = true
        }
        appScope.launch {
            // Fast critical path: Room init + notification channels + persistent prayer countdown
            container.repository.ensureInitialized()
            container.extendedRepository.ensureDefaults()
            val settings = container.repository.getSettingsOnce()
            val configs = container.repository.getAllPrayerConfigsOnce()
            container.reminderScheduler.ensureNotificationChannels()
            PrayerCountdownNotifier.ensureChannel(applicationContext)
            runCatching { PrayerCountdownNotifier.update(applicationContext, settings, configs) }

            // Reconcile Sakinah session authority immediately on startup/process recreation
            runCatching {
                SakinahSessionAuthority.reconcile(applicationContext, "APP_START")
            }.onFailure {
                Log.w("Mawaqeet", "Sakinah session reconcile skipped at startup.", it)
            }

            // Defer heavy non-critical startup tasks so first frame renders immediately
            delay(1_200L)
            runCatching { container.extendedRepository.runDailyMaintenance(settings.timeZoneId) }
                .onFailure { Log.e("Mawaqeet", "Daily maintenance failed; continuing reminder setup.", it) }
            runCatching { com.example.platform.ReminderReconciler.reconcileAll(applicationContext) }
                .onFailure { Log.e("Mawaqeet", "Reminder reconciliation failed at startup.", it) }
            runCatching { LocationTrackingManager.reconcile(applicationContext, settings) }
                .onFailure { Log.e("Mawaqeet", "Location reconciliation failed.", it) }
            runCatching { com.example.platform.SakinahScheduler.ensurePeriodicSync(applicationContext) }
                .onFailure { Log.w("Mawaqeet", "Sakinah periodic sync skipped: WorkManager unavailable.", it) }
            runCatching { com.example.platform.SakinahScheduler.runImmediateSync(applicationContext) }
                .onFailure { Log.w("Mawaqeet", "Sakinah immediate sync skipped: WorkManager unavailable.", it) }
            runCatching { com.example.platform.AutoBackupWorker.reconcile(applicationContext, settings.autoBackupEnabled, settings.autoBackupFreq) }
                .onFailure { Log.w("Mawaqeet", "AutoBackup reconcile skipped: WorkManager unavailable.", it) }

            // Prepare large offline reference indexes only after critical startup work has
            // settled. Run them sequentially on the application IO scope: initializing both
            // indexes concurrently competes with Room maintenance, reminder reconciliation,
            // and location work on constrained devices. Each initializer remains retryable
            // on demand if preparation fails here.
            delay(800L)
            runCatching { OfflineTimeZoneResolver.prepare() }
                .onFailure { Log.e("Mawaqeet", "Offline timezone index initialization failed; it can retry on demand.", it) }
            runCatching { container.extendedRepository.ensureGeoNamesReady() }
                .onFailure { Log.e("Mawaqeet", "Offline GeoNames reference database could not be prepared; searches can retry it.", it) }
        }
    }
}
