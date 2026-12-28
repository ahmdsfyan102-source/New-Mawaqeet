package com.example.platform

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.example.MainActivity
import com.example.MawaqeetApp
import com.example.domain.format.FormatUtils
import com.example.ui.components.MawaqeetCard
import com.example.ui.components.MawaqeetScreenBackground
import com.example.ui.theme.AppFontOption
import com.example.ui.theme.CardStyleMode
import com.example.ui.theme.LocalMawaqeetTokens
import com.example.ui.theme.MawaqeetTheme
import com.example.ui.theme.ThemeMode
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Calm, firm restriction screen displayed when a user opens a blocked app or leaves
 * Sakinah during an active FULL_PHONE session.
 *
 * Safety & platform transparency:
 * - Tracks [isInForeground] so AccessibilityService never enters launch loops.
 * - Intercepts Back press during STRICT or FULL_PHONE sessions.
 * - Always exposes Emergency Dialer (ACTION_DIAL) so emergency calling is never blocked.
 * - Supports optional user-configured Emergency PIN to end a session responsibly.
 * - Never hides Android system recovery or claims Device-Owner kiosk privileges.
 */
class SakinahBlockActivity : ComponentActivity() {

    override fun onStart() {
        super.onStart()
        isInForeground = true
    }

    override fun onStop() {
        isInForeground = false
        super.onStop()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val title = intent.getStringExtra(EXTRA_TITLE) ?: "وضع سكينة نشط"
        val message = intent.getStringExtra(EXTRA_MESSAGE) ?: "توقف قليلاً وركّز على ما ينفعك"
        val strict = intent.getBooleanExtra(EXTRA_STRICT, false)
        val fullPhone = intent.getBooleanExtra(EXTRA_FULL_PHONE, false)
        val endEpochMillis = intent.getLongExtra(EXTRA_END_EPOCH, 0L).takeIf { it > 0L }
        val sessionId = intent.getLongExtra(EXTRA_SESSION_ID, 0L)

        val app = applicationContext as? MawaqeetApp
        val cachedAppearance = StartupAppearanceCache.applyTo(
            this,
            com.example.data.local.AppSettingsEntity()
        )

        setContent {
            var pinHash by remember { mutableStateOf<String?>(null) }
            var showPinDialog by remember { mutableStateOf(false) }
            var pinInput by remember { mutableStateOf("") }
            var pinError by remember { mutableStateOf<String?>(null) }
            var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

            LaunchedEffect(Unit) {
                pinHash = runCatching { app?.container?.database?.settingsDao()?.getSettingsOnce()?.sakinahEmergencyPinHash }.getOrNull()
            }

            // Live 1-second foreground countdown & automatic release at session expiry
            LaunchedEffect(endEpochMillis, sessionId) {
                while (true) {
                    val cur = System.currentTimeMillis()
                    nowMs = cur
                    if (endEpochMillis != null && cur >= endEpochMillis) {
                        if (sessionId > 0L) {
                            runCatching {
                                app?.container?.database?.sakinahDao()?.finishSession(sessionId, "COMPLETED", cur)
                            }
                        }
                        finish()
                        break
                    }
                    delay(1_000L)
                }
            }

            // Prevent casual Back dismissal during STRICT or FULL_PHONE restriction
            BackHandler(enabled = strict || fullPhone) {
                // Intentionally hold the restriction screen until session ends or emergency action
            }

            MawaqeetTheme(
                isDark = cachedAppearance.isDarkMode,
                themeMode = ThemeMode.fromKey(cachedAppearance.themeMode, cachedAppearance.isDarkMode),
                highContrast = cachedAppearance.highContrast,
                activeFont = AppFontOption.fromKey(cachedAppearance.fontKey),
                cardStyle = CardStyleMode.SOFT_SHADOWS
            ) {
                val tokens = LocalMawaqeetTokens.current
                val remainingMs = endEpochMillis?.let { (it - nowMs).coerceAtLeast(0L) }

                MawaqeetScreenBackground(variant = 2) {
                    Box(
                        modifier = Modifier.fillMaxSize().systemBarsPadding().padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        MawaqeetCard(
                            modifier = Modifier.fillMaxWidth().widthIn(max = 400.dp),
                            borderColor = tokens.gold.copy(alpha = 0.55f)
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
                            ) {
                                Icon(
                                    if (fullPhone) Icons.Rounded.PhonelinkLock else Icons.Rounded.SelfImprovement,
                                    contentDescription = null,
                                    tint = tokens.goldText,
                                    modifier = Modifier.size(52.dp)
                                )
                                Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
                                Text(
                                    message,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = tokens.secondaryText,
                                    textAlign = TextAlign.Center
                                )
                                if (remainingMs != null) {
                                    Surface(
                                        color = tokens.goldContainer,
                                        shape = MaterialTheme.shapes.medium
                                    ) {
                                        Text(
                                            text = "الوقت المتبقي: ${FormatUtils.formatCountdown(remainingMs)}",
                                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                            color = tokens.onGoldContainer,
                                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                                        )
                                    }
                                }
                                if (fullPhone) {
                                    Text(
                                        "تقييد الهاتف بالكامل نشط — يُعاد عرض هذه الشاشة عند محاولة مغادرة سكينة أو فتح تطبيق آخر.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = tokens.goldText,
                                        textAlign = TextAlign.Center
                                    )
                                }
                                if (strict) {
                                    Text(
                                        "الوضع الصارم نشط — يستمر القفل حتى انتهاء الوقت المحدد.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = tokens.warningColor,
                                        textAlign = TextAlign.Center
                                    )
                                }

                                // Primary safe action: Return to Sakinah or Home depending on scope
                                Button(
                                    onClick = {
                                        if (fullPhone) {
                                            val openApp = Intent(this@SakinahBlockActivity, MainActivity::class.java).apply {
                                                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                                                putExtra(PrayerCountdownNotifier.EXTRA_OPEN_ROUTE, "sakinah")
                                            }
                                            runCatching { startActivity(openApp) }
                                        } else {
                                            val home = Intent(Intent.ACTION_MAIN).apply {
                                                addCategory(Intent.CATEGORY_HOME)
                                                flags = Intent.FLAG_ACTIVITY_NEW_TASK
                                            }
                                            runCatching { startActivity(home) }
                                            finish()
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                ) {
                                    Text(if (fullPhone) "فتح شاشة سكينة" else "العودة إلى الشاشة الرئيسية")
                                }

                                // Safety guarantee: Emergency Dialer is ALWAYS accessible
                                OutlinedButton(
                                    onClick = {
                                        runCatching {
                                            startActivity(Intent(Intent.ACTION_DIAL).apply {
                                                flags = Intent.FLAG_ACTIVITY_NEW_TASK
                                            })
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                ) {
                                    Icon(Icons.Rounded.Phone, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text("الهاتف / مكالمات الطوارئ")
                                }

                                if (!pinHash.isNullOrBlank() && sessionId > 0L) {
                                    TextButton(
                                        onClick = { showPinDialog = true; pinError = null; pinInput = "" },
                                        modifier = Modifier.heightIn(min = 48.dp)
                                    ) {
                                        Text("فك القفل برمز الطوارئ")
                                    }
                                }

                                if (!(fullPhone && strict)) {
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

                if (showPinDialog) {
                    AlertDialog(
                        onDismissRequest = { showPinDialog = false },
                        title = { Text("رمز الطوارئ لسكينة") },
                        text = {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = pinInput,
                                    onValueChange = { pinInput = it.filter(Char::isDigit).take(8); pinError = null },
                                    label = { Text("أدخل رمز PIN") },
                                    visualTransformation = PasswordVisualTransformation(),
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                if (pinError != null) {
                                    Text(pinError!!, color = tokens.errorColor, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        },
                        confirmButton = {
                            Button(
                                onClick = {
                                    val stored = pinHash.orEmpty()
                                    val parts = stored.split(":")
                                    val ok = parts.size == 2 && LocalCrypto.hashPassword(pinInput, parts[0]) == parts[1]
                                    if (ok) {
                                        lifecycleScope.launch {
                                            runCatching {
                                                app?.container?.database?.sakinahDao()?.finishSession(sessionId, "OVERRIDDEN", System.currentTimeMillis())
                                                SakinahGuardService.stop(this@SakinahBlockActivity)
                                            }
                                            showPinDialog = false
                                            finish()
                                        }
                                    } else {
                                        pinError = "رمز الطوارئ غير صحيح"
                                    }
                                }
                            ) { Text("فك القفل") }
                        },
                        dismissButton = { TextButton(onClick = { showPinDialog = false }) { Text("إلغاء") } }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }

    companion object {
        const val EXTRA_TITLE = "sakinah_title"
        const val EXTRA_MESSAGE = "sakinah_message"
        const val EXTRA_STRICT = "sakinah_strict"
        const val EXTRA_FULL_PHONE = "sakinah_full_phone"
        const val EXTRA_END_EPOCH = "sakinah_end_epoch"
        const val EXTRA_SESSION_ID = "sakinah_session_id"

        @Volatile var isInForeground: Boolean = false
            private set

        fun createIntent(context: Context, decision: SakinahBlockDecision): Intent =
            Intent(context, SakinahBlockActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS
                )
                putExtra(EXTRA_TITLE, decision.title)
                putExtra(EXTRA_MESSAGE, decision.message)
                putExtra(EXTRA_STRICT, decision.strict)
                putExtra(EXTRA_FULL_PHONE, decision.fullPhone)
                putExtra(EXTRA_END_EPOCH, decision.endEpochMillis ?: 0L)
                putExtra(EXTRA_SESSION_ID, decision.sessionId)
            }
    }
}
