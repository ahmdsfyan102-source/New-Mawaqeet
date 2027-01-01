package com.example.platform

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Build
import android.util.Log
import android.view.View
import android.widget.RemoteViews
import com.example.MainActivity
import com.example.R
import com.example.data.local.AppSettingsEntity
import com.example.data.local.MawaqeetDatabase
import com.example.domain.calendar.HijriCalendar
import com.example.domain.calendar.HijriDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

// =====================================================================
// 4. SCROLLABLE ALL-NOTES LIST WIDGET (privacy-safe!)
// =====================================================================
class MawaqeetAllNotesWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val pending = goAsync()
        scope.launch {
            try {
                updateWidgets(context, appWidgetManager, appWidgetIds)
            } finally {
                pending.finish()
            }
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle?
    ) {
        onUpdate(context, appWidgetManager, intArrayOf(appWidgetId))
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_REFRESH) {
            val mgr = AppWidgetManager.getInstance(context)
            val ids = mgr.getAppWidgetIds(ComponentName(context, MawaqeetAllNotesWidget::class.java))
            if (ids.isNotEmpty()) onUpdate(context, mgr, ids)
        }
    }

    companion object {
        const val ACTION_REFRESH = "com.mawaqeet.app.ACTION_WIDGET_REFRESH_ALL_NOTES"
        const val EXTRA_NOTE_ID = "extra_note_id"
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        suspend fun updateAllWidgetsSuspend(context: Context) {
            val mgr = AppWidgetManager.getInstance(context)
            val ids = mgr.getAppWidgetIds(ComponentName(context, MawaqeetAllNotesWidget::class.java))
            if (ids.isNotEmpty()) updateWidgets(context, mgr, ids)
        }

        private suspend fun updateWidgets(context: Context, mgr: AppWidgetManager, ids: IntArray) {
            val db = MawaqeetDatabase.getInstance(context.applicationContext)
            val settings = runCatching { db.settingsDao().getSettingsOnce() }.getOrNull() ?: AppSettingsEntity()
            val notes = runCatching { db.calendarDao().observeNotes().first() }.getOrDefault(emptyList())
                .filter { !it.isArchived && it.trashDeletedAtMillis == null }
            val colors = resolveWidgetTextColors(context, settings)

            ids.forEach { appWidgetId ->
                runCatching {
                    val opts = runCatching { mgr.getAppWidgetOptions(appWidgetId) }.getOrNull()
                    val dims = WidgetSurfaceRenderer.resolveDimensionsDp(context, opts, 240, 180)
                    val bgBmp = WidgetSurfaceRenderer.drawRoundedBackground(
                        widthDp = dims.widthDp,
                        heightDp = dims.heightDp,
                        density = context.resources.displayMetrics.density,
                        cornerRadiusDp = settings.cornerRadiusDp.coerceIn(12f, 28f),
                        fillColor = resolveWidgetBgFill(context, settings),
                        borderColor = android.graphics.Color.argb(
                            if (colors.isDark) 130 else 80,
                            android.graphics.Color.red(colors.accentText),
                            android.graphics.Color.green(colors.accentText),
                            android.graphics.Color.blue(colors.accentText)
                        ),
                        strokeWidthDp = if (settings.highContrast) 1.8f else 1.2f
                    )
                    val rv = RemoteViews(context.packageName, R.layout.widget_all_notes)
                    rv.setImageViewBitmap(R.id.widget_bg_image, bgBmp)
                    rv.setTextColor(R.id.widget_all_notes_title, colors.primaryText)
                    rv.setTextColor(R.id.widget_all_notes_count, colors.accentText)
                    rv.setTextColor(R.id.widget_all_notes_empty, colors.secondaryText)
                    rv.setTextViewText(R.id.widget_all_notes_count, notes.size.toString())

                    val openNotesIntent = Intent(context, MainActivity::class.java).apply {
                        action = "com.mawaqeet.app.ACTION_OPEN_notes"
                        data = Uri.parse("mawaqeet://widget/all_notes/$appWidgetId")
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                        putExtra(PrayerCountdownNotifier.EXTRA_OPEN_ROUTE, "notes")
                    }
                    val openPi = PendingIntent.getActivity(
                        context,
                        9800 + (appWidgetId and 0xFFF),
                        openNotesIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT or
                            (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0)
                    )
                    rv.setOnClickPendingIntent(R.id.widget_all_notes_header, openPi)
                    rv.setOnClickPendingIntent(R.id.widget_all_notes_empty, openPi)

                    if (notes.isEmpty()) {
                        rv.setViewVisibility(R.id.widget_all_notes_empty, View.VISIBLE)
                        rv.setViewVisibility(R.id.widget_all_notes_listview, View.GONE)
                    } else {
                        rv.setViewVisibility(R.id.widget_all_notes_empty, View.GONE)
                        rv.setViewVisibility(R.id.widget_all_notes_listview, View.VISIBLE)
                        val svcIntent = Intent(context, AllNotesRemoteViewsService::class.java).apply {
                            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                            data = Uri.parse(toUri(Intent.URI_INTENT_SCHEME))
                        }
                        @Suppress("DEPRECATION")
                        rv.setRemoteAdapter(R.id.widget_all_notes_listview, svcIntent)
                        rv.setPendingIntentTemplate(R.id.widget_all_notes_listview, openPi)
                    }
                    mgr.updateAppWidget(appWidgetId, rv)
                    @Suppress("DEPRECATION")
                    mgr.notifyAppWidgetViewDataChanged(appWidgetId, R.id.widget_all_notes_listview)
                }.onFailure { Log.e("MawaqeetAllNotesWidget", "Failed updating id=$appWidgetId", it) }
            }
        }

        fun requestRefresh(context: Context) {
            runCatching {
                context.sendBroadcast(
                    Intent(context, MawaqeetAllNotesWidget::class.java).apply {
                        action = ACTION_REFRESH
                        setPackage(context.packageName)
                    }
                )
            }
        }
    }
}

