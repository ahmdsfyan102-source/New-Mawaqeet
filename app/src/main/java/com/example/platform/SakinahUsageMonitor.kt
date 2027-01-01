package com.example.platform

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import com.example.data.local.*
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.flow.first

data class SakinahBlockDecision(
    val shouldBlock: Boolean,
    val title: String = "",
    val message: String = "",
    val strict: Boolean = false,
    val fullPhone: Boolean = false,
    val reasonType: String = "",
    val endEpochMillis: Long? = null,
    val sessionId: Long = 0L,
    val blockedDomain: String? = null,
    val blockedPackage: String? = null
)

/**
 * Snapshot of an interactive window reported by AccessibilityService.getWindows()
 * (split-screen pane, freeform pop-up window, PiP window, or floating app overlay).
 */
data class InteractiveWindowDescriptor(
    val windowId: Int,
    val packageName: String,
    val isFocused: Boolean = false,
    val isActive: Boolean = false,
    val isInPictureInPicture: Boolean = false,
    val windowType: Int = 1, // AccessibilityWindowInfo.TYPE_APPLICATION = 1
    val widthPx: Int = 0,
    val heightPx: Int = 0,
    val isHomeLauncher: Boolean = false,
    val isCriticalSafety: Boolean = false
)

/**
 * Pure + Android-integrated evaluation engine for Sakinah:
 * - Supports SELECTED_APPS (apps only, websites only, or both) and FULL_PHONE scopes
 * - Evaluates all visible interactive windows (split-screen / freeform / PiP / pop-up)
 *   so visibility of SakinahBlockActivity is NEVER treated as proof the device is locked
 * - Reads real daily foreground usage from UsageStatsManager (when permission is granted)
 * - NEVER blocks emergency calling, emergency services, critical OS permission/recovery flows,
 *   Accessibility recovery, or MAWAQEET itself.
 */
object SakinahUsageMonitor {

    const val SCOPE_SELECTED_APPS = "SELECTED_APPS"
    const val SCOPE_FULL_PHONE = "FULL_PHONE"
    const val AUTHORIZED_LAUNCH_TRANSITION_MS = 3_000L

    @Volatile private var lastAuthorizedSessionId: Long = 0L
    @Volatile private var lastAuthorizedPackage: String? = null
    @Volatile private var lastAuthorizedAtMs: Long = 0L

    /** Records that the user intentionally launched [packageName] from Sakinah's allowed-apps list. */
    fun recordAuthorizedLaunch(sessionId: Long, packageName: String?, nowMs: Long = System.currentTimeMillis()) {
        if (packageName.isNullOrBlank()) {
            lastAuthorizedSessionId = 0L
            lastAuthorizedPackage = null
            lastAuthorizedAtMs = 0L
        } else {
            lastAuthorizedSessionId = sessionId
            lastAuthorizedPackage = packageName
            lastAuthorizedAtMs = nowMs
        }
    }

    /** Returns true while the OS is briefly transitioning from SakinahBlockActivity to the just-authorized app. */
    fun isWithinAuthorizedLaunchTransition(
        sessionId: Long,
        authorizedPackage: String?,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        if (authorizedPackage.isNullOrBlank()) return false
        val age = nowMs - lastAuthorizedAtMs
        return lastAuthorizedSessionId == sessionId &&
            lastAuthorizedPackage == authorizedPackage &&
            age in 0L..AUTHORIZED_LAUNCH_TRANSITION_MS
    }

    /** Clears transient launch state (useful for unit tests and when a session stops). */
    fun clearAuthorizedLaunchTransition() {
        lastAuthorizedSessionId = 0L
        lastAuthorizedPackage = null
        lastAuthorizedAtMs = 0L
    }

