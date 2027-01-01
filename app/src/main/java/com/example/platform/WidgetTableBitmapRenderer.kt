package com.example.platform

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import kotlin.math.max

/**
 * Renders a crisp, density-aware RTL structured table [Bitmap] for pinned-note home-screen widgets,
 * preserving exact row/column structure, borders, header shading, and light/dark contrast.
 */
object WidgetTableBitmapRenderer {

    fun render(
        context: Context,
        rows: List<List<String>>,
        primaryText: Int,
        accentColor: Int,
        isDark: Boolean,
        maxWidthPx: Int = (context.resources.displayMetrics.density * 280f).toInt().coerceIn(320, 960)
    ): Bitmap? {
        if (rows.isEmpty()) return null
        val colCount = rows.maxOfOrNull { it.size }?.coerceAtLeast(1) ?: return null
        val density = context.resources.displayMetrics.density
        val padH = (6f * density).toInt()
        val padV = (5f * density).toInt()
        val tableWidth = maxWidthPx.coerceAtLeast(240)
        val colWidth = (tableWidth / colCount).coerceAtLeast(48)
        val actualWidth = colWidth * colCount

        val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = primaryText
            textSize = 11.5f * density
        }
        val headerTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = primaryText
            textSize = 11.5f * density
            isFakeBoldText = true
        }

        val layouts = ArrayList<List<StaticLayout>>(rows.size)
        val rowHeights = IntArray(rows.size)
        var totalHeight = 2

        rows.forEachIndexed { rIdx, row ->
            val paint = if (rIdx == 0 && rows.size > 1) headerTextPaint else textPaint
            val cellLayouts = ArrayList<StaticLayout>(colCount)
            var maxCellH = (18f * density).toInt()
            for (cIdx in 0 until colCount) {
                val cellText = row.getOrNull(cIdx).orEmpty()
                val textW = (colWidth - padH * 2).coerceAtLeast(20)
                val sl = StaticLayout.Builder.obtain(cellText, 0, cellText.length, paint, textW)
                    .setAlignment(Layout.Alignment.ALIGN_CENTER)
                    .setIncludePad(false)
                    .setMaxLines(4)
                    .build()
                cellLayouts.add(sl)
                maxCellH = max(maxCellH, sl.height)
            }
            layouts.add(cellLayouts)
            val rh = maxCellH + padV * 2
            rowHeights[rIdx] = rh
            totalHeight += rh
        }

        val safeHeight = totalHeight.coerceIn(32, 1600)
        val bmp = runCatching { Bitmap.createBitmap(actualWidth, safeHeight, Bitmap.Config.ARGB_8888) }.getOrNull()
            ?: return null
        val canvas = Canvas(bmp)

        val bgFill = if (isDark) Color.argb(120, 48, 36, 30) else Color.argb(180, 255, 251, 245)
        val headerFill = Color.argb(
            if (isDark) 95 else 55,
            Color.red(accentColor),
            Color.green(accentColor),
            Color.blue(accentColor)
        )
        val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(if (isDark) 130 else 110, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor))
            style = Paint.Style.STROKE
            strokeWidth = (1f * density).coerceAtLeast(1f)
        }
        val fillPaint = Paint()

        var y = 1
        layouts.forEachIndexed { rIdx, cellLayouts ->
            val rh = rowHeights[rIdx]
            if (y >= safeHeight) return@forEachIndexed
            fillPaint.color = if (rIdx == 0 && rows.size > 1) headerFill else bgFill
            canvas.drawRect(1f, y.toFloat(), (actualWidth - 1).toFloat(), (y + rh).coerceAtMost(safeHeight).toFloat(), fillPaint)

            // RTL column layout: column 0 is drawn on the right side
            for (cIdx in 0 until colCount) {
                val left = (colCount - 1 - cIdx) * colWidth
                val sl = cellLayouts[cIdx]
                canvas.save()
                canvas.translate((left + padH).toFloat(), (y + padV + (rh - padV * 2 - sl.height) / 2f))
                sl.draw(canvas)
                canvas.restore()
                canvas.drawRect(
                    left.toFloat(),
                    y.toFloat(),
                    (left + colWidth).toFloat(),
                    (y + rh).coerceAtMost(safeHeight).toFloat(),
                    gridPaint
                )
            }
            y += rh
        }

        return bmp
    }
}
