package com.example.ui.screens.sakinah

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.format.FormatUtils
import com.example.ui.theme.LocalMawaqeetTokens
import java.time.Instant
import java.time.ZoneId
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Pure deterministic math helper for Quick Lock dual circular duration selectors.
 * Kept pure Kotlin so Robolectric/JVM unit tests can verify exact wrap-around,
 * total minutes, and expected ending time calculations.
 */
object DurationDialMath {
    const val MIN_HOURS = 0
    const val MAX_HOURS = 23
    const val MIN_MINUTES = 0
    const val MAX_MINUTES = 59
    const val HOURS_COUNT = 24
    const val MINUTES_COUNT = 60

    fun wrapValue(value: Int, count: Int): Int {
        if (count <= 0) return 0
        val mod = value % count
        return if (mod < 0) mod + count else mod
    }

    fun totalMinutes(hours: Int, minutes: Int): Int =
        hours.coerceIn(MIN_HOURS, MAX_HOURS) * 60 + minutes.coerceIn(MIN_MINUTES, MAX_MINUTES)

    fun formatDurationSummaryAr(hours: Int, minutes: Int): String = when {
        hours <= 0 && minutes <= 0 -> "0 دقيقة"
        hours > 0 && minutes == 0 -> when (hours) {
            1 -> "ساعة واحدة"
            2 -> "ساعتان"
            in 3..10 -> "${FormatUtils.ltr("$hours")} ساعات"
            else -> "${FormatUtils.ltr("$hours")} ساعة"
        }
        hours == 0 -> when (minutes) {
            1 -> "دقيقة واحدة"
            2 -> "دقيقتان"
            in 3..10 -> "${FormatUtils.ltr("$minutes")} دقائق"
            else -> "${FormatUtils.ltr("$minutes")} دقيقة"
        }
        else -> {
            val hPart = when (hours) {
                1 -> "ساعة"
                2 -> "ساعتان"
                in 3..10 -> "${FormatUtils.ltr("$hours")} ساعات"
                else -> "${FormatUtils.ltr("$hours")} ساعة"
            }
            val mPart = when (minutes) {
                1 -> "دقيقة"
                2 -> "دقيقتان"
                in 3..10 -> "${FormatUtils.ltr("$minutes")} دقائق"
                else -> "${FormatUtils.ltr("$minutes")} دقيقة"
            }
            "$hPart و$mPart"
        }
    }

    fun expectedEndEpochMs(nowMillis: Long, hours: Int, minutes: Int): Long =
        nowMillis + totalMinutes(hours, minutes) * 60_000L

    fun formatExpectedEndTime(
        nowMillis: Long,
        hours: Int,
        minutes: Int,
        timeZoneId: String,
        use24Hour: Boolean
    ): String {
        val zone = runCatching { ZoneId.of(timeZoneId) }.getOrDefault(ZoneId.systemDefault())
        val endZdt = Instant.ofEpochMilli(expectedEndEpochMs(nowMillis, hours, minutes)).atZone(zone)
        val startDate = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
        val timeText = FormatUtils.formatHourMinute(endZdt.hour, endZdt.minute, use24Hour)
        return if (endZdt.toLocalDate().isAfter(startDate)) "$timeText (غداً)" else timeText
    }
}

/**
 * Distinctive MAWAQEET Dual Adjacent Circular Duration Selector for Quick Lock.
 *
 * Design:
 * - Two adjacent facing circular wheels (NOT a clock face, NOT a dropdown, NOT +/- counters).
 * - Selected value sits prominently at the center-facing apex of each circle.
 * - Neighboring values curve smoothly around the circular edge with progressive scale & fade.
 * - Smooth vertical drag rotation, tap-to-step on neighboring values, animated snap settle.
 * - Strictly styled with MAWAQEET warm ivory/beige, dark espresso brown, and muted gold tokens
 *   and inherits the user's currently selected app font automatically.
 */
