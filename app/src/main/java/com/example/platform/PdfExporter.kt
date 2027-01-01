package com.example.platform

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.text.Layout
import android.text.SpannableString
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import android.text.style.AbsoluteSizeSpan
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.text.style.UnderlineSpan
import androidx.core.content.FileProvider
import androidx.core.content.res.ResourcesCompat
import com.example.R
import com.example.data.local.MedicationEntity
import com.example.data.local.MedicationPersonEntity
import com.example.data.local.NoteAttachmentEntity
import com.example.ui.screens.notes.NoteBlock
import com.example.ui.screens.notes.NoteDocument
import java.io.File
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class PdfAppearanceMode(val key: String, val labelAr: String) {
    ORIGINAL("ORIGINAL", "المظهر الأصلي"),
    PRINT_FRIENDLY("PRINT_FRIENDLY", "مناسب للطباعة")
}

data class PdfTableColumn(
    val header: String,
    val weight: Float = 1f
)

data class PdfValidationSummary(
    val title: String,
    val estimatedPages: Int,
    val tableCount: Int,
    val imageCount: Int,
    val missingImageCount: Int,
    val checklistCount: Int,
    val drawingCount: Int,
    val warnings: List<String>
)

private data class PdfPalette(
    val pageBg: Int,
    val titleText: Int,
    val bodyText: Int,
    val mutedText: Int,
    val accent: Int,
    val headerBg: Int,
    val headerText: Int,
    val rowAltBg: Int,
    val border: Int
)

/**
 * High-fidelity offline PDF rendering engine using Android's native PdfDocument + StaticLayout.
 *
 * Guarantees:
 * - Genuine Arabic shaping, BiDi ordering, and RTL layout using bundled fonts (Thmanyah, Cairo,
 *   Tajawal, IBM Plex Sans Arabic, Almarai, Amiri).
 * - Real embedded images decoded safely with downsampling (inSampleSize) and aspect ratio preserved.
 * - Real bordered multi-column RTL tables with wrapped multi-line cells, header styling, and
 *   automatic header repetition across page breaks.
 * - Real rich-text inline formatting (bold, italic, underline, strikethrough, colors, highlights,
 *   H1-H3 sizes), vector checklists, and vector drawings.
 * - Clean multi-page pagination with zero silent truncation.
 * - Supports both Original (MAWAQEET warm theme) and Print-Friendly (crisp white/black) modes.
 */
object PdfExporter {
    const val PAGE_WIDTH = 595
    const val PAGE_HEIGHT = 842
    const val MARGIN_H = 38f
    const val MARGIN_TOP = 44f
    const val MARGIN_BOTTOM = 48f
    const val CONTENT_WIDTH = PAGE_WIDTH - MARGIN_H * 2f

    private const val MAX_DECODED_IMAGE_PX = 1600

    private fun paletteFor(mode: PdfAppearanceMode): PdfPalette = when (mode) {
        PdfAppearanceMode.ORIGINAL -> PdfPalette(
            pageBg = Color.parseColor("#FFFDF9"),
            titleText = Color.parseColor("#3C1810"),
            bodyText = Color.parseColor("#2E1D15"),
            mutedText = Color.parseColor("#6F594C"),
            accent = Color.parseColor("#C0903C"),
            headerBg = Color.parseColor("#F1E4CC"),
            headerText = Color.parseColor("#3C1810"),
            rowAltBg = Color.parseColor("#FAF5EC"),
            border = Color.parseColor("#CBB89D")
        )
        PdfAppearanceMode.PRINT_FRIENDLY -> PdfPalette(
            pageBg = Color.WHITE,
            titleText = Color.parseColor("#111111"),
            bodyText = Color.parseColor("#1A1A1A"),
            mutedText = Color.parseColor("#555555"),
            accent = Color.parseColor("#444444"),
            headerBg = Color.parseColor("#EEEEEE"),
            headerText = Color.parseColor("#111111"),
            rowAltBg = Color.parseColor("#F8F8F8"),
            border = Color.parseColor("#888888")
        )
    }

    private fun resolveTypeface(context: Context, fontKey: String, bold: Boolean = false): Typeface {
        val resId = when (fontKey.uppercase()) {
            "CAIRO" -> if (bold) R.font.cairo_bold else R.font.cairo_regular
            "TAJAWAL" -> if (bold) R.font.tajawal_bold else R.font.tajawal_regular
            "IBM_PLEX" -> if (bold) R.font.ibm_plex_sans_arabic_bold else R.font.ibm_plex_sans_arabic_regular
            "ALMARAI" -> if (bold) R.font.almarai_bold else R.font.almarai_regular
            "AMIRI" -> if (bold) R.font.amiri_bold else R.font.amiri_regular
            else -> if (bold) R.font.thmanyah_sans_bold else R.font.thmanyah_sans_regular
        }
        return runCatching { ResourcesCompat.getFont(context, resId) }.getOrNull()
            ?: if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
    }

