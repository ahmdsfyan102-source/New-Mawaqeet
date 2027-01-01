package com.example.ui.screens.settings

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.local.AppSettingsEntity
import com.example.data.local.CustomSoundEntity
import com.example.platform.AudioPreviewPlayer
import com.example.platform.NotificationChannels
import com.example.platform.ReminderScheduler
import com.example.platform.ShakeDetector
import com.example.platform.ShakePolicy
import com.example.ui.components.MawaqeetCard
import com.example.ui.components.SoundPickerField
import com.example.ui.theme.LocalMawaqeetTokens

/**
 * Dedicated top-level #7 Settings section: إعدادات التنبيه
 * Centralizes sound, preview, volume, vibration, presentation mode, repeat duration/count,
 * snooze interval/max count, volume-button auto-snooze, and general shake-to-stop
 * (relocated cleanly out of Sakinah settings) with the Global / Category / Per-reminder override model.
 */
@Composable
internal fun AlertSettingsSection(
    settings: AppSettingsEntity,
    customSounds: List<CustomSoundEntity>,
    onUpdateSettings: ((AppSettingsEntity) -> AppSettingsEntity) -> Unit,
    onAddCustomSound: (CustomSoundEntity) -> Unit,
    onRemoveCustomSound: (CustomSoundEntity) -> Unit
) {
    val context = LocalContext.current
    val tokens = LocalMawaqeetTokens.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val player = remember(context) { AudioPreviewPlayer(context) }
    val scheduler = remember(context) { ReminderScheduler(context) }
    val hasAccelerometer = remember(context) { ShakeDetector.isAccelerometerAvailable(context) }
    var permStatus by remember { mutableStateOf(scheduler.checkPermissions()) }

    val normalizedShakeCount = ShakePolicy.normalizeRequiredShakes(settings.alarmShakeCountRequired)
    var shakeDraft by remember(normalizedShakeCount) { mutableStateOf(normalizedShakeCount.toString()) }
    var shakeError by remember { mutableStateOf<String?>(null) }

    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                permStatus = scheduler.checkPermissions()
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(obs)
            player.stop()
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Override hierarchy explanation
        MawaqeetCard(
            tintColor = tokens.goldContainer.copy(alpha = if (tokens.isDark) 0.45f else 0.55f),
            borderColor = tokens.gold.copy(alpha = 0.45f)
        ) {
            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(Icons.Rounded.Layers, contentDescription = null, tint = tokens.goldText)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        "نموذج الأولوية للتنبيهات",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "تُطبَّق هذه الإعدادات كقيم عامة افتراضية على جميع التنبيهات. يمكنك تخصيص كل فئة أو كل موعد/دواء/تذكير بشكل مستقل (تفضيل العنصر يتقدّم على الفئة ثم على الإعداد العام).",
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.secondaryText
                    )
                }
            }
        }

        // Readiness card (strictly API-level aware)
        MawaqeetCard(
            borderColor = if (permStatus.fullyReady) tokens.successColor.copy(alpha = 0.4f) else tokens.warningColor.copy(alpha = 0.6f)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("جاهزية تشغيل التنبيهات", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    Text(
                        if (permStatus.notificationsGranted) "✓ إذن الإشعارات مفعّل" else "⚠ إذن الإشعارات غير مفعّل — قد لا تظهر التنبيهات",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (permStatus.notificationsGranted) tokens.successColor else tokens.errorColor
                    )
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    Text(
                        if (permStatus.exactAlarmsGranted) "✓ إذن التنبيهات الدقيقة مفعّل" else "⚠ إذن التنبيهات الدقيقة غير مفعّل — قد تتأخر التنبيهات",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (permStatus.exactAlarmsGranted) tokens.successColor else tokens.warningColor
                    )
                }
                if (Build.VERSION.SDK_INT >= 34) {
                    Text(
                        if (permStatus.fullScreenIntentGranted) "✓ إذن عرض شاشة التنبيه الكاملة مفعّل"
                        else "⚠ إذن الشاشة الكاملة غير مفعّل — سيظهر إشعار قابل للفتح بدلاً من فتح الشاشة تلقائياً",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (permStatus.fullScreenIntentGranted) tokens.successColor else tokens.warningColor
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = { openAndroidNotificationSettings(context, NotificationChannels.PRAYER) },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    ) { Text("قناة الأذان") }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !permStatus.exactAlarmsGranted) {
                        OutlinedButton(
                            onClick = {
                                val i = Intent(
                                    Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                                    Uri.parse("package:${context.packageName}")
                                )
                                runCatching { context.startActivity(i) }
                            },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        ) { Text("التنبيه الدقيق") }
                    }
                }
                if (Build.VERSION.SDK_INT >= 34 && !permStatus.fullScreenIntentGranted) {
                    OutlinedButton(
                        onClick = {
                            val i = Intent(
                                Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
                                Uri.parse("package:${context.packageName}")
                            )
                            runCatching { context.startActivity(i) }
                        },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    ) { Text("السماح بفتح شاشة التنبيه") }
                }
            }
        }

        // Default sound, volume, preview, vibration
        MawaqeetCard {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("الصوت والاهتزاز الافتراضي للتنبيهات", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text("تفعيل أصوات التنبيه", modifier = Modifier.weight(1f))
                    Switch(
                        checked = settings.soundsEnabled,
                        onCheckedChange = { onUpdateSettings { s -> s.copy(soundsEnabled = it) } },
                        modifier = Modifier.testTag("alert_settings_sounds_switch")
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text("الاهتزاز الافتراضي عند التنبيه", modifier = Modifier.weight(1f))
                    Switch(
                        checked = settings.alarmDefaultVibrateEnabled,
                        onCheckedChange = { onUpdateSettings { s -> s.copy(alarmDefaultVibrateEnabled = it, hapticsEnabled = it) } },
                        modifier = Modifier.testTag("alert_settings_vibrate_switch")
                    )
                }
                Text(
                    "مستوى الصوت: ${(settings.globalSoundVolume * 100).toInt()}%",
                    style = MaterialTheme.typography.labelMedium
                )
                Slider(
                    value = settings.globalSoundVolume.coerceIn(0f, 1f),
                    onValueChange = { v -> onUpdateSettings { it.copy(globalSoundVolume = v) } },
                    modifier = Modifier.testTag("alert_settings_volume_slider")
                )
                SoundPickerField(
                    label = "النغمة الافتراضية للتنبيهات والتذكيرات",
                    selectedSoundKey = if (!settings.customSoundUri.isNullOrBlank()) "CUSTOM" else "DEFAULT",
                    selectedSoundUri = settings.customSoundUri,
                    isAdhan = false,
                    customSounds = customSounds,
                    volume = settings.globalSoundVolume,
                    onSelect = { _, uri -> onUpdateSettings { it.copy(customSoundUri = uri) } },
                    onAddCustomSound = onAddCustomSound,
                    onRemoveCustomSound = onRemoveCustomSound,
                    testTag = "settings_default_alert_sound_picker"
                )
                Button(
                    onClick = {
                        player.playPreview(
                            if (!settings.customSoundUri.isNullOrBlank()) "CUSTOM" else "SOFT_BELL",
                            settings.globalSoundVolume,
                            settings.customSoundUri,
                            isAdhan = false
                        )
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("alert_settings_preview_btn")
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("معاينة صوت التنبيه")
                }
            }
        }

        // Presentation mode
        MawaqeetCard {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("طريقة عرض التنبيه الافتراضية", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    listOf(
                        "FULLSCREEN" to "ملء الشاشة",
                        "POPUP" to "نافذة منبثقة",
                        "NOTIFICATION" to "إشعار عادي"
                    ).forEach { (key, label) ->
                        FilterChip(
                            selected = settings.alarmDefaultPresentationMode == key,
                            onClick = { onUpdateSettings { it.copy(alarmDefaultPresentationMode = key) } },
                            label = { Text(label, maxLines = 1) },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("alert_mode_$key")
                        )
                    }
                }
            }
        }

        // Repeat duration & repeat count
        MawaqeetCard {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("التكرار ومدة الرنين", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text(
                    if (settings.alarmRepeatDurationMinutes == 0) "مدة الرنين: مستمر حتى الإيقاف اليدوي"
                    else "مدة الرنين: ${settings.alarmRepeatDurationMinutes} دقيقة",
                    style = MaterialTheme.typography.labelMedium
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    listOf(0 to "مستمر", 2 to "2 د", 5 to "5 د", 10 to "10 د", 15 to "15 د").forEach { (mins, lbl) ->
                        FilterChip(
                            selected = settings.alarmRepeatDurationMinutes == mins,
                            onClick = { onUpdateSettings { it.copy(alarmRepeatDurationMinutes = mins) } },
                            label = { Text(lbl, maxLines = 1) },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        )
                    }
                }

                HorizontalDivider(color = tokens.cardBorderColor)

                Text(
                    if (settings.alarmRepeatCount == 0) "عدد مرات التكرار: تلقائي طوال مدة الرنين"
                    else "عدد مرات التكرار: ${settings.alarmRepeatCount} مرات",
                    style = MaterialTheme.typography.labelMedium
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    listOf(0 to "تلقائي", 1 to "1", 3 to "3", 5 to "5", 10 to "10").forEach { (cnt, lbl) ->
                        FilterChip(
                            selected = settings.alarmRepeatCount == cnt,
                            onClick = { onUpdateSettings { it.copy(alarmRepeatCount = cnt) } },
                            label = { Text(lbl, maxLines = 1) },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        )
                    }
                }
            }
        }

        // Snooze interval, max snooze count, volume-button auto-snooze
        MawaqeetCard {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("الغفوة وأزرار الصوت", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text(
                    "مدة الغفوة الافتراضية: ${settings.alarmSnoozeMinutes} دقائق",
                    style = MaterialTheme.typography.labelMedium
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    listOf(1 to "1 د", 5 to "5 د", 10 to "10 د", 15 to "15 د", 30 to "30 د").forEach { (mins, lbl) ->
                        FilterChip(
                            selected = settings.alarmSnoozeMinutes == mins,
                            onClick = { onUpdateSettings { it.copy(alarmSnoozeMinutes = mins) } },
                            label = { Text(lbl, maxLines = 1) },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        )
                    }
                }

                HorizontalDivider(color = tokens.cardBorderColor)

                Text(
                    if (settings.alarmSnoozeMaxCount == 0) "الحد الأقصى للغفوات: غير محدود"
                    else "الحد الأقصى للغفوات: ${settings.alarmSnoozeMaxCount} مرات",
                    style = MaterialTheme.typography.labelMedium
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    listOf(0 to "بلا حد", 1 to "1", 2 to "2", 3 to "3", 5 to "5").forEach { (cnt, lbl) ->
                        FilterChip(
                            selected = settings.alarmSnoozeMaxCount == cnt,
                            onClick = { onUpdateSettings { it.copy(alarmSnoozeMaxCount = cnt) } },
                            label = { Text(lbl, maxLines = 1) },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        )
                    }
                }

                HorizontalDivider(color = tokens.cardBorderColor)

                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("غفوة تلقائية بأزرار الصوت", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                        Text(
                            "الضغط على زر رفع أو خفض الصوت أثناء الرنين يفعّل الغفوة تلقائياً (باستثناء تنبيهات الهز فقط).",
                            style = MaterialTheme.typography.labelSmall,
                            color = tokens.secondaryText
                        )
                    }
                    Switch(
                        checked = settings.alarmVolumeButtonSnoozeEnabled,
                        onCheckedChange = { onUpdateSettings { s -> s.copy(alarmVolumeButtonSnoozeEnabled = it) } },
                        modifier = Modifier.testTag("alert_settings_volume_snooze_switch")
                    )
                }
                if (settings.alarmVolumeButtonSnoozeEnabled) {
                    Text(
                        "مدة غفوة زر الصوت: ${settings.alarmVolumeButtonSnoozeMinutes} دقائق",
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.secondaryText
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        listOf(1 to "1 د", 3 to "3 د", 5 to "5 د", 10 to "10 د").forEach { (mins, lbl) ->
                            FilterChip(
                                selected = settings.alarmVolumeButtonSnoozeMinutes == mins,
                                onClick = { onUpdateSettings { it.copy(alarmVolumeButtonSnoozeMinutes = mins) } },
                                label = { Text(lbl, maxLines = 1) },
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                            )
                        }
                    }
                }
            }
        }

        // General Shake-to-Stop (relocated here from Sakinah!)
        MawaqeetCard {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("الإيقاف بالهزّ (عام للتنبيهات)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("تفعيل الإيقاف بهزّ الهاتف", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                        Text(
                            if (hasAccelerometer) "يتطلب هزّاً قوياً ومتكرراً لتجاهل المشي العادي."
                            else "مستشعر التسارع غير متوفر على هذا الجهاز؛ سيعود التطبيق للإيقاف اليدوي.",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (hasAccelerometer) tokens.secondaryText else tokens.warningColor
                        )
                    }
                    Switch(
                        checked = settings.alarmShakeToDismissEnabled && hasAccelerometer,
                        enabled = hasAccelerometer,
                        onCheckedChange = { onUpdateSettings { s -> s.copy(alarmShakeToDismissEnabled = it) } },
                        modifier = Modifier.testTag("settings_alarm_shake_switch")
                    )
                }

                HorizontalDivider(color = tokens.cardBorderColor)

                Text("عدد الهزات المطلوبة للإيقاف", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    "الحد الأدنى: ${ShakePolicy.MIN_REQUIRED_SHAKES} هزات (دون حد أعلى مفروض).",
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.secondaryText
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    FilledTonalIconButton(
                        onClick = {
                            val next = (normalizedShakeCount - 1).coerceAtLeast(ShakePolicy.MIN_REQUIRED_SHAKES)
                            shakeError = null
                            shakeDraft = next.toString()
                            onUpdateSettings { s -> s.copy(alarmShakeCountRequired = next, shakeMinCount = next) }
                        },
                        enabled = normalizedShakeCount > ShakePolicy.MIN_REQUIRED_SHAKES,
                        modifier = Modifier.minimumInteractiveComponentSize().testTag("settings_shake_count_dec_btn")
                    ) {
                        Icon(Icons.Rounded.Remove, contentDescription = "إنقاص عدد الهزات")
                    }
                    OutlinedTextField(
                        value = shakeDraft,
                        onValueChange = { raw ->
                            val filtered = raw.filter { it.isDigit() }
                            shakeDraft = filtered
                            ShakePolicy.parseAndValidateShakeCount(filtered)
                                .onSuccess { valid ->
                                    shakeError = null
                                    onUpdateSettings { s -> s.copy(alarmShakeCountRequired = valid, shakeMinCount = valid) }
                                }
                                .onFailure { err -> shakeError = err.message }
                        },
                        singleLine = true,
                        isError = shakeError != null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        supportingText = shakeError?.let { msg -> { Text(msg) } },
                        modifier = Modifier.weight(1f).testTag("settings_shake_count_input")
                    )
                    FilledTonalIconButton(
                        onClick = {
                            val next = normalizedShakeCount + 1
                            shakeError = null
                            shakeDraft = next.toString()
                            onUpdateSettings { s -> s.copy(alarmShakeCountRequired = next, shakeMinCount = next) }
                        },
                        modifier = Modifier.minimumInteractiveComponentSize().testTag("settings_shake_count_inc_btn")
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = "زيادة عدد الهزات")
                    }
                }

                HorizontalDivider(color = tokens.cardBorderColor)

                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("الإيقاف بالهز فقط (الوضع الإلزامي العام)", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                        Text(
                            "عند التفعيل يُخفى الإيقاف والغفوة العاديان حتى إتمام الهزات، ويمكن تفعيله أو تعطيله لكل موعد/دواء/تذكير بشكل مستقل.",
                            style = MaterialTheme.typography.labelSmall,
                            color = tokens.secondaryText
                        )
                    }
                    Switch(
                        checked = settings.alarmShakeOnlyGlobal,
                        onCheckedChange = { onUpdateSettings { s -> s.copy(alarmShakeOnlyGlobal = it) } },
                        modifier = Modifier.testTag("settings_alarm_shake_only_switch")
                    )
                }
            }
        }
    }
}
