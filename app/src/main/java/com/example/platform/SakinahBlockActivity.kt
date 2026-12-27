package com.example.platform

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SelfImprovement
import androidx.compose.material3.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.ui.components.MawaqeetCard
import com.example.ui.components.MawaqeetScreenBackground
import com.example.ui.theme.LocalMawaqeetTokens
import com.example.ui.theme.MawaqeetTheme

/**
 * Calm focus reminder screen displayed when a user opens an app restricted by an active
 * Sakinah session, schedule, geofence, or daily limit. Never blocks Android Settings or uninstall.
 */
class SakinahBlockActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val title = intent.getStringExtra(EXTRA_TITLE) ?: "وضع سكينة نشط"
        val message = intent.getStringExtra(EXTRA_MESSAGE) ?: "توقف قليلاً وركّز على ما ينفعك"
        val strict = intent.getBooleanExtra(EXTRA_STRICT, false)

        setContent {
            MawaqeetTheme {
                val tokens = LocalMawaqeetTokens.current
                MawaqeetScreenBackground(variant = 2) {
                    Box(
                        modifier = Modifier.fillMaxSize().padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        MawaqeetCard(modifier = Modifier.fillMaxWidth().widthIn(max = 380.dp)) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.SelfImprovement,
                                    contentDescription = null,
                                    tint = tokens.goldText,
                                    modifier = Modifier.size(48.dp)
                                )
                                Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
                                Text(
                                    message,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = tokens.secondaryText,
                                    textAlign = TextAlign.Center
                                )
                                if (strict) {
                                    Text(
                                        "الوضع الصارم نشط — يستمر الحظر حتى انتهاء الوقت المحدد.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = tokens.warningColor,
                                        textAlign = TextAlign.Center
                                    )
                                }
                                Button(
                                    onClick = {
                                        val home = Intent(Intent.ACTION_MAIN).apply {
                                            addCategory(Intent.CATEGORY_HOME)
                                            flags = Intent.FLAG_ACTIVITY_NEW_TASK
                                        }
                                        runCatching { startActivity(home) }
                                        finish()
                                    },
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                ) {
                                    Text("العودة إلى الشاشة الرئيسية")
                                }
                                TextButton(
                                    onClick = { finish() },
                                    modifier = Modifier.heightIn(min = 48.dp)
                                ) {
                                    Text("إغلاق التذكير")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    companion object {
        const val EXTRA_TITLE = "sakinah_title"
        const val EXTRA_MESSAGE = "sakinah_message"
        const val EXTRA_STRICT = "sakinah_strict"
    }
}
