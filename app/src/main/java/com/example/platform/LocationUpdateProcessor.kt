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

sealed class LocationProcessResult {
    data class UpdatedCity(val cityName: String, val timeZoneId: String) : LocationProcessResult()
    data class UpdatedCoordinatesOnly(val timeZoneId: String) : LocationProcessResult()
    data object Unchanged : LocationProcessResult()
    data object IgnoredUntrusted : LocationProcessResult()
    data object IgnoredDisabledOrPinned : LocationProcessResult()
}

/**
 * Coordinates smart city updates from OS location fixes using only local GeoNames data
 * and the bundled offline timezone polygon index.
 *
 * Accepts valid coordinates even when no nearby GeoNames populated place is found
 * (without assigning an incorrect city name), preserves pinned locations and manual time zones,
 * and avoids logging raw precise coordinates.
 */
object LocationUpdateProcessor {
    private const val TAG = "MawaqeetLocation"
    private const val MIN_SIGNIFICANT_MOVE_KM = 1.0

    fun enqueue(context: Context, location: Location, foregroundRefresh: Boolean = false) {
        LocationUpdateWorker.enqueue(context.applicationContext, location, foregroundRefresh)
    }

    suspend fun process(
        context: Context,
        location: Location,
        foregroundRefresh: Boolean = false
    ): LocationProcessResult {
        val lat = location.latitude
        val lon = location.longitude
        val now = System.currentTimeMillis()
        if (!LocationFixPolicy.isTrustedForCitySelection(location, now)) {
            val ageMs = now - location.time
            val accuracy = if (location.hasAccuracy()) location.accuracy else Float.NaN
            Log.i(TAG, "Ignoring untrusted location fix: provider=${location.provider}, accuracyMeters=$accuracy, ageMs=$ageMs.")
            return LocationProcessResult.IgnoredUntrusted
        }

        val app = context.applicationContext as? MawaqeetApp ?: return LocationProcessResult.IgnoredDisabledOrPinned
        val repo = app.container.repository
        val extendedRepo = app.container.extendedRepository

        val current = repo.getSettingsOnce()
        // Foreground refresh requires only gpsEnabled && !locationPinned.
        // Background smart-city updates additionally require autoCityUpdateEnabled.
        if (!current.gpsEnabled || current.locationPinned || (!foregroundRefresh && !current.autoCityUpdateEnabled)) {
            return LocationProcessResult.IgnoredDisabledOrPinned
        }

        val nearest = runCatching { extendedRepo.findNearestGeoPlace(lat, lon) }.getOrNull()

        val resolvedZone = if (current.manualTimeZoneEnabled) {
            current.timeZoneId
        } else {
            val polygonZone = runCatching { OfflineTimeZoneResolver.resolve(lat, lon) }
                .onFailure { Log.w(TAG, "Offline timezone lookup failed; falling back to GeoNames/current zone.", it) }
                .getOrNull()
            val candidateZone = polygonZone
                ?: nearest?.timeZoneId?.takeIf { it.isNotBlank() }
                ?: current.timeZoneId
            runCatching { ZoneId.of(candidateZone).id }.getOrDefault(current.timeZoneId)
        }

        var didChange = false
        var finalZone = resolvedZone
        repo.updateSettings { latest ->
            if (!latest.gpsEnabled || latest.locationPinned || (!foregroundRefresh && !latest.autoCityUpdateEnabled)) {
                return@updateSettings latest
            }
            val effectiveZone = if (latest.manualTimeZoneEnabled) latest.timeZoneId else resolvedZone
            finalZone = effectiveZone
            val movedKm = distanceKm(latest.latitude, latest.longitude, lat, lon)
            val isSameCity = if (nearest != null) {
                latest.locationSelected &&
                    latest.geoNameId == nearest.geoNameId &&
                    latest.timeZoneId == effectiveZone &&
                    movedKm < MIN_SIGNIFICANT_MOVE_KM
            } else {
                latest.locationSelected &&
                    latest.geoNameId == 0L &&
                    latest.timeZoneId == effectiveZone &&
                    movedKm < MIN_SIGNIFICANT_MOVE_KM
            }
            if (isSameCity) return@updateSettings latest

            didChange = true
            if (nearest != null) {
                latest.copy(
                    cityNameAr = nearest.arabicName.ifBlank { nearest.name },
                    cityNameEn = nearest.asciiName,
                    countryNameAr = nearest.countryName,
                    countryNameEn = Locale.Builder().setRegion(nearest.countryIso).build().getDisplayCountry(Locale.ENGLISH),
                    adminRegion = nearest.admin1,
                    geoNameId = nearest.geoNameId,
                    latitude = lat,
                    longitude = lon,
                    timeZoneId = effectiveZone,
                    locationSelected = true
                )
            } else {
                // Valid coordinate fix with no nearby GeoNames record: save coordinates & timezone
                // without assigning an incorrect city name.
                latest.copy(
                    cityNameAr = "موقع محدد بالإحداثيات",
                    cityNameEn = "GPS Coordinates",
                    countryNameAr = "",
                    countryNameEn = "",
                    adminRegion = "",
                    geoNameId = 0L,
                    latitude = lat,
                    longitude = lon,
                    timeZoneId = effectiveZone,
                    locationSelected = true
                )
            }
        }

        if (!didChange) return LocationProcessResult.Unchanged

        val updated = repo.getSettingsOnce()
        val configs = repo.getAllPrayerConfigsOnce()
        LocationTrackingManager.reconcile(app.applicationContext, updated)
        app.container.reminderScheduler.ensureNotificationChannels()
        app.container.reminderScheduler.schedulePrayerReminders(updated, configs)
        runCatching { PrayerCountdownNotifier.update(app.applicationContext, updated, configs) }
        MawaqeetPrayerWidget.requestRefresh(app)

        return if (nearest != null) {
            LocationProcessResult.UpdatedCity(
                cityName = nearest.arabicName.ifBlank { nearest.name },
                timeZoneId = finalZone
            )
        } else {
            Log.i(TAG, "Accepted valid coordinates with no nearby GeoNames city match; kept neutral coordinate label.")
            LocationProcessResult.UpdatedCoordinatesOnly(finalZone)
        }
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
