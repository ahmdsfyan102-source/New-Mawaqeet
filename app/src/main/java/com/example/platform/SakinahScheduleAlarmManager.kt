package com.example.platform

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.example.data.local.MawaqeetDatabase
import com.example.data.local.SakinahScheduleEntity
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.flow.first

/**
 * Exact AlarmManager scheduler for Sakinah Scheduled Locks.
 *
 * Guarantees:
 * - Supports start time, end time (including overnight ranges), and optional advance notification.
 * - Executes automatically without confirmation when the start alarm fires.
 * - Respects repeatEnabled + weekdaysCsv + skippedDateIso.
 * - Compatible with API 26+ (uses setExactAndAllowWhileIdle when permitted; falls back gracefully
 *   to setAndAllowWhileIdle on API 31+ if exact-alarm privilege is revoked).
 * - Never relies on in-memory timers.
 */
object SakinahScheduleAlarmManager {
    private const val TAG = "SakinahScheduleAlarm"
    const val ACTION_SCHEDULE_START = "com.mawaqeet.app.ACTION_SAKINAH_SCHEDULE_START"
    const val ACTION_SCHEDULE_END = "com.mawaqeet.app.ACTION_SAKINAH_SCHEDULE_END"
    const val ACTION_SCHEDULE_ADVANCE = "com.mawaqeet.app.ACTION_SAKINAH_SCHEDULE_ADVANCE"
    const val EXTRA_SCHEDULE_ID = "extra_schedule_id"
    const val EXTRA_END_EPOCH_MS = "extra_end_epoch_ms"
    const val EXTRA_OCCURRENCE_DATE = "extra_occurrence_date"

    private const val REQ_START_BASE = 97_000_000
    private const val REQ_END_BASE = 97_200_000
    private const val REQ_ADVANCE_BASE = 97_400_000

    fun startReqCode(id: Long): Int = REQ_START_BASE + (id.toInt() and 0xFFFF)
    fun endReqCode(id: Long): Int = REQ_END_BASE + (id.toInt() and 0xFFFF)
    fun advanceReqCode(id: Long): Int = REQ_ADVANCE_BASE + (id.toInt() and 0xFFFF)

    data class ScheduleWindow(
        val occurrenceDateIso: String,
        val startEpochMs: Long,
        val endEpochMs: Long
    )

    /** Pure duration calculator handling normal and overnight schedules. */
    fun durationMinutes(startMinutesOfDay: Int, endMinutesOfDay: Int): Int {
        val diff = endMinutesOfDay - startMinutesOfDay
        return when {
            diff > 0 -> diff
            diff < 0 -> diff + 1440
            else -> 1440
        }
    }

    /** Returns the active window if [nowMillis] is currently inside [schedule]. */
    fun currentActiveWindow(
        schedule: SakinahScheduleEntity,
        nowMillis: Long,
        timeZoneId: String
    ): ScheduleWindow? {
        if (schedule.isPaused) return null
        val zone = runCatching { ZoneId.of(timeZoneId) }.getOrDefault(ZoneId.systemDefault())
        val zonedNow = Instant.ofEpochMilli(nowMillis).atZone(zone)
        val allowedDays = parseWeekdays(schedule.weekdaysCsv)
        val durMin = durationMinutes(schedule.startMinutesOfDay, schedule.endMinutesOfDay)

        for (dayOffset in listOf(0L, -1L)) {
            val date = zonedNow.toLocalDate().plusDays(dayOffset)
            if (schedule.skippedDateIso == date.toString()) continue
            if (schedule.repeatEnabled && date.dayOfWeek.value !in allowedDays) continue
            val startZdt = ZonedDateTime.of(
                date,
                LocalTime.of(schedule.startMinutesOfDay / 60, schedule.startMinutesOfDay % 60),
                zone
            )
            val endZdt = startZdt.plusMinutes(durMin.toLong())
            val startMs = startZdt.toInstant().toEpochMilli()
            val endMs = endZdt.toInstant().toEpochMilli()
            if (nowMillis in startMs until endMs) {
                return ScheduleWindow(date.toString(), startMs, endMs)
            }
        }
        return null
    }

    /** Computes the next future start window strictly after [nowMillis]. */
    fun computeNextStartWindow(
        schedule: SakinahScheduleEntity,
        nowMillis: Long,
        timeZoneId: String
    ): ScheduleWindow? {
        if (schedule.isPaused) return null
        val zone = runCatching { ZoneId.of(timeZoneId) }.getOrDefault(ZoneId.systemDefault())
        val zonedNow = Instant.ofEpochMilli(nowMillis).atZone(zone)
        val allowedDays = parseWeekdays(schedule.weekdaysCsv)
        val durMin = durationMinutes(schedule.startMinutesOfDay, schedule.endMinutesOfDay)

        val maxDaysAhead = if (schedule.repeatEnabled) 8 else 2
        for (dayOffset in 0..maxDaysAhead) {
            val date: LocalDate = zonedNow.toLocalDate().plusDays(dayOffset.toLong())
            if (schedule.skippedDateIso == date.toString()) continue
            if (schedule.repeatEnabled && date.dayOfWeek.value !in allowedDays) continue
            val startZdt = ZonedDateTime.of(
                date,
                LocalTime.of(schedule.startMinutesOfDay / 60, schedule.startMinutesOfDay % 60),
                zone
            )
            val startMs = startZdt.toInstant().toEpochMilli()
            if (startMs > nowMillis) {
                val endMs = startZdt.plusMinutes(durMin.toLong()).toInstant().toEpochMilli()
                return ScheduleWindow(date.toString(), startMs, endMs)
            }
        }
        return null
    }

