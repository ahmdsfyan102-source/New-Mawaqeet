package com.example.platform

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.os.Build
import android.util.Log

/**
 * Result of a Sakinah physical screen lock attempt.
 */
enum class DeviceLockMethod {
    ACCESSIBILITY_GLOBAL_ACTION,
    DEVICE_ADMIN_FALLBACK,
    NONE
}

data class DeviceLockOutcome(
    val locked: Boolean,
    val method: DeviceLockMethod,
    val biometricCompatible: Boolean,
    val reason: String
)

/**
 * Coordinates physical device locking for Sakinah sessions with biometric compatibility.
 *
 * Root cause addressed:
 * - On Android 9+ (API 28+), [android.app.admin.DevicePolicyManager.lockNow] explicitly forces
 *   primary strong authentication (PIN/pattern/password) and disables fingerprint/face unlock.
 * - [AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN] (API 28+) behaves like pressing the power
 *   button, preserving biometric unlock (fingerprint/face) while keeping PIN/pattern/password
 *   available as normal.
 *
 * Safety invariants:
 * - Never calls [android.app.admin.DevicePolicyManager.lockNow] when
 *   [AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN] succeeds on API 28+.
 * - Tracks a strict one-shot per-session guard so unlocking the device NEVER triggers a re-lock
 *   loop for the same session.
 * - Always dismisses any floating overlay first so the keyguard/biometric prompt is never blocked.
 */
object SakinahDeviceLockCoordinator {
    private const val TAG = "SakinahDeviceLock"
    private const val PREFS_NAME = "sakinah_device_lock_guard"
    private const val KEY_LAST_LOCKED_SESSION_ID = "last_auto_locked_session_id"
    private const val KEY_LAST_LOCKED_AT_MS = "last_auto_locked_at_ms"

    @Volatile
    private var lastAutoLockedSessionId: Long = -1L

    /**
     * Pure testable check deciding whether a session start should trigger an immediate device lock.
     */
    fun shouldTriggerSessionStartLock(
        sessionId: Long,
        autoLockEnabled: Boolean,
        isFullPhoneSession: Boolean,
        lastTriggeredSessionId: Long
    ): Boolean {
        if (!autoLockEnabled) return false
        if (sessionId <= 0L) return false
        if (!isFullPhoneSession) return false
        if (sessionId == lastTriggeredSessionId) return false
        return true
    }

    /**
     * Pure testable lock method selection so unit tests can verify biometric-safe ordering
     * across Android API levels.
     */
    fun selectPreferredLockMethod(
        sdkInt: Int,
        accessibilityConnected: Boolean,
        deviceAdminActive: Boolean,
        allowDeviceAdminFallback: Boolean
    ): DeviceLockMethod {
        if (sdkInt >= Build.VERSION_CODES.P && accessibilityConnected) {
            return DeviceLockMethod.ACCESSIBILITY_GLOBAL_ACTION
        }
        if (allowDeviceAdminFallback && deviceAdminActive) {
            return DeviceLockMethod.DEVICE_ADMIN_FALLBACK
        }
        return DeviceLockMethod.NONE
    }

    /**
     * Triggers an immediate physical device lock ONCE for a newly started Sakinah session
     * (manual, quick-lock, or scheduled). Never re-locks after the user unlocks the phone.
     */
    fun lockOnceForNewSession(
        context: Context,
        sessionId: Long,
        autoLockEnabled: Boolean,
        isFullPhoneSession: Boolean,
        allowDeviceAdminFallback: Boolean = false
    ): DeviceLockOutcome {
        val appCtx = context.applicationContext
        val persistedLastId = readLastLockedSessionId(appCtx)
        val effectiveLastId = maxOf(lastAutoLockedSessionId, persistedLastId)

        if (!shouldTriggerSessionStartLock(sessionId, autoLockEnabled, isFullPhoneSession, effectiveLastId)) {
            return DeviceLockOutcome(
                locked = false,
                method = DeviceLockMethod.NONE,
                biometricCompatible = true,
                reason = "SKIPPED_GUARD_OR_DISABLED"
            )
        }

        // Persist the guard BEFORE issuing the lock so concurrent callbacks/broadcasts cannot double-lock.
        markSessionAutoLocked(appCtx, sessionId)
        val outcome = lockDeviceBiometricFriendly(
            context = appCtx,
            allowDeviceAdminFallback = allowDeviceAdminFallback || Build.VERSION.SDK_INT < Build.VERSION_CODES.P
        )
        if (!outcome.locked) {
            Log.w(TAG, "Auto-lock on session start ($sessionId) skipped/unavailable: ${outcome.reason}")
        } else {
            Log.i(TAG, "Auto-locked device for session=$sessionId via ${outcome.method} (biometricCompatible=${outcome.biometricCompatible})")
        }
        return outcome
    }

