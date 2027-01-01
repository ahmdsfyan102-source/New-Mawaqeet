package com.example.ui.screens.notes

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import com.example.data.local.NoteEntity
import com.example.ui.theme.AppBackgroundPresets
import com.example.ui.theme.AppFontOption
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

/**
 * Genuine bundled font weights per family matching [com.example.ui.theme.AppFontOption] and res/font/.
 * Only real font weight files bundled inside the APK are exposed here — zero synthetic weights.
 */
object NoteFontCatalog {
    data class WeightOption(val value: Int, val labelAr: String)

    val allFamilies: List<Pair<String, String>> = listOf(
        "THMANYAH" to "ثمانية",
        "CAIRO" to "القاهرة",
        "TAJAWAL" to "تجوال",
        "IBM_PLEX" to "آي بي إم",
        "ALMARAI" to "المراعي",
        "AMIRI" to "أميري"
    )

    private val weightsByFamily: Map<String, List<WeightOption>> = mapOf(
        "THMANYAH" to listOf(
            WeightOption(300, "خفيف"),
            WeightOption(400, "عادي"),
            WeightOption(500, "متوسط"),
            WeightOption(700, "عريض"),
            WeightOption(900, "أسود")
        ),
        "CAIRO" to listOf(
            WeightOption(200, "شديد الخفة"),
            WeightOption(300, "خفيف"),
            WeightOption(400, "عادي"),
            WeightOption(500, "متوسط"),
            WeightOption(600, "شبه عريض"),
            WeightOption(700, "عريض"),
            WeightOption(800, "عريض جداً"),
            WeightOption(900, "أسود")
        ),
        "TAJAWAL" to listOf(
            WeightOption(200, "شديد الخفة"),
            WeightOption(300, "خفيف"),
            WeightOption(400, "عادي"),
            WeightOption(500, "متوسط"),
            WeightOption(700, "عريض"),
            WeightOption(800, "عريض جداً"),
            WeightOption(900, "أسود")
        ),
        "IBM_PLEX" to listOf(
            WeightOption(100, "رفيع"),
            WeightOption(200, "شديد الخفة"),
            WeightOption(300, "خفيف"),
            WeightOption(400, "عادي"),
            WeightOption(500, "متوسط"),
            WeightOption(600, "شبه عريض"),
            WeightOption(700, "عريض")
        ),
        "ALMARAI" to listOf(
            WeightOption(300, "خفيف"),
            WeightOption(400, "عادي"),
            WeightOption(700, "عريض"),
            WeightOption(800, "عريض جداً")
        ),
        "AMIRI" to listOf(
            WeightOption(400, "عادي"),
            WeightOption(700, "عريض")
        )
    )

    fun weightsFor(fontKey: String): List<WeightOption> =
        weightsByFamily[fontKey] ?: weightsByFamily["THMANYAH"]!!

    fun nearestSupportedWeight(fontKey: String, requestedWeight: Int): Int {
        if (requestedWeight <= 0) return 0
        val options = weightsFor(fontKey)
        return options.minByOrNull { kotlin.math.abs(it.value - requestedWeight) }?.value ?: 400
    }

    fun headingFontSizeSp(headingLevel: Int): Float? = when (headingLevel) {
        1 -> 24f
        2 -> 20f
        3 -> 18f
        else -> null
    }
}

/**
 * Genuine range-based inline formatting span applying ONLY to [start, end) characters
 * inside a [NoteBlock.TextBlock].
 */
data class InlineTextSpan(
    val start: Int,
    val end: Int,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val underline: Boolean = false,
    val strikethrough: Boolean = false,
    val colorHex: String = "",
    val highlightHex: String = "",
    val fontSizeSp: Float? = null,
    val headingLevel: Int = 0,
    val fontKey: String = "",
    val fontWeightValue: Int = 0
) {
    fun hasAnyStyle(): Boolean =
        bold || italic || underline || strikethrough ||
            colorHex.isNotBlank() || highlightHex.isNotBlank() ||
            fontSizeSp != null || headingLevel in 1..3 ||
            fontKey.isNotBlank() || fontWeightValue > 0

    fun hasSameStyleAs(other: InlineTextSpan): Boolean =
        bold == other.bold &&
            italic == other.italic &&
            underline == other.underline &&
            strikethrough == other.strikethrough &&
            colorHex == other.colorHex &&
            highlightHex == other.highlightHex &&
            fontSizeSp == other.fontSizeSp &&
            headingLevel == other.headingLevel &&
            fontKey == other.fontKey &&
            fontWeightValue == other.fontWeightValue
}

enum class InlineFormatToggle { BOLD, ITALIC, UNDERLINE, STRIKETHROUGH, CLEAR }

data class ActiveInlineStyles(
    val bold: Boolean = false,
    val italic: Boolean = false,
    val underline: Boolean = false,
    val strikethrough: Boolean = false,
    val colorHex: String = "",
    val highlightHex: String = "",
    val fontSizeSp: Float? = null,
    val headingLevel: Int = 0,
    val fontKey: String = "",
    val fontWeightValue: Int = 0
)

data class NoteChecklistItem(
    val id: String = newNoteElementId("chk"),
    val checked: Boolean = false,
    val text: String = ""
)

data class DrawingPoint(val x: Float, val y: Float)

data class DrawingStroke(
    val colorHex: String = "FF3C1810",
    val strokeWidth: Float = 5f,
    val points: List<DrawingPoint> = emptyList()
)

sealed class NoteBlock(open val id: String) {
    data class TextBlock(
        override val id: String = newNoteElementId("txt"),
        val text: String = "",
        val spans: List<InlineTextSpan> = emptyList()
    ) : NoteBlock(id)

    data class TableBlock(
        override val id: String = newNoteElementId("tbl"),
        val rows: List<List<String>> = listOf(listOf("", ""), listOf("", ""))
    ) : NoteBlock(id)

    data class ChecklistBlock(
        override val id: String = newNoteElementId("lst"),
        val items: List<NoteChecklistItem> = listOf(NoteChecklistItem())
    ) : NoteBlock(id)

    data class DrawingBlock(
        override val id: String = newNoteElementId("drw"),
        val strokes: List<DrawingStroke> = emptyList()
    ) : NoteBlock(id)

    data class ImageBlock(
        override val id: String = newNoteElementId("img"),
        val attachmentId: Long = 0L,
        val localPath: String = "",
        val caption: String = "",
        val widthPercent: Float = 1.0f,
        val rotationDegrees: Int = 0,
        val cropToFill: Boolean = false
    ) : NoteBlock(id)
}

fun newNoteElementId(prefix: String): String = "${prefix}_${UUID.randomUUID().toString().take(8)}"

/**
 * Pure span-manipulation helper: handles incremental edits, range splitting,
 * toggling styles on selections ONLY, and composing AnnotatedString output.
 */
