package com.example.platform

import android.content.Context
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.example.ui.theme.LocalMawaqeetTokens
import kotlin.math.hypot

/**
 * Local App Lock helpers:
 * - Biometric availability & BiometricPrompt authentication (FragmentActivity required)
 * - Pure helpers for timeout enforcement and pattern serialization (never stored raw; hashed via PBKDF2+salt)
 * - Accessible 3x3 Canvas PatternLockGrid
 */
object AppLockHelper {

    fun isBiometricAvailable(context: Context): Boolean {
        val manager = BiometricManager.from(context)
        val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or
            BiometricManager.Authenticators.BIOMETRIC_WEAK
        return manager.canAuthenticate(authenticators) == BiometricManager.BIOMETRIC_SUCCESS
    }

    fun biometricStatusTextAr(context: Context): String {
        val manager = BiometricManager.from(context)
        val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or
            BiometricManager.Authenticators.BIOMETRIC_WEAK
        return when (manager.canAuthenticate(authenticators)) {
            BiometricManager.BIOMETRIC_SUCCESS -> "البصمة / المصادقة الحيوية متاحة وجاهزة."
            BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE -> "هذا الجهاز لا يدعم المصادقة الحيوية."
            BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE -> "المستشعر الحيوي غير متاح حالياً."
            BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> "لا توجد بصمة مسجلة في إعدادات النظام."
            else -> "المصادقة الحيوية غير متاحة حالياً."
        }
    }

    fun promptBiometric(
        activity: FragmentActivity,
        title: String = "فتح تطبيق مواقيت",
        subtitle: String = "استخدم البصمة أو المصادقة الحيوية للمتابعة",
        negativeText: String = "استخدام الرمز أو النمط",
        onSuccess: () -> Unit,
        onFallbackOrError: (String) -> Unit
    ) {
        if (!isBiometricAvailable(activity)) {
            onFallbackOrError(biometricStatusTextAr(activity))
            return
        }
        val executor = ContextCompat.getMainExecutor(activity)
        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                super.onAuthenticationSucceeded(result)
                onSuccess()
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                super.onAuthenticationError(errorCode, errString)
                onFallbackOrError(errString.toString())
            }

            override fun onAuthenticationFailed() {
                super.onAuthenticationFailed()
                onFallbackOrError("لم تتم مطابقة البصمة. حاول مرة أخرى أو استخدم الرمز البديل.")
            }
        }
        val prompt = BiometricPrompt(activity, executor, callback)
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setNegativeButtonText(negativeText)
            .setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or
                    BiometricManager.Authenticators.BIOMETRIC_WEAK
            )
            .build()
        prompt.authenticate(info)
    }

    fun serializePattern(nodes: List<Int>): String = nodes.joinToString("-")

    fun shouldRelock(lastBackgroundedMillis: Long, nowMillis: Long, timeoutSeconds: Int): Boolean {
        if (lastBackgroundedMillis <= 0L) return false
        val elapsedMs = (nowMillis - lastBackgroundedMillis).coerceAtLeast(0L)
        return elapsedMs >= timeoutSeconds.coerceAtLeast(0) * 1000L
    }
}

@Composable
fun PatternLockGrid(
    onPatternComplete: (List<Int>) -> Unit,
    modifier: Modifier = Modifier,
    minNodes: Int = 4
) {
    val tokens = LocalMawaqeetTokens.current
    var selectedNodes by remember { mutableStateOf(listOf<Int>()) }
    var dragPos by remember { mutableStateOf<Offset?>(null) }

    val nodeColor = tokens.gold
    val idleColor = tokens.cardBorderColor
    val lineColor = tokens.goldText

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .widthIn(max = 260.dp)
            .aspectRatio(1f)
            .testTag("pattern_lock_grid")
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { start ->
                        selectedNodes = emptyList()
                        dragPos = start
                        findHitNode(start, size.width.toFloat(), size.height.toFloat())?.let {
                            selectedNodes = listOf(it)
                        }
                    },
                    onDrag = { change, _ ->
                        change.consume()
                        val pos = change.position
                        dragPos = pos
                        val hit = findHitNode(pos, size.width.toFloat(), size.height.toFloat())
                        if (hit != null && hit !in selectedNodes) {
                            selectedNodes = selectedNodes + hit
                        }
                    },
                    onDragEnd = {
                        val completed = selectedNodes
                        dragPos = null
                        if (completed.size >= minNodes) {
                            onPatternComplete(completed)
                        }
                        selectedNodes = emptyList()
                    },
                    onDragCancel = {
                        dragPos = null
                        selectedNodes = emptyList()
                    }
                )
            }
    ) {
        val centers = (0 until 9).map { idx -> nodeCenter(idx, size.width, size.height) }

        // Connecting lines
        for (i in 0 until selectedNodes.size - 1) {
            drawLine(
                color = lineColor,
                start = centers[selectedNodes[i]],
                end = centers[selectedNodes[i + 1]],
                strokeWidth = 6.dp.toPx(),
                cap = StrokeCap.Round
            )
        }
        val activeDrag = dragPos
        if (activeDrag != null && selectedNodes.isNotEmpty()) {
            drawLine(
                color = lineColor.copy(alpha = 0.6f),
                start = centers[selectedNodes.last()],
                end = activeDrag,
                strokeWidth = 4.dp.toPx(),
                cap = StrokeCap.Round
            )
        }

        // 3x3 Dots
        centers.forEachIndexed { idx, center ->
            val isSelected = idx in selectedNodes
            if (isSelected) {
                drawCircle(
                    color = nodeColor.copy(alpha = 0.25f),
                    radius = 22.dp.toPx(),
                    center = center
                )
            }
            drawCircle(
                color = if (isSelected) nodeColor else idleColor,
                radius = if (isSelected) 11.dp.toPx() else 8.dp.toPx(),
                center = center
            )
        }
    }
}

private fun nodeCenter(idx: Int, width: Float, height: Float): Offset {
    val row = idx / 3
    val col = idx % 3
    val x = width * (col + 0.5f) / 3f
    val y = height * (row + 0.5f) / 3f
    return Offset(x, y)
}

private fun findHitNode(point: Offset, width: Float, height: Float): Int? {
    val threshold = minOf(width, height) / 6.2f
    for (idx in 0 until 9) {
        val c = nodeCenter(idx, width, height)
        if (hypot(point.x - c.x, point.y - c.y) <= threshold) return idx
    }
    return null
}
