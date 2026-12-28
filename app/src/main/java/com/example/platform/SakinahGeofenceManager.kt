package com.example.platform

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.location.Location
import android.location.LocationManager
import com.example.MawaqeetApp
import com.example.data.local.MawaqeetDatabase
import com.example.data.local.SakinahActiveSessionEntity
import com.example.data.local.SakinahGeofenceEntity
import com.example.data.local.SakinahGeofenceLogEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.min

/**
 * Pure multi-reading geofence evaluation engine preventing GPS jitter false transitions.
 * Distinguishes:
 * - CONFIRMED_ENTRY
 * - CONFIRMED_EXIT
 * - REMAINING_INSIDE / REMAINING_OUTSIDE
 * - UNCERTAIN_LOCATION (poor accuracy or inside hysteresis buffer, or awaiting confirmation reading)
 * - UNAVAILABLE_LOCATION (null fix, stale timestamp, disabled provider, or missing permission)
 */
enum class GeofenceEvalOutcome {
    CONFIRMED_ENTRY,
    CONFIRMED_EXIT,
    REMAINING_INSIDE,
    REMAINING_OUTSIDE,
    UNCERTAIN_LOCATION,
    UNAVAILABLE_LOCATION
}

data class GeofenceEvalResult(
    val outcome: GeofenceEvalOutcome,
    val distanceMeters: Double? = null,
    val updatedGeofence: SakinahGeofenceEntity,
    val logDetails: String
)

object GeoLocationStateEngine {
    const val MAX_ACCEPTED_ACCURACY_METERS = 120f
    const val REQUIRED_CONSECUTIVE_READINGS = 2
    const val MAX_FIX_AGE_MILLIS = 3 * 60_000L

    fun evaluate(
        geofence: SakinahGeofenceEntity,
        latitude: Double?,
        longitude: Double?,
        accuracyMeters: Float?,
        fixTimestampMillis: Long?,
        nowMillis: Long,
        providerAvailable: Boolean = true,
        permissionGranted: Boolean = true
    ): GeofenceEvalResult {
        if (!permissionGranted) {
            return GeofenceEvalResult(
                outcome = GeofenceEvalOutcome.UNAVAILABLE_LOCATION,
                updatedGeofence = geofence,
                logDetails = "إذن الموقع غير ممنوح — لم يتغير وضع النطاق."
            )
        }
        if (!providerAvailable || latitude == null || longitude == null || !latitude.isFinite() || !longitude.isFinite()) {
            return GeofenceEvalResult(
                outcome = GeofenceEvalOutcome.UNAVAILABLE_LOCATION,
                updatedGeofence = geofence,
                logDetails = "الموقع غير متاح حالياً (تم الحفاظ على آخر حالة مؤكدة)."
            )
        }
        if (fixTimestampMillis != null && nowMillis - fixTimestampMillis > MAX_FIX_AGE_MILLIS) {
            return GeofenceEvalResult(
                outcome = GeofenceEvalOutcome.UNAVAILABLE_LOCATION,
                updatedGeofence = geofence,
                logDetails = "قراءة الموقع قديمة — تم تجاهلها لحماية دقة النطاق."
            )
        }
        val acc = accuracyMeters ?: 25f
        if (acc > MAX_ACCEPTED_ACCURACY_METERS) {
            return GeofenceEvalResult(
                outcome = GeofenceEvalOutcome.UNCERTAIN_LOCATION,
                updatedGeofence = geofence.copy(lastFixMillis = nowMillis),
                logDetails = "دقة الإشارة ضعيفة (${acc.toInt()}م) — موقع غير مؤكد، لم يُعدّل القفل."
            )
        }

        val dist = SakinahUsageMonitor.distanceMeters(latitude, longitude, geofence.latitude, geofence.longitude)
        val entryRadius = geofence.radiusMeters + min(acc.toDouble() * 0.35, 25.0)
        val exitRadius = geofence.radiusMeters + maxOf(25.0, min(acc.toDouble() * 0.65, 50.0))

        val candidateState: String? = when {
            dist <= entryRadius -> "INSIDE"
            dist > exitRadius -> "OUTSIDE"
            else -> null // Inside hysteresis band — uncertain
        }

        if (candidateState == null) {
            return GeofenceEvalResult(
                outcome = GeofenceEvalOutcome.UNCERTAIN_LOCATION,
                distanceMeters = dist,
                updatedGeofence = geofence.copy(pendingState = "UNKNOWN", pendingCount = 0, lastFixMillis = nowMillis),
                logDetails = "المسافة (${dist.toInt()}م) قريبة من حد النطاق (${geofence.radiusMeters.toInt()}م) — بانتظار قراءة أوضح."
            )
        }

        val candidateInside = candidateState == "INSIDE"
        if (candidateInside == geofence.lastConfirmedInside) {
            return GeofenceEvalResult(
                outcome = if (candidateInside) GeofenceEvalOutcome.REMAINING_INSIDE else GeofenceEvalOutcome.REMAINING_OUTSIDE,
                distanceMeters = dist,
                updatedGeofence = geofence.copy(pendingState = "UNKNOWN", pendingCount = 0, lastFixMillis = nowMillis),
                logDetails = "ثبات داخل=${candidateInside} (المسافة: ${dist.toInt()}م)"
            )
        }

        // Require consecutive readings in the same new state before confirming transition
        val newPendingCount = if (geofence.pendingState == candidateState) geofence.pendingCount + 1 else 1
        if (newPendingCount < REQUIRED_CONSECUTIVE_READINGS) {
            return GeofenceEvalResult(
                outcome = GeofenceEvalOutcome.UNCERTAIN_LOCATION,
                distanceMeters = dist,
                updatedGeofence = geofence.copy(
                    pendingState = candidateState,
                    pendingCount = newPendingCount,
                    lastFixMillis = nowMillis
                ),
                logDetails = "قراءة أولى محتملة (${if (candidateInside) "دخول" else "خروج"}، ${dist.toInt()}م) — بانتظار التأكيد."
            )
        }

        return GeofenceEvalResult(
            outcome = if (candidateInside) GeofenceEvalOutcome.CONFIRMED_ENTRY else GeofenceEvalOutcome.CONFIRMED_EXIT,
            distanceMeters = dist,
            updatedGeofence = geofence.copy(
                lastConfirmedInside = candidateInside,
                pendingState = "UNKNOWN",
                pendingCount = 0,
                lastFixMillis = nowMillis
            ),
            logDetails = "تم التأكيد: المسافة ${dist.toInt()}م / النطاق ${geofence.radiusMeters.toInt()}م (دقة ${acc.toInt()}م)"
        )
    }
}

