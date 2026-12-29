package com.example.ui.components

import android.app.TimePickerDialog
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.platform.DailyReminderPreferences
import com.example.platform.ReminderScheduler
import com.example.ui.theme.LocalMawaqeetTokens
import java.text.DateFormat
import java.util.Calendar

@Composable
fun DailyReminderCard(item: DailyReminderPreferences.Item, label: String) {
    val context = LocalContext.current
    val tokens = LocalMawaqeetTokens.current
    var enabled by remember(item.code) { mutableStateOf(DailyReminderPreferences.isEnabled(context, item.code)) }
    var minute by remember(item.code) { mutableIntStateOf(DailyReminderPreferences.minute(context, item)) }
    val timeText = remember(minute) {
        val time = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, minute / 60)
            set(Calendar.MINUTE, minute % 60)
        }
        DateFormat.getTimeInstance(DateFormat.SHORT).format(time.time)
    }
    var showExplanation by remember { mutableStateOf(false) }
    MawaqeetCard {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            Switch(checked = enabled, onCheckedChange = {
                if (it && !ReminderScheduler(context).checkPermissions().notificationsGranted) {
                    showExplanation = true
                } else {
                    enabled = it
                    DailyReminderPreferences.set(context, item, it, minute)
                }
            })
        }
        Text("تذكير يومي حسب توقيت الجهاز", style = MaterialTheme.typography.bodySmall, color = tokens.secondaryText)
        TextButton(onClick = {
            TimePickerDialog(context, { _, h, m ->
                minute = h * 60 + m
                DailyReminderPreferences.set(context, item, enabled, minute)
            }, minute / 60, minute % 60, android.text.format.DateFormat.is24HourFormat(context)).show()
        }) { Text("موعد التذكير: $timeText") }
        if (enabled && !ReminderScheduler(context).checkPermissions().exactAlarmsGranted) {
            Text("قد يتأخر التنبيه دون إذن التنبيهات الدقيقة.", style = MaterialTheme.typography.bodySmall, color = tokens.secondaryText)
        }
    }
    if (showExplanation) {
        AlertDialog(onDismissRequest = { showExplanation = false },
            title = { Text("إذن الإشعارات") },
            text = { Text("يحتاج مواقيت إلى إذن الإشعارات لإظهار هذا التذكير في موعده. يمكنك تفعيله من إعدادات التطبيق في Android ثم العودة وتفعيل التذكير. لن تتأثر بقية الوظائف عند الرفض.") },
            confirmButton = { TextButton(onClick = {
                showExplanation = false
                runCatching { context.startActivity(android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName)) }
            }) { Text("فتح الإعدادات") } },
            dismissButton = { TextButton(onClick = { showExplanation = false }) { Text("ليس الآن") } })
    }
}
