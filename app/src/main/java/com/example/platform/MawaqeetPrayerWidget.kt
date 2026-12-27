package com.example.platform

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.res.Configuration
import android.content.Context
import android.content.Intent
import android.graphics.*
import android.os.SystemClock
import android.widget.RemoteViews
import androidx.compose.ui.graphics.toArgb
import com.example.MainActivity
import com.example.MawaqeetApp
import com.example.R
import com.example.domain.calendar.HijriCalendar
import com.example.domain.format.FormatUtils
import com.example.domain.prayer.PrayerCalculator
import com.example.domain.prayer.PrayerKey
import com.example.ui.theme.ContrastUtils
import com.example.ui.theme.MutedGoldTextDay
import com.example.ui.theme.NightGoldText
import com.example.ui.theme.ThemeMode
import com.example.ui.theme.accentColorByKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Shared engine for all 3 distinct MAWAQEET home-screen prayer widgets:
 * 1. MawaqeetPrayerWidget (Classic with progress ring + live Chronometer + refresh)
 * 2. MawaqeetMinimalWidget (Compact pill with next prayer + Chronometer)
 * 3. MawaqeetScheduleWidget (Full 5-prayer capsule row + Hijri + Calendar + refresh)
 *
 * Uses a real rounded-rect Bitmap drawn onto widget_bg_image so soft rounded corners
 * are NEVER wiped out by setBackgroundColor.
 */
object MawaqeetWidgetRenderer {
    const val ACTION_UPDATE_WIDGET = "com.mawaqeet.app.ACTION_UPDATE_WIDGET"

    enum class Style { CLASSIC, MINIMAL, SCHEDULE }

