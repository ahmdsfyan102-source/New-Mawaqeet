package com.example.platform

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class DailyReminderPreferencesTest {
    @Test fun selectsTodayOrTomorrowWithoutSkippingMidnight() {
        val zone = ZoneId.of("UTC")
        val now = Instant.parse("2026-12-29T06:00:00Z").toEpochMilli()
        assertEquals(Instant.parse("2026-12-29T07:00:00Z").toEpochMilli(),
            DailyReminderPreferences.nextTrigger(420, now, zone))
        assertEquals(Instant.parse("2026-12-30T06:00:00Z").toEpochMilli(),
            DailyReminderPreferences.nextTrigger(360, now, zone))
    }

    @Test fun requestCodesAreDistinct() {
        assertEquals(3, DailyReminderPreferences.items.map { it.code }.toSet().size)
    }
}
