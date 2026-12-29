package com.example.platform

import android.app.Notification
import android.content.Context
import android.hardware.SensorManager
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppSettingsEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.ZoneId
import java.time.ZonedDateTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ShakeAndNotificationTest {

    @Test
    fun `ShakeThresholdFilter ignores walking noise and enforces minimum 10 spaced shakes`() {
        val filter = ShakeThresholdFilter(
            gThreshold = 2.35f,
            requiredShakes = 3, // normalized up to minimum 10
            minPeakIntervalMs = 220L,
            idleTimeoutMs = 3_500L
        )
        assertEquals(10, filter.requiredShakes)
        val g = SensorManager.GRAVITY_EARTH

        // Normal walking / holding phone (~1.1g .. 1.6g)
        assertFalse(filter.onAcceleration(0f, 1.1f * g, 0.2f * g, 100L))
        assertFalse(filter.onAcceleration(0.5f * g, 1.4f * g, 0.3f * g, 500L))
        assertFalse(filter.onAcceleration(0.2f * g, 1.6f * g, 0.2f * g, 900L))
        assertEquals(0, filter.currentShakeCount(1000L))

        // First intentional strong shake (2.7g)
        assertFalse(filter.onAcceleration(2.7f * g, 0f, 0f, 1_500L))
        // Bounce inside debounce window (< 220ms) is ignored
        assertFalse(filter.onAcceleration(2.9f * g, 0f, 0f, 1_600L))
        assertEquals(1, filter.currentShakeCount(1_650L))

        // Shakes 2..9 must not confirm yet
        var ts = 1_900L
        for (expected in 2..9) {
            assertFalse(filter.onAcceleration(0f, 2.8f * g, 0f, ts))
            assertEquals(expected, filter.currentShakeCount(ts + 50L))
            ts += 400L
        }

        // 10th strong shake -> CONFIRMED!
        assertTrue(filter.onAcceleration(0f, 0f, 3.0f * g, ts))
        // Resets immediately after confirmation
        assertEquals(0, filter.currentShakeCount(ts + 10L))
    }

    @Test
    fun `ShakeThresholdFilter resets after idle timeout`() {
        val filter = ShakeThresholdFilter(requiredShakes = 10, idleTimeoutMs = 2_000L)
        val g = SensorManager.GRAVITY_EARTH

        assertFalse(filter.onAcceleration(3.0f * g, 0f, 0f, 1_000L))
        assertFalse(filter.onAcceleration(3.0f * g, 0f, 0f, 1_500L))
        // Wait past idleTimeoutMs so prior count resets
        assertFalse(filter.onAcceleration(3.0f * g, 0f, 0f, 4_000L))
        assertEquals(1, filter.currentShakeCount(4_010L))
    }

    @Test
    fun `PrayerCountdownNotifier builds ongoing silent chronometer countdown notification`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val settings = AppSettingsEntity(
            cityNameAr = "مكة المكرمة",
            latitude = 21.4225,
            longitude = 39.8262,
            timeZoneId = "Asia/Riyadh",
            calculationMethod = "UMM_AL_QURA",
            locationSelected = true,
            persistentPrayerNotifEnabled = true
        )
        val now = ZonedDateTime.of(2026, 5, 10, 11, 0, 0, 0, ZoneId.of("Asia/Riyadh")).toInstant().toEpochMilli()
        val (notification, nextTriggerMillis) = PrayerCountdownNotifier.buildNotification(
            context = context,
            settings = settings,
            prayerConfigs = emptyList(),
            nowMillis = now
        )

        assertTrue((notification.flags and Notification.FLAG_ONGOING_EVENT) != 0)
        assertTrue((notification.flags and Notification.FLAG_ONLY_ALERT_ONCE) != 0)
        assertTrue(notification.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER, false))
        assertTrue(notification.extras.getBoolean("android.chronometerCountDown", false))
        assertTrue(notification.`when` > now)
        assertTrue(nextTriggerMillis > now)
        assertNotNull(notification.contentIntent)
        val title = notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        assertTrue("Expected prayer name in Arabic title, got: $title", title.contains("الظهر") || title.contains("الصلاة"))
    }
}
