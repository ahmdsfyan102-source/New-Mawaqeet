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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Lightweight Foreground Guard Service running ONLY while an active Sakinah session exists.
 * - Keeps session state synchronized & expires ended sessions automatically
 * - Listens to ACTION_USER_PRESENT / ACTION_SCREEN_ON to restore FULL_PHONE restriction after unlock
 * - Stops itself cleanly the moment no active sessions remain (low battery impact)
 */
class SakinahGuardService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var monitorJob: Job? = null
    private var unlockReceiverRegistered = false

    private val screenUnlockReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_USER_PRESENT, Intent.ACTION_SCREEN_ON -> {
                    scope.launch { checkAndEnforce(restoreFullPhone = true, reason = "UNLOCK_RESTORE") }
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        ensureChannel(this)
        if (!unlockReceiverRegistered) {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_USER_PRESENT)
                addAction(Intent.ACTION_SCREEN_ON)
            }
            runCatching {
                ContextCompat.registerReceiver(
                    this,
                    screenUnlockReceiver,
                    filter,
                    ContextCompat.RECEIVER_NOT_EXPORTED
                )
                unlockReceiverRegistered = true
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(NOTIFICATION_ID, buildNotification("جلسة سكينة نشطة", "تتم مراقبة الجلسة محلياً"))
        if (monitorJob?.isActive != true) {
            monitorJob = scope.launch {
                while (isActive) {
                    val stillActive = checkAndEnforce(restoreFullPhone = false, reason = "GUARD_TICK")
                    if (!stillActive) {
                        stopSelf()
                        break
                    }
                    delay(15_000L)
                }
            }
        }
        return START_STICKY
    }

    private suspend fun checkAndEnforce(restoreFullPhone: Boolean, reason: String): Boolean {
        val app = applicationContext as? MawaqeetApp ?: return false
        val db = app.container.database
        val settings = db.settingsDao().getSettingsOnce() ?: return false
        if (!settings.sakinahEnabled) return false

        val now = System.currentTimeMillis()
        val sessions = db.sakinahDao().observeSessions().first()
        sessions.filter { it.isActive && it.endEpochMillis != null && it.endEpochMillis <= now }
            .forEach { db.sakinahDao().finishSession(it.id, "COMPLETED", now) }

        val primary = SakinahUsageMonitor.primaryActiveSession(sessions, now) ?: return false

        // Update silent ongoing guard notification
        val remaining = primary.endEpochMillis?.let { FormatUtils.formatCountdown((it - now).coerceAtLeast(0L)) } ?: "مفتوح المدة"
        val scopeLabel = if (primary.restrictionScope == SakinahUsageMonitor.SCOPE_FULL_PHONE) "تقييد كامل للهاتف" else "تقييد التطبيقات المختارة"
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        runCatching {
            nm.notify(NOTIFICATION_ID, buildNotification(primary.title.ifBlank { "جلسة سكينة نشطة" }, "$scopeLabel • المتبقي: $remaining"))
        }

        if (restoreFullPhone &&
            primary.restrictionScope == SakinahUsageMonitor.SCOPE_FULL_PHONE &&
            !SakinahBlockActivity.isInForeground
        ) {
            val decision = decisionFromSession(primary, settings.sakinahBlockPhrase, reason)
            runCatching { startActivity(SakinahBlockActivity.createIntent(this, decision)) }
        }
        return true
    }

    private fun decisionFromSession(s: SakinahActiveSessionEntity, defaultPhrase: String, reason: String) =
        SakinahBlockDecision(
            shouldBlock = true,
            title = s.title.ifBlank { "قفل سكينة الكامل" },
            message = s.customMessage.ifBlank { defaultPhrase.ifBlank { "توقف قليلاً وركّز على ما ينفعك" } },
            strict = s.mode == "STRICT",
            fullPhone = s.restrictionScope == SakinahUsageMonitor.SCOPE_FULL_PHONE,
            reasonType = reason,
            endEpochMillis = s.endEpochMillis,
            sessionId = s.id
        )

    private fun buildNotification(title: String, content: String): Notification {
        val openPi = PendingIntent.getActivity(
            this,
            NOTIFICATION_ID,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(PrayerCountdownNotifier.EXTRA_OPEN_ROUTE, "sakinah")
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notif_sakinah)
            .setContentTitle(title)
            .setContentText(content)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(openPi)
            .build()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        monitorJob?.cancel()
        if (unlockReceiverRegistered) {
            runCatching { unregisterReceiver(screenUnlockReceiver) }
            unlockReceiverRegistered = false
        }
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val CHANNEL_ID = "ch_sakinah_guard"
        const val NOTIFICATION_ID = 7721

        fun ensureChannel(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val ch = NotificationChannel(
                CHANNEL_ID,
                "مراقبة جلسة سكينة النشطة",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "إشعار صامت يظهر فقط أثناء جلسة سكينة النشطة"
                setShowBadge(false)
                enableVibration(false)
                setSound(null, null)
            }
            nm.createNotificationChannel(ch)
        }

        fun ensureRunning(context: Context) {
            runCatching {
                ensureChannel(context)
                val intent = Intent(context, SakinahGuardService::class.java)
                ContextCompat.startForegroundService(context.applicationContext, intent)
            }
        }

        fun stop(context: Context) {
            runCatching {
                context.applicationContext.stopService(Intent(context.applicationContext, SakinahGuardService::class.java))
            }
        }
    }
}
