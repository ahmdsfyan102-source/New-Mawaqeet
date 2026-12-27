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
import android.os.SystemClock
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
    private const val CURRENT_LOCATION_TIMEOUT_MS = 10_000L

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
        // LocationManager must add location extras to this PendingIntent. It therefore
        // needs to be mutable on Android 12+, while the explicit receiver keeps it scoped.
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

    /** Gets one fresh fix when the app is in the foreground. */
    @SuppressLint("MissingPermission")
    fun requestForegroundRefresh(context: Context) {
        if (!hasForegroundPermission(context)) return
        val manager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return
        // Request the higher-precision provider first. A bad GPS fix is rejected and
        // falls through to network rather than being accepted simply because it arrived first.
        val providers = listOf(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER
        ).filter { provider ->
            runCatching { manager.isProviderEnabled(provider) }.getOrDefault(false)
        }
        if (providers.isEmpty()) return

        val completed = AtomicBoolean(false)
        val mainHandler = Handler(Looper.getMainLooper())

        fun deliver(location: Location?): Boolean {
            if (location == null ||
                !LocationFixPolicy.isTrustedForCitySelection(location, System.currentTimeMillis())) return false
            if (!completed.compareAndSet(false, true)) return false
            mainHandler.removeCallbacksAndMessages(null)
            LocationUpdateProcessor.enqueue(context.applicationContext, location)
            return true
        }

        // LocationManager.getCurrentLocation is available from API 30 (Android 11). Android 10 (API 29)
        // uses a one-shot listener with an explicit timeout instead.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            fun requestNext(index: Int) {
                if (index >= providers.size || completed.get()) return
                val provider = providers[index]
                val providerCompleted = AtomicBoolean(false)
                try {
                    manager.getCurrentLocation(provider, null, context.mainExecutor) { location ->
                        if (!providerCompleted.compareAndSet(false, true)) return@getCurrentLocation
                        if (!deliver(location)) requestNext(index + 1)
                    }
                    mainHandler.postDelayed({
                        if (providerCompleted.compareAndSet(false, true)) requestNext(index + 1)
                    }, CURRENT_LOCATION_TIMEOUT_MS)
                } catch (error: Exception) {
                    Log.w(TAG, "Fresh location request failed for $provider.", error)
                    requestNext(index + 1)
                }
            }
            requestNext(0)
        } else {
            requestApi29Or30SingleUpdate(manager, providers, context, ::deliver)
        }
    }

    @SuppressLint("MissingPermission")
    private fun requestApi29Or30SingleUpdate(
        manager: LocationManager,
        providers: List<String>,
        context: Context,
        deliver: (Location?) -> Boolean
    ) {
        val handler = Handler(Looper.getMainLooper())
        var providerIndex = 0

        fun requestNext() {
            if (providerIndex >= providers.size) {
                deliver(null)
                return
            }
            val provider = providers[providerIndex++]
            val finished = AtomicBoolean(false)
            lateinit var listener: LocationListener

            fun finish(location: Location?) {
                if (!finished.compareAndSet(false, true)) return
                runCatching { manager.removeUpdates(listener) }
                handler.removeCallbacksAndMessages(listener)
                if (!deliver(location)) requestNext()
            }

            listener = object : LocationListener {
                override fun onLocationChanged(location: Location) = finish(location)
                @Deprecated("Deprecated by Android")
                override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
                override fun onProviderEnabled(provider: String) = Unit
                override fun onProviderDisabled(provider: String) = finish(null)
            }

            try {
                manager.requestSingleUpdate(provider, listener, Looper.getMainLooper())
                handler.postAtTime(
                    { finish(null) },
                    listener,
                    SystemClock.uptimeMillis() + CURRENT_LOCATION_TIMEOUT_MS
                )
            } catch (error: Exception) {
                Log.w(TAG, "Fresh location request failed for $provider.", error)
                finish(null)
            }
        }
        requestNext()
    }
}
