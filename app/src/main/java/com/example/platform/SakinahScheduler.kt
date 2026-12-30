package com.example.platform

import android.content.Context
import androidx.work.*
import com.example.MawaqeetApp
import java.util.concurrent.TimeUnit

/**
 * Periodic WorkManager job syncing Sakinah daily usage limits from UsageStatsManager,
 * reconciling active focus sessions through [SakinahSessionAuthority], and resetting
 * daily limits at 00:00 local time.
 */
class SakinahSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as? MawaqeetApp ?: return Result.success()
        return try {
            val db = app.container.database
            val settings = db.settingsDao().getSettingsOnce() ?: return Result.success()

            val auth = SakinahSessionAuthority.reconcile(applicationContext, "PERIODIC_SYNC")
            runCatching { SakinahScheduleAlarmManager.reconcileAll(applicationContext, db) }
            if (settings.sakinahEnabled && auth.hasActiveSession) {
                SakinahGuardService.ensureRunning(applicationContext)
            } else {
                SakinahGuardService.stop(applicationContext)
            }

            // Sync daily usage limits from UsageStatsManager (respecting 00:00 reset)
            SakinahUsageMonitor.syncDailyLimitsWithUsageStats(applicationContext, db, settings.timeZoneId)
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }
}

object SakinahScheduler {
    private const val SYNC_WORK_NAME = "mawaqeet_sakinah_sync"

    fun ensurePeriodicSync(context: Context) {
        runCatching {
            val request = PeriodicWorkRequestBuilder<SakinahSyncWorker>(15, TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                SYNC_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }
    }

    fun runImmediateSync(context: Context) {
        runCatching {
            val req = OneTimeWorkRequestBuilder<SakinahSyncWorker>().build()
            WorkManager.getInstance(context).enqueue(req)
        }
    }
}