    /** Computes the next future advance-notification timestamp if configured. */
    fun computeNextAdvanceTrigger(
        schedule: SakinahScheduleEntity,
        nowMillis: Long,
        timeZoneId: String
    ): Pair<ScheduleWindow, Long>? {
        val advMin = schedule.advanceNotifyMinutes
        if (advMin <= 0 || schedule.isPaused) return null
        val zone = runCatching { ZoneId.of(timeZoneId) }.getOrDefault(ZoneId.systemDefault())
        val zonedNow = Instant.ofEpochMilli(nowMillis).atZone(zone)
        val allowedDays = parseWeekdays(schedule.weekdaysCsv)
        val durMin = durationMinutes(schedule.startMinutesOfDay, schedule.endMinutesOfDay)

        val maxDaysAhead = if (schedule.repeatEnabled) 8 else 2
        for (dayOffset in 0..maxDaysAhead) {
            val date = zonedNow.toLocalDate().plusDays(dayOffset.toLong())
            if (schedule.skippedDateIso == date.toString()) continue
            if (schedule.repeatEnabled && date.dayOfWeek.value !in allowedDays) continue
            val startZdt = ZonedDateTime.of(
                date,
                LocalTime.of(schedule.startMinutesOfDay / 60, schedule.startMinutesOfDay % 60),
                zone
            )
            val advMs = startZdt.minusMinutes(advMin.toLong()).toInstant().toEpochMilli()
            if (advMs > nowMillis) {
                val startMs = startZdt.toInstant().toEpochMilli()
                val endMs = startZdt.plusMinutes(durMin.toLong()).toInstant().toEpochMilli()
                return ScheduleWindow(date.toString(), startMs, endMs) to advMs
            }
        }
        return null
    }

    fun scheduleOne(
        context: Context,
        schedule: SakinahScheduleEntity,
        timeZoneId: String,
        nowMillis: Long = System.currentTimeMillis()
    ) {
        // Replacing the next start/advance alarms must NOT cancel an active session's end alarm.
        // The receiver schedules the end alarm immediately before scheduling the next recurrence.
        cancelFutureAlarms(context, schedule.id)
        if (schedule.isPaused) return
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return

        val nextWindow = computeNextStartWindow(schedule, nowMillis, timeZoneId)
        if (nextWindow != null) {
            val startIntent = Intent(context, SakinahScheduleReceiver::class.java).apply {
                action = ACTION_SCHEDULE_START
                putExtra(EXTRA_SCHEDULE_ID, schedule.id)
                putExtra(EXTRA_END_EPOCH_MS, nextWindow.endEpochMs)
                putExtra(EXTRA_OCCURRENCE_DATE, nextWindow.occurrenceDateIso)
            }
            setBestAlarm(am, nextWindow.startEpochMs, broadcastPi(context, startReqCode(schedule.id), startIntent))
        }

        val nextAdv = computeNextAdvanceTrigger(schedule, nowMillis, timeZoneId)
        if (nextAdv != null) {
            val (win, advMs) = nextAdv
            val advIntent = Intent(context, SakinahScheduleReceiver::class.java).apply {
                action = ACTION_SCHEDULE_ADVANCE
                putExtra(EXTRA_SCHEDULE_ID, schedule.id)
                putExtra(EXTRA_END_EPOCH_MS, win.endEpochMs)
                putExtra(EXTRA_OCCURRENCE_DATE, win.occurrenceDateIso)
            }
            setBestAlarm(am, advMs, broadcastPi(context, advanceReqCode(schedule.id), advIntent))
        }
    }