/**
 * Independent geofence registration & evaluation manager for Sakinah.
 * Completely independent from automatic Smart City Updates.
 */
object SakinahGeofenceManager {
    private const val ACTION_GEOFENCE_EVENT = "com.mawaqeet.app.ACTION_SAKINAH_GEOFENCE"
    private const val EXTRA_GEOFENCE_ID = "geofence_id"
    private const val REQ_CODE_BASE = 75_000

    @SuppressLint("MissingPermission")
    suspend fun reconcileGeofences(context: Context) {
        val app = context.applicationContext as? MawaqeetApp ?: return
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return
        val geofences = app.container.database.sakinahDao().observeGeofences().first()
        val hasPerm = SakinahPermissionHelper.hasForegroundLocation(context)

        geofences.forEach { g ->
            val pi = buildPendingIntent(context, g.id)
            runCatching { lm.removeProximityAlert(pi) }
            if (hasPerm && g.isEnabled) {
                runCatching {
                    lm.addProximityAlert(
                        g.latitude,
                        g.longitude,
                        g.radiusMeters.toFloat().coerceAtLeast(50f),
                        -1L,
                        pi
                    )
                }
            }
        }
    }

    /** Evaluates a location update using multi-reading hysteresis & accuracy checks. */
    suspend fun evaluateLocation(context: Context, location: Location?) {
        val app = context.applicationContext as? MawaqeetApp ?: return
        val db = app.container.database
        val dao = db.sakinahDao()
        val now = System.currentTimeMillis()
        dao.purgeOldGeofenceLogs(now - 7L * 86_400_000L)

        val permGranted = SakinahPermissionHelper.hasForegroundLocation(context)
        val providerEnabled = SakinahPermissionHelper.isLocationEnabled(context)

        val geofences = dao.observeGeofences().first()
        geofences.filter { it.isEnabled }.forEach { g ->
            val eval = GeoLocationStateEngine.evaluate(
                geofence = g,
                latitude = location?.latitude,
                longitude = location?.longitude,
                accuracyMeters = location?.takeIf { it.hasAccuracy() }?.accuracy,
                fixTimestampMillis = location?.time?.takeIf { it > 0L },
                nowMillis = now,
                providerAvailable = providerEnabled,
                permissionGranted = permGranted
            )
            dao.upsertGeofence(eval.updatedGeofence)
            when (eval.outcome) {
                GeofenceEvalOutcome.CONFIRMED_ENTRY -> {
                    dao.insertGeofenceLog(
                        SakinahGeofenceLogEntity(
                            geofenceId = g.id,
                            geofenceName = g.name,
                            eventType = "ENTER",
                            details = eval.logDetails,
                            timestampMillis = now
                        )
                    )
                    handleTransition(context, db, eval.updatedGeofence, true, now)
                }
                GeofenceEvalOutcome.CONFIRMED_EXIT -> {
                    dao.insertGeofenceLog(
                        SakinahGeofenceLogEntity(
                            geofenceId = g.id,
                            geofenceName = g.name,
                            eventType = "EXIT",
                            details = eval.logDetails,
                            timestampMillis = now
                        )
                    )
                    handleTransition(context, db, eval.updatedGeofence, false, now)
                }
                GeofenceEvalOutcome.UNCERTAIN_LOCATION -> {
                    dao.insertGeofenceLog(
                        SakinahGeofenceLogEntity(
                            geofenceId = g.id,
                            geofenceName = g.name,
                            eventType = "UNCERTAIN_GPS",
                            details = eval.logDetails,
                            timestampMillis = now
                        )
                    )
                }
                GeofenceEvalOutcome.UNAVAILABLE_LOCATION -> {
                    dao.insertGeofenceLog(
                        SakinahGeofenceLogEntity(
                            geofenceId = g.id,
                            geofenceName = g.name,
                            eventType = "UNAVAILABLE_GPS",
                            details = eval.logDetails,
                            timestampMillis = now
                        )
                    )
                }
                GeofenceEvalOutcome.REMAINING_INSIDE, GeofenceEvalOutcome.REMAINING_OUTSIDE -> Unit
            }
        }
    }