    /** Packages that must NEVER be blocked under any circumstance (safety & OS integrity). */
    private val EMERGENCY_AND_CRITICAL_SYSTEM = setOf(
        "com.android.settings",
        "com.oppo.settings",
        "com.coloros.safecenter",
        "com.oplus.safecenter",
        "com.coloros.securitypermission",
        "com.oplus.securitypermission",
        "com.miui.securitycenter",
        "com.samsung.android.lool",
        "com.samsung.android.settings",
        "com.android.packageinstaller",
        "com.google.android.packageinstaller",
        "com.android.permissioncontroller",
        "com.google.android.permissioncontroller",
        "com.android.emergency",
        "com.google.android.apps.safetyhub",
        "com.android.phone",
        "com.android.server.telecom",
        "com.android.incallui",
        "com.samsung.android.incallui",
        "com.android.dialer",
        "com.google.android.dialer",
        "com.samsung.android.dialer",
        "com.android.cellbroadcastreceiver",
        "com.google.android.cellbroadcastreceiver",
        "com.android.inputmethod.latin",
        "com.google.android.inputmethod.latin",
        "com.samsung.android.honeyboard"
    )

    private val KNOWN_SYSTEM_UI_PACKAGES = setOf(
        "com.android.systemui"
    )

    fun isHomeLauncherPackage(context: Context, pkg: String): Boolean {
        if (pkg.isBlank()) return false
        val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val resolveInfo = runCatching {
            context.packageManager.resolveActivity(homeIntent, 0)?.activityInfo?.packageName
        }.getOrNull()
        if (pkg == resolveInfo) return true
        val allHome = runCatching {
            context.packageManager.queryIntentActivities(homeIntent, 0)
                .mapNotNull { it.activityInfo?.packageName }
                .toSet()
        }.getOrDefault(emptySet())
        return pkg in allHome
    }

    /**
     * Packages that are ALWAYS safe and protected regardless of FULL_PHONE mode:
     * MAWAQEET itself, emergency calling/dialer, telecom, permission controller,
     * package installer, Settings recovery, and IME keyboards.
     */
    fun isCriticalSafetyPackage(context: Context, pkg: String): Boolean {
        if (pkg.isBlank()) return true
        if (pkg == context.packageName) return true
        if (pkg in EMERGENCY_AND_CRITICAL_SYSTEM) return true
        if (pkg.endsWith(".dialer") || pkg.endsWith(".telecom") || pkg.contains("emergency")) return true
        return false
    }

    fun isProtectedSystemPackage(context: Context, pkg: String): Boolean {
        if (isCriticalSafetyPackage(context, pkg)) return true
        if (pkg in KNOWN_SYSTEM_UI_PACKAGES) return true
        if (isHomeLauncherPackage(context, pkg)) return true
        return false
    }

    fun hasActiveFullPhoneSession(sessions: List<SakinahActiveSessionEntity>, nowMillis: Long): Boolean =
        sessions.any { it.isActive && it.restrictionScope == SCOPE_FULL_PHONE && (it.endEpochMillis == null || it.endEpochMillis > nowMillis) }

    fun primaryActiveSession(sessions: List<SakinahActiveSessionEntity>, nowMillis: Long): SakinahActiveSessionEntity? {
        val live = sessions.filter { it.isActive && (it.endEpochMillis == null || it.endEpochMillis > nowMillis) }
        return live.sortedWith(
            compareByDescending<SakinahActiveSessionEntity> { it.restrictionScope == SCOPE_FULL_PHONE }
                .thenByDescending { it.mode == "STRICT" }
                .thenBy { it.endEpochMillis ?: Long.MAX_VALUE }
        ).firstOrNull()
    }

    /** Computes today's start-of-day epoch millis in the app's configured timezone. */
    fun startOfTodayMillis(nowMillis: Long, timeZoneId: String): Long {
        val zone = runCatching { ZoneId.of(timeZoneId) }.getOrDefault(ZoneId.systemDefault())
        val today: LocalDate = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
        return today.atStartOfDay(zone).toInstant().toEpochMilli()
    }

