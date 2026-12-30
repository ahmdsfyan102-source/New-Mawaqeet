package com.example.platform

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
 * Presentation-only restriction screen displaying the active session managed by
 * [SakinahSessionAuthority].
 *
 * Lifecycle guarantee:
 * - Closing, minimizing, recreating, or killing this Activity NEVER terminates the session.
 * - Multi-window / split-screen / PiP transitions trigger an explicit overlay cover when permitted.
 * - Emergency calling (`ACTION_DIAL`) and optional PIN override remain accessible.
 */
class SakinahBlockActivity : ComponentActivity() {

    private var blockedDomainState = mutableStateOf<String?>(null)
    private var reasonTypeState = mutableStateOf("")
    private var fallbackTitleState = mutableStateOf("وضع سكينة نشط")
    private var fallbackMessageState = mutableStateOf("توقف قليلاً وركّز على ما ينفعك")
    private var fallbackStrictState = mutableStateOf(false)
    private var fallbackFullPhoneState = mutableStateOf(false)
    private var fallbackEndEpochState = mutableStateOf<Long?>(null)
    private var fallbackSessionIdState = mutableLongStateOf(0L)
    private var isMultiWindowState = mutableStateOf(false)
    @Volatile private var overlaySettings = com.example.data.local.AppSettingsEntity()

    override fun onStart() {
        super.onStart()
        isInForeground = true
        isMultiWindowState.value = isInMultiWindowMode || isInPictureInPictureMode
        lifecycleScope.launch {
            runCatching { SakinahSessionAuthority.reconcile(this@SakinahBlockActivity, "BLOCK_SCREEN_START") }
        }
    }

    override fun onStop() {
        isInForeground = false
        super.onStop()
    }