    fun updateProvider(
        context: Context,
        mgr: AppWidgetManager,
        ids: IntArray,
        style: Style
    ) {
        if (ids.isEmpty()) return
        val app = context.applicationContext as? MawaqeetApp ?: return
        CoroutineScope(Dispatchers.IO).launch {
            val settings = app.container.repository.getSettingsOnce()
            val configs = app.container.repository.getAllPrayerConfigsOnce()
            val now = System.currentTimeMillis()
            val sched = PrayerCalculator.calculateDay(
                nowMillis = now,
                latitude = settings.latitude,
                longitude = settings.longitude,
                timeZoneId = settings.timeZoneId,
                methodId = settings.calculationMethod,
                madhhabId = settings.madhhab,
                highLatitudeRuleId = settings.highLatitudeRule,
                configs = configs
            )

            val totalWindow = (sched.nextPrayer.adjustedEpochMillis - sched.previousPrayerMillis).coerceAtLeast(1L)
            val elapsed = (now - sched.previousPrayerMillis).coerceIn(0L, totalWindow)
            val progress = elapsed.toFloat() / totalWindow.toFloat()
            val remainingMs = (sched.nextPrayer.adjustedEpochMillis - now).coerceAtLeast(1_000L)
            val chronoBase = SystemClock.elapsedRealtime() + remainingMs

            val isDark = when (ThemeMode.fromKey(settings.themeMode, settings.isDarkMode)) {
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
                ThemeMode.SYSTEM -> (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                    Configuration.UI_MODE_NIGHT_YES
            }
            val accentCompose = if (settings.widgetAccentKey == "IDENTITY") {
                if (isDark) NightGoldText else MutedGoldTextDay
            } else {
                accentColorByKey(settings.widgetAccentKey).resolve(isDark)
            }
            val bgBaseRgb = parseWidgetBackground(settings.appBgMode, settings.appBgColorHex)
                ?: if (isDark) Color.rgb(0x28, 0x20, 0x1B) else Color.rgb(0xEE, 0xE7, 0xDC)
            val surfaceCompose = androidx.compose.ui.graphics.Color(bgBaseRgb)
            val readableAccent = ContrastUtils.ensureReadableText(accentCompose, surfaceCompose, isDark, 4.5).toArgb()
            val primaryTxt = if (isLightSurface(bgBaseRgb)) Color.parseColor("#3C1810") else Color.parseColor("#F4EDE4")
            val glassMode = settings.cardStyle == "GLASSMORPHISM"
            val transparency = settings.widgetTransparency.coerceIn(0.50f, 1.0f) * if (glassMode) 0.84f else 1f
            val bgAlpha = (transparency.coerceIn(0.40f, 1.0f) * 255).toInt()
            val borderRgb = if (isDark) Color.argb(if (glassMode) 190 else 140, 0xC6, 0x91, 0x36)
                else Color.argb(if (glassMode) 155 else 110, 0xC6, 0x91, 0x36)
            val roundedBg = drawRoundedBackground(
                width = 480,
                height = 220,
                radiusPx = settings.cornerRadiusDp.coerceIn(4f, 32f) * 2.2f,
                fillColor = Color.argb(bgAlpha, Color.red(bgBaseRgb), Color.green(bgBaseRgb), Color.blue(bgBaseRgb)),
                borderColor = borderRgb
            )

            val openPrayersPi = PendingIntent.getActivity(
                context,
                100 + style.ordinal,
                Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    putExtra(PrayerCountdownNotifier.EXTRA_OPEN_ROUTE, "obligatory_prayers")
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val openCalendarPi = PendingIntent.getActivity(
                context,
                200 + style.ordinal,
                Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    putExtra(PrayerCountdownNotifier.EXTRA_OPEN_ROUTE, "calendar")
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val refreshPi = PendingIntent.getBroadcast(
                context,
                300 + style.ordinal,
                Intent(context, MawaqeetPrayerWidget::class.java).apply { action = ACTION_UPDATE_WIDGET },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val hijri = HijriCalendar.fromEpochMillis(now, settings.timeZoneId, settings.hijriOffset)
            val nowTime = FormatUtils.formatTime(now, settings.timeZoneId, settings.use24Hour)
            val nextTime = FormatUtils.formatTime(sched.nextPrayer.adjustedEpochMillis, settings.timeZoneId, settings.use24Hour)

            ids.forEach { widgetId ->
                val views = when (style) {
                    Style.MINIMAL -> RemoteViews(context.packageName, R.layout.widget_prayer_minimal).apply {
                        setImageViewBitmap(R.id.widget_bg_image, roundedBg)
                        applyWidgetFont(this, settings.fontKey, intArrayOf(
                            R.id.widget_next_prayer_label, R.id.widget_next_prayer_time, R.id.widget_chronometer
                        ))
                        setTextViewText(R.id.widget_next_prayer_label, "القادمة: ${sched.nextPrayer.key.labelAr}")
                        setTextColor(R.id.widget_next_prayer_label, readableAccent)
                        setTextViewText(R.id.widget_next_prayer_time, nextTime)
                        setTextColor(R.id.widget_next_prayer_time, primaryTxt)
                        setTextColor(R.id.widget_chronometer, primaryTxt)
                        setChronometer(R.id.widget_chronometer, chronoBase, null, true)
                        setChronometerCountDown(R.id.widget_chronometer, true)
                        setOnClickPendingIntent(R.id.widget_root, openPrayersPi)
                    }
                    Style.SCHEDULE -> {
                        val map = sched.prayers.associateBy { it.key }
                        fun slotText(key: PrayerKey, label: String): String {
                            val t = map[key]?.adjustedEpochMillis?.let { FormatUtils.formatTime(it, settings.timeZoneId, settings.use24Hour) } ?: "--"
                            return "$label\n$t"
                        }
                        RemoteViews(context.packageName, R.layout.widget_prayer_schedule).apply {
                            setImageViewBitmap(R.id.widget_bg_image, roundedBg)
                            applyWidgetFont(this, settings.fontKey, intArrayOf(
                                R.id.widget_schedule_header, R.id.widget_hijri_date, R.id.widget_chronometer,
                                R.id.widget_slot_fajr, R.id.widget_slot_dhuhr, R.id.widget_slot_asr,
                                R.id.widget_slot_maghrib, R.id.widget_slot_isha,
                                R.id.widget_calendar_btn, R.id.widget_refresh_btn
                            ))
                            setTextViewText(R.id.widget_schedule_header, "مواقيت ${settings.cityNameAr.ifBlank { "اليوم" }}")
                            setTextColor(R.id.widget_schedule_header, primaryTxt)
                            setTextViewText(R.id.widget_hijri_date, "${hijri.day} ${hijri.monthNameAr} ${hijri.year} هـ")
                            setTextColor(R.id.widget_hijri_date, readableAccent)
                            setTextColor(R.id.widget_chronometer, readableAccent)
                            setChronometer(R.id.widget_chronometer, chronoBase, null, true)
                            setChronometerCountDown(R.id.widget_chronometer, true)

                            val slots = listOf(
                                R.id.widget_slot_fajr to (PrayerKey.FAJR to "فجر"),
                                R.id.widget_slot_dhuhr to (PrayerKey.DHUHR to "ظهر"),
                                R.id.widget_slot_asr to (PrayerKey.ASR to "عصر"),
                                R.id.widget_slot_maghrib to (PrayerKey.MAGHRIB to "مغرب"),
                                R.id.widget_slot_isha to (PrayerKey.ISHA to "عشاء")
                            )
                            slots.forEach { (viewId, pair) ->
                                val isNext = sched.nextPrayer.key == pair.first
                                setTextViewText(viewId, slotText(pair.first, pair.second))
                                setTextColor(viewId, if (isNext) readableAccent else primaryTxt)
                            }
                            setOnClickPendingIntent(R.id.widget_prayer_click_area, openPrayersPi)
                            setOnClickPendingIntent(R.id.widget_calendar_btn, openCalendarPi)
                            setOnClickPendingIntent(R.id.widget_refresh_btn, refreshPi)
                        }
                    }
                    Style.CLASSIC -> {
                        val ringBitmap = drawProgressRing(progress, isDark, readableAccent, primaryTxt)
                        RemoteViews(context.packageName, R.layout.widget_prayer).apply {
                            setImageViewBitmap(R.id.widget_bg_image, roundedBg)
                            applyWidgetFont(this, settings.fontKey, intArrayOf(
                                R.id.widget_current_time, R.id.widget_next_prayer_label,
                                R.id.widget_next_prayer_time, R.id.widget_chronometer, R.id.widget_refresh_btn
                            ))
                            setTextViewText(R.id.widget_current_time, "$nowTime • ${hijri.day} ${hijri.monthNameAr}")
                            setTextColor(R.id.widget_current_time, primaryTxt)
                            setTextViewText(R.id.widget_next_prayer_label, "القادمة: ${sched.nextPrayer.key.labelAr}")
                            setTextColor(R.id.widget_next_prayer_label, readableAccent)
                            setTextViewText(R.id.widget_next_prayer_time, nextTime)
                            setTextColor(R.id.widget_next_prayer_time, primaryTxt)
                            setTextColor(R.id.widget_chronometer, primaryTxt)
                            setChronometer(R.id.widget_chronometer, chronoBase, null, true)
                            setChronometerCountDown(R.id.widget_chronometer, true)
                            setImageViewBitmap(R.id.widget_progress_ring, ringBitmap)
                            setOnClickPendingIntent(R.id.widget_prayer_click_area, openPrayersPi)
                            setOnClickPendingIntent(R.id.widget_refresh_btn, refreshPi)
                        }
                    }
                }
                mgr.updateAppWidget(widgetId, views)
            }
        }
    }

    private fun parseWidgetBackground(mode: String, hex: String): Int? {
        if (mode == "DEFAULT" || hex.isBlank()) return null
        val normalized = hex.trim().removePrefix("#")
        return runCatching {
            when (normalized.length) {
                6 -> Color.parseColor("#$normalized")
                8 -> Color.parseColor("#$normalized")
                else -> null
            }
        }.getOrNull()
    }

    private fun isLightSurface(color: Int): Boolean {
        val luminance = (0.2126 * Color.red(color) + 0.7152 * Color.green(color) +
            0.0722 * Color.blue(color)) / 255.0
        return luminance >= 0.55
    }

    private fun applyWidgetFont(views: RemoteViews, fontKey: String, viewIds: IntArray) {
        val appearance = when (fontKey) {
            "CAIRO" -> R.style.WidgetFont_Cairo
            "TAJAWAL" -> R.style.WidgetFont_Tajawal
            "IBM_PLEX" -> R.style.WidgetFont_IbmPlex
            "ALMARAI" -> R.style.WidgetFont_Almarai
            "AMIRI" -> R.style.WidgetFont_Amiri
            else -> R.style.WidgetFont_Thmanyah
        }
        viewIds.forEach { viewId -> views.setInt(viewId, "setTextAppearance", appearance) }
    }

    private fun drawRoundedBackground(
        width: Int,
        height: Int,
        radiusPx: Float,
        fillColor: Int,
        borderColor: Int
    ): Bitmap {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val rect = RectF(2f, 2f, width - 2f, height - 2f)
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = fillColor
            style = Paint.Style.FILL
        }
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = borderColor
            style = Paint.Style.STROKE
            strokeWidth = 3f
        }
        canvas.drawRoundRect(rect, radiusPx, radiusPx, fill)
        canvas.drawRoundRect(rect, radiusPx, radiusPx, stroke)
        return bmp
    }

    private fun drawProgressRing(progress: Float, isDark: Boolean, activeColor: Int, textColor: Int): Bitmap {
        val size = 200
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val pad = 18f
        val rect = RectF(pad, pad, size - pad, size - pad)
        val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 18f
            color = if (isDark) Color.parseColor("#3D302A") else Color.parseColor("#DED4C6")
            strokeCap = Paint.Cap.ROUND
        }
        val activePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 18f
            color = activeColor
            strokeCap = Paint.Cap.ROUND
        }
        val txtPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = textColor
            textSize = 36f
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
        }
        canvas.drawArc(rect, 0f, 360f, false, trackPaint)
        canvas.drawArc(rect, -90f, progress.coerceIn(0f, 1f) * 360f, false, activePaint)
        canvas.drawText("${(progress * 100).toInt()}%", size / 2f, size / 2f + 13f, txtPaint)
        return bmp
    }

}

class MawaqeetPrayerWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        MawaqeetWidgetRenderer.updateProvider(context, appWidgetManager, appWidgetIds, MawaqeetWidgetRenderer.Style.CLASSIC)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_UPDATE_WIDGET) {
            val mgr = AppWidgetManager.getInstance(context)
            MawaqeetWidgetRenderer.updateProvider(
                context, mgr, mgr.getAppWidgetIds(ComponentName(context, MawaqeetPrayerWidget::class.java)),
                MawaqeetWidgetRenderer.Style.CLASSIC
            )
            MawaqeetWidgetRenderer.updateProvider(
                context, mgr, mgr.getAppWidgetIds(ComponentName(context, MawaqeetMinimalWidget::class.java)),
                MawaqeetWidgetRenderer.Style.MINIMAL
            )
            MawaqeetWidgetRenderer.updateProvider(
                context, mgr, mgr.getAppWidgetIds(ComponentName(context, MawaqeetScheduleWidget::class.java)),
                MawaqeetWidgetRenderer.Style.SCHEDULE
            )
        }
    }

    companion object {
        const val ACTION_UPDATE_WIDGET = MawaqeetWidgetRenderer.ACTION_UPDATE_WIDGET

        fun requestRefresh(context: Context) {
            val intent = Intent(context, MawaqeetPrayerWidget::class.java).apply {
                action = ACTION_UPDATE_WIDGET
            }
            context.sendBroadcast(intent)
        }
    }
}

class MawaqeetMinimalWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        MawaqeetWidgetRenderer.updateProvider(context, appWidgetManager, appWidgetIds, MawaqeetWidgetRenderer.Style.MINIMAL)
    }
}

class MawaqeetScheduleWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        MawaqeetWidgetRenderer.updateProvider(context, appWidgetManager, appWidgetIds, MawaqeetWidgetRenderer.Style.SCHEDULE)
    }
}
