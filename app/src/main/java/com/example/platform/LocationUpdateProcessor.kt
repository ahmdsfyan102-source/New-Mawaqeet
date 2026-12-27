package com.example.platform

import android.content.Context
import android.location.Location
import android.util.Log
import com.example.MawaqeetApp
import com.example.domain.location.OfflineTimeZoneResolver
import java.time.ZoneId
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Coordinates smart city updates from OS location fixes using only local GeoNames data
 * and the bundled offline timezone polygon index.
 */
object LocationUpdateProcessor {
    private const val TAG = "MawaqeetLocation"
    private const val MIN_SIGNIFICANT_MOVE_KM = 1.0

    fun enqueue(context: Context, location: Location) {
        LocationUpdateWorker.enqueue(context.applicationContext, location)
    }

    suspend fun process(context: Context, location: Location) {
        val lat = location.latitude
        val lon = location.longitude
        if (!LocationFixPolicy.isTrustedForCitySelection(location, System.currentTimeMillis())) {
            val ageMs = System.currentTimeMillis() - location.time
            val accuracy = if (location.hasAccuracy()) location.accuracy else Float.NaN
            Log.i(TAG, "Ignoring untrusted location fix: provider=${location.provider}, accuracyMeters=$accuracy, ageMs=$ageMs.")
            return
        }

        val app = context.applicationContext as? MawaqeetApp ?: return
        val repo = app.container.repository
        val extendedRepo = app.container.extendedRepository

        val current = repo.getSettingsOnce()
        if (!current.gpsEnabled || !current.autoCityUpdateEnabled || current.locationPinned) return

        val nearest = extendedRepo.findNearestGeoPlace(lat, lon)
        if (nearest == null) {
            Log.i(TAG, "No nearby GeoNames populated place found within accepted radius; keeping current location.")
            return
        }

        val resolvedZone = if (current.manualTimeZoneEnabled) {
            current.timeZoneId
        } else {
            val polygonZone = runCatching { OfflineTimeZoneResolver.resolve(lat, lon) }
                .onFailure { Log.w(TAG, "Offline timezone lookup failed; falling back to GeoNames zone.", it) }
                .getOrNull()
            val candidateZone = polygonZone
                ?: nearest.timeZoneId.takeIf { it.isNotBlank() }
                ?: current.timeZoneId
            runCatching { ZoneId.of(candidateZone).id }.getOrDefault(current.timeZoneId)
        }

        var didChange = false
        repo.updateSettings { latest ->
            if (!latest.gpsEnabled || !latest.autoCityUpdateEnabled || latest.locationPinned) {
                return@updateSettings latest
            }
            val effectiveZone = if (latest.manualTimeZoneEnabled) latest.timeZoneId else resolvedZone
            val movedKm = distanceKm(latest.latitude, latest.longitude, lat, lon)
            val isSameCity = latest.locationSelected &&
                latest.geoNameId == nearest.geoNameId &&
                latest.timeZoneId == effectiveZone &&
                movedKm < MIN_SIGNIFICANT_MOVE_KM
            if (isSameCity) return@updateSettings latest

            didChange = true
            latest.copy(
                cityNameAr = nearest.arabicName.ifBlank { nearest.name },
                cityNameEn = nearest.asciiName,
                countryNameAr = nearest.countryName,
                countryNameEn = Locale("", nearest.countryIso).getDisplayCountry(Locale.ENGLISH),
                adminRegion = nearest.admin1,
                geoNameId = nearest.geoNameId,
                latitude = lat,
                longitude = lon,
                timeZoneId = effectiveZone,
                locationSelected = true
            )
        }

        if (!didChange) return

        val updated = repo.getSettingsOnce()
        val configs = repo.getAllPrayerConfigsOnce()
        LocationTrackingManager.reconcile(app.applicationContext, updated)
        app.container.reminderScheduler.ensureNotificationChannels()
        app.container.reminderScheduler.schedulePrayerReminders(updated, configs)
        MawaqeetPrayerWidget.requestRefresh(app)
    }

    private fun distanceKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val earthRadiusKm = 6_371.0088
        val phi1 = Math.toRadians(lat1)
        val phi2 = Math.toRadians(lat2)
        val deltaPhi = Math.toRadians(lat2 - lat1)
        val deltaLambda = Math.toRadians(lon2 - lon1)
        val sinPhi = sin(deltaPhi / 2.0)
        val sinLambda = sin(deltaLambda / 2.0)
        val a = (sinPhi * sinPhi + cos(phi1) * cos(phi2) * sinLambda * sinLambda).coerceIn(0.0, 1.0)
        return earthRadiusKm * 2.0 * atan2(sqrt(a), sqrt(1.0 - a))
    }
}
