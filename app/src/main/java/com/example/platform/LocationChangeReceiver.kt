package com.example.platform

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.util.Log
import com.example.MawaqeetApp
import com.example.data.local.GeoNamesImporter
import com.example.domain.location.OfflineTimeZoneResolver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.ZoneId

/**
 * Receives low-power LocationManager PendingIntent updates and applies meaningful city/timezone
 * transitions locally. Precise coordinates never leave the device.
 */
class LocationChangeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val location = if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(LocationManager.KEY_LOCATION_CHANGED, Location::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra<Location>(LocationManager.KEY_LOCATION_CHANGED)
        } ?: return

        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                LocationUpdateProcessor.process(context.applicationContext, location)
            } catch (error: Exception) {
                Log.e(TAG, "Could not process background city update.", error)
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        private const val TAG = "MawaqeetLocation"
    }
}

internal object LocationUpdateProcessor {
    private const val TAG = "MawaqeetLocation"
    private const val MAX_LOCATION_AGE_MS = 2L * 60L * 60L * 1_000L
    private const val MAX_ACCURACY_METERS = 20_000f

    fun enqueue(context: Context, location: Location) {
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            runCatching { process(context, location) }
                .onFailure { Log.e(TAG, "Could not process foreground location refresh.", it) }
        }
    }

    suspend fun process(context: Context, location: Location) {
        val app = context.applicationContext as? MawaqeetApp ?: return
        if (!location.latitude.isFinite() || location.latitude !in -90.0..90.0 ||
            !location.longitude.isFinite()
        ) return

        val ageMillis = System.currentTimeMillis() - location.time
        if (ageMillis < -60_000L || ageMillis > MAX_LOCATION_AGE_MS) return
        if (location.hasAccuracy() && location.accuracy > MAX_ACCURACY_METERS) return

        // Do not perform a multi-minute allCountries import inside a timed Android broadcast.
        // Startup import runs independently; a later location event retries if it is not ready.
        if (!GeoNamesImporter.isReady.value) return

        val repository = app.container.repository
        val current = repository.getSettingsOnce()
        if (!current.gpsEnabled || !current.autoCityUpdateEnabled || current.locationPinned) return

        val nearest = app.container.extendedRepository.findNearestGeoPlace(
            location.latitude,
            location.longitude
        ) ?: return

        val resolvedZone = runCatching {
            OfflineTimeZoneResolver.resolve(location.latitude, location.longitude)
        }.getOrNull()
        val fallbackZone = runCatching { ZoneId.of(nearest.timeZoneId).id }.getOrNull()
        val timezone = resolvedZone ?: fallbackZone ?: current.timeZoneId

        val cityChanged = nearest.geoNameId != current.geoNameId
        val timezoneChanged = timezone != current.timeZoneId
        if (!cityChanged && !timezoneChanged) return

        repository.updateSettings { latest ->
            // Re-check the user's controls inside the atomic update. Manual pinning always wins
            // over a location callback which started before the user selected a fixed city.
            if (!latest.gpsEnabled || !latest.autoCityUpdateEnabled || latest.locationPinned) {
                latest
            } else {
                latest.copy(
                    cityNameAr = nearest.name,
                    cityNameEn = nearest.asciiName,
                    countryNameAr = nearest.countryName,
                    countryNameEn = nearest.countryName,
                    adminRegion = nearest.admin1,
                    geoNameId = nearest.geoNameId,
                    latitude = location.latitude,
                    longitude = location.longitude,
                    timeZoneId = timezone,
                    locationSelected = true,
                    locationPinned = false
                )
            }
        }

        val updated = repository.getSettingsOnce()
        if (updated.geoNameId == nearest.geoNameId &&
            updated.timeZoneId == timezone &&
            updated.gpsEnabled &&
            updated.autoCityUpdateEnabled &&
            !updated.locationPinned
        ) {
            val configs = repository.getAllPrayerConfigsOnce()
            app.container.reminderScheduler.schedulePrayerReminders(updated, configs)
            MawaqeetPrayerWidget.requestRefresh(app)
            Log.i(TAG, "Updated city and timezone after a significant move: ${nearest.displayLabel()} ($timezone).")
        }
    }
}
