package com.example.platform

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.R
import java.util.concurrent.ConcurrentHashMap

/**
 * Produces cleanly proportioned, anti-aliased rounded-corner bitmaps of the official
 * approved MAWAQEET icon for notification large icons and expanded notification headers.
 *
 * Note on Android OS behavior:
 * - Status bar `setSmallIcon(...)` is strictly monochrome/alpha-masked by Android 5+ OS rules.
 * - `setLargeIcon(...)` and custom notification `ImageView`s display the full-color official
 *   icon, so soft rounded-corner masking is applied here without stretching, distortion, or recoloring.
 */
object NotificationIconHelper {
    private const val TAG = "NotificationIconHelper"
    const val DEFAULT_CORNER_RADIUS_RATIO = 0.24f
    private const val DEFAULT_LARGE_ICON_DP = 64f
    private const val DEFAULT_EXPANDED_LOGO_DP = 44f

    private val bitmapCache = ConcurrentHashMap<Int, Bitmap>()

    fun clearCache() {
        bitmapCache.clear()
    }

    fun roundedLargeIcon(context: Context): Bitmap? =
        roundedAppIconBitmap(context, dpToPx(context, DEFAULT_LARGE_ICON_DP))

    fun roundedExpandedLogo(context: Context): Bitmap? =
        roundedAppIconBitmap(context, dpToPx(context, DEFAULT_EXPANDED_LOGO_DP))

    fun dpToPx(context: Context, dp: Float): Int =
        (dp * context.resources.displayMetrics.density).toInt().coerceAtLeast(1)

    fun roundedAppIconBitmap(
        context: Context,
        sizePx: Int,
        cornerRadiusRatio: Float = DEFAULT_CORNER_RADIUS_RATIO
    ): Bitmap? {
        val targetSize = sizePx.coerceIn(32, 512)
        bitmapCache[targetSize]?.takeIf { !it.isRecycled }?.let { return it }

        val source = loadOfficialIconSource(context, targetSize) ?: return null
        val rounded = createRoundedSquareBitmap(
            source = source,
            targetSizePx = targetSize,
            cornerRadiusRatio = cornerRadiusRatio.coerceIn(0.08f, 0.48f)
        )
        bitmapCache[targetSize] = rounded
        return rounded
    }

    /**
     * Center-crops [source] into a square of [targetSizePx] x [targetSizePx] with anti-aliased
     * transparent rounded corners. Preserves exact aspect ratio and original colors.
     */
    fun createRoundedSquareBitmap(
        source: Bitmap,
        targetSizePx: Int,
        cornerRadiusRatio: Float = DEFAULT_CORNER_RADIUS_RATIO
    ): Bitmap {
        val size = targetSizePx.coerceAtLeast(1)
        val output = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)

        val srcW = source.width.coerceAtLeast(1).toFloat()
        val srcH = source.height.coerceAtLeast(1).toFloat()
        val scale = maxOf(size / srcW, size / srcH)
        val dx = (size - srcW * scale) * 0.5f
        val dy = (size - srcH * scale) * 0.5f

        val shader = BitmapShader(source, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        val matrix = Matrix().apply {
            setScale(scale, scale)
            postTranslate(dx, dy)
        }
        shader.setLocalMatrix(matrix)

        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            this.shader = shader
        }
        val radius = size * cornerRadiusRatio
        val rect = RectF(0f, 0f, size.toFloat(), size.toFloat())
        canvas.drawRoundRect(rect, radius, radius, paint)
        return output
    }

    private fun loadOfficialIconSource(context: Context, targetSize: Int): Bitmap? {
        runCatching {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeResource(context.resources, R.drawable.mawaqeet_logo, opts)
            if (opts.outWidth > 0 && opts.outHeight > 0) {
                var sample = 1
                while ((opts.outWidth / (sample * 2)) >= targetSize &&
                    (opts.outHeight / (sample * 2)) >= targetSize
                ) {
                    sample *= 2
                }
                val decodeOpts = BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                val decoded = BitmapFactory.decodeResource(
                    context.resources,
                    R.drawable.mawaqeet_logo,
                    decodeOpts
                )
                if (decoded != null) return decoded
            }
        }.onFailure { error ->
            Log.e(TAG, "Failed decoding R.drawable.mawaqeet_logo for notification icon", error)
        }

        return runCatching {
            val drawable = ContextCompat.getDrawable(context, R.mipmap.ic_launcher_round) ?: return null
            val bmp = Bitmap.createBitmap(targetSize, targetSize, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            drawable.setBounds(0, 0, canvas.width, canvas.height)
            drawable.draw(canvas)
            bmp
        }.onFailure { error ->
            Log.e(TAG, "Fallback launcher icon decode failed", error)
        }.getOrNull()
    }
}
