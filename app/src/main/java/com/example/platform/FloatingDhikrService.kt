package com.example.platform

import android.app.Service
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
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
import com.example.MawaqeetApp
import com.example.R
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

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notification = NotificationCompat.Builder(this, NotificationChannels.ADHKAR)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("واذكروا الله")
            .setContentText("تذكير الأذكار العائمة مفعّل محلياً")
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .build()
        startForeground(7701, notification)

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
                        "RANDOM" -> list.random()
                        else -> list[dhikrIndex++ % list.size]
                    }
                    showOverlayText(item.text, s.overlayPosition, s.overlayDurationSeconds, s.overlayFontSizeStep, s.overlayAlpha, s.overlayLongTextMode, s.isDarkMode, s.overlaySoundEnabled, s.overlaySoundKey, s.overlaySoundVolume, s.overlayHapticEnabled)
                }
                delay((s.overlayIntervalMinutes.coerceAtLeast(1)) * 60_000L)
            }
        }
        return START_STICKY
    }

    private fun showOverlayText(
        text: String,
        position: String,
        durationSeconds: Int,
        fontSizeStep: Int,
        alpha: Float,
        longTextMode: String,
        isDark: Boolean,
        soundEnabled: Boolean,
        soundKey: String,
        soundVol: Float,
        hapticEnabled: Boolean
    ) {
        removeActiveView()
        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val sizeSp = listOf(12f, 14f, 16f, 18.5f, 21f).getOrElse(fontSizeStep) { 16f }
        val baseBg = if (isDark) Color.parseColor("#332823") else Color.parseColor("#FAF6F0")
        val fgColor = if (isDark) Color.parseColor("#F4EDE4") else Color.parseColor("#3C1810")
        val aInt = (alpha.coerceIn(0.35f, 1f) * 255).toInt()
        val bgWithAlpha = Color.argb(aInt, Color.red(baseBg), Color.green(baseBg), Color.blue(baseBg))

        val bg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(18f)
            setColor(bgWithAlpha)
            setStroke(dp(1f).toInt(), Color.parseColor("#73C0903C"))
        }

        val tv = TextView(this).apply {
            this.text = text
            setTextColor(fgColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
            gravity = Gravity.CENTER
            setPadding(dp(20f).toInt(), dp(14f).toInt(), dp(20f).toInt(), dp(14f).toInt())
            setOnClickListener {
                player?.stop()
                removeActiveView()
            }
        }

        val container: View = if (longTextMode == "SCROLL") {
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
            if (longTextMode == "SCROLL") dp(88f).toInt() else WindowManager.LayoutParams.WRAP_CONTENT,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = (if (position == "BOTTOM") Gravity.BOTTOM else Gravity.TOP) or Gravity.CENTER_HORIZONTAL
            y = dp(40f).toInt()
        }

        runCatching {
            wm.addView(container, params)
            activeView = container
            if (soundEnabled) {
                player = AudioPreviewPlayer(this).also { it.playPreview(soundKey, soundVol) }
            }
            if (hapticEnabled) HapticsHelper.lightTap(this, true)

            handler.postDelayed({
                removeActiveView()
            }, durationSeconds.coerceIn(10, 60) * 1000L)
        }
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
}
