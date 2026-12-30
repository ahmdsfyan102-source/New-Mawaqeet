package com.example.platform

import android.content.Context

/**
 * Persistent one-shot guard for Sakinah multi-window / split-screen / PiP enforcement.
 *
 * The latch is stored in private app preferences so it survives service/activity recreation
 * and process death while the device is locked. Device unlock never clears the latch.
 * It is re-armed only after the triggering window condition has genuinely cleared for
 * at least MIN_REARM_GAP_MS, or when the Sakinah session ends.
 */
object SakinahMultiWindowLockGuard {
    private const val MIN_REARM_GAP_MS = 2_500L
    private const val PREFS_NAME = "sakinah_multi_window_lock_guard"
    private const val KEY_SESSION_ID = "session_id"
    private const val KEY_HANDLED = "handled_for_current_trigger"
    private const val KEY_LAST_TRIGGERED_AT = "last_triggered_at_ms"

    private val lock = Any()

    private fun preferences(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /**
     * Claims the one-shot execution right. Returns true only for the first trigger
     * in the current active Sakinah session/trigger window.
     */
    fun tryAcquire(context: Context, sessionId: Long, nowMs: Long): Boolean {
        synchronized(lock) {
            val prefs = preferences(context)
            val storedSessionId = prefs.getLong(KEY_SESSION_ID, -1L)
            if (storedSessionId != sessionId) {
                prefs.edit()
                    .putLong(KEY_SESSION_ID, sessionId)
                    .putBoolean(KEY_HANDLED, false)
                    .putLong(KEY_LAST_TRIGGERED_AT, 0L)
                    .commit()
            }
            if (prefs.getBoolean(KEY_HANDLED, false)) return false

            // Persist synchronously before HOME/lockNow so a process restart cannot
            // forget that this trigger has already been handled.
            return prefs.edit()
                .putLong(KEY_SESSION_ID, sessionId)
                .putBoolean(KEY_HANDLED, true)
                .putLong(KEY_LAST_TRIGGERED_AT, nowMs)
                .commit()
        }
    }

    /**
     * Called only after the multi-window / split-screen / PiP condition is absent.
     * A device-unlock event alone must never call this method or clear the latch.
     */
    fun onConditionCleared(context: Context, nowMs: Long) {
        synchronized(lock) {
            val prefs = preferences(context)
            if (!prefs.getBoolean(KEY_HANDLED, false)) return
            val lastTriggeredAt = prefs.getLong(KEY_LAST_TRIGGERED_AT, 0L)
            if (nowMs - lastTriggeredAt >= MIN_REARM_GAP_MS) {
                prefs.edit()
                    .putBoolean(KEY_HANDLED, false)
                    .putLong(KEY_LAST_TRIGGERED_AT, 0L)
                    .commit()
            }
        }
    }

    /** Clears the persisted latch when the Sakinah session ends. */
    fun reset(context: Context) {
        synchronized(lock) {
            preferences(context).edit().clear().commit()
        }
    }

    fun isCurrentlyLatched(context: Context): Boolean =
        synchronized(lock) { preferences(context).getBoolean(KEY_HANDLED, false) }
}