// =====================================================================
// 5. INTERACTIVE TRADITIONAL MONTHLY CALENDAR WIDGET
// =====================================================================
class MawaqeetCalendarWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val pending = goAsync()
        scope.launch {
            try {
                updateWidgets(context, appWidgetManager, appWidgetIds)
            } finally {
                pending.finish()
            }
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle?
    ) {
        onUpdate(context, appWidgetManager, intArrayOf(appWidgetId))
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
        appWidgetIds.forEach { prefs.remove("offset_$it") }
        prefs.apply()
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val mgr = AppWidgetManager.getInstance(context)
        when (intent.action) {
            ACTION_PREV_MONTH, ACTION_NEXT_MONTH -> {
                val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
                if (id != AppWidgetManager.INVALID_APPWIDGET_ID) {
                    val delta = if (intent.action == ACTION_NEXT_MONTH) 1 else -1
                    setMonthOffset(context, id, getMonthOffset(context, id) + delta)
                    onUpdate(context, mgr, intArrayOf(id))
                }
            }
            ACTION_REFRESH, Intent.ACTION_DATE_CHANGED -> {
                val ids = mgr.getAppWidgetIds(ComponentName(context, MawaqeetCalendarWidget::class.java))
                if (ids.isNotEmpty()) onUpdate(context, mgr, ids)
            }
        }
    }

    companion object {
        const val ACTION_PREV_MONTH = "com.mawaqeet.app.ACTION_CAL_WIDGET_PREV"
        const val ACTION_NEXT_MONTH = "com.mawaqeet.app.ACTION_CAL_WIDGET_NEXT"
        const val ACTION_REFRESH = "com.mawaqeet.app.ACTION_CAL_WIDGET_REFRESH"
        const val EXTRA_SELECTED_DATE_MILLIS = "extra_selected_date_millis"
        private const val PREFS = "mawaqeet_cal_widget_prefs"
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        fun getMonthOffset(context: Context, appWidgetId: Int): Int =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt("offset_$appWidgetId", 0)

        fun setMonthOffset(context: Context, appWidgetId: Int, offset: Int) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putInt("offset_$appWidgetId", offset.coerceIn(-120, 120))
                .apply()
        }

        suspend fun updateAllWidgetsSuspend(context: Context) {
            val mgr = AppWidgetManager.getInstance(context)
            val ids = mgr.getAppWidgetIds(ComponentName(context, MawaqeetCalendarWidget::class.java))
            if (ids.isNotEmpty()) updateWidgets(context, mgr, ids)
        }

        private suspend fun updateWidgets(context: Context, mgr: AppWidgetManager, ids: IntArray) {
            val db = MawaqeetDatabase.getInstance(context.applicationContext)
            val settings = runCatching { db.settingsDao().getSettingsOnce() }.getOrNull() ?: AppSettingsEntity()
            val colors = resolveWidgetTextColors(context, settings)
            val zoneId = runCatching { ZoneId.of(settings.timeZoneId) }.getOrDefault(ZoneId.systemDefault())
            val today = LocalDate.now(zoneId)

            ids.forEach { appWidgetId ->
                runCatching {
                    val offsetMonths = getMonthOffset(context, appWidgetId)
                    val isHijriPrimary = settings.primaryCalendarSystem == "HIJRI"
                    val targetHijriMonth = if (isHijriPrimary) {
                        val todayMs = today.atStartOfDay(zoneId).toInstant().toEpochMilli()
                        val currentHijri = HijriCalendar.fromEpochMillis(todayMs, settings.timeZoneId, settings.hijriOffset)
                        HijriCalendar.stepHijriMonth(currentHijri.year, currentHijri.month, offsetMonths)
                    } else null
                    val monthStartDate = targetHijriMonth?.let { (year, month) ->
                        HijriCalendar.hijriToLocalDate(year, month, 1, settings.hijriOffset)
                    } ?: YearMonth.from(today).plusMonths(offsetMonths.toLong()).atDay(1)
                    val ym = YearMonth.from(monthStartDate)
                    val firstDayMs = monthStartDate.atStartOfDay(zoneId).toInstant().toEpochMilli()
                    val gMonth = HijriCalendar.gregorianMonthNamesAr[ym.monthValue - 1]
                    val hijri = targetHijriMonth?.let { HijriDate(it.first, it.second, 1) }
                        ?: HijriCalendar.fromEpochMillis(firstDayMs, settings.timeZoneId, settings.hijriOffset)
                    val title = if (isHijriPrimary) {
                        "${hijri.monthNameAr} ${hijri.year} هـ"
                    } else {
                        "$gMonth ${ym.year}"
                    }
                    val subtitle = if (isHijriPrimary) {
                        "$gMonth ${ym.year} م"
                    } else {
                        "${hijri.monthNameAr} ${hijri.year} هـ"
                    }

                    val opts = runCatching { mgr.getAppWidgetOptions(appWidgetId) }.getOrNull()
                    val dims = WidgetSurfaceRenderer.resolveDimensionsDp(context, opts, 260, 220)
                    val bgBmp = WidgetSurfaceRenderer.drawRoundedBackground(
                        widthDp = dims.widthDp,
                        heightDp = dims.heightDp,
                        density = context.resources.displayMetrics.density,
                        cornerRadiusDp = settings.cornerRadiusDp.coerceIn(12f, 28f),
                        fillColor = resolveWidgetBgFill(context, settings),
                        borderColor = android.graphics.Color.argb(
                            if (colors.isDark) 130 else 80,
                            android.graphics.Color.red(colors.accentText),
                            android.graphics.Color.green(colors.accentText),
                            android.graphics.Color.blue(colors.accentText)
                        ),
                        strokeWidthDp = if (settings.highContrast) 1.8f else 1.2f
                    )

                    val rv = RemoteViews(context.packageName, R.layout.widget_calendar)
                    rv.setImageViewBitmap(R.id.widget_bg_image, bgBmp)
                    rv.setTextViewText(R.id.widget_cal_month_title, title)
                    rv.setTextViewText(R.id.widget_cal_month_subtitle, subtitle)
                    rv.setTextColor(R.id.widget_cal_month_title, colors.primaryText)
                    rv.setTextColor(R.id.widget_cal_month_subtitle, colors.accentText)
                    rv.setTextColor(R.id.widget_cal_prev_btn, colors.accentText)
                    rv.setTextColor(R.id.widget_cal_next_btn, colors.accentText)

                    val prevPi = PendingIntent.getBroadcast(
                        context,
                        9910 + (appWidgetId and 0xFFF),
                        Intent(context, MawaqeetCalendarWidget::class.java).apply {
                            action = ACTION_PREV_MONTH
                            data = Uri.parse("mawaqeet://widget/cal/prev/$appWidgetId")
                            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                        },
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                    val nextPi = PendingIntent.getBroadcast(
                        context,
                        9920 + (appWidgetId and 0xFFF),
                        Intent(context, MawaqeetCalendarWidget::class.java).apply {
                            action = ACTION_NEXT_MONTH
                            data = Uri.parse("mawaqeet://widget/cal/next/$appWidgetId")
                            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                        },
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                    rv.setOnClickPendingIntent(R.id.widget_cal_prev_btn, prevPi)
                    rv.setOnClickPendingIntent(R.id.widget_cal_next_btn, nextPi)

                    val openCalIntent = Intent(context, MainActivity::class.java).apply {
                        action = "com.mawaqeet.app.ACTION_OPEN_calendar"
                        data = Uri.parse("mawaqeet://widget/calendar/$appWidgetId")
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                        putExtra(PrayerCountdownNotifier.EXTRA_OPEN_ROUTE, "calendar")
                    }
                    val openCalPi = PendingIntent.getActivity(
                        context,
                        9930 + (appWidgetId and 0xFFF),
                        openCalIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT or
                            (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0)
                    )
                    rv.setOnClickPendingIntent(R.id.widget_cal_header_info, openCalPi)

                    val svcIntent = Intent(context, CalendarWidgetRemoteViewsService::class.java).apply {
                        putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                        data = Uri.parse(toUri(Intent.URI_INTENT_SCHEME))
                    }
                    @Suppress("DEPRECATION")
                    rv.setRemoteAdapter(R.id.widget_cal_grid, svcIntent)
                    rv.setPendingIntentTemplate(R.id.widget_cal_grid, openCalPi)

                    mgr.updateAppWidget(appWidgetId, rv)
                    @Suppress("DEPRECATION")
                    mgr.notifyAppWidgetViewDataChanged(appWidgetId, R.id.widget_cal_grid)
                }.onFailure { Log.e("MawaqeetCalendarWidget", "Failed updating id=$appWidgetId", it) }
            }
        }

        fun requestRefresh(context: Context) {
            runCatching {
                context.sendBroadcast(
                    Intent(context, MawaqeetCalendarWidget::class.java).apply {
                        action = ACTION_REFRESH
                        setPackage(context.packageName)
                    }
                )
            }
        }
    }
}

