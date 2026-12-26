package com.example.platform

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.*
import android.view.View
import android.widget.RemoteViews
import androidx.compose.ui.graphics.toArgb
import com.example.MainActivity
import com.example.MawaqeetApp
import com.example.R
import com.example.domain.calendar.HijriCalendar
import com.example.domain.format.FormatUtils
import com.example.domain.prayer.PrayerCalculator
import com.example.ui.theme.ContrastUtils
import com.example.ui.theme.MutedGoldTextDay
import com.example.ui.theme.NightGoldText
import com.example.ui.theme.accentColorByKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Native Android home-screen Prayer/Time widget supporting 3 distinct designs
 * (CLASSIC / MINIMAL / DETAILED), transparency, and accessible accent contrast.
 */
class MawaqeetPrayerWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        updateAll(context, appWidgetManager, appWidgetIds)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_UPDATE_WIDGET) {
            val mgr = AppWidgetManager.getInstance(context)
            val ids = mgr.getAppWidgetIds(ComponentName(context, MawaqeetPrayerWidget::class.java))
            updateAll(context, mgr, ids)
        }
    }

    private fun updateAll(context: Context, mgr: AppWidgetManager, ids: IntArray) {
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

            val accentCompose = if (settings.widgetAccentKey == "IDENTITY") {
                if (settings.isDarkMode) NightGoldText else MutedGoldTextDay
            } else {
                accentColorByKey(settings.widgetAccentKey).resolve(settings.isDarkMode)
            }
            val surfaceCompose = if (settings.isDarkMode) androidx.compose.ui.graphics.Color(0xFF28201B)
            else androidx.compose.ui.graphics.Color(0xFFEEE7DC)
            val readableAccent = ContrastUtils.ensureReadableText(accentCompose, surfaceCompose, settings.isDarkMode, 4.5).toArgb()
            val primaryTxt = if (settings.isDarkMode) Color.parseColor("#F4EDE4") else Color.parseColor("#3C1810")
            val bgAlpha = (settings.widgetTransparency.coerceIn(0.45f, 1.0f) * 255).toInt()
            val ringBitmap = drawProgressRing(progress, settings.isDarkMode, readableAccent, primaryTxt)
            val hijri = HijriCalendar.fromEpochMillis(now, settings.timeZoneId, settings.hijriOffset)

            val launchIntent = Intent(context, MainActivity::class.java)
            val pi = PendingIntent.getActivity(context, 0, launchIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

            ids.forEach { widgetId ->
                val bgBaseRgb = if (settings.isDarkMode) Color.rgb(0x28, 0x20, 0x1B) else Color.rgb(0xEE, 0xE7, 0xDC)
                val bgWithAlpha = Color.argb(bgAlpha, Color.red(bgBaseRgb), Color.green(bgBaseRgb), Color.blue(bgBaseRgb))
                val views = RemoteViews(context.packageName, R.layout.widget_prayer).apply {
                    setInt(R.id.widget_root, "setBackgroundColor", bgWithAlpha)
                    setTextColor(R.id.widget_current_time, primaryTxt)
                    setTextColor(R.id.widget_next_prayer_label, readableAccent)
                    setTextColor(R.id.widget_next_prayer_time, primaryTxt)
                    setTextColor(R.id.widget_countdown, primaryTxt)

                    when (settings.widgetDesignKey) {
                        "MINIMAL" -> {
                            setTextViewText(R.id.widget_current_time, FormatUtils.formatTime(now, settings.timeZoneId, settings.use24Hour))
                            setTextViewText(R.id.widget_next_prayer_label, sched.nextPrayer.key.labelAr)
                            setTextViewText(R.id.widget_next_prayer_time, FormatUtils.formatTime(sched.nextPrayer.adjustedEpochMillis, settings.timeZoneId, settings.use24Hour))
                            setViewVisibility(R.id.widget_countdown, View.GONE)
                            setViewVisibility(R.id.widget_progress_ring, View.GONE)
                        }
                        "DETAILED" -> {
                            setTextViewText(R.id.widget_current_time, "${FormatUtils.formatTime(now, settings.timeZoneId, settings.use24Hour)} • ${hijri.day} ${hijri.monthNameAr}")
                            setTextViewText(R.id.widget_next_prayer_label, "القادمة: ${sched.nextPrayer.key.labelAr}")
                            setTextViewText(R.id.widget_next_prayer_time, FormatUtils.formatTime(sched.nextPrayer.adjustedEpochMillis, settings.timeZoneId, settings.use24Hour))
                            setTextViewText(R.id.widget_countdown, "المتبقي: ${FormatUtils.formatCountdown(sched.nextPrayer.adjustedEpochMillis - now)}")
                            setViewVisibility(R.id.widget_countdown, View.VISIBLE)
                            setViewVisibility(R.id.widget_progress_ring, View.VISIBLE)
                            setImageViewBitmap(R.id.widget_progress_ring, ringBitmap)
                        }
                        else -> { // CLASSIC
                            setTextViewText(R.id.widget_current_time, FormatUtils.formatTime(now, settings.timeZoneId, settings.use24Hour))
                            setTextViewText(R.id.widget_next_prayer_label, "القادمة: ${sched.nextPrayer.key.labelAr}")
                            setTextViewText(R.id.widget_next_prayer_time, FormatUtils.formatTime(sched.nextPrayer.adjustedEpochMillis, settings.timeZoneId, settings.use24Hour))
                            setTextViewText(R.id.widget_countdown, FormatUtils.formatCountdown(sched.nextPrayer.adjustedEpochMillis - now))
                            setViewVisibility(R.id.widget_countdown, View.VISIBLE)
                            setViewVisibility(R.id.widget_progress_ring, View.VISIBLE)
                            setImageViewBitmap(R.id.widget_progress_ring, ringBitmap)
                        }
                    }
                    setOnClickPendingIntent(R.id.widget_root, pi)
                }
                mgr.updateAppWidget(widgetId, views)
            }
        }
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

    companion object {
        const val ACTION_UPDATE_WIDGET = "com.mawaqeet.app.ACTION_UPDATE_WIDGET"

        fun requestRefresh(context: Context) {
            val intent = Intent(context, MawaqeetPrayerWidget::class.java).apply {
                action = ACTION_UPDATE_WIDGET
            }
            context.sendBroadcast(intent)
        }
    }
}
