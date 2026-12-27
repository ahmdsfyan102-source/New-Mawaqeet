package com.example.platform

import android.location.Location

/** Rejects stale or low-quality fixes before they can change the selected city. */
internal object LocationFixPolicy {
    const val MAX_AGE_MS = 120_000L
    const val MAX_FUTURE_SKEW_MS = 10_000L
    const val MAX_ACCURACY_METERS = 500f
    const val MAX_CITY_ACCURACY_METERS = 250f

    fun isTrusted(location: Location, nowMillis: Long): Boolean {
        if (!location.latitude.isFinite() || location.latitude !in -90.0..90.0) return false
        if (!location.longitude.isFinite() || location.longitude !in -180.0..180.0) return false
        if (!location.hasAccuracy()) return false
        val accuracy = location.accuracy
        if (!accuracy.isFinite() || accuracy <= 0f || accuracy > MAX_ACCURACY_METERS) return false
        val age = nowMillis - location.time
        return age >= -MAX_FUTURE_SKEW_MS && age <= MAX_AGE_MS
    }

    /** City selection is stricter than generic location acceptance: uncertain fixes must never rename the city. */
    fun isTrustedForCitySelection(location: Location, nowMillis: Long): Boolean =
        isTrusted(location, nowMillis) &&
            location.hasAccuracy() &&
            location.accuracy <= MAX_CITY_ACCURACY_METERS
}

/**
 * Prefers a nearby GeoNames administrative centre when it is genuinely close to
 * the closest populated place. Otherwise, preserves the geographically nearest
 * village/hamlet instead of forcing a distant city.
 */
internal object GeoPlaceSelectionPolicy {
    fun <T> choose(
        candidates: List<T>,
        distanceKm: (T) -> Double,
        featureCode: (T) -> String,
        population: (T) -> Long
    ): T? {
        val valid = candidates.mapNotNull { place ->
            val distance = distanceKm(place)
            if (distance.isFinite() && distance >= 0.0 && distance <= 100.0) place to distance else null
        }
        if (valid.isEmpty()) return null
        val nearestDistance = valid.minOf { it.second }
        val nearbyAdministrativeCentres = valid.filter { (place, distance) ->
            distance <= nearestDistance + ADMIN_CENTRE_PREFERENCE_WINDOW_KM &&
                isAdministrativeCentre(featureCode(place))
        }
        val pool = nearbyAdministrativeCentres.ifEmpty { valid }
        return pool.minWithOrNull(
            compareBy<Pair<T, Double>> { it.second }
                .thenByDescending { population(it.first).coerceAtLeast(0L) }
        )?.first
    }

    private fun isAdministrativeCentre(code: String): Boolean =
        code == "PPLC" || code.startsWith("PPLA")

    const val ADMIN_CENTRE_PREFERENCE_WINDOW_KM = 2.0
}
