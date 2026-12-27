package com.example.platform

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.location.Location
import android.location.LocationManager
import com.example.MawaqeetApp
import com.example.data.local.SakinahActiveSessionEntity
import com.example.data.local.SakinahGeofenceEntity
import com.example.data.local.SakinahGeofenceLogEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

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

    /** Evaluates current location against all enabled geofences using Haversine distance. */
    suspend fun evaluateLocation(context: Context, location: Location) {
        val app = context.applicationContext as? MawaqeetApp ?: return
        val db = app.container.database
        val dao = db.sakinahDao()
        val now = System.currentTimeMillis()
        dao.purgeOldGeofenceLogs(now - 7L * 86_400_000L)

        // Skip very inaccurate GPS fixes to avoid false geofence transitions
        if (location.hasAccuracy() && location.accuracy > 150f) {
            val active = dao.observeGeofences().first().filter { it.isEnabled }
            active.firstOrNull()?.let { g ->
                dao.insertGeofenceLog(
                    SakinahGeofenceLogEntity(
                        geofenceId = g.id,
                        geofenceName = g.name,
                        eventType = "UNCERTAIN_GPS",
                        details = "دقة الإشارة ضعيفة (${location.accuracy.toInt()}م) — تم تجاهل التبديل.",
                        timestampMillis = now
                    )
                )
            }
            return
        }

        val geofences = dao.observeGeofences().first()
        geofences.filter { it.isEnabled }.forEach { g ->
            val dist = SakinahUsageMonitor.distanceMeters(location.latitude, location.longitude, g.latitude, g.longitude)
            val insideNow = dist <= g.radiusMeters
            if (insideNow != g.lastConfirmedInside) {
                dao.upsertGeofence(g.copy(lastConfirmedInside = insideNow))
                val evType = if (insideNow) "ENTER" else "EXIT"
                dao.insertGeofenceLog(
                    SakinahGeofenceLogEntity(
                        geofenceId = g.id,
                        geofenceName = g.name,
                        eventType = evType,
                        details = "المسافة: ${dist.toInt()}م / النطاق: ${g.radiusMeters.toInt()}م",
                        timestampMillis = now
                    )
                )
                handleTransition(db, g, insideNow, now)
            }
        }
    }

    private suspend fun handleTransition(
        db: com.example.data.local.MawaqeetDatabase,
        geofence: SakinahGeofenceEntity,
        entered: Boolean,
        nowMillis: Long
    ) {
        val dao = db.sakinahDao()
        val matchesAnchor = (entered && geofence.extensionAnchor == "ON_ENTER") ||
            (!entered && geofence.extensionAnchor == "ON_EXIT")
        if (matchesAnchor && geofence.extensionMinutes > 0) {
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
            dao.insertGeofenceLog(
                SakinahGeofenceLogEntity(
                    geofenceId = geofence.id,
                    geofenceName = geofence.name,
                    eventType = "EXTENSION_STARTED",
                    details = "مدة إضافية: ${geofence.extensionMinutes} دقيقة",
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
                val dao = app.container.database.sakinahDao()
                val g = dao.observeGeofences().first().firstOrNull { it.id == geofenceId } ?: return@launch
                if (!g.isEnabled) return@launch
                val now = System.currentTimeMillis()
                dao.purgeOldGeofenceLogs(now - 7L * 86_400_000L)
                dao.upsertGeofence(g.copy(lastConfirmedInside = entering))
                dao.insertGeofenceLog(
                    SakinahGeofenceLogEntity(
                        geofenceId = g.id,
                        geofenceName = g.name,
                        eventType = if (entering) "ENTER" else "EXIT",
                        details = "حدث نطاق جغرافي من النظام",
                        timestampMillis = now
                    )
                )
            } finally {
                pending.finish()
            }
        }
    }
}
