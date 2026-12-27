package com.example.platform

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.MawaqeetApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Recovers local scheduled reminders and updates widget after reboot, time/timezone change, or package update.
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
                LocationTrackingManager.reconcile(context.applicationContext, settings)
                val configs = repo.getAllPrayerConfigsOnce()
                app.container.reminderScheduler.ensureNotificationChannels()
                app.container.reminderScheduler.schedulePrayerReminders(settings, configs)
                MawaqeetPrayerWidget.requestRefresh(app)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
