package com.example.platform

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.data.local.AppSettingsEntity
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Low-power smart city tracking using OS-throttled PendingIntent location updates.
 * This is not a permanently-running high-frequency GPS foreground service.
 */
object LocationTrackingManager {
    private const val TAG = "MawaqeetLocation"
    private const val REQUEST_CODE = 73_921
    private const val MIN_UPDATE_INTERVAL_MS = 30L * 60L * 1_000L
    private const val MIN_UPDATE_DISTANCE_METERS = 10_000f
    private const val PROVIDER_TIMEOUT_MS = 10_000L
    private const val OVERALL_TIMEOUT_MS = 12_000L

    fun hasForegroundPermission(context: Context): Boolean {
        val coarse = ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val fine = ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return coarse || fine
    }

    fun hasBackgroundPermission(context: Context): Boolean {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
            ContextCompat.checkSelfPermission(
                context, Manifest.permission.ACCESS_BACKGROUND_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
    }

    private fun updatePendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, LocationChangeReceiver::class.java).apply {
            action = "com.mawaqeet.app.ACTION_SMART_CITY_LOCATION"
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) PendingIntent.FLAG_MUTABLE else 0
        return PendingIntent.getBroadcast(context, REQUEST_CODE, intent, flags)
    }

    @SuppressLint("MissingPermission")
    fun reconcile(context: Context, settings: AppSettingsEntity) {
        val manager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return
        val pendingIntent = updatePendingIntent(context)

        runCatching { manager.removeUpdates(pendingIntent) }
            .onFailure { Log.w(TAG, "Could not remove the previous background location subscription.", it) }

        val shouldTrack = settings.gpsEnabled &&
            settings.autoCityUpdateEnabled &&
            !settings.locationPinned &&
            hasForegroundPermission(context) &&
            hasBackgroundPermission(context)
        if (!shouldTrack) return

        val providers = listOf(
            LocationManager.NETWORK_PROVIDER,
            LocationManager.PASSIVE_PROVIDER
        ).filter { provider ->
            runCatching { manager.isProviderEnabled(provider) }.getOrDefault(false)
        }

        if (providers.isEmpty()) {
            Log.i(TAG, "Smart city tracking is enabled, but no suitable provider is active.")
            return
        }

        var registered = false
        providers.forEach { provider ->
            runCatching {
                manager.requestLocationUpdates(
                    provider,
                    MIN_UPDATE_INTERVAL_MS,
                    MIN_UPDATE_DISTANCE_METERS,
                    pendingIntent
                )
                registered = true
            }.onFailure {
                Log.w(TAG, "Could not register background updates for $provider.", it)
            }
        }
        if (!registered) Log.w(TAG, "No background location provider could be registered.")
    }

    /**
     * Obtains fresh fixes from every enabled foreground provider and validates agreement
     * before returning a location that is allowed to rename the selected city.
     *
     * A single trusted provider is accepted. When GPS and network both respond but disagree
     * by more than the uncertainty allowance, the result is rejected rather than guessing.
     */
    @SuppressLint("MissingPermission")
    fun requestBestConsistentLocation(context: Context, onResult: (Location?) -> Unit) {
        if (!hasForegroundPermission(context)) {
            onResult(null)
            return
        }
        val manager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        if (manager == null) {
            onResult(null)
            return
        }
        val providers = listOf(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER
        ).filter { provider ->
            runCatching { manager.isProviderEnabled(provider) }.getOrDefault(false)
        }
        if (providers.isEmpty()) {
            onResult(null)
            return
        }

        val completed = AtomicBoolean(false)
        val handler = Handler(Looper.getMainLooper())
        val completedProviders = mutableSetOf<String>()
        val receivedLocations = mutableListOf<Location>()
        val legacyListeners = mutableListOf<LocationListener>()

        fun finish() {
            if (!completed.compareAndSet(false, true)) return
            handler.removeCallbacksAndMessages(null)
            legacyListeners.forEach { listener ->
                runCatching { manager.removeUpdates(listener) }
            }

            val now = System.currentTimeMillis()
            val trustedCount = receivedLocations.count {
                LocationFixPolicy.isTrustedForCitySelection(it, now)
            }
            val requiredProvider = LocationManager.GPS_PROVIDER.takeIf { it in providers }
            val selected = LocationFixPolicy.selectConsistentFix(
                receivedLocations,
                now,
                requiredProvider = requiredProvider
            )
            if (selected == null && trustedCount > 1) {
                Log.w(
                    TAG,
                    "Rejected conflicting location providers: " +
                        receivedLocations.joinToString { location ->
                            "${location.provider}@${location.latitude},${location.longitude}" +
                                " accuracy=${location.accuracy}m time=${location.time}"
                        }
                )
            } else if (selected != null) {
                Log.i(
                    TAG,
                    "Accepted consistent location: provider=${selected.provider}, " +
                        "lat=${selected.latitude}, lon=${selected.longitude}, " +
                        "accuracyMeters=${selected.accuracy}, time=${selected.time}, " +
                        "trustedProviderCount=$trustedCount"
                )
            } else {
                Log.i(TAG, "No fresh trusted location fix was received from enabled providers.")
            }
            runCatching { onResult(selected) }
                .onFailure { Log.e(TAG, "Location result callback failed.", it) }
        }

        fun finishProvider(provider: String, location: Location?) {
            if (completed.get()) return
            val allFinished = synchronized(completedProviders) {
                if (!completedProviders.add(provider)) {
                    false
                } else {
                    if (location != null) receivedLocations += location
                    completedProviders.size == providers.size
                }
            }
            if (allFinished) finish()
        }

        handler.postDelayed({ finish() }, OVERALL_TIMEOUT_MS)

        providers.forEach { provider ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                try {
                    manager.getCurrentLocation(provider, null, context.mainExecutor) { location ->
                        finishProvider(provider, location)
                    }
                } catch (error: Exception) {
                    Log.w(TAG, "Fresh location request failed for $provider.", error)
                    finishProvider(provider, null)
                }
            } else {
                lateinit var listener: LocationListener
                val providerTimeout = Runnable { finishProvider(provider, null) }
                listener = object : LocationListener {
                    override fun onLocationChanged(location: Location) {
                        handler.removeCallbacks(providerTimeout)
                        finishProvider(provider, location)
                    }

                    @Deprecated("Deprecated by Android")
                    override fun onStatusChanged(providerName: String?, status: Int, extras: Bundle?) = Unit

                    override fun onProviderEnabled(providerName: String) = Unit

                    override fun onProviderDisabled(providerName: String) {
                        handler.removeCallbacks(providerTimeout)
                        finishProvider(provider, null)
                    }
                }
                legacyListeners += listener
                try {
                    manager.requestSingleUpdate(provider, listener, Looper.getMainLooper())
                    handler.postDelayed(providerTimeout, PROVIDER_TIMEOUT_MS)
                } catch (error: Exception) {
                    handler.removeCallbacks(providerTimeout)
                    Log.w(TAG, "Fresh location request failed for $provider.", error)
                    finishProvider(provider, null)
                }
            }
        }
    }

    /** Same provider validation is used by both the onboarding button and automatic refresh. */
    fun requestForegroundRefresh(context: Context) {
        requestBestConsistentLocation(context) { location ->
            if (location != null) {
                LocationUpdateProcessor.enqueue(context.applicationContext, location)
            }
        }
    }
}