object InlineSpanEngine {

    /**
     * Normalizes spans: clamps to [0, textLength], discards empty or unstyled spans,
     * splits overlapping boundaries into non-overlapping sorted segments, and merges adjacent
     * identical segments.
     */
    fun normalize(spans: List<InlineTextSpan>, textLength: Int): List<InlineTextSpan> {
        if (textLength <= 0 || spans.isEmpty()) return emptyList()
        val valid = spans
            .map { it.copy(start = it.start.coerceIn(0, textLength), end = it.end.coerceIn(0, textLength)) }
            .filter { it.end > it.start && it.hasAnyStyle() }
        if (valid.isEmpty()) return emptyList()

        val bounds = sortedSetOf<Int>()
        valid.forEach {
            bounds.add(it.start)
            bounds.add(it.end)
        }
        val pts = bounds.toList()
        val out = mutableListOf<InlineTextSpan>()
        for (i in 0 until pts.size - 1) {
            val s = pts[i]
            val e = pts[i + 1]
            if (e <= s) continue
            val covering = valid.filter { it.start <= s && it.end >= e }
            if (covering.isEmpty()) continue
            val merged = InlineTextSpan(
                start = s,
                end = e,
                bold = covering.any { it.bold },
                italic = covering.any { it.italic },
                underline = covering.any { it.underline },
                strikethrough = covering.any { it.strikethrough },
                colorHex = covering.lastOrNull { it.colorHex.isNotBlank() }?.colorHex.orEmpty(),
                highlightHex = covering.lastOrNull { it.highlightHex.isNotBlank() }?.highlightHex.orEmpty(),
                fontSizeSp = covering.lastOrNull { it.fontSizeSp != null }?.fontSizeSp,
                headingLevel = covering.lastOrNull { it.headingLevel in 1..3 }?.headingLevel ?: 0,
                fontKey = covering.lastOrNull { it.fontKey.isNotBlank() }?.fontKey.orEmpty(),
                fontWeightValue = covering.lastOrNull { it.fontWeightValue > 0 }?.fontWeightValue ?: 0
            )
            if (!merged.hasAnyStyle()) continue
            val prev = out.lastOrNull()
            if (prev != null && prev.end == merged.start && prev.hasSameStyleAs(merged)) {
                out[out.lastIndex] = prev.copy(end = merged.end)
            } else {
                out.add(merged)
            }
        }
        return out
    }

    /** Adjusts span offsets smoothly after any text insertion, deletion, or replacement. */
    fun adjustForTextChange(
        spans: List<InlineTextSpan>,
        oldText: String,
        newText: String
    ): List<InlineTextSpan> {
        if (oldText == newText || spans.isEmpty()) return normalize(spans, newText.length)
        val oldLen = oldText.length
        val newLen = newText.length
        val minLen = minOf(oldLen, newLen)
        var prefix = 0
        while (prefix < minLen && oldText[prefix] == newText[prefix]) prefix++
        var suffix = 0
        while (suffix < minLen - prefix && oldText[oldLen - 1 - suffix] == newText[newLen - 1 - suffix]) {
            suffix++
        }
        val oldChangeEnd = oldLen - suffix
        val delta = newLen - oldLen

        val adjusted = spans.mapNotNull { sp ->
            val newStart = when {
                sp.end <= prefix -> sp.start
                sp.start >= oldChangeEnd -> sp.start + delta
                sp.start <= prefix -> sp.start
                else -> prefix
            }
            val newEnd = when {
                sp.end <= prefix -> sp.end
                sp.end >= oldChangeEnd -> sp.end + delta
                sp.start <= prefix && sp.end > prefix -> (sp.end + delta).coerceAtLeast(prefix)
                else -> prefix
            }
            if (newEnd > newStart) sp.copy(start = newStart, end = newEnd) else null
        }
        return normalize(adjusted, newLen)
    }

    /** Splits spans cleanly at [cursorOffset] for inline element insertion (e.g., table at cursor). */
    fun splitSpans(
        spans: List<InlineTextSpan>,
        textLength: Int,
        cursorOffset: Int
    ): Pair<List<InlineTextSpan>, List<InlineTextSpan>> {
        val cut = cursorOffset.coerceIn(0, textLength)
        val left = mutableListOf<InlineTextSpan>()
        val right = mutableListOf<InlineTextSpan>()
        normalize(spans, textLength).forEach { sp ->
            if (sp.end <= cut) {
                left.add(sp)
            } else if (sp.start >= cut) {
                right.add(sp.copy(start = sp.start - cut, end = sp.end - cut))
            } else {
                left.add(sp.copy(end = cut))
                right.add(sp.copy(start = 0, end = sp.end - cut))
            }
        }
        return normalize(left, cut) to normalize(right, textLength - cut)
    }

    /** Shifts all spans forward by [offset] when concatenating two text blocks. */
    fun shiftSpans(spans: List<InlineTextSpan>, offset: Int): List<InlineTextSpan> =
        spans.map { it.copy(start = it.start + offset, end = it.end + offset) }

    /** Inspects which styles are completely active over the selected range [selStart, selEnd). */
    fun activeStylesInRange(
        spans: List<InlineTextSpan>,
        selStart: Int,
        selEnd: Int,
        textLength: Int
    ): ActiveInlineStyles {
        val s = minOf(selStart, selEnd).coerceIn(0, textLength)
        val e = maxOf(selStart, selEnd).coerceIn(0, textLength)
        if (e <= s) return ActiveInlineStyles()
        val norm = normalize(spans, textLength)
        fun allCovered(predicate: (InlineTextSpan) -> Boolean): Boolean {
            var pos = s
            for (sp in norm) {
                if (sp.end <= pos) continue
                if (sp.start > pos) return false
                if (!predicate(sp)) return false
                pos = sp.end
                if (pos >= e) return true
            }
            return pos >= e
        }
        val firstMatch = norm.firstOrNull { it.end > s && it.start < e }
        return ActiveInlineStyles(
            bold = allCovered { it.bold || it.fontWeightValue >= 700 },
            italic = allCovered { it.italic },
            underline = allCovered { it.underline },
            strikethrough = allCovered { it.strikethrough },
            colorHex = firstMatch?.colorHex.orEmpty(),
            highlightHex = firstMatch?.highlightHex.orEmpty(),
            fontSizeSp = firstMatch?.fontSizeSp,
            headingLevel = firstMatch?.headingLevel ?: 0,
            fontKey = firstMatch?.fontKey.orEmpty(),
            fontWeightValue = firstMatch?.fontWeightValue ?: 0
        )
    }

