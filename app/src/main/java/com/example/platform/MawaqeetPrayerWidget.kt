package com.example.platform

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.util.TypedValue
import android.widget.RemoteViews
import androidx.annotation.FontRes
import androidx.annotation.LayoutRes
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.res.ResourcesCompat
import com.example.MainActivity
import com.example.MawaqeetApp
import com.example.R
import com.example.data.local.AppSettingsEntity
import com.example.data.local.PrayerConfigEntity
import com.example.domain.calendar.HijriCalendar
import com.example.domain.format.FormatUtils
import com.example.domain.prayer.PrayerCalculator
import com.example.domain.prayer.PrayerKey
import com.example.ui.theme.ContrastUtils
import com.example.ui.theme.HighContrastDarkCard
import com.example.ui.theme.HighContrastDarkText
import com.example.ui.theme.HighContrastLightCard
import com.example.ui.theme.HighContrastLightText
import com.example.ui.theme.MutedGoldTextDay
import com.example.ui.theme.NightCard
import com.example.ui.theme.NightGoldText
import com.example.ui.theme.ThemeMode
import com.example.ui.theme.WarmIvoryCard
import com.example.ui.theme.accentColorByKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Shared engine for all 3 distinct MAWAQEET home-screen prayer widgets:
 * 1. MawaqeetPrayerWidget (Classic with progress ring + live Chronometer + refresh)
 * 2. MawaqeetMinimalWidget (Compact pill with next prayer + Chronometer)
 * 3. MawaqeetScheduleWidget (Full 5-prayer capsule row + Hijri + Calendar + refresh)
 *
 * Uses XML layout variants with native android:fontFamily attributes instead of
 * RemoteViews.setInt(..., "setTextAppearance", ...), which is NOT a remotable method
 * and causes launchers to reject the widget update.
 */
object MawaqeetWidgetRenderer {
    private const val TAG = "MawaqeetWidget"
    const val ACTION_UPDATE_WIDGET = "com.mawaqeet.app.ACTION_UPDATE_WIDGET"
    private val widgetScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    enum class Style { CLASSIC, MINIMAL, SCHEDULE }

    @LayoutRes
    fun resolveLayoutRes(style: Style, fontKey: String): Int = when (style) {
        Style.CLASSIC -> when (fontKey) {
            "CAIRO" -> R.layout.widget_prayer_cairo
            "TAJAWAL" -> R.layout.widget_prayer_tajawal
            "IBM_PLEX" -> R.layout.widget_prayer_ibm_plex
            "ALMARAI" -> R.layout.widget_prayer_almarai
            "AMIRI" -> R.layout.widget_prayer_amiri
            else -> R.layout.widget_prayer
        }
        Style.MINIMAL -> when (fontKey) {
            "CAIRO" -> R.layout.widget_prayer_minimal_cairo
            "TAJAWAL" -> R.layout.widget_prayer_minimal_tajawal
            "IBM_PLEX" -> R.layout.widget_prayer_minimal_ibm_plex
            "ALMARAI" -> R.layout.widget_prayer_minimal_almarai
            "AMIRI" -> R.layout.widget_prayer_minimal_amiri
            else -> R.layout.widget_prayer_minimal
        }
        Style.SCHEDULE -> when (fontKey) {
            "CAIRO" -> R.layout.widget_prayer_schedule_cairo
            "TAJAWAL" -> R.layout.widget_prayer_schedule_tajawal
            "IBM_PLEX" -> R.layout.widget_prayer_schedule_ibm_plex
            "ALMARAI" -> R.layout.widget_prayer_schedule_almarai
            "AMIRI" -> R.layout.widget_prayer_schedule_amiri
            else -> R.layout.widget_prayer_schedule
        }
    }

    @FontRes
    fun resolveFontResId(fontKey: String): Int = when (fontKey) {
        "CAIRO" -> R.font.cairo_bold
        "TAJAWAL" -> R.font.tajawal_bold
        "IBM_PLEX" -> R.font.ibm_plex_sans_arabic_bold
        "ALMARAI" -> R.font.almarai_bold
        "AMIRI" -> R.font.amiri_bold
        else -> R.font.thmanyah_sans_bold
    }

