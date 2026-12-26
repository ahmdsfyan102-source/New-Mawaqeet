package com.example.domain.prayer

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

class AdhanIntegrationTest {

    @Test
    fun egyptianMethodMatchesPublishedCairoReferenceTimes() {
        val zone = ZoneId.of("Africa/Cairo")
        val now = Instant.parse("2020-01-01T10:00:00Z").toEpochMilli()
        val schedule = PrayerCalculator.calculateDay(
            nowMillis = now,
            latitude = 30.028703,
            longitude = 31.249528,
            timeZoneId = zone.id,
            methodId = "EGYPTIAN",
            madhhabId = "SHAFI",
            highLatitudeRuleId = "MIDDLE_OF_THE_NIGHT",
            configs = emptyList()
        )
        val formatter = DateTimeFormatter.ofPattern("HH:mm").withZone(zone)
        val times = schedule.prayers.associate { prayer ->
            prayer.key to formatter.format(Instant.ofEpochMilli(prayer.baseEpochMillis))
        }

        assertEquals("05:18", times[PrayerKey.FAJR])
        assertEquals("06:51", times[PrayerKey.SUNRISE])
        assertEquals("11:59", times[PrayerKey.DHUHR])
        assertEquals("14:47", times[PrayerKey.ASR])
        assertEquals("17:06", times[PrayerKey.MAGHRIB])
        assertEquals("18:29", times[PrayerKey.ISHA])
    }
}
