package com.example.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

// Official MAWAQEET Primary Brand Colors (untouched core identity)
val WarmIvory = Color(0xFFEEE7DC)
val WarmIvoryCard = Color(0xFFF6F1E9)
val WarmIvoryElevated = Color(0xFFFAF6F0)
val WarmIvoryVariant = Color(0xFFE4DACB)
val WarmIvoryDeep = Color(0xFFD6CBB9)

val EspressoBrown = Color(0xFF3C1810)
val EspressoSoft = Color(0xFF542B20)
val EspressoMuted = Color(0xFF634136) // Darkened for >=5.5:1 on WarmIvory/WarmIvoryVariant
val EspressoSubtle = Color(0xFF73564B) // >=4.6:1 on WarmIvoryCard

val MutedGold = Color(0xFFC0903C)      // Decorative fills, borders, hero highlights
val MutedGoldTextDay = Color(0xFF785212) // Accessible text/icon gold on light ivory (>=5.6:1)
val MutedGoldLight = Color(0xFFD8AE62)
val MutedGoldContainer = Color(0xFFF2E4C8)

// Night Mode Palette (centralized, verified WCAG AA+ contrast & crisp surface separation)
val NightBackground = Color(0xFF120E0C)    // Deep warm espresso canvas so cards separate unmistakably
val NightSurface = Color(0xFF1B1512)       // Bottom bar, sheets, secondary containers
val NightCard = Color(0xFF261E1A)          // Standard cards clearly distinct from background
val NightCardElevated = Color(0xFF332822)  // Elevated cards, dialogs, pickers, inputs
val NightOutline = Color(0xFF9A8374)       // High-clarity borders/dividers/switches on dark surfaces
val NightTextPrimary = Color(0xFFFAF4EC)   // Crisp primary text (>13:1 on NightCardElevated)
val NightTextSecondary = Color(0xFFE5D7C9) // Clear secondary hierarchy (>9.5:1 on NightCardElevated)
val NightTextMuted = Color(0xFFCCBBAE)     // Legible supporting labels (>7.2:1 on NightCardElevated)
val NightGold = Color(0xFFECC26C)          // Luminous warm gold for active buttons, sliders & switches
val NightGoldText = Color(0xFFF7D58B)      // Accessible gold text/icons (>10:1 on NightCardElevated)
val NightGoldContainer = Color(0xFF5B421F) // Distinct selected container/pill in dark mode

// High-Contrast overrides
val HighContrastLightBg = Color(0xFFF7F2EA)
val HighContrastLightCard = Color(0xFFFFFFFF)
val HighContrastLightText = Color(0xFF1F0C08)
val HighContrastDarkBg = Color(0xFF120D0B)
val HighContrastDarkCard = Color(0xFF1E1714)
val HighContrastDarkText = Color(0xFFFFFAF2)

/**
 * WCAG 2.1 luminance & contrast ratio utilities used both at runtime
 * (e.g., choosing dark vs light text on Time Blocks & Tasbeeh swatches)
 * and in unit tests verifying contrast compliance.
 */
object ContrastUtils {
    private fun channelToLinear(c: Float): Double {
        val v = c.toDouble().coerceIn(0.0, 1.0)
        return if (v <= 0.03928) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
    }

    fun relativeLuminance(color: Color): Double {
        return 0.2126 * channelToLinear(color.red) +
            0.7152 * channelToLinear(color.green) +
            0.0722 * channelToLinear(color.blue)
    }

    fun contrastRatio(foreground: Color, background: Color): Double {
        val fg = if (foreground.alpha < 1f) blendOver(foreground, background) else foreground
        val l1 = relativeLuminance(fg)
        val l2 = relativeLuminance(background)
        val lighter = max(l1, l2)
        val darker = min(l1, l2)
        return (lighter + 0.05) / (darker + 0.05)
    }

    fun blendOver(foreground: Color, background: Color): Color {
        val a = foreground.alpha.coerceIn(0f, 1f)
        return Color(
            red = foreground.red * a + background.red * (1f - a),
            green = foreground.green * a + background.green * (1f - a),
            blue = foreground.blue * a + background.blue * (1f - a),
            alpha = 1f
        )
    }

    /** Chooses the highest-contrast foreground (dark espresso or warm ivory) for any fill color. */
    fun onColor(
        background: Color,
        darkText: Color = Color(0xFF1F110B),
        lightText: Color = Color(0xFFFAF6F0)
    ): Color {
        val cDark = contrastRatio(darkText, background)
        val cLight = contrastRatio(lightText, background)
        return if (cDark >= cLight) darkText else lightText
    }

    /** Ensures an accent color used as TEXT/ICON on [surface] meets at least [minRatio]. */
    fun ensureReadableText(accent: Color, surface: Color, isDark: Boolean, minRatio: Double = 4.5): Color {
        if (contrastRatio(accent, surface) >= minRatio) return accent
        val target = if (isDark) Color(0xFFFAF6F0) else Color(0xFF1F110B)
        var step = 0.1f
        while (step <= 1f) {
            val candidate = lerp(accent, target, step)
            if (contrastRatio(candidate, surface) >= minRatio) return candidate
            step += 0.08f
        }
        return target
    }
}

data class DualPaletteColor(
    val key: String,
    val labelAr: String,
    val dayColor: Color,
    val nightColor: Color
) {
    fun resolve(isDark: Boolean): Color = if (isDark) nightColor else dayColor
    fun onColor(isDark: Boolean): Color = ContrastUtils.onColor(resolve(isDark))
    fun readableText(isDark: Boolean, surface: Color): Color =
        ContrastUtils.ensureReadableText(resolve(isDark), surface, isDark, 4.5)
}

