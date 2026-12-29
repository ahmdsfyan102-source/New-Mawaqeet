package com.example.platform

import android.app.Service
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.content.res.Configuration
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.content.res.ResourcesCompat
import com.example.MawaqeetApp
import com.example.R
import com.example.data.local.AppSettingsEntity
import com.example.ui.theme.ThemeMode
import kotlinx.coroutines.*

/**
 * Optional "واذكروا الله" floating overlay foreground service.
 * Strictly displays ONLY the Dhikr text in a horizontal rounded rectangle,
 * dismisses immediately upon tap, plays optional sound only on appearance,
 * and stops cleanly if SYSTEM_ALERT_WINDOW is not granted.
 */
class FloatingDhikrService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var loopJob: Job? = null
    private var activeView: View? = null
    private val handler = Handler(Looper.getMainLooper())
    private var player: AudioPreviewPlayer? = null
    private var dhikrIndex = 0
    private val shuffleCycle = DhikrShuffleCycle()

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ReminderScheduler(this).ensureNotificationChannels()
        val largeIcon = NotificationIconHelper.roundedLargeIcon(this)
        val notification = NotificationCompat.Builder(this, NotificationChannels.ADHKAR_SERVICE)
            .setSmallIcon(R.drawable.ic_notif_adhkar)
            .apply { if (largeIcon != null) setLargeIcon(largeIcon) }
            .setContentTitle("واذكروا الله")
            .setContentText("تذكير الأذكار العائمة مفعّل محلياً")
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setOngoing(true)
            .build()
        startForeground(NOTIFICATION_ID, notification)

        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }

        loopJob?.cancel()
        loopJob = serviceScope.launch {
            val repo = (application as MawaqeetApp).container.repository
            while (isActive) {
                val s = repo.getSettingsOnce()
                if (!s.overlayEnabled || !Settings.canDrawOverlays(this@FloatingDhikrService)) {
                    stopSelf()
                    break
                }
                val list = repo.getEnabledFloatingDhikrsOnce()
                if (list.isNotEmpty()) {
                    val item = when (s.overlayOrderMode) {
                        "RANDOM" -> shuffleCycle.next(list)
                        else -> list[dhikrIndex++ % list.size]
                    }
                    showOverlayText(text = item.text, settings = s)
                }
                delay((s.overlayIntervalMinutes.coerceAtLeast(1)) * 60_000L)
            }
        }
        return START_STICKY
    }

    private fun showOverlayText(text: String, settings: AppSettingsEntity) {
        removeActiveView()
        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val sizeSp = listOf(12f, 14f, 16f, 18.5f, 21f).getOrElse(settings.overlayFontSizeStep) { 16f }
        val themeMode = ThemeMode.fromKey(settings.themeMode, settings.isDarkMode)
        val isDark = when (themeMode) {
            ThemeMode.LIGHT -> false
            ThemeMode.DARK -> true
            ThemeMode.SYSTEM -> (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
        }
        val customBg = parseOverlayColor(settings.appBgMode, settings.appBgColorHex)
        val baseBg = customBg ?: if (isDark) Color.parseColor("#332823") else Color.parseColor("#FAF6F0")
        val isLightSurface = (0.2126 * Color.red(baseBg) + 0.7152 * Color.green(baseBg) +
            0.0722 * Color.blue(baseBg)) / 255.0 >= 0.55
        val fgColor = if (isLightSurface) Color.parseColor("#3C1810") else Color.parseColor("#F4EDE4")
        val glassMode = settings.cardStyle == "GLASSMORPHISM"
        val alpha = settings.overlayAlpha.coerceIn(0.35f, 1f) * if (glassMode) 0.84f else 1f
        val bgWithAlpha = Color.argb(
            (alpha * 255).toInt().coerceIn(0, 255),
            Color.red(baseBg), Color.green(baseBg), Color.blue(baseBg)
        )
        val bg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(settings.cornerRadiusDp.coerceIn(4f, 32f))
            setColor(bgWithAlpha)
            setStroke(
                dp(if (glassMode) 1.5f else 1f).toInt(),
                Color.argb(if (glassMode) 190 else 115, 0xC6, 0x91, 0x36)
            )
        }
        val fontRes = when (settings.fontKey) {
            "CAIRO" -> R.font.cairo_regular
            "TAJAWAL" -> R.font.tajawal_regular
            "IBM_PLEX" -> R.font.ibm_plex_sans_arabic_regular
            "ALMARAI" -> R.font.almarai_regular
            "AMIRI" -> R.font.amiri_regular
            else -> R.font.thmanyah_sans_regular
        }
        val selectedTypeface = runCatching { ResourcesCompat.getFont(this, fontRes) }
            .getOrNull() ?: Typeface.DEFAULT
        val tv = TextView(this).apply {
            this.text = text
            setTextColor(fgColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
            typeface = selectedTypeface
            gravity = Gravity.CENTER
            setPadding(dp(20f).toInt(), dp(14f).toInt(), dp(20f).toInt(), dp(14f).toInt())
            setOnClickListener {
                player?.stop()
                removeActiveView()
            }
        }
        val container: View = if (settings.overlayLongTextMode == "SCROLL") {
            ScrollView(this).apply {
                background = bg
                addView(tv)
                setOnClickListener {
                    player?.stop()
                    removeActiveView()
                }
            }
        } else {
            tv.apply { background = bg }
        }
        val params = WindowManager.LayoutParams(
            (resources.displayMetrics.widthPixels * 0.86f).toInt(),
            if (settings.overlayLongTextMode == "SCROLL") dp(88f).toInt() else WindowManager.LayoutParams.WRAP_CONTENT,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = (if (settings.overlayPosition == "BOTTOM") Gravity.BOTTOM else Gravity.TOP) or Gravity.CENTER_HORIZONTAL
            y = dp(40f).toInt()
        }
        runCatching {
            wm.addView(container, params)
            activeView = container
            if (settings.overlaySoundEnabled) {
                player = AudioPreviewPlayer(this).also {
                    it.playPreview(
                        soundKey = settings.overlaySoundKey,
                        volume = settings.overlaySoundVolume,
                        customUri = settings.overlaySoundUri,
                        isAdhan = false,
                        usageCategory = AudioUsageCategory.NOTIFICATION
                    )
                }
            }
            if (settings.overlayHapticEnabled) HapticsHelper.lightTap(this, true)
            handler.postDelayed({ removeActiveView() }, settings.overlayDurationSeconds.coerceIn(10, 60) * 1000L)
        }
    }

    private fun parseOverlayColor(mode: String, hex: String): Int? {
        if (mode == "DEFAULT" || hex.isBlank()) return null
        val value = hex.trim().removePrefix("#")
        return runCatching {
            when (value.length) {
                6 -> Color.parseColor("#$value")
                8 -> Color.parseColor("#$value")
                else -> null
            }
        }.getOrNull()
    }

    private fun removeActiveView() {
        val v = activeView ?: return
        activeView = null
        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
        runCatching { wm.removeView(v) }
    }

    private fun dp(v: Float): Float = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics)

    override fun onDestroy() {
        loopJob?.cancel()
        serviceScope.cancel()
        handler.removeCallbacksAndMessages(null)
        player?.stop()
        removeActiveView()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val NOTIFICATION_ID = 7731
    }
}

