package com.example.floating

import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.GestureDetector
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.MawaqeetApp
import com.example.R
import com.example.data.local.AppSettingsEntity
import com.example.platform.NotificationChannels
import com.example.platform.NotificationIconHelper
import com.example.platform.PrayerCountdownNotifier
import com.example.platform.ReminderScheduler
import com.example.ui.screens.settings.SettingsDestination
import com.example.ui.theme.AppFontOption
import com.example.ui.theme.CardStyleMode
import com.example.ui.theme.MawaqeetTheme
import com.example.ui.theme.ThemeMode
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest

/**
 * Mawaqeet Floating Ball ("كرة مواقيت") overlay foreground service.
 *
 * Features:
 * - Preserves the official MAWAQEET logo untouched inside a circular floating ball.
 * - Dragging, optional edge snapping, semicircular partial edge hiding with configurable idle delay.
 * - Single, Multi (space-aware RTL radial menu), and Smart (tap / double-tap / long-press) modes.
 * - Live Room-backed interactive Compose mini-windows (optional multi-window with max count).
 * - Proper keyboard focus toggling when typing inside Notes/Tasks mini-windows.
 * - Full Sakinah policy integration, rotation handling, temporary hide, and safe post-restore refresh.
 */
class FloatingBallService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mainHandler = Handler(Looper.getMainLooper())
    private lateinit var wm: WindowManager
    private lateinit var currentSettings: AppSettingsEntity

    private var ballView: ImageView? = null
    private var ballParams: WindowManager.LayoutParams? = null

    private var radialView: ComposeView? = null
    private var radialHost: FloatingOverlayLifecycleHost? = null
    private var radialOpen = false

    private data class OpenWindowEntry(
        var module: FloatingModuleId,
        val view: ComposeView,
        val host: FloatingOverlayLifecycleHost,
        val params: WindowManager.LayoutParams
    )

    private val openWindows = mutableListOf<OpenWindowEntry>()
    private var windowConfigs = mutableMapOf<String, FloatingWindowConfig>()
    private var lastModuleKey: String? = null
    private var isTemporarilyHidden = false
    private var isPartiallyHidden = false

    private val idleRunnable = Runnable { applyIdleState() }

    private val overlayType: Int
        get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ReminderScheduler(this).ensureNotificationChannels()
        startForeground(NOTIFICATION_ID, buildNotification())

        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_HIDE_TEMP -> {
                hideTemporarily()
                return START_STICKY
            }
            ACTION_SHOW -> {
                isTemporarilyHidden = false
                ballView?.visibility = View.VISIBLE
                resetIdleTimer()
                return START_STICKY
            }
            ACTION_REFRESH -> {
                refreshLayoutForBounds()
                return START_STICKY
            }
        }

        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }

        scope.launch {
            val repo = (application as MawaqeetApp).container.repository
            currentSettings = repo.getSettingsOnce()
            if (!currentSettings.floatingBallEnabled || !Settings.canDrawOverlays(this@FloatingBallService)) {
                stopSelf()
                return@launch
            }
            windowConfigs = FloatingBallGeometry.parseWindowConfigs(currentSettings.floatingBallWindowConfigsJson).toMutableMap()
            isTemporarilyHidden = currentSettings.floatingBallHiddenUntilMillis > System.currentTimeMillis()
            ensureBallView()
            applyBallAppearance()

            repo.settingsFlow.collectLatest { updated ->
                if (!updated.floatingBallEnabled || !Settings.canDrawOverlays(this@FloatingBallService)) {
                    stopSelf()
                    return@collectLatest
                }
                currentSettings = updated
                windowConfigs = FloatingBallGeometry.parseWindowConfigs(updated.floatingBallWindowConfigsJson).toMutableMap()
                applyBallAppearance()
                updateNotificationIfNeeded()
                refreshLayoutForBounds()
            }
        }

        return START_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        closeRadialMenu()
        refreshLayoutForBounds()
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(idleRunnable)
        closeRadialMenu()
        closeAllWindows()
        removeBallView()
        scope.cancel()
        super.onDestroy()
    }

    private fun buildNotification(): android.app.Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            901,
            Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val toggleIntent = PendingIntent.getService(
            this,
            902,
            Intent(this, FloatingBallService::class.java).apply {
                action = if (isTemporarilyHidden) ACTION_SHOW else ACTION_HIDE_TEMP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this,
            903,
            Intent(this, FloatingBallService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val largeIcon = NotificationIconHelper.roundedLargeIcon(this)
        return NotificationCompat.Builder(this, NotificationChannels.ADHKAR_SERVICE)
            .setSmallIcon(R.drawable.ic_notif_mawaqeet)
            .apply { if (largeIcon != null) setLargeIcon(largeIcon) }
            .setContentTitle("كرة مواقيت")
            .setContentText(if (isTemporarilyHidden) "مخفية مؤقتاً — اضغط للإظهار" else "النوافذ المصغّرة السريعة جاهزة")
            .setContentIntent(openAppIntent)
            .addAction(0, if (isTemporarilyHidden) "إظهار" else "إخفاء", toggleIntent)
            .addAction(0, "إيقاف", stopIntent)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .build()
    }

    private fun updateNotificationIfNeeded() {
        runCatching {
            val nm = getSystemService(NOTIFICATION_SERVICE) as android.app.NotificationManager
            nm.notify(NOTIFICATION_ID, buildNotification())
        }
    }

    private fun screenBounds(): Pair<Float, Float> {
        val dm = resources.displayMetrics
        return dm.widthPixels.toFloat() to dm.heightPixels.toFloat()
    }

    private fun dp(value: Float): Int = (value * resources.displayMetrics.density).roundToInt()

    private fun statusBarInsetPx(): Float {
        val id = resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (id > 0) resources.getDimensionPixelSize(id).toFloat() else dp(24f).toFloat()
    }

    private fun navBarInsetPx(): Float {
        val id = resources.getIdentifier("navigation_bar_height", "dimen", "android")
        return if (id > 0) resources.getDimensionPixelSize(id).toFloat() else dp(24f).toFloat()
    }

    private fun ensureBallView() {
        if (ballView != null) return
        val sizePx = dp(currentSettings.floatingBallSizeDp.coerceIn(42f, 84f))
        val (boundsW, boundsH) = screenBounds()
        val insetTop = statusBarInsetPx()
        val insetBottom = navBarInsetPx()

        val initialX = currentSettings.floatingBallPosXFrac.coerceIn(0f, 1f) * (boundsW - sizePx).coerceAtLeast(0f)
        val initialY = currentSettings.floatingBallPosYFrac.coerceIn(0f, 1f) * (boundsH - sizePx - insetBottom).coerceAtLeast(insetTop)
        val clamped = FloatingBallGeometry.clampToBounds(initialX, initialY, sizePx.toFloat(), sizePx.toFloat(), boundsW, boundsH, insetTop, insetBottom)

        val img = ImageView(this).apply {
            // Official MAWAQEET logo preserved untouched
            setImageResource(R.drawable.mawaqeet_logo)
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.OVAL
                setStroke(dp(1.5f), android.graphics.Color.parseColor("#C69136"))
            }
            clipToOutline = true
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(view: View, outline: android.graphics.Outline) {
                    outline.setOval(0, 0, view.width, view.height)
                }
            }
            elevation = dp(8f).toFloat()
            contentDescription = "كرة مواقيت"
            visibility = if (isTemporarilyHidden) View.GONE else View.VISIBLE
        }

        val params = WindowManager.LayoutParams(
            sizePx,
            sizePx,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = clamped.x.roundToInt()
            y = clamped.y.roundToInt()
        }

        val gestureDetector = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                handleBallTap()
                return true
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                if (currentSettings.floatingBallMode == FloatingBallMode.SMART.key) {
                    executeSmartAction(FloatingSmartAction.fromKey(currentSettings.floatingBallSmartDoubleTapAction))
                }
                return true
            }

            override fun onLongPress(e: MotionEvent) {
                if (currentSettings.floatingBallHapticEnabled) {
                    img.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                }
                if (currentSettings.floatingBallMode == FloatingBallMode.SMART.key) {
                    executeSmartAction(FloatingSmartAction.fromKey(currentSettings.floatingBallSmartLongPressAction))
                } else {
                    openRouteInApp(SettingsDestination.routeFor(SettingsDestination.FLOATING_BALL))
                }
            }
        })

        var downRawX = 0f
        var downRawY = 0f
        var startX = 0
        var startY = 0
        var dragging = false

        img.setOnTouchListener { _, event ->
            gestureDetector.onTouchEvent(event)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    wakeFromIdle()
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startX = params.x
                    startY = params.y
                    dragging = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    if (!dragging && (abs(dx) > dp(6f) || abs(dy) > dp(6f))) {
                        dragging = true
                        closeRadialMenu()
                    }
                    if (dragging) {
                        val (w, h) = screenBounds()
                        val pt = FloatingBallGeometry.clampToBounds(
                            startX + dx, startY + dy,
                            params.width.toFloat(), params.height.toFloat(),
                            w, h, statusBarInsetPx(), navBarInsetPx()
                        )
                        params.x = pt.x.roundToInt()
                        params.y = pt.y.roundToInt()
                        runCatching { wm.updateViewLayout(img, params) }
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (dragging) {
                        val (w, h) = screenBounds()
                        val (targetX, edgeSide) = if (currentSettings.floatingBallEdgeSnapEnabled) {
                            FloatingBallGeometry.snapToEdgeX(params.x.toFloat(), params.width.toFloat(), w, marginPx = dp(6f).toFloat())
                        } else {
                            params.x.toFloat() to FloatingEdgeSide.FREE
                        }
                        params.x = targetX.roundToInt()
                        runCatching { wm.updateViewLayout(img, params) }
                        persistBallPosition(params.x / (w - params.width).coerceAtLeast(1f), params.y / (h - params.height).coerceAtLeast(1f), edgeSide)
                    }
                    resetIdleTimer()
                    true
                }
                else -> false
            }
        }

        ballView = img
        ballParams = params
        runCatching { wm.addView(img, params) }
        resetIdleTimer()
    }

    private fun applyBallAppearance() {
        val view = ballView ?: return
        val params = ballParams ?: return
        val sizePx = dp(currentSettings.floatingBallSizeDp.coerceIn(42f, 84f))
        if (params.width != sizePx || params.height != sizePx) {
            params.width = sizePx
            params.height = sizePx
            runCatching { wm.updateViewLayout(view, params) }
        }
        view.visibility = if (isTemporarilyHidden) View.GONE else View.VISIBLE
        if (!isPartiallyHidden) {
            view.alpha = if (radialOpen || openWindows.isNotEmpty()) {
                currentSettings.floatingBallActiveAlpha
            } else {
                currentSettings.floatingBallNormalAlpha
            }.coerceIn(0.25f, 1f)
        }
    }

    private fun wakeFromIdle() {
        mainHandler.removeCallbacks(idleRunnable)
        val view = ballView ?: return
        val params = ballParams ?: return
        if (isPartiallyHidden) {
            isPartiallyHidden = false
            val (w, _) = screenBounds()
            val snapLeft = (params.x + params.width / 2f) < w / 2f
            params.x = if (snapLeft) dp(6f) else (w - params.width - dp(6f)).roundToInt().coerceAtLeast(0)
            runCatching { wm.updateViewLayout(view, params) }
        }
        view.alpha = currentSettings.floatingBallActiveAlpha.coerceIn(0.35f, 1f)
    }

    private fun resetIdleTimer() {
        mainHandler.removeCallbacks(idleRunnable)
        val delayMs = (currentSettings.floatingBallIdleDelaySeconds.coerceIn(2, 120)) * 1000L
        mainHandler.postDelayed(idleRunnable, delayMs)
    }

    private fun applyIdleState() {
        if (radialOpen || isTemporarilyHidden) return
        val view = ballView ?: return
        val params = ballParams ?: return
        view.alpha = currentSettings.floatingBallIdleAlpha.coerceIn(0.2f, 1f)
        if (currentSettings.floatingBallPartialHideEnabled && currentSettings.floatingBallEdgeSnapEnabled && openWindows.isEmpty()) {
            val (w, _) = screenBounds()
            val snapLeft = (params.x + params.width / 2f) < w / 2f
            params.x = FloatingBallGeometry.partialHideX(params.width.toFloat(), w, snapLeft).roundToInt()
            isPartiallyHidden = true
            runCatching { wm.updateViewLayout(view, params) }
        }
    }

    private fun handleBallTap() {
        wakeFromIdle()
        if (currentSettings.floatingBallHapticEnabled) {
            ballView?.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }
        if (isPartiallyHidden) return
        when (currentSettings.floatingBallMode) {
            FloatingBallMode.SINGLE.key -> {
                val mod = FloatingModuleId.fromKey(currentSettings.floatingBallSingleModule) ?: FloatingModuleId.TASBEEH
                openModuleOrFallback(mod)
            }
            FloatingBallMode.MULTI.key -> toggleRadialMenu()
            else -> executeSmartAction(FloatingSmartAction.fromKey(currentSettings.floatingBallSmartTapAction))
        }
        resetIdleTimer()
    }

    private fun executeSmartAction(action: FloatingSmartAction) {
        when (action) {
            FloatingSmartAction.NONE -> Unit
            FloatingSmartAction.RADIAL -> toggleRadialMenu()
            FloatingSmartAction.LAST_MODULE -> {
                val last = FloatingModuleId.fromKey(lastModuleKey)
                    ?: FloatingBallGeometry.parseModuleOrder(currentSettings.floatingBallModulesCsv).firstOrNull()
                    ?: FloatingModuleId.TASBEEH
                openModuleOrFallback(last)
            }
            FloatingSmartAction.SINGLE_MODULE -> {
                val mod = FloatingModuleId.fromKey(currentSettings.floatingBallSingleModule) ?: FloatingModuleId.TASBEEH
                openModuleOrFallback(mod)
            }
            FloatingSmartAction.MINIMIZE_ALL -> closeAllWindows()
            FloatingSmartAction.HIDE_TEMP -> hideTemporarily()
            FloatingSmartAction.OPEN_APP -> openRouteInApp("home")
            FloatingSmartAction.OPEN_SETTINGS -> openRouteInApp(SettingsDestination.routeFor(SettingsDestination.FLOATING_BALL))
        }
    }

    private fun toggleRadialMenu() {
        if (radialOpen) closeRadialMenu() else openRadialMenu()
    }

    private fun openRadialMenu() {
        closeRadialMenu()
        val bp = ballParams ?: return
        val (w, h) = screenBounds()
        val enabled = FloatingBallGeometry.parseModuleOrder(currentSettings.floatingBallModulesCsv).take(8)
        val itemSizePx = dp(56f).toFloat()
        val radiusPx = dp(104f).toFloat()
        val positions = FloatingBallGeometry.computeRadialPositions(
            ballCenterX = bp.x + bp.width / 2f,
            ballCenterY = bp.y + bp.height / 2f,
            itemCount = enabled.size,
            radiusPx = radiusPx,
            itemSizePx = itemSizePx,
            boundsW = w,
            boundsH = h,
            insetTop = statusBarInsetPx(),
            insetBottom = navBarInsetPx()
        )

        val host = FloatingOverlayLifecycleHost()
        val isDark = resolveIsDark(currentSettings.floatingBallAppearanceMode)
        val cv = ComposeView(this).apply {
            setContent {
                MawaqeetTheme(
                    activeFont = AppFontOption.fromKey(currentSettings.fontKey),
                    isDark = isDark,
                    cardStyle = CardStyleMode.fromKey(currentSettings.cardStyle)
                ) {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                        Box(modifier = Modifier.fillMaxSize()) {
                            // Dismiss backdrop
                            Surface(
                                color = androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.08f),
                                modifier = Modifier.fillMaxSize(),
                                onClick = { closeRadialMenu() }
                            ) {}
                            enabled.forEachIndexed { idx, mod ->
                                val pt = positions.getOrNull(idx) ?: return@forEachIndexed
                                Surface(
                                    onClick = {
                                        closeRadialMenu()
                                        openModuleOrFallback(mod)
                                    },
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.surface,
                                    shadowElevation = 6.dp,
                                    modifier = Modifier
                                        .offset { androidx.compose.ui.unit.IntOffset(pt.x.roundToInt(), pt.y.roundToInt()) }
                                        .size(56.dp)
                                ) {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.Center,
                                        modifier = Modifier.padding(2.dp)
                                    ) {
                                        Icon(mod.icon, contentDescription = mod.labelAr, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                                        Text(mod.labelAr, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        host.attachTo(cv)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )
        radialView = cv
        radialHost = host
        radialOpen = true
        runCatching { wm.addView(cv, params) }
    }

    private fun closeRadialMenu() {
        radialView?.let { v -> runCatching { wm.removeView(v) } }
        radialHost?.destroy()
        radialView = null
        radialHost = null
        radialOpen = false
    }

    private fun openModuleOrFallback(module: FloatingModuleId) {
        lastModuleKey = module.key
        if (!module.supportsMiniWindow) {
            openRouteInApp(module.route)
            return
        }
        val existing = openWindows.firstOrNull { it.module == module }
        if (existing != null) {
            // Bring to front
            runCatching {
                wm.removeView(existing.view)
                wm.addView(existing.view, existing.params)
            }
            return
        }
        val maxWin = if (currentSettings.floatingBallMultiWindowEnabled) {
            currentSettings.floatingBallMaxWindows.coerceIn(1, 3)
        } else 1
        while (openWindows.size >= maxWin) {
            val oldest = openWindows.removeAt(0)
            runCatching { wm.removeView(oldest.view) }
            oldest.host.destroy()
        }
        addMiniWindow(module)
    }

    private fun addMiniWindow(module: FloatingModuleId) {
        val db = (application as MawaqeetApp).container.database
        val cfg = windowConfigs[module.key] ?: FloatingWindowConfig(module.defaultWidthDp, module.defaultHeightDp)
        val (w, h) = screenBounds()
        val winW = dp(cfg.widthDp).coerceAtMost((w * 0.94f).roundToInt())
        val winH = dp(cfg.heightDp).coerceAtMost((h * 0.72f).roundToInt())
        val clamped = FloatingBallGeometry.clampToBounds(
            x = cfg.xFrac * (w - winW).coerceAtLeast(0f),
            y = cfg.yFrac * (h - winH - navBarInsetPx()).coerceAtLeast(statusBarInsetPx()),
            itemW = winW.toFloat(),
            itemH = winH.toFloat(),
            boundsW = w,
            boundsH = h,
            insetTop = statusBarInsetPx(),
            insetBottom = navBarInsetPx()
        )

        val host = FloatingOverlayLifecycleHost()
        val params = WindowManager.LayoutParams(
            winW,
            winH,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = clamped.x.roundToInt()
            y = clamped.y.roundToInt()
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        }

        val appearanceMode = if (currentSettings.floatingBallPerModuleStyle && cfg.appearanceMode.isNotBlank()) {
            cfg.appearanceMode
        } else {
            currentSettings.floatingBallAppearanceMode
        }
        val isDark = resolveIsDark(appearanceMode)
        val enabledModules = FloatingBallGeometry.parseModuleOrder(currentSettings.floatingBallModulesCsv)

        lateinit var entry: OpenWindowEntry
        val cv = ComposeView(this).apply {
            setContent {
                var activeModule by remember { mutableStateOf(module) }
                MawaqeetTheme(
                    activeFont = AppFontOption.fromKey(currentSettings.fontKey),
                    isDark = isDark,
                    cardStyle = CardStyleMode.fromKey(currentSettings.cardStyle)
                ) {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                        FloatingMiniWindowFrame(
                            module = activeModule,
                            enabledModules = enabledModules,
                            database = db,
                            settings = currentSettings,
                            opacity = cfg.opacity,
                            hapticEnabled = currentSettings.floatingBallHapticEnabled,
                            onSwitchModule = { target ->
                                if (!target.supportsMiniWindow) {
                                    removeWindow(entry)
                                    openRouteInApp(target.route)
                                } else {
                                    activeModule = target
                                    entry.module = target
                                    lastModuleKey = target.key
                                }
                            },
                            onMinimize = { removeWindow(entry) },
                            onClose = { removeWindow(entry) },
                            onOpenFullScreen = { route ->
                                removeWindow(entry)
                                openRouteInApp(route)
                            },
                            onDragBy = { dx, dy ->
                                val (sw, sh) = screenBounds()
                                val pt = FloatingBallGeometry.clampToBounds(
                                    params.x + dx, params.y + dy,
                                    params.width.toFloat(), params.height.toFloat(),
                                    sw, sh, statusBarInsetPx(), navBarInsetPx()
                                )
                                params.x = pt.x.roundToInt()
                                params.y = pt.y.roundToInt()
                                runCatching { wm.updateViewLayout(entry.view, params) }
                            },
                            onDragEnd = { persistWindowConfig(entry) },
                            onResizeBy = { dx, dy ->
                                val (sw, sh) = screenBounds()
                                params.width = (params.width + dx.roundToInt()).coerceIn(dp(240f), (sw * 0.96f).roundToInt())
                                params.height = (params.height + dy.roundToInt()).coerceIn(dp(220f), (sh * 0.78f).roundToInt())
                                runCatching { wm.updateViewLayout(entry.view, params) }
                            },
                            onResizeEnd = { persistWindowConfig(entry) },
                            onRequestTextInputFocus = { wantsFocus ->
                                params.flags = if (wantsFocus) {
                                    params.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
                                } else {
                                    params.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                                }
                                runCatching { wm.updateViewLayout(entry.view, params) }
                            }
                        )
                    }
                }
            }
        }
        entry = OpenWindowEntry(module, cv, host, params)
        host.attachTo(cv)
        openWindows.add(entry)
        runCatching { wm.addView(cv, params) }
        applyBallAppearance()
    }

    private fun removeWindow(entry: OpenWindowEntry) {
        if (openWindows.remove(entry)) {
            runCatching { wm.removeView(entry.view) }
            entry.host.destroy()
            applyBallAppearance()
            resetIdleTimer()
        }
    }

    private fun closeAllWindows() {
        openWindows.toList().forEach { entry ->
            runCatching { wm.removeView(entry.view) }
            entry.host.destroy()
        }
        openWindows.clear()
    }

    private fun removeBallView() {
        ballView?.let { v -> runCatching { wm.removeView(v) } }
        ballView = null
        ballParams = null
    }

    private fun refreshLayoutForBounds() {
        val (w, h) = screenBounds()
        val insetTop = statusBarInsetPx()
        val insetBottom = navBarInsetPx()
        val bv = ballView
        val bp = ballParams
        if (bv != null && bp != null) {
            val pt = FloatingBallGeometry.clampToBounds(bp.x.toFloat(), bp.y.toFloat(), bp.width.toFloat(), bp.height.toFloat(), w, h, insetTop, insetBottom)
            bp.x = pt.x.roundToInt()
            bp.y = pt.y.roundToInt()
            runCatching { wm.updateViewLayout(bv, bp) }
        }
        openWindows.forEach { entry ->
            val p = entry.params
            p.width = p.width.coerceAtMost((w * 0.96f).roundToInt())
            p.height = p.height.coerceAtMost((h * 0.78f).roundToInt())
            val pt = FloatingBallGeometry.clampToBounds(p.x.toFloat(), p.y.toFloat(), p.width.toFloat(), p.height.toFloat(), w, h, insetTop, insetBottom)
            p.x = pt.x.roundToInt()
            p.y = pt.y.roundToInt()
            runCatching { wm.updateViewLayout(entry.view, p) }
        }
    }

    private fun hideTemporarily() {
        isTemporarilyHidden = true
        closeRadialMenu()
        closeAllWindows()
        ballView?.visibility = View.GONE
        updateNotificationIfNeeded()
    }

    private fun openRouteInApp(route: String) {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra(PrayerCountdownNotifier.EXTRA_OPEN_ROUTE, route)
        }
        runCatching { startActivity(intent) }
    }

    private fun resolveIsDark(modeKey: String): Boolean {
        val mode = FloatingAppearanceMode.fromKey(modeKey)
        return when (mode) {
            FloatingAppearanceMode.LIGHT -> false
            FloatingAppearanceMode.DARK -> true
            FloatingAppearanceMode.SYSTEM -> (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
            FloatingAppearanceMode.FOLLOW_APP -> {
                val appTheme = ThemeMode.fromKey(currentSettings.themeMode, currentSettings.isDarkMode)
                when (appTheme) {
                    ThemeMode.LIGHT -> false
                    ThemeMode.DARK -> true
                    ThemeMode.SYSTEM -> (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
                }
            }
        }
    }

    private fun persistBallPosition(xFrac: Float, yFrac: Float, edgeSide: FloatingEdgeSide) {
        scope.launch(Dispatchers.IO) {
            val app = (application as MawaqeetApp).container
            val latest = app.repository.getSettingsOnce()
            app.database.settingsDao().upsertSettings(
                latest.copy(
                    floatingBallPosXFrac = xFrac.coerceIn(0f, 1f),
                    floatingBallPosYFrac = yFrac.coerceIn(0f, 1f),
                    floatingBallEdgeSide = edgeSide.key
                )
            )
        }
    }

    private fun persistWindowConfig(entry: OpenWindowEntry) {
        val (w, h) = screenBounds()
        val dens = resources.displayMetrics.density.coerceAtLeast(1f)
        val existing = windowConfigs[entry.module.key]
        val updated = FloatingWindowConfig(
            widthDp = (entry.params.width / dens).coerceIn(240f, 440f),
            heightDp = (entry.params.height / dens).coerceIn(220f, 560f),
            xFrac = (entry.params.x / (w - entry.params.width).coerceAtLeast(1f)).coerceIn(0f, 1f),
            yFrac = (entry.params.y / (h - entry.params.height).coerceAtLeast(1f)).coerceIn(0f, 1f),
            opacity = existing?.opacity ?: 0.96f,
            appearanceMode = existing?.appearanceMode ?: ""
        )
        windowConfigs[entry.module.key] = updated
        val serialized = FloatingBallGeometry.serializeWindowConfigs(windowConfigs)
        scope.launch(Dispatchers.IO) {
            val app = (application as MawaqeetApp).container
            val latest = app.repository.getSettingsOnce()
            app.database.settingsDao().upsertSettings(latest.copy(floatingBallWindowConfigsJson = serialized))
        }
    }

    companion object {
        const val NOTIFICATION_ID = 4910
        const val ACTION_START = "com.mawaqeet.app.ACTION_FLOATING_BALL_START"
        const val ACTION_STOP = "com.mawaqeet.app.ACTION_FLOATING_BALL_STOP"
        const val ACTION_REFRESH = "com.mawaqeet.app.ACTION_FLOATING_BALL_REFRESH"
        const val ACTION_HIDE_TEMP = "com.mawaqeet.app.ACTION_FLOATING_BALL_HIDE_TEMP"
        const val ACTION_SHOW = "com.mawaqeet.app.ACTION_FLOATING_BALL_SHOW"

        fun syncWithSettings(context: Context, settings: AppSettingsEntity) {
            if (settings.floatingBallEnabled && Settings.canDrawOverlays(context)) {
                val intent = Intent(context, FloatingBallService::class.java).apply { action = ACTION_START }
                runCatching { ContextCompat.startForegroundService(context, intent) }
            } else {
                stop(context)
            }
        }

        fun refreshIfRunning(context: Context, settings: AppSettingsEntity) {
            if (settings.floatingBallEnabled && Settings.canDrawOverlays(context)) {
                val intent = Intent(context, FloatingBallService::class.java).apply { action = ACTION_REFRESH }
                runCatching { context.startService(intent) }
            } else {
                stop(context)
            }
        }

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, FloatingBallService::class.java)) }
        }
    }
}
