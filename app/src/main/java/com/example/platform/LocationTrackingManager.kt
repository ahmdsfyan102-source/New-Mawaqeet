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
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.data.local.AppSettingsEntity
import java.util.concurrent.atomic.AtomicBoolean

/** Structured outcome of a foreground location acquisition attempt. */
sealed class LocationAcquisitionResult {
    data class Success(val location: Location) : LocationAcquisitionResult()
    data object PermissionDenied : LocationAcquisitionResult()
    data object ServicesDisabled : LocationAcquisitionResult()
    data object Timeout : LocationAcquisitionResult()
    data object ConflictingProviders : LocationAcquisitionResult()
    data object Unavailable : LocationAcquisitionResult()

    val locationOrNull: Location? get() = (this as? Success)?.location

    fun messageAr(): String = when (this) {
        is Success -> "تم التقاط الموقع بنجاح (${location.provider ?: "GPS"}، دقة ~${location.accuracy.toInt()} م)."
        PermissionDenied -> "إذن الموقع غير ممنوح. فعّل إذن الموقع أو اختر مدينتك يدوياً."
        ServicesDisabled -> "خدمات الموقع (GPS/الشبكة) متوقفة على الجهاز. فعّلها ثم أعد المحاولة."
        Timeout -> "انتهت مهلة الحصول على إشارة موقع موثوقة. أعد المحاولة في مكان مفتوح."
        ConflictingProviders -> "تم رفض الموقع لتعارض قراءات المزوّدين. لم تتغير مدينتك الحالية."
        Unavailable -> "تعذّر الحصول على قراءة موقع موثوقة حالياً. تم الاحتفاظ بآخر موقع صالح."
    }
}

/**
 * Low-power smart city tracking using OS-throttled PendingIntent location updates.
 * Foreground detection requires ONLY foreground location permission (never background).
 * Background location permission is strictly limited to the optional background tracking feature.
 */
