package com.example.ui.screens.tasbeeh

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * Draws glossy, rounded 3D emerald-green prayer beads arranged along a gently curved
 * braided connecting cord with upper-edge specular reflections, internal jade depth glow,
 * soft ambient shadows, and metallic brass spacer collars around the hero bead.
 */
@Composable
fun EmeraldBeadStrandCanvas(
    dragOffsetPx: Float,
    isDark: Boolean,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas

        // Gentle sweeping S-curve from upper-right-of-center to lower-left-of-center
        val p0 = Offset(w * 0.62f, -h * 0.08f)
        val c1 = Offset(w * 0.60f, h * 0.30f)
        val c2 = Offset(w * 0.40f, h * 0.70f)
        val p3 = Offset(w * 0.38f, h * 1.08f)

        val cordPath = Path().apply {
            moveTo(p0.x, p0.y)
            cubicTo(c1.x, c1.y, c2.x, c2.y, p3.x, p3.y)
        }

        // Subtle cord shadow
        drawPath(
            path = cordPath,
            color = Color.Black.copy(alpha = if (isDark) 0.48f else 0.24f),
            style = Stroke(width = 11f, cap = StrokeCap.Round)
        )
        // Outer braided bronze-espresso thread
        drawPath(
            path = cordPath,
            color = Color(0xFF4A2E1B),
            style = Stroke(width = 7.5f, cap = StrokeCap.Round)
        )
        // Highlight twist along the thread center
        drawPath(
            path = cordPath,
            brush = Brush.linearGradient(
                listOf(Color(0xFF9C7248), Color(0xFFCFA169), Color(0xFF7D5330)),
                start = p0,
                end = p3
            ),
            style = Stroke(width = 3.2f, cap = StrokeCap.Round)
        )

        // 5 evenly spaced emerald spheres along the curve with parallax shift
        val baseFractions = listOf(0.11f, 0.29f, 0.50f, 0.71f, 0.89f)
        val minDim = minOf(w, h)
        val baseRadii = listOf(minDim * 0.105f, minDim * 0.135f, minDim * 0.185f, minDim * 0.135f, minDim * 0.105f)
        val baseAlphas = listOf(0.68f, 0.90f, 1.0f, 0.90f, 0.68f)

        val shiftT = (dragOffsetPx / (h.coerceAtLeast(1f) * 1.9f)).coerceIn(-0.14f, 0.14f)

        // Draw far beads first, hero bead last so depth overlaps cleanly
        val drawOrder = listOf(0, 4, 1, 3, 2)
        for (i in drawOrder) {
            val isHero = i == 2
            val t = (baseFractions[i] + shiftT * (if (isHero) 1.0f else 0.78f)).coerceIn(0.02f, 0.98f)
            val center = cubicPoint(p0, c1, c2, p3, t)
            val tangent = cubicTangent(p0, c1, c2, p3, t)
            val angleDeg = Math.toDegrees(atan2(tangent.y.toDouble(), tangent.x.toDouble())).toFloat()
            val scaleBoost = if (isHero) 1f + (abs(dragOffsetPx) / 700f).coerceAtMost(0.08f) else 1f
            val r = baseRadii[i] * scaleBoost

            // Brass spacer collar flanking the hero bead's bore holes
            if (isHero) {
                val tx = cos(Math.toRadians(angleDeg.toDouble())).toFloat()
                val ty = sin(Math.toRadians(angleDeg.toDouble())).toFloat()
                drawGoldCollar(center + Offset(-tx * (r * 0.96f), -ty * (r * 0.96f)), r * 0.24f, angleDeg)
                drawGoldCollar(center + Offset(tx * (r * 0.96f), ty * (r * 0.96f)), r * 0.24f, angleDeg)
            }

            drawGlossyEmeraldSphere(
                center = center,
                radius = r,
                alpha = baseAlphas[i],
                isDark = isDark
            )
        }
    }
}

/** Single large glossy 3D emerald bead for compact/mini-window realistic Tasbeeh mode. */
@Composable
fun EmeraldBeadSingleCanvas(
    isDark: Boolean,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val r = (minOf(size.width, size.height) * 0.44f).coerceAtLeast(8f)
        val center = Offset(size.width / 2f, size.height / 2f)
        // Subtle cord line behind bead
        drawLine(
            color = Color(0xFF9C7248),
            start = Offset(center.x, 0f),
            end = Offset(center.x, size.height),
            strokeWidth = 5f,
            cap = StrokeCap.Round
        )
        drawGlossyEmeraldSphere(
            center = center,
            radius = r,
            alpha = 1f,
            isDark = isDark
        )
    }
}

