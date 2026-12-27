package com.example.platform

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlin.math.sqrt

/**
 * Pure intentional multi-shake detector filter.
 * Requires [requiredShakes] distinct strong acceleration peaks (above [gThreshold])
 * spaced at least [minPeakIntervalMs] apart inside [windowMs], ignoring gentle walking
 * or picking up the device.
 */
class ShakeThresholdFilter(
    val gThreshold: Float = 2.35f,
    val requiredShakes: Int = 3,
    val minPeakIntervalMs: Long = 220L,
    val windowMs: Long = 2_600L
) {
    private val peakTimestamps = ArrayDeque<Long>()

    fun onAcceleration(x: Float, y: Float, z: Float, timestampMs: Long): Boolean {
        val gx = x / SensorManager.GRAVITY_EARTH
        val gy = y / SensorManager.GRAVITY_EARTH
        val gz = z / SensorManager.GRAVITY_EARTH
        val gForce = sqrt(gx * gx + gy * gy + gz * gz)
        if (gForce < gThreshold) return false

        val lastPeak = peakTimestamps.lastOrNull()
        if (lastPeak != null && timestampMs - lastPeak < minPeakIntervalMs) {
            return false
        }

        peakTimestamps.addLast(timestampMs)
        while (peakTimestamps.isNotEmpty() && timestampMs - peakTimestamps.first() > windowMs) {
            peakTimestamps.removeFirst()
        }

        return if (peakTimestamps.size >= requiredShakes) {
            peakTimestamps.clear()
            true
        } else {
            false
        }
    }

    fun currentShakeCount(nowMs: Long): Int {
        while (peakTimestamps.isNotEmpty() && nowMs - peakTimestamps.first() > windowMs) {
            peakTimestamps.removeFirst()
        }
        return peakTimestamps.size
    }

    fun reset() {
        peakTimestamps.clear()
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
