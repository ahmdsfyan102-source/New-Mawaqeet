package com.example.ui.theme

import android.provider.Settings
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

enum class ThemeMode(val key: String, val labelAr: String) {
    LIGHT("LIGHT", "نهاري"),
    DARK("DARK", "ليلي"),
    SYSTEM("SYSTEM", "تلقائي (النظام)");

    companion object {
        fun fromKey(key: String?, fallbackDark: Boolean = false): ThemeMode =
            entries.firstOrNull { it.key == key } ?: if (fallbackDark) DARK else LIGHT
    }
}

enum class CardStyleMode(val key: String, val labelAr: String) {
    SOFT_SHADOWS("SOFT_SHADOWS", "ظلال ناعمة"),
    GLASSMORPHISM("GLASSMORPHISM", "زجاجي شفاف");

    companion object {
        fun fromKey(key: String): CardStyleMode = entries.firstOrNull { it.key == key } ?: SOFT_SHADOWS
    }
}

enum class SpacingMode(
    val key: String,
    val labelAr: String,
    val screenPadding: Dp,
    val cardPadding: Dp,
    val itemGap: Dp,
    val sectionGap: Dp
) {
    COMPACT("COMPACT", "مضغوط", 12.dp, 12.dp, 8.dp, 14.dp),
    BALANCED("BALANCED", "متوازن", 16.dp, 16.dp, 12.dp, 20.dp),
    SPACIOUS("SPACIOUS", "واسع", 20.dp, 20.dp, 16.dp, 26.dp);

    companion object {
        fun fromKey(key: String): SpacingMode = entries.firstOrNull { it.key == key } ?: BALANCED
    }
}

@Immutable
data class CornerTokens(
    val baseDp: Float = 18f,
    val small: Dp = 10.dp,
    val medium: Dp = 14.dp,
    val card: Dp = 18.dp,
    val hero: Dp = 24.dp,
    val pill: Dp = 32.dp
) {
    companion object {
        const val DEFAULT_BASE_DP = 18f
        const val MIN_BASE_DP = 0f
        const val MAX_BASE_DP = 32f

        /** Derives coherent component corner radii from a single user-selected base radius. */
        fun fromBase(baseDp: Float): CornerTokens {
            val b = baseDp.coerceIn(MIN_BASE_DP, MAX_BASE_DP)
            return CornerTokens(
                baseDp = b,
                small = (b * 0.56f).dp,
                medium = (b * 0.78f).dp,
                card = b.dp,
                hero = (b * 1.33f).coerceAtMost(38f).dp,
                pill = if (b <= 4f) (b * 1.5f).dp else (b * 1.75f).coerceAtLeast(18f).coerceAtMost(40f).dp
            )
        }
    }
}

data class BgColorPreset(val key: String, val labelAr: String, val hex: String, val color: Color)

object AppBackgroundPresets {
    val lightPresets: List<BgColorPreset> = listOf(
        BgColorPreset("IVORY", "عاجي دافئ", "FFEEE7DC", Color(0xFFEEE7DC)),
        BgColorPreset("SAND", "رملي ناعم", "FFE8DED3", Color(0xFFE8DED3)),
        BgColorPreset("CREAM", "كريمي فاتح", "FFF6F1E9", Color(0xFFF6F1E9)),
        BgColorPreset("PARCHMENT", "بردي عتيق", "FFE5DACB", Color(0xFFE5DACB)),
        BgColorPreset("SAGE", "رمادي عشبي", "FFE4E8E2", Color(0xFFE4E8E2)),
        BgColorPreset("STONE", "حجري هادئ", "FFE6E2DD", Color(0xFFE6E2DD))
    )

    val darkPresets: List<BgColorPreset> = listOf(
        BgColorPreset("ESPRESSO", "إسبريسو دافئ", "FF1D1613", Color(0xFF1D1613)),
        BgColorPreset("OBSIDIAN", "فحمي عميق", "FF141110", Color(0xFF141110)),
        BgColorPreset("COCOA", "كاكاو داكن", "FF251B16", Color(0xFF251B16)),
        BgColorPreset("SLATE_DARK", "رمادي ليلي", "FF181C20", Color(0xFF181C20)),
        BgColorPreset("PINE_DARK", "أخضر ليلي", "FF151E1A", Color(0xFF151E1A)),
        BgColorPreset("PLUM_DARK", "عنابي ليلي", "FF1F161B", Color(0xFF1F161B))
    )

    fun parseHexOrNull(hex: String?): Color? {
        if (hex.isNullOrBlank()) return null
        val cleaned = hex.trim().removePrefix("#")
        val argb = when (cleaned.length) {
            6 -> ("FF$cleaned").toLongOrNull(16)
            8 -> cleaned.toLongOrNull(16)
            else -> null
        } ?: return null
        return Color(argb)
    }

