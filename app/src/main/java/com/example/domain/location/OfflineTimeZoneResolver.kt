package com.example.domain.location

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import net.iakovlev.timeshape.TimeZoneEngine
import java.time.ZoneId

/**
 * Offline point-in-polygon lookup from geographic coordinates to IANA time-zone IDs.
 * The global boundary index is initialized once on Dispatchers.IO and performs no network calls.
 */
object OfflineTimeZoneResolver {
    private val initializationMutex = Mutex()

    @Volatile
    private var engine: TimeZoneEngine? = null

    suspend fun prepare(): Boolean = withContext(Dispatchers.IO) {
        runCatching { getOrInitializeEngine() }.isSuccess
    }

    suspend fun resolve(latitude: Double, longitude: Double): String? = withContext(Dispatchers.IO) {
        if (!latitude.isFinite() || latitude !in -90.0..90.0 || !longitude.isFinite()) {
            return@withContext null
        }
        val activeEngine = getOrInitializeEngine()
        activeEngine.query(latitude, longitude).orElse(null)?.id?.let { zoneId ->
            runCatching { ZoneId.of(zoneId).id }.getOrNull()
        }
    }

    private suspend fun getOrInitializeEngine(): TimeZoneEngine {
        engine?.let { return it }
        return initializationMutex.withLock {
            engine?.let { return@withLock it }
            TimeZoneEngine.initialize().also { engine = it }
        }
    }
}
