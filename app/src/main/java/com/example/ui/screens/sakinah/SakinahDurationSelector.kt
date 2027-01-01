package com.example.ui.screens.sakinah

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.format.FormatUtils
import com.example.ui.theme.LocalMawaqeetTokens
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.launch

/**
 * Pure deterministic math helper for Quick Lock dual semicircular duration selectors.
 * Kept pure Kotlin so Robolectric/JVM unit tests can verify exact wrap-around,
 * shortest-path animation deltas, full-semicircle gesture deltas, total minutes,
 * and expected ending time calculations.
 */
object DurationDialMath {
    const val MIN_HOURS = 0
    const val MAX_HOURS = 23
    const val MIN_MINUTES = 0
    const val MAX_MINUTES = 59
    const val HOURS_COUNT = 24
    const val MINUTES_COUNT = 60
    const val STEP_ANGLE_DEG = 23.0
    const val STEP_ANGLE_RAD = STEP_ANGLE_DEG * PI / 180.0

    data class DialCoord(val x: Float, val y: Float)

    fun wrapValue(value: Int, count: Int): Int {
        if (count <= 0) return 0
        val mod = value % count
        return if (mod < 0) mod + count else mod
    }

    /** Maps a continuous wheel position directly to the authoritative wrapped integer value. */
    fun wheelPositionToValue(wheelPosition: Float, count: Int): Int =
        wrapValue(wheelPosition.roundToInt(), count)

    /** Computes the shortest signed delta on a circular wheel from [from] to [to]. */
    fun shortestWrappedDelta(from: Float, to: Int, count: Int): Float {
        if (count <= 0) return 0f
        val currentWrapped = wrapValue(from.roundToInt(), count)
        var diff = wrapValue(to, count) - currentWrapped
        if (diff > count / 2) diff -= count
        if (diff < -count / 2) diff += count
        return (from.roundToInt() + diff) - from
    }

    /**
     * Exact geometric placement for a number along a facing semicircle.
     * Guaranteed invariant: when [slotDelta] == 0f, `y == cy` exactly (aligned with the colon axis).
     */
    fun slotPosition(
        cx: Float,
        cy: Float,
        radius: Float,
        slotDelta: Float,
        faceRight: Boolean,
        stepAngleRad: Double = STEP_ANGLE_RAD
    ): DialCoord {
        val theta = if (faceRight) {
            slotDelta.toDouble() * stepAngleRad
        } else {
            PI - slotDelta.toDouble() * stepAngleRad
        }
        return DialCoord(
            x = cx + (cos(theta) * radius).toFloat(),
            y = cy + (sin(theta) * radius).toFloat()
        )
    }

    /**
     * Computes signed wheel-step delta from a drag movement `(prevX, prevY) -> (currX, currY)`
     * anywhere inside the visible semicircle centered at `(cx, cy)`.
     *
     * Sign convention:
     * - Dragging UP brings lower values onto the horizontal colon axis -> POSITIVE step delta (increases value).
     * - Dragging DOWN brings upper values onto the horizontal colon axis -> NEGATIVE step delta (decreases value).
     *
     * Combines rotational arc tracking (natural along the curved rim) with vertical drag fallback
     * (natural near the flat center edge) so the entire visible semicircle responds smoothly.
     */
    fun computeSemicircleStepDelta(
        cx: Float,
        cy: Float,
        radius: Float,
        prevX: Float,
        prevY: Float,
        currX: Float,
        currY: Float,
        faceRight: Boolean,
        stepAngleRad: Double = STEP_ANGLE_RAD
    ): Float {
        // Pure vertical tracking guarantees identical, reversal-free direction anywhere
        // inside BOTH semicircular clocks (top, middle, bottom, rim, and inner edge):
        // - Dragging DOWN (currY > prevY, dy > 0) -> NEGATIVE stepDelta -> wheelPos decreases -> numbers move DOWN.
        // - Dragging UP (currY < prevY, dy < 0) -> POSITIVE stepDelta -> wheelPos increases -> numbers move UP.
        val dy = currY - prevY
        val safeRadius = radius.coerceAtLeast(1f)
        val pixelsPerStep = (safeRadius * stepAngleRad.toFloat()).coerceAtLeast(12f)
        return (-dy / pixelsPerStep).coerceIn(-4f, 4f)
    }