    fun toHex(color: Color): String {
        val a = (color.alpha * 255).toInt().coerceIn(0, 255)
        val r = (color.red * 255).toInt().coerceIn(0, 255)
        val g = (color.green * 255).toInt().coerceIn(0, 255)
        val b = (color.blue * 255).toInt().coerceIn(0, 255)
        return "%02X%02X%02X%02X".format(a, r, g, b)
    }
}

@Immutable
data class MawaqeetTokens(
    val isDark: Boolean = false,
    val highContrast: Boolean = false,
    val cardStyle: CardStyleMode = CardStyleMode.SOFT_SHADOWS,
    val spacing: SpacingMode = SpacingMode.BALANCED,
    val textSize: TextSizeMode = TextSizeMode.MEDIUM,
    val textScaleDelta: Float = 0f,
    val corners: CornerTokens = CornerTokens(),
    val appBgMode: String = "DEFAULT",
    val appBgColorHex: String = "",
    val hapticsEnabled: Boolean = true,
    val soundsEnabled: Boolean = true,
    val use24Hour: Boolean = false,
    val hijriOffset: Int = 0,
    val primaryCalendarSystem: String = "HIJRI",
    val dateFormatPattern: String = "d MMMM yyyy",
    val timeZoneId: String = "Asia/Riyadh",
    val activeFont: AppFontOption = AppFontOption.THMANYAH,
    val reducedMotion: Boolean = false
) {
    /** Decorative gold accent (borders, progress bars, fills, hero highlights). */
    val gold: Color get() = if (isDark) NightGold else MutedGold

    /** Accessible gold for TEXT and small standalone icons on app surfaces (>=5.5:1 AA). */
    val goldText: Color get() = when {
        isDark && highContrast -> Color(0xFFFFD885)
        isDark -> NightGoldText
        highContrast -> Color(0xFF5D3D08)
        else -> MutedGoldTextDay
    }

    val goldContainer: Color get() = if (isDark) NightGoldContainer else MutedGoldContainer
    val onGoldContainer: Color get() = ContrastUtils.onColor(
        goldContainer,
        darkText = EspressoBrown,
        lightText = NightTextPrimary
    )

    val primaryText: Color get() = when {
        isDark && highContrast -> HighContrastDarkText
        isDark -> NightTextPrimary
        highContrast -> HighContrastLightText
        else -> EspressoBrown
    }
    val secondaryText: Color get() = when {
        isDark && highContrast -> Color(0xFFEAE0D6)
        isDark -> NightTextSecondary
        highContrast -> Color(0xFF3E2219)
        else -> EspressoMuted
    }
    val supportingText: Color get() = if (isDark) NightTextMuted else EspressoSubtle
    val disabledText: Color get() = if (isDark) Color(0xFFA09083) else Color(0xFF7D695E)

    val errorColor: Color get() = if (isDark) StatusErrorNight else StatusErrorDay
    val successColor: Color get() = if (isDark) StatusSuccessNight else StatusSuccessDay
    val warningColor: Color get() = if (isDark) StatusWarningNight else StatusWarningDay
    val infoColor: Color get() = if (isDark) StatusInfoNight else StatusInfoDay

    val selectedContainer: Color get() = if (isDark) Color(0xFF47351D) else Color(0xFFECDEC0)
    val onSelectedContainer: Color get() = ContrastUtils.onColor(
        selectedContainer,
        darkText = EspressoBrown,
        lightText = NightTextPrimary
    )

    val cardSurfaceColor: Color
        get() = when {
            highContrast && isDark -> HighContrastDarkCard
            highContrast && !isDark -> HighContrastLightCard
            cardStyle == CardStyleMode.GLASSMORPHISM && isDark -> NightCard.copy(alpha = 0.86f)
            cardStyle == CardStyleMode.GLASSMORPHISM && !isDark -> WarmIvoryElevated.copy(alpha = 0.86f)
            isDark -> NightCardElevated
            else -> WarmIvoryCard
        }

    val cardBorderColor: Color
        get() = when {
            highContrast && isDark -> NightGold.copy(alpha = 0.55f)
            highContrast && !isDark -> EspressoBrown.copy(alpha = 0.42f)
            cardStyle == CardStyleMode.GLASSMORPHISM && isDark -> Color.White.copy(alpha = 0.22f)
            cardStyle == CardStyleMode.GLASSMORPHISM && !isDark -> EspressoBrown.copy(alpha = 0.14f)
            isDark -> NightOutline.copy(alpha = 0.82f)
            else -> EspressoBrown.copy(alpha = 0.16f)
        }

    fun accentTextOnCard(accentKey: String): Color {
        val bg = if (isDark) NightCardElevated else WarmIvoryCard
        return accentColorByKey(accentKey).readableText(isDark, bg)
    }

    fun customBackgroundColorOrNull(): Color? {
        if (highContrast || appBgMode == "DEFAULT") return null
        return AppBackgroundPresets.parseHexOrNull(appBgColorHex)
    }

    fun screenGradient(variant: Int = 0): Brush {
        if (highContrast) {
            val c = if (isDark) HighContrastDarkBg else HighContrastLightBg
            return Brush.verticalGradient(listOf(c, c))
        }
        val solid = customBackgroundColorOrNull()
        if (solid != null) {
            return Brush.verticalGradient(listOf(solid, solid))
        }
        return if (isDark) {
            when (variant % 3) {
                0 -> Brush.verticalGradient(listOf(Color(0xFF231B17), NightBackground, Color(0xFF17120F)))
                1 -> Brush.linearGradient(listOf(Color(0xFF251C18), NightBackground, Color(0xFF1A1411)))
                else -> Brush.verticalGradient(listOf(NightBackground, Color(0xFF221A16), Color(0xFF181310)))
            }
        } else {
            when (variant % 3) {
                0 -> Brush.verticalGradient(listOf(Color(0xFFF3EDE4), WarmIvory, Color(0xFFE7DEC9)))
                1 -> Brush.linearGradient(listOf(Color(0xFFF1E9DE), WarmIvory, Color(0xFFEAE1D4)))
                else -> Brush.verticalGradient(listOf(WarmIvory, Color(0xFFF2ECE3), Color(0xFFE8DFD2)))
            }
        }
    }

    fun heroGradient(): Brush {
        return if (isDark) {
            Brush.linearGradient(listOf(Color(0xFF3E2920), Color(0xFF2E1E17), Color(0xFF38271B)))
        } else {
            Brush.linearGradient(listOf(Color(0xFF472016), EspressoBrown, Color(0xFF53281B)))
        }
    }
}