// Ten Approved Accent Color Groups (Day & Night)
val ApprovedAccentColors: List<DualPaletteColor> = listOf(
    DualPaletteColor("EMERALD", "أخضر زمردي", Color(0xFF286B50), Color(0xFF75C99A)),
    DualPaletteColor("ROYAL_BLUE", "أزرق ملكي", Color(0xFF285C91), Color(0xFF83BDF0)),
    DualPaletteColor("BURGUNDY", "عنابي", Color(0xFF873F50), Color(0xFFE59AAA)),
    DualPaletteColor("ROYAL_PURPLE", "بنفسجي ملكي", Color(0xFF65458B), Color(0xFFBDA0EA)),
    DualPaletteColor("TURQUOISE", "فيروزي", Color(0xFF176B70), Color(0xFF70C9C7)),
    DualPaletteColor("BURNT_ORANGE", "برتقالي محروق", Color(0xFFA34F24), Color(0xFFF0A16D)),
    DualPaletteColor("CORAL_RED", "أحمر مرجاني", Color(0xFFA83F37), Color(0xFFF08D83)),
    DualPaletteColor("PETROL_BLUE", "أزرق بترولي", Color(0xFF245C68), Color(0xFF82C5D0)),
    DualPaletteColor("OLIVE", "زيتوني", Color(0xFF66652B), Color(0xFFC6C77A)),
    DualPaletteColor("BERRY_PINK", "وردي توتي", Color(0xFF943F70), Color(0xFFE7A0C5))
)

fun accentColorByKey(key: String?): DualPaletteColor =
    ApprovedAccentColors.firstOrNull { it.key == key } ?: ApprovedAccentColors.first()

// Approved Tasbeeh Colors: Official Identity + 4 previous + 15 approved
val ApprovedTasbeehColors: List<DualPaletteColor> = listOf(
    DualPaletteColor("IDENTITY", "هوية مواقيت", EspressoBrown, NightGold),
    DualPaletteColor("CLAY", "طيني", Color(0xFF9F5D42), Color(0xFFD49373)),
    DualPaletteColor("GRASSY_GREEN", "أخضر عشبي", Color(0xFF566E4C), Color(0xFF9CB38D)),
    DualPaletteColor("SOFT_PURPLE", "بنفسجي هادئ", Color(0xFF6D5E7D), Color(0xFFA99AB9)),
    DualPaletteColor("SLATE_BLUE", "أزرق رمادي", Color(0xFF525C6E), Color(0xFF929DB2)),
    DualPaletteColor("DARK_OLIVE", "زيتوني داكن", Color(0xFF55633E), Color(0xFF899B6B)),
    DualPaletteColor("DEEP_NAVY", "كحلي عميق", Color(0xFF344D70), Color(0xFF7B98C0)),
    DualPaletteColor("BURGUNDY_T", "عنابي", Color(0xFF783F50), Color(0xFFC48396)),
    DualPaletteColor("DARK_MAUVE", "موف داكن", Color(0xFF665276), Color(0xFFA690BC)),
    DualPaletteColor("DEEP_TURQUOISE", "فيروزي عميق", Color(0xFF2D6865), Color(0xFF6FB0AB)),
    DualPaletteColor("CHOCOLATE", "شوكولاتة", Color(0xFF684638), Color(0xFFAE8672)),
    DualPaletteColor("WINE", "نبيذي", Color(0xFF713B3C), Color(0xFFBA7879)),
    DualPaletteColor("DARK_SLATE", "رمادي أردوازي", Color(0xFF475460), Color(0xFF8C9BA9)),
    DualPaletteColor("PINE_GREEN", "أخضر صنوبري", Color(0xFF365D4B), Color(0xFF74A085)),
    DualPaletteColor("PETROL_BLUE_T", "أزرق بترولي", Color(0xFF2D5B6B), Color(0xFF6FA0B2)),
    DualPaletteColor("PLUM", "برقوقي", Color(0xFF65445F), Color(0xFFAA82A2)),
    DualPaletteColor("DARK_COPPER", "نحاسي داكن", Color(0xFF7D4B33), Color(0xFFC68E6E)),
    DualPaletteColor("MUTED_ROYAL", "أزرق ملكي هادئ", Color(0xFF42588C), Color(0xFF879ED1)),
    DualPaletteColor("EMERALD_T", "زمردي", Color(0xFF2D6150), Color(0xFF75AA93)),
    DualPaletteColor("GRAY_VIOLET", "بنفسجي رمادي", Color(0xFF5D566C), Color(0xFFA298B0))
)

fun tasbeehColorByKey(key: String?): DualPaletteColor =
    ApprovedTasbeehColors.firstOrNull { it.key == key } ?: ApprovedTasbeehColors.first()

val StatusErrorDay = Color(0xFF932F28)     // >=6.2:1 on WarmIvory
val StatusErrorNight = Color(0xFFF49B91)   // >=7.2:1 on NightCard
val StatusSuccessDay = Color(0xFF1F5B43)   // >=6.5:1 on WarmIvory
val StatusSuccessNight = Color(0xFF84D4A7) // >=8.4:1 on NightCard
val StatusWarningDay = Color(0xFF8A401A)   // >=5.9:1 on WarmIvory
val StatusWarningNight = Color(0xFFF5AE7C) // >=7.9:1 on NightCard
val StatusInfoDay = Color(0xFF225382)
val StatusInfoNight = Color(0xFF89C1F4)
