package com.example.ui.screens.notes

import org.json.JSONArray
import org.json.JSONObject

/**
 * Serializable rich-text formatting & inline image layout metadata stored inside
 * NoteEntity.richSpansJson so existing Room schema & local backup/restore preserve it automatically.
 */
data class NoteRichImageMeta(
    val attachmentId: Long = 0L,
    val localPath: String = "",
    val widthPercent: Float = 1.0f, // 0.35f .. 1.0f
    val rotationDegrees: Int = 0,   // 0, 90, 180, 270
    val cropToFill: Boolean = false,
    val orderIndex: Int = 0
)

data class NoteRichMetadata(
    val isBold: Boolean = false,
    val isItalic: Boolean = false,
    val isUnderline: Boolean = false,
    val isStrike: Boolean = false,
    val fontSizeSp: Float = 16f,
    val fontKey: String = "CAIRO",
    val textColorHex: String = "",
    val highlightHex: String = "",
    val alignment: String = "START", // START | CENTER | END | JUSTIFY
    val heading: String = "BODY",    // BODY | H1 | H2 | H3
    val paragraphSpacingSp: Float = 6f,
    val images: List<NoteRichImageMeta> = emptyList()
) {
    fun toJson(): String {
        val obj = JSONObject()
        obj.put("isBold", isBold)
        obj.put("isItalic", isItalic)
        obj.put("isUnderline", isUnderline)
        obj.put("isStrike", isStrike)
        obj.put("fontSizeSp", fontSizeSp.toDouble())
        obj.put("fontKey", fontKey)
        obj.put("textColorHex", textColorHex)
        obj.put("highlightHex", highlightHex)
        obj.put("alignment", alignment)
        obj.put("heading", heading)
        obj.put("paragraphSpacingSp", paragraphSpacingSp.toDouble())
        val arr = JSONArray()
        images.sortedBy { it.orderIndex }.forEachIndexed { idx, img ->
            arr.put(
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
        obj.put("images", arr)
        return obj.toString()
    }

    companion object {
        fun fromJson(raw: String?): NoteRichMetadata {
            if (raw.isNullOrBlank()) return NoteRichMetadata()
            return runCatching {
                val obj = JSONObject(raw)
                val arr = obj.optJSONArray("images") ?: JSONArray()
                val imgs = mutableListOf<NoteRichImageMeta>()
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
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
                NoteRichMetadata(
                    isBold = obj.optBoolean("isBold", false),
                    isItalic = obj.optBoolean("isItalic", false),
                    isUnderline = obj.optBoolean("isUnderline", false),
                    isStrike = obj.optBoolean("isStrike", false),
                    fontSizeSp = obj.optDouble("fontSizeSp", 16.0).toFloat().coerceIn(12f, 30f),
                    fontKey = obj.optString("fontKey", "CAIRO"),
                    textColorHex = obj.optString("textColorHex", ""),
                    highlightHex = obj.optString("highlightHex", ""),
                    alignment = obj.optString("alignment", "START"),
                    heading = obj.optString("heading", "BODY"),
                    paragraphSpacingSp = obj.optDouble("paragraphSpacingSp", 6.0).toFloat().coerceIn(0f, 20f),
                    images = imgs.sortedBy { it.orderIndex }
                )
            }.getOrDefault(NoteRichMetadata())
        }
    }
}

/**
 * Inserts a list marker on the last/active line of a note body cleanly.
 */
object NoteListHelper {
    fun appendListItem(content: String, mode: String): String {
        val prefix = when (mode) {
            "BULLET" -> "• "
            "NUMBERED" -> {
                val count = content.lines().count { Regex("^\\d+\\.\\s").containsMatchIn(it.trimStart()) }
                "${count + 1}. "
            }
            "CHECKLIST" -> "☐ "
            else -> ""
        }
        return if (content.isEmpty() || content.endsWith("\n")) "$content$prefix" else "$content\n$prefix"
    }
}
