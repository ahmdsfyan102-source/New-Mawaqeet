package com.example.ui.screens.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.data.local.AppSettingsEntity
import com.example.platform.PermissionManager
import com.example.ui.components.MawaqeetCard
import com.example.ui.theme.LocalMawaqeetTokens
import java.util.Locale

/**
 * Dedicated top-level #8 Settings section: الدعم الفني
 * Includes direct Telegram support button and a privacy-safe diagnostic clipboard copier
 * ("نسخ معلومات التطبيق والجهاز") containing ZERO personal user data.
 */
@Composable
internal fun TechnicalSupportSection(
    settings: AppSettingsEntity
) {
    val context = LocalContext.current
    val tokens = LocalMawaqeetTokens.current
    var copiedFeedback by remember { mutableStateOf(false) }

    val diagnosticSummary = remember(context, settings.themeMode, settings.fontKey) {
        buildDiagnosticReport(context, settings)
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        MawaqeetCard(borderColor = tokens.gold.copy(alpha = 0.45f)) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(tokens.gold.copy(alpha = 0.18f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SupportAgent,
                            contentDescription = "الدعم الفني",
                            tint = tokens.goldText
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "التواصل مع الدعم الفني",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "للاستفسارات والاقتراحات أو الإبلاغ عن مشكلة، تواصل معنا مباشرة عبر تيليجرام.",
                            style = MaterialTheme.typography.bodySmall,
                            color = tokens.secondaryText
                        )
                    }
                }
                Button(
                    onClick = { SettingsDestination.openTelegramSupport(context) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("settings_support_telegram_btn")
                ) {
                    Icon(Icons.Rounded.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("التواصل عبر تيليجرام")
                }
            }
        }

        MawaqeetCard {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "معلومات التشخيص للجهاز والتطبيق",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "ينسخ هذا الزر معلومات تقنية غير شخصية فقط (رقم الإصدار، طراز الجهاز، إصدار أندرويد، وحالة الأذونات) لمساعدتنا على حل أي مشكلة بسرعة دون مشاركة أي ملاحظات أو مواعيد أو بيانات خاصة.",
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.secondaryText
                )
                Surface(
                    shape = RoundedCornerShape(tokens.corners.small),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = diagnosticSummary,
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.primaryText,
                        modifier = Modifier.padding(10.dp)
                    )
                }
                OutlinedButton(
                    onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cm?.setPrimaryClip(ClipData.newPlainText("MAWAQEET Diagnostics", diagnosticSummary))
                        copiedFeedback = true
                        Toast.makeText(context, "تم نسخ معلومات التطبيق والجهاز إلى الحافظة", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("settings_copy_diagnostics_btn")
                ) {
                    Icon(
                        if (copiedFeedback) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(if (copiedFeedback) "تم النسخ ✓" else "نسخ معلومات التطبيق والجهاز")
                }
            }
        }
    }
}

internal fun buildDiagnosticReport(context: Context, settings: AppSettingsEntity): String {
    val metrics = context.resources.displayMetrics
    val permLines = runCatching {
        PermissionManager.checkApplicable(context).joinToString(" | ") {
            "${it.spec.id.name}:${it.state.name}"
        }
    }.getOrDefault("UNKNOWN")

    return buildString {
        appendLine("MAWAQEET Diagnostic Report")
        appendLine("App: ${BuildConfig.APPLICATION_ID} v${BuildConfig.VERSION_NAME} (code ${BuildConfig.VERSION_CODE})")
        appendLine("Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL}")
        appendLine("Screen: ${metrics.widthPixels}x${metrics.heightPixels} @ ${metrics.densityDpi}dpi")
        appendLine("Locale: ${Locale.getDefault()} | TZ: ${settings.timeZoneId}")
        appendLine("Theme: ${settings.themeMode} | Font: ${settings.fontKey} | Card: ${settings.cardStyle}")
        append("Permissions: $permLines")
    }
}
