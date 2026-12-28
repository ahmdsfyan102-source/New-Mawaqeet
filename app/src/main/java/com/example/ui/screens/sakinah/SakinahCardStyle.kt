package com.example.ui.screens.sakinah

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ui.theme.CardStyleMode
import com.example.ui.theme.ContrastUtils
import com.example.ui.theme.EspressoBrown
import com.example.ui.theme.LocalMawaqeetTokens
import com.example.ui.theme.MawaqeetTokens
import com.example.ui.theme.NightGold
import kotlin.math.abs

/**
 * Resolves a visually unmistakable card surface + border color pair specifically for Sakinah,
 * guaranteeing clear figure-ground separation against the page background in EVERY theme
 * (light, dark, high contrast, glassmorphism, and custom user backgrounds).
 */
data class SakinahCardVisuals(
    val fillColor: Color,
    val borderColor: Color,
    val shadowElevation: Dp,
    val borderWidth: Dp
)

fun resolveSakinahCardVisuals(
    tokens: MawaqeetTokens,
    screenBgColor: Color,
    tintColor: Color? = null,
    explicitBorderColor: Color? = null
): SakinahCardVisuals {
    if (tintColor != null) {
        val border = explicitBorderColor ?: if (tokens.isDark) {
            NightGold.copy(alpha = 0.48f)
        } else {
            EspressoBrown.copy(alpha = 0.24f)
        }
        val glassTint = tokens.cardStyle == CardStyleMode.GLASSMORPHISM && !tokens.highContrast
        val resolvedTint = if (glassTint) tintColor.copy(alpha = minOf(tintColor.alpha, 0.90f)) else tintColor
        return SakinahCardVisuals(
            fillColor = resolvedTint,
            borderColor = border,
            shadowElevation = if (tokens.cardStyle == CardStyleMode.GLASSMORPHISM) 0.dp else 4.dp,
            borderWidth = if (tokens.highContrast) 1.5.dp else 1.dp
        )
    }

    val bgLum = ContrastUtils.relativeLuminance(screenBgColor)
    val baseFill = when {
        tokens.highContrast && tokens.isDark -> Color(0xFF281F1A)
        tokens.highContrast && !tokens.isDark -> Color(0xFFFFFFFF)
        tokens.isDark -> Color(0xFF43342B)       // Clearly elevated above #1D1613 / #221A16
        else -> Color(0xFFFFFDF9)                // Crisp warm alabaster above #EEE7DC / #F2ECE3
    }

    // Guarantee separation even when user selects a custom background near baseFill (e.g., CREAM)
    val fillLum = ContrastUtils.relativeLuminance(baseFill)
    val adjustedFill = if (abs(fillLum - bgLum) < 0.085) {
        if (tokens.isDark) Color(0xFF47372E) else Color(0xFFE9DFCF)
    } else {
        baseFill
    }

    val finalFill = if (tokens.cardStyle == CardStyleMode.GLASSMORPHISM && !tokens.highContrast) {
        adjustedFill.copy(alpha = 0.90f)
    } else {
        adjustedFill
    }

    val border = explicitBorderColor ?: when {
        tokens.highContrast && tokens.isDark -> NightGold.copy(alpha = 0.68f)
        tokens.highContrast && !tokens.isDark -> EspressoBrown.copy(alpha = 0.55f)
        tokens.isDark -> Color(0xFF8C7362).copy(alpha = 0.62f)
        else -> EspressoBrown.copy(alpha = 0.22f)
    }

    val elevation = when {
        tokens.cardStyle == CardStyleMode.GLASSMORPHISM -> 0.dp
        tokens.isDark -> 5.dp
        else -> 6.dp
    }

    return SakinahCardVisuals(
        fillColor = finalFill,
        borderColor = border,
        shadowElevation = elevation,
        borderWidth = if (tokens.highContrast) 1.5.dp else 1.dp
    )
}

/**
 * Distinctly separated card component used for EVERY card across SakinahScreen and
 * SakinahSettingsPage so cards are immediately legible from the background without
 * relying on text or icons alone.
 */
@Composable
internal fun SakinahCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    cornerRadius: Dp? = null,
    tintColor: Color? = null,
    borderColor: Color? = null,
    contentPadding: Dp? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val tokens = LocalMawaqeetTokens.current
    val screenBg = MaterialTheme.colorScheme.background
    val visuals = resolveSakinahCardVisuals(tokens, screenBg, tintColor, borderColor)
    val radius = cornerRadius ?: tokens.corners.card
    val shape = RoundedCornerShape(radius)
    val pad = contentPadding ?: tokens.spacing.cardPadding

    val shadowMod = if (visuals.shadowElevation > 0.dp) {
        Modifier.shadow(
            elevation = visuals.shadowElevation,
            shape = shape,
            ambientColor = if (tokens.isDark) Color.Black.copy(alpha = 0.55f) else EspressoBrown.copy(alpha = 0.16f),
            spotColor = if (tokens.isDark) Color.Black.copy(alpha = 0.50f) else EspressoBrown.copy(alpha = 0.14f)
        )
    } else Modifier

    val effectiveBg = if (visuals.fillColor.alpha < 1f) {
        ContrastUtils.blendOver(visuals.fillColor, screenBg)
    } else visuals.fillColor
    val contentColor = ContrastUtils.onColor(
        effectiveBg,
        darkText = Color(0xFF2B130C),
        lightText = Color(0xFFF7F0E6)
    )

    CompositionLocalProvider(LocalContentColor provides contentColor) {
        Column(
            modifier = modifier
                .then(shadowMod)
                .clip(shape)
                .background(visuals.fillColor)
                .border(BorderStroke(visuals.borderWidth, visuals.borderColor), shape)
                .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
                .padding(pad),
            content = content
        )
    }
}