private fun DrawScope.drawGoldCollar(center: Offset, halfLength: Float, angleDeg: Float) {
    rotate(degrees = angleDeg, pivot = center) {
        drawRoundRect(
            brush = Brush.verticalGradient(
                listOf(Color(0xFF6B4817), Color(0xFFE7C26E), Color(0xFF8C6220)),
                startY = center.y - halfLength,
                endY = center.y + halfLength
            ),
            topLeft = Offset(center.x - halfLength * 0.36f, center.y - halfLength * 0.95f),
            size = Size(halfLength * 0.72f, halfLength * 1.9f),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(6f, 6f)
        )
    }
}

private fun DrawScope.drawGlossyEmeraldSphere(
    center: Offset,
    radius: Float,
    alpha: Float,
    isDark: Boolean
) {
    // Soft ambient shadow slightly down-right to ground the sphere
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                Color.Black.copy(alpha = (if (isDark) 0.62f else 0.34f) * alpha),
                Color.Transparent
            ),
            center = Offset(center.x + radius * 0.14f, center.y + radius * 0.24f),
            radius = radius * 1.18f
        ),
        radius = radius * 1.18f,
        center = Offset(center.x + radius * 0.14f, center.y + radius * 0.24f)
    )

    // Core 3D emerald gemstone shading (lit from top-left)
    val lightOrigin = Offset(center.x - radius * 0.32f, center.y - radius * 0.34f)
    drawCircle(
        brush = Brush.radialGradient(
            colorStops = arrayOf(
                0.00f to Color(0xFF8DF2C4).copy(alpha = alpha),
                0.22f to Color(0xFF2CC286).copy(alpha = alpha),
                0.56f to Color(0xFF0E7650).copy(alpha = alpha),
                0.86f to Color(0xFF06412D).copy(alpha = alpha),
                1.00f to Color(0xFF032318).copy(alpha = alpha)
            ),
            center = lightOrigin,
            radius = radius * 1.48f
        ),
        radius = radius,
        center = center
    )

    // Warm translucent subsurface emerald bounce near bottom-right rim
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                Color(0xFF5FE8AD).copy(alpha = 0.28f * alpha),
                Color.Transparent
            ),
            center = Offset(center.x + radius * 0.32f, center.y + radius * 0.42f),
            radius = radius * 0.68f
        ),
        radius = radius * 0.68f,
        center = Offset(center.x + radius * 0.32f, center.y + radius * 0.42f)
    )

    // Crisp dark rim contour for strong separation in both light and dark modes
    drawCircle(
        color = (if (isDark) Color(0xFF55CFA0) else Color(0xFF053827)).copy(alpha = (if (isDark) 0.35f else 0.40f) * alpha),
        radius = radius,
        center = center,
        style = Stroke(width = if (isDark) 1.6f else 1.4f)
    )

    // Upper-edge curved specular highlight crescent
    rotate(degrees = -34f, pivot = Offset(center.x - radius * 0.28f, center.y - radius * 0.40f)) {
        drawOval(
            brush = Brush.verticalGradient(
                listOf(
                    Color.White.copy(alpha = 0.72f * alpha),
                    Color(0xFFC8FFEA).copy(alpha = 0.20f * alpha),
                    Color.Transparent
                ),
                startY = center.y - radius * 0.66f,
                endY = center.y - radius * 0.16f
            ),
            topLeft = Offset(center.x - radius * 0.54f, center.y - radius * 0.60f),
            size = Size(radius * 0.56f, radius * 0.26f)
        )
    }

    // Tiny bright gloss pinpoint
    drawCircle(
        color = Color.White.copy(alpha = 0.88f * alpha),
        radius = radius * 0.085f,
        center = Offset(center.x - radius * 0.34f, center.y - radius * 0.42f)
    )
}

private fun cubicPoint(p0: Offset, p1: Offset, p2: Offset, p3: Offset, t: Float): Offset {
    val u = 1f - t
    val tt = t * t
    val uu = u * u
    val uuu = uu * u
    val ttt = tt * t
    return Offset(
        x = uuu * p0.x + 3f * uu * t * p1.x + 3f * u * tt * p2.x + ttt * p3.x,
        y = uuu * p0.y + 3f * uu * t * p1.y + 3f * u * tt * p2.y + ttt * p3.y
    )
}

private fun cubicTangent(p0: Offset, p1: Offset, p2: Offset, p3: Offset, t: Float): Offset {
    val u = 1f - t
    return Offset(
        x = 3f * u * u * (p1.x - p0.x) + 6f * u * t * (p2.x - p1.x) + 3f * t * t * (p3.x - p2.x),
        y = 3f * u * u * (p1.y - p0.y) + 6f * u * t * (p2.y - p1.y) + 3f * t * t * (p3.y - p2.y)
    )
}
