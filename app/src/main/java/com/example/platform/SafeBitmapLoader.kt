package com.example.platform

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Memory-safe, downsampled bitmap loader with a small bounded LRU cache.
 * Prevents OOM crashes and main-thread jank when rendering user images in Notes and Widgets.
 */
object SafeBitmapLoader {
    private val cache: LruCache<String, Bitmap> by lazy {
        val maxKb = (Runtime.getRuntime().maxMemory() / 1024L).toInt()
        val cacheKb = (maxKb / 12).coerceIn(4 * 1024, 24 * 1024)
        object : LruCache<String, Bitmap>(cacheKb) {
            override fun sizeOf(key: String, value: Bitmap): Int =
                (value.allocationByteCount / 1024).coerceAtLeast(1)
        }
    }

    suspend fun loadDownsampledAsync(
        path: String,
        maxWidth: Int = 1024,
        maxHeight: Int = 1024
    ): Bitmap? = withContext(Dispatchers.IO) {
        loadDownsampledSync(path, maxWidth, maxHeight)
    }

    fun loadDownsampledSync(
        path: String,
        maxWidth: Int = 1024,
        maxHeight: Int = 1024,
        useCache: Boolean = true
    ): Bitmap? {
        if (path.isBlank()) return null
        val file = File(path)
        if (!file.exists() || !file.isFile || file.length() <= 0L) return null

        val key = "${file.absolutePath}|${file.lastModified()}|${maxWidth}x$maxHeight"
        if (useCache) {
            cache.get(key)?.takeIf { !it.isRecycled }?.let { return it }
        }

        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            val srcW = bounds.outWidth
            val srcH = bounds.outHeight
            if (srcW <= 0 || srcH <= 0) return null

            var inSample = 1
            while ((srcW / inSample) > maxWidth * 2 || (srcH / inSample) > maxHeight * 2) {
                inSample *= 2
            }

            val opts = BitmapFactory.Options().apply {
                inSampleSize = inSample.coerceAtLeast(1)
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            var bmp = BitmapFactory.decodeFile(file.absolutePath, opts) ?: return null

            val exifRotation = readExifRotationDegrees(file.absolutePath)
            if (exifRotation != 0) {
                val matrix = Matrix().apply { postRotate(exifRotation.toFloat()) }
                val rotated = runCatching {
                    Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, matrix, true)
                }.getOrNull()
                if (rotated != null && rotated !== bmp) {
                    bmp.recycle()
                    bmp = rotated
                }
            }

            // Fine downscale if still slightly above target bounds
            if (bmp.width > maxWidth || bmp.height > maxHeight) {
                val ratio = minOf(
                    maxWidth.toFloat() / bmp.width.toFloat(),
                    maxHeight.toFloat() / bmp.height.toFloat()
                ).coerceAtMost(1f)
                val targetW = (bmp.width * ratio).toInt().coerceAtLeast(1)
                val targetH = (bmp.height * ratio).toInt().coerceAtLeast(1)
                val scaled = runCatching {
                    Bitmap.createScaledBitmap(bmp, targetW, targetH, true)
                }.getOrNull()
                if (scaled != null && scaled !== bmp) {
                    bmp.recycle()
                    bmp = scaled
                }
            }

            if (useCache) {
                cache.put(key, bmp)
            }
            bmp
        } catch (_: OutOfMemoryError) {
            cache.evictAll()
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun readExifRotationDegrees(path: String): Int = runCatching {
        when (ExifInterface(path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90
            ExifInterface.ORIENTATION_ROTATE_180 -> 180
            ExifInterface.ORIENTATION_ROTATE_270 -> 270
            else -> 0
        }
    }.getOrDefault(0)
}
