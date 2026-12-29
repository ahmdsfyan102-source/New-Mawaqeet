package com.example.platform

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import java.util.concurrent.atomic.AtomicLong

/**
 * Prevents the local App Lock gate from re-locking the app immediately when the user
 * returns from an explicit Android system flow (Device Admin activation/deactivation,
 * System Settings, permission dialogs).
 */
object SystemIntentGuard {
    private const val DEFAULT_SUPPRESS_WINDOW_MS = 180_000L
    private val suppressUntilElapsedWallMs = AtomicLong(0L)

    fun suppressNextRelock(
        nowMillis: Long = System.currentTimeMillis(),
        windowMs: Long = DEFAULT_SUPPRESS_WINDOW_MS
    ) {
        suppressUntilElapsedWallMs.set(nowMillis + windowMs.coerceAtLeast(10_000L))
    }

    fun consumeIfSuppressed(nowMillis: Long = System.currentTimeMillis()): Boolean {
        val until = suppressUntilElapsedWallMs.getAndSet(0L)
        return until > nowMillis
    }

    fun isSuppressed(nowMillis: Long = System.currentTimeMillis()): Boolean =
        suppressUntilElapsedWallMs.get() > nowMillis

    fun clear() {
        suppressUntilElapsedWallMs.set(0L)
    }
}

tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext?.findActivity()
    else -> null
}