private fun resolveWidgetBgFill(context: Context, settings: AppSettingsEntity): Int {
    val isDark = when (com.example.ui.theme.ThemeMode.fromKey(settings.themeMode, settings.isDarkMode)) {
        com.example.ui.theme.ThemeMode.LIGHT -> false
        com.example.ui.theme.ThemeMode.DARK -> true
        com.example.ui.theme.ThemeMode.SYSTEM ->
            (context.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
                android.content.res.Configuration.UI_MODE_NIGHT_YES
    }
    val highContrast = settings.highContrast
    val defaultBgRgb = when {
        highContrast && isDark -> android.graphics.Color.parseColor("#111111")
        highContrast && !isDark -> android.graphics.Color.parseColor("#FFFFFF")
        isDark -> android.graphics.Color.parseColor("#261E1A")
        else -> android.graphics.Color.parseColor("#FBF5EB")
    }
    val bgRgb = if (highContrast || settings.widgetBgColorHex.isBlank()) {
        defaultBgRgb
    } else {
        val cleaned = settings.widgetBgColorHex.trim().removePrefix("#")
        runCatching {
            if (cleaned.length == 6 || cleaned.length == 8) android.graphics.Color.parseColor("#$cleaned") else defaultBgRgb
        }.getOrDefault(defaultBgRgb)
    }
    val alpha = (settings.widgetTransparency.coerceIn(0.45f, 1f) * 255).toInt()
    return android.graphics.Color.argb(
        alpha,
        android.graphics.Color.red(bgRgb),
        android.graphics.Color.green(bgRgb),
        android.graphics.Color.blue(bgRgb)
    )
}
