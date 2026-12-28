package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.example.domain.format.FormatUtils
import com.example.ui.theme.LocalMawaqeetTokens
import kotlin.math.*

/**
 * Pure LTR-geometric dial coordinate mapper used by [CircularTimePickerDialog] and regression tests.
 * Keeps visual labels, clock hand, and touch points strictly aligned even inside an Arabic RTL UI.
 */
object ClockDialMath {
    data class DialPoint(val x: Float, val y: Float)

    /** Returns normalized angle in degrees [0, 360) clockwise from 12 o'clock (top). */
    fun pointToClockDegrees(x: Float, y: Float, width: Float, height: Float): Double {
        val cx = width / 2f
        val cy = height / 2f
        val dx = x - cx
        val dy = y - cy
        var angle = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())) + 90.0
        if (angle < 0.0) angle += 360.0
        if (angle >= 360.0) angle -= 360.0
        return angle
    }

    /** Returns the (x, y) offset relative to center for a label at [clockDegrees] and [radius]. */
    fun clockDegreesToOffset(clockDegrees: Double, radius: Float): DialPoint {
        val rad = Math.toRadians(clockDegrees - 90.0)
        return DialPoint(
            x = (cos(rad) * radius).toFloat(),
            y = (sin(rad) * radius).toFloat()
        )
    }

    /** Maps a touch coordinate on the dial to minute (0..59). */
    fun pointToMinute(x: Float, y: Float, width: Float, height: Float): Int {
        val deg = pointToClockDegrees(x, y, width, height)
        return ((deg / 6.0).roundToInt()) % 60
    }

    /** Maps a touch coordinate on the dial to 12-hour value (1..12) converted to 0..23 using [isPm]. */
    fun pointToHour12As24(x: Float, y: Float, width: Float, height: Float, isPm: Boolean): Int {
        val deg = pointToClockDegrees(x, y, width, height)
        val slot = ((deg / 30.0).roundToInt()) % 12
        val h12 = if (slot == 0) 12 else slot
        return if (isPm) (if (h12 == 12) 12 else h12 + 12) else (if (h12 == 12) 0 else h12)
    }

    /**
     * Maps a touch coordinate on the 24-hour dual-ring dial to hour (0..23).
     * Outer ring = 1..12; Inner ring = 13..23 and 24->0.
     */
    fun pointToHour24(x: Float, y: Float, width: Float, height: Float): Int {
        val cx = width / 2f
        val cy = height / 2f
        val dist = hypot(x - cx, y - cy)
        val maxR = min(cx, cy)
        val deg = pointToClockDegrees(x, y, width, height)
        val slot = ((deg / 30.0).roundToInt()) % 12
        val outer = dist > maxR * 0.60f
        return if (outer) {
            if (slot == 0) 12 else slot
        } else {
            if (slot == 0) 0 else slot + 12
        }
    }
}

/**
 * Custom Soft Geometric circular time picker:
 * - 24h mode shows hours 1..24
 * - 12h mode shows AM/PM + 1..12
 * - Minutes show 00,05..55 references while supporting exact 00..59 selection via drag or tap
 * - Digital manual editing preserves selected value
 * - Selecting an hour automatically advances to minutes
 * - Saves ONLY when pressing "تم"; "إلغاء" or outside tap dismisses without saving
 * - Dial coordinates are strictly pinned to LTR + absoluteOffset so RTL never mirrors hours!
 */