object LocationTrackingManager {
    private const val TAG = "MawaqeetLocation"
    private const val REQUEST_CODE = 73_921
    private const val MIN_UPDATE_INTERVAL_MS = 30L * 60L * 1_000L
    private const val MIN_UPDATE_DISTANCE_METERS = 10_000f
    private const val PROVIDER_TIMEOUT_MS = 20_000L
    private const val OVERALL_TIMEOUT_MS = 25_000L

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
     * Acquires fresh fixes from enabled providers (GPS, Network, and fresh Passive fallback)
     * without making GPS mandatory when it times out or fails while another provider returns
     * a trustworthy fix. Rejects genuinely conflicting, invalid, stale, or inaccurate fixes.
     */
    @SuppressLint("MissingPermission")
    fun requestBestConsistentLocationWithStatus(
        context: Context,
        onResult: (LocationAcquisitionResult) -> Unit
    ) {
        if (!hasForegroundPermission(context)) {
            onResult(LocationAcquisitionResult.PermissionDenied)
            return
        }
        val manager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        if (manager == null) {
            onResult(LocationAcquisitionResult.ServicesDisabled)
            return
        }
        val activeProviders = listOf(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER
        ).filter { provider ->
            runCatching { manager.isProviderEnabled(provider) }.getOrDefault(false)
        }
        if (activeProviders.isEmpty()) {
            // Check if a genuinely fresh passive cached fix exists before failing
            val freshPassive = runCatching { manager.getLastKnownLocation(LocationManager.PASSIVE_PROVIDER) }.getOrNull()
            val now = System.currentTimeMillis()
            if (freshPassive != null && LocationFixPolicy.isTrustedForCitySelection(freshPassive, now)) {
                onResult(LocationAcquisitionResult.Success(freshPassive))
                return
            }
            onResult(LocationAcquisitionResult.ServicesDisabled)
            return
        }

        val completed = AtomicBoolean(false)
        val handler = Handler(Looper.getMainLooper())
        val completedProviders = mutableSetOf<String>()
        val receivedLocations = mutableListOf<Location>()
        val cancellationSignals = mutableListOf<CancellationSignal>()
        val legacyListeners = mutableListOf<LocationListener>()

        fun finish(timedOut: Boolean) {
            if (!completed.compareAndSet(false, true)) return
            handler.removeCallbacksAndMessages(null)
            cancellationSignals.forEach { signal ->
                runCatching { signal.cancel() }
            }
            legacyListeners.forEach { listener ->
                runCatching { manager.removeUpdates(listener) }
            }

            val now = System.currentTimeMillis()
            val candidates = receivedLocations.toMutableList()
            if (candidates.none { LocationFixPolicy.isTrustedForCitySelection(it, now) }) {
                // Only use lastKnownLocation if it strictly passes freshness & accuracy policy
                (activeProviders + LocationManager.PASSIVE_PROVIDER).forEach { prov ->
                    runCatching { manager.getLastKnownLocation(prov) }.getOrNull()?.let { cached ->
                        if (LocationFixPolicy.isTrustedForCitySelection(cached, now)) {
                            candidates += cached
                        }
                    }
                }
            }

            val trustedCount = candidates.count {
                LocationFixPolicy.isTrustedForCitySelection(it, now)
            }
            // Do NOT require GPS when GPS failed/timed out and another trusted provider responded.
            val selected = LocationFixPolicy.selectConsistentFix(
                locations = candidates,
                nowMillis = now,
                requiredProvider = null
            )

            val outcome: LocationAcquisitionResult = when {
                selected != null -> {
                    Log.i(
                        TAG,
                        "Accepted location: provider=${selected.provider}, accuracyMeters=${selected.accuracy.toInt()}, trustedCount=$trustedCount"
                    )
                    LocationAcquisitionResult.Success(selected)
                }
                trustedCount > 1 -> {
                    Log.w(TAG, "Rejected conflicting location providers (trustedCount=$trustedCount).")
                    LocationAcquisitionResult.ConflictingProviders
                }
                timedOut -> {
                    Log.i(TAG, "Location acquisition timed out without a trusted fix.")
                    LocationAcquisitionResult.Timeout
                }
                else -> {
                    Log.i(TAG, "No fresh trusted location fix received from enabled providers.")
                    LocationAcquisitionResult.Unavailable
                }
            }
            runCatching { onResult(outcome) }
                .onFailure { Log.e(TAG, "Location result callback failed.", it) }
        }

        fun finishProvider(provider: String, location: Location?) {
            if (completed.get()) return
            val allFinished = synchronized(completedProviders) {
                if (!completedProviders.add(provider)) {
                    false
                } else {
                    if (location != null) receivedLocations += location
                    completedProviders.size == activeProviders.size
                }
            }
            if (allFinished) finish(timedOut = false)
        }

        handler.postDelayed({ finish(timedOut = true) }, OVERALL_TIMEOUT_MS)

        activeProviders.forEach { provider ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val signal = CancellationSignal()
                cancellationSignals += signal
                try {
                    manager.getCurrentLocation(provider, signal, context.mainExecutor) { location ->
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
                    manager.requestLocationUpdates(provider, 0L, 0f, listener, Looper.getMainLooper())
                    handler.postDelayed(providerTimeout, PROVIDER_TIMEOUT_MS)
                } catch (error: Exception) {
                    handler.removeCallbacks(providerTimeout)
                    Log.w(TAG, "Fresh location request failed for $provider.", error)
                    finishProvider(provider, null)
                }
            }
        }
    }

    /** Convenience wrapper preserving the nullable callback contract. */
    fun requestBestConsistentLocation(context: Context, onResult: (Location?) -> Unit) {
        requestBestConsistentLocationWithStatus(context) { result ->
            onResult(result.locationOrNull)
        }
    }

    /** Foreground refresh usable with foreground permission alone (no background permission required). */
    fun requestForegroundRefresh(
        context: Context,
        onFinished: ((LocationAcquisitionResult, LocationProcessResult?) -> Unit)? = null
    ) {
        val appContext = context.applicationContext
        requestBestConsistentLocationWithStatus(appContext) { result ->
            val loc = result.locationOrNull
            if (loc != null) {
                LocationUpdateProcessor.enqueue(appContext, loc, foregroundRefresh = true)
            }
            onFinished?.invoke(result, null)
        }
    }
}