    /** Applies a toggle strictly to [selStart, selEnd) without affecting text outside selection. */
    fun toggleFormatOnRange(
        spans: List<InlineTextSpan>,
        selStart: Int,
        selEnd: Int,
        textLength: Int,
        toggle: InlineFormatToggle
    ): List<InlineTextSpan> {
        val s = minOf(selStart, selEnd).coerceIn(0, textLength)
        val e = maxOf(selStart, selEnd).coerceIn(0, textLength)
        if (e <= s) return normalize(spans, textLength)

        val currentActive = activeStylesInRange(spans, s, e, textLength)
        return transformRange(spans, s, e, textLength) { sp ->
            when (toggle) {
                InlineFormatToggle.BOLD -> sp.copy(bold = !currentActive.bold)
                InlineFormatToggle.ITALIC -> sp.copy(italic = !currentActive.italic)
                InlineFormatToggle.UNDERLINE -> sp.copy(underline = !currentActive.underline)
                InlineFormatToggle.STRIKETHROUGH -> sp.copy(strikethrough = !currentActive.strikethrough)
                InlineFormatToggle.CLEAR -> InlineTextSpan(sp.start, sp.end)
            }
        }
    }

    fun applyColorOnRange(
        spans: List<InlineTextSpan>,
        selStart: Int,
        selEnd: Int,
        textLength: Int,
        colorHex: String
    ): List<InlineTextSpan> {
        val s = minOf(selStart, selEnd).coerceIn(0, textLength)
        val e = maxOf(selStart, selEnd).coerceIn(0, textLength)
        if (e <= s) return normalize(spans, textLength)
        return transformRange(spans, s, e, textLength) { it.copy(colorHex = colorHex) }
    }

    fun applyHighlightOnRange(
        spans: List<InlineTextSpan>,
        selStart: Int,
        selEnd: Int,
        textLength: Int,
        highlightHex: String
    ): List<InlineTextSpan> {
        val s = minOf(selStart, selEnd).coerceIn(0, textLength)
        val e = maxOf(selStart, selEnd).coerceIn(0, textLength)
        if (e <= s) return normalize(spans, textLength)
        return transformRange(spans, s, e, textLength) { it.copy(highlightHex = highlightHex) }
    }

    fun applyFontSizeDeltaOnRange(
        spans: List<InlineTextSpan>,
        selStart: Int,
        selEnd: Int,
        textLength: Int,
        deltaSp: Float,
        defaultSizeSp: Float = 16f
    ): List<InlineTextSpan> {
        val s = minOf(selStart, selEnd).coerceIn(0, textLength)
        val e = maxOf(selStart, selEnd).coerceIn(0, textLength)
        if (e <= s) return normalize(spans, textLength)
        return transformRange(spans, s, e, textLength) { sp ->
            val current = sp.fontSizeSp ?: NoteFontCatalog.headingFontSizeSp(sp.headingLevel) ?: defaultSizeSp
            val next = (current + deltaSp).coerceIn(10f, 40f)
            sp.copy(fontSizeSp = next)
        }
    }

    fun applyHeadingOnRange(
        spans: List<InlineTextSpan>,
        selStart: Int,
        selEnd: Int,
        textLength: Int,
        level: Int
    ): List<InlineTextSpan> {
        val s = minOf(selStart, selEnd).coerceIn(0, textLength)
        val e = maxOf(selStart, selEnd).coerceIn(0, textLength)
        if (e <= s) return normalize(spans, textLength)
        val safeLevel = level.coerceIn(0, 3)
        val currentActive = activeStylesInRange(spans, s, e, textLength)
        val targetLevel = if (safeLevel > 0 && currentActive.headingLevel == safeLevel) 0 else safeLevel
        return transformRange(spans, s, e, textLength) { sp ->
            sp.copy(
                headingLevel = targetLevel,
                fontSizeSp = NoteFontCatalog.headingFontSizeSp(targetLevel)
            )
        }
    }

    fun applyFontFamilyOnRange(
        spans: List<InlineTextSpan>,
        selStart: Int,
        selEnd: Int,
        textLength: Int,
        fontKey: String
    ): List<InlineTextSpan> {
        val s = minOf(selStart, selEnd).coerceIn(0, textLength)
        val e = maxOf(selStart, selEnd).coerceIn(0, textLength)
        if (e <= s) return normalize(spans, textLength)
        return transformRange(spans, s, e, textLength) { sp ->
            val nextWeight = if (sp.fontWeightValue > 0 && fontKey.isNotBlank()) {
                NoteFontCatalog.nearestSupportedWeight(fontKey, sp.fontWeightValue)
            } else {
                sp.fontWeightValue
            }
            sp.copy(fontKey = fontKey, fontWeightValue = nextWeight)
        }
    }

    fun applyFontWeightOnRange(
        spans: List<InlineTextSpan>,
        selStart: Int,
        selEnd: Int,
        textLength: Int,
        weightValue: Int,
        fallbackFontKey: String = "THMANYAH"
    ): List<InlineTextSpan> {
        val s = minOf(selStart, selEnd).coerceIn(0, textLength)
        val e = maxOf(selStart, selEnd).coerceIn(0, textLength)
        if (e <= s) return normalize(spans, textLength)
        return transformRange(spans, s, e, textLength) { sp ->
            val effectiveFamily = sp.fontKey.ifBlank { fallbackFontKey }
            val safeWeight = if (weightValue <= 0) 0 else NoteFontCatalog.nearestSupportedWeight(effectiveFamily, weightValue)
            sp.copy(
                fontWeightValue = safeWeight,
                bold = if (safeWeight > 0) safeWeight >= 700 else sp.bold
            )
        }
    }

    private fun transformRange(
        spans: List<InlineTextSpan>,
        s: Int,
        e: Int,
        textLength: Int,
        transform: (InlineTextSpan) -> InlineTextSpan
    ): List<InlineTextSpan> {
        val norm = normalize(spans, textLength)
        val pts = sortedSetOf(0, textLength, s, e)
        norm.forEach {
            pts.add(it.start)
            pts.add(it.end)
        }
        val list = pts.toList()
        val rebuilt = mutableListOf<InlineTextSpan>()
        for (i in 0 until list.size - 1) {
            val segStart = list[i]
            val segEnd = list[i + 1]
            if (segEnd <= segStart) continue
            val existing = norm.firstOrNull { it.start <= segStart && it.end >= segEnd }
                ?: InlineTextSpan(segStart, segEnd)
            val piece = existing.copy(start = segStart, end = segEnd)
            val updated = if (segStart >= s && segEnd <= e) transform(piece) else piece
            if (updated.hasAnyStyle()) rebuilt.add(updated)
        }
        return normalize(rebuilt, textLength)
    }