val LocalMawaqeetTokens = staticCompositionLocalOf { MawaqeetTokens() }

private fun buildLightScheme(highContrast: Boolean) = lightColorScheme(
    primary = EspressoBrown,
    onPrimary = WarmIvoryElevated,
    primaryContainer = WarmIvoryVariant,
    onPrimaryContainer = EspressoBrown,
    secondary = MutedGoldTextDay,
    onSecondary = WarmIvoryElevated,
    secondaryContainer = MutedGoldContainer,
    onSecondaryContainer = EspressoBrown,
    tertiary = EspressoSoft,
    onTertiary = WarmIvoryElevated,
    background = if (highContrast) HighContrastLightBg else WarmIvory,
    onBackground = if (highContrast) HighContrastLightText else EspressoBrown,
    surface = if (highContrast) HighContrastLightCard else WarmIvoryCard,
    onSurface = if (highContrast) HighContrastLightText else EspressoBrown,
    surfaceVariant = WarmIvoryVariant,
    onSurfaceVariant = if (highContrast) Color(0xFF3E2219) else EspressoMuted,
    outline = if (highContrast) EspressoBrown.copy(alpha = 0.55f) else EspressoSubtle.copy(alpha = 0.55f),
    outlineVariant = EspressoBrown.copy(alpha = 0.16f),
    surfaceContainerLowest = WarmIvoryElevated,
    surfaceContainerLow = WarmIvoryCard,
    surfaceContainer = WarmIvory,
    surfaceContainerHigh = WarmIvoryVariant,
    surfaceContainerHighest = WarmIvoryDeep,
    error = StatusErrorDay,
    onError = Color.White,
    errorContainer = Color(0xFFFBE7E5),
    onErrorContainer = Color(0xFF5B1612)
)

private fun buildDarkScheme(highContrast: Boolean) = darkColorScheme(
    primary = if (highContrast) Color(0xFFFFD885) else NightGold,
    onPrimary = Color(0xFF1F1306),
    primaryContainer = NightGoldContainer,
    onPrimaryContainer = if (highContrast) HighContrastDarkText else NightTextPrimary,
    secondary = NightGoldText,
    onSecondary = Color(0xFF1F1306),
    secondaryContainer = NightCardElevated,
    onSecondaryContainer = NightTextPrimary,
    tertiary = Color(0xFFE5BD9D),
    onTertiary = NightBackground,
    background = if (highContrast) HighContrastDarkBg else NightBackground,
    onBackground = if (highContrast) HighContrastDarkText else NightTextPrimary,
    surface = if (highContrast) HighContrastDarkCard else NightSurface,
    onSurface = if (highContrast) HighContrastDarkText else NightTextPrimary,
    surfaceVariant = NightCardElevated,
    onSurfaceVariant = if (highContrast) Color(0xFFEAE0D6) else NightTextSecondary,
    outline = if (highContrast) NightGold.copy(alpha = 0.6f) else NightOutline,
    outlineVariant = NightOutline.copy(alpha = 0.6f),
    surfaceContainerLowest = Color(0xFF17110E),
    surfaceContainerLow = NightSurface,
    surfaceContainer = NightCard,
    surfaceContainerHigh = NightCardElevated,
    surfaceContainerHighest = Color(0xFF473A32),
    error = StatusErrorNight,
    onError = Color(0xFF2E100E),
    errorContainer = Color(0xFF51201C),
    onErrorContainer = Color(0xFFFFDAD5)
)

