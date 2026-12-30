package com.example.data.local

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SuspendOnceGateTest {

    @Test
    fun concurrentCallersShareOneInitializationAndCompletedCallsAreSkipped() = runTest {
        val gate = SuspendOnceGate()
        val executions = AtomicInteger(0)

        (1..32).map {
            async {
                gate.run {
                    delay(25L)
                    executions.incrementAndGet()
                }
            }
        }.awaitAll()

        assertEquals(1, executions.get())

        gate.run { executions.incrementAndGet() }
        assertEquals(1, executions.get())
    }

    @Test
    fun failedInitializationCanRetryAndInvalidationAllowsAFullResetToReseed() = runTest {
        val gate = SuspendOnceGate()
        val attempts = AtomicInteger(0)

        try {
            gate.run {
                attempts.incrementAndGet()
                error("simulated initialization failure")
            }
        } catch (_: IllegalStateException) {
            // A failed run must not mark the gate as initialized.
        }

        gate.run { attempts.incrementAndGet() }
        gate.run { attempts.incrementAndGet() }
        assertEquals(2, attempts.get())

        gate.invalidate()
        gate.run { attempts.incrementAndGet() }
        assertEquals(3, attempts.get())
    }

    @Test
    fun repositoryInitializationIsDeduplicatedAndDefaultsReturnAfterFullReset() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(
            context,
            MawaqeetDatabase::class.java
        ).allowMainThreadQueries().build()

        try {
            val repository = MawaqeetRepository(db)
            val extendedRepository = MawaqeetExtendedRepository(db, GeoNamesStore(context))

            (1..16).map {
                async {
                    repository.ensureInitialized()
                    extendedRepository.ensureDefaults()
                }
            }.awaitAll()

            assertEquals(6, db.settingsDao().getAllPrayerNotificationsOnce().size)
            assertEquals(11, db.systemMetaDao().observeNotificationGroups().first().size)
            assertEquals(5, db.ballighooDao().count())

            // Repeated startup calls must not duplicate seeded data.
            repository.ensureInitialized()
            extendedRepository.ensureDefaults()
            assertEquals(6, db.settingsDao().getAllPrayerNotificationsOnce().size)
            assertEquals(11, db.systemMetaDao().observeNotificationGroups().first().size)
            assertEquals(5, db.ballighooDao().count())

            // Full reset invalidates both gates so defaults are restored afterward.
            extendedRepository.fullResetPreservingGeoNamesAndExternalBackups()
            repository.invalidateInitialization()
            repository.ensureInitialized()
            extendedRepository.ensureDefaults()

            assertEquals(6, db.settingsDao().getAllPrayerNotificationsOnce().size)
            assertEquals(11, db.systemMetaDao().observeNotificationGroups().first().size)
            assertEquals(5, db.ballighooDao().count())
        } finally {
            db.close()
        }
    }
}
