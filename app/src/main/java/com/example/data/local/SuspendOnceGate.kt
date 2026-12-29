package com.example.data.local

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Runs a suspend initializer once for the lifetime of its owning repository.
 *
 * Concurrent callers share the same in-flight operation. A failed or cancelled
 * initializer is not cached, so a later caller can retry. Destructive database
 * reset/restore flows explicitly invalidate the gate before re-seeding defaults.
 */
internal class SuspendOnceGate {
    private val mutex = Mutex()
    private var initialized = false

    suspend fun run(initializer: suspend () -> Unit) {
        mutex.withLock {
            if (!initialized) {
                initializer()
                initialized = true
            }
        }
    }

    suspend fun invalidate() {
        mutex.withLock {
            initialized = false
        }
    }
}