    /**
     * Locks the physical screen preferring [AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN]
     * on API 28+ so biometric unlock remains available.
     *
     * @param allowDeviceAdminFallback When true, falls back to [DevicePolicyManager.lockNow]
     *        if Accessibility is unavailable (note: forces strong auth on Android 9+).
     */
    fun lockDeviceBiometricFriendly(
        context: Context,
        allowDeviceAdminFallback: Boolean = false
    ): DeviceLockOutcome {
        val appCtx = context.applicationContext
        // Ensure no MAWAQEET overlay blocks the system keyguard or biometric prompt.
        SakinahOverlayEnforcer.dismiss()

        val acc = SakinahAccessibilityService.instance
        val adminActive = SakinahDeviceAdminReceiver.isActive(appCtx)
        val preferred = selectPreferredLockMethod(
            sdkInt = Build.VERSION.SDK_INT,
            accessibilityConnected = acc != null,
            deviceAdminActive = adminActive,
            allowDeviceAdminFallback = allowDeviceAdminFallback
        )

        if (preferred == DeviceLockMethod.ACCESSIBILITY_GLOBAL_ACTION && acc != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val ok = runCatching {
                acc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN)
            }.getOrDefault(false)
            if (ok) {
                return DeviceLockOutcome(
                    locked = true,
                    method = DeviceLockMethod.ACCESSIBILITY_GLOBAL_ACTION,
                    biometricCompatible = true,
                    reason = "LOCKED_WITH_ACCESSIBILITY"
                )
            }
            Log.w(TAG, "GLOBAL_ACTION_LOCK_SCREEN returned false")
        }

        if (allowDeviceAdminFallback && adminActive) {
            val ok = SakinahDeviceAdminReceiver.tryLockScreenNow(appCtx)
            if (ok) {
                return DeviceLockOutcome(
                    locked = true,
                    method = DeviceLockMethod.DEVICE_ADMIN_FALLBACK,
                    biometricCompatible = Build.VERSION.SDK_INT < Build.VERSION_CODES.P,
                    reason = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        "LOCKED_DEVICE_ADMIN_REQUIRES_STRONG_AUTH"
                    } else {
                        "LOCKED_DEVICE_ADMIN_API_26_27"
                    }
                )
            }
        }

        val reason = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && acc == null ->
                "ACCESSIBILITY_REQUIRED_FOR_BIOMETRIC_SAFE_LOCK"
            !adminActive -> "NO_LOCK_CAPABILITY_AVAILABLE"
            else -> "LOCK_ACTION_FAILED"
        }
        return DeviceLockOutcome(
            locked = false,
            method = DeviceLockMethod.NONE,
            biometricCompatible = true,
            reason = reason
        )
    }

    fun markSessionAutoLocked(context: Context, sessionId: Long, nowMs: Long = System.currentTimeMillis()) {
        lastAutoLockedSessionId = sessionId
        runCatching {
            context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putLong(KEY_LAST_LOCKED_SESSION_ID, sessionId)
                .putLong(KEY_LAST_LOCKED_AT_MS, nowMs)
                .apply()
        }
    }

    fun readLastLockedSessionId(context: Context): Long {
        return runCatching {
            context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getLong(KEY_LAST_LOCKED_SESSION_ID, -1L)
        }.getOrDefault(-1L)
    }

    fun resetGuardForTests() {
        lastAutoLockedSessionId = -1L
    }
}