    internal suspend fun handleTransition(
        context: Context,
        db: MawaqeetDatabase,
        geofence: SakinahGeofenceEntity,
        entered: Boolean,
        nowMillis: Long
    ) {
        val dao = db.sakinahDao()
        val matchesTrigger = (entered && geofence.triggerType == "ENTER") ||
            (!entered && geofence.triggerType == "EXIT")
        val matchesAnchor = (entered && geofence.extensionAnchor == "ON_ENTER") ||
            (!entered && geofence.extensionAnchor == "ON_EXIT")

        if ((matchesTrigger || matchesAnchor) && geofence.extensionMinutes > 0) {
            dao.upsertSession(
                SakinahActiveSessionEntity(
                    title = "نطاق: ${geofence.name}",
                    sourceType = "GEOFENCE",
                    mode = geofence.mode,
                    startEpochMillis = nowMillis,
                    endEpochMillis = nowMillis + geofence.extensionMinutes * 60_000L,
                    isActive = true,
                    blockedPackagesCsv = geofence.blockedPackagesCsv,
                    allowedPackagesCsv = geofence.allowedPackagesCsv
                )
            )
            SakinahGuardService.ensureRunning(context)
            dao.insertGeofenceLog(
                SakinahGeofenceLogEntity(
                    geofenceId = geofence.id,
                    geofenceName = geofence.name,
                    eventType = "EXTENSION_STARTED",
                    details = "مدة الجلسة: ${geofence.extensionMinutes} دقيقة",
                    timestampMillis = nowMillis
                )
            )
        }
    }

    private fun buildPendingIntent(context: Context, geofenceId: Long): PendingIntent {
        val intent = Intent(context, SakinahGeofenceReceiver::class.java).apply {
            action = ACTION_GEOFENCE_EVENT
            putExtra(EXTRA_GEOFENCE_ID, geofenceId)
        }
        return PendingIntent.getBroadcast(
            context,
            REQ_CODE_BASE + geofenceId.toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        )
    }
}

class SakinahGeofenceReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val geofenceId = intent.getLongExtra("geofence_id", -1L)
        if (geofenceId <= 0L) return
        val entering = intent.getBooleanExtra(LocationManager.KEY_PROXIMITY_ENTERING, false)
        val pending = goAsync()
        val app = context.applicationContext as? MawaqeetApp
        if (app == null) {
            pending.finish()
            return
        }
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = app.container.database
                val dao = db.sakinahDao()
                val g = dao.observeGeofences().first().firstOrNull { it.id == geofenceId } ?: return@launch
                if (!g.isEnabled) return@launch
                val now = System.currentTimeMillis()
                dao.purgeOldGeofenceLogs(now - 7L * 86_400_000L)
                // Always verify proximity intent against current GPS fix when available so a single stale OS alert never flaps state
                val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
                val bestFix = if (SakinahPermissionHelper.hasForegroundLocation(context)) {
                    runCatching {
                        @Suppress("MissingPermission")
                        listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
                            .mapNotNull { p -> runCatching { lm?.getLastKnownLocation(p) }.getOrNull() }
                            .minByOrNull { it.accuracy }
                    }.getOrNull()
                } else null

                if (bestFix != null && now - bestFix.time <= GeoLocationStateEngine.MAX_FIX_AGE_MILLIS) {
                    SakinahGeofenceManager.evaluateLocation(context, bestFix)
                } else {
                    dao.upsertGeofence(g.copy(lastConfirmedInside = entering, pendingState = "UNKNOWN", pendingCount = 0, lastFixMillis = now))
                    dao.insertGeofenceLog(
                        SakinahGeofenceLogEntity(
                            geofenceId = g.id,
                            geofenceName = g.name,
                            eventType = if (entering) "ENTER" else "EXIT",
                            details = "حدث نطاق جغرافي مؤكد من النظام",
                            timestampMillis = now
                        )
                    )
                    SakinahGeofenceManager.handleTransition(context, db, g.copy(lastConfirmedInside = entering), entering, now)
                }
            } finally {
                pending.finish()
            }
        }
    }
}
