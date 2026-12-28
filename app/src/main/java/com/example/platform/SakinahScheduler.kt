package com.example.platform

import android.content.Context
import androidx.work.*
import com.example.MawaqeetApp
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

/**
 * Periodic WorkManager job syncing Sakinah daily usage limits from UsageStatsManager,
 * expiring ended focus sessions, resetting daily limits at 00:00 local time, and purging
 * geofence logs older than 7 days.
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
            val now = System.currentTimeMillis()

            // 1. Expire finished sessions & synchronize guard foreground service
            val sessions = db.sakinahDao().observeSessions().first()
            sessions.filter { it.isActive && it.endEpochMillis != null && it.endEpochMillis <= now }
                .forEach { db.sakinahDao().finishSession(it.id, "COMPLETED", now) }
            val hasLiveSession = SakinahUsageMonitor.primaryActiveSession(sessions, now) != null
            if (settings.sakinahEnabled && hasLiveSession) {
                SakinahGuardService.ensureRunning(applicationContext)
            } else {
                SakinahGuardService.stop(applicationContext)
            }

            // 2. Sync daily usage limits from UsageStatsManager (respecting 00:00 reset)
            SakinahUsageMonitor.syncDailyLimitsWithUsageStats(applicationContext, db, settings.timeZoneId)

            // 3. Purge 7-day geofence logs
            db.sakinahDao().purgeOldGeofenceLogs(now - 7L * 86_400_000L)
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