@Composable
fun MawaqeetTheme(
    isDark: Boolean = false,
    themeMode: ThemeMode? = null,
    highContrast: Boolean = false,
    cardStyle: CardStyleMode = CardStyleMode.SOFT_SHADOWS,
    cornerRadiusDp: Float = CornerTokens.DEFAULT_BASE_DP,
    appBgMode: String = "DEFAULT",
    appBgColorHex: String = "",
    spacing: SpacingMode = SpacingMode.BALANCED,
    textSize: TextSizeMode = TextSizeMode.MEDIUM,
    textScaleDelta: Float = 0f,
    activeFont: AppFontOption = AppFontOption.THMANYAH,
    hapticsEnabled: Boolean = true,
    soundsEnabled: Boolean = true,
    use24Hour: Boolean = false,
    hijriOffset: Int = 0,
    primaryCalendarSystem: String = "HIJRI",
    dateFormatPattern: String = "d MMMM yyyy",
    timeZoneId: String = "Asia/Riyadh",
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val effectiveDark = when (themeMode) {
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
        ThemeMode.SYSTEM -> systemDark
        null -> isDark
    }
    val context = LocalContext.current
    val reducedMotion = remember(context) {
        runCatching {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        }.getOrDefault(false)
    }

    val derivedCorners = remember(cornerRadiusDp) { CornerTokens.fromBase(cornerRadiusDp) }

    val customBg = remember(highContrast, appBgMode, appBgColorHex) {
        if (highContrast || appBgMode == "DEFAULT") null else AppBackgroundPresets.parseHexOrNull(appBgColorHex)
    }
    val effectiveContentDark = remember(effectiveDark, customBg) {
        if (customBg != null) ContrastUtils.relativeLuminance(customBg) < 0.40 else effectiveDark
    }

    val tokens = remember(
        effectiveContentDark, highContrast, cardStyle, derivedCorners, appBgMode, appBgColorHex,
        spacing, textSize, textScaleDelta, activeFont, hapticsEnabled, soundsEnabled,
        use24Hour, hijriOffset, primaryCalendarSystem, dateFormatPattern, timeZoneId, reducedMotion
    ) {
        MawaqeetTokens(
            isDark = effectiveContentDark,
            highContrast = highContrast,
            cardStyle = cardStyle,
            spacing = spacing,
            textSize = textSize,
            textScaleDelta = textScaleDelta,
            corners = derivedCorners,
            appBgMode = appBgMode,
            appBgColorHex = appBgColorHex,
            hapticsEnabled = hapticsEnabled,
            soundsEnabled = soundsEnabled,
            use24Hour = use24Hour,
            hijriOffset = hijriOffset,
            primaryCalendarSystem = primaryCalendarSystem,
            dateFormatPattern = dateFormatPattern,
            timeZoneId = timeZoneId,
            activeFont = activeFont,
            reducedMotion = reducedMotion
        )
    }

    val effectiveScale = (textSize.scaleFactor + textScaleDelta).coerceIn(0.80f, 1.45f)
    val typography = remember(activeFont, effectiveScale) {
        buildMawaqeetTypography(activeFont.roles, effectiveScale)
    }

    val shapes = remember(tokens.corners) {
        Shapes(
            extraSmall = RoundedCornerShape(tokens.corners.small),
            small = RoundedCornerShape(tokens.corners.small),
            medium = RoundedCornerShape(tokens.corners.medium),
            large = RoundedCornerShape(tokens.corners.card),
            extraLarge = RoundedCornerShape(tokens.corners.hero)
        )
    }

    val scheme = remember(effectiveContentDark, highContrast, customBg) {
        val base = if (effectiveContentDark) buildDarkScheme(highContrast) else buildLightScheme(highContrast)
        if (customBg != null) {
            base.copy(
                background = customBg,
                onBackground = ContrastUtils.onColor(customBg)
            )
        } else {
            base
        }
    }

    CompositionLocalProvider(
        LocalLayoutDirection provides LayoutDirection.Rtl,
        LocalMawaqeetTokens provides tokens
    ) {
        MaterialTheme(
            colorScheme = scheme,
            typography = typography,
            shapes = shapes
        ) {
            CompositionLocalProvider(LocalContentColor provides scheme.onBackground) {
                content()
            }
        }
    }
}
