package com.example.platform

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.os.Build
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo
import com.example.MawaqeetApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Transparent, narrowly scoped AccessibilityService enabled explicitly by the user
 * in Android System Settings.
 *
 * Enforcement responsibilities:
 * 1. Inspects ALL visible interactive application windows (`windows`) so split-screen,
 *    freeform pop-up windows, Picture-in-Picture, and notification-launched overlays
 *    cannot bypass blocking even while SakinahBlockActivity is visible in another pane.
 * 2. When an active session enables website blocking, inspects ONLY the known address-bar
 *    resource IDs of supported browsers via [DomainBlockingEngine]. Never reads passwords,
 *    messages, form fields, or non-browser text, and never transmits data off-device.
 * 3. Never blocks emergency calling, telecom, critical permission flows, Settings recovery,
 *    Accessibility controls, or MAWAQEET itself.
 * 4. Never treats [SakinahBlockActivity] visibility as proof the device is locked.
 */
class SakinahAccessibilityService : AccessibilityService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile private var lastBlockedKey: String = ""
    @Volatile private var lastBlockedAtMs: Long = 0L
    @Volatile private var lastWebsiteCheckAtMs: Long = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        serviceScope.launch {
            runCatching { SakinahSessionAuthority.reconcile(this@SakinahAccessibilityService, "SERVICE_CONNECTED") }
            enforceIfSessionActive("SERVICE_RESTORED")
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val type = event.eventType
        if (type != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            type != AccessibilityEvent.TYPE_WINDOWS_CHANGED &&
            type != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
        ) return

        val app = applicationContext as? MawaqeetApp ?: return
        val now = System.currentTimeMillis()
        val eventPkg = event.packageName?.toString()?.trim().orEmpty()

        // Fast-path skip for frequent content changes outside known browsers
        if (type == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) {
            if (!DomainBlockingEngine.isKnownBrowser(eventPkg)) return
            if (now - lastWebsiteCheckAtMs < 350L) return
            lastWebsiteCheckAtMs = now
        }

        val interactiveSnapshot = snapshotInteractiveWindows()

        serviceScope.launch {
            runCatching {
                val db = app.container.database
                val settings = db.settingsDao().getSettingsOnce() ?: return@launch
                if (!settings.sakinahEnabled) return@launch

                val auth = SakinahSessionAuthority.reconcile(
                    context = this@SakinahAccessibilityService,
                    reason = "ACCESSIBILITY_EVENT"
                )
                val liveSessions = auth.liveSessions

                // 1. Evaluate ALL visible windows (catches split-screen, pop-up, PiP, floating bypass)
                val appLists = db.sakinahDao().observeAppLists().first()
                val schedules = db.sakinahDao().observeSchedules().first()
                val dailyLimits = db.sakinahDao().observeDailyLimits().first()

                val primaryAuth = auth.primarySession
                val inLaunchTransition = primaryAuth != null && SakinahUsageMonitor.isWithinAuthorizedLaunchTransition(
                    sessionId = primaryAuth.id,
                    authorizedPackage = primaryAuth.activeAuthorizedPackage,
                    nowMs = now
                )

                val windowDecision = if (interactiveSnapshot.isNotEmpty()) {
                    SakinahUsageMonitor.evaluateInteractiveWindows(
                        windows = interactiveSnapshot,
                        mawaqeetPackage = packageName,
                        settings = settings,
                        appLists = appLists,
                        activeSessions = liveSessions,
                        schedules = schedules,
                        dailyLimits = dailyLimits,
                        nowMillis = auth.lastReconcileAtMs,
                        timeZoneId = settings.timeZoneId,
                        isLaunchTransition = inLaunchTransition
                    )
                } else {
                    SakinahBlockDecision(false)
                }

                if (windowDecision.shouldBlock) {
                    val isMultiWindowBypass = windowDecision.reasonType in setOf(
                        "PIP_BLOCK", "MULTI_WINDOW_BLOCK", "SPLIT_SCREEN_BYPASS"
                    )
                    val targetPkg = windowDecision.blockedPackage.orEmpty()
                    if (SakinahUsageMonitor.shouldLaunchBlockScreen(
                            targetPkg = targetPkg,
                            lastBlockedPkg = lastBlockedKey,
                            lastLaunchedAtMs = lastBlockedAtMs,
                            blockScreenCurrentlyVisible = SakinahBlockActivity.isInForeground,
                            isMultiWindowBypass = isMultiWindowBypass,
                            nowMs = now
                        )
                    ) {
                        enforceBlock(targetPkg, windowDecision, now, isMultiWindowBypass, settings)
                    }
                    return@launch
                } else {
                    SakinahOverlayEnforcer.dismiss()
                    SakinahMultiWindowLockGuard.onConditionCleared(now, this@SakinahAccessibilityService)
                }

                // 2. Fallback check on the event package itself (for OEMs where getWindows() omits transient windows)
                if (eventPkg.isNotBlank() &&
                    !SakinahUsageMonitor.isCriticalSafetyPackage(this@SakinahAccessibilityService, eventPkg)
                ) {
                    val isHome = SakinahUsageMonitor.isHomeLauncherPackage(this@SakinahAccessibilityService, eventPkg)
                    val pkgDecision = SakinahUsageMonitor.evaluatePackage(
                        foregroundPkg = eventPkg,
                        settings = settings,
                        appLists = appLists,
                        activeSessions = liveSessions,
                        schedules = schedules,
                        dailyLimits = dailyLimits,
                        nowMillis = auth.lastReconcileAtMs,
                        timeZoneId = settings.timeZoneId,
                        isLauncherOrHome = isHome
                    )
                    if (pkgDecision.shouldBlock) {
                        if (SakinahUsageMonitor.shouldLaunchBlockScreen(
                                targetPkg = eventPkg,
                                lastBlockedPkg = lastBlockedKey,
                                lastLaunchedAtMs = lastBlockedAtMs,
                                blockScreenCurrentlyVisible = SakinahBlockActivity.isInForeground,
                                isMultiWindowBypass = false,
                                nowMs = now
                            )
                        ) {
                            enforceBlock(eventPkg, pkgDecision, now, isMultiWindowBypass = false, settings = settings)
                        }
                        return@launch
                    }
                }

                // 3. Website blocking check across visible known browsers (independent of app blocking)
                if (liveSessions.any { it.enableWebsiteBlocking }) {
                    val browserCandidates = buildBrowserCandidates(eventPkg, interactiveSnapshot)
                    for (browserPkg in browserCandidates) {
                        val host = inspectBrowserAddressBar(browserPkg) ?: continue
                        val webDecision = SakinahUsageMonitor.evaluateWebsite(
                            browserPkg = browserPkg,
                            browserHost = host,
                            settings = settings,
                            activeSessions = liveSessions,
                            blockedWebsites = db.sakinahDao().getEnabledBlockedWebsitesOnce(),
                            nowMillis = auth.lastReconcileAtMs
                        )
                        if (webDecision.shouldBlock) {
                            val key = "$browserPkg:${webDecision.blockedDomain}"
                            if (SakinahUsageMonitor.shouldLaunchBlockScreen(
                                    targetPkg = key,
                                    lastBlockedPkg = lastBlockedKey,
                                    lastLaunchedAtMs = lastBlockedAtMs,
                                    blockScreenCurrentlyVisible = SakinahBlockActivity.isInForeground,
                                    isMultiWindowBypass = false,
                                    nowMs = now
                                )
                            ) {
                                // Step back inside browser so the blocked tab does not stay active (no screen lock for websites)
                                runCatching { performGlobalAction(GLOBAL_ACTION_BACK) }
                                enforceBlock(key, webDecision, now, isMultiWindowBypass = false, settings = settings)
                            }
                            return@launch
                        }
                    }
                }
            }
        }
    }

    private fun buildBrowserCandidates(
        eventPkg: String,
        snapshot: List<InteractiveWindowDescriptor>
    ): List<String> {
        val result = LinkedHashSet<String>()
        if (DomainBlockingEngine.isKnownBrowser(eventPkg)) result.add(eventPkg)
        snapshot.forEach { win ->
            if (DomainBlockingEngine.isKnownBrowser(win.packageName)) result.add(win.packageName)
        }
        return result.toList()
    }

    private fun inspectBrowserAddressBar(browserPkg: String): String? {
        val activeRoot = runCatching { rootInActiveWindow }.getOrNull()
        if (activeRoot != null) {
            try {
                if (activeRoot.packageName?.toString() == browserPkg) {
                    val host = DomainBlockingEngine.extractBrowserHostFromRoot(browserPkg, activeRoot)
                    if (host != null) return host
                }
            } finally {
                @Suppress("DEPRECATION")
                runCatching { activeRoot.recycle() }
            }
        }

        val windowList = runCatching { windows }.getOrNull().orEmpty()
        for (win in windowList) {
            val root = runCatching { win.root }.getOrNull() ?: continue
            try {
                if (root.packageName?.toString() == browserPkg) {
                    val host = DomainBlockingEngine.extractBrowserHostFromRoot(browserPkg, root)
                    if (host != null) return host
                }
            } finally {
                @Suppress("DEPRECATION")
                runCatching { root.recycle() }
            }
        }
        return null
    }

    private fun snapshotInteractiveWindows(): List<InteractiveWindowDescriptor> {
        val windowList = runCatching { windows }.getOrNull().orEmpty()
        val rect = Rect()
        val result = ArrayList<InteractiveWindowDescriptor>(windowList.size)
        for (w in windowList) {
            // Exempt IME keyboard, system overlays, and accessibility overlays cleanly
            if (w.type != AccessibilityWindowInfo.TYPE_APPLICATION) continue
            val root = runCatching { w.root }.getOrNull()
            val pkg = try {
                root?.packageName?.toString()?.trim().orEmpty()
            } finally {
                @Suppress("DEPRECATION")
                runCatching { root?.recycle() }
            }
            if (pkg.isBlank()) continue
            w.getBoundsInScreen(rect)
            val isPip = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) w.isInPictureInPictureMode else false
            result.add(
                InteractiveWindowDescriptor(
                    windowId = w.id,
                    packageName = pkg,
                    isFocused = w.isFocused,
                    isActive = w.isActive,
                    isInPictureInPicture = isPip,
                    windowType = w.type,
                    widthPx = rect.width(),
                    heightPx = rect.height(),
                    isHomeLauncher = SakinahUsageMonitor.isHomeLauncherPackage(this, pkg),
                    isCriticalSafety = SakinahUsageMonitor.isCriticalSafetyPackage(this, pkg)
                )
            )
        }
        return result
    }

    /** Re-checks active sessions and all visible windows immediately (service reconnect, unlock, reboot). */
    fun enforceIfSessionActive(reason: String) {
        val app = applicationContext as? MawaqeetApp ?: return
        serviceScope.launch {
            runCatching {
                val now = System.currentTimeMillis()
                val db = app.container.database
                val settings = db.settingsDao().getSettingsOnce() ?: return@launch
                if (!settings.sakinahEnabled) return@launch

                val auth = SakinahSessionAuthority.reconcile(this@SakinahAccessibilityService, reason)
                val primary = auth.primarySession ?: return@launch

                // Always inspect visible windows — never trust SakinahBlockActivity.isInForeground alone!
                val snapshot = snapshotInteractiveWindows()
                if (snapshot.isNotEmpty()) {
                    val inLaunchTransition = SakinahUsageMonitor.isWithinAuthorizedLaunchTransition(
                        sessionId = primary.id,
                        authorizedPackage = primary.activeAuthorizedPackage,
                        nowMs = now
                    )
                    val winDecision = SakinahUsageMonitor.evaluateInteractiveWindows(
                        windows = snapshot,
                        mawaqeetPackage = packageName,
                        settings = settings,
                        appLists = db.sakinahDao().observeAppLists().first(),
                        activeSessions = auth.liveSessions,
                        schedules = db.sakinahDao().observeSchedules().first(),
                        dailyLimits = db.sakinahDao().observeDailyLimits().first(),
                        nowMillis = auth.lastReconcileAtMs,
                        timeZoneId = settings.timeZoneId,
                        isLaunchTransition = inLaunchTransition
                    )
                    if (winDecision.shouldBlock) {
                        val isMultiWindow = winDecision.reasonType in setOf(
                            "PIP_BLOCK", "MULTI_WINDOW_BLOCK", "SPLIT_SCREEN_BYPASS"
                        )
                        enforceBlock(
                            key = winDecision.blockedPackage.orEmpty(),
                            decision = winDecision,
                            now = now,
                            isMultiWindowBypass = isMultiWindow,
                            settings = settings
                        )
                        return@launch
                    } else {
                        SakinahOverlayEnforcer.dismiss()
                        SakinahMultiWindowLockGuard.onConditionCleared(now, this@SakinahAccessibilityService)
                    }
                }

                if (primary.restrictionScope == SakinahUsageMonitor.SCOPE_FULL_PHONE &&
                    primary.activeAuthorizedPackage.isNullOrBlank() &&
                    !SakinahBlockActivity.isInForeground
                ) {
                    val decision = SakinahBlockDecision(
                        shouldBlock = true,
                        title = primary.title.ifBlank { settings.sakinahLockName },
                        message = primary.customMessage.ifBlank {
                            settings.sakinahBlockPhrase.ifBlank { "توقف قليلاً وركّز على ما ينفعك" }
                        },
                        strict = primary.mode == "STRICT",
                        fullPhone = true,
                        reasonType = reason,
                        endEpochMillis = primary.endEpochMillis,
                        sessionId = primary.id
                    )
                    enforceBlock("session_restore", decision, now, isMultiWindowBypass = false, settings = settings)
                }
            }
        }
    }

    private fun enforceBlock(
        key: String,
        decision: SakinahBlockDecision,
        now: Long,
        isMultiWindowBypass: Boolean,
        settings: com.example.data.local.AppSettingsEntity
    ) {
        lastBlockedKey = key
        lastBlockedAtMs = now
        SakinahSessionAuthority.recordLastBlockEvent(decision.blockedPackage, decision.blockedDomain)

        // Always ensure any legacy overlay window is dismissed (NO green violation window ever).
        SakinahOverlayEnforcer.dismiss()

        // Violation response sequence for multi-window / split-screen / PiP / simultaneous visible apps:
        // 1) Invalidate single authorized app so user must re-select from «التطبيقات المسموح بها» after unlock.
        // 2) Attempt to dismiss offending window via Back + Home.
        // 3) Verify whether offending window actually disappeared.
        // 4) Lock device directly via DevicePolicyManager.lockNow() if enabled & active (no green screen!).
        // 5) Fall back ONLY to normal SakinahBlockActivity if Device Admin is inactive or fails.
        if (isMultiWindowBypass) {
            if (!SakinahMultiWindowLockGuard.tryAcquire(decision.sessionId, now, decision.blockedPackage, this)) {
                return
            }
            serviceScope.launch {
                if (decision.sessionId > 0L) {
                    runCatching { SakinahSessionAuthority.clearAuthorizedVisibleApp(this@SakinahAccessibilityService, decision.sessionId) }
                }
                val offenderPkg = decision.blockedPackage.orEmpty()
                runCatching { performGlobalAction(GLOBAL_ACTION_BACK) }
                delay(120L)
                runCatching { performGlobalAction(GLOBAL_ACTION_HOME) }
                delay(180L)

                val stillVisible = offenderPkg.isNotBlank() &&
                    snapshotInteractiveWindows().any { it.packageName == offenderPkg && !it.isHomeLauncher }

                if (settings.sakinahMultiWindowLockEnabled) {
                    val outcome = runCatching {
                        SakinahDeviceLockCoordinator.lockDeviceBiometricFriendly(
                            context = this@SakinahAccessibilityService,
                            allowDeviceAdminFallback = true
                        )
                    }.getOrNull()
                    if (outcome?.locked != true) {
                        val blockIntent = SakinahBlockActivity.createIntent(
                            this@SakinahAccessibilityService,
                            decision.copy(
                                message = if (stillVisible) {
                                    "تعذر إغلاق النافذة المخالفة تلقائياً بسبب قيود أندرويد. عد إلى سكينة وأغلقها يدوياً."
                                } else {
                                    decision.message
                                }
                            )
                        )
                        runCatching { startActivity(blockIntent) }
                    }
                } else {
                    val blockIntent = SakinahBlockActivity.createIntent(this@SakinahAccessibilityService, decision)
                    runCatching { startActivity(blockIntent) }
                }
            }
            return
        }

        val blockIntent = SakinahBlockActivity.createIntent(this, decision)
        runCatching { startActivity(blockIntent) }
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        if (instance === this) instance = null
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        @Volatile var instance: SakinahAccessibilityService? = null
            private set
    }
}
