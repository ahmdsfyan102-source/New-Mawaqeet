package com.example.platform

import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat
import com.example.MawaqeetApp
import com.example.R
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first

/** Informational notification only: listens to recorded completion, never modifies a session. */
object SakinahCompletionNotifier {
    suspend fun observe(app: MawaqeetApp) {
        val prefs = app.getSharedPreferences("sakinah_completion_notifications", Context.MODE_PRIVATE)
        val db = app.container.database
        db.sakinahDao().observeSessions().collect { sessions ->
            val now = System.currentTimeMillis()
            val recent = sessions.filter {
                !it.isActive && it.endReason == "COMPLETED" && it.endEpochMillis != null &&
                    now - it.endEpochMillis in 0L..300_000L
            }
            if (recent.isEmpty()) return@collect
            val settings = app.container.repository.getSettingsOnce()
            val group = db.systemMetaDao().observeNotificationGroups().first().firstOrNull { it.groupKey == "SAKINAH" }
            val scheduler = app.container.reminderScheduler
            val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            for (session in recent) {
                val key = "${session.id}:${session.endEpochMillis}"
                if (prefs.getString("last_${session.id}", null) == key) continue
                prefs.edit().putString("last_${session.id}", key).apply()
                if (ReminderReceiver.shouldSuppressDisplay(settings, group, "SAKINAH") ||
                    !scheduler.checkPermissions().notificationsGranted) continue
                scheduler.ensureNotificationChannels()
                if (nm.getNotificationChannel(NotificationChannels.SAKINAH)?.importance == NotificationManager.IMPORTANCE_NONE) continue
                val notification = NotificationCompat.Builder(app, NotificationChannels.SAKINAH)
                    .setSmallIcon(R.mipmap.ic_launcher)
                    .setContentTitle("انتهت جلسة سكينة")
                    .setContentText(if (settings.hideSensitiveNotifContent) "اكتملت جلسة التركيز" else session.title)
                    .setCategory(NotificationCompat.CATEGORY_REMINDER)
                    .setAutoCancel(true)
                    .build()
                runCatching { nm.notify("sakinah_completion", session.id.toInt(), notification) }
            }
        }
    }
}
