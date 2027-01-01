package com.example.platform

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.UserManager
import com.example.MawaqeetApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Direct-Boot-aware recovery receiver for Sakinah sessions, reminders, prayer countdown,
 * smart city location tracking, and widgets.
 *
 * Direct Boot guarantee:
 * - On `ACTION_LOCKED_BOOT_COMPLETED`, credential-protected Room storage is locked.
 *   We ONLY mark the device-protected mirror ([SakinahDirectBootStore]) as pending reconciliation
 *   and never touch Room.
 * - On `ACTION_USER_UNLOCKED` / `ACTION_BOOT_COMPLETED`, we reconcile active sessions via
 *   [SakinahSessionAuthority], preserving the original scheduled end time, expiring passed
 *   sessions as `REBOOT_EXPIRED`, and restarting [SakinahGuardService] if a session remains live.
 */
class BootRecoveryReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val appContext = context.applicationContext

        if (action == Intent.ACTION_LOCKED_BOOT_COMPLETED) {
            SakinahDirectBootStore.markLockedBootPendingReconcile(
                appContext,
                System.currentTimeMillis()
            )
            return
        }

        if (action !in listOf(
                Intent.ACTION_USER_UNLOCKED,
                Intent.ACTION_BOOT_COMPLETED,
                Intent.ACTION_DATE_CHANGED,
                Intent.ACTION_TIME_CHANGED,
                Intent.ACTION_TIMEZONE_CHANGED,
                Intent.ACTION_MY_PACKAGE_REPLACED
            )
        ) return

        // Safety guard: skip credential-protected Room access if user storage is still locked
        val um = appContext.getSystemService(UserManager::class.java)
        if (um != null && !runCatching { um.isUserUnlocked }.getOrDefault(true)) {
            SakinahDirectBootStore.markLockedBootPendingReconcile(appContext, System.currentTimeMillis())
            return
        }

        val pendingResult = goAsync()
        val app = appContext as? MawaqeetApp
        if (app == null) {
            pendingResult.finish()
            return
        }

        app.startUnlockedInitialization()

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val isAfterReboot = action == Intent.ACTION_BOOT_COMPLETED ||
                    action == Intent.ACTION_USER_UNLOCKED ||
                    SakinahDirectBootStore.readMirror(appContext).pendingRebootReconcile

                val repo = app.container.repository
                // Wait for shared seed transactions before reading credential-protected settings.
                repo.ensureInitialized()
                app.container.extendedRepository.ensureDefaults()
                val settings = repo.getSettingsOnce()
                val configs = repo.getAllPrayerConfigsOnce()

                // Reconcile Sakinah session authority FIRST so protection resumes ASAP
                val auth = runCatching {
                    SakinahSessionAuthority.reconcile(
                        context = appContext,
                        reason = action,
                        isAfterReboot = isAfterReboot
                    )
                }.getOrNull()

                if (auth?.hasActiveSession == true && settings.sakinahEnabled) {
                    SakinahGuardService.ensureRunning(appContext)
                    SakinahAccessibilityService.instance?.enforceIfSessionActive(action)
                }

                runCatching { ReminderReconciler.reconcileAll(appContext) }
                    .onFailure { android.util.Log.e("BootRecovery", "Reminder recovery failed after $action", it) }
                runCatching { LocationTrackingManager.reconcile(appContext, settings) }
                    .onFailure { android.util.Log.e("BootRecovery", "Location recovery failed after $action", it) }
                runCatching { PrayerCountdownNotifier.update(appContext, settings, configs) }
                    .onFailure { android.util.Log.e("BootRecovery", "Prayer countdown recovery failed after $action", it) }
                if (settings.overlayEnabled && android.provider.Settings.canDrawOverlays(appContext)) {
                    runCatching {
                        val svcIntent = Intent(appContext, FloatingDhikrService::class.java)
                        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                            appContext.startForegroundService(svcIntent)
                        } else {
                            appContext.startService(svcIntent)
                        }
                    }.onFailure {
                        android.util.Log.w("BootRecovery", "Could not restart FloatingDhikrService after $action", it)
                    }
                }
                runCatching { SakinahScheduleAlarmManager.reconcileAll(appContext, app.container.database) }
                    .onFailure { android.util.Log.e("BootRecovery", "Sakinah schedule alarm recovery failed after $action", it) }
                SakinahScheduler.ensurePeriodicSync(appContext)
                SakinahScheduler.runImmediateSync(appContext)
                MawaqeetWidgetRenderer.updateAllWidgetsSuspend(appContext)
                MawaqeetTasksWidget.updateAllWidgetsSuspend(appContext)
                MawaqeetNotesWidget.updateAllWidgetsSuspend(appContext)
                MawaqeetAllNotesWidget.updateAllWidgetsSuspend(appContext)
                MawaqeetCalendarWidget.updateAllWidgetsSuspend(appContext)
                MawaqeetTasbihWidget.updateAllWidgetsSuspend(appContext)
                MawaqeetPrayerWidget.requestRefresh(app)
                MawaqeetTasksWidget.requestRefresh(appContext)
                MawaqeetNotesWidget.requestRefresh(appContext)
                MawaqeetAllNotesWidget.requestRefresh(appContext)
                MawaqeetCalendarWidget.requestRefresh(appContext)
                MawaqeetTasbihWidget.requestRefresh(appContext)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
