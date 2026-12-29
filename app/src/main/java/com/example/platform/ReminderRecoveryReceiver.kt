package com.example.platform

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.UserManager
import android.util.Log
import com.example.MawaqeetApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Rebuild only ordinary reminders; no lock or restriction actions. */
class ReminderRecoveryReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in setOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_USER_UNLOCKED,
                Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED,
                Intent.ACTION_MY_PACKAGE_REPLACED, AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED)) return
        val app = context.applicationContext as? MawaqeetApp ?: return
        if (app.getSystemService(UserManager::class.java)?.isUserUnlocked == false) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                app.container.repository.ensureInitialized()
                app.container.extendedRepository.ensureDefaults()
                ReminderReconciler.reconcileAll(app)
            } catch (error: Exception) {
                Log.e("ReminderRecovery", "Unable to restore ordinary reminders", error)
            } finally {
                pending.finish()
            }
        }
    }
}
