package com.example.platform

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import kotlin.math.min

/** Resolved logical widget size in density-independent pixels (dp). */
data class WidgetDimensionsDp(
    val widthDp: Float,
    val heightDp: Float
) {
    val aspectRatio: Float get() = (widthDp / heightDp.coerceAtLeast(1f)).coerceIn(0.25f, 6.0f)
    val isCompactWidth: Boolean get() = widthDp < 200f
    val isCompactHeight: Boolean get() = heightDp < 96f
    val isExpanded: Boolean get() = widthDp >= 290f && heightDp >= 140f
}

/**
 * Pure math + high-DPI Canvas renderer for all 6 MAWAQEET home-screen widgets.
 *
 * Eliminates stretched fixed-size bitmaps and oval/pixelated rounded corners by generating
 * a density-aware surface bitmap matching the widget's exact current aspect ratio from
 * [AppWidgetManager.getAppWidgetOptions] (including API 31+ `OPTION_APPWIDGET_SIZES`).
 */
object WidgetSurfaceRenderer {

    private const val MAX_BITMAP_SIDE_PX = 1200
    private const val MAX_BITMAP_AREA_PX = 520_000L

    fun resolveDimensionsDp(
        options: Bundle?,
        defaultWidthDp: Int,
        defaultHeightDp: Int,
        isLandscape: Boolean = false
    ): WidgetDimensionsDp {
        if (options == null) {
            return WidgetDimensionsDp(defaultWidthDp.toFloat(), defaultHeightDp.toFloat())
        }

        val sizesList: List<SizeF> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            @Suppress("DEPRECATION")
            (options.getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES))
                ?.filter { it.width > 0f && it.height > 0f }
                .orEmpty()
        } else {
            emptyList()
        }

        if (sizesList.isNotEmpty()) {
            val chosen = if (isLandscape) {
                sizesList.maxByOrNull { it.width / it.height.coerceAtLeast(1f) }
            } else {
                sizesList.minByOrNull { it.width / it.height.coerceAtLeast(1f) }
            }
            if (chosen != null) {
                return WidgetDimensionsDp(
                    widthDp = chosen.width.coerceIn(72f, 960f),
                    heightDp = chosen.height.coerceIn(40f, 960f)
                )
            }
        }

        val minW = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0)
        val maxW = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 0)
        val minH = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0)
        val maxH = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0)

        val resolvedW = if (isLandscape) {
            maxOf(maxW, minW).takeIf { it > 0 } ?: defaultWidthDp
        } else {
            minW.takeIf { it > 0 } ?: maxW.takeIf { it > 0 } ?: defaultWidthDp
        }
        val resolvedH = if (isLandscape) {
            minH.takeIf { it > 0 } ?: maxH.takeIf { it > 0 } ?: defaultHeightDp
        } else {
            maxH.takeIf { it > 0 } ?: minH.takeIf { it > 0 } ?: defaultHeightDp
        }
        return WidgetDimensionsDp(
            widthDp = resolvedW.toFloat().coerceIn(72f, 960f),
            heightDp = resolvedH.toFloat().coerceIn(40f, 960f)
        )
    }

    fun resolveDimensionsDp(
        context: Context,
        options: Bundle?,
        defaultWidthDp: Int,
        defaultHeightDp: Int
    ): WidgetDimensionsDp {
        val isLandscape = context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        return resolveDimensionsDp(options, defaultWidthDp, defaultHeightDp, isLandscape)
    }

    /**
     * Computes exact-aspect-ratio bitmap pixel dimensions scaled for [density] while remaining
     * within safe RemoteViews Binder IPC limits so corners stay perfectly circular on resize.
     */
    fun computeSurfaceBitmapSize(
        widthDp: Float,
        heightDp: Float,
        density: Float,
        maxSidePx: Int = MAX_BITMAP_SIDE_PX,
        maxAreaPx: Long = MAX_BITMAP_AREA_PX
    ): Pair<Int, Int> {
        val safeDensity = density.coerceIn(1.0f, 4.0f)
        var pxW = (widthDp.coerceAtLeast(48f) * safeDensity)
        var pxH = (heightDp.coerceAtLeast(32f) * safeDensity)

        val longest = maxOf(pxW, pxH)
        if (longest > maxSidePx) {
            val scale = maxSidePx.toFloat() / longest
            pxW *= scale
            pxH *= scale
        }
        val area = pxW * pxH
        if (area > maxAreaPx) {
            val scale = kotlin.math.sqrt(maxAreaPx.toDouble() / area.toDouble()).toFloat()
            pxW *= scale
            pxH *= scale
        }
        return kotlin.math.floor(pxW).toInt().coerceAtLeast(64) to kotlin.math.floor(pxH).toInt().coerceAtLeast(48)
    }

    fun computeTextScale(
        dims: WidgetDimensionsDp,
        defaultWidthDp: Int,
        defaultHeightDp: Int
    ): Float {
        val wRatio = dims.widthDp / defaultWidthDp.coerceAtLeast(1)
        val hRatio = dims.heightDp / defaultHeightDp.coerceAtLeast(1)
        return min(wRatio, hRatio).coerceIn(0.84f, 1.28f)
    }

    /**
     * Renders a crisp rounded-rectangle card bitmap matching the widget's exact aspect ratio.
     * Because the bitmap aspect ratio matches the container aspect ratio, `fitXY` performs zero
     * non-uniform distortion and corners stay true circular arcs at every widget size.
     */
    fun drawRoundedBackground(
        widthDp: Float,
        heightDp: Float,
        density: Float,
        cornerRadiusDp: Float,
        fillColor: Int,
        borderColor: Int,
        strokeWidthDp: Float = 1.25f
    ): Bitmap {
        val (pxW, pxH) = computeSurfaceBitmapSize(widthDp, heightDp, density)
        val effectivePxPerDp = pxW.toFloat() / widthDp.coerceAtLeast(1f)
        val strokePx = (strokeWidthDp * effectivePxPerDp).coerceIn(1.5f, 8f)
        val maxRadiusPx = min(pxW, pxH) / 2f - strokePx
        val radiusPx = (cornerRadiusDp.coerceIn(4f, 32f) * effectivePxPerDp).coerceIn(4f, maxRadiusPx.coerceAtLeast(4f))

        val bmp = Bitmap.createBitmap(pxW, pxH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val inset = (strokePx / 2f) + 0.5f
        val rect = RectF(inset, inset, pxW - inset, pxH - inset)
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = fillColor
            style = Paint.Style.FILL
        }
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = borderColor
            style = Paint.Style.STROKE
            strokeWidth = strokePx
        }
        canvas.drawRoundRect(rect, radiusPx, radiusPx, fill)
        canvas.drawRoundRect(rect, radiusPx, radiusPx, stroke)
        return bmp
    }
}
