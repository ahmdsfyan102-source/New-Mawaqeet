package com.example.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.runtime.Immutable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.example.R

/**
 * Role-aware font assignment allowing distinct display, subheading, body, and label families
 * (used by Thmanyah Serif Display / Serif Text / Sans as well as unified families).
 */
@Immutable
data class RoleFontFamilies(
    val primaryHeading: FontFamily,
    val secondaryHeading: FontFamily,
    val body: FontFamily,
    val label: FontFamily
)

private val ThmanyahSansFamily = FontFamily(
    Font(R.font.thmanyah_sans_light, FontWeight.Light),
    Font(R.font.thmanyah_sans_regular, FontWeight.Normal),
    Font(R.font.thmanyah_sans_medium, FontWeight.Medium),
    Font(R.font.thmanyah_sans_bold, FontWeight.Bold),
    Font(R.font.thmanyah_sans_black, FontWeight.Black)
)

private val ThmanyahSerifDisplayFamily = FontFamily(
    Font(R.font.thmanyah_serif_display_light, FontWeight.Light),
    Font(R.font.thmanyah_serif_display_regular, FontWeight.Normal),
    Font(R.font.thmanyah_serif_display_medium, FontWeight.Medium),
    Font(R.font.thmanyah_serif_display_bold, FontWeight.Bold),
    Font(R.font.thmanyah_serif_display_black, FontWeight.Black)
)

private val ThmanyahSerifTextFamily = FontFamily(
    Font(R.font.thmanyah_serif_text_light, FontWeight.Light),
    Font(R.font.thmanyah_serif_text_regular, FontWeight.Normal),
    Font(R.font.thmanyah_serif_text_medium, FontWeight.Medium),
    Font(R.font.thmanyah_serif_text_bold, FontWeight.Bold),
    Font(R.font.thmanyah_serif_text_black, FontWeight.Black)
)

private val ThmanyahRoles = RoleFontFamilies(
    primaryHeading = ThmanyahSerifDisplayFamily,
    secondaryHeading = ThmanyahSerifTextFamily,
    body = ThmanyahSansFamily,
    label = ThmanyahSansFamily
)

private val CairoFamily = FontFamily(
    Font(R.font.cairo_extralight, FontWeight.ExtraLight),
    Font(R.font.cairo_light, FontWeight.Light),
    Font(R.font.cairo_regular, FontWeight.Normal),
    Font(R.font.cairo_medium, FontWeight.Medium),
    Font(R.font.cairo_semibold, FontWeight.SemiBold),
    Font(R.font.cairo_bold, FontWeight.Bold),
    Font(R.font.cairo_extrabold, FontWeight.ExtraBold),
    Font(R.font.cairo_black, FontWeight.Black)
)

private val TajawalFamily = FontFamily(
    Font(R.font.tajawal_extralight, FontWeight.ExtraLight),
    Font(R.font.tajawal_light, FontWeight.Light),
    Font(R.font.tajawal_regular, FontWeight.Normal),
    Font(R.font.tajawal_medium, FontWeight.Medium),
    Font(R.font.tajawal_bold, FontWeight.Bold),
    Font(R.font.tajawal_extrabold, FontWeight.ExtraBold),
    Font(R.font.tajawal_black, FontWeight.Black)
)

private val IbmPlexFamily = FontFamily(
    Font(R.font.ibm_plex_sans_arabic_thin, FontWeight.Thin),
    Font(R.font.ibm_plex_sans_arabic_extralight, FontWeight.ExtraLight),
    Font(R.font.ibm_plex_sans_arabic_light, FontWeight.Light),
    Font(R.font.ibm_plex_sans_arabic_regular, FontWeight.Normal),
    Font(R.font.ibm_plex_sans_arabic_medium, FontWeight.Medium),
    Font(R.font.ibm_plex_sans_arabic_semibold, FontWeight.SemiBold),
    Font(R.font.ibm_plex_sans_arabic_bold, FontWeight.Bold)
)

private val AlmaraiFamily = FontFamily(
    Font(R.font.almarai_light, FontWeight.Light),
    Font(R.font.almarai_regular, FontWeight.Normal),
    Font(R.font.almarai_bold, FontWeight.Bold),
    Font(R.font.almarai_extrabold, FontWeight.ExtraBold)
)