    fun scheduleSessionEndAlarm(context: Context, scheduleId: Long, endEpochMs: Long) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val endIntent = Intent(context, SakinahScheduleReceiver::class.java).apply {
            action = ACTION_SCHEDULE_END
            putExtra(EXTRA_SCHEDULE_ID, scheduleId)
            putExtra(EXTRA_END_EPOCH_MS, endEpochMs)
        }
        setBestAlarm(am, endEpochMs, broadcastPi(context, endReqCode(scheduleId), endIntent))
    }

    /** Cancel only future recurrence alarms; preserve an active session's end alarm. */
    private fun cancelFutureAlarms(context: Context, scheduleId: Long) {
        cancelAlarm(context, ACTION_SCHEDULE_START, startReqCode(scheduleId))
        cancelAlarm(context, ACTION_SCHEDULE_ADVANCE, advanceReqCode(scheduleId))
    }

    /**
     * Cancel future start/advance triggers when a schedule is paused, edited, or deleted.
     * Never cancel an already-running session's end alarm: that session owns its original
     * end timestamp and must finish even if its parent schedule is later removed.
     */
    fun cancelOne(context: Context, scheduleId: Long) {
        cancelFutureAlarms(context, scheduleId)
    }

    private fun cancelAlarm(context: Context, action: String, requestCode: Int) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val intent = Intent(context, SakinahScheduleReceiver::class.java).apply { this.action = action }
        val pi = PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pi != null) {
            am.cancel(pi)
            pi.cancel()
        }
    }

    suspend fun reconcileAll(context: Context, db: MawaqeetDatabase, nowMillis: Long = System.currentTimeMillis()) {
        val settings = db.settingsDao().getSettingsOnce() ?: return
        val schedules = db.sakinahDao().getAllSchedulesOnce()
        if (!settings.sakinahEnabled) {
            schedules.forEach { cancelOne(context, it.id) }
            return
        }
        val activeSessions = db.sakinahDao().getActiveSessionsOnce()
        val blockedWebsites = runCatching { db.sakinahDao().getEnabledBlockedWebsitesOnce() }.getOrDefault(emptyList())
        val appLists = runCatching { db.sakinahDao().observeAppLists().first() }.getOrDefault(emptyList())
        val defaultBlockedCsv = appLists.filter { it.listScope == "GENERAL_BLOCKED" && !it.isAllowed }.joinToString(",") { it.packageName }
        val defaultAllowedCsv = appLists.filter { it.listScope == "GENERAL_ALLOWED" }.joinToString(",") { it.packageName }
        val defaultDomainsCsv = blockedWebsites.joinToString(",") { it.normalizedDomain }

        for (sch in schedules) {
            if (sch.isPaused) {
                cancelOne(context, sch.id)
                continue
            }
            // Start automatically if we are currently inside an active window and no session for it is live
            val activeWin = currentActiveWindow(sch, nowMillis, settings.timeZoneId)
            if (activeWin != null) {
                val alreadyRunning = activeSessions.any {
                    it.isActive && it.sourceType == "SCHEDULED" && it.linkedEventId == sch.id &&
                        (it.endEpochMillis == null || it.endEpochMillis > nowMillis)
                }
                if (!alreadyRunning) {
                    val session = com.example.data.local.SakinahActiveSessionEntity(
                        title = sch.title.ifBlank { settings.sakinahLockName },
                        sourceType = "SCHEDULED",
                        mode = sch.mode,
                        restrictionScope = sch.restrictionScope,
                        startEpochMillis = activeWin.startEpochMs,
                        endEpochMillis = activeWin.endEpochMs,
                        scheduledDurationMs = (activeWin.endEpochMs - activeWin.startEpochMs).coerceAtLeast(60_000L),
                        linkedEventId = sch.id,
                        blockedPackagesCsv = defaultBlockedCsv,
                        allowedPackagesCsv = defaultAllowedCsv,
                        blockedDomainsCsv = if (sch.enableWebsiteBlocking) defaultDomainsCsv else "",
                        enableAppBlocking = sch.enableAppBlocking || sch.restrictionScope == SakinahUsageMonitor.SCOPE_FULL_PHONE,
                        enableWebsiteBlocking = sch.enableWebsiteBlocking,
                        customMessage = sch.customMessage.ifBlank { settings.sakinahBlockPhrase }
                    )
                    runCatching { SakinahSessionAuthority.startSession(context, session, nowWallMs = nowMillis) }
                    scheduleSessionEndAlarm(context, sch.id, activeWin.endEpochMs)
                }
            }
            scheduleOne(context, sch, settings.timeZoneId, nowMillis)
        }
    }

    private fun parseWeekdays(csv: String): Set<Int> =
        csv.split(',').mapNotNull { it.trim().toIntOrNull() }.filter { it in 1..7 }.toSet().ifEmpty { (1..7).toSet() }

    private fun broadcastPi(context: Context, reqCode: Int, intent: Intent): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            reqCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    private fun setBestAlarm(am: AlarmManager, triggerMs: Long, pi: PendingIntent) {
        if (triggerMs <= System.currentTimeMillis()) return
        val canExact = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { am.canScheduleExactAlarms() }.getOrDefault(false)
        } else true
        runCatching {
            if (canExact) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMs, pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMs, pi)
            }
        }.onFailure { err ->
            Log.w(TAG, "Falling back to setAndAllowWhileIdle for Sakinah schedule alarm", err)
            runCatching { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMs, pi) }
        }
    }
}
