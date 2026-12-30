package com.example.platform

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.MawaqeetApp
import com.example.R
import com.example.data.local.SakinahActiveSessionEntity
import com.example.domain.format.FormatUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Lightweight Foreground Guard Service running ONLY while an active Sakinah session exists.
 *
 * Strictly separates:
 * 1. Mandatory OS foreground-service notification (`NOTIFICATION_ID = 7721`, `ch_sakinah_guard`,
 *    low importance, silent, minimal status text required by Android while service runs).
 * 2. Optional persistent countdown notification (`COUNTDOWN_NOTIFICATION_ID = 7722`, `ch_sakinah_countdown`,
 *    controlled exclusively by `settings.sakinahCountdownNotifEnabled` / «إظهار إشعار الوقت المتبقي»).
 *    Updating every 1s in HH:MM:SS strictly from authoritative session timestamps.
 *    Disabling it cancels ONLY the countdown notification — never the lock session or lock screen!
 */
class SakinahGuardService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var monitorJob: Job? = null
    private var receiverRegistered = false

    private val systemEventReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_USER_PRESENT, Intent.ACTION_SCREEN_ON -> {
                    scope.launch {
                        checkAndEnforce(restoreFullPhone = true, reason = "UNLOCK_RESTORE")
                        SakinahAccessibilityService.instance?.enforceIfSessionActive("UNLOCK_RESTORE")
                    }
                }
                Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED -> {
                    scope.launch {
                        checkAndEnforce(restoreFullPhone = false, reason = "CLOCK_CHANGED")
                    }
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        ensureChannels(this)
        if (!receiverRegistered) {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_USER_PRESENT)
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_TIME_CHANGED)
                addAction(Intent.ACTION_TIMEZONE_CHANGED)
            }
            runCatching {
                ContextCompat.registerReceiver(
                    this,
                    systemEventReceiver,
                    filter,
                    ContextCompat.RECEIVER_NOT_EXPORTED
                )
                receiverRegistered = true
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(
            NOTIFICATION_ID,
            buildServiceNotification("خدمة حماية سكينة نشطة", "تعمل فقط أثناء الجلسة الحالية")
        )
        if (monitorJob?.isActive != true) {
            monitorJob = scope.launch {
                var tick = 0
                while (isActive) {
                    val stillActive = checkAndEnforce(
                        restoreFullPhone = false,
                        reason = "GUARD_TICK",
                        fullReconcile = (tick % 3 == 0)
                    )
                    if (!stillActive) {
                        cancelCountdownNotification(this@SakinahGuardService)
                        SakinahOverlayEnforcer.dismiss()
                        stopSelf()
                        break
                    }
                    tick++
                    delay(1_000L)
                }
            }
        }
        return START_STICKY
    }

    private suspend fun checkAndEnforce(
        restoreFullPhone: Boolean,
        reason: String,
        fullReconcile: Boolean = true
    ): Boolean {
        val app = applicationContext as? MawaqeetApp ?: return false
        val db = app.container.database
        val settings = db.settingsDao().getSettingsOnce() ?: return false
        if (!settings.sakinahEnabled) return false

        val auth = if (fullReconcile || restoreFullPhone) {
            SakinahSessionAuthority.reconcile(this, reason)
        } else {
            SakinahSessionAuthority.state.value
        }
        val primary = auth.primarySession ?: return false

        val nowWall = System.currentTimeMillis()
        val liveRemainingMs = primary.endEpochMillis?.let { (it - nowWall).coerceAtLeast(0L) }
            ?: auth.effectiveRemainingMillis
        if (liveRemainingMs == 0L && primary.endEpochMillis != null) {
            // Expiry reached — run full authority reconciliation immediately so completion fires once
            SakinahSessionAuthority.reconcile(this, "EXACT_EXPIRY")
            return false
        }

        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        // 1. Optional countdown notification (HH:MM:SS) — separate from mandatory service notification
        if (settings.sakinahCountdownNotifEnabled) {
            val formatted = liveRemainingMs?.let { SakinahBlockActivity.formatSakinahHms(it) } ?: "جلسة مفتوحة"
            val scopeLabel = buildScopeSummary(primary)
            val extraNotice = when {
                auth.clockTamperDetected -> " • تنبيه ساعة"
                auth.restoredAfterReboot && !auth.accessibilityConnected -> " • بانتظار خدمة الوصول"
                else -> ""
            }
            runCatching {
                nm.notify(
                    COUNTDOWN_NOTIFICATION_ID,
                    buildCountdownNotification(
                        title = primary.title.ifBlank { settings.sakinahLockName },
                        content = "الوقت المتبقي: $formatted • $scopeLabel$extraNotice"
                    )
                )
            }
        } else {
            cancelCountdownNotification(this)
        }

        if (fullReconcile || restoreFullPhone) {
            if (SakinahAccessibilityService.instance != null && (restoreFullPhone || primary.restrictionScope == SakinahUsageMonitor.SCOPE_FULL_PHONE)) {
                SakinahAccessibilityService.instance?.enforceIfSessionActive(reason)
            } else if (restoreFullPhone &&
                primary.restrictionScope == SakinahUsageMonitor.SCOPE_FULL_PHONE &&
                primary.activeAuthorizedPackage.isNullOrBlank() &&
                !SakinahBlockActivity.isInForeground
            ) {
                val decision = decisionFromSession(primary, settings.sakinahBlockPhrase, reason)
                SakinahOverlayEnforcer.dismiss()
                runCatching { startActivity(SakinahBlockActivity.createIntent(this, decision)) }
            }
        }
        return true
    }

    private fun buildScopeSummary(s: SakinahActiveSessionEntity): String = when {
        s.restrictionScope == SakinahUsageMonitor.SCOPE_FULL_PHONE && s.enableWebsiteBlocking -> "قفل شامل + مواقع"
        s.restrictionScope == SakinahUsageMonitor.SCOPE_FULL_PHONE -> "قفل كامل للهاتف"
        s.enableAppBlocking && s.enableWebsiteBlocking -> "تطبيقات + مواقع"
        s.enableWebsiteBlocking -> "قفل المواقع فقط"
        else -> "قفل التطبيقات فقط"
    }

    private fun decisionFromSession(s: SakinahActiveSessionEntity, defaultPhrase: String, reason: String) =
        SakinahBlockDecision(
            shouldBlock = true,
            title = s.title.ifBlank { "جلسة سكينة نشطة" },
            message = s.customMessage.ifBlank { defaultPhrase.ifBlank { "توقف قليلاً وركّز على ما ينفعك" } },
            strict = s.mode == "STRICT",
            fullPhone = s.restrictionScope == SakinahUsageMonitor.SCOPE_FULL_PHONE,
            reasonType = reason,
            endEpochMillis = s.endEpochMillis,
            sessionId = s.id
        )

    private fun openSakinahPi(reqCode: Int): PendingIntent = PendingIntent.getActivity(
        this,
        reqCode,
        Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(PrayerCountdownNotifier.EXTRA_OPEN_ROUTE, "sakinah")
        },
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun buildServiceNotification(title: String, content: String): Notification {
        val largeIcon = NotificationIconHelper.roundedLargeIcon(this)
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notif_sakinah)
            .apply { if (largeIcon != null) setLargeIcon(largeIcon) }
            .setContentTitle(title)
            .setContentText(content)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(openSakinahPi(NOTIFICATION_ID))
            .build()
    }

    private fun buildCountdownNotification(title: String, content: String): Notification {
        val largeIcon = NotificationIconHelper.roundedLargeIcon(this)
        return NotificationCompat.Builder(this, COUNTDOWN_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notif_sakinah)
            .apply { if (largeIcon != null) setLargeIcon(largeIcon) }
            .setContentTitle(title)
            .setContentText(content)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setContentIntent(openSakinahPi(COUNTDOWN_NOTIFICATION_ID))
            .build()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        cancelCountdownNotification(this)
        monitorJob?.cancel()
        if (receiverRegistered) {
            runCatching { unregisterReceiver(systemEventReceiver) }
            receiverRegistered = false
        }
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val CHANNEL_ID = "ch_sakinah_guard"
        const val COUNTDOWN_CHANNEL_ID = "ch_sakinah_countdown"
        const val NOTIFICATION_ID = 7721
        const val COUNTDOWN_NOTIFICATION_ID = 7722

        fun ensureChannels(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "خدمة مراقبة سكينة (إلزامية أثناء الجلسة)",
                    NotificationManager.IMPORTANCE_MIN
                ).apply {
                    description = "إشعار صامت يتطلبه أندرويد لإبقاء حماية سكينة تعمل أثناء الجلسة فقط"
                    setShowBadge(false)
                    enableVibration(false)
                    setSound(null, null)
                }
            )
            nm.createNotificationChannel(
                NotificationChannel(
                    COUNTDOWN_CHANNEL_ID,
                    "إشعار الوقت المتبقي لسكينة (اختياري)",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "يعرض العد التنازلي للوقت المتبقي عند تفعيل «إظهار إشعار الوقت المتبقي»"
                    setShowBadge(false)
                    enableVibration(false)
                    setSound(null, null)
                }
            )
        }

        fun ensureChannel(context: Context) = ensureChannels(context)

        fun cancelCountdownNotification(context: Context) {
            runCatching {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.cancel(COUNTDOWN_NOTIFICATION_ID)
            }
        }

        fun ensureRunning(context: Context) {
            runCatching {
                ensureChannels(context)
                val intent = Intent(context, SakinahGuardService::class.java)
                ContextCompat.startForegroundService(context.applicationContext, intent)
            }
        }

        fun stop(context: Context) {
            runCatching {
                cancelCountdownNotification(context)
                context.applicationContext.stopService(Intent(context.applicationContext, SakinahGuardService::class.java))
            }
        }
    }
}