@Composable
fun CircularTimePickerDialog(
    initialHour24: Int,
    initialMinute: Int,
    use24Hour: Boolean,
    title: String = "اختيار الوقت",
    onDismiss: () -> Unit,
    onConfirm: (hour24: Int, minute: Int) -> Unit
) {
    val tokens = LocalMawaqeetTokens.current
    var selectingMinutes by remember { mutableStateOf(false) }
    var isPm by remember { mutableStateOf(initialHour24 >= 12) }
    var hour24 by remember { mutableStateOf(initialHour24.coerceIn(0, 23)) }
    var minute by remember { mutableStateOf(initialMinute.coerceIn(0, 59)) }
    var manualEntry by remember { mutableStateOf(false) }

    val displayHour12 = remember(hour24) {
        when {
            hour24 == 0 -> 12
            hour24 > 12 -> hour24 - 12
            else -> hour24
        }
    }
    var hourText by remember { mutableStateOf(if (use24Hour) (if (hour24 == 0) 24 else hour24).toString() else displayHour12.toString()) }
    var minText by remember { mutableStateOf("%02d".format(minute)) }
    var manualError by remember { mutableStateOf<String?>(null) }

    fun validateManual(): Boolean {
        if (!manualEntry) {
            manualError = null
            return true
        }
        val h = hourText.toIntOrNull()
        val m = minText.toIntOrNull()
        val hValid = if (use24Hour) (h != null && h in 0..24) else (h != null && h in 1..12)
        val mValid = m != null && m in 0..59
        return when {
            !hValid -> {
                manualError = if (use24Hour) "أدخل ساعة بين 0 و24" else "أدخل ساعة بين 1 و12"
                false
            }
            !mValid -> {
                manualError = "أدخل دقيقة بين 0 و59"
                false
            }
            else -> {
                manualError = null
                hour24 = if (use24Hour) {
                    if (h == 24) 0 else h!!
                } else {
                    if (isPm) (if (h == 12) 12 else h!! + 12) else (if (h == 12) 0 else h!!)
                }
                minute = m!!
                true
            }
        }
    }

    fun syncTexts() {
        hourText = if (use24Hour) (if (hour24 == 0) 24 else hour24).toString() else {
            when {
                hour24 == 0 -> 12
                hour24 > 12 -> hour24 - 12
                else -> hour24
            }.toString()
        }
        minText = "%02d".format(minute)
    }

    Dialog(onDismissRequest = onDismiss) {
        MawaqeetCard(
            modifier = Modifier.fillMaxWidth().widthIn(max = 360.dp),
            cornerRadius = tokens.corners.hero,
            contentPadding = 20.dp
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(12.dp))

            // Digital Display Header (tap hour or minute to switch; toggle manual edit)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (!use24Hour) {
                    Column(modifier = Modifier.padding(end = 10.dp)) {
                        listOf(false to "ص", true to "م").forEach { (pmVal, lbl) ->
                            val active = isPm == pmVal
                            Box(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(tokens.corners.small))
                                    .background(if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant)
                                    .clickable {
                                        isPm = pmVal
                                        hour24 = when {
                                            pmVal && hour24 < 12 -> hour24 + 12
                                            !pmVal && hour24 >= 12 -> hour24 - 12
                                            else -> hour24
                                        }
                                        syncTexts()
                                    }
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    lbl,
                                    color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                            if (!pmVal) Spacer(Modifier.height(4.dp))
                        }
                    }
                }

                if (manualEntry) {
                    OutlinedTextField(
                        value = hourText,
                        onValueChange = { v ->
                            val clean = v.filter { it.isDigit() }.take(2)
                            hourText = clean
                            manualError = null
                            val n = clean.toIntOrNull()
                            if (n != null) {
                                hour24 = if (use24Hour) {
                                    when (n) {
                                        24 -> 0
                                        in 0..23 -> n
                                        else -> hour24
                                    }
                                } else {
                                    if (n in 1..12) {
                                        if (isPm) (if (n == 12) 12 else n + 12)
                                        else (if (n == 12) 0 else n)
                                    } else hour24
                                }
                            }
                        },
                        isError = manualError != null && (hourText.toIntOrNull()?.let { if (use24Hour) it !in 0..24 else it !in 1..12 } ?: true),
                        label = { Text("ساعة") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.width(86.dp).testTag("time_picker_manual_hour")
                    )
                    Text(" : ", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(horizontal = 6.dp))
                    OutlinedTextField(
                        value = minText,
                        onValueChange = { v ->
                            val clean = v.filter { it.isDigit() }.take(2)
                            minText = clean
                            manualError = null
                            val n = clean.toIntOrNull()
                            if (n != null && n in 0..59) minute = n
                        },
                        isError = manualError != null && (minText.toIntOrNull()?.let { it !in 0..59 } ?: true),
                        label = { Text("دقيقة") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.width(86.dp).testTag("time_picker_manual_minute")
                    )
                } else {
                    val hDisplay = if (use24Hour) "%02d".format(if (hour24 == 0) 24 else hour24) else "%02d".format(displayHour12)
                    val mDisplay = "%02d".format(minute)

                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(tokens.corners.medium))
                            .background(if (selectingMinutes) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant)
                            .clickable { selectingMinutes = true }
                            .padding(horizontal = 16.dp, vertical = 10.dp)
                    ) {
                        Text(
                            text = FormatUtils.ltr(mDisplay),
                            style = MaterialTheme.typography.displaySmall,
                            color = if (selectingMinutes) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Text(" : ", style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.onSurface)
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(tokens.corners.medium))
                            .background(if (!selectingMinutes) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant)
                            .clickable { selectingMinutes = false }
                            .padding(horizontal = 16.dp, vertical = 10.dp)
                    ) {
                        Text(
                            text = FormatUtils.ltr(hDisplay),
                            style = MaterialTheme.typography.displaySmall,
                            color = if (!selectingMinutes) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
            if (manualEntry && manualError != null) {
                Text(
                    text = manualError!!,
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.errorColor,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                )
            }

            Spacer(Modifier.height(6.dp))
            TextButton(
                onClick = {
                    syncTexts()
                    manualEntry = !manualEntry
                },
                modifier = Modifier.align(Alignment.CenterHorizontally)
            ) {
                Text(if (manualEntry) "العودة إلى الساعة الدائرية" else "إدخال الوقت يدوياً")
            }

            if (!manualEntry) {
                Spacer(Modifier.height(8.dp))
                val primaryColor = MaterialTheme.colorScheme.primary
                val onPrimary = MaterialTheme.colorScheme.onPrimary
                val trackColor = MaterialTheme.colorScheme.surfaceVariant
                val labelColor = MaterialTheme.colorScheme.onSurface

                // Strictly pin clock dial geometry to LTR so labels, hand, and touch points never mirror in RTL!
                CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr) {
                    BoxWithConstraints(
                        modifier = Modifier
                            .size(248.dp)
                            .align(Alignment.CenterHorizontally)
                            .testTag("circular_time_picker_dial")
                    ) {
                        val dialMin = minOf(maxWidth, maxHeight)
                        val outerRadiusDp = dialMin * 0.39f
                        val innerRadiusDp = dialMin * 0.26f

                        fun updateFromOffset(offset: Offset, width: Float, height: Float, finishStep: Boolean) {
                            if (selectingMinutes) {
                                minute = ClockDialMath.pointToMinute(offset.x, offset.y, width, height)
                                syncTexts()
                            } else if (use24Hour) {
                                hour24 = ClockDialMath.pointToHour24(offset.x, offset.y, width, height)
                                syncTexts()
                                if (finishStep) selectingMinutes = true
                            } else {
                                hour24 = ClockDialMath.pointToHour12As24(offset.x, offset.y, width, height, isPm)
                                syncTexts()
                                if (finishStep) selectingMinutes = true
                            }
                        }

                        val selectedAngleRad = remember(selectingMinutes, hour24, minute, use24Hour, displayHour12) {
                            val deg = if (selectingMinutes) minute * 6.0 - 90.0
                            else if (use24Hour) (hour24 % 12) * 30.0 - 90.0
                            else (displayHour12 % 12) * 30.0 - 90.0
                            Math.toRadians(deg)
                        }
                        val isInnerRing24 = !selectingMinutes && use24Hour && (hour24 == 0 || hour24 >= 13)

                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(CircleShape)
                                .background(trackColor.copy(alpha = 0.72f))
                                .border(1.dp, tokens.cardBorderColor, CircleShape)
                                .pointerInput(selectingMinutes, use24Hour, isPm) {
                                    detectTapGestures { offset ->
                                        updateFromOffset(offset, size.width.toFloat(), size.height.toFloat(), finishStep = true)
                                    }
                                }
                                .pointerInput(selectingMinutes, use24Hour, isPm) {
                                    detectDragGestures(
                                        onDrag = { change, _ ->
                                            change.consume()
                                            updateFromOffset(change.position, size.width.toFloat(), size.height.toFloat(), finishStep = false)
                                        },
                                        onDragEnd = {
                                            if (!selectingMinutes) selectingMinutes = true
                                        }
                                    )
                                }
                        ) {
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val cx = size.width / 2f
                                val cy = size.height / 2f
                                val r = if (isInnerRing24) size.minDimension * 0.26f else size.minDimension * 0.39f
                                val endX = cx + cos(selectedAngleRad).toFloat() * r
                                val endY = cy + sin(selectedAngleRad).toFloat() * r
                                drawLine(primaryColor, Offset(cx, cy), Offset(endX, endY), strokeWidth = 5f)
                                drawCircle(primaryColor, radius = 9f, center = Offset(cx, cy))
                                drawCircle(primaryColor, radius = 28f, center = Offset(endX, endY))
                            }

                            if (selectingMinutes) {
                                for (i in 0 until 12) {
                                    val minVal = i * 5
                                    val pt = ClockDialMath.clockDegreesToOffset(i * 30.0, outerRadiusDp.value)
                                    val isSel = minute == minVal
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.Center)
                                            .absoluteOffset(x = pt.x.dp, y = pt.y.dp)
                                            .size(34.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = FormatUtils.ltr("%02d".format(minVal)),
                                            style = MaterialTheme.typography.labelLarge,
                                            color = if (isSel) onPrimary else labelColor,
                                            fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                                            textAlign = TextAlign.Center
                                        )
                                    }
                                }
                            } else if (use24Hour) {
                                // Outer ring: 1..12
                                for (i in 1..12) {
                                    val pt = ClockDialMath.clockDegreesToOffset((i % 12) * 30.0, outerRadiusDp.value)
                                    val isSel = hour24 == i
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.Center)
                                            .absoluteOffset(x = pt.x.dp, y = pt.y.dp)
                                            .size(32.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = FormatUtils.ltr(i.toString()),
                                            style = MaterialTheme.typography.labelLarge,
                                            color = if (isSel) onPrimary else labelColor,
                                            fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium
                                        )
                                    }
                                }
                                // Inner ring: 13..24
                                for (i in 13..24) {
                                    val mapped = if (i == 24) 0 else i
                                    val pt = ClockDialMath.clockDegreesToOffset((i % 12) * 30.0, innerRadiusDp.value)
                                    val isSel = hour24 == mapped
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.Center)
                                            .absoluteOffset(x = pt.x.dp, y = pt.y.dp)
                                            .size(30.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = FormatUtils.ltr(i.toString()),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (isSel) onPrimary else labelColor.copy(alpha = 0.80f),
                                            fontWeight = if (isSel) FontWeight.Bold else FontWeight.Normal
                                        )
                                    }
                                }
                            } else {
                                for (i in 1..12) {
                                    val pt = ClockDialMath.clockDegreesToOffset((i % 12) * 30.0, outerRadiusDp.value)
                                    val isSel = displayHour12 == i
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.Center)
                                            .absoluteOffset(x = pt.x.dp, y = pt.y.dp)
                                            .size(32.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = FormatUtils.ltr(i.toString()),
                                            style = MaterialTheme.typography.labelLarge,
                                            color = if (isSel) onPrimary else labelColor,
                                            fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = if (selectingMinutes) "اسحب أو اضغط لاختيار أي دقيقة من 00 إلى 59" else "اختر الساعة للانتقال تلقائياً إلى الدقائق",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Spacer(Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("time_picker_cancel")
                ) {
                    Text("إلغاء")
                }
                Button(
                    onClick = { if (validateManual()) onConfirm(hour24, minute) },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("time_picker_done")
                ) {
                    Text("تم")
                }
            }
        }
    }
}
