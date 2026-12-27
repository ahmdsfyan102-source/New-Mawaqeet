package com.example.platform

import android.location.Location
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class LocationFixPolicyTest {
    private fun fix(provider: String, accuracy: Float, ageMs: Long = 0L, now: Long = 1_000_000L): Location =
        Location(provider).apply {
            latitude = 31.0
            longitude = 31.0
            this.accuracy = accuracy
            time = now - ageMs
        }

    @Test fun acceptsFreshAccurateFix() {
        assertTrue(LocationFixPolicy.isTrusted(fix("gps", 12f), 1_000_000L))
    }

    @Test fun rejectsOldFix() {
        assertFalse(LocationFixPolicy.isTrusted(fix("network", 30f, 180_000L), 1_000_000L))
    }

    @Test fun rejectsPoorAccuracyFix() {
        assertFalse(LocationFixPolicy.isTrusted(fix("network", 900f), 1_000_000L))
    }

    @Test fun rejectsFixWithoutAccuracy() {
        val location = Location("network").apply {
            latitude = 31.0
            longitude = 31.0
            time = 1_000_000L
        }
        assertFalse(LocationFixPolicy.isTrusted(location, 1_000_000L))
        assertFalse(LocationFixPolicy.isTrustedForCitySelection(location, 1_000_000L))
    }

    @Test fun citySelectionRejectsCoarseButOtherwiseFreshFix() {
        val coarse = fix("network", 300f)
        assertTrue(LocationFixPolicy.isTrusted(coarse, 1_000_000L))
        assertFalse(LocationFixPolicy.isTrustedForCitySelection(coarse, 1_000_000L))
    }

    @Test fun citySelectionAcceptsFreshFixWithinStrictAccuracyLimit() {
        val precise = fix("gps", 45f)
        assertTrue(LocationFixPolicy.isTrustedForCitySelection(precise, 1_000_000L))
    }

    @Test fun choosesMostAccurateFixWhenProvidersAgree() {
        val gps = fix("gps", 8f).apply { latitude = 31.0001 }
        val network = fix("network", 90f).apply { latitude = 31.0004 }
        assertSame(gps, LocationFixPolicy.selectConsistentFix(listOf(network, gps), 1_000_000L))
    }

    @Test fun rejectsFixesWhenGpsAndNetworkDisagreeBySeveralKilometres() {
        val gps = fix("gps", 8f)
        val network = fix("network", 70f).apply { latitude = 31.1 }
        assertTrue(LocationFixPolicy.selectConsistentFix(listOf(gps, network), 1_000_000L) == null)
    }

    @Test fun acceptsSingleTrustedProviderWhenOtherProviderDoesNotRespond() {
        val gps = fix("gps", 15f)
        assertSame(gps, LocationFixPolicy.selectConsistentFix(listOf(gps), 1_000_000L))
    }

    @Test fun rejectsNetworkOnlyFixWhenGpsIsRequired() {
        val network = fix("network", 30f)
        assertTrue(
            LocationFixPolicy.selectConsistentFix(
                listOf(network),
                1_000_000L,
                requiredProvider = "gps"
            ) == null
        )
    }
}

class GeoPlaceSelectionPolicyTest {
    private data class Place(val name: String, val distance: Double, val code: String, val population: Long)

    private fun choose(vararg places: Place): Place? = GeoPlaceSelectionPolicy.choose(
        places.toList(), { it.distance }, { it.code }, { it.population }
    )

    @Test fun prefersNearbyAdministrativeCentreOverHamlet() {
        val hamlet = Place("hamlet", 0.4, "PPL", 120)
        val town = Place("town", 1.1, "PPLA2", 18_000)
        assertSame(town, choose(hamlet, town))
    }

    @Test fun doesNotForceAdministrativeCentreWhenTooFar() {
        val village = Place("village", 0.4, "PPL", 800)
        val town = Place("town", 3.0, "PPLA2", 18_000)
        assertSame(village, choose(village, town))
    }

    @Test fun keepsNearestPlaceWhenNoAdministrativeCentreExists() {
        val farther = Place("farther", 2.2, "PPL", 20_000)
        val nearest = Place("nearest", 0.7, "PPL", 200)
        assertSame(nearest, choose(farther, nearest))
    }

    @Test fun rejectsPlacesOutsideAutomaticCityDistanceLimit() {
        val distantSettlement = Place(
            "distant",
            GeoPlaceSelectionPolicy.MAX_AUTOMATIC_CITY_DISTANCE_KM + 1.0,
            "PPL",
            50_000
        )
        assertTrue(choose(distantSettlement) == null)
    }
}
