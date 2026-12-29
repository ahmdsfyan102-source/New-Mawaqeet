package com.example.platform

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlin.math.sqrt

/**
 * Pure policy & validation helpers for configurable shake-to-dismiss and shake-only mode.
 */
object ShakePolicy {
    const val MIN_REQUIRED_SHAKES = 10
    const val DEFAULT_REQUIRED_SHAKES = 10
    const val MODE_INHERIT = "INHERIT"
    const val MODE_ON = "ON"
    const val MODE_OFF = "OFF"

    fun normalizeRequiredShakes(value: Int): Int =
        if (value < MIN_REQUIRED_SHAKES) MIN_REQUIRED_SHAKES else value

    fun parseAndValidateShakeCount(raw: String): Result<Int> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) {
            return Result.failure(IllegalArgumentException("يرجى إدخال عدد الهزات المطلوب."))
        }
        val parsed = trimmed.toIntOrNull()
            ?: return Result.failure(IllegalArgumentException("يرجى إدخال رقم صحيح فقط."))
        if (parsed < MIN_REQUIRED_SHAKES) {
            return Result.failure(IllegalArgumentException("الحد الأدنى: $MIN_REQUIRED_SHAKES هزات"))
        }
        return Result.success(parsed)
    }

    /**
     * Resolves multi-level shake-only inheritance:
     * item override (`ON`/`OFF`) overrides prayer override (`ON`/`OFF`) overrides global toggle.
     */
    fun resolveShakeOnly(
        globalEnabled: Boolean,
        prayerMode: String = MODE_INHERIT,
        itemMode: String = MODE_INHERIT
    ): Boolean {
        return when (itemMode.trim().uppercase()) {
            MODE_ON -> true
            MODE_OFF -> false
            else -> when (prayerMode.trim().uppercase()) {
                MODE_ON -> true
                MODE_OFF -> false
                else -> globalEnabled
            }
        }
    }

    fun modeLabelAr(mode: String): String = when (mode.trim().uppercase()) {
        MODE_ON -> "مفعّل"
        MODE_OFF -> "غير مفعّل"
        else -> "الإعداد العام"
    }
}

/**
 * Pure intentional multi-shake detector filter.
 * Requires [requiredShakes] (minimum 10, no arbitrary upper limit) distinct strong
 * acceleration peaks above [gThreshold] spaced at least [minPeakIntervalMs] apart.
 * Uses an idle reset timeout ([idleTimeoutMs]) rather than dropping peaks from a short
 * sliding window, so users can reliably complete 10, 20, or more consecutive shakes.
 */
class ShakeThresholdFilter(
    val gThreshold: Float = 2.35f,
    requiredShakes: Int = ShakePolicy.DEFAULT_REQUIRED_SHAKES,
    val minPeakIntervalMs: Long = 220L,
    val idleTimeoutMs: Long = 3_500L
) {
    val requiredShakes: Int = ShakePolicy.normalizeRequiredShakes(requiredShakes)
    private var shakeCount: Int = 0
    private var lastPeakTimestampMs: Long? = null

    fun onAcceleration(x: Float, y: Float, z: Float, timestampMs: Long): Boolean {
        val lastPeak = lastPeakTimestampMs
        if (lastPeak != null && timestampMs - lastPeak > idleTimeoutMs) {
            shakeCount = 0
            lastPeakTimestampMs = null
        }

        val gx = x / SensorManager.GRAVITY_EARTH
        val gy = y / SensorManager.GRAVITY_EARTH
        val gz = z / SensorManager.GRAVITY_EARTH
        val gForce = sqrt(gx * gx + gy * gy + gz * gz)
        if (gForce < gThreshold) return false

        val currentLast = lastPeakTimestampMs
        if (currentLast != null && timestampMs - currentLast < minPeakIntervalMs) {
            return false
        }

        lastPeakTimestampMs = timestampMs
        shakeCount += 1

        return if (shakeCount >= requiredShakes) {
            reset()
            true
        } else {
            false
        }
    }

    fun currentShakeCount(nowMs: Long): Int {
        val lastPeak = lastPeakTimestampMs
        if (lastPeak != null && nowMs - lastPeak > idleTimeoutMs) {
            reset()
        }
        return shakeCount
    }

    fun reset() {
        shakeCount = 0
        lastPeakTimestampMs = null
    }
}

/**
 * Hardware accelerometer wrapper that automatically unregisters safely when stopped.
 */
class ShakeDetector(
    context: Context,
    private val filter: ShakeThresholdFilter = ShakeThresholdFilter(),
    private val onShakeProgress: (Int, Int) -> Unit = { _, _ -> },
    private val onShakeConfirmed: () -> Unit
) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val accelerometer: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private var registered = false

    val isAvailable: Boolean get() = accelerometer != null

    fun start(): Boolean {
        if (registered) return true
        val sm = sensorManager ?: return false
        val sensor = accelerometer ?: return false
        filter.reset()
        registered = sm.registerListener(this, sensor, SensorManager.SENSOR_DELAY_UI)
        return registered
    }

    fun stop() {
        if (!registered) return
        runCatching { sensorManager?.unregisterListener(this) }
        filter.reset()
        registered = false
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event == null || event.sensor.type != Sensor.TYPE_ACCELEROMETER || event.values.size < 3) return
        val nowMs = System.currentTimeMillis()
        val triggered = filter.onAcceleration(event.values[0], event.values[1], event.values[2], nowMs)
        if (triggered) {
            onShakeConfirmed()
        } else {
            onShakeProgress(filter.currentShakeCount(nowMs), filter.requiredShakes)
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    companion object {
        fun isAccelerometerAvailable(context: Context): Boolean {
            val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager ?: return false
            return sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) != null
        }
    }
}