/**
 * Pure non-repeating Fisher-Yates shuffle cycle so every enabled Dhikr appears once
 * before any item repeats, while safely adapting when items are added or removed.
 */
class DhikrShuffleCycle(private val random: kotlin.random.Random = kotlin.random.Random.Default) {
    private val queue = ArrayDeque<Long>()
    private var lastShownId: Long? = null

    fun <T> next(items: List<T>, idSelector: (T) -> Long): T {
        require(items.isNotEmpty()) { "items must not be empty" }
        if (items.size == 1) {
            val single = items.first()
            lastShownId = idSelector(single)
            return single
        }
        val byId = items.associateBy(idSelector)
        // Drop any IDs that are no longer enabled/present
        val iter = queue.iterator()
        while (iter.hasNext()) {
            if (iter.next() !in byId) iter.remove()
        }
        if (queue.isEmpty()) {
            val shuffled = byId.keys.toMutableList()
            for (i in shuffled.lastIndex downTo 1) {
                val j = random.nextInt(i + 1)
                val tmp = shuffled[i]
                shuffled[i] = shuffled[j]
                shuffled[j] = tmp
            }
            // Avoid immediately repeating the previous cycle's final item
            if (shuffled.size > 1 && shuffled.first() == lastShownId) {
                val tmp = shuffled[0]
                shuffled[0] = shuffled[1]
                shuffled[1] = tmp
            }
            queue.addAll(shuffled)
        }
        val chosenId = queue.removeFirst()
        lastShownId = chosenId
        return byId.getValue(chosenId)
    }

    fun next(items: List<com.example.data.local.DhikrItemEntity>): com.example.data.local.DhikrItemEntity =
        next(items) { it.id }
}