    /** Pure validation helper summarizing what will be exported before creating the PDF. */
    fun validateNoteForPdf(
        title: String,
        document: NoteDocument,
        attachments: List<NoteAttachmentEntity>
    ): PdfValidationSummary {
        val imageAtts = attachments.filter { it.attachmentType == "IMAGE" }
        var missing = 0
        imageAtts.forEach { att ->
            val f = File(att.localPath)
            if (!f.exists() || !f.isFile || f.length() <= 0L) missing++
        }
        val tables = document.blocks.count { it is NoteBlock.TableBlock }
        val checklists = document.blocks.count { it is NoteBlock.ChecklistBlock }
        val drawings = document.blocks.count { it is NoteBlock.DrawingBlock && it.strokes.isNotEmpty() }
        val textWeight = document.blocks.sumOf {
            when (it) {
                is NoteBlock.TextBlock -> it.text.length
                is NoteBlock.TableBlock -> it.rows.sumOf { r -> r.sumOf { c -> c.length } } + 80
                is NoteBlock.ChecklistBlock -> it.items.sumOf { c -> c.text.length + 24 }
                is NoteBlock.DrawingBlock -> if (it.strokes.isNotEmpty()) 450 else 0
                is NoteBlock.ImageBlock -> 650
            }
        }
        val imageWeight = (imageAtts.size - missing).coerceAtLeast(0) * 650
        val estimatedPages = max(1, ceil((textWeight + imageWeight + 120).toDouble() / 1800.0).toInt())

        val warnings = mutableListOf<String>()
        if (missing > 0) {
            warnings += "يوجد $missing صورة مفقودة أو غير متاحة محلياً ولن تُضمَّن في الملف."
        }
        if (title.isBlank() && textWeight == 0 && imageAtts.isEmpty()) {
            warnings += "الملاحظة فارغة تقريباً."
        }
        return PdfValidationSummary(
            title = title.ifBlank { "ملاحظة بدون عنوان" },
            estimatedPages = estimatedPages,
            tableCount = tables,
            imageCount = imageAtts.size - missing,
            missingImageCount = missing,
            checklistCount = checklists,
            drawingCount = drawings,
            warnings = warnings
        )
    }

    /**
     * Pure helper returning scaled (width, height) that preserves exact aspect ratio
     * within [maxWidth] x [maxHeight] without stretching or clipping.
     */
    fun fitAspectRatio(srcW: Int, srcH: Int, maxWidth: Float, maxHeight: Float): Pair<Float, Float> {
        if (srcW <= 0 || srcH <= 0 || maxWidth <= 0f || maxHeight <= 0f) return 0f to 0f
        val ratio = min(maxWidth / srcW.toFloat(), maxHeight / srcH.toFloat()).coerceAtMost(2f)
        return (srcW * ratio) to (srcH * ratio)
    }

    /** Pure helper calculating exact RTL column bounds (column 0 is on the RIGHT). */
    fun computeRtlColumnBounds(
        leftEdge: Float,
        totalWidth: Float,
        weights: List<Float>
    ): List<Pair<Float, Float>> {
        if (weights.isEmpty()) return emptyList()
        val sum = weights.sumOf { it.toDouble() }.toFloat().coerceAtLeast(0.001f)
        val out = ArrayList<Pair<Float, Float>>(weights.size)
        var cursorRight = leftEdge + totalWidth
        for (w in weights) {
            val colW = totalWidth * (w.coerceAtLeast(0.1f) / sum)
            val colLeft = cursorRight - colW
            out.add(colLeft to cursorRight)
            cursorRight = colLeft
        }
        return out
    }

    private class PagedCanvas(
        val doc: PdfDocument,
        val palette: PdfPalette,
        val title: String,
        val regularTf: Typeface,
        val boldTf: Typeface
    ) {
        var pageNumber = 0
            private set
        var page: PdfDocument.Page? = null
            private set
        var canvas: Canvas? = null
            private set
        var y = MARGIN_TOP

        val bottomLimit: Float = PAGE_HEIGHT - MARGIN_BOTTOM

        fun startNextPage() {
            page?.let {
                drawFooter(it.canvas, pageNumber)
                doc.finishPage(it)
            }
            pageNumber++
            val p = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create())
            page = p
            val c = p.canvas
            canvas = c
            c.drawColor(palette.pageBg)
            y = MARGIN_TOP

            if (pageNumber == 1) {
                drawMainHeader(c)
            } else {
                drawRunningHeader(c)
            }
        }