    /**
     * Converts a tap coordinate inside the visible semicircle to an integer step offset
     * relative to the horizontal selection axis (0 = tapped on the center value).
     */
    fun tapOffsetSteps(
        cx: Float,
        cy: Float,
        radius: Float,
        tapX: Float,
        tapY: Float,
        faceRight: Boolean,
        stepAngleRad: Double = STEP_ANGLE_RAD
    ): Int {
        val dx = tapX - cx
        val dy = tapY - cy
        val r = hypot(dx, dy)
        if (r < radius * 0.12f) {
            return if (dy < -radius * 0.16f) -1 else if (dy > radius * 0.16f) 1 else 0
        }
        val angle = atan2(dy.toDouble(), dx.toDouble())
        val relative = if (faceRight) {
            angle
        } else {
            // Normalize distance from PI (left axis): above center is negative, below center is positive
            var fromLeft = PI - angle
            while (fromLeft > PI) fromLeft -= 2.0 * PI
            while (fromLeft < -PI) fromLeft += 2.0 * PI
            fromLeft
        }
        return (relative / stepAngleRad).roundToInt().coerceIn(-3, 3)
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
 * Distinctive MAWAQEET Dual Opposing Semicircular Duration Selector for Quick Lock.
 *
 * - Strictly two opposing semicircles (left = Hours 00..23, right = Minutes 00..59) facing inward
 *   toward the central colon (`:`), with NO horizontal pill or intersecting bar behind them.
 * - Full-area independent continuous dragging across each entire visible semicircle.
 * - Values aligned precisely with the horizontal selection axis beside `:` are always the
 *   authoritative selected values, synchronized instantaneously with app state and lock logic.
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
                .padding(vertical = 18.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "اسحب نصفي الدائرتين لتحديد المدة بدقة",
                style = MaterialTheme.typography.labelMedium,
                color = tokens.secondaryText,
                textAlign = TextAlign.Center
            )

            // Strictly LTR so left = Hours facing right and right = Minutes facing left symmetrically
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 286.dp, max = 340.dp),
                    contentAlignment = Alignment.Center
                ) {
                    val colonGap = 28.dp
                    val maxRadiusByWidth = ((maxWidth - colonGap - 8.dp) / 2f).coerceIn(118.dp, 168.dp)
                    val radiusDp = minOf(maxRadiusByWidth, 148.dp)
                    val diameterDp = radiusDp * 2f

                    Row(
                        modifier = Modifier.fillMaxSize(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Left semicircle: Hours (00..23), flat vertical side on left, curving right to ':'
                        SingleSemicircleDial(
                            value = hours.coerceIn(DurationDialMath.MIN_HOURS, DurationDialMath.MAX_HOURS),
                            count = DurationDialMath.HOURS_COUNT,
                            unitLabel = "ساعة",
                            faceRight = true,
                            radiusDp = radiusDp,
                            diameterDp = diameterDp,
                            hapticEnabled = hapticEnabled,
                            onValueChange = onHoursChange,
                            testTag = "sakinah_hours_dial"
                        )

                        // Central colon precisely on the horizontal selection axis
                        Column(
                            modifier = Modifier.width(colonGap).fillMaxHeight(),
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

                        // Right semicircle: Minutes (00..59), flat vertical side on right, curving left to ':'
                        SingleSemicircleDial(
                            value = minutes.coerceIn(DurationDialMath.MIN_MINUTES, DurationDialMath.MAX_MINUTES),
                            count = DurationDialMath.MINUTES_COUNT,
                            unitLabel = "دقيقة",
                            faceRight = false,
                            radiusDp = radiusDp,
                            diameterDp = diameterDp,
                            hapticEnabled = hapticEnabled,
                            onValueChange = onMinutesChange,
                            testTag = "sakinah_minutes_dial"
                        )
                    }
                }
            }

            // Live total readout strictly synchronized with authoritative hours & minutes
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = if (totalMins > 0) tokens.goldContainer else MaterialTheme.colorScheme.surfaceVariant
            ) {
                Text(
                    text = if (totalMins > 0) {
                        "${DurationDialMath.formatDurationSummaryAr(hours, minutes)}  •  ${FormatUtils.ltr(String.format(Locale.US, "%02d:%02d", hours, minutes))}"
                    } else {
                        "اختر مدة لا تقل عن دقيقة واحدة"
                    },
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = if (totalMins > 0) tokens.onGoldContainer else tokens.secondaryText,
                    modifier = Modifier
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .testTag("sakinah_duration_readout"),
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

@Composable
private fun SingleSemicircleDial(
    value: Int,
    count: Int,
    unitLabel: String,
    faceRight: Boolean,
    radiusDp: androidx.compose.ui.unit.Dp,
    diameterDp: androidx.compose.ui.unit.Dp,
    hapticEnabled: Boolean,
    onValueChange: (Int) -> Unit,
    testTag: String
) {
    val tokens = LocalMawaqeetTokens.current
    val view = LocalView.current
    val density = LocalDensity.current
    val coroutineScope = rememberCoroutineScope()

    val latestOnValueChange by rememberUpdatedState(onValueChange)
    val latestHaptic by rememberUpdatedState(hapticEnabled)

    // Authoritative continuous wheel index (never reset mid-drag because pointerInput doesn't key on `value`)
    val wheelPos = remember(count) { Animatable(value.toFloat()) }
    var activeDragPos by remember(count) { mutableFloatStateOf(value.toFloat()) }
    var isDragging by remember(count) { mutableStateOf(false) }
    var lastEmittedValue by remember(count) { mutableIntStateOf(DurationDialMath.wrapValue(value, count)) }

    // Synchronize smoothly if external state changes (e.g., preset selected)
    LaunchedEffect(value, isDragging) {
        if (!isDragging) {
            val currentAuthoritative = DurationDialMath.wheelPositionToValue(wheelPos.value, count)
            if (currentAuthoritative != value) {
                val delta = DurationDialMath.shortestWrappedDelta(wheelPos.value, value, count)
                lastEmittedValue = value
                val target = wheelPos.value + delta
                activeDragPos = target
                wheelPos.animateTo(
                    targetValue = target,
                    animationSpec = spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow)
                )
            }
        }
    }

    val radiusPx = with(density) { radiusDp.toPx() }
    val widthPx = radiusPx
    val heightPx = with(density) { diameterDp.toPx() }
    val cy = heightPx / 2f
    val cx = if (faceRight) 0f else widthPx
    val numberRadiusPx = radiusPx * 0.72f

    val ringPrimary = if (tokens.isDark) tokens.gold.copy(alpha = 0.78f) else MaterialTheme.colorScheme.primary
    val ringSubtle = tokens.gold.copy(alpha = if (tokens.isDark) 0.28f else 0.34f)
    val surfaceGlow = if (tokens.isDark) {
        MaterialTheme.colorScheme.surfaceContainerHigh
    } else {
        MaterialTheme.colorScheme.surfaceContainerLowest
    }
    val selectedTextColor = if (tokens.isDark) tokens.goldText else MaterialTheme.colorScheme.primary
    val neighborTextColor = tokens.secondaryText
    val discTint = tokens.gold.copy(alpha = if (tokens.isDark) 0.16f else 0.13f)

    fun emitIfChanged(pos: Float) {
        val next = DurationDialMath.wheelPositionToValue(pos, count)
        if (next != lastEmittedValue) {
            lastEmittedValue = next
            latestOnValueChange(next)
            if (latestHaptic) {
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            }
        }
    }

    val digitLabels = remember(count) {
        Array(count.coerceAtLeast(1)) { i -> String.format(Locale.US, "%02d", i) }
    }

    Box(
        modifier = Modifier
            .size(width = radiusDp, height = diameterDp)
            .clipToBounds()
            .testTag(testTag)
            .semantics {
                contentDescription = if (faceRight) "اختيار الساعات" else "اختيار الدقائق"
                stateDescription = String.format(Locale.US, "%02d %s", DurationDialMath.wheelPositionToValue(wheelPos.value, count), unitLabel)
            }
            // Tap anywhere in the semicircle above/below center axis to jump that slot straight to the colon
            .pointerInput(count, radiusPx, heightPx, faceRight) {
                detectTapGestures { offset ->
                    val stepOffset = DurationDialMath.tapOffsetSteps(
                        cx = cx,
                        cy = cy,
                        radius = radiusPx,
                        tapX = offset.x,
                        tapY = offset.y,
                        faceRight = faceRight
                    )
                    if (stepOffset != 0) {
                        coroutineScope.launch {
                            val target = wheelPos.value.roundToInt() + stepOffset
                            val nextVal = DurationDialMath.wrapValue(target, count)
                            lastEmittedValue = nextVal
                            activeDragPos = target.toFloat()
                            latestOnValueChange(nextVal)
                            if (latestHaptic) {
                                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            }
                            wheelPos.animateTo(
                                targetValue = target.toFloat(),
                                animationSpec = spring(dampingRatio = 0.80f, stiffness = Spring.StiffnessMedium)
                            )
                            val normalized = DurationDialMath.wrapValue(target, count).toFloat()
                            activeDragPos = normalized
                            wheelPos.snapTo(normalized)
                        }
                    }
                }
            }
            // Independent continuous dragging over the ENTIRE visible semicircular surface
            .pointerInput(count, radiusPx, heightPx, faceRight) {
                val velocityTracker = VelocityTracker()
                detectDragGestures(
                    onDragStart = {
                        isDragging = true
                        activeDragPos = wheelPos.value
                        velocityTracker.resetTracking()
                        coroutineScope.launch { wheelPos.stop() }
                    },
                    onDragEnd = {
                        val velY = velocityTracker.calculateVelocity().y
                        // Continue in the exact same vertical direction as the flick:
                        // downward flick (velY > 0) -> negative steps -> numbers move DOWN.
                        // upward flick (velY < 0) -> positive steps -> numbers move UP.
                        val momentumSteps = (-velY / (radiusPx * 11f)).coerceIn(-3f, 3f)
                        val startPos = activeDragPos
                        val snapTarget = (startPos + momentumSteps).roundToInt()
                        coroutineScope.launch {
                            wheelPos.snapTo(startPos)
                            emitIfChanged(snapTarget.toFloat())
                            wheelPos.animateTo(
                                targetValue = snapTarget.toFloat(),
                                animationSpec = spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow)
                            )
                            // Re-normalize internally after settle so wheelPos never grows huge
                            val normalized = DurationDialMath.wrapValue(snapTarget, count).toFloat()
                            activeDragPos = normalized
                            wheelPos.snapTo(normalized)
                            isDragging = false
                        }
                    },
                    onDragCancel = {
                        val startPos = activeDragPos
                        val snapTarget = startPos.roundToInt()
                        coroutineScope.launch {
                            wheelPos.snapTo(startPos)
                            emitIfChanged(snapTarget.toFloat())
                            wheelPos.animateTo(
                                targetValue = snapTarget.toFloat(),
                                animationSpec = spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow)
                            )
                            val normalized = DurationDialMath.wrapValue(snapTarget, count).toFloat()
                            activeDragPos = normalized
                            wheelPos.snapTo(normalized)
                            isDragging = false
                        }
                    },
                    onDrag = { change, _ ->
                        change.consume()
                        velocityTracker.addPosition(change.uptimeMillis, change.position)
                        val stepDelta = DurationDialMath.computeSemicircleStepDelta(
                            cx = cx,
                            cy = cy,
                            radius = radiusPx,
                            prevX = change.previousPosition.x,
                            prevY = change.previousPosition.y,
                            currX = change.position.x,
                            currY = change.position.y,
                            faceRight = faceRight
                        )
                        if (stepDelta != 0f) {
                            val nextPos = activeDragPos + stepDelta
                            activeDragPos = nextPos
                            emitIfChanged(nextPos)
                        }
                    }
                )
            }
    ) {
        // Semicircular warm radial disc, curved rim, active sweep, and subtle ticks (strictly half-circle!)
        Canvas(modifier = Modifier.fillMaxSize()) {
            val r = size.minDimension.coerceAtLeast(1f)
            val drawCx = if (faceRight) 0f else size.width
            val drawCy = size.height / 2f
            val arcOuterR = r - 2.dp.toPx()
            val arcRectTopLeft = Offset(drawCx - arcOuterR, drawCy - arcOuterR)
            val arcRectSize = Size(arcOuterR * 2f, arcOuterR * 2f)

            // Warm ivory/gold radial gradient clipped strictly to the semicircle
            val sweepStart = if (faceRight) -90f else 90f
            drawArc(
                brush = Brush.radialGradient(
                    colors = listOf(
                        surfaceGlow.copy(alpha = 0.98f),
                        discTint,
                        discTint.copy(alpha = 0.24f),
                        Color.Transparent
                    ),
                    center = Offset(drawCx, drawCy),
                    radius = arcOuterR * 1.02f
                ),
                startAngle = sweepStart,
                sweepAngle = 180f,
                useCenter = true,
                topLeft = arcRectTopLeft,
                size = arcRectSize
            )

            // Soft glowing crescent highlight behind the central axis apex (NO rectangle!)
            val apexHighlight = if (faceRight) -24f else 156f
            drawArc(
                color = tokens.gold.copy(alpha = if (tokens.isDark) 0.14f else 0.10f),
                startAngle = apexHighlight,
                sweepAngle = 48f,
                useCenter = false,
                topLeft = Offset(drawCx - arcOuterR * 0.72f, drawCy - arcOuterR * 0.72f),
                size = Size(arcOuterR * 1.44f, arcOuterR * 1.44f),
                style = Stroke(width = 34.dp.toPx(), cap = StrokeCap.Round)
            )

            // Thin continuous semicircular rim
            drawArc(
                color = ringSubtle,
                startAngle = sweepStart,
                sweepAngle = 180f,
                useCenter = false,
                topLeft = arcRectTopLeft,
                size = arcRectSize,
                style = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round)
            )

            // Emphasized active arc sweep centered on the horizontal colon axis
            val activeSweepStart = if (faceRight) -44f else 136f
            drawArc(
                color = ringPrimary.copy(alpha = if (isDragging) 0.85f else 0.58f),
                startAngle = activeSweepStart,
                sweepAngle = 88f,
                useCenter = false,
                topLeft = arcRectTopLeft,
                size = arcRectSize,
                style = Stroke(width = 2.8.dp.toPx(), cap = StrokeCap.Round)
            )

            // Subtle curved tick marks around the semicircle edge; center tick locks onto y == cy
            for (slot in -3..3) {
                val angleDeg = (if (faceRight) 0.0 else 180.0) +
                    (if (faceRight) slot * DurationDialMath.STEP_ANGLE_DEG else -slot * DurationDialMath.STEP_ANGLE_DEG)
                val rad = Math.toRadians(angleDeg)
                val tickLen = if (slot == 0) 9.dp.toPx() else 5.dp.toPx()
                val outerTickR = arcOuterR - 1.dp.toPx()
                val innerTickR = outerTickR - tickLen
                drawLine(
                    color = if (slot == 0) ringPrimary else ringSubtle.copy(alpha = 0.85f),
                    start = Offset(
                        x = drawCx + (cos(rad) * innerTickR).toFloat(),
                        y = drawCy + (sin(rad) * innerTickR).toFloat()
                    ),
                    end = Offset(
                        x = drawCx + (cos(rad) * outerTickR).toFloat(),
                        y = drawCy + (sin(rad) * outerTickR).toFloat()
                    ),
                    strokeWidth = if (slot == 0) 2.6.dp.toPx() else 1.2.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }

            // Subtle vertical diameter fade edge framing the semicircle cleanly
            val edgeX = if (faceRight) 0.5.dp.toPx() else size.width - 0.5.dp.toPx()
            drawLine(
                brush = Brush.verticalGradient(
                    colors = listOf(Color.Transparent, ringSubtle.copy(alpha = 0.30f), Color.Transparent),
                    startY = drawCy - arcOuterR,
                    endY = drawCy + arcOuterR
                ),
                start = Offset(edgeX, drawCy - arcOuterR),
                end = Offset(edgeX, drawCy + arcOuterR),
                strokeWidth = 1.dp.toPx()
            )
        }

        // Exact axis-centered curved labels using custom Layout (zero Box/touch-target offset distortion!)
        // Read activeDragPos directly while dragging so numbers track the finger with zero coroutine lag.
        val currentPos = if (isDragging) activeDragPos else wheelPos.value
        val centerIndex = currentPos.roundToInt()
        val frac = currentPos - centerIndex
        val visibleSlots = -4..4
        val centerFontSize = (34f + ((radiusDp.value - 118f) * 0.14f)).coerceIn(33f, 40f)

        Layout(
            modifier = Modifier.fillMaxSize(),
            content = {
                for (slot in visibleSlots) {
                    val absSlot = centerIndex + slot
                    val displayVal = DurationDialMath.wrapValue(absSlot, count)
                    val delta = slot - frac
                    val absDelta = abs(delta)
                    val isCenter = absDelta < 0.35f
                    val fontSizeSp = (centerFontSize - absDelta * 6.8f).coerceAtLeast(12f).sp
                    val alpha = (1f - absDelta * 0.25f).coerceIn(0f, 1f)
                    Text(
                        text = digitLabels.getOrElse(displayVal) { String.format(Locale.US, "%02d", displayVal) },
                        style = MaterialTheme.typography.headlineMedium.copy(
                            fontSize = fontSizeSp,
                            fontWeight = if (isCenter) FontWeight.Bold else FontWeight.Medium,
                            fontFeatureSettings = "tnum",
                            color = (if (isCenter) selectedTextColor else neighborTextColor).copy(alpha = alpha)
                        ),
                        maxLines = 1
                    )
                }
                // Last child: unit label ("ساعة" / "دقيقة") neatly placed inside the inner flat half
                Text(
                    text = unitLabel,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = tokens.goldText,
                    maxLines = 1
                )
            }
        ) { measurables, constraints ->
            val w = constraints.maxWidth
            val h = constraints.maxHeight
            val placeables = measurables.map { it.measure(Constraints()) }
            val unitPlaceable = placeables.last()
            val numberPlaceables = placeables.dropLast(1)

            layout(w, h) {
                val layoutCx = if (faceRight) 0f else w.toFloat()
                val layoutCy = h / 2f
                val numR = radiusPx * 0.72f

                numberPlaceables.forEachIndexed { idx, placeable ->
                    val slot = visibleSlots.first + idx
                    val delta = slot - frac
                    val absDelta = abs(delta)
                    if (absDelta <= 4.1f) {
                        val pt = DurationDialMath.slotPosition(
                            cx = layoutCx,
                            cy = layoutCy,
                            radius = numR,
                            slotDelta = delta,
                            faceRight = faceRight
                        )
                        placeable.placeRelative(
                            x = (pt.x - placeable.width / 2f).roundToInt(),
                            y = (pt.y - placeable.height / 2f).roundToInt()
                        )
                    }
                }

                // Place unit label on the exact horizontal axis near the outer edge, safely clear of selected number
                val unitX = if (faceRight) {
                    (radiusPx * 0.14f).roundToInt()
                } else {
                    (w - radiusPx * 0.14f - unitPlaceable.width).roundToInt()
                }
                unitPlaceable.placeRelative(
                    x = unitX,
                    y = (layoutCy - unitPlaceable.height / 2f).roundToInt()
                )
            }
        }
    }
}