private val AmiriFamily = FontFamily(
    Font(R.font.amiri_regular, FontWeight.Normal, FontStyle.Normal),
    Font(R.font.amiri_italic, FontWeight.Normal, FontStyle.Italic),
    Font(R.font.amiri_bold, FontWeight.Bold, FontStyle.Normal),
    Font(R.font.amiri_bold_italic, FontWeight.Bold, FontStyle.Italic)
)

enum class AppFontOption(
    val key: String,
    val labelAr: String,
    val family: FontFamily,
    val roles: RoleFontFamilies,
    val isBundled: Boolean = true,
    val availabilityNoteAr: String? = null
) {
    THMANYAH(
        key = "THMANYAH",
        labelAr = "ثمانية (Thmanyah)",
        family = ThmanyahSansFamily,
        roles = ThmanyahRoles,
        isBundled = true,
        availabilityNoteAr = null
    ),
    CAIRO(
        key = "CAIRO",
        labelAr = "القاهرة (Cairo)",
        family = CairoFamily,
        roles = RoleFontFamilies(CairoFamily, CairoFamily, CairoFamily, CairoFamily)
    ),
    TAJAWAL(
        key = "TAJAWAL",
        labelAr = "تجوال (Tajawal)",
        family = TajawalFamily,
        roles = RoleFontFamilies(TajawalFamily, TajawalFamily, TajawalFamily, TajawalFamily)
    ),
    IBM_PLEX(
        key = "IBM_PLEX",
        labelAr = "آي بي إم بلكس (IBM Plex)",
        family = IbmPlexFamily,
        roles = RoleFontFamilies(IbmPlexFamily, IbmPlexFamily, IbmPlexFamily, IbmPlexFamily)
    ),
    ALMARAI(
        key = "ALMARAI",
        labelAr = "المراعي (Almarai)",
        family = AlmaraiFamily,
        roles = RoleFontFamilies(AlmaraiFamily, AlmaraiFamily, AlmaraiFamily, AlmaraiFamily)
    ),
    AMIRI(
        key = "AMIRI",
        labelAr = "أميري (Amiri)",
        family = AmiriFamily,
        roles = RoleFontFamilies(AmiriFamily, AmiriFamily, AmiriFamily, AmiriFamily)
    );

    companion object {
        fun fromKey(key: String): AppFontOption = entries.firstOrNull { it.key == key } ?: THMANYAH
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
        displaySmall = TextStyle(fontFamily = roles.primaryHeading, fontWeight = FontWeight.Medium, fontSize = s(26f), lineHeight = s(34f)),
        headlineLarge = TextStyle(fontFamily = roles.primaryHeading, fontWeight = FontWeight.Bold, fontSize = s(24f), lineHeight = s(32f)),
        headlineMedium = TextStyle(fontFamily = roles.primaryHeading, fontWeight = FontWeight.Bold, fontSize = s(20f), lineHeight = s(28f)),
        headlineSmall = TextStyle(fontFamily = roles.secondaryHeading, fontWeight = FontWeight.Medium, fontSize = s(18f), lineHeight = s(26f)),
        titleLarge = TextStyle(fontFamily = roles.secondaryHeading, fontWeight = FontWeight.Bold, fontSize = s(18f), lineHeight = s(25f)),
        titleMedium = TextStyle(fontFamily = roles.secondaryHeading, fontWeight = FontWeight.Medium, fontSize = s(16f), lineHeight = s(23f)),
        titleSmall = TextStyle(fontFamily = roles.secondaryHeading, fontWeight = FontWeight.Medium, fontSize = s(14f), lineHeight = s(20f)),
        bodyLarge = TextStyle(fontFamily = roles.body, fontWeight = FontWeight.Normal, fontSize = s(15.5f), lineHeight = s(24f)),
        bodyMedium = TextStyle(fontFamily = roles.body, fontWeight = FontWeight.Normal, fontSize = s(14f), lineHeight = s(22f)),
        bodySmall = TextStyle(fontFamily = roles.body, fontWeight = FontWeight.Normal, fontSize = s(12.5f), lineHeight = s(18f)),
        labelLarge = TextStyle(fontFamily = roles.label, fontWeight = FontWeight.Medium, fontSize = s(14f), lineHeight = s(20f)),
        labelMedium = TextStyle(fontFamily = roles.label, fontWeight = FontWeight.Medium, fontSize = s(12f), lineHeight = s(16f)),
        labelSmall = TextStyle(fontFamily = roles.label, fontWeight = FontWeight.Medium, fontSize = s(11f), lineHeight = s(15f))
    )
}