        private fun drawMainHeader(c: Canvas) {
            val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = palette.titleText
                textSize = 18.5f
                typeface = boldTf
            }
            val layout = buildRtlLayout(title.ifBlank { "مستند مواقيت" }, tp, CONTENT_WIDTH.toInt())
            c.save()
            c.translate(MARGIN_H, y)
            layout.draw(c)
            c.restore()
            y += layout.height + 8f

            val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = palette.accent
                strokeWidth = 1.8f
            }
            c.drawLine(MARGIN_H, y, MARGIN_H + CONTENT_WIDTH, y, linePaint)
            y += 16f
        }

        private fun drawRunningHeader(c: Canvas) {
            val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = palette.mutedText
                textSize = 9.5f
                typeface = regularTf
            }
            val layout = buildRtlLayout(title.ifBlank { "مستند مواقيت" }, tp, CONTENT_WIDTH.toInt())
            c.save()
            c.translate(MARGIN_H, y - 14f)
            layout.draw(c)
            c.restore()
            val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = palette.border
                strokeWidth = 0.7f
            }
            c.drawLine(MARGIN_H, y + 4f, MARGIN_H + CONTENT_WIDTH, y + 4f, linePaint)
            y += 14f
        }

        private fun drawFooter(c: Canvas, num: Int) {
            val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = palette.border
                strokeWidth = 0.6f
            }
            val fy = PAGE_HEIGHT - 30f
            c.drawLine(MARGIN_H, fy, MARGIN_H + CONTENT_WIDTH, fy, linePaint)
            val p = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = palette.mutedText
                textSize = 8.5f
                typeface = regularTf
                textAlign = Paint.Align.CENTER
            }
            c.drawText("مواقيت • صفحة $num", PAGE_WIDTH / 2f, PAGE_HEIGHT - 16f, p)
        }

        fun ensureSpace(neededHeight: Float) {
            if (canvas == null) {
                startNextPage()
            } else if (y + neededHeight > bottomLimit && y > MARGIN_TOP + 30f) {
                startNextPage()
            }
        }

        fun finish() {
            page?.let {
                drawFooter(it.canvas, pageNumber)
                doc.finishPage(it)
            }
            page = null
            canvas = null
        }
    }

    private fun buildRtlLayout(text: CharSequence, paint: TextPaint, widthPx: Int): StaticLayout {
        val safeW = max(16, widthPx)
        return StaticLayout.Builder.obtain(text, 0, text.length, paint, safeW)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setTextDirection(TextDirectionHeuristics.RTL)
            .setLineSpacing(2.5f, 1.18f)
            .setIncludePad(false)
            .build()
    }

    private fun parseHexColor(hex: String): Int? {
        if (hex.isBlank()) return null
        val cleaned = hex.trim().removePrefix("#")
        val full = when (cleaned.length) {
            6 -> "FF$cleaned"
            8 -> cleaned
            else -> return null
        }
        return runCatching { full.toLong(16).toInt() }.getOrNull()
    }

    private fun decodeDownsampledBitmap(path: String): Bitmap? {
        val file = File(path)
        if (!file.exists() || !file.isFile || file.length() <= 0L) return null
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            while ((bounds.outWidth / sample) > MAX_DECODED_IMAGE_PX || (bounds.outHeight / sample) > MAX_DECODED_IMAGE_PX) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            BitmapFactory.decodeFile(path, opts)
        }.getOrNull()
    }

    private fun drawStructuredTable(
        pc: PagedCanvas,
        columns: List<PdfTableColumn>,
        rows: List<List<String>>,
        hasHeaderRow: Boolean,
        fontSizeSp: Float = 10f
    ) {
        if (columns.isEmpty() && rows.isEmpty()) return
        val effectiveCols = if (columns.isNotEmpty()) {
            columns
        } else {
            val colCount = rows.maxOfOrNull { it.size } ?: 1
            List(colCount) { PdfTableColumn("", 1f) }
        }
        val weights = effectiveCols.map { it.weight }
        val colBounds = computeRtlColumnBounds(MARGIN_H, CONTENT_WIDTH, weights)
        val padH = 6f
        val padV = 5f

        val headerPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = pc.palette.headerText
            textSize = fontSizeSp
            typeface = pc.boldTf
        }
        val cellPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = pc.palette.bodyText
            textSize = fontSizeSp
            typeface = pc.regularTf
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = pc.palette.border
            strokeWidth = 0.7f
            style = Paint.Style.STROKE
        }
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

        fun measureRow(cells: List<String>, tp: TextPaint): Pair<Float, List<StaticLayout>> {
            val layouts = colBounds.indices.map { idx ->
                val text = cells.getOrNull(idx).orEmpty()
                val cellW = (colBounds[idx].second - colBounds[idx].first - padH * 2f).toInt().coerceAtLeast(16)
                buildRtlLayout(text, tp, cellW)
            }
            val maxH = (layouts.maxOfOrNull { it.height } ?: 12).toFloat()
            return (maxH + padV * 2f) to layouts
        }

        fun drawRowAt(cells: List<String>, layouts: List<StaticLayout>, rowH: Float, fillColor: Int?) {
            val c = pc.canvas ?: return
            val top = pc.y
            val bottom = top + rowH
            if (fillColor != null) {
                bgPaint.color = fillColor
                c.drawRect(MARGIN_H, top, MARGIN_H + CONTENT_WIDTH, bottom, bgPaint)
            }
            colBounds.forEachIndexed { idx, (left, right) ->
                c.drawRect(left, top, right, bottom, borderPaint)
                val layout = layouts[idx]
                c.save()
                c.translate(left + padH, top + padV)
                layout.draw(c)
                c.restore()
            }
            pc.y = bottom
        }

        val headerCells = if (hasHeaderRow && columns.isNotEmpty()) {
            columns.map { it.header }
        } else if (hasHeaderRow && rows.isNotEmpty()) {
            rows.first()
        } else {
            emptyList()
        }
        val bodyRows = if (hasHeaderRow && columns.isEmpty() && rows.isNotEmpty()) rows.drop(1) else rows

        val headerMeasured = if (headerCells.isNotEmpty()) measureRow(headerCells, headerPaint) else null

        if (headerMeasured != null) {
            pc.ensureSpace(headerMeasured.first + 28f)
            drawRowAt(headerCells, headerMeasured.second, headerMeasured.first, pc.palette.headerBg)
        }

        bodyRows.forEachIndexed { rIdx, rowCells ->
            val (rowH, layouts) = measureRow(rowCells, cellPaint)
            if (pc.y + rowH > pc.bottomLimit && pc.y > MARGIN_TOP + 30f) {
                pc.startNextPage()
                // Repeat table header row automatically on continuation pages!
                if (headerMeasured != null) {
                    drawRowAt(headerCells, headerMeasured.second, headerMeasured.first, pc.palette.headerBg)
                }
            }
            val fill = if (rIdx % 2 == 1) pc.palette.rowAltBg else null
            drawRowAt(rowCells, layouts, rowH, fill)
        }
        pc.y += 12f
    }

    /**
     * Renders a full NoteDocument with genuine rich-text formatting, bordered RTL tables,
     * vector checklists, vector drawings, and aspect-ratio-preserving embedded images.
     */
    suspend fun exportRichNotePdf(
        context: Context,
        title: String,
        document: NoteDocument,
        attachments: List<NoteAttachmentEntity>,
        fontKey: String,
        appearanceMode: PdfAppearanceMode = PdfAppearanceMode.ORIGINAL,
        fileName: String = "note_${System.currentTimeMillis()}.pdf"
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val doc = PdfDocument()
            val palette = paletteFor(appearanceMode)
            val regularTf = resolveTypeface(context, fontKey, bold = false)
            val boldTf = resolveTypeface(context, fontKey, bold = true)
            val pc = PagedCanvas(doc, palette, title.ifBlank { "ملاحظة" }, regularTf, boldTf)
            pc.startNextPage()

            // 1. Render all rich document blocks in exact order
            document.blocks.forEach { block ->
                when (block) {
                    is NoteBlock.TextBlock -> {
                        if (block.text.isBlank()) {
                            pc.y += 10f
                        } else {
                            val spannable = SpannableString(block.text)
                            block.spans.forEach { sp ->
                                val s = sp.start.coerceIn(0, block.text.length)
                                val e = sp.end.coerceIn(s, block.text.length)
                                if (e <= s) return@forEach
                                val styleFlag = when {
                                    (sp.bold || sp.fontWeightValue >= 600 || sp.headingLevel in 1..3) && sp.italic -> Typeface.BOLD_ITALIC
                                    sp.bold || sp.fontWeightValue >= 600 || sp.headingLevel in 1..3 -> Typeface.BOLD
                                    sp.italic -> Typeface.ITALIC
                                    else -> Typeface.NORMAL
                                }
                                if (styleFlag != Typeface.NORMAL) {
                                    spannable.setSpan(StyleSpan(styleFlag), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                                }
                                if (sp.underline) {
                                    spannable.setSpan(UnderlineSpan(), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                                }
                                if (sp.strikethrough) {
                                    spannable.setSpan(StrikethroughSpan(), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                                }
                                val sizeSp = sp.fontSizeSp ?: when (sp.headingLevel) {
                                    1 -> 18f
                                    2 -> 15.5f
                                    3 -> 13.5f
                                    else -> null
                                }
                                if (sizeSp != null) {
                                    spannable.setSpan(AbsoluteSizeSpan(sizeSp.toInt(), false), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                                }
                                if (appearanceMode == PdfAppearanceMode.ORIGINAL) {
                                    parseHexColor(sp.colorHex)?.let { col ->
                                        spannable.setSpan(ForegroundColorSpan(col), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                                    }
                                    parseHexColor(sp.highlightHex)?.let { col ->
                                        spannable.setSpan(BackgroundColorSpan(col), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                                    }
                                }
                            }
                            val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                                color = palette.bodyText
                                textSize = 11.5f
                                typeface = regularTf
                            }
                            val layout = buildRtlLayout(spannable, tp, CONTENT_WIDTH.toInt())
                            // Slice across pages cleanly line-by-line so long paragraphs never clip
                            var lineIdx = 0
                            while (lineIdx < layout.lineCount) {
                                val availH = (pc.bottomLimit - pc.y)
                                if (availH < 18f) {
                                    pc.startNextPage()
                                    continue
                                }
                                val startTop = layout.getLineTop(lineIdx)
                                var endLine = lineIdx
                                while (endLine < layout.lineCount) {
                                    val sliceH = layout.getLineBottom(endLine) - startTop
                                    if (sliceH > availH && endLine > lineIdx) break
                                    endLine++
                                }
                                val c = pc.canvas ?: break
                                val sliceBottom = layout.getLineBottom(endLine - 1)
                                c.save()
                                c.clipRect(MARGIN_H, pc.y, MARGIN_H + CONTENT_WIDTH, pc.y + (sliceBottom - startTop) + 2f)
                                c.translate(MARGIN_H, pc.y - startTop)
                                layout.draw(c)
                                c.restore()
                                pc.y += (sliceBottom - startTop) + 4f
                                lineIdx = endLine
                                if (lineIdx < layout.lineCount) pc.startNextPage()
                            }
                            pc.y += 6f
                        }
                    }

                    is NoteBlock.TableBlock -> {
                        if (block.rows.isNotEmpty()) {
                            drawStructuredTable(
                                pc = pc,
                                columns = emptyList(),
                                rows = block.rows,
                                hasHeaderRow = block.rows.size > 1,
                                fontSizeSp = 10.2f
                            )
                        }
                    }

                    is NoteBlock.ChecklistBlock -> {
                        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = palette.bodyText
                            textSize = 11f
                            typeface = regularTf
                        }
                        val boxSize = 11f
                        val textWidth = (CONTENT_WIDTH - boxSize - 10f).toInt().coerceAtLeast(32)
                        val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = palette.accent
                            strokeWidth = 1.2f
                        }
                        block.items.forEach { item ->
                            val cs = if (item.checked) {
                                SpannableString(item.text.ifBlank { " " }).apply {
                                    setSpan(StrikethroughSpan(), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                                    setSpan(ForegroundColorSpan(palette.mutedText), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                                }
                            } else {
                                item.text.ifBlank { " " }
                            }
                            val layout = buildRtlLayout(cs, tp, textWidth)
                            val rowH = max(boxSize + 4f, layout.height.toFloat())
                            pc.ensureSpace(rowH + 4f)
                            val c = pc.canvas ?: return@forEach
                            val bx = MARGIN_H + CONTENT_WIDTH - boxSize
                            val by = pc.y + 2f
                            val rect = RectF(bx, by, bx + boxSize, by + boxSize)
                            boxPaint.style = if (item.checked) Paint.Style.FILL else Paint.Style.STROKE
                            c.drawRoundRect(rect, 2.2f, 2.2f, boxPaint)
                            if (item.checked) {
                                val checkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                    color = Color.WHITE
                                    strokeWidth = 1.6f
                                    style = Paint.Style.STROKE
                                    strokeCap = Paint.Cap.ROUND
                                }
                                c.drawLine(bx + 2.5f, by + 5.8f, bx + 4.8f, by + 8.3f, checkPaint)
                                c.drawLine(bx + 4.8f, by + 8.3f, bx + 8.8f, by + 3.0f, checkPaint)
                            }
                            c.save()
                            c.translate(MARGIN_H, pc.y)
                            layout.draw(c)
                            c.restore()
                            pc.y += rowH + 6f
                        }
                        pc.y += 6f
                    }

                    is NoteBlock.DrawingBlock -> {
                        val validStrokes = block.strokes.filter { it.points.size >= 2 }
                        if (validStrokes.isNotEmpty()) {
                            val allPts = validStrokes.flatMap { it.points }
                            val minX = allPts.minOf { it.x }
                            val maxX = allPts.maxOf { it.x }
                            val minY = allPts.minOf { it.y }
                            val maxY = allPts.maxOf { it.y }
                            val srcW = (maxX - minX).coerceAtLeast(1f)
                            val srcH = (maxY - minY).coerceAtLeast(1f)
                            val (drawW, drawH) = fitAspectRatio(srcW.toInt().coerceAtLeast(1), srcH.toInt().coerceAtLeast(1), CONTENT_WIDTH - 16f, 240f)
                            val boxH = drawH.coerceAtLeast(48f) + 16f
                            pc.ensureSpace(boxH + 8f)
                            val c = pc.canvas ?: return@forEach
                            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                color = palette.border
                                style = Paint.Style.STROKE
                                strokeWidth = 0.8f
                            }
                            val frame = RectF(MARGIN_H, pc.y, MARGIN_H + CONTENT_WIDTH, pc.y + boxH)
                            c.drawRoundRect(frame, 6f, 6f, borderPaint)
                            val scale = min((CONTENT_WIDTH - 16f) / srcW, (boxH - 16f) / srcH)
                            val offsetX = MARGIN_H + (CONTENT_WIDTH - srcW * scale) / 2f
                            val offsetY = pc.y + (boxH - srcH * scale) / 2f
                            val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                style = Paint.Style.STROKE
                                strokeCap = Paint.Cap.ROUND
                                strokeJoin = Paint.Join.ROUND
                            }
                            validStrokes.forEach { st ->
                                strokePaint.color = if (appearanceMode == PdfAppearanceMode.PRINT_FRIENDLY) {
                                    palette.bodyText
                                } else {
                                    parseHexColor(st.colorHex) ?: palette.titleText
                                }
                                strokePaint.strokeWidth = (st.strokeWidth * scale).coerceIn(1f, 6f)
                                for (i in 0 until st.points.size - 1) {
                                    val p0 = st.points[i]
                                    val p1 = st.points[i + 1]
                                    c.drawLine(
                                        offsetX + (p0.x - minX) * scale,
                                        offsetY + (p0.y - minY) * scale,
                                        offsetX + (p1.x - minX) * scale,
                                        offsetY + (p1.y - minY) * scale,
                                        strokePaint
                                    )
                                }
                            }
                            pc.y += boxH + 10f
                        }
                    }

                    is NoteBlock.ImageBlock -> {
                        val bmp = decodeDownsampledBitmap(block.localPath) ?: return@forEach
                        try {
                            val maxImgH = 340f
                            val (drawW, drawH) = fitAspectRatio(bmp.width, bmp.height, CONTENT_WIDTH - 4f, maxImgH)
                            val capText = block.caption.trim().takeIf { it.isNotBlank() }
                            val capH = if (capText != null) 16f else 0f
                            pc.ensureSpace(drawH + capH + 14f)
                            val c = pc.canvas ?: return@forEach
                            val left = MARGIN_H + (CONTENT_WIDTH - drawW) / 2f
                            val dest = RectF(left, pc.y, left + drawW, pc.y + drawH)
                            val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                color = palette.border
                                style = Paint.Style.STROKE
                                strokeWidth = 0.8f
                            }
                            c.drawBitmap(bmp, null, dest, Paint(Paint.FILTER_BITMAP_FLAG))
                            c.drawRect(dest, framePaint)
                            pc.y += drawH + 4f
                            if (capText != null) {
                                val capPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                                    color = palette.mutedText
                                    textSize = 9f
                                    typeface = regularTf
                                }
                                val cl = buildRtlLayout(capText, capPaint, CONTENT_WIDTH.toInt())
                                c.save()
                                c.translate(MARGIN_H, pc.y)
                                cl.draw(c)
                                c.restore()
                                pc.y += cl.height + 8f
                            } else {
                                pc.y += 8f
                            }
                        } finally {
                            bmp.recycle()
                        }
                    }
                }
            }

            // 2. Render any legacy images NOT already embedded as inline ImageBlocks (never print automatic filenames!)
            val inlinePaths = document.blocks.filterIsInstance<NoteBlock.ImageBlock>().map { it.localPath }.toSet()
            val inlineAttIds = document.blocks.filterIsInstance<NoteBlock.ImageBlock>().mapNotNull { it.attachmentId.takeIf { id -> id > 0L } }.toSet()
            val imageAtts = attachments.filter {
                it.attachmentType == "IMAGE" && it.localPath !in inlinePaths && it.id !in inlineAttIds
            }
            val orderedIds = document.images.sortedBy { it.orderIndex }.map { it.attachmentId }
            val orderedImages = orderedIds.mapNotNull { id -> imageAtts.firstOrNull { it.id == id } } +
                imageAtts.filterNot { it.id in orderedIds }

            if (orderedImages.isNotEmpty()) {
                val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = palette.border
                    style = Paint.Style.STROKE
                    strokeWidth = 0.8f
                }
                orderedImages.forEach { att ->
                    val bmp = decodeDownsampledBitmap(att.localPath) ?: return@forEach
                    try {
                        val maxImgH = 340f
                        val (drawW, drawH) = fitAspectRatio(bmp.width, bmp.height, CONTENT_WIDTH - 4f, maxImgH)
                        pc.ensureSpace(drawH + 14f)
                        val c = pc.canvas ?: return@forEach
                        val left = MARGIN_H + (CONTENT_WIDTH - drawW) / 2f
                        val dest = RectF(left, pc.y, left + drawW, pc.y + drawH)
                        c.drawBitmap(bmp, null, dest, Paint(Paint.FILTER_BITMAP_FLAG))
                        c.drawRect(dest, framePaint)
                        pc.y += drawH + 10f
                    } finally {
                        bmp.recycle()
                    }
                }
            }

            pc.finish()
            val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
            val safeName = fileName.replace(Regex("[^a-zA-Z0-9_.-]"), "_").ifBlank { "note.pdf" }
            val outFile = File(exportDir, if (safeName.endsWith(".pdf")) safeName else "$safeName.pdf")
            outFile.outputStream().use { doc.writeTo(it) }
            doc.close()
            outFile
        }
    }

    /**
     * Multi-page structured RTL table PDF generator with repeating headers and zero truncation.
     */
    suspend fun exportStructuredTablePdf(
        context: Context,
        title: String,
        subtitle: String?,
        columns: List<PdfTableColumn>,
        rows: List<List<String>>,
        fontKey: String = "THMANYAH",
        appearanceMode: PdfAppearanceMode = PdfAppearanceMode.ORIGINAL,
        fileName: String
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val doc = PdfDocument()
            val palette = paletteFor(appearanceMode)
            val regularTf = resolveTypeface(context, fontKey, bold = false)
            val boldTf = resolveTypeface(context, fontKey, bold = true)
            val pc = PagedCanvas(doc, palette, title, regularTf, boldTf)
            pc.startNextPage()

            if (!subtitle.isNullOrBlank()) {
                val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = palette.mutedText
                    textSize = 10f
                    typeface = regularTf
                }
                val layout = buildRtlLayout(subtitle, tp, CONTENT_WIDTH.toInt())
                pc.canvas?.let { c ->
                    c.save()
                    c.translate(MARGIN_H, pc.y)
                    layout.draw(c)
                    c.restore()
                }
                pc.y += layout.height + 12f
            }

            if (rows.isEmpty()) {
                val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = palette.mutedText
                    textSize = 11f
                    typeface = regularTf
                }
                val layout = buildRtlLayout("لا توجد بيانات مسجلة حالياً.", tp, CONTENT_WIDTH.toInt())
                pc.canvas?.let { c ->
                    c.save()
                    c.translate(MARGIN_H, pc.y)
                    layout.draw(c)
                    c.restore()
                }
            } else {
                drawStructuredTable(
                    pc = pc,
                    columns = columns,
                    rows = rows,
                    hasHeaderRow = true,
                    fontSizeSp = 9.5f
                )
            }

            pc.finish()
            val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
            val safeName = fileName.replace(Regex("[^a-zA-Z0-9_.-]"), "_").ifBlank { "export.pdf" }
            val outFile = File(exportDir, if (safeName.endsWith(".pdf")) safeName else "$safeName.pdf")
            outFile.outputStream().use { doc.writeTo(it) }
            doc.close()
            outFile
        }
    }

    /** Upgrades Medications export to a genuine multi-page RTL table PDF (no truncation). */
    suspend fun exportMedicationsPdfAsync(
        context: Context,
        medications: List<MedicationEntity>,
        people: List<MedicationPersonEntity>,
        fontKey: String = "THMANYAH",
        appearanceMode: PdfAppearanceMode = PdfAppearanceMode.ORIGINAL
    ): Result<File> {
        val peopleMap = people.associateBy { it.id }
        val columns = listOf(
            PdfTableColumn("م", 0.45f),
            PdfTableColumn("الدواء والجرعة", 1.8f),
            PdfTableColumn("المستخدمون", 1.2f),
            PdfTableColumn("النمط والأوقات", 1.35f),
            PdfTableColumn("التعليمات والملاحظات", 1.6f)
        )
        val rows = medications.mapIndexed { idx, med ->
            val names = med.personIdsCsv.split(",")
                .mapNotNull { it.toLongOrNull() }
                .mapNotNull { peopleMap[it]?.name }
                .joinToString("، ")
                .ifBlank { "غير محدد" }
            val notesCombined = listOf(
                med.instructions.takeIf { it.isNotBlank() }?.let { "التعليمات: $it" },
                med.notes.takeIf { it.isNotBlank() }?.let { "ملاحظات: $it" }
            ).filterNotNull().joinToString("\n").ifBlank { "—" }
            listOf(
                "${idx + 1}",
                "${med.name}\n${med.doseText}".trim(),
                names,
                "البداية: ${med.startDateIso}\n${med.schedulePattern} (${med.exactTimesCsv})".trim(),
                notesCombined
            )
        }
        return exportStructuredTablePdf(
            context = context,
            title = "مواقيت — سجل الأدوية المحلي",
            subtitle = "ملاحظة: هذه البيانات مُدخلة من قِبل المستخدم للتنظيم والتذكير فقط.",
            columns = columns,
            rows = rows,
            fontKey = fontKey,
            appearanceMode = appearanceMode,
            fileName = "mawaqeet_medications.pdf"
        )
    }

    /** Synchronous compatibility wrapper for callers expecting File?. */
    fun exportArabicTextPdf(
        context: Context,
        title: String,
        lines: List<String>,
        fileName: String,
        fontKey: String = "THMANYAH",
        appearanceMode: PdfAppearanceMode = PdfAppearanceMode.ORIGINAL
    ): File? {
        return try {
            val doc = PdfDocument()
            val palette = paletteFor(appearanceMode)
            val regularTf = resolveTypeface(context, fontKey, bold = false)
            val boldTf = resolveTypeface(context, fontKey, bold = true)
            val pc = PagedCanvas(doc, palette, title, regularTf, boldTf)
            pc.startNextPage()
            val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = palette.bodyText
                textSize = 11.2f
                typeface = regularTf
            }
            lines.forEach { rawLine ->
                if (rawLine.isBlank()) {
                    pc.y += 8f
                } else {
                    val layout = buildRtlLayout(rawLine, tp, CONTENT_WIDTH.toInt())
                    pc.ensureSpace(layout.height + 4f)
                    pc.canvas?.let { c ->
                        c.save()
                        c.translate(MARGIN_H, pc.y)
                        layout.draw(c)
                        c.restore()
                    }
                    pc.y += layout.height + 5f
                }
            }
            pc.finish()
            val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
            val safeName = fileName.replace(Regex("[^a-zA-Z0-9_.-]"), "_").ifBlank { "export.pdf" }
            val outFile = File(exportDir, if (safeName.endsWith(".pdf")) safeName else "$safeName.pdf")
            outFile.outputStream().use { doc.writeTo(it) }
            doc.close()
            outFile
        } catch (_: Exception) {
            null
        }
    }

    /** Copies a generated PDF file into a user-selected SAF destination Uri. */
    suspend fun savePdfToUri(context: Context, pdfFile: File, targetUri: Uri): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                context.contentResolver.openOutputStream(targetUri)?.use { out ->
                    pdfFile.inputStream().use { input -> input.copyTo(out) }
                    out.flush()
                } ?: error("تعذّر فتح ملف الوجهة للكتابة.")
            }
        }

    fun sharePdf(context: Context, file: File, chooserTitle: String = "مشاركة ملف PDF") {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, chooserTitle))
    }
}
