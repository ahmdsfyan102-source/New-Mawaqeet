package com.example.platform

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.MawaqeetApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Recovers ALL local scheduled reminders, Sakinah geofences/sync, location tracking,
 * and home widget after reboot, time/timezone change, or package update.
 */
class BootRecoveryReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action !in listOf(
                Intent.ACTION_BOOT_COMPLETED,
                Intent.ACTION_TIME_CHANGED,
                Intent.ACTION_TIMEZONE_CHANGED,
                Intent.ACTION_MY_PACKAGE_REPLACED
            )
        ) return

        val pendingResult = goAsync()
        val app = context.applicationContext as? MawaqeetApp
        if (app == null) {
            pendingResult.finish()
            return
        }
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val repo = app.container.repository
                val settings = repo.getSettingsOnce()
                val configs = repo.getAllPrayerConfigsOnce()
                LocationTrackingManager.reconcile(context.applicationContext, settings)
                ReminderReconciler.reconcileAll(context.applicationContext)
                PrayerCountdownNotifier.update(context.applicationContext, settings, configs)
                SakinahGeofenceManager.reconcileGeofences(context.applicationContext)
                SakinahScheduler.ensurePeriodicSync(context.applicationContext)
                SakinahScheduler.runImmediateSync(context.applicationContext)
                // Restore SakinahGuardService immediately if an active session survived reboot
                runCatching {
                    val now = System.currentTimeMillis()
                    val sessions = app.container.database.sakinahDao().observeSessions().first()
                    sessions.filter { it.isActive && it.endEpochMillis != null && it.endEpochMillis <= now }
                        .forEach { app.container.database.sakinahDao().finishSession(it.id, "REBOOT_EXPIRED", now) }
                    if (settings.sakinahEnabled && SakinahUsageMonitor.primaryActiveSession(sessions, now) != null) {
                        SakinahGuardService.ensureRunning(context.applicationContext)
                    }
                }
                MawaqeetPrayerWidget.requestRefresh(app)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
