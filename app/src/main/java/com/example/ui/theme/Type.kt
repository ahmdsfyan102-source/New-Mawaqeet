package com.example.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.example.R

enum class AppFontOption(val key: String, val labelAr: String, val family: FontFamily) {
    CAIRO("CAIRO", "القاهرة (Cairo)", FontFamily(Font(R.font.cairo, FontWeight.Normal))),
    TAJAWAL("TAJAWAL", "تجوال (Tajawal)", FontFamily(Font(R.font.tajawal, FontWeight.Normal))),
    IBM_PLEX("IBM_PLEX", "آي بي إم بلكس (IBM Plex)", FontFamily(Font(R.font.ibm_plex_sans_arabic, FontWeight.Normal))),
    ALMARAI("ALMARAI", "المراعي (Almarai)", FontFamily(Font(R.font.almarai, FontWeight.Normal))),
    AMIRI("AMIRI", "أميري (Amiri)", FontFamily(Font(R.font.amiri, FontWeight.Normal)));

    companion object {
        fun fromKey(key: String): AppFontOption = entries.firstOrNull { it.key == key } ?: CAIRO
    }
}

enum class TextSizeMode(val key: String, val labelAr: String, val scaleFactor: Float) {
    SMALL("SMALL", "صغير", 0.90f),
    MEDIUM("MEDIUM", "متوسط", 1.00f),
    LARGE("LARGE", "كبير", 1.12f),
    VERY_LARGE("VERY_LARGE", "كبير جداً", 1.24f);

    companion object {
        fun fromKey(key: String): TextSizeMode = entries.firstOrNull { it.key == key } ?: MEDIUM
    }
}

fun buildMawaqeetTypography(fontFamily: FontFamily, sizeScale: Float): Typography {
    fun s(base: Float) = (base * sizeScale).sp
    return Typography(
        displayLarge = TextStyle(fontFamily = fontFamily, fontWeight = FontWeight.Bold, fontSize = s(36f), lineHeight = s(44f)),
        displayMedium = TextStyle(fontFamily = fontFamily, fontWeight = FontWeight.Bold, fontSize = s(30f), lineHeight = s(38f)),
        displaySmall = TextStyle(fontFamily = fontFamily, fontWeight = FontWeight.SemiBold, fontSize = s(26f), lineHeight = s(34f)),
        headlineLarge = TextStyle(fontFamily = fontFamily, fontWeight = FontWeight.Bold, fontSize = s(24f), lineHeight = s(32f)),
        headlineMedium = TextStyle(fontFamily = fontFamily, fontWeight = FontWeight.Bold, fontSize = s(20f), lineHeight = s(28f)),
        headlineSmall = TextStyle(fontFamily = fontFamily, fontWeight = FontWeight.SemiBold, fontSize = s(18f), lineHeight = s(26f)),
        titleLarge = TextStyle(fontFamily = fontFamily, fontWeight = FontWeight.Bold, fontSize = s(18f), lineHeight = s(25f)),
        titleMedium = TextStyle(fontFamily = fontFamily, fontWeight = FontWeight.SemiBold, fontSize = s(16f), lineHeight = s(23f)),
        titleSmall = TextStyle(fontFamily = fontFamily, fontWeight = FontWeight.SemiBold, fontSize = s(14f), lineHeight = s(20f)),
        bodyLarge = TextStyle(fontFamily = fontFamily, fontWeight = FontWeight.Normal, fontSize = s(15.5f), lineHeight = s(24f)),
        bodyMedium = TextStyle(fontFamily = fontFamily, fontWeight = FontWeight.Normal, fontSize = s(14f), lineHeight = s(22f)),
        bodySmall = TextStyle(fontFamily = fontFamily, fontWeight = FontWeight.Normal, fontSize = s(12.5f), lineHeight = s(18f)),
        labelLarge = TextStyle(fontFamily = fontFamily, fontWeight = FontWeight.SemiBold, fontSize = s(14f), lineHeight = s(20f)),
        labelMedium = TextStyle(fontFamily = fontFamily, fontWeight = FontWeight.Medium, fontSize = s(12f), lineHeight = s(16f)),
        labelSmall = TextStyle(fontFamily = fontFamily, fontWeight = FontWeight.Medium, fontSize = s(11f), lineHeight = s(15f))
    )
}
