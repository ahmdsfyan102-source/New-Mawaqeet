package com.example.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.ui.theme.LocalMawaqeetTokens

/**
 * Branded startup and loading screen replacing the conventional spinner.
 * Displays the unmodified official MAWAQEET logo with «مواقيت» directly beneath it
 * using the user's selected application font and active theme.
 */
@Composable
fun MawaqeetStartupScreen(
    errorMessage: String? = null,
    onRetry: (() -> Unit)? = null
) {
    val tokens = LocalMawaqeetTokens.current
    val pulseScale = if (!tokens.reducedMotion && errorMessage == null) {
        val transition = rememberInfiniteTransition(label = "startup_logo_pulse")
        val value by transition.animateFloat(
            initialValue = 0.985f,
            targetValue = 1.015f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1600, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "scale"
        )
        value
    } else 1f

    val pulseAlpha = if (!tokens.reducedMotion && errorMessage == null) {
        val transition = rememberInfiniteTransition(label = "startup_text_pulse")
        val value by transition.animateFloat(
            initialValue = 0.88f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1600, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "alpha"
        )
        value
    } else 1f

    MawaqeetScreenBackground(variant = 0) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .padding(horizontal = 32.dp)
                .testTag("startup_branded_screen"),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                MawaqeetLogoImage(
                    size = 112.dp,
                    modifier = Modifier
                        .graphicsLayer {
                            scaleX = pulseScale
                            scaleY = pulseScale
                        }
                        .testTag("startup_logo")
                )
                Spacer(modifier = Modifier.height(18.dp))
                Text(
                    text = "مواقيت",
                    style = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onBackground,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .alpha(pulseAlpha)
                        .testTag("startup_app_name")
                )
                if (errorMessage != null) {
                    Spacer(modifier = Modifier.height(24.dp))
                    MawaqeetCard(modifier = Modifier.fillMaxWidth().widthIn(max = 360.dp)) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "تعذّر إكمال التهيئة",
                                style = MaterialTheme.typography.titleMedium,
                                color = tokens.errorColor,
                                textAlign = TextAlign.Center
                            )
                            Text(
                                text = errorMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = tokens.secondaryText,
                                textAlign = TextAlign.Center
                            )
                            if (onRetry != null) {
                                Button(
                                    onClick = onRetry,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("startup_retry_button")
                                ) {
                                    Text("إعادة المحاولة")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
