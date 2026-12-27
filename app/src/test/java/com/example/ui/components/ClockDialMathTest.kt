package com.example.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class ClockDialMathTest {

    private fun pointOnDial(
        degreesClockwiseFromTop: Double,
        radiusFraction: Float,
        width: Float,
        height: Float
    ): Pair<Float, Float> {
        val cx = width / 2f
        val cy = height / 2f
        val maxR = minOf(cx, cy)
        val r = maxR * radiusFraction
        val rad = Math.toRadians(degreesClockwiseFromTop - 90.0)
        return (cx + (cos(rad) * r).toFloat()) to (cy + (sin(rad) * r).toFloat())
    }

    @Test
    fun `12h dial maps cardinal and 5 o clock positions accurately`() {
        val w = 260f
        val h = 260f
        val top = pointOnDial(0.0, 0.8f, w, h)
        val right = pointOnDial(90.0, 0.8f, w, h)
        val bottom = pointOnDial(180.0, 0.8f, w, h)
        val left = pointOnDial(270.0, 0.8f, w, h)
        val five = pointOnDial(150.0, 0.8f, w, h)

        // AM
        assertEquals(0, ClockDialMath.pointToHour12As24(top.first, top.second, w, h, isPm = false))
        assertEquals(3, ClockDialMath.pointToHour12As24(right.first, right.second, w, h, isPm = false))
        assertEquals(6, ClockDialMath.pointToHour12As24(bottom.first, bottom.second, w, h, isPm = false))
        assertEquals(9, ClockDialMath.pointToHour12As24(left.first, left.second, w, h, isPm = false))
        assertEquals(5, ClockDialMath.pointToHour12As24(five.first, five.second, w, h, isPm = false))

        // PM (verifies no RTL mirroring: 3 o'clock is 15, 9 o'clock is 21, 5 o'clock is 17)
        assertEquals(12, ClockDialMath.pointToHour12As24(top.first, top.second, w, h, isPm = true))
        assertEquals(15, ClockDialMath.pointToHour12As24(right.first, right.second, w, h, isPm = true))
        assertEquals(18, ClockDialMath.pointToHour12As24(bottom.first, bottom.second, w, h, isPm = true))
        assertEquals(21, ClockDialMath.pointToHour12As24(left.first, left.second, w, h, isPm = true))
        assertEquals(17, ClockDialMath.pointToHour12As24(five.first, five.second, w, h, isPm = true))
    }

    @Test
    fun `24h dual ring maps outer 1 to 12 and inner 13 to 24 accurately`() {
        val w = 300f
        val h = 300f
        val outerTop = pointOnDial(0.0, 0.82f, w, h)
        val innerTop = pointOnDial(0.0, 0.42f, w, h)
        val outer3 = pointOnDial(90.0, 0.82f, w, h)
        val inner3 = pointOnDial(90.0, 0.42f, w, h)
        val outer5 = pointOnDial(150.0, 0.82f, w, h)
        val inner9 = pointOnDial(270.0, 0.42f, w, h)

        assertEquals(12, ClockDialMath.pointToHour24(outerTop.first, outerTop.second, w, h))
        assertEquals(0, ClockDialMath.pointToHour24(innerTop.first, innerTop.second, w, h))
        assertEquals(3, ClockDialMath.pointToHour24(outer3.first, outer3.second, w, h))
        assertEquals(15, ClockDialMath.pointToHour24(inner3.first, inner3.second, w, h))
        assertEquals(5, ClockDialMath.pointToHour24(outer5.first, outer5.second, w, h))
        assertEquals(21, ClockDialMath.pointToHour24(inner9.first, inner9.second, w, h))
    }

    @Test
    fun `minutes map accurately across resized dial dimensions`() {
        for (size in listOf(180f, 240f, 360f)) {
            val top = pointOnDial(0.0, 0.8f, size, size)
            val right = pointOnDial(90.0, 0.8f, size, size)
            val bottom = pointOnDial(180.0, 0.8f, size, size)
            val left = pointOnDial(270.0, 0.8f, size, size)
            val twentyFive = pointOnDial(150.0, 0.8f, size, size)

            assertEquals(0, ClockDialMath.pointToMinute(top.first, top.second, size, size))
            assertEquals(15, ClockDialMath.pointToMinute(right.first, right.second, size, size))
            assertEquals(30, ClockDialMath.pointToMinute(bottom.first, bottom.second, size, size))
            assertEquals(45, ClockDialMath.pointToMinute(left.first, left.second, size, size))
            assertEquals(25, ClockDialMath.pointToMinute(twentyFive.first, twentyFive.second, size, size))
        }
    }

    @Test
    fun `clockDegreesToOffset round trips cleanly with pointToClockDegrees`() {
        val w = 280f
        val h = 280f
        for (deg in listOf(0.0, 30.0, 90.0, 150.0, 180.0, 210.0, 270.0, 330.0)) {
            val off = ClockDialMath.clockDegreesToOffset(deg, 100f)
            val recovered = ClockDialMath.pointToClockDegrees(w / 2f + off.x, h / 2f + off.y, w, h)
            assertEquals(deg, recovered, 0.1)
        }
    }
}
