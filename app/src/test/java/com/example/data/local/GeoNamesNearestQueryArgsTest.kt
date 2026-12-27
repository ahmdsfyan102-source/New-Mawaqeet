package com.example.data.local

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class GeoNamesNearestQueryArgsTest {
    @Test fun bindsEveryWhereAndOrderingPlaceholderInSqlOrder() {
        val args = GeoNamesNearestQueryArgs.build(
            lat = 31.25,
            lon = 30.75,
            minLat = 30.75,
            maxLat = 31.75,
            minLon = 30.15,
            maxLon = 31.35,
            longitudeScale = 0.854
        )

        assertEquals("The nearest-place SQL must receive all 20 bind parameters", 20, args.size)
        assertArrayEquals(
            arrayOf(
                "30.75", "31.75",
                "30.15", "31.35", "30.15", "31.35",
                "30.15", "31.35", "30.15", "31.35",
                "31.25", "31.25",
                "30.75", "30.75", "30.75", "0.854",
                "30.75", "30.75", "30.75", "0.854"
            ),
            args
        )
    }

    @Test fun bindsWrappedLongitudeBoundsInBothBranches() {
        val args = GeoNamesNearestQueryArgs.build(
            lat = 31.0,
            lon = 179.8,
            minLat = 30.5,
            maxLat = 31.5,
            minLon = 179.2,
            maxLon = -179.6,
            longitudeScale = 0.857
        )

        assertEquals(20, args.size)
        assertArrayEquals(
            arrayOf("179.2", "-179.6", "179.2", "-179.6", "179.2", "-179.6", "179.2", "-179.6"),
            args.sliceArray(2..9)
        )
    }
}
