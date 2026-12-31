package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.theme.*

/** Official unmodified MAWAQEET logo — strictly preserves geometry, proportions, and colors. */
@Composable
fun MawaqeetLogoImage(
    modifier: Modifier = Modifier,
    size: Dp = 72.dp
) {
    Image(
        painter = painterResource(id = R.drawable.mawaqeet_logo),
        contentDescription = "شعار مواقيت الرسمي",
        contentScale = ContentScale.Fit,
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(16.dp))
    )
}

@Composable
fun MawaqeetScreenBackground(
    variant: Int = 0,
    content: @Composable BoxScope.() -> Unit
) {
    val tokens = LocalMawaqeetTokens.current
    val contentColor = MaterialTheme.colorScheme.onBackground
    CompositionLocalProvider(LocalContentColor provides contentColor) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(tokens.screenGradient(variant)),
            content = content
        )
    }
}

@Composable
fun MawaqeetCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    cornerRadius: Dp? = null,
    tintColor: Color? = null,
    borderColor: Color? = null,
    contentPadding: Dp? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val tokens = LocalMawaqeetTokens.current
    val radius = cornerRadius ?: tokens.corners.card
    val shape = RoundedCornerShape(radius)
    val bgColor = tintColor ?: tokens.cardSurfaceColor
    val bColor = borderColor ?: tokens.cardBorderColor
    val elevation = when {
        tokens.cardStyle == CardStyleMode.GLASSMORPHISM -> 0.dp
        tokens.isDark -> 4.dp
        else -> 6.dp
    }
    val padding = contentPadding ?: tokens.spacing.cardPadding

    val baseMod = modifier
        .then(
            if (tokens.cardStyle == CardStyleMode.SOFT_SHADOWS) {
                Modifier.shadow(
                    elevation = elevation,
                    shape = shape,
                    ambientColor = if (tokens.isDark) Color.Black.copy(alpha = 0.45f) else EspressoBrown.copy(alpha = 0.14f),
                    spotColor = if (tokens.isDark) Color.Black.copy(alpha = 0.45f) else EspressoBrown.copy(alpha = 0.12f)
                )
            } else {
                Modifier
            }
        )
        .clip(shape)
        .background(
            if (tokens.cardStyle == CardStyleMode.GLASSMORPHISM && !tokens.highContrast) {
                Brush.linearGradient(
                    listOf(
                        bgColor,
                        bgColor.copy(alpha = (bgColor.alpha - 0.06f).coerceAtLeast(0.72f))
                    )
                )
            } else {
                Brush.linearGradient(listOf(bgColor, bgColor))
            }
        )
        .border(BorderStroke(if (tokens.highContrast) 1.5.dp else 1.dp, bColor), shape)
        .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)

    val effectiveCardBg = if (bgColor.alpha < 1f) {
        ContrastUtils.blendOver(bgColor, MaterialTheme.colorScheme.background)
    } else {
        bgColor
    }
    val contentColor = if (tintColor != null) {
        ContrastUtils.onColor(effectiveCardBg)
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    CompositionLocalProvider(LocalContentColor provides contentColor) {
        Column(
            modifier = baseMod.padding(padding),
            content = content
        )
    }
}

