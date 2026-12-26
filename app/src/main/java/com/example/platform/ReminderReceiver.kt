package com.example.platform

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.example.R

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val reqCode = intent.getIntExtra("req_code", 100)
        val section = intent.getStringExtra("section") ?: "APPOINTMENT"
        val title = intent.getStringExtra("title") ?: "تذكير من مواقيت"
        val subtitle = intent.getStringExtra("subtitle") ?: ""
        val alertMode = intent.getStringExtra("alert_mode") ?: "POPUP"
        val shakeEnabled = intent.getBooleanExtra("shake_enabled", false)
        val autoVibrate = intent.getBooleanExtra("auto_vibrate", true)
        val snoozeAllowed = intent.getBooleanExtra("snooze_allowed", true)
        val soundKey = intent.getStringExtra("sound_key") ?: "SOFT_BELL"
        val volume = intent.getFloatExtra("volume", 0.85f)

        val alertIntent = Intent(context, AlertActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra("req_code", reqCode)
            putExtra("section", section)
            putExtra("title", title)
            putExtra("subtitle", subtitle)
            putExtra("alert_mode", alertMode)
            putExtra("shake_enabled", shakeEnabled)
            putExtra("auto_vibrate", autoVibrate)
            putExtra("snooze_allowed", snoozeAllowed)
            putExtra("sound_key", soundKey)
            putExtra("volume", volume)
        }

        val fullScreenPi = PendingIntent.getActivity(
            context,
            reqCode,
            alertIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val channelId = when (section) {
            "PRAYER" -> NotificationChannels.PRAYER
            "MEDICATION" -> NotificationChannels.MEDICATION
            "OCCASION" -> NotificationChannels.OCCASIONS
            "FINANCIAL" -> NotificationChannels.FINANCIAL
            else -> NotificationChannels.APPOINTMENTS
        }

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setAutoCancel(true)
            .setContentIntent(fullScreenPi)
            .setFullScreenIntent(fullScreenPi, true)
            .build()

        runCatching { nm.notify(reqCode, notification) }
        runCatching { context.startActivity(alertIntent) }
    }
}
