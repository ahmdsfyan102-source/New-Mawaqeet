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
    val reasonType: String = ""
)

/**
 * Pure + Android-integrated evaluation engine for Sakinah:
 * - Reads real daily foreground usage from UsageStatsManager (when permission is granted)
 * - Unions blocked packages across active immediate sessions, scheduled sessions, geofences, and daily limits
 * - Never blocks system settings, package installer, dialer, emergency, launchers, or MAWAQEET itself
 */
object SakinahUsageMonitor {

    private val NEVER_BLOCK_EXACT = setOf(
        "com.android.settings",
        "com.android.packageinstaller",
        "com.google.android.packageinstaller",
        "com.android.permissioncontroller",
        "com.google.android.permissioncontroller",
        "com.android.systemui",
        "com.android.emergency",
        "com.android.phone",
        "com.android.dialer",
        "com.google.android.dialer"
    )

    fun isProtectedSystemPackage(context: Context, pkg: String): Boolean {
        if (pkg.isBlank()) return true
        if (pkg == context.packageName) return true
        if (pkg in NEVER_BLOCK_EXACT) return true
        val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val launcherPkg = runCatching {
            context.packageManager.resolveActivity(homeIntent, 0)?.activityInfo?.packageName
        }.getOrNull()
        if (pkg == launcherPkg) return true
        return false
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
            // Account for currently foreground app still open
            openSince.forEach { (pkg, started) ->
                val delta = (nowMillis - started).coerceAtLeast(0L)
                totals[pkg] = (totals[pkg] ?: 0L) + delta
            }
        }
        return totals
    }

    /**
     * Evaluates whether [foregroundPkg] should be blocked right now based on:
     * 1. Active sessions (immediate/scheduled/geofence)
     * 2. Active weekly schedules matching current minute-of-day & weekday
     * 3. Active geofences where lastConfirmedInside == true (union of overlapping lists)
     * 4. Daily usage limits locked or reached today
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
        timeZoneId: String
    ): SakinahBlockDecision {
        if (!settings.sakinahEnabled) return SakinahBlockDecision(false)

        val generalBlocked = appLists.filter { it.listScope == "GENERAL_BLOCKED" }.map { it.packageName }.toSet()
        val generalAllowed = appLists.filter { it.listScope == "GENERAL_ALLOWED" }.map { it.packageName }.toSet()
        val phrase = settings.sakinahBlockPhrase.ifBlank { "توقف قليلاً وركّز على ما ينفعك" }

        // 1. Active sessions (immediate, scheduled, geofence extensions)
        val liveSessions = activeSessions.filter { it.isActive && (it.endEpochMillis == null || it.endEpochMillis > nowMillis) }
        for (sess in liveSessions) {
            val allowed = csvSet(sess.allowedPackagesCsv) + generalAllowed
            if (foregroundPkg in allowed) continue
            val blocked = csvSet(sess.blockedPackagesCsv).ifEmpty { generalBlocked }
            if (foregroundPkg in blocked) {
                return SakinahBlockDecision(
                    shouldBlock = true,
                    title = sess.title,
                    message = sess.customMessage.ifBlank { phrase },
                    strict = sess.mode == "STRICT",
                    reasonType = sess.sourceType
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

    private fun csvSet(csv: String): Set<String> =
        csv.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
}