    /** Queries real foreground usage duration per package since 00:00 in [timeZoneId]. */
    fun queryTodayUsageMillis(context: Context, nowMillis: Long, timeZoneId: String): Map<String, Long> {
        if (!SakinahPermissionHelper.hasUsageStatsPermission(context)) return emptyMap()
        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager ?: return emptyMap()
        val start = startOfTodayMillis(nowMillis, timeZoneId)
        val totals = HashMap<String, Long>()
        val openSince = HashMap<String, Long>()

        val events = runCatching { usm.queryEvents(start, nowMillis) }.getOrNull()
        if (events != null) {
            val ev = UsageEvents.Event()
            while (events.hasNextEvent()) {
                events.getNextEvent(ev)
                val pkg = ev.packageName ?: continue
                val isForeground = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                    ev.eventType == UsageEvents.Event.ACTIVITY_RESUMED
                } else {
                    @Suppress("DEPRECATION")
                    ev.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND
                }
                val isBackground = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                    ev.eventType == UsageEvents.Event.ACTIVITY_PAUSED ||
                        ev.eventType == UsageEvents.Event.ACTIVITY_STOPPED
                } else {
                    @Suppress("DEPRECATION")
                    ev.eventType == UsageEvents.Event.MOVE_TO_BACKGROUND
                }
                if (isForeground) {
                    openSince[pkg] = ev.timeStamp
                } else if (isBackground) {
                    val started = openSince.remove(pkg) ?: continue
                    val delta = (ev.timeStamp - started).coerceAtLeast(0L)
                    totals[pkg] = (totals[pkg] ?: 0L) + delta
                }
            }
            openSince.forEach { (pkg, started) ->
                val delta = (nowMillis - started).coerceAtLeast(0L)
                totals[pkg] = (totals[pkg] ?: 0L) + delta
            }
        }
        return totals
    }

    /**
     * Resolves the effective enabled domain blocking rules for an active session.
     * If the session explicitly lists `blockedDomainsCsv`, those domains are intersected/matched
     * with the saved website rules (preserving per-domain `includeSubdomains` setting).
     * Otherwise, all globally enabled blocked websites apply when `enableWebsiteBlocking == true`.
     */
    fun resolveSessionDomainRules(
        session: SakinahActiveSessionEntity,
        allBlockedWebsites: List<SakinahBlockedWebsiteEntity>
    ): List<BlockedDomainRule> {
        if (!session.enableWebsiteBlocking) return emptyList()
        val enabledByDomain = allBlockedWebsites.filter { it.isEnabled }.associateBy { it.normalizedDomain }
        val explicitCsv = DomainBlockingEngine.parseCsv(session.blockedDomainsCsv)
        if (explicitCsv.isEmpty()) {
            return enabledByDomain.values.map {
                BlockedDomainRule(
                    normalizedDomain = it.normalizedDomain,
                    includeSubdomains = it.includeSubdomains,
                    isEnabled = true
                )
            }
        }
        return explicitCsv.map { domain ->
            val saved = enabledByDomain[domain]
            BlockedDomainRule(
                normalizedDomain = domain,
                includeSubdomains = saved?.includeSubdomains ?: true,
                isEnabled = true
            )
        }
    }

    /**
     * Evaluates whether a navigated browser host [browserHost] in [browserPkg] should be blocked.
     * Works independently of app blocking (websites-only, apps+websites, or full-phone+websites).
     */
    fun evaluateWebsite(
        browserPkg: String,
        browserHost: String,
        settings: AppSettingsEntity,
        activeSessions: List<SakinahActiveSessionEntity>,
        blockedWebsites: List<SakinahBlockedWebsiteEntity>,
        nowMillis: Long
    ): SakinahBlockDecision {
        if (!settings.sakinahEnabled) return SakinahBlockDecision(false)
        val phrase = settings.sakinahBlockPhrase.ifBlank { "هذا الموقع محظور أثناء جلسة سكينة" }
        val liveSessions = activeSessions.filter { it.isActive && (it.endEpochMillis == null || it.endEpochMillis > nowMillis) }

        for (sess in liveSessions) {
            if (!sess.enableWebsiteBlocking) continue
            val rules = resolveSessionDomainRules(sess, blockedWebsites)
            val matched = DomainBlockingEngine.findMatchingBlockedDomain(browserHost, rules)
            if (matched != null) {
                return SakinahBlockDecision(
                    shouldBlock = true,
                    title = sess.title.ifBlank { "موقع محظور في سكينة" },
                    message = "تم حظر الموقع ($matched) — ${sess.customMessage.ifBlank { phrase }}",
                    strict = sess.mode == "STRICT",
                    fullPhone = sess.restrictionScope == SCOPE_FULL_PHONE,
                    reasonType = "WEBSITE_BLOCK",
                    endEpochMillis = sess.endEpochMillis,
                    sessionId = sess.id,
                    blockedDomain = matched,
                    blockedPackage = browserPkg
                )
            }
        }
        return SakinahBlockDecision(false)
    }

    /**
     * Evaluates whether [foregroundPkg] should be blocked right now based on:
     * 1. Active FULL_PHONE sessions (blocks Home launcher + all non-safety apps except explicit allowlist)
     * 2. Active SELECTED_APPS sessions where `enableAppBlocking == true`
     *    (Sessions with `enableAppBlocking == false` and `enableWebsiteBlocking == true` do NOT block apps.)
     * 3. Active weekly schedules matching current minute-of-day & weekday
     * 4. Daily usage limits locked or reached today
     */
    fun evaluatePackage(
        foregroundPkg: String,
        settings: AppSettingsEntity,
        appLists: List<SakinahAppListEntity>,
        activeSessions: List<SakinahActiveSessionEntity>,
        schedules: List<SakinahScheduleEntity>,
        dailyLimits: List<SakinahDailyLimitEntity>,
        nowMillis: Long,
        timeZoneId: String,
        isLauncherOrHome: Boolean = false
    ): SakinahBlockDecision {
        if (!settings.sakinahEnabled) return SakinahBlockDecision(false)

        val generalBlocked = appLists.filter { it.listScope == "GENERAL_BLOCKED" && !it.isAllowed }.map { it.packageName }.toSet()
        val generalAllowed = appLists.filter { it.listScope == "GENERAL_ALLOWED" }.map { it.packageName }.toSet()
        val phrase = settings.sakinahBlockPhrase.ifBlank { "توقف قليلاً وركّز على ما ينفعك" }

        val liveSessions = activeSessions.filter { it.isActive && (it.endEpochMillis == null || it.endEpochMillis > nowMillis) }

        // 1a. Priority check: active FULL_PHONE sessions restrict Home + every ordinary app
        val fullPhoneSessions = liveSessions.filter { it.restrictionScope == SCOPE_FULL_PHONE }
        for (sess in fullPhoneSessions) {
            if (foregroundPkg in KNOWN_SYSTEM_UI_PACKAGES) continue
            val allowed = csvSet(sess.allowedPackagesCsv) + generalAllowed
            if (!isLauncherOrHome && foregroundPkg in allowed) continue
            return SakinahBlockDecision(
                shouldBlock = true,
                title = sess.title.ifBlank { "قفل سكينة الكامل" },
                message = sess.customMessage.ifBlank { phrase },
                strict = sess.mode == "STRICT",
                fullPhone = true,
                reasonType = sess.sourceType,
                endEpochMillis = sess.endEpochMillis,
                sessionId = sess.id,
                blockedPackage = foregroundPkg
            )
        }

        // System launcher is not blocked outside FULL_PHONE mode
        if (isLauncherOrHome || foregroundPkg in KNOWN_SYSTEM_UI_PACKAGES) {
            return SakinahBlockDecision(false)
        }

        // 1b. Active SELECTED_APPS sessions with app blocking enabled
        for (sess in liveSessions.filter { it.restrictionScope != SCOPE_FULL_PHONE && it.enableAppBlocking }) {
            val allowed = csvSet(sess.allowedPackagesCsv) + generalAllowed
            if (foregroundPkg in allowed) continue
            val blocked = csvSet(sess.blockedPackagesCsv).ifEmpty { generalBlocked }
            if (foregroundPkg in blocked) {
                return SakinahBlockDecision(
                    shouldBlock = true,
                    title = sess.title,
                    message = sess.customMessage.ifBlank { phrase },
                    strict = sess.mode == "STRICT",
                    fullPhone = false,
                    reasonType = sess.sourceType,
                    endEpochMillis = sess.endEpochMillis,
                    sessionId = sess.id,
                    blockedPackage = foregroundPkg
                )
            }
        }

        // 2. Scheduled sessions active at current local time
        val zone = runCatching { ZoneId.of(timeZoneId) }.getOrDefault(ZoneId.systemDefault())
        val zonedNow = Instant.ofEpochMilli(nowMillis).atZone(zone)
        val todayIso = zonedNow.toLocalDate().toString()
        val weekday = zonedNow.dayOfWeek.value.toString()
        val minutesOfDay = zonedNow.hour * 60 + zonedNow.minute

        val activeSched = schedules.firstOrNull { s ->
            SakinahScheduleAlarmManager.currentActiveWindow(s, nowMillis, timeZoneId) != null
        }
        if (activeSched != null && foregroundPkg !in generalAllowed && foregroundPkg in generalBlocked) {
            return SakinahBlockDecision(
                shouldBlock = true,
                title = activeSched.title,
                message = phrase,
                strict = activeSched.mode == "STRICT",
                reasonType = "SCHEDULED",
                blockedPackage = foregroundPkg
            )
        }

        // 3. Daily limits reached or locked today
        val pkgLimit = dailyLimits.firstOrNull {
            it.isEnabled && it.targetKey == foregroundPkg && (it.isLockedToday || it.usedMinutesToday >= it.limitMinutes)
        }
        if (pkgLimit != null && !pkgLimit.isExceptionAllowed) {
            return SakinahBlockDecision(
                shouldBlock = true,
                title = "انتهى الحد اليومي: ${pkgLimit.displayLabel}",
                message = "بلغت الحد اليومي (${pkgLimit.limitMinutes} دقيقة). يُعاد فتح التطبيق تلقائياً عند الساعة 00:00.",
                strict = true,
                reasonType = "DAILY_LIMIT",
                blockedPackage = foregroundPkg
            )
        }

        val generalLimit = dailyLimits.firstOrNull {
            it.isEnabled && it.targetKey == "GENERAL_PHONE" && (it.isLockedToday || it.usedMinutesToday >= it.limitMinutes)
        }
        if (generalLimit != null && foregroundPkg !in generalAllowed) {
            return SakinahBlockDecision(
                shouldBlock = true,
                title = "انتهى الحد اليومي العام",
                message = "بلغت حد الاستخدام اليومي (${generalLimit.limitMinutes} دقيقة).",
                strict = true,
                reasonType = "DAILY_LIMIT",
                blockedPackage = foregroundPkg
            )
        }

        return SakinahBlockDecision(false)
    }

    /**
     * Pure Single Visible Application Policy evaluator.
     *
     * Rules:
     * - Only inspects visible application windows (`windowType == 1` i.e. TYPE_APPLICATION).
     *   Background processes, IME keyboards (`TYPE_INPUT_METHOD`), SystemUI, permission dialogs,
     *   package installer, dialer/telecom/emergency, Settings recovery, and MAWAQEET itself are excluded.
     * - Two distinct third-party visible application windows simultaneously ALWAYS trigger a
     *   violation (`SIMULTANEOUS_WINDOW_VIOLATION`), even when BOTH apps are individually allowed!
     * - When a single non-MAWAQEET third-party window is visible during an active FULL_PHONE session:
     *   - If it matches `primary.activeAuthorizedPackage` (user selected it from «التطبيقات المسموح بها»)
     *     AND it is allowed, internal activity transitions inside that same package are permitted.
     *   - Otherwise (opened directly from launcher or unauthorized app), redirect to Sakinah so the
     *     user must explicitly choose an allowed app from «التطبيقات المسموح بها».
     */
    fun evaluateSingleVisibleAppPolicy(
        windows: List<InteractiveWindowDescriptor>,
        mawaqeetPackage: String,
        primarySession: SakinahActiveSessionEntity,
        generalAllowed: Set<String>,
        phrase: String,
        isLaunchTransition: Boolean = false
    ): SakinahBlockDecision? {
        val visibleThirdParty = windows.filter {
            it.packageName.isNotBlank() &&
                it.packageName != mawaqeetPackage &&
                !it.isCriticalSafety &&
                it.packageName !in KNOWN_SYSTEM_UI_PACKAGES &&
                it.windowType == 1 // AccessibilityWindowInfo.TYPE_APPLICATION
        }
        if (visibleThirdParty.isEmpty()) return null

        val distinctVisiblePkgs = visibleThirdParty.map { it.packageName }.distinct()
        val effectiveAllowed = csvSet(primarySession.allowedPackagesCsv) + generalAllowed
        val authorizedPkg = primarySession.activeAuthorizedPackage?.takeIf { it.isNotBlank() }

        // Check for any PiP window first (always simultaneous distraction during lock)
        val pipWin = visibleThirdParty.firstOrNull { it.isInPictureInPicture }
        if (pipWin != null) {
            return SakinahBlockDecision(
                shouldBlock = true,
                title = primarySession.title.ifBlank { "جلسة سكينة نشطة" },
                message = "تم رصد نافذة مصغّرة (صورة داخل صورة) مخالفة لسياسة التطبيق الواحد المرئي.",
                strict = primarySession.mode == "STRICT",
                fullPhone = primarySession.restrictionScope == SCOPE_FULL_PHONE,
                reasonType = "PIP_BLOCK",
                endEpochMillis = primarySession.endEpochMillis,
                sessionId = primarySession.id,
                blockedPackage = pipWin.packageName
            )
        }

        // Case 1: Two or more distinct visible non-system apps simultaneously (e.g. split-screen / floating pop-up)
        // Even if BOTH are individually in the allowed list, simultaneous visibility is a violation!
        val nonHomeDistinct = visibleThirdParty.filter { !it.isHomeLauncher }.map { it.packageName }.distinct()
        if (nonHomeDistinct.size > 1) {
            val offender = nonHomeDistinct.firstOrNull { it != authorizedPkg } ?: nonHomeDistinct.first()
            return SakinahBlockDecision(
                shouldBlock = true,
                title = primarySession.title.ifBlank { "جلسة سكينة نشطة" },
                message = "تسمح سكينة بتطبيق مرئي واحد فقط في كل مرة. تم رصد تطبيقين ظاهرين معاً.",
                strict = primarySession.mode == "STRICT",
                fullPhone = primarySession.restrictionScope == SCOPE_FULL_PHONE,
                reasonType = "MULTI_WINDOW_BLOCK",
                endEpochMillis = primarySession.endEpochMillis,
                sessionId = primarySession.id,
                blockedPackage = offender
            )
        }

        // Case 2: MAWAQEET is visible alongside another non-home app window (split-screen / floating overlay over Sakinah)
        // Exempt ONLY during the brief handoff immediately after the user explicitly opens an authorized allowed app.
        val mawaqeetVisible = windows.any { it.packageName == mawaqeetPackage && it.windowType == 1 }
        if (mawaqeetVisible && nonHomeDistinct.isNotEmpty()) {
            val offender = nonHomeDistinct.first()
            val isAuthorizedHandoff = isLaunchTransition &&
                offender == authorizedPkg &&
                offender in effectiveAllowed
            val isAllowedInSelectedScope = isLaunchTransition &&
                primarySession.restrictionScope != SCOPE_FULL_PHONE &&
                offender in effectiveAllowed
            if (!isAuthorizedHandoff && !isAllowedInSelectedScope) {
                return SakinahBlockDecision(
                    shouldBlock = true,
                    title = primarySession.title.ifBlank { "جلسة سكينة نشطة" },
                    message = "تم رصد نافذة أخرى ظاهرة بجانب سكينة.",
                    strict = primarySession.mode == "STRICT",
                    fullPhone = primarySession.restrictionScope == SCOPE_FULL_PHONE,
                    reasonType = "SPLIT_SCREEN_BYPASS",
                    endEpochMillis = primarySession.endEpochMillis,
                    sessionId = primarySession.id,
                    blockedPackage = offender
                )
            }
        }

        // Case 3: Exactly one non-home visible app (or home launcher) in FULL_PHONE mode
        if (primarySession.restrictionScope == SCOPE_FULL_PHONE) {
            val single = distinctVisiblePkgs.first()
            val singleWin = visibleThirdParty.first { it.packageName == single }
            if (singleWin.isHomeLauncher) {
                return SakinahBlockDecision(
                    shouldBlock = true,
                    title = primarySession.title.ifBlank { "جلسة سكينة نشطة" },
                    message = primarySession.customMessage.ifBlank { phrase },
                    strict = primarySession.mode == "STRICT",
                    fullPhone = true,
                    reasonType = "FULL_PHONE_HOME",
                    endEpochMillis = primarySession.endEpochMillis,
                    sessionId = primarySession.id,
                    blockedPackage = single
                )
            }
            // Allow all normal internal activities inside the currently selected single authorized app
            if (single == authorizedPkg && single in effectiveAllowed) {
                return null
            }
            // Otherwise redirect to Sakinah so the user selects from «التطبيقات المسموح بها»
            return SakinahBlockDecision(
                shouldBlock = true,
                title = primarySession.title.ifBlank { "جلسة سكينة نشطة" },
                message = primarySession.customMessage.ifBlank { phrase },
                strict = primarySession.mode == "STRICT",
                fullPhone = true,
                reasonType = if (single in effectiveAllowed) "REQUIRES_AUTHORIZATION" else primarySession.sourceType,
                endEpochMillis = primarySession.endEpochMillis,
                sessionId = primarySession.id,
                blockedPackage = single
            )
        }

        return null
    }

    /**
     * Evaluates ALL visible interactive windows simultaneously so that split-screen,
     * freeform pop-up windows, Picture-in-Picture (PiP), and floating overlays cannot
     * bypass blocking even while SakinahBlockActivity is visible in another pane.
     *
     * Returns the first violating window and its decision, prioritizing PiP/pop-up
     * and non-critical application windows.
     */
    fun evaluateInteractiveWindows(
        windows: List<InteractiveWindowDescriptor>,
        mawaqeetPackage: String,
        settings: AppSettingsEntity,
        appLists: List<SakinahAppListEntity>,
        activeSessions: List<SakinahActiveSessionEntity>,
        schedules: List<SakinahScheduleEntity>,
        dailyLimits: List<SakinahDailyLimitEntity>,
        nowMillis: Long,
        timeZoneId: String,
        isLaunchTransition: Boolean = false
    ): SakinahBlockDecision {
        if (!settings.sakinahEnabled) return SakinahBlockDecision(false)

        val liveSessions = activeSessions.filter { it.isActive && (it.endEpochMillis == null || it.endEpochMillis > nowMillis) }
        val generalAllowed = appLists.filter { it.listScope == "GENERAL_ALLOWED" }.map { it.packageName }.toSet()
        val phrase = settings.sakinahBlockPhrase.ifBlank { "توقف قليلاً وركّز على ما ينفعك" }
        val primary = primaryActiveSession(liveSessions, nowMillis)

        // Single Visible Application Policy check first when enabled during an active session
        if (settings.sakinahSingleAppPolicyEnabled && primary != null) {
            val singlePolicyDecision = evaluateSingleVisibleAppPolicy(
                windows = windows,
                mawaqeetPackage = mawaqeetPackage,
                primarySession = primary,
                generalAllowed = generalAllowed,
                phrase = phrase,
                isLaunchTransition = isLaunchTransition
            )
            if (singlePolicyDecision != null) return singlePolicyDecision
        }

        // Check every visible application window — never skip just because MAWAQEET is also visible!
        val ordered = windows
            .filter {
                it.packageName.isNotBlank() &&
                    it.packageName != mawaqeetPackage &&
                    !it.isCriticalSafety &&
                    it.packageName !in KNOWN_SYSTEM_UI_PACKAGES &&
                    it.windowType == 1 // AccessibilityWindowInfo.TYPE_APPLICATION
            }
            .sortedWith(
                compareByDescending<InteractiveWindowDescriptor> { it.isInPictureInPicture }
                    .thenByDescending { it.isFocused }
                    .thenByDescending { it.isActive }
            )

        for (win in ordered) {
            // Respect explicit single authorized visible app during FULL_PHONE session
            if (settings.sakinahSingleAppPolicyEnabled &&
                primary != null &&
                primary.restrictionScope == SCOPE_FULL_PHONE &&
                win.packageName == primary.activeAuthorizedPackage &&
                ordered.size == 1 &&
                !win.isInPictureInPicture
            ) {
                continue
            }
            val decision = evaluatePackage(
                foregroundPkg = win.packageName,
                settings = settings,
                appLists = appLists,
                activeSessions = activeSessions,
                schedules = schedules,
                dailyLimits = dailyLimits,
                nowMillis = nowMillis,
                timeZoneId = timeZoneId,
                isLauncherOrHome = win.isHomeLauncher
            )
            if (decision.shouldBlock) {
                val bypassTag = when {
                    win.isInPictureInPicture -> "PIP_BLOCK"
                    windows.count { it.windowType == 1 && it.packageName != mawaqeetPackage && !it.isCriticalSafety && it.packageName !in KNOWN_SYSTEM_UI_PACKAGES && !it.isHomeLauncher } > 1 -> "MULTI_WINDOW_BLOCK"
                    windows.any { it.packageName == mawaqeetPackage && it.windowType == 1 } && !win.isHomeLauncher -> "SPLIT_SCREEN_BYPASS"
                    else -> decision.reasonType
                }
                return decision.copy(
                    reasonType = bypassTag,
                    blockedPackage = win.packageName
                )
            }
        }
        return SakinahBlockDecision(false)
    }

    /** Refreshes stored daily usage minutes from UsageStatsManager and resets at 00:00 local time. */
    suspend fun syncDailyLimitsWithUsageStats(context: Context, db: MawaqeetDatabase, timeZoneId: String) {
        val now = System.currentTimeMillis()
        val today = MawaqeetRepository.todayIso(timeZoneId)
        val sakinahDao = db.sakinahDao()
        sakinahDao.resetDailyLimitsForNewDay(today)

        val limits = sakinahDao.observeDailyLimits().first()
        if (limits.isEmpty()) return
        val usageMap = queryTodayUsageMillis(context, now, timeZoneId)
        if (usageMap.isEmpty()) return

        val totalPhoneMinutes = (usageMap.values.sum() / 60_000L).toInt()
        limits.forEach { limit ->
            val usedMins = if (limit.targetKey == "GENERAL_PHONE") {
                totalPhoneMinutes
            } else {
                ((usageMap[limit.targetKey] ?: 0L) / 60_000L).toInt()
            }
            val lockedNow = limit.isEnabled && (limit.isLockedToday || usedMins >= limit.limitMinutes)
            if (usedMins != limit.usedMinutesToday || lockedNow != limit.isLockedToday || limit.lastResetDateIso != today) {
                sakinahDao.upsertDailyLimit(
                    limit.copy(
                        usedMinutesToday = usedMins,
                        isLockedToday = lockedNow,
                        lastResetDateIso = today
                    )
                )
            }
        }
    }

    /**
     * Anti-loop launch cooldown.
     * Crucially: does NOT suppress enforcement merely because SakinahBlockActivity is
     * visible in a split-screen pane when a different blocked package or multi-window
     * bypass is detected.
     */
    fun shouldLaunchBlockScreen(
        targetPkg: String,
        lastBlockedPkg: String,
        lastLaunchedAtMs: Long,
        blockScreenCurrentlyVisible: Boolean,
        isMultiWindowBypass: Boolean = false,
        nowMs: Long
    ): Boolean {
        if (isMultiWindowBypass) {
            return nowMs - lastLaunchedAtMs >= 250L
        }
        val cooldownMs = when {
            blockScreenCurrentlyVisible && targetPkg == lastBlockedPkg -> 600L
            targetPkg == lastBlockedPkg -> 800L
            else -> 220L
        }
        return nowMs - lastLaunchedAtMs >= cooldownMs
    }

    private fun csvSet(csv: String): Set<String> =
        csv.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
}