    fun toAnnotatedString(
        text: String,
        spans: List<InlineTextSpan>,
        defaultColor: Color = Color.Unspecified,
        activeGlobalFontKey: String = ""
    ): AnnotatedString {
        val norm = normalize(spans, text.length)
        if (norm.isEmpty()) return AnnotatedString(text)
        return buildAnnotatedString {
            append(text)
            norm.forEach { sp ->
                val decList = mutableListOf<TextDecoration>()
                if (sp.underline) decList.add(TextDecoration.Underline)
                if (sp.strikethrough) decList.add(TextDecoration.LineThrough)
                val dec = when (decList.size) {
                    0 -> null
                    1 -> decList.first()
                    else -> TextDecoration.combine(decList)
                }
                val fg = AppBackgroundPresets.parseHexOrNull(sp.colorHex) ?: defaultColor
                val bg = AppBackgroundPresets.parseHexOrNull(sp.highlightHex) ?: Color.Unspecified
                val resolvedWeight = when {
                    sp.fontWeightValue > 0 -> {
                        val safeW = if (activeGlobalFontKey.isNotBlank()) {
                            NoteFontCatalog.nearestSupportedWeight(activeGlobalFontKey, sp.fontWeightValue)
                        } else {
                            sp.fontWeightValue.coerceIn(100, 900)
                        }
                        FontWeight(safeW)
                    }
                    sp.bold -> FontWeight.Bold
                    sp.headingLevel in 1..3 -> FontWeight.Bold
                    else -> null
                }
                val resolvedSize = when {
                    sp.fontSizeSp != null -> sp.fontSizeSp.sp
                    sp.headingLevel in 1..3 -> NoteFontCatalog.headingFontSizeSp(sp.headingLevel)?.sp ?: TextUnit.Unspecified
                    else -> TextUnit.Unspecified
                }
                addStyle(
                    SpanStyle(
                        fontWeight = resolvedWeight,
                        fontStyle = if (sp.italic) FontStyle.Italic else null,
                        fontSize = resolvedSize,
                        fontFamily = null,
                        textDecoration = dec,
                        color = fg,
                        background = bg
                    ),
                    sp.start,
                    sp.end
                )
            }
        }
    }
}

/**
 * Genuine mixed-content note document preserving the exact order of paragraphs (with per-range spans),
 * inline tables, checklists, and drawings. Persisted locally in Room via [NoteEntity.richSpansJson].
 */
