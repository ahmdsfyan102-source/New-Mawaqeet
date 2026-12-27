package com.example.platform

import android.location.Location

/** Rejects stale or low-quality fixes before they can change the selected city. */
internal object LocationFixPolicy {
    const val MAX_AGE_MS = 120_000L
    const val MAX_FUTURE_SKEW_MS = 10_000L
    const val MAX_ACCURACY_METERS = 500f
    const val MAX_CITY_ACCURACY_METERS = 250f
    const val MAX_PROVIDER_DISAGREEMENT_METERS = 1_500.0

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

    /**
     * Compares independent provider fixes before using them for city selection.
     * If GPS and network disagree materially, neither is safe to use for renaming
     * the city. A single available trusted provider remains usable.
     */
    fun selectConsistentFix(
        locations: List<Location>,
        nowMillis: Long,
        requiredProvider: String? = null
    ): Location? {
        val trusted = locations.filter { isTrustedForCitySelection(it, nowMillis) }
        if (trusted.isEmpty()) return null
        if (requiredProvider != null && trusted.none { it.provider == requiredProvider }) return null

        for (i in trusted.indices) {
            for (j in i + 1 until trusted.size) {
                val separation = distanceMeters(trusted[i], trusted[j])
                val uncertaintyAllowance =
                    (trusted[i].accuracy + trusted[j].accuracy).toDouble() * 2.0
                val allowedSeparation = maxOf(
                    MAX_PROVIDER_DISAGREEMENT_METERS,
                    uncertaintyAllowance
                )
                if (separation > allowedSeparation) return null
            }
        }

        return trusted.minWithOrNull(
            compareBy<Location> { it.accuracy }
                .thenByDescending { it.time }
        )
    }

    private fun distanceMeters(first: Location, second: Location): Double {
        val earthRadiusMeters = 6_371_008.8
        val lat1 = Math.toRadians(first.latitude)
        val lat2 = Math.toRadians(second.latitude)
        val deltaLat = Math.toRadians(second.latitude - first.latitude)
        val deltaLon = Math.toRadians(second.longitude - first.longitude)
        val sinLat = kotlin.math.sin(deltaLat / 2.0)
        val sinLon = kotlin.math.sin(deltaLon / 2.0)
        val a = (sinLat * sinLat +
            kotlin.math.cos(lat1) * kotlin.math.cos(lat2) * sinLon * sinLon)
            .coerceIn(0.0, 1.0)
        return earthRadiusMeters * 2.0 *
            kotlin.math.atan2(kotlin.math.sqrt(a), kotlin.math.sqrt(1.0 - a))
    }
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
            if (distance.isFinite() && distance >= 0.0 && distance <= MAX_AUTOMATIC_CITY_DISTANCE_KM) place to distance else null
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
    const val MAX_AUTOMATIC_CITY_DISTANCE_KM = 25.0
}
