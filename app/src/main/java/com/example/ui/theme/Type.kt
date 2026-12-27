package com.example.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.runtime.Immutable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.example.R

/**
 * Role-aware font assignment so future multi-weight families (e.g. Thmanyah Display/Sans/Serif)
 * can drop straight into each typographic role without rewriting screens.
 */
@Immutable
data class RoleFontFamilies(
    val primaryHeading: FontFamily,
    val secondaryHeading: FontFamily,
    val body: FontFamily,
    val label: FontFamily
)

private val CairoFamily = FontFamily(Font(R.font.cairo, FontWeight.Normal))
private val TajawalFamily = FontFamily(Font(R.font.tajawal, FontWeight.Normal))
private val IbmPlexFamily = FontFamily(Font(R.font.ibm_plex_sans_arabic, FontWeight.Normal))
private val AlmaraiFamily = FontFamily(Font(R.font.almarai, FontWeight.Normal))
private val AmiriFamily = FontFamily(Font(R.font.amiri, FontWeight.Normal))

enum class AppFontOption(
    val key: String,
    val labelAr: String,
    val family: FontFamily,
    val isBundled: Boolean = true,
    val availabilityNoteAr: String? = null
) {
    /**
     * NOTE: No Thmanyah font files were attached to the workspace/prompt.
     * We do NOT substitute or fabricate filenames; we keep the role-aware slot ready
     * and transparently render with the bundled Cairo fallback until official files are added.
     */
    THMANYAH(
        key = "THMANYAH",
        labelAr = "ثمانية (Thmanyah)",
        family = CairoFamily,
        isBundled = false,
        availabilityNoteAr = "ملفات خط ثمانية غير مرفقة في المشروع؛ يُعرض بخط القاهرة مؤقتاً حتى إضافة ملفات الخط الرسمية."
    ),
    CAIRO("CAIRO", "القاهرة (Cairo)", CairoFamily),
    TAJAWAL("TAJAWAL", "تجوال (Tajawal)", TajawalFamily),
    IBM_PLEX("IBM_PLEX", "آي بي إم بلكس (IBM Plex)", IbmPlexFamily),
    ALMARAI("ALMARAI", "المراعي (Almarai)", AlmaraiFamily),
    AMIRI("AMIRI", "أميري (Amiri)", AmiriFamily);

    val roles: RoleFontFamilies
        get() = RoleFontFamilies(
            primaryHeading = family,
            secondaryHeading = family,
            body = family,
            label = family
        )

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

fun buildMawaqeetTypography(fontFamily: FontFamily, sizeScale: Float): Typography =
    buildMawaqeetTypography(
        roles = RoleFontFamilies(
            primaryHeading = fontFamily,
            secondaryHeading = fontFamily,
            body = fontFamily,
            label = fontFamily
        ),
        sizeScale = sizeScale
    )

fun buildMawaqeetTypography(roles: RoleFontFamilies, sizeScale: Float): Typography {
    fun s(base: Float) = (base * sizeScale).sp
    return Typography(
        displayLarge = TextStyle(fontFamily = roles.primaryHeading, fontWeight = FontWeight.Bold, fontSize = s(36f), lineHeight = s(44f)),
        displayMedium = TextStyle(fontFamily = roles.primaryHeading, fontWeight = FontWeight.Bold, fontSize = s(30f), lineHeight = s(38f)),
        displaySmall = TextStyle(fontFamily = roles.primaryHeading, fontWeight = FontWeight.SemiBold, fontSize = s(26f), lineHeight = s(34f)),
        headlineLarge = TextStyle(fontFamily = roles.primaryHeading, fontWeight = FontWeight.Bold, fontSize = s(24f), lineHeight = s(32f)),
        headlineMedium = TextStyle(fontFamily = roles.primaryHeading, fontWeight = FontWeight.Bold, fontSize = s(20f), lineHeight = s(28f)),
        headlineSmall = TextStyle(fontFamily = roles.secondaryHeading, fontWeight = FontWeight.SemiBold, fontSize = s(18f), lineHeight = s(26f)),
        titleLarge = TextStyle(fontFamily = roles.secondaryHeading, fontWeight = FontWeight.Bold, fontSize = s(18f), lineHeight = s(25f)),
        titleMedium = TextStyle(fontFamily = roles.secondaryHeading, fontWeight = FontWeight.SemiBold, fontSize = s(16f), lineHeight = s(23f)),
        titleSmall = TextStyle(fontFamily = roles.secondaryHeading, fontWeight = FontWeight.SemiBold, fontSize = s(14f), lineHeight = s(20f)),
        bodyLarge = TextStyle(fontFamily = roles.body, fontWeight = FontWeight.Normal, fontSize = s(15.5f), lineHeight = s(24f)),
        bodyMedium = TextStyle(fontFamily = roles.body, fontWeight = FontWeight.Normal, fontSize = s(14f), lineHeight = s(22f)),
        bodySmall = TextStyle(fontFamily = roles.body, fontWeight = FontWeight.Normal, fontSize = s(12.5f), lineHeight = s(18f)),
        labelLarge = TextStyle(fontFamily = roles.label, fontWeight = FontWeight.SemiBold, fontSize = s(14f), lineHeight = s(20f)),
        labelMedium = TextStyle(fontFamily = roles.label, fontWeight = FontWeight.Medium, fontSize = s(12f), lineHeight = s(16f)),
        labelSmall = TextStyle(fontFamily = roles.label, fontWeight = FontWeight.Medium, fontSize = s(11f), lineHeight = s(15f))
    )
}
