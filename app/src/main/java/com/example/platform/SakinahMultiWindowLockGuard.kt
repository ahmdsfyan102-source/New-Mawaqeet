package com.example.platform

import android.content.Context
import android.content.SharedPreferences

/**
 * Thread-safe, process-death-safe one-shot guard ensuring the Sakinah violation
 * close-then-lock sequence fires at most once per active trigger window.
 *
 * Guarantees:
 * - Unlocking the device (`ACTION_USER_PRESENT`) NEVER resets this guard, preventing
 *   infinite relocking loops.
 * - Persists latch state in Device-Protected SharedPreferences when a [Context] is supplied
 *   so service/process recreation does not replay the lock for the same unresolved violation.
 * - Resets only when the violation condition genuinely clears (after cooldown) or the session ends.
 */
object SakinahMultiWindowLockGuard {
    private const val MIN_REARM_GAP_MS = 2_500L
    private const val PREFS_NAME = "sakinah_violation_guard"
    private const val KEY_SESSION_ID = "session_id"
    private const val KEY_LATCHED = "latched"
    private const val KEY_TRIGGERED_AT = "triggered_at_ms"
    private const val KEY_TARGET_PKG = "target_pkg"

    private val lock = Any()
    private var lastSessionId: Long = -1L
    private var handledForCurrentTrigger: Boolean = false
    private var lastTriggeredAtMs: Long = 0L
    private var lastTargetPkg: String? = null

    private fun prefs(context: Context): SharedPreferences {
        val safeCtx = runCatching { context.createDeviceProtectedStorageContext() }.getOrDefault(context)
        return safeCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    private fun hydrateFromPrefsIfNeeded(context: Context?) {
        if (context == null) return
        if (lastSessionId == -1L && !handledForCurrentTrigger) {
            val p = prefs(context)
            lastSessionId = p.getLong(KEY_SESSION_ID, -1L)
            handledForCurrentTrigger = p.getBoolean(KEY_LATCHED, false)
            lastTriggeredAtMs = p.getLong(KEY_TRIGGERED_AT, 0L)
            lastTargetPkg = p.getString(KEY_TARGET_PKG, null)
        }
    }

    private fun persist(context: Context?) {
        if (context == null) return
        runCatching {
            prefs(context).edit()
                .putLong(KEY_SESSION_ID, lastSessionId)
                .putBoolean(KEY_LATCHED, handledForCurrentTrigger)
                .putLong(KEY_TRIGGERED_AT, lastTriggeredAtMs)
                .putString(KEY_TARGET_PKG, lastTargetPkg)
                .commit()
        }
    }

    /**
     * Attempts to claim the one-shot close-then-lock execution right.
     * Returns `true` ONLY on the first trigger for the current unhandled violation.
     */
    fun tryAcquire(
        sessionId: Long,
        nowMs: Long,
        targetPkg: String? = null,
        context: Context? = null
    ): Boolean {
        synchronized(lock) {
            hydrateFromPrefsIfNeeded(context)
            if (sessionId != lastSessionId) {
                lastSessionId = sessionId
                handledForCurrentTrigger = false
                lastTargetPkg = null
            }
            if (handledForCurrentTrigger) return false
            handledForCurrentTrigger = true
            lastTriggeredAtMs = nowMs
            lastTargetPkg = targetPkg
            persist(context)
            return true
        }
    }

    /**
     * Called when no multi-window/split-screen/PiP/simultaneous-window violation is present anymore.
     * Does NOT fire on device unlock; requires [MIN_REARM_GAP_MS] to have elapsed.
     */
    fun onConditionCleared(nowMs: Long, context: Context? = null) {
        synchronized(lock) {
            hydrateFromPrefsIfNeeded(context)
            if (handledForCurrentTrigger && nowMs - lastTriggeredAtMs >= MIN_REARM_GAP_MS) {
                handledForCurrentTrigger = false
                lastTargetPkg = null
                persist(context)
            }
        }
    }

    /** Resets guard state when a Sakinah session finishes or is stopped. */
    fun reset(context: Context? = null) {
        synchronized(lock) {
            lastSessionId = -1L
            handledForCurrentTrigger = false
            lastTriggeredAtMs = 0L
            lastTargetPkg = null
            if (context != null) {
                runCatching { prefs(context).edit().clear().commit() }
            }
        }
    }

    fun isCurrentlyLatched(): Boolean = synchronized(lock) { handledForCurrentTrigger }
    fun currentTargetPackage(): String? = synchronized(lock) { lastTargetPkg }
}