    override fun onMultiWindowModeChanged(isInMultiWindowMode: Boolean, newConfig: Configuration) {
        super.onMultiWindowModeChanged(isInMultiWindowMode, newConfig)
        isMultiWindowState.value = isInMultiWindowMode
        if (isInMultiWindowMode) {
            handleMultiWindowOrPipTrigger()
        } else {
            SakinahMultiWindowLockGuard.onConditionCleared(this@SakinahBlockActivity, System.currentTimeMillis())
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        isMultiWindowState.value = isInPictureInPictureMode || isInMultiWindowMode
        if (isInPictureInPictureMode) {
            handleMultiWindowOrPipTrigger()
        } else if (!isInMultiWindowMode) {
            SakinahMultiWindowLockGuard.onConditionCleared(this@SakinahBlockActivity, System.currentTimeMillis())
        }
    }

    private fun handleMultiWindowOrPipTrigger() {
        val snap = SakinahSessionAuthority.state.value
        if (!snap.hasActiveSession) return
        SakinahOverlayEnforcer.dismiss()
        val sessionId = snap.primarySession?.id ?: 0L
        if (!SakinahMultiWindowLockGuard.tryAcquire(this@SakinahBlockActivity, sessionId, System.currentTimeMillis())) return
        val acc = SakinahAccessibilityService.instance
        lifecycleScope.launch {
            if (acc != null) {
                runCatching { acc.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME) }
            } else {
                runCatching {
                    val homeIntent = Intent(Intent.ACTION_MAIN).apply {
                        addCategory(Intent.CATEGORY_HOME)
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK
                    }
                    startActivity(homeIntent)
                }
            }
            kotlinx.coroutines.delay(150L)
            val locked = runCatching { SakinahDeviceAdminReceiver.tryLockScreenNow(this@SakinahBlockActivity) }.getOrDefault(false)
            if (!locked) {
                val decision = buildCurrentDecision(snap)
                runCatching { startActivity(createIntent(this@SakinahBlockActivity, decision)) }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        readIntentExtras(intent)
        isMultiWindowState.value = isInMultiWindowMode || isInPictureInPictureMode

        val app = applicationContext as? MawaqeetApp
        val cachedAppearance = StartupAppearanceCache.applyTo(
            this,
            com.example.data.local.AppSettingsEntity()
        )
        overlaySettings = cachedAppearance
        lifecycleScope.launch {
            runCatching {
                app?.container?.database?.settingsDao()?.getSettingsOnce()
            }.getOrNull()?.let { overlaySettings = it }
        }

        setContent {
            val authority by SakinahSessionAuthority.state.collectAsStateWithLifecycle()
            var pinHash by remember { mutableStateOf<String?>(null) }
            var showPinDialog by remember { mutableStateOf(false) }
            var pinInput by remember { mutableStateOf("") }
            var pinError by remember { mutableStateOf<String?>(null) }
            var remainingMs by remember { mutableStateOf<Long?>(null) }

            val activeSession = authority.primarySession
            val title = activeSession?.title?.ifBlank { fallbackTitleState.value } ?: fallbackTitleState.value
            val blockedDomain = blockedDomainState.value
            val baseMessage = activeSession?.customMessage?.ifBlank { fallbackMessageState.value } ?: fallbackMessageState.value
            val message = if (!blockedDomain.isNullOrBlank()) {
                "تم حظر الموقع الإلكتروني ($blockedDomain)\n$baseMessage"
            } else {
                baseMessage
            }
            val strict = activeSession?.let { it.mode == "STRICT" } ?: fallbackStrictState.value
            val fullPhone = activeSession?.let { it.restrictionScope == SakinahUsageMonitor.SCOPE_FULL_PHONE }
                ?: fallbackFullPhoneState.value
            val sessionId = activeSession?.id ?: fallbackSessionIdState.longValue
            val endEpochMillis = activeSession?.endEpochMillis ?: fallbackEndEpochState.value

            LaunchedEffect(Unit) {
                pinHash = runCatching {
                    app?.container?.database?.settingsDao()?.getSettingsOnce()?.sakinahEmergencyPinHash
                }.getOrNull()
            }

            // Reconcile once per second through the single UI-independent authority
            LaunchedEffect(sessionId, endEpochMillis) {
                while (true) {
                    val snap = runCatching {
                        SakinahSessionAuthority.reconcile(this@SakinahBlockActivity, "BLOCK_SCREEN_TICK")
                    }.getOrNull()
                    if (snap != null) {
                        remainingMs = snap.effectiveRemainingMillis
                        if (!snap.hasActiveSession && blockedDomain == null && reasonTypeState.value != "DAILY_LIMIT") {
                            SakinahOverlayEnforcer.dismiss()
                            finish()
                            break
                        }
                    } else if (endEpochMillis != null) {
                        remainingMs = (endEpochMillis - System.currentTimeMillis()).coerceAtLeast(0L)
                    }
                    delay(1_000L)
                }
            }

            // Intercept Back press during STRICT or FULL_PHONE restriction (closing still won't stop the session)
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

                MawaqeetScreenBackground(variant = 2) {
                    Box(
                        modifier = Modifier.fillMaxSize().systemBarsPadding().padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        MawaqeetCard(
                            modifier = Modifier.fillMaxWidth().widthIn(max = 420.dp),
                            borderColor = tokens.gold.copy(alpha = 0.55f)
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
                            ) {
                                Icon(
                                    when {
                                        !blockedDomain.isNullOrBlank() -> Icons.Rounded.PublicOff
                                        fullPhone -> Icons.Rounded.PhonelinkLock
                                        else -> Icons.Rounded.Shield
                                    },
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
                                            text = "الوقت المتبقي: ${FormatUtils.formatCountdown(remainingMs!!)}",
                                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                            color = tokens.onGoldContainer,
                                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                                        )
                                    }
                                }
                                if (isMultiWindowState.value) {
                                    Text(
                                        "تم رصد تقسيم الشاشة أو نافذة عائمة — الجلسة ما زالت نشطة بالكامل.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = tokens.warningColor,
                                        textAlign = TextAlign.Center
                                    )
                                }
                                if (authority.clockTamperDetected) {
                                    Text(
                                        "تم رصد تعديل في ساعة الجهاز — يستمر احتساب الجلسة وفق الوقت الفعلي الموثوق.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = tokens.warningColor,
                                        textAlign = TextAlign.Center
                                    )
                                }
                                if (fullPhone) {
                                    Text(
                                        "تقييد الهاتف بالكامل نشط — إغلاق هذه الشاشة لا ينهي الجلسة.",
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

                                Button(
                                    onClick = {
                                        SakinahOverlayEnforcer.dismiss()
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

                                OutlinedButton(
                                    onClick = {
                                        SakinahOverlayEnforcer.dismiss()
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
                                        onClick = {
                                            // Closing the UI screen does NOT terminate the active session
                                            finish()
                                        },
                                        modifier = Modifier.heightIn(min = 48.dp)
                                    ) {
                                        Text("إغلاق التذكير (تبقى الجلسة نشطة)")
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
                                                SakinahSessionAuthority.stopSession(
                                                    this@SakinahBlockActivity,
                                                    sessionId,
                                                    "OVERRIDDEN"
                                                )
                                                SakinahOverlayEnforcer.dismiss()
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
        readIntentExtras(intent)
    }

    private fun readIntentExtras(intent: Intent?) {
        if (intent == null) return
        fallbackTitleState.value = intent.getStringExtra(EXTRA_TITLE) ?: "وضع سكينة نشط"
        fallbackMessageState.value = intent.getStringExtra(EXTRA_MESSAGE) ?: "توقف قليلاً وركّز على ما ينفعك"
        fallbackStrictState.value = intent.getBooleanExtra(EXTRA_STRICT, false)
        fallbackFullPhoneState.value = intent.getBooleanExtra(EXTRA_FULL_PHONE, false)
        fallbackEndEpochState.value = intent.getLongExtra(EXTRA_END_EPOCH, 0L).takeIf { it > 0L }
        fallbackSessionIdState.longValue = intent.getLongExtra(EXTRA_SESSION_ID, 0L)
        blockedDomainState.value = intent.getStringExtra(EXTRA_BLOCKED_DOMAIN)?.takeIf { it.isNotBlank() }
        reasonTypeState.value = intent.getStringExtra(EXTRA_REASON_TYPE).orEmpty()
    }

    private fun buildCurrentDecision(snap: SakinahAuthorityState): SakinahBlockDecision {
        val s = snap.primarySession
        return SakinahBlockDecision(
            shouldBlock = true,
            title = s?.title?.ifBlank { fallbackTitleState.value } ?: fallbackTitleState.value,
            message = s?.customMessage?.ifBlank { fallbackMessageState.value } ?: fallbackMessageState.value,
            strict = s?.let { it.mode == "STRICT" } ?: fallbackStrictState.value,
            fullPhone = s?.let { it.restrictionScope == SakinahUsageMonitor.SCOPE_FULL_PHONE } ?: fallbackFullPhoneState.value,
            reasonType = "MULTI_WINDOW_BLOCK",
            endEpochMillis = s?.endEpochMillis ?: fallbackEndEpochState.value,
            sessionId = s?.id ?: fallbackSessionIdState.longValue,
            blockedDomain = blockedDomainState.value
        )
    }

    companion object {
        const val EXTRA_TITLE = "sakinah_title"
        const val EXTRA_MESSAGE = "sakinah_message"
        const val EXTRA_STRICT = "sakinah_strict"
        const val EXTRA_FULL_PHONE = "sakinah_full_phone"
        const val EXTRA_END_EPOCH = "sakinah_end_epoch"
        const val EXTRA_SESSION_ID = "sakinah_session_id"
        const val EXTRA_BLOCKED_DOMAIN = "sakinah_blocked_domain"
        const val EXTRA_REASON_TYPE = "sakinah_reason_type"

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
                putExtra(EXTRA_BLOCKED_DOMAIN, decision.blockedDomain.orEmpty())
                putExtra(EXTRA_REASON_TYPE, decision.reasonType)
            }
    }
}
