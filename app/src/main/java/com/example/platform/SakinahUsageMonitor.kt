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
import kotlin.math.*

data class SakinahBlockDecision(
    val shouldBlock: Boolean,
    val title: String = "",
    val message: String = "",
    val strict: Boolean = false,
    val fullPhone: Boolean = false,
    val reasonType: String = "",
    val endEpochMillis: Long? = null,
    val sessionId: Long = 0L
)

/**
 * Pure + Android-integrated evaluation engine for Sakinah:
 * - Supports both SELECTED_APPS and FULL_PHONE (Keep-Me-Out-style) restriction scopes
 * - Reads real daily foreground usage from UsageStatsManager (when permission is granted)
 * - Unions blocked packages across active immediate sessions, scheduled sessions, geofences, and daily limits
 * - NEVER blocks emergency calling, emergency services, critical OS permission/recovery flows,
 *   Accessibility recovery, or MAWAQEET itself.
 * - During FULL_PHONE sessions, Home launcher & ordinary non-essential apps are flagged for restriction.
 */
object SakinahUsageMonitor {

    const val SCOPE_SELECTED_APPS = "SELECTED_APPS"
    const val SCOPE_FULL_PHONE = "FULL_PHONE"

    /** Packages that must NEVER be blocked under any circumstance (safety & OS integrity). */
    private val EMERGENCY_AND_CRITICAL_SYSTEM = setOf(
        "com.android.settings",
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
        // Also recognize multiple launchers (e.g. OEM + default)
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

    /**
     * Legacy helper kept for callers/tests checking protected packages in SELECTED_APPS mode.
     * For FULL_PHONE sessions, callers should use [isCriticalSafetyPackage] so Home launcher
     * transitions trigger the Sakinah restriction screen.
     */
    fun isProtectedSystemPackage(context: Context, pkg: String): Boolean {
        if (isCriticalSafetyPackage(context, pkg)) return true
        if (pkg in KNOWN_SYSTEM_UI_PACKAGES) return true
        if (isHomeLauncherPackage(context, pkg)) return true
        return false
    }

    /** True if any active unexpired session uses FULL_PHONE restriction scope. */
    fun hasActiveFullPhoneSession(sessions: List<SakinahActiveSessionEntity>, nowMillis: Long): Boolean =
        sessions.any { it.isActive && it.restrictionScope == SCOPE_FULL_PHONE && (it.endEpochMillis == null || it.endEpochMillis > nowMillis) }

    /** Returns the highest-priority currently live session (preferring FULL_PHONE + STRICT). */
    fun primaryActiveSession(sessions: List<SakinahActiveSessionEntity>, nowMillis: Long): SakinahActiveSessionEntity? {
        val live = sessions.filter { it.isActive && (it.endEpochMillis == null || it.endEpochMillis > nowMillis) }
        return live.sortedWith(
            compareByDescending<SakinahActiveSessionEntity> { it.restrictionScope == SCOPE_FULL_PHONE }
                .thenByDescending { it.mode == "STRICT" }
                .thenBy { it.endEpochMillis ?: Long.MAX_VALUE }
        ).firstOrNull()
    }

    /** Haversine distance in meters between two WGS-84 coordinates. */
    fun distanceMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6_371_008.8
        val p1 = Math.toRadians(lat1)
        val p2 = Math.toRadians(lat2)
        val dp = Math.toRadians(lat2 - lat1)
        val dl = Math.toRadians(lon2 - lon1)
        val a = (sin(dp / 2.0).pow(2) + cos(p1) * cos(p2) * sin(dl / 2.0).pow(2)).coerceIn(0.0, 1.0)
        return r * 2.0 * atan2(sqrt(a), sqrt(1.0 - a))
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
                when (ev.eventType) {
                    UsageEvents.Event.ACTIVITY_RESUMED -> openSince[pkg] = ev.timeStamp
                    UsageEvents.Event.ACTIVITY_PAUSED, UsageEvents.Event.ACTIVITY_STOPPED -> {
                        val started = openSince.remove(pkg) ?: continue
                        val delta = (ev.timeStamp - started).coerceAtLeast(0L)
                        totals[pkg] = (totals[pkg] ?: 0L) + delta
                    }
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
     * Evaluates whether [foregroundPkg] should be blocked right now based on:
     * 1. Active FULL_PHONE sessions (blocks Home launcher + all non-safety apps except explicit allowlist)
     * 2. Active SELECTED_APPS sessions (immediate, scheduled, geofence extensions)
     * 3. Active weekly schedules matching current minute-of-day & weekday
     * 4. Active geofences where lastConfirmedInside == true (union of overlapping lists)
     * 5. Daily usage limits locked or reached today
     */
    fun evaluatePackage(
        foregroundPkg: String,
        settings: AppSettingsEntity,
        appLists: List<SakinahAppListEntity>,
        activeSessions: List<SakinahActiveSessionEntity>,
        schedules: List<SakinahScheduleEntity>,
        geofences: List<SakinahGeofenceEntity>,
        dailyLimits: List<SakinahDailyLimitEntity>,
        nowMillis: Long,
        timeZoneId: String,
        isLauncherOrHome: Boolean = false
    ): SakinahBlockDecision {
        if (!settings.sakinahEnabled) return SakinahBlockDecision(false)

        val generalBlocked = appLists.filter { it.listScope == "GENERAL_BLOCKED" }.map { it.packageName }.toSet()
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
                sessionId = sess.id
            )
        }

        // System launcher is not blocked outside FULL_PHONE mode
        if (isLauncherOrHome || foregroundPkg in KNOWN_SYSTEM_UI_PACKAGES) {
            return SakinahBlockDecision(false)
        }

        // 1b. Active SELECTED_APPS sessions
        for (sess in liveSessions.filter { it.restrictionScope != SCOPE_FULL_PHONE }) {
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
                    sessionId = sess.id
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
            !s.isPaused &&
                s.skippedDateIso != todayIso &&
                weekday in csvSet(s.weekdaysCsv) &&
                minutesOfDay in s.startMinutesOfDay until s.endMinutesOfDay
        }
        if (activeSched != null && foregroundPkg !in generalAllowed && foregroundPkg in generalBlocked) {
            return SakinahBlockDecision(
                shouldBlock = true,
                title = activeSched.title,
                message = phrase,
                strict = activeSched.mode == "STRICT",
                reasonType = "SCHEDULED"
            )
        }

        // 3. Overlapping active Geofences (UNION of blocked lists)
        val insideGeofences = geofences.filter { it.isEnabled && it.lastConfirmedInside }
        if (insideGeofences.isNotEmpty()) {
            val unionAllowed = insideGeofences.flatMap { csvSet(it.allowedPackagesCsv) }.toSet() + generalAllowed
            val unionBlocked = insideGeofences.flatMap { csvSet(it.blockedPackagesCsv).ifEmpty { generalBlocked } }.toSet()
            if (foregroundPkg !in unionAllowed && foregroundPkg in unionBlocked) {
                val first = insideGeofences.first()
                return SakinahBlockDecision(
                    shouldBlock = true,
                    title = "نطاق: ${first.name}",
                    message = phrase,
                    strict = insideGeofences.any { it.mode == "STRICT" },
                    reasonType = "GEOFENCE"
                )
            }
        }

        // 4. Daily limits reached or locked today
        val pkgLimit = dailyLimits.firstOrNull {
            it.isEnabled && it.targetKey == foregroundPkg && (it.isLockedToday || it.usedMinutesToday >= it.limitMinutes)
        }
        if (pkgLimit != null && !pkgLimit.isExceptionAllowed) {
            return SakinahBlockDecision(
                shouldBlock = true,
                title = "انتهى الحد اليومي: ${pkgLimit.displayLabel}",
                message = "بلغت الحد اليومي (${pkgLimit.limitMinutes} دقيقة). يُعاد فتح التطبيق تلقائياً عند الساعة 00:00.",
                strict = true,
                reasonType = "DAILY_LIMIT"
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
                reasonType = "DAILY_LIMIT"
            )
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

    /** Computes remaining anti-loop launch cooldown: shorter when switching to a different app. */
    fun shouldLaunchBlockScreen(
        targetPkg: String,
        lastBlockedPkg: String,
        lastLaunchedAtMs: Long,
        blockScreenCurrentlyVisible: Boolean,
        nowMs: Long
    ): Boolean {
        if (blockScreenCurrentlyVisible && nowMs - lastLaunchedAtMs < 600L) return false
        val cooldownMs = if (targetPkg == lastBlockedPkg) 1_100L else 350L
        return nowMs - lastLaunchedAtMs >= cooldownMs
    }

    private fun csvSet(csv: String): Set<String> =
        csv.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
}