@Composable
fun SakinahDurationSelector(
    hours: Int,
    minutes: Int,
    hapticEnabled: Boolean,
    onHoursChange: (Int) -> Unit,
    onMinutesChange: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalMawaqeetTokens.current
    val totalMins = DurationDialMath.totalMinutes(hours, minutes)

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        color = if (tokens.isDark) MaterialTheme.colorScheme.surfaceContainer else MaterialTheme.colorScheme.surfaceContainerLowest,
        tonalElevation = 1.dp,
        shadowElevation = if (tokens.isDark) 0.dp else 4.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .border(
                    width = 1.dp,
                    color = tokens.gold.copy(alpha = if (tokens.isDark) 0.35f else 0.42f),
                    shape = RoundedCornerShape(28.dp)
                )
                .padding(vertical = 18.dp, horizontal = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "اسحب الدائرتين لتحديد المدة بدقة",
                style = MaterialTheme.typography.labelMedium,
                color = tokens.secondaryText,
                textAlign = TextAlign.Center
            )

            // Pin horizontal arrangement strictly to LTR so facing arcs always meet inward cleanly
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(236.dp),
                    contentAlignment = Alignment.Center
                ) {
                    val dialSize = minOf(maxWidth * 0.46f, 178.dp)
                    val gapWidth = 22.dp

                    Row(
                        modifier = Modifier.fillMaxSize(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Left wheel: Hours (0..23) — selected value faces right (toward center)
                        SingleArcDurationDial(
                            value = hours.coerceIn(0, 23),
                            count = DurationDialMath.HOURS_COUNT,
                            unitLabel = "ساعة",
                            faceRight = true,
                            dialDiameter = dialSize,
                            hapticEnabled = hapticEnabled,
                            onValueChange = onHoursChange,
                            testTag = "sakinah_hours_dial"
                        )

                        // Center hairline bridge & colon dot separator
                        Column(
                            modifier = Modifier.width(gapWidth),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(tokens.gold)
                            )
                            Spacer(Modifier.height(10.dp))
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(tokens.gold)
                            )
                        }

                        // Right wheel: Minutes (0..59) — selected value faces left (toward center)
                        SingleArcDurationDial(
                            value = minutes.coerceIn(0, 59),
                            count = DurationDialMath.MINUTES_COUNT,
                            unitLabel = "دقيقة",
                            faceRight = false,
                            dialDiameter = dialSize,
                            hapticEnabled = hapticEnabled,
                            onValueChange = onMinutesChange,
                            testTag = "sakinah_minutes_dial"
                        )
                    }

                    // Soft horizontal pill framing the exact selected pair across the facing apex
                    Box(
                        modifier = Modifier
                            .width(dialSize * 1.48f + gapWidth)
                            .height(54.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .background(tokens.gold.copy(alpha = if (tokens.isDark) 0.10f else 0.08f))
                            .border(
                                width = 1.2.dp,
                                color = tokens.gold.copy(alpha = if (tokens.isDark) 0.48f else 0.55f),
                                shape = RoundedCornerShape(20.dp)
                            )
                    )
                }
            }

            // Live total readout underneath
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = if (totalMins > 0) tokens.goldContainer else MaterialTheme.colorScheme.surfaceVariant
            ) {
                Text(
                    text = if (totalMins > 0) {
                        "${DurationDialMath.formatDurationSummaryAr(hours, minutes)}  •  ${FormatUtils.ltr(String.format("%02d:%02d", hours, minutes))}"
                    } else {
                        "اختر مدة لا تقل عن دقيقة واحدة"
                    },
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = if (totalMins > 0) tokens.onGoldContainer else tokens.secondaryText,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

@Composable
private fun SingleArcDurationDial(
    value: Int,
    count: Int,
    unitLabel: String,
    faceRight: Boolean,
    dialDiameter: androidx.compose.ui.unit.Dp,
    hapticEnabled: Boolean,
    onValueChange: (Int) -> Unit,
    testTag: String
) {
    val tokens = LocalMawaqeetTokens.current
    val view = LocalView.current
    var dragAccumulatorPx by remember { mutableFloatStateOf(0f) }
    val stepPx = 44f
    var visualOffsetSteps by remember { mutableFloatStateOf(0f) }
    val animatedOffset by animateFloatAsState(
        targetValue = visualOffsetSteps,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = Spring.DampingRatioNoBouncy),
        label = "dial_offset"
    )

    val ringPrimary = if (tokens.isDark) tokens.gold.copy(alpha = 0.72f) else MaterialTheme.colorScheme.primary
    val ringSubtle = tokens.gold.copy(alpha = if (tokens.isDark) 0.22f else 0.28f)
    val surfaceBg = if (tokens.isDark) {
        MaterialTheme.colorScheme.surfaceContainerHigh
    } else {
        MaterialTheme.colorScheme.surfaceContainerLowest
    }
    val selectedTextColor = if (tokens.isDark) tokens.goldText else MaterialTheme.colorScheme.primary
    val neighborTextColor = tokens.secondaryText

    Box(
        modifier = Modifier
            .size(width = dialDiameter, height = 224.dp)
            .testTag(testTag)
            .pointerInput(count, value, hapticEnabled) {
                detectVerticalDragGestures(
                    onDragStart = { dragAccumulatorPx = 0f },
                    onDragEnd = {
                        dragAccumulatorPx = 0f
                        visualOffsetSteps = 0f
                    },
                    onDragCancel = {
                        dragAccumulatorPx = 0f
                        visualOffsetSteps = 0f
                    },
                    onVerticalDrag = { change, dragAmount ->
                        change.consume()
                        // Drag up increases value naturally like a physical drum/wheel
                        dragAccumulatorPx -= dragAmount
                        visualOffsetSteps = (dragAccumulatorPx / stepPx).coerceIn(-0.6f, 0.6f)
                        val steps = (dragAccumulatorPx / stepPx).roundToInt()
                        if (steps != 0) {
                            dragAccumulatorPx -= steps * stepPx
                            visualOffsetSteps = (dragAccumulatorPx / stepPx).coerceIn(-0.45f, 0.45f)
                            val next = DurationDialMath.wrapValue(value + steps, count)
                            if (next != value) {
                                onValueChange(next)
                                if (hapticEnabled) {
                                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                }
                            }
                        }
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        // Decorative circular wheel arc background with warm MAWAQEET depth
        Canvas(modifier = Modifier.size(dialDiameter)) {
            val radius = size.minDimension / 2f
            val arcCenter = if (faceRight) {
                Offset(x = radius * 0.62f, y = size.height / 2f)
            } else {
                Offset(x = size.width - radius * 0.62f, y = size.height / 2f)
            }
            val arcRadius = radius * 1.18f

            // Subtle radial body glow
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        surfaceBg.copy(alpha = 0.96f),
                        ringSubtle.copy(alpha = 0.25f),
                        Color.Transparent
                    ),
                    center = arcCenter,
                    radius = arcRadius * 1.05f
                ),
                radius = arcRadius,
                center = arcCenter
            )

            // Outer circular rim
            drawCircle(
                color = ringSubtle,
                radius = arcRadius,
                center = arcCenter,
                style = Stroke(width = 2.dp.toPx())
            )

            // Accent active sweep around the facing apex
            val sweepStart = if (faceRight) -48f else 132f
            drawArc(
                color = ringPrimary.copy(alpha = 0.55f),
                startAngle = sweepStart,
                sweepAngle = 96f,
                useCenter = false,
                topLeft = Offset(arcCenter.x - arcRadius, arcCenter.y - arcRadius),
                size = androidx.compose.ui.geometry.Size(arcRadius * 2f, arcRadius * 2f),
                style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
            )

            // Subtle tick marks along the circular edge
            for (slot in -4..4) {
                val angleDeg = (if (faceRight) 0.0 else 180.0) + (if (faceRight) slot * 16.5 else -slot * 16.5)
                val rad = Math.toRadians(angleDeg)
                val innerR = arcRadius - (if (slot == 0) 9.dp.toPx() else 5.dp.toPx())
                val outerR = arcRadius - 1.dp.toPx()
                val start = Offset(
                    x = arcCenter.x + (cos(rad) * innerR).toFloat(),
                    y = arcCenter.y + (sin(rad) * innerR).toFloat()
                )
                val end = Offset(
                    x = arcCenter.x + (cos(rad) * outerR).toFloat(),
                    y = arcCenter.y + (sin(rad) * outerR).toFloat()
                )
                drawLine(
                    color = if (slot == 0) ringPrimary else ringSubtle.copy(alpha = 0.8f),
                    start = start,
                    end = end,
                    strokeWidth = if (slot == 0) 2.5.dp.toPx() else 1.2.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }
        }

        // Curved numeric values along the facing arc
        val slotAngles = listOf(-3, -2, -1, 0, 1, 2, 3)
        val radiusDp = dialDiameter.value * 0.44f
        val baseAngle = if (faceRight) 0.0 else 180.0

        slotAngles.forEach { slot ->
            val displayVal = DurationDialMath.wrapValue(value + slot, count)
            val shifted = slot - animatedOffset
            val angleDeg = baseAngle + (if (faceRight) shifted * 22.0 else -shifted * 22.0)
            val rad = Math.toRadians(angleDeg)
            val absShift = abs(shifted)

            val xOffsetDp = ((cos(rad) * radiusDp) - (if (faceRight) radiusDp * 0.56 else -radiusDp * 0.56)).dp
            val yOffsetDp = (sin(rad) * radiusDp * 1.22).dp

            val isCenter = slot == 0
            val fontSizeSp = (31f - absShift * 6.8f).coerceAtLeast(12f).sp
            val alpha = (1f - absShift * 0.27f).coerceIn(0.18f, 1f)

            Box(
                modifier = Modifier
                    .offset(x = xOffsetDp, y = yOffsetDp)
                    .minimumInteractiveComponentSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {
                        if (!isCenter) {
                            onValueChange(displayVal)
                            if (hapticEnabled) {
                                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            }
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = String.format("%02d", displayVal),
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontSize = fontSizeSp,
                        fontWeight = if (isCenter) FontWeight.Bold else FontWeight.Medium,
                        fontFeatureSettings = "tnum"
                    ),
                    color = if (isCenter) selectedTextColor else neighborTextColor,
                    modifier = Modifier.alpha(alpha)
                )
            }
        }

        // Arabic unit label positioned neatly on the outer half of the circle
        val labelX = if (faceRight) (-dialDiameter.value * 0.28f).dp else (dialDiameter.value * 0.28f).dp
        Text(
            text = unitLabel,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = tokens.goldText,
            modifier = Modifier
                .align(Alignment.Center)
                .offset(x = labelX)
        )
    }
}
