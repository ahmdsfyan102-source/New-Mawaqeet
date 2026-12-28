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
 * Privacy & safety guarantees:
 * - Reads ONLY event.packageName on TYPE_WINDOW_STATE_CHANGED
 * - canRetrieveWindowContent="false" (never reads screen text, notifications, or passwords)
 * - Never blocks emergency calling, telecom, critical permission flows, Settings recovery,
 *   Accessibility controls, or MAWAQEET itself.
 * - During FULL_PHONE Sakinah sessions, detects transitions to the Home launcher and other
 *   non-essential apps and brings up SakinahBlockActivity promptly with anti-loop debouncing.
 */
class SakinahAccessibilityService : AccessibilityService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var lastBlockedPkg: String = ""
    @Volatile private var lastBlockedAtMs: Long = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        // Immediately restore enforcement if an active FULL_PHONE session is already running
        enforceIfSessionActive("SERVICE_RESTORED")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString()?.trim().orEmpty()
        if (pkg.isBlank()) return

        // Safety invariant: never block critical system/emergency/dialer/recovery packages or ourselves
        if (SakinahUsageMonitor.isCriticalSafetyPackage(this, pkg)) return

        val isHome = SakinahUsageMonitor.isHomeLauncherPackage(this, pkg)
        val now = System.currentTimeMillis()
        if (!SakinahUsageMonitor.shouldLaunchBlockScreen(
                targetPkg = pkg,
                lastBlockedPkg = lastBlockedPkg,
                lastLaunchedAtMs = lastBlockedAtMs,
                blockScreenCurrentlyVisible = SakinahBlockActivity.isInForeground,
                nowMs = now
            )
        ) return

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

                val liveSessions = sessions.filter { it.isActive && (it.endEpochMillis == null || it.endEpochMillis > now) }
                if (liveSessions.isEmpty()) {
                    SakinahGuardService.stop(this@SakinahAccessibilityService)
                } else {
                    SakinahGuardService.ensureRunning(this@SakinahAccessibilityService)
                }

                // Outside FULL_PHONE mode, leave the Home launcher alone
                if (isHome && !SakinahUsageMonitor.hasActiveFullPhoneSession(liveSessions, now)) {
                    return@launch
                }

                val decision = SakinahUsageMonitor.evaluatePackage(
                    foregroundPkg = pkg,
                    settings = settings,
                    appLists = db.sakinahDao().observeAppLists().first(),
                    activeSessions = liveSessions,
                    schedules = db.sakinahDao().observeSchedules().first(),
                    geofences = db.sakinahDao().observeGeofences().first(),
                    dailyLimits = db.sakinahDao().observeDailyLimits().first(),
                    nowMillis = now,
                    timeZoneId = settings.timeZoneId,
                    isLauncherOrHome = isHome
                )

                if (decision.shouldBlock) {
                    launchBlockScreen(pkg, decision, now)
                }
            }
        }
    }

    /** Re-checks active sessions immediately (called after service reconnect or unlock). */
    fun enforceIfSessionActive(reason: String) {
        val app = applicationContext as? MawaqeetApp ?: return
        serviceScope.launch {
            runCatching {
                val now = System.currentTimeMillis()
                val db = app.container.database
                val settings = db.settingsDao().getSettingsOnce() ?: return@launch
                if (!settings.sakinahEnabled) return@launch
                val sessions = db.sakinahDao().observeSessions().first()
                sessions.filter { it.isActive && it.endEpochMillis != null && it.endEpochMillis <= now }
                    .forEach { db.sakinahDao().finishSession(it.id, "COMPLETED", now) }
                val primary = SakinahUsageMonitor.primaryActiveSession(sessions, now) ?: run {
                    SakinahGuardService.stop(this@SakinahAccessibilityService)
                    return@launch
                }
                SakinahGuardService.ensureRunning(this@SakinahAccessibilityService)
                if (primary.restrictionScope == SakinahUsageMonitor.SCOPE_FULL_PHONE && !SakinahBlockActivity.isInForeground) {
                    val decision = SakinahBlockDecision(
                        shouldBlock = true,
                        title = primary.title.ifBlank { "قفل سكينة الكامل" },
                        message = primary.customMessage.ifBlank { settings.sakinahBlockPhrase.ifBlank { "توقف قليلاً وركّز على ما ينفعك" } },
                        strict = primary.mode == "STRICT",
                        fullPhone = true,
                        reasonType = reason,
                        endEpochMillis = primary.endEpochMillis,
                        sessionId = primary.id
                    )
                    launchBlockScreen("session_restore", decision, now)
                }
            }
        }
    }

    private fun launchBlockScreen(pkg: String, decision: SakinahBlockDecision, now: Long) {
        lastBlockedPkg = pkg
        lastBlockedAtMs = now
        val blockIntent = SakinahBlockActivity.createIntent(this, decision)
        runCatching { startActivity(blockIntent) }
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        if (instance === this) instance = null
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        @Volatile var instance: SakinahAccessibilityService? = null
            private set
    }
}
