package com.example.platform

import android.content.Context
import android.content.SharedPreferences

/**
 * Lightweight Direct-Boot-safe snapshot stored in device-protected storage.
 *
 * Used strictly on `ACTION_LOCKED_BOOT_COMPLETED` (before the user unlocks the phone
 * and credential-protected Room storage becomes accessible) so the app knows whether
 * a locking session existed prior to reboot and needs reconciliation immediately
 * upon `ACTION_USER_UNLOCKED` / `ACTION_BOOT_COMPLETED`.
 */
data class DirectBootSessionMirror(
    val hasActiveSession: Boolean = false,
    val sessionId: Long = 0L,
    val title: String = "",
    val mode: String = "APP_ONLY",
    val startEpochMillis: Long = 0L,
    val endEpochMillis: Long = 0L,
    val scheduledDurationMs: Long = 0L,
    val bootCountAtSave: Int = -1,
    val pendingRebootReconcile: Boolean = false,
    val lockedBootSeenAtEpochMillis: Long = 0L
)

object SakinahDirectBootStore {
    private const val PREFS_NAME = "sakinah_direct_boot_mirror"
    private const val KEY_HAS_ACTIVE = "has_active"
    private const val KEY_SESSION_ID = "session_id"
    private const val KEY_TITLE = "title"
    private const val KEY_MODE = "mode"
    private const val KEY_START_MS = "start_ms"
    private const val KEY_END_MS = "end_ms"
    private const val KEY_DURATION_MS = "duration_ms"
    private const val KEY_BOOT_COUNT = "boot_count"
    private const val KEY_PENDING_RECONCILE = "pending_reboot_reconcile"
    private const val KEY_LOCKED_BOOT_AT_MS = "locked_boot_at_ms"

    private fun prefs(context: Context, prefsName: String): SharedPreferences {
        val deviceProtected = try {
            context.createDeviceProtectedStorageContext()
        } catch (_: Exception) {
            context
        }
        return deviceProtected.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
    }

    @Synchronized
    fun writeActiveMirror(
        context: Context,
        sessionId: Long,
        title: String,
        mode: String,
        startEpochMillis: Long,
        endEpochMillis: Long,
        scheduledDurationMs: Long,
        bootCount: Int,
        prefsName: String = PREFS_NAME
    ) {
        prefs(context, prefsName).edit()
            .putBoolean(KEY_HAS_ACTIVE, true)
            .putLong(KEY_SESSION_ID, sessionId)
            .putString(KEY_TITLE, title)
            .putString(KEY_MODE, mode)
            .putLong(KEY_START_MS, startEpochMillis)
            .putLong(KEY_END_MS, endEpochMillis)
            .putLong(KEY_DURATION_MS, scheduledDurationMs)
            .putInt(KEY_BOOT_COUNT, bootCount)
            .putBoolean(KEY_PENDING_RECONCILE, false)
            .commit()
    }

    @Synchronized
    fun markLockedBootPendingReconcile(
        context: Context,
        nowEpochMillis: Long,
        prefsName: String = PREFS_NAME
    ) {
        val p = prefs(context, prefsName)
        if (!p.getBoolean(KEY_HAS_ACTIVE, false)) return
        p.edit()
            .putBoolean(KEY_PENDING_RECONCILE, true)
            .putLong(KEY_LOCKED_BOOT_AT_MS, nowEpochMillis)
            .commit()
    }

    @Synchronized
    fun clearPendingReconcile(context: Context, prefsName: String = PREFS_NAME) {
        prefs(context, prefsName).edit()
            .putBoolean(KEY_PENDING_RECONCILE, false)
            .commit()
    }

    @Synchronized
    fun clearMirror(context: Context, prefsName: String = PREFS_NAME) {
        prefs(context, prefsName).edit().clear().commit()
    }

    @Synchronized
    fun readMirror(context: Context, prefsName: String = PREFS_NAME): DirectBootSessionMirror {
        val p = prefs(context, prefsName)
        return DirectBootSessionMirror(
            hasActiveSession = p.getBoolean(KEY_HAS_ACTIVE, false),
            sessionId = p.getLong(KEY_SESSION_ID, 0L),
            title = p.getString(KEY_TITLE, "").orEmpty(),
            mode = p.getString(KEY_MODE, "APP_ONLY").orEmpty(),
            startEpochMillis = p.getLong(KEY_START_MS, 0L),
            endEpochMillis = p.getLong(KEY_END_MS, 0L),
            scheduledDurationMs = p.getLong(KEY_DURATION_MS, 0L),
            bootCountAtSave = p.getInt(KEY_BOOT_COUNT, -1),
            pendingRebootReconcile = p.getBoolean(KEY_PENDING_RECONCILE, false),
            lockedBootSeenAtEpochMillis = p.getLong(KEY_LOCKED_BOOT_AT_MS, 0L)
        )
    }
}