@Composable
fun MawaqeetTopBar(
    title: String,
    showBack: Boolean,
    onBack: () -> Unit,
    isDark: Boolean,
    onToggleDark: () -> Unit,
    trailingAction: (@Composable RowScope.() -> Unit)? = null,
    subtitle: String? = null
) {
    val tokens = LocalMawaqeetTokens.current
    Surface(
        color = Color.Transparent,
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = tokens.spacing.screenPadding, vertical = 6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (showBack) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("top_bar_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "رجوع",
                        tint = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.size(24.dp)
                    )
                }
            } else {
                MawaqeetLogoImage(size = 36.dp, modifier = Modifier.padding(end = 8.dp))
            }

            Column(modifier = Modifier.weight(1f).padding(horizontal = 6.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.secondaryText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            trailingAction?.invoke(this)

            IconButton(
                onClick = onToggleDark,
                modifier = Modifier
                    .testTag("top_bar_theme_toggle")
                    .semantics {
                        contentDescription = if (isDark) "تفعيل الوضع النهاري" else "تفعيل الوضع الليلي"
                    }
            ) {
                Icon(
                    imageVector = if (isDark) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                    contentDescription = if (isDark) "الوضع النهاري" else "الوضع الليلي",
                    tint = if (isDark) NightGoldText else EspressoBrown,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}

data class FloatingNavItem(
    val route: String,
    val labelAr: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

@Composable
fun MawaqeetFloatingBottomBar(
    items: List<FloatingNavItem>,
    currentRoute: String,
    onNavigate: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalMawaqeetTokens.current
    val bgColor = when {
        tokens.highContrast && tokens.isDark -> HighContrastDarkCard
        tokens.highContrast -> HighContrastLightCard
        tokens.cardStyle == CardStyleMode.GLASSMORPHISM && tokens.isDark -> NightCard.copy(alpha = 0.88f)
        tokens.cardStyle == CardStyleMode.GLASSMORPHISM -> WarmIvoryElevated.copy(alpha = 0.90f)
        tokens.isDark -> NightCard
        else -> WarmIvoryElevated
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
            MawaqeetCard(
                modifier = Modifier
                    .widthIn(max = 520.dp)
                    .fillMaxWidth(),
                cornerRadius = tokens.corners.pill,
                tintColor = bgColor,
                borderColor = tokens.cardBorderColor,
                contentPadding = 6.dp
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    items.forEach { item ->
                        val selected = currentRoute == item.route
                        val tint by animateColorAsState(
                            targetValue = if (selected) {
                                if (tokens.isDark) NightGoldText else EspressoBrown
                            } else tokens.secondaryText,
                            animationSpec = tween(if (tokens.reducedMotion) 0 else 180),
                            label = "nav_tint"
                        )
                        val pillBg by animateColorAsState(
                            targetValue = if (selected) {
                                if (tokens.isDark) NightGold.copy(alpha = 0.22f) else MutedGold.copy(alpha = 0.24f)
                            } else Color.Transparent,
                            animationSpec = tween(if (tokens.reducedMotion) 0 else 180),
                            label = "nav_pill"
                        )
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(tokens.corners.pill))
                                .background(pillBg)
                                .clickable { onNavigate(item.route) }
                                .testTag("bottom_nav_${item.route}")
                                .padding(vertical = 6.dp, horizontal = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                contentDescription = item.labelAr,
                                tint = tint,
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = item.labelAr,
                                style = MaterialTheme.typography.labelSmall,
                                color = tint,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
    }
}

/** Measured visual height of the floating bottom navigation bar card + vertical margins (excluding system insets). */
val LocalFloatingNavBarHeight = compositionLocalOf { 76.dp }

/** Reserved visual height fallback for the floating bottom navigation bar above system insets. */
val FloatingNavReservedHeight: Dp = 88.dp

/** Unified bottom clearance helper for scrollable content, accounting for floating bar + system navigation bar insets. */
@Composable
fun mawaqeetBottomClearance(extra: Dp = 0.dp): Dp {
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val effectiveBar = LocalFloatingNavBarHeight.current.coerceAtLeast(0.dp)
    return navBarBottom + effectiveBar + extra
}

/**
 * Consistent FAB bottom offset placing the Add (+) button directly above the floating bottom
 * navigation bar with a small comfortable [gap].
 *
 * When [insideScaffold] is true (for inner `Scaffold(floatingActionButton = ...)` with
 * `contentWindowInsets = WindowInsets(0, 0, 0, 0)`), subtracts Material 3 Scaffold's built-in
 * `16.dp` FAB margin so `Box`-hosted and `Scaffold`-hosted FABs align at the exact same height.
 */
@Composable
fun mawaqeetFabBottomOffset(gap: Dp = 10.dp, insideScaffold: Boolean = false): Dp {
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val effectiveBar = LocalFloatingNavBarHeight.current.coerceAtLeast(0.dp)
    val scaffoldMargin = if (insideScaffold) 16.dp else 0.dp
    return (navBarBottom + effectiveBar + gap - scaffoldMargin).coerceAtLeast(0.dp)
}

/**
 * Unified app-wide single-line rounded-rectangle search field.
 * Always keeps a compact single-line height, vertically centered search icon, clear button,
 * RTL-safe alignment, global corner radius, selected typography, and theme-aware colors.
 */
@Composable
fun MawaqeetSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    testTag: String? = null,
    trailingActions: (@Composable RowScope.() -> Unit)? = null
) {
    val tokens = LocalMawaqeetTokens.current
    val fieldShape = RoundedCornerShape(tokens.corners.medium)
    OutlinedTextField(
        value = value,
        onValueChange = { onValueChange(it.replace('\n', ' ')) },
        placeholder = {
            Text(
                text = placeholder,
                style = MaterialTheme.typography.bodyMedium,
                color = tokens.secondaryText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        leadingIcon = {
            Icon(
                imageVector = Icons.Rounded.Search,
                contentDescription = "بحث",
                tint = tokens.goldText,
                modifier = Modifier.size(20.dp)
            )
        },
        trailingIcon = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (value.isNotEmpty()) {
                    IconButton(onClick = { onValueChange("") }) {
                        Icon(
                            imageVector = Icons.Rounded.Clear,
                            contentDescription = "مسح البحث",
                            tint = tokens.secondaryText,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                trailingActions?.invoke(this)
            }
        },
        singleLine = true,
        maxLines = 1,
        shape = fieldShape,
        textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = tokens.cardSurfaceColor,
            unfocusedContainerColor = tokens.cardSurfaceColor.copy(alpha = 0.92f),
            focusedBorderColor = tokens.gold,
            unfocusedBorderColor = tokens.cardBorderColor,
            cursorColor = tokens.goldText,
            focusedTextColor = MaterialTheme.colorScheme.onSurface,
            unfocusedTextColor = MaterialTheme.colorScheme.onSurface
        ),
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
    )
}

@Composable
fun NearestEventCard(
    badgeLabel: String,
    eventTitle: String?,
    eventDateTime: String?,
    countdownText: String?,
    emptyMessage: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalMawaqeetTokens.current
    val shape = RoundedCornerShape(tokens.corners.hero)
    val contentColor = if (tokens.isDark) NightTextPrimary else WarmIvoryElevated

    Box(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (tokens.cardStyle == CardStyleMode.SOFT_SHADOWS) {
                    Modifier.shadow(8.dp, shape, ambientColor = EspressoBrown.copy(alpha = 0.22f))
                } else Modifier
            )
            .clip(shape)
            .background(tokens.heroGradient())
            .border(1.dp, MutedGold.copy(alpha = 0.35f), shape)
            .clickable(onClick = onClick)
            .padding(tokens.spacing.cardPadding + 2.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(MutedGold.copy(alpha = 0.22f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = badgeLabel,
                    tint = NightGoldText,
                    modifier = Modifier.size(28.dp)
                )
            }
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = badgeLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = NightGoldText
                )
                Spacer(Modifier.height(4.dp))
                if (eventTitle != null && countdownText != null) {
                    Text(
                        text = countdownText,
                        style = MaterialTheme.typography.headlineMedium,
                        color = contentColor,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = eventTitle,
                        style = MaterialTheme.typography.titleSmall,
                        color = contentColor.copy(alpha = 0.94f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!eventDateTime.isNullOrBlank()) {
                        Text(
                            text = eventDateTime,
                            style = MaterialTheme.typography.bodySmall,
                            color = contentColor.copy(alpha = 0.84f)
                        )
                    }
                } else {
                    Text(
                        text = emptyMessage,
                        style = MaterialTheme.typography.titleSmall,
                        color = contentColor.copy(alpha = 0.90f)
                    )
                }
            }
        }
    }
}

@Composable
fun MawaqeetEmptyState(
    icon: ImageVector,
    title: String,
    subtitle: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val tokens = LocalMawaqeetTokens.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 28.dp, horizontal = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(64.dp)
                .clip(CircleShape)
                .background(tokens.gold.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tokens.goldText,
                modifier = Modifier.size(30.dp)
            )
        }
        Spacer(Modifier.height(14.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(16.dp))
            Button(
                onClick = onAction,
                shape = RoundedCornerShape(tokens.corners.medium),
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(actionLabel)
            }
        }
    }
}

/** Generic abstract layout density illustration for Spacing settings (never a screenshot). */
@Composable
fun SpacingIllustration(mode: SpacingMode, modifier: Modifier = Modifier) {
    val barColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.72f)
    val softColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
    val gapFraction = when (mode) {
        SpacingMode.COMPACT -> 0.06f
        SpacingMode.BALANCED -> 0.12f
        SpacingMode.SPACIOUS -> 0.20f
    }
    val padFraction = when (mode) {
        SpacingMode.COMPACT -> 0.08f
        SpacingMode.BALANCED -> 0.14f
        SpacingMode.SPACIOUS -> 0.20f
    }
    Canvas(modifier = modifier.fillMaxWidth().height(48.dp)) {
        val pad = size.height * padFraction
        val gap = size.height * gapFraction
        val innerW = size.width - pad * 2
        val rowH = ((size.height - pad * 2 - gap * 2) / 3f).coerceAtLeast(4f)
        for (i in 0..2) {
            val y = pad + i * (rowH + gap)
            drawRoundRect(
                color = if (i == 0) barColor else softColor,
                topLeft = Offset(pad, y),
                size = Size(if (i == 2) innerW * 0.65f else innerW, rowH),
                cornerRadius = CornerRadius(6f, 6f)
            )
        }
    }
}
