package com.example.platform

import android.content.Context
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

/**
 * User-selected daily reminders; independent from prayer location and from device restrictions.
 * Disabled by default. Only the next occurrence is queued; the receiver queues the next day.
 */
object DailyReminderPreferences {
    data class Item(val code: Int, val section: String, val title: String, val defaultMinute: Int)
    val morning = Item(110_000_001, "ADHKAR", "حان وقت أذكار الصباح", 7 * 60)
    val evening = Item(110_000_002, "ADHKAR", "حان وقت أذكار المساء", 18 * 60)
    val alarm = Item(110_000_003, "ALARM", "حان موعد المنبّه", 6 * 60)
    val items = listOf(morning, evening, alarm)

    private fun prefs(context: Context) =
        context.getSharedPreferences("mawaqeet_daily_reminders", Context.MODE_PRIVATE)

    fun isDailyCode(code: Int) = items.any { it.code == code }
    fun isEnabled(context: Context, code: Int) = prefs(context).getBoolean("enabled_$code", false)
    fun minute(context: Context, item: Item) =
        prefs(context).getInt("minute_${item.code}", item.defaultMinute).coerceIn(0, 1439)

    fun set(context: Context, item: Item, enabled: Boolean, minute: Int) {
        prefs(context).edit().putBoolean("enabled_${item.code}", enabled)
            .putInt("minute_${item.code}", minute.coerceIn(0, 1439)).apply()
        val scheduler = ReminderScheduler(context)
        if (enabled) reschedule(context, item.code, scheduler)
        else scheduler.cancelAlarmAndNotification(item.code)
    }

    fun nextTrigger(minute: Int, nowMillis: Long, zone: ZoneId): Long {
        val current = Instant.ofEpochMilli(nowMillis).atZone(zone)
        val time = LocalTime.of(minute.coerceIn(0, 1439) / 60, minute.coerceIn(0, 1439) % 60)
        val today = current.toLocalDate().atTime(time).atZone(zone).toInstant().toEpochMilli()
        return if (today > nowMillis) today
        else current.toLocalDate().plusDays(1).atTime(time).atZone(zone).toInstant().toEpochMilli()
    }

    fun reschedule(
        context: Context,
        code: Int,
        scheduler: ReminderScheduler = ReminderScheduler(context)
    ): Boolean {
        val item = items.firstOrNull { it.code == code } ?: return false
        if (!isEnabled(context, code)) {
            scheduler.cancelAlarm(code)
            return false
        }
        val trigger = nextTrigger(minute(context, item), System.currentTimeMillis(), ZoneId.systemDefault())
        return scheduler.scheduleSingleReminder(
            requestCode = code, triggerMillis = trigger, section = item.section,
            title = item.title, subtitle = "تذكير يومي حسب توقيت الجهاز",
            alertMode = if (item.section == "ALARM") "FULLSCREEN" else "POPUP",
            soundKey = "DEFAULT", snoozeAllowed = item.section == "ALARM"
        )
    }

    fun reconcile(context: Context, scheduler: ReminderScheduler): Set<Int> =
        items.filter { reschedule(context, it.code, scheduler) }.map { it.code }.toSet()
}
