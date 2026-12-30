package com.example.platform

/**
 * Thread-safe one-shot guard ensuring the Sakinah multi-window/split-screen/PiP
 * close-then-lock sequence fires at most once per active trigger window.
 *
 * Crucially, unlocking the device (`ACTION_USER_PRESENT`) does NOT reset this guard,
 * preventing infinite relocking loops. It only resets when the multi-window/PiP
 * condition genuinely clears (after a short cooldown) or when the session ends.
 */
object SakinahMultiWindowLockGuard {
    private const val MIN_REARM_GAP_MS = 2_500L

    private val lock = Any()
    private var lastSessionId: Long = -1L
    private var handledForCurrentTrigger: Boolean = false
    private var lastTriggeredAtMs: Long = 0L

    /**
     * Attempts to claim the one-shot close-then-lock execution right.
     * Returns `true` ONLY on the first trigger for the current unhandled condition.
     */
    fun tryAcquire(sessionId: Long, nowMs: Long): Boolean {
        synchronized(lock) {
            if (sessionId != lastSessionId) {
                lastSessionId = sessionId
                handledForCurrentTrigger = false
            }
            if (handledForCurrentTrigger) return false
            handledForCurrentTrigger = true
            lastTriggeredAtMs = nowMs
            return true
        }
    }

    /**
     * Called when no multi-window/split-screen/PiP bypass is present anymore.
     * Does NOT fire on device unlock; requires [MIN_REARM_GAP_MS] to have elapsed.
     */
    fun onConditionCleared(nowMs: Long) {
        synchronized(lock) {
            if (handledForCurrentTrigger && nowMs - lastTriggeredAtMs >= MIN_REARM_GAP_MS) {
                handledForCurrentTrigger = false
            }
        }
    }

    /** Resets guard state when a Sakinah session finishes or is stopped. */
    fun reset() {
        synchronized(lock) {
            lastSessionId = -1L
            handledForCurrentTrigger = false
            lastTriggeredAtMs = 0L
        }
    }

    fun isCurrentlyLatched(): Boolean = synchronized(lock) { handledForCurrentTrigger }
}