data class NoteDocument(
    val version: Int = CURRENT_VERSION,
    val blocks: List<NoteBlock> = listOf(NoteBlock.TextBlock()),
    val fontKey: String = "CAIRO",
    val fontSizeSp: Float = 16f,
    val images: List<NoteRichImageMeta> = emptyList()
) {
    /** Inserts an inline table directly at [cursorOffset] inside [targetBlockId], preserving text & spans before and after. */
    fun insertTableAtCursor(
        targetBlockId: String?,
        cursorOffset: Int,
        rows: Int = 2,
        cols: Int = 2
    ): Pair<NoteDocument, NoteBlock.TableBlock> {
        val newTable = NoteBlock.TableBlock(
            rows = List(rows.coerceAtLeast(1)) { List(cols.coerceAtLeast(1)) { "" } }
        )
        val idx = targetBlockId?.let { id -> blocks.indexOfFirst { it.id == id } } ?: -1
        if (idx >= 0 && blocks[idx] is NoteBlock.TextBlock) {
            val target = blocks[idx] as NoteBlock.TextBlock
            val safeCut = cursorOffset.coerceIn(0, target.text.length)
            val beforeText = target.text.substring(0, safeCut)
            val afterText = target.text.substring(safeCut)
            // Trim single joining newline right at cut boundary so no awkward blank line appears
            val cleanAfter = if (afterText.startsWith("\n")) afterText.substring(1) else afterText
            val afterDelta = if (afterText.startsWith("\n")) 1 else 0
            val (leftSpans, rightSpansRaw) = InlineSpanEngine.splitSpans(target.spans, target.text.length, safeCut)
            val rightSpans = if (afterDelta > 0) {
                InlineSpanEngine.normalize(
                    rightSpansRaw.mapNotNull {
                        val ns = (it.start - afterDelta).coerceAtLeast(0)
                        val ne = it.end - afterDelta
                        if (ne > ns) it.copy(start = ns, end = ne) else null
                    },
                    cleanAfter.length
                )
            } else {
                rightSpansRaw
            }
            val cleanBefore = if (beforeText.endsWith("\n")) beforeText.dropLast(1) else beforeText
            val adjustedLeft = InlineSpanEngine.normalize(leftSpans, cleanBefore.length)

            val updated = mutableListOf<NoteBlock>()
            updated.addAll(blocks.subList(0, idx))
            updated.add(NoteBlock.TextBlock(id = target.id, text = cleanBefore, spans = adjustedLeft))
            updated.add(newTable)
            updated.add(NoteBlock.TextBlock(text = cleanAfter, spans = rightSpans))
            if (idx + 1 < blocks.size) {
                updated.addAll(blocks.subList(idx + 1, blocks.size))
            }
            return copy(blocks = ensureTrailingTextBlock(updated)) to newTable
        }

        // Fallback when cursor is not inside a text block: insert after target block or at end
        val updated = blocks.toMutableList()
        val insertPos = if (idx >= 0) idx + 1 else updated.size
        updated.add(insertPos, newTable)
        if (insertPos == updated.lastIndex || updated[insertPos + 1] !is NoteBlock.TextBlock) {
            updated.add(insertPos + 1, NoteBlock.TextBlock())
        }
        return copy(blocks = ensureLeadingAndTrailingText(updated)) to newTable
    }

    /**
     * Inserts an inline [NoteBlock.ImageBlock] directly at [cursorOffset] inside [targetBlockId],
     * splitting any surrounding text & spans cleanly so the user can write before, after,
     * and between images or insert tables around them.
     */
    fun insertImageAtCursor(
        targetBlockId: String?,
        cursorOffset: Int,
        localPath: String,
        attachmentId: Long = 0L,
        caption: String = ""
    ): Pair<NoteDocument, NoteBlock.ImageBlock> {
        val newImage = NoteBlock.ImageBlock(
            attachmentId = attachmentId,
            localPath = localPath,
            caption = caption
        )
        val idx = targetBlockId?.let { id -> blocks.indexOfFirst { it.id == id } } ?: -1
        if (idx >= 0 && blocks[idx] is NoteBlock.TextBlock) {
            val target = blocks[idx] as NoteBlock.TextBlock
            val safeCut = cursorOffset.coerceIn(0, target.text.length)
            val beforeText = target.text.substring(0, safeCut)
            val afterText = target.text.substring(safeCut)
            val cleanAfter = if (afterText.startsWith("\n")) afterText.substring(1) else afterText
            val afterDelta = if (afterText.startsWith("\n")) 1 else 0
            val (leftSpans, rightSpansRaw) = InlineSpanEngine.splitSpans(target.spans, target.text.length, safeCut)
            val rightSpans = if (afterDelta > 0) {
                InlineSpanEngine.normalize(
                    rightSpansRaw.mapNotNull {
                        val ns = (it.start - afterDelta).coerceAtLeast(0)
                        val ne = it.end - afterDelta
                        if (ne > ns) it.copy(start = ns, end = ne) else null
                    },
                    cleanAfter.length
                )
            } else {
                rightSpansRaw
            }
            val cleanBefore = if (beforeText.endsWith("\n")) beforeText.dropLast(1) else beforeText
            val adjustedLeft = InlineSpanEngine.normalize(leftSpans, cleanBefore.length)

            val updated = mutableListOf<NoteBlock>()
            updated.addAll(blocks.subList(0, idx))
            updated.add(NoteBlock.TextBlock(id = target.id, text = cleanBefore, spans = adjustedLeft))
            updated.add(newImage)
            updated.add(NoteBlock.TextBlock(text = cleanAfter, spans = rightSpans))
            if (idx + 1 < blocks.size) {
                updated.addAll(blocks.subList(idx + 1, blocks.size))
            }
            return copy(blocks = ensureTrailingTextBlock(updated)) to newImage
        }

        val updated = blocks.toMutableList()
        val insertPos = if (idx >= 0) idx + 1 else updated.size
        updated.add(insertPos, newImage)
        if (insertPos == updated.lastIndex || updated[insertPos + 1] !is NoteBlock.TextBlock) {
            updated.add(insertPos + 1, NoteBlock.TextBlock())
        }
        return copy(blocks = ensureLeadingAndTrailingText(updated)) to newImage
    }

    fun updateImageBlock(
        blockId: String,
        transform: (NoteBlock.ImageBlock) -> NoteBlock.ImageBlock
    ): NoteDocument = copy(
        blocks = blocks.map { b ->
            if (b is NoteBlock.ImageBlock && b.id == blockId) transform(b) else b
        }
    )

    /** Inserts an inline checklist block at cursor or appends cleanly. */
    fun insertChecklistBlockAt(targetBlockId: String?): NoteDocument {
        val newBlock = NoteBlock.ChecklistBlock()
        val idx = targetBlockId?.let { id -> blocks.indexOfFirst { it.id == id } } ?: -1
        val updated = blocks.toMutableList()
        val pos = if (idx >= 0) idx + 1 else updated.size
        updated.add(pos, newBlock)
        return copy(blocks = ensureTrailingTextBlock(updated))
    }

    /** Inserts or updates a drawing block right in document order. */
    fun upsertDrawingBlock(strokes: List<DrawingStroke>, existingBlockId: String? = null, afterBlockId: String? = null): NoteDocument {
        if (existingBlockId != null) {
            val idx = blocks.indexOfFirst { it.id == existingBlockId }
            if (idx >= 0) {
                val updated = blocks.toMutableList()
                updated[idx] = NoteBlock.DrawingBlock(id = existingBlockId, strokes = strokes)
                return copy(blocks = ensureTrailingTextBlock(updated))
            }
        }
        val newBlock = NoteBlock.DrawingBlock(strokes = strokes)
        val idx = afterBlockId?.let { id -> blocks.indexOfFirst { it.id == id } } ?: -1
        val updated = blocks.toMutableList()
        val pos = if (idx >= 0) idx + 1 else updated.size
        updated.add(pos, newBlock)
        return copy(blocks = ensureTrailingTextBlock(updated))
    }

    fun updateTextBlock(blockId: String, newText: String): NoteDocument {
        val updated = blocks.map { b ->
            if (b is NoteBlock.TextBlock && b.id == blockId) {
                val newSpans = InlineSpanEngine.adjustForTextChange(b.spans, b.text, newText)
                b.copy(text = newText, spans = newSpans)
            } else b
        }
        return copy(blocks = updated)
    }

    fun updateTextBlockWithSpans(blockId: String, newText: String, newSpans: List<InlineTextSpan>): NoteDocument {
        val updated = blocks.map { b ->
            if (b is NoteBlock.TextBlock && b.id == blockId) {
                b.copy(text = newText, spans = InlineSpanEngine.normalize(newSpans, newText.length))
            } else b
        }
        return copy(blocks = updated)
    }

    fun applyFormatToggle(
        blockId: String,
        selStart: Int,
        selEnd: Int,
        toggle: InlineFormatToggle
    ): NoteDocument {
        val updated = blocks.map { b ->
            if (b is NoteBlock.TextBlock && b.id == blockId) {
                b.copy(spans = InlineSpanEngine.toggleFormatOnRange(b.spans, selStart, selEnd, b.text.length, toggle))
            } else b
        }
        return copy(blocks = updated)
    }

    fun applyColor(blockId: String, selStart: Int, selEnd: Int, colorHex: String): NoteDocument {
        val updated = blocks.map { b ->
            if (b is NoteBlock.TextBlock && b.id == blockId) {
                b.copy(spans = InlineSpanEngine.applyColorOnRange(b.spans, selStart, selEnd, b.text.length, colorHex))
            } else b
        }
        return copy(blocks = updated)
    }

    fun applyHighlight(blockId: String, selStart: Int, selEnd: Int, highlightHex: String): NoteDocument {
        val updated = blocks.map { b ->
            if (b is NoteBlock.TextBlock && b.id == blockId) {
                b.copy(spans = InlineSpanEngine.applyHighlightOnRange(b.spans, selStart, selEnd, b.text.length, highlightHex))
            } else b
        }
        return copy(blocks = updated)
    }

    fun applyFontSizeDelta(blockId: String, selStart: Int, selEnd: Int, deltaSp: Float): NoteDocument {
        val updated = blocks.map { b ->
            if (b is NoteBlock.TextBlock && b.id == blockId) {
                b.copy(spans = InlineSpanEngine.applyFontSizeDeltaOnRange(b.spans, selStart, selEnd, b.text.length, deltaSp, fontSizeSp))
            } else b
        }
        return copy(blocks = updated)
    }

    fun applyHeading(blockId: String, selStart: Int, selEnd: Int, level: Int): NoteDocument {
        val updated = blocks.map { b ->
            if (b is NoteBlock.TextBlock && b.id == blockId) {
                b.copy(spans = InlineSpanEngine.applyHeadingOnRange(b.spans, selStart, selEnd, b.text.length, level))
            } else b
        }
        return copy(blocks = updated)
    }

    fun applySpanFontFamily(blockId: String, selStart: Int, selEnd: Int, spanFontKey: String): NoteDocument {
        val updated = blocks.map { b ->
            if (b is NoteBlock.TextBlock && b.id == blockId) {
                b.copy(spans = InlineSpanEngine.applyFontFamilyOnRange(b.spans, selStart, selEnd, b.text.length, spanFontKey))
            } else b
        }
        return copy(blocks = updated)
    }

    fun applySpanFontWeight(blockId: String, selStart: Int, selEnd: Int, weightValue: Int): NoteDocument {
        val updated = blocks.map { b ->
            if (b is NoteBlock.TextBlock && b.id == blockId) {
                b.copy(spans = InlineSpanEngine.applyFontWeightOnRange(b.spans, selStart, selEnd, b.text.length, weightValue, fontKey))
            } else b
        }
        return copy(blocks = updated)
    }

    /**
     * Safely migrates/normalizes a note to inherit [activeGlobalFontKey], stripping foreign
     * inline font-family overrides and mapping weights to the nearest bundled weight of
     * [activeGlobalFontKey] without losing any text, colors, headings, tables, or drawings.
     */
    fun normalizeToGlobalFont(activeGlobalFontKey: String): NoteDocument {
        val safeFamily = activeGlobalFontKey.ifBlank { "THMANYAH" }
        val normalizedBlocks = blocks.map { b ->
            if (b is NoteBlock.TextBlock) {
                val mappedSpans = b.spans.map { sp ->
                    val mappedWeight = if (sp.fontWeightValue > 0) {
                        NoteFontCatalog.nearestSupportedWeight(safeFamily, sp.fontWeightValue)
                    } else 0
                    sp.copy(fontKey = "", fontWeightValue = mappedWeight)
                }
                b.copy(spans = InlineSpanEngine.normalize(mappedSpans, b.text.length))
            } else b
        }
        return copy(fontKey = safeFamily, blocks = normalizedBlocks)
    }

    fun updateTableCell(tableId: String, rowIdx: Int, colIdx: Int, value: String): NoteDocument =
        updateTable(tableId) { rows ->
            rows.mapIndexed { ri, r ->
                if (ri == rowIdx) r.mapIndexed { ci, c -> if (ci == colIdx) value else c } else r
            }
        }

    fun addTableRow(tableId: String): NoteDocument = updateTable(tableId) { rows ->
        val cols = rows.firstOrNull()?.size?.coerceAtLeast(1) ?: 2
        rows + listOf(List(cols) { "" })
    }

    fun removeTableRow(tableId: String): NoteDocument = updateTable(tableId) { rows ->
        if (rows.size > 1) rows.dropLast(1) else rows
    }

    fun addTableColumn(tableId: String): NoteDocument = updateTable(tableId) { rows ->
        rows.map { it + "" }
    }

    fun removeTableColumn(tableId: String): NoteDocument = updateTable(tableId) { rows ->
        if ((rows.firstOrNull()?.size ?: 0) > 1) rows.map { it.dropLast(1) } else rows
    }

    fun removeBlock(blockId: String): NoteDocument {
        val remaining = blocks.filterNot { it.id == blockId }
        val merged = mutableListOf<NoteBlock>()
        remaining.forEach { b ->
            val prev = merged.lastOrNull()
            if (prev is NoteBlock.TextBlock && b is NoteBlock.TextBlock) {
                val joiner = if (prev.text.isEmpty() || b.text.isEmpty()) "" else "\n"
                val combinedText = prev.text + joiner + b.text
                val shift = prev.text.length + joiner.length
                val combinedSpans = InlineSpanEngine.normalize(
                    prev.spans + InlineSpanEngine.shiftSpans(b.spans, shift),
                    combinedText.length
                )
                merged[merged.lastIndex] = prev.copy(text = combinedText, spans = combinedSpans)
            } else {
                merged.add(b)
            }
        }
        return copy(blocks = ensureTrailingTextBlock(merged))
    }

    private fun updateTable(tableId: String, transform: (List<List<String>>) -> List<List<String>>): NoteDocument {
        return copy(
            blocks = blocks.map { b ->
                if (b is NoteBlock.TableBlock && b.id == tableId) b.copy(rows = transform(b.rows)) else b
            }
        )
    }

    fun hasMeaningfulContent(): Boolean = blocks.any { b ->
        when (b) {
            is NoteBlock.TextBlock -> b.text.isNotBlank()
            is NoteBlock.TableBlock -> b.rows.isNotEmpty()
            is NoteBlock.ChecklistBlock -> b.items.any { it.text.isNotBlank() }
            is NoteBlock.DrawingBlock -> b.strokes.isNotEmpty()
            is NoteBlock.ImageBlock -> b.localPath.isNotBlank()
        }
    }

    /** Plain text projection synced into NoteEntity.content for search, share, and PDF export. */
    fun toPlainTextProjection(): String = blocks.mapNotNull { b ->
        when (b) {
            is NoteBlock.TextBlock -> b.text.takeIf { it.isNotEmpty() }
            is NoteBlock.TableBlock -> b.rows.joinToString("\n") { row ->
                row.joinToString(" | ")
            }.takeIf { it.isNotBlank() }
            is NoteBlock.ChecklistBlock -> b.items
                .filter { it.text.isNotBlank() }
                .joinToString("\n") { (if (it.checked) "☑ " else "☐ ") + it.text }
                .takeIf { it.isNotBlank() }
            is NoteBlock.DrawingBlock -> if (b.strokes.isNotEmpty()) "[رسم]" else null
            is NoteBlock.ImageBlock -> b.caption.trim().takeIf { it.isNotBlank() }
        }
    }.joinToString("\n")

    /** Returns the first checklist block items (used for legacy checklistJson projection). */
    fun primaryChecklistProjection(): List<NoteSecurity.ChecklistLine> =
        blocks.filterIsInstance<NoteBlock.ChecklistBlock>()
            .flatMap { it.items }
            .filter { it.text.isNotBlank() || it.checked }
            .map { NoteSecurity.ChecklistLine(it.checked, it.text) }

    /** Returns JSON of all drawing strokes (synced to NoteEntity.drawingJson). */
    fun drawingJsonProjection(): String {
        val allDrawings = blocks.filterIsInstance<NoteBlock.DrawingBlock>().flatMap { it.strokes }
        return serializeStrokes(allDrawings)
    }

    fun toJson(): String {
        val root = JSONObject()
        root.put("docVersion", CURRENT_VERSION)
        root.put("fontKey", fontKey)
        root.put("fontSizeSp", fontSizeSp.toDouble())
        val blocksArr = JSONArray()
        blocks.forEach { block ->
            val obj = JSONObject()
            obj.put("id", block.id)
            when (block) {
                is NoteBlock.TextBlock -> {
                    obj.put("type", "TEXT")
                    obj.put("text", block.text)
                    val spanArr = JSONArray()
                    InlineSpanEngine.normalize(block.spans, block.text.length).forEach { sp ->
                        spanArr.put(
                            JSONObject().apply {
                                put("s", sp.start)
                                put("e", sp.end)
                                if (sp.bold) put("b", true)
                                if (sp.italic) put("i", true)
                                if (sp.underline) put("u", true)
                                if (sp.strikethrough) put("st", true)
                                if (sp.colorHex.isNotBlank()) put("c", sp.colorHex)
                                if (sp.highlightHex.isNotBlank()) put("h", sp.highlightHex)
                                if (sp.fontSizeSp != null) put("sz", sp.fontSizeSp.toDouble())
                                if (sp.headingLevel in 1..3) put("hd", sp.headingLevel)
                                if (sp.fontKey.isNotBlank()) put("fk", sp.fontKey)
                                if (sp.fontWeightValue > 0) put("fw", sp.fontWeightValue)
                            }
                        )
                    }
                    obj.put("spans", spanArr)
                }
                is NoteBlock.TableBlock -> {
                    obj.put("type", "TABLE")
                    val rowsArr = JSONArray()
                    block.rows.forEach { row ->
                        val cellArr = JSONArray()
                        row.forEach { cellArr.put(it) }
                        rowsArr.put(cellArr)
                    }
                    obj.put("rows", rowsArr)
                }
                is NoteBlock.ChecklistBlock -> {
                    obj.put("type", "CHECKLIST")
                    val itemsArr = JSONArray()
                    block.items.forEach { itObj ->
                        itemsArr.put(
                            JSONObject().apply {
                                put("id", itObj.id)
                                put("c", itObj.checked)
                                put("t", itObj.text)
                            }
                        )
                    }
                    obj.put("items", itemsArr)
                }
                is NoteBlock.DrawingBlock -> {
                    obj.put("type", "DRAWING")
                    obj.put("strokes", strokesToJsonArray(block.strokes))
                }
                is NoteBlock.ImageBlock -> {
                    obj.put("type", "IMAGE")
                    obj.put("attachmentId", block.attachmentId)
                    obj.put("localPath", block.localPath)
                    obj.put("caption", block.caption)
                    obj.put("widthPercent", block.widthPercent.toDouble())
                    obj.put("rotationDegrees", block.rotationDegrees)
                    obj.put("cropToFill", block.cropToFill)
                }
            }
            blocksArr.put(obj)
        }
        root.put("blocks", blocksArr)

        val imgArr = JSONArray()
        images.sortedBy { it.orderIndex }.forEachIndexed { idx, img ->
            imgArr.put(
                JSONObject().apply {
                    put("attachmentId", img.attachmentId)
                    put("localPath", img.localPath)
                    put("widthPercent", img.widthPercent.toDouble())
                    put("rotationDegrees", img.rotationDegrees)
                    put("cropToFill", img.cropToFill)
                    put("orderIndex", idx)
                }
            )
        }
        root.put("images", imgArr)
        return root.toString()
    }

    companion object {
        const val CURRENT_VERSION = 2

        private fun ensureTrailingTextBlock(list: List<NoteBlock>): List<NoteBlock> {
            if (list.isEmpty()) return listOf(NoteBlock.TextBlock())
            return if (list.last() is NoteBlock.TextBlock) list else list + NoteBlock.TextBlock()
        }

        private fun ensureLeadingAndTrailingText(list: List<NoteBlock>): List<NoteBlock> {
            val out = list.toMutableList()
            if (out.isEmpty() || out.first() !is NoteBlock.TextBlock) {
                out.add(0, NoteBlock.TextBlock())
            }
            if (out.last() !is NoteBlock.TextBlock) {
                out.add(NoteBlock.TextBlock())
            }
            return out
        }

        fun fromNoteEntity(note: NoteEntity): NoteDocument {
            val raw = note.richSpansJson
            if (raw.isNotBlank()) {
                runCatching {
                    val obj = JSONObject(raw)
                    if (obj.optInt("docVersion", 0) >= CURRENT_VERSION && obj.has("blocks")) {
                        return parseV2(obj, note)
                    }
                }
            }
            // Lossless migration from legacy v1 NoteEntity (content + global meta + tableJson + checklistJson + drawingJson)
            val legacyMeta = NoteRichMetadata.fromJson(raw)
            val blocks = mutableListOf<NoteBlock>()
            if (note.noteType == "CHECKLIST") {
                val parsed = NoteSecurity.parseChecklist(note.checklistJson).map {
                    NoteChecklistItem(checked = it.checked, text = it.text)
                }
                blocks.add(
                    NoteBlock.ChecklistBlock(
                        items = if (parsed.isNotEmpty()) parsed else listOf(NoteChecklistItem())
                    )
                )
            } else {
                val body = note.content
                val migratedSpans = if (
                    body.isNotEmpty() && (
                        legacyMeta.isBold || legacyMeta.isItalic ||
                            legacyMeta.isUnderline || legacyMeta.isStrike ||
                            legacyMeta.textColorHex.isNotBlank() || legacyMeta.highlightHex.isNotBlank()
                        )
                ) {
                    listOf(
                        InlineTextSpan(
                            start = 0,
                            end = body.length,
                            bold = legacyMeta.isBold,
                            italic = legacyMeta.isItalic,
                            underline = legacyMeta.isUnderline,
                            strikethrough = legacyMeta.isStrike,
                            colorHex = legacyMeta.textColorHex,
                            highlightHex = legacyMeta.highlightHex
                        )
                    )
                } else emptyList()
                blocks.add(NoteBlock.TextBlock(text = body, spans = migratedSpans))
            }

            if (note.tableJson.isNotBlank()) {
                val rows = note.tableJson.split("\n")
                    .filter { it.isNotEmpty() }
                    .map { it.split("|") }
                if (rows.isNotEmpty()) {
                    blocks.add(NoteBlock.TableBlock(rows = rows))
                    blocks.add(NoteBlock.TextBlock())
                }
            }

            val strokes = parseStrokes(note.drawingJson)
            if (strokes.isNotEmpty()) {
                blocks.add(NoteBlock.DrawingBlock(strokes = strokes))
                blocks.add(NoteBlock.TextBlock())
            }

            return NoteDocument(
                version = CURRENT_VERSION,
                blocks = if (note.noteType == "CHECKLIST") blocks else ensureTrailingTextBlock(blocks),
                fontKey = legacyMeta.fontKey,
                fontSizeSp = legacyMeta.fontSizeSp,
                images = legacyMeta.images
            )
        }

        private fun parseV2(obj: JSONObject, fallbackNote: NoteEntity): NoteDocument {
            val blocksArr = obj.optJSONArray("blocks") ?: JSONArray()
            val blocks = mutableListOf<NoteBlock>()
            for (i in 0 until blocksArr.length()) {
                val bo = blocksArr.optJSONObject(i) ?: continue
                val id = bo.optString("id").ifBlank { newNoteElementId("blk") }
                when (bo.optString("type")) {
                    "TEXT" -> {
                        val text = bo.optString("text", "")
                        val spArr = bo.optJSONArray("spans") ?: JSONArray()
                        val spans = mutableListOf<InlineTextSpan>()
                        for (j in 0 until spArr.length()) {
                            val so = spArr.optJSONObject(j) ?: continue
                            spans.add(
                                InlineTextSpan(
                                    start = so.optInt("s", 0),
                                    end = so.optInt("e", 0),
                                    bold = so.optBoolean("b", false),
                                    italic = so.optBoolean("i", false),
                                    underline = so.optBoolean("u", false),
                                    strikethrough = so.optBoolean("st", false),
                                    colorHex = so.optString("c", ""),
                                    highlightHex = so.optString("h", ""),
                                    fontSizeSp = if (so.has("sz")) so.optDouble("sz", 16.0).toFloat().coerceIn(10f, 40f) else null,
                                    headingLevel = so.optInt("hd", 0).coerceIn(0, 3),
                                    fontKey = so.optString("fk", ""),
                                    fontWeightValue = so.optInt("fw", 0).coerceIn(0, 900)
                                )
                            )
                        }
                        blocks.add(NoteBlock.TextBlock(id = id, text = text, spans = InlineSpanEngine.normalize(spans, text.length)))
                    }
                    "TABLE" -> {
                        val rowsArr = bo.optJSONArray("rows") ?: JSONArray()
                        val rows = mutableListOf<List<String>>()
                        for (r in 0 until rowsArr.length()) {
                            val rowArr = rowsArr.optJSONArray(r) ?: continue
                            val cells = MutableList(rowArr.length()) { c -> rowArr.optString(c, "") }
                            rows.add(cells)
                        }
                        if (rows.isNotEmpty()) blocks.add(NoteBlock.TableBlock(id = id, rows = rows))
                    }
                    "CHECKLIST" -> {
                        val itemsArr = bo.optJSONArray("items") ?: JSONArray()
                        val items = mutableListOf<NoteChecklistItem>()
                        for (k in 0 until itemsArr.length()) {
                            val io = itemsArr.optJSONObject(k) ?: continue
                            items.add(
                                NoteChecklistItem(
                                    id = io.optString("id").ifBlank { newNoteElementId("chk") },
                                    checked = io.optBoolean("c", false),
                                    text = io.optString("t", "")
                                )
                            )
                        }
                        blocks.add(NoteBlock.ChecklistBlock(id = id, items = items))
                    }
                    "DRAWING" -> {
                        val stArr = bo.optJSONArray("strokes") ?: JSONArray()
                        val strokes = parseStrokesArray(stArr)
                        if (strokes.isNotEmpty()) blocks.add(NoteBlock.DrawingBlock(id = id, strokes = strokes))
                    }
                    "IMAGE" -> {
                        val path = bo.optString("localPath", "")
                        if (path.isNotBlank()) {
                            blocks.add(
                                NoteBlock.ImageBlock(
                                    id = id,
                                    attachmentId = bo.optLong("attachmentId", 0L),
                                    localPath = path,
                                    caption = bo.optString("caption", ""),
                                    widthPercent = bo.optDouble("widthPercent", 1.0).toFloat().coerceIn(0.35f, 1.0f),
                                    rotationDegrees = ((bo.optInt("rotationDegrees", 0) % 360) + 360) % 360,
                                    cropToFill = bo.optBoolean("cropToFill", false)
                                )
                            )
                        }
                    }
                }
            }

            val imgArr = obj.optJSONArray("images") ?: JSONArray()
            val imgs = mutableListOf<NoteRichImageMeta>()
            for (i in 0 until imgArr.length()) {
                val o = imgArr.optJSONObject(i) ?: continue
                imgs.add(
                    NoteRichImageMeta(
                        attachmentId = o.optLong("attachmentId", 0L),
                        localPath = o.optString("localPath", ""),
                        widthPercent = o.optDouble("widthPercent", 1.0).toFloat().coerceIn(0.35f, 1.0f),
                        rotationDegrees = ((o.optInt("rotationDegrees", 0) % 360) + 360) % 360,
                        cropToFill = o.optBoolean("cropToFill", false),
                        orderIndex = o.optInt("orderIndex", i)
                    )
                )
            }
            val safeBlocks = when {
                blocks.isEmpty() && fallbackNote.noteType == "CHECKLIST" -> listOf(NoteBlock.ChecklistBlock())
                blocks.isEmpty() -> listOf(NoteBlock.TextBlock())
                fallbackNote.noteType == "CHECKLIST" -> blocks
                else -> blocks
            }
            return NoteDocument(
                version = CURRENT_VERSION,
                blocks = safeBlocks,
                fontKey = obj.optString("fontKey", "CAIRO"),
                fontSizeSp = obj.optDouble("fontSizeSp", 16.0).toFloat().coerceIn(12f, 30f),
                images = imgs.sortedBy { it.orderIndex }
            )
        }

        fun serializeStrokes(strokes: List<DrawingStroke>): String {
            if (strokes.isEmpty()) return ""
            return strokesToJsonArray(strokes).toString()
        }

        private fun strokesToJsonArray(strokes: List<DrawingStroke>): JSONArray {
            val arr = JSONArray()
            strokes.forEach { st ->
                val ptsArr = JSONArray()
                st.points.forEach { p ->
                    ptsArr.put(JSONObject().apply {
                        put("x", p.x.toDouble())
                        put("y", p.y.toDouble())
                    })
                }
                arr.put(JSONObject().apply {
                    put("c", st.colorHex)
                    put("w", st.strokeWidth.toDouble())
                    put("p", ptsArr)
                })
            }
            return arr
        }

        fun parseStrokes(raw: String?): List<DrawingStroke> {
            if (raw.isNullOrBlank()) return emptyList()
            return runCatching { parseStrokesArray(JSONArray(raw)) }.getOrDefault(emptyList())
        }

        private fun parseStrokesArray(arr: JSONArray): List<DrawingStroke> {
            val out = mutableListOf<DrawingStroke>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val pArr = o.optJSONArray("p") ?: continue
                val pts = mutableListOf<DrawingPoint>()
                for (j in 0 until pArr.length()) {
                    val po = pArr.optJSONObject(j) ?: continue
                    pts.add(DrawingPoint(po.optDouble("x", 0.0).toFloat(), po.optDouble("y", 0.0).toFloat()))
                }
                if (pts.isNotEmpty()) {
                    out.add(
                        DrawingStroke(
                            colorHex = o.optString("c", "FF3C1810"),
                            strokeWidth = o.optDouble("w", 5.0).toFloat().coerceIn(1f, 24f),
                            points = pts
                        )
                    )
                }
            }
            return out
        }
    }
}
