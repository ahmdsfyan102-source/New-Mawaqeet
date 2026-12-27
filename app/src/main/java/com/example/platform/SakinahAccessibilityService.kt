package com.example.platform

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.accessibility.AccessibilityEvent
import com.example.MawaqeetApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Transparent, minimal AccessibilityService used ONLY when explicitly enabled by the user
 * in Android System Settings.
 *
 * Privacy guarantees:
 * - Reads ONLY event.packageName on TYPE_WINDOW_STATE_CHANGED
 * - canRetrieveWindowContent="false" (never reads screen text, notifications, or passwords)
 * - Never transmits or logs browsing history outside local device memory
 * - Never blocks system settings, dialer, emergency, launcher, or uninstall controls
 */
class SakinahAccessibilityService : AccessibilityService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var lastBlockedPkg: String = ""
    private var lastBlockedAtMs: Long = 0L

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString()?.trim().orEmpty()
        if (SakinahUsageMonitor.isProtectedSystemPackage(this, pkg)) return

        val now = System.currentTimeMillis()
        // Debounce repeated window state events for the same app
        if (pkg == lastBlockedPkg && now - lastBlockedAtMs < 1_500L) return

        val app = applicationContext as? MawaqeetApp ?: return
        serviceScope.launch {
            runCatching {
                val db = app.container.database
                val settings = db.settingsDao().getSettingsOnce() ?: return@launch
                if (!settings.sakinahEnabled) return@launch

                // Expire any ended active sessions first
                val sessions = db.sakinahDao().observeSessions().first()
                sessions.filter { it.isActive && it.endEpochMillis != null && it.endEpochMillis <= now }
                    .forEach { db.sakinahDao().finishSession(it.id, "COMPLETED", now) }

                val decision = SakinahUsageMonitor.evaluatePackage(
                    foregroundPkg = pkg,
                    settings = settings,
                    appLists = db.sakinahDao().observeAppLists().first(),
                    activeSessions = sessions,
                    schedules = db.sakinahDao().observeSchedules().first(),
                    geofences = db.sakinahDao().observeGeofences().first(),
                    dailyLimits = db.sakinahDao().observeDailyLimits().first(),
                    nowMillis = now,
                    timeZoneId = settings.timeZoneId
                )

                if (decision.shouldBlock) {
                    lastBlockedPkg = pkg
                    lastBlockedAtMs = now
                    val blockIntent = Intent(this@SakinahAccessibilityService, SakinahBlockActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
                        putExtra(SakinahBlockActivity.EXTRA_TITLE, decision.title)
                        putExtra(SakinahBlockActivity.EXTRA_MESSAGE, decision.message)
                        putExtra(SakinahBlockActivity.EXTRA_STRICT, decision.strict)
                    }
                    startActivity(blockIntent)
                }
            }
        }
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }
}