    /**
     * Pure RemoteViews builder used both by AppWidgetProvider updates and Robolectric
     * inflation/action-application regression tests.
     */
    fun buildRemoteViews(
        context: Context,
        settings: AppSettingsEntity,
        configs: List<PrayerConfigEntity>,
        style: Style,
        nowMillis: Long = System.currentTimeMillis(),
        widgetOptions: Bundle? = null
    ): RemoteViews {
        val sched = PrayerCalculator.calculateDay(
            nowMillis = nowMillis,
            latitude = settings.latitude,
            longitude = settings.longitude,
            timeZoneId = settings.timeZoneId,
            methodId = settings.calculationMethod,
            madhhabId = settings.madhhab,
            highLatitudeRuleId = settings.highLatitudeRule,
            configs = configs
        )

        val totalWindow = (sched.nextPrayer.adjustedEpochMillis - sched.previousPrayerMillis).coerceAtLeast(1L)
        val elapsed = (nowMillis - sched.previousPrayerMillis).coerceIn(0L, totalWindow)
        val progress = elapsed.toFloat() / totalWindow.toFloat()
        val remainingMs = (sched.nextPrayer.adjustedEpochMillis - nowMillis).coerceAtLeast(1_000L)
        val chronoBase = SystemClock.elapsedRealtime() + remainingMs

        val isDark = when (ThemeMode.fromKey(settings.themeMode, settings.isDarkMode)) {
            ThemeMode.LIGHT -> false
            ThemeMode.DARK -> true
            ThemeMode.SYSTEM -> (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
        }

        val isHighContrast = settings.highContrast
        val defaultCardArgb = when {
            isHighContrast && isDark -> HighContrastDarkCard.toArgb()
            isHighContrast && !isDark -> HighContrastLightCard.toArgb()
            isDark -> NightCard.toArgb()
            else -> WarmIvoryCard.toArgb()
        }
        val bgBaseRgb = if (isHighContrast) {
            defaultCardArgb
        } else {
            parseWidgetBackground("CUSTOM", settings.widgetBgColorHex)
                ?: parseWidgetBackground(settings.appBgMode, settings.appBgColorHex)
                ?: defaultCardArgb
        }
        val surfaceCompose = androidx.compose.ui.graphics.Color(bgBaseRgb)
        val surfaceIsDark = ContrastUtils.relativeLuminance(surfaceCompose) < 0.35

        val accentCompose = if (settings.widgetAccentKey == "IDENTITY") {
            if (surfaceIsDark) NightGoldText else MutedGoldTextDay
        } else {
            accentColorByKey(settings.widgetAccentKey).resolve(surfaceIsDark)
        }
        val minTextRatio = if (isHighContrast) 7.0 else 4.5
        val readableAccent = ContrastUtils.ensureReadableText(accentCompose, surfaceCompose, surfaceIsDark, minTextRatio).toArgb()
        val primaryTxt = ContrastUtils.onColor(
            surfaceCompose,
            darkText = if (isHighContrast) HighContrastLightText else androidx.compose.ui.graphics.Color(0xFF2B130C),
            lightText = if (isHighContrast) HighContrastDarkText else androidx.compose.ui.graphics.Color(0xFFF5EEE5)
        ).toArgb()

        val glassMode = settings.cardStyle == "GLASSMORPHISM" && !isHighContrast
        val transparency = if (isHighContrast) {
            settings.widgetTransparency.coerceIn(0.90f, 1.0f)
        } else {
            settings.widgetTransparency.coerceIn(0.50f, 1.0f) * if (glassMode) 0.84f else 1f
        }
        val bgAlpha = (transparency.coerceIn(0.40f, 1.0f) * 255).toInt()
        val borderAlpha = when {
            isHighContrast -> 240
            glassMode && surfaceIsDark -> 190
            glassMode -> 155
            surfaceIsDark -> 140
            else -> 115
        }
        val borderRgb = if (isHighContrast) {
            if (surfaceIsDark) Color.argb(borderAlpha, 0xEE, 0xC8, 0x78) else Color.argb(borderAlpha, 0x3C, 0x18, 0x10)
        } else {
            Color.argb(borderAlpha, 0xC6, 0x91, 0x36)
        }

        val (defaultW, defaultH) = when (style) {
            Style.CLASSIC -> 260 to 130
            Style.MINIMAL -> 230 to 70
            Style.SCHEDULE -> 300 to 145
        }
        val dims = WidgetSurfaceRenderer.resolveDimensionsDp(context, widgetOptions, defaultW, defaultH)
        val textScale = WidgetSurfaceRenderer.computeTextScale(dims, defaultW, defaultH)
        val roundedBg = WidgetSurfaceRenderer.drawRoundedBackground(
            widthDp = dims.widthDp,
            heightDp = dims.heightDp,
            density = context.resources.displayMetrics.density,
            cornerRadiusDp = settings.cornerRadiusDp.coerceIn(4f, 32f),
            fillColor = Color.argb(bgAlpha, Color.red(bgBaseRgb), Color.green(bgBaseRgb), Color.blue(bgBaseRgb)),
            borderColor = borderRgb,
            strokeWidthDp = if (isHighContrast) 2.0f else 1.25f
        )

        val openPrayersPi = PendingIntent.getActivity(
            context,
            100 + style.ordinal,
            Intent(context, MainActivity::class.java).apply {
                action = "com.mawaqeet.app.ACTION_OPEN_PRAYER_${style.name}"
                data = Uri.parse("mawaqeet://widget/prayer/${style.name}/open")
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(PrayerCountdownNotifier.EXTRA_OPEN_ROUTE, "obligatory_prayers")
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val openCalendarPi = PendingIntent.getActivity(
            context,
            200 + style.ordinal,
            Intent(context, MainActivity::class.java).apply {
                action = "com.mawaqeet.app.ACTION_OPEN_CALENDAR_${style.name}"
                data = Uri.parse("mawaqeet://widget/prayer/${style.name}/calendar")
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(PrayerCountdownNotifier.EXTRA_OPEN_ROUTE, "calendar")
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val refreshTargetClass = when (style) {
            Style.CLASSIC -> MawaqeetPrayerWidget::class.java
            Style.MINIMAL -> MawaqeetMinimalWidget::class.java
            Style.SCHEDULE -> MawaqeetScheduleWidget::class.java
        }
        val refreshPi = PendingIntent.getBroadcast(
            context,
            300 + style.ordinal,
            Intent(context, refreshTargetClass).apply {
                action = ACTION_UPDATE_WIDGET
                data = Uri.parse("mawaqeet://widget/prayer/${style.name}/refresh")
                setPackage(context.packageName)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val hijri = HijriCalendar.fromEpochMillis(nowMillis, settings.timeZoneId, settings.hijriOffset)
        val nowTime = FormatUtils.formatTime(nowMillis, settings.timeZoneId, settings.use24Hour)
        val nextTime = FormatUtils.formatTime(sched.nextPrayer.adjustedEpochMillis, settings.timeZoneId, settings.use24Hour)
        val layoutRes = resolveLayoutRes(style, settings.fontKey)

        return when (style) {
            Style.MINIMAL -> RemoteViews(context.packageName, layoutRes).apply {
                setImageViewBitmap(R.id.widget_bg_image, roundedBg)
                setTextViewText(R.id.widget_next_prayer_label, "القادمة: ${sched.nextPrayer.key.labelAr}")
                setTextColor(R.id.widget_next_prayer_label, readableAccent)
                setTextViewTextSize(R.id.widget_next_prayer_label, TypedValue.COMPLEX_UNIT_SP, 12f * textScale)
                setTextViewText(R.id.widget_next_prayer_time, nextTime)
                setTextColor(R.id.widget_next_prayer_time, primaryTxt)
                setTextViewTextSize(R.id.widget_next_prayer_time, TypedValue.COMPLEX_UNIT_SP, 18f * textScale)
                setTextColor(R.id.widget_chronometer, primaryTxt)
                setTextViewTextSize(R.id.widget_chronometer, TypedValue.COMPLEX_UNIT_SP, 14f * textScale)
                setChronometer(R.id.widget_chronometer, chronoBase, null, true)
                setChronometerCountDown(R.id.widget_chronometer, true)
                setOnClickPendingIntent(R.id.widget_root, openPrayersPi)
            }
            Style.SCHEDULE -> {
                val map = sched.prayers.associateBy { it.key }
                fun slotText(key: PrayerKey, label: String): String {
                    val t = map[key]?.adjustedEpochMillis?.let {
                        FormatUtils.formatTime(it, settings.timeZoneId, settings.use24Hour)
                    } ?: "--"
                    return "$label\n$t"
                }
                RemoteViews(context.packageName, layoutRes).apply {
                    setImageViewBitmap(R.id.widget_bg_image, roundedBg)
                    setTextViewText(R.id.widget_schedule_header, "مواقيت ${settings.cityNameAr.ifBlank { "اليوم" }}")
                    setTextColor(R.id.widget_schedule_header, primaryTxt)
                    setTextViewTextSize(R.id.widget_schedule_header, TypedValue.COMPLEX_UNIT_SP, 14f * textScale)
                    setTextViewText(R.id.widget_hijri_date, "${hijri.day} ${hijri.monthNameAr} ${hijri.year} هـ")
                    setTextColor(R.id.widget_hijri_date, readableAccent)
                    setTextViewTextSize(R.id.widget_hijri_date, TypedValue.COMPLEX_UNIT_SP, 11f * textScale)
                    setTextColor(R.id.widget_chronometer, readableAccent)
                    setTextViewTextSize(R.id.widget_chronometer, TypedValue.COMPLEX_UNIT_SP, 12f * textScale)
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
                        setTextViewTextSize(viewId, TypedValue.COMPLEX_UNIT_SP, 11f * textScale)
                    }
                    setTextColor(R.id.widget_calendar_btn, readableAccent)
                    setTextColor(R.id.widget_refresh_btn, readableAccent)
                    setOnClickPendingIntent(R.id.widget_root, openPrayersPi)
                    setOnClickPendingIntent(R.id.widget_prayer_click_area, openPrayersPi)
                    setOnClickPendingIntent(R.id.widget_calendar_btn, openCalendarPi)
                    setOnClickPendingIntent(R.id.widget_refresh_btn, refreshPi)
                }
            }
            Style.CLASSIC -> {
                val ringPx = (minOf(dims.widthDp, dims.heightDp) * 0.62f * context.resources.displayMetrics.density)
                    .toInt().coerceIn(144, 340)
                val ringBitmap = drawProgressRing(context, progress, surfaceIsDark, readableAccent, primaryTxt, settings.fontKey, ringPx)
                RemoteViews(context.packageName, layoutRes).apply {
                    setImageViewBitmap(R.id.widget_bg_image, roundedBg)
                    setTextViewText(R.id.widget_current_time, "$nowTime • ${hijri.day} ${hijri.monthNameAr}")
                    setTextColor(R.id.widget_current_time, primaryTxt)
                    setTextViewTextSize(R.id.widget_current_time, TypedValue.COMPLEX_UNIT_SP, 11f * textScale)
                    setTextViewText(R.id.widget_next_prayer_label, "القادمة: ${sched.nextPrayer.key.labelAr}")
                    setTextColor(R.id.widget_next_prayer_label, readableAccent)
                    setTextViewTextSize(R.id.widget_next_prayer_label, TypedValue.COMPLEX_UNIT_SP, 13f * textScale)
                    setTextViewText(R.id.widget_next_prayer_time, nextTime)
                    setTextColor(R.id.widget_next_prayer_time, primaryTxt)
                    setTextViewTextSize(R.id.widget_next_prayer_time, TypedValue.COMPLEX_UNIT_SP, 20f * textScale)
                    setTextColor(R.id.widget_chronometer, primaryTxt)
                    setTextViewTextSize(R.id.widget_chronometer, TypedValue.COMPLEX_UNIT_SP, 13f * textScale)
                    setChronometer(R.id.widget_chronometer, chronoBase, null, true)
                    setChronometerCountDown(R.id.widget_chronometer, true)
                    setImageViewBitmap(R.id.widget_progress_ring, ringBitmap)
                    setTextColor(R.id.widget_refresh_btn, readableAccent)
                    setOnClickPendingIntent(R.id.widget_root, openPrayersPi)
                    setOnClickPendingIntent(R.id.widget_prayer_click_area, openPrayersPi)
                    setOnClickPendingIntent(R.id.widget_progress_ring, openPrayersPi)
                    setOnClickPendingIntent(R.id.widget_refresh_btn, refreshPi)
                }
            }
        }
    }

    /** Updates all instances for a single provider style safely, isolating per-instance failures. */
    suspend fun updateProviderSuspend(
        context: Context,
        mgr: AppWidgetManager,
        ids: IntArray,
        style: Style
    ) {
        if (ids.isEmpty()) return
        val app = context.applicationContext as? MawaqeetApp ?: return
        val settings = app.container.repository.getSettingsOnce()
        val configs = app.container.repository.getAllPrayerConfigsOnce()
        val now = System.currentTimeMillis()
        ids.forEach { widgetId ->
            runCatching {
                val opts = runCatching { mgr.getAppWidgetOptions(widgetId) }.getOrNull()
                val views = buildRemoteViews(context, settings, configs, style, now, widgetOptions = opts)
                mgr.updateAppWidget(widgetId, views)
            }.onFailure { error ->
                Log.e(TAG, "Failed updating widget id=$widgetId style=$style", error)
            }
        }
    }

    suspend fun updateAllWidgetsSuspend(context: Context) {
        val mgr = AppWidgetManager.getInstance(context)
        val targets = listOf(
            MawaqeetPrayerWidget::class.java to Style.CLASSIC,
            MawaqeetMinimalWidget::class.java to Style.MINIMAL,
            MawaqeetScheduleWidget::class.java to Style.SCHEDULE
        )
        targets.forEach { (cls, style) ->
            runCatching {
                val ids = mgr.getAppWidgetIds(ComponentName(context, cls))
                if (ids.isNotEmpty()) updateProviderSuspend(context, mgr, ids, style)
            }.onFailure { error ->
                Log.e(TAG, "Failed updating widget provider $cls", error)
            }
        }
    }

    /**
     * BroadcastReceiver-safe async wrapper extending receiver lifetime via goAsync()
     * so Room queries finish reliably even when the app process is closed or restarted.
     */
    fun launchForReceiver(receiver: AppWidgetProvider, block: suspend () -> Unit) {
        val pendingResult = runCatching { receiver.goAsync() }.getOrNull()
        widgetScope.launch {
            try {
                block()
            } catch (error: Exception) {
                Log.e(TAG, "Widget async update failed", error)
            } finally {
                runCatching { pendingResult?.finish() }
            }
        }
    }

    fun updateProvider(
        context: Context,
        mgr: AppWidgetManager,
        ids: IntArray,
        style: Style
    ) {
        if (ids.isEmpty()) return
        val appContext = context.applicationContext
        widgetScope.launch {
            runCatching { updateProviderSuspend(appContext, mgr, ids, style) }
                .onFailure { Log.e(TAG, "Widget updateProvider failed for $style", it) }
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

    private fun drawProgressRing(
        context: Context,
        progress: Float,
        isDark: Boolean,
        activeColor: Int,
        textColor: Int,
        fontKey: String,
        size: Int = 200
    ): Bitmap {
        val safeSize = size.coerceIn(144, 340)
        val bmp = Bitmap.createBitmap(safeSize, safeSize, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val stroke = safeSize * 0.09f
        val pad = stroke
        val rect = RectF(pad, pad, safeSize - pad, safeSize - pad)
        val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = stroke
            color = if (isDark) Color.parseColor("#3D302A") else Color.parseColor("#DED4C6")
            strokeCap = Paint.Cap.ROUND
        }
        val activePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = stroke
            color = activeColor
            strokeCap = Paint.Cap.ROUND
        }
        val customTypeface = runCatching {
            ResourcesCompat.getFont(context, resolveFontResId(fontKey))
        }.getOrNull()
        val txtPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = textColor
            textSize = safeSize * 0.185f
            textAlign = Paint.Align.CENTER
            if (customTypeface != null) {
                typeface = customTypeface
            } else {
                isFakeBoldText = true
            }
        }
        canvas.drawArc(rect, 0f, 360f, false, trackPaint)
        canvas.drawArc(rect, -90f, progress.coerceIn(0f, 1f) * 360f, false, activePaint)
        val baseline = safeSize / 2f - (txtPaint.descent() + txtPaint.ascent()) / 2f
        canvas.drawText("${(progress * 100).toInt()}%", safeSize / 2f, baseline, txtPaint)
        return bmp
    }
}

class MawaqeetPrayerWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        if (appWidgetIds.isEmpty()) return
        val appContext = context.applicationContext
        MawaqeetWidgetRenderer.launchForReceiver(this) {
            MawaqeetWidgetRenderer.updateProviderSuspend(
                appContext, appWidgetManager, appWidgetIds, MawaqeetWidgetRenderer.Style.CLASSIC
            )
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        val appContext = context.applicationContext
        MawaqeetWidgetRenderer.launchForReceiver(this) {
            MawaqeetWidgetRenderer.updateProviderSuspend(
                appContext, appWidgetManager, intArrayOf(appWidgetId), MawaqeetWidgetRenderer.Style.CLASSIC
            )
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_UPDATE_WIDGET) {
            val appContext = context.applicationContext
            MawaqeetWidgetRenderer.launchForReceiver(this) {
                MawaqeetWidgetRenderer.updateAllWidgetsSuspend(appContext)
            }
        }
    }

    companion object {
        const val ACTION_UPDATE_WIDGET = MawaqeetWidgetRenderer.ACTION_UPDATE_WIDGET

        fun requestRefresh(context: Context) {
            val appContext = context.applicationContext
            val providers = listOf(
                MawaqeetPrayerWidget::class.java,
                MawaqeetMinimalWidget::class.java,
                MawaqeetScheduleWidget::class.java
            )
            providers.forEach { cls ->
                runCatching {
                    appContext.sendBroadcast(
                        Intent(appContext, cls).apply {
                            action = ACTION_UPDATE_WIDGET
                            setPackage(appContext.packageName)
                        }
                    )
                }.onFailure {
                    Log.e("MawaqeetWidget", "Failed requesting refresh for ${cls.simpleName}", it)
                }
            }
        }
    }
}

class MawaqeetMinimalWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        if (appWidgetIds.isEmpty()) return
        val appContext = context.applicationContext
        MawaqeetWidgetRenderer.launchForReceiver(this) {
            MawaqeetWidgetRenderer.updateProviderSuspend(
                appContext, appWidgetManager, appWidgetIds, MawaqeetWidgetRenderer.Style.MINIMAL
            )
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        val appContext = context.applicationContext
        MawaqeetWidgetRenderer.launchForReceiver(this) {
            MawaqeetWidgetRenderer.updateProviderSuspend(
                appContext, appWidgetManager, intArrayOf(appWidgetId), MawaqeetWidgetRenderer.Style.MINIMAL
            )
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == MawaqeetWidgetRenderer.ACTION_UPDATE_WIDGET) {
            val appContext = context.applicationContext
            val mgr = AppWidgetManager.getInstance(appContext)
            val ids = mgr.getAppWidgetIds(ComponentName(appContext, MawaqeetMinimalWidget::class.java))
            if (ids.isNotEmpty()) {
                MawaqeetWidgetRenderer.launchForReceiver(this) {
                    MawaqeetWidgetRenderer.updateProviderSuspend(
                        appContext, mgr, ids, MawaqeetWidgetRenderer.Style.MINIMAL
                    )
                }
            }
        }
    }
}

class MawaqeetScheduleWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        if (appWidgetIds.isEmpty()) return
        val appContext = context.applicationContext
        MawaqeetWidgetRenderer.launchForReceiver(this) {
            MawaqeetWidgetRenderer.updateProviderSuspend(
                appContext, appWidgetManager, appWidgetIds, MawaqeetWidgetRenderer.Style.SCHEDULE
            )
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        val appContext = context.applicationContext
        MawaqeetWidgetRenderer.launchForReceiver(this) {
            MawaqeetWidgetRenderer.updateProviderSuspend(
                appContext, appWidgetManager, intArrayOf(appWidgetId), MawaqeetWidgetRenderer.Style.SCHEDULE
            )
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == MawaqeetWidgetRenderer.ACTION_UPDATE_WIDGET) {
            val appContext = context.applicationContext
            val mgr = AppWidgetManager.getInstance(appContext)
            val ids = mgr.getAppWidgetIds(ComponentName(appContext, MawaqeetScheduleWidget::class.java))
            if (ids.isNotEmpty()) {
                MawaqeetWidgetRenderer.launchForReceiver(this) {
                    MawaqeetWidgetRenderer.updateProviderSuspend(
                        appContext, mgr, ids, MawaqeetWidgetRenderer.Style.SCHEDULE
                    )
                }
            }
        }
    }
}
