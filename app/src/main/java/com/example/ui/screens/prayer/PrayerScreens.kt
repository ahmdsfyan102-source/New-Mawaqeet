package com.example.ui.screens.prayer

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.AppSettingsEntity
import com.example.data.local.CustomSoundEntity
import com.example.data.local.PrayerConfigEntity
import com.example.data.local.PrayerNotificationEntity
import com.example.data.local.SunnahRawatibProgressEntity
import com.example.domain.format.FormatUtils
import com.example.domain.prayer.PrayerCalculator
import com.example.domain.prayer.PrayerStatus
import com.example.platform.AudioPreviewPlayer
import com.example.platform.AudioUsageCategory
import com.example.platform.BuiltInSounds
import com.example.platform.ShakePolicy
import com.example.ui.components.MawaqeetCard
import com.example.ui.components.MawaqeetEmptyState
import com.example.ui.components.SoundPickerField
import com.example.ui.components.mawaqeetBottomClearance
import com.example.ui.theme.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

@Composable
fun PrayerHubScreen(onOpenDestination: (String) -> Unit) {
    val tokens = LocalMawaqeetTokens.current
    val items = listOf(
        Triple("obligatory_prayers", "الصلوات المكتوبة", Icons.Rounded.Mosque),
        Triple("sunnah_rawatib", "السنن الرواتب", Icons.Rounded.TableChart),
        Triple("eclipse_prayer", "صلاة الخسوف والكسوف", Icons.Rounded.NightsStay),
        Triple("istikhara_prayer", "صلاة الاستخارة", Icons.Rounded.Explore),
        Triple("duha_prayer", "صلاة الضحى", Icons.Rounded.WbSunny)
    )
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = tokens.spacing.screenPadding),
        contentPadding = PaddingValues(top = 8.dp, bottom = mawaqeetBottomClearance(extra = 12.dp)),
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.itemGap)
    ) {
        items(items) { (route, title, icon) ->
            MawaqeetCard(
                onClick = { onOpenDestination(route) },
                modifier = Modifier.fillMaxWidth().testTag("prayer_hub_$route")
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(tokens.gold.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(icon, contentDescription = title, tint = tokens.goldText, modifier = Modifier.size(24.dp))
                    }
                    Spacer(Modifier.width(14.dp))
                    Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    Icon(Icons.Rounded.ChevronLeft, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
fun ObligatoryPrayersScreen(
    settings: AppSettingsEntity,
    prayerConfigs: List<PrayerConfigEntity>,
    nowMillis: Long,
    prayerNotifications: List<PrayerNotificationEntity> = emptyList(),
    customSounds: List<CustomSoundEntity> = emptyList(),
    onSaveConfig: (PrayerConfigEntity) -> Unit,
    onTogglePrayerSnooze: (Boolean) -> Unit,
    onUpsertPrayerNotification: (PrayerNotificationEntity) -> Unit = {},
    onDeletePrayerNotification: (PrayerNotificationEntity) -> Unit = {},
    onAddCustomSound: (CustomSoundEntity) -> Unit = {},
    onRemoveCustomSound: (CustomSoundEntity) -> Unit = {},
    onRenameCustomSound: ((CustomSoundEntity, String) -> Unit)? = null,
    onCheckSoundUsages: (suspend (String) -> List<String>)? = null
) {
    val context = LocalContext.current
    val tokens = LocalMawaqeetTokens.current
    val previewPlayer = remember(context) { AudioPreviewPlayer(context) }
    var playingPreviewKey by remember { mutableStateOf<String?>(null) }
    var editingNotification by remember { mutableStateOf<PrayerNotificationEntity?>(null) }
    var previewingNotification by remember { mutableStateOf<Pair<String, PrayerNotificationEntity>?>(null) }
    var deleteNotifConfirm by remember { mutableStateOf<PrayerNotificationEntity?>(null) }

    DisposableEffect(Unit) {
        onDispose { previewPlayer.stop() }
    }

    val schedule = remember(
        nowMillis / 15_000L,
        settings.latitude,
        settings.longitude,
        settings.timeZoneId,
        settings.calculationMethod,
        settings.madhhab,
        settings.highLatitudeRule,
        prayerConfigs
    ) {
        PrayerCalculator.calculateDay(
            nowMillis = nowMillis,
            latitude = settings.latitude,
            longitude = settings.longitude,
            timeZoneId = settings.timeZoneId,
            methodId = settings.calculationMethod,
            madhhabId = settings.madhhab,
            highLatitudeRuleId = settings.highLatitudeRule,
            configs = prayerConfigs
        )
    }

    val configMap = remember(prayerConfigs) { prayerConfigs.associateBy { it.prayerKey } }
    val notifsByPrayer = remember(prayerNotifications) { prayerNotifications.groupBy { it.prayerKey } }
    // Initially all collapsed; only ONE expanded at a time.
    var expandedKey by remember { mutableStateOf<String?>(null) }

    editingNotification?.let { draft ->
        PrayerNotificationEditorDialog(
            initial = draft,
            customSounds = customSounds,
            onAddCustomSound = onAddCustomSound,
            onRemoveCustomSound = onRemoveCustomSound,
            onRenameCustomSound = onRenameCustomSound,
            onCheckSoundUsages = onCheckSoundUsages,
            onDismiss = { editingNotification = null },
            onSave = { updated ->
                onUpsertPrayerNotification(updated)
                editingNotification = null
            }
        )
    }

    deleteNotifConfirm?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteNotifConfirm = null },
            title = { Text("حذف تنبيه الصلاة؟") },
            text = { Text("سيتم حذف «${target.label.ifBlank { "التنبيه المحدد" }}» نهائياً وإلغاء جدولته.") },
            confirmButton = {
                Button(
                    onClick = {
                        onDeletePrayerNotification(target)
                        deleteNotifConfirm = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = tokens.errorColor),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text("حذف") }
            },
            dismissButton = {
                TextButton(onClick = { deleteNotifConfirm = null }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("إلغاء")
                }
            }
        )
    }

    previewingNotification?.let { (prayerLabel, notif) ->
        PrayerNotificationPreviewDialog(
            prayerLabel = prayerLabel,
            notification = notif,
            previewPlayer = previewPlayer,
            onDismiss = {
                previewPlayer.stop()
                playingPreviewKey = null
                previewingNotification = null
            }
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = tokens.spacing.screenPadding),
        contentPadding = PaddingValues(top = 8.dp, bottom = mawaqeetBottomClearance(extra = 12.dp)),
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.itemGap)
    ) {
        item {
            MawaqeetCard(
                contentPadding = 12.dp,
                borderColor = tokens.gold.copy(alpha = 0.25f)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("غفوة تنبيهات الصلاة (اختيارية)", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "تُطبّق على جميع الصلوات بما فيها الفجر دون استثناء.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = settings.prayerSnoozeEnabled,
                        onCheckedChange = onTogglePrayerSnooze,
                        modifier = Modifier.testTag("prayer_snooze_switch")
                    )
                }
            }
        }

        if (playingPreviewKey != null) {
            item {
                MawaqeetCard(tintColor = tokens.goldContainer, contentPadding = 10.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.VolumeUp, contentDescription = null, tint = tokens.goldText)
                        Spacer(Modifier.width(8.dp))
                        Text("جاري معاينة الصوت…", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                        TextButton(onClick = {
                            previewPlayer.stop()
                            playingPreviewKey = null
                        }) { Text("إيقاف المعاينة") }
                    }
                }
            }
        }

        items(schedule.prayers, key = { it.key.name }) { prayer ->
            val cfg = configMap[prayer.key.name] ?: PrayerConfigEntity(prayerKey = prayer.key.name)
            val isExpanded = expandedKey == prayer.key.name
            val statusColor = when {
                prayer.isNext -> tokens.goldText
                prayer.status == PrayerStatus.NOW -> tokens.successColor
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            }
            val remaining = if (prayer.adjustedEpochMillis > nowMillis) {
                FormatUtils.formatCountdown(prayer.adjustedEpochMillis - nowMillis)
            } else null

            MawaqeetCard(
                onClick = { expandedKey = if (isExpanded) null else prayer.key.name },
                borderColor = if (prayer.isNext) tokens.gold else null,
                modifier = Modifier.fillMaxWidth().testTag("prayer_card_${prayer.key.name}")
            ) {
                // Collapsed Summary Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(if (prayer.isNext) tokens.gold.copy(alpha = 0.22f) else MaterialTheme.colorScheme.surfaceVariant),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (prayer.key.isSunrise) Icons.Rounded.WbTwilight else Icons.Rounded.AccessTime,
                            contentDescription = prayer.key.labelAr,
                            tint = if (prayer.isNext) tokens.goldText else MaterialTheme.colorScheme.primary
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = prayer.key.labelAr,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = if (prayer.isNext) FontWeight.Bold else FontWeight.SemiBold
                        )
                        Text(
                            text = prayer.status.labelAr + (if (remaining != null) " • $remaining" else ""),
                            style = MaterialTheme.typography.bodySmall,
                            color = statusColor
                        )
                    }
                    Text(
                        text = FormatUtils.formatTime(prayer.adjustedEpochMillis, settings.timeZoneId, settings.use24Hour),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.width(4.dp))
                    Icon(
                        imageVector = if (isExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = if (isExpanded) "طي" else "توسيع",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                // Expanded Complete Controls
                AnimatedVisibility(visible = isExpanded) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 14.dp)
                    ) {
                        HorizontalDivider(color = tokens.cardBorderColor)
                        Spacer(Modifier.height(10.dp))

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("الوقت الأساسي المحسوب:", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(FormatUtils.formatTime(prayer.baseEpochMillis, settings.timeZoneId, settings.use24Hour), style = MaterialTheme.typography.bodySmall)
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("الوقت بعد التعديل:", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(FormatUtils.formatTime(prayer.adjustedEpochMillis, settings.timeZoneId, settings.use24Hour), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold)
                        }

                        Spacer(Modifier.height(10.dp))
                        // Minute Adjustment
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("تعديل الوقت (بالدقائق)", style = MaterialTheme.typography.labelLarge)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(onClick = { onSaveConfig(cfg.copy(minuteOffset = cfg.minuteOffset - 1)) }) {
                                    Icon(Icons.Rounded.RemoveCircleOutline, contentDescription = "تأخير دقيقة")
                                }
                                Text(FormatUtils.ltr("${cfg.minuteOffset} د"), style = MaterialTheme.typography.titleSmall)
                                IconButton(onClick = { onSaveConfig(cfg.copy(minuteOffset = cfg.minuteOffset + 1)) }) {
                                    Icon(Icons.Rounded.AddCircleOutline, contentDescription = "تقديم دقيقة")
                                }
                            }
                        }

                        // Enable Adhan / Sunrise reminder
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(if (prayer.key.isSunrise) "تذكير الشروق (اختياري)" else "تفعيل الأذان", style = MaterialTheme.typography.labelLarge)
                            Switch(
                                checked = cfg.adhanEnabled,
                                onCheckedChange = { onSaveConfig(cfg.copy(adhanEnabled = it)) }
                            )
                        }

                        // Sound Selection (built-in including أذان محمد القصاص + device audio import)
                        Spacer(Modifier.height(6.dp))
                        SoundPickerField(
                            label = if (prayer.key.isSunrise) "صوت تذكير الشروق" else "صوت الأذان",
                            selectedSoundKey = cfg.adhanSoundKey,
                            selectedSoundUri = cfg.adhanSoundUri,
                            isAdhan = !prayer.key.isSunrise,
                            customSounds = customSounds,
                            volume = cfg.adhanVolume,
                            onSelect = { key, uri ->
                                onSaveConfig(cfg.copy(adhanSoundKey = key, adhanSoundUri = uri))
                            },
                            onAddCustomSound = onAddCustomSound,
                            onRemoveCustomSound = onRemoveCustomSound,
                            testTag = "prayer_adhan_sound_${prayer.key.name}"
                        )
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text("مستوى الصوت: ${(cfg.adhanVolume * 100).toInt()}%", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                            TextButton(
                                onClick = {
                                    if (playingPreviewKey == prayer.key.name) {
                                        previewPlayer.stop()
                                        playingPreviewKey = null
                                    } else {
                                        previewPlayer.playPreview(
                                            soundKey = cfg.adhanSoundKey,
                                            volume = cfg.adhanVolume,
                                            customUri = cfg.adhanSoundUri,
                                            isAdhan = !prayer.key.isSunrise
                                        )
                                        playingPreviewKey = prayer.key.name
                                    }
                                },
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Icon(
                                    if (playingPreviewKey == prayer.key.name) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                                    contentDescription = if (playingPreviewKey == prayer.key.name) "إيقاف المعاينة" else "معاينة"
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(if (playingPreviewKey == prayer.key.name) "إيقاف" else "معاينة")
                            }
                        }
                        Slider(
                            value = cfg.adhanVolume,
                            onValueChange = { v ->
                                onSaveConfig(cfg.copy(adhanVolume = v))
                                previewPlayer.updateVolume(v)
                            }
                        )

                        // Per-prayer shake-only dismissal inheritance (INHERIT / ON / OFF)
                        Text(
                            "الإيقاف بالهز فقط لهذه الصلاة",
                            style = MaterialTheme.typography.labelLarge
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                            listOf(
                                ShakePolicy.MODE_INHERIT to "الإعداد العام",
                                ShakePolicy.MODE_ON to "مفعّل",
                                ShakePolicy.MODE_OFF to "غير مفعّل"
                            ).forEach { (modeKey, modeLabel) ->
                                FilterChip(
                                    selected = cfg.shakeOnlyMode.equals(modeKey, ignoreCase = true),
                                    onClick = { onSaveConfig(cfg.copy(shakeOnlyMode = modeKey)) },
                                    label = { Text(modeLabel, maxLines = 1) },
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                                        .testTag("prayer_shake_only_${prayer.key.name}_$modeKey")
                                )
                            }
                        }

                        // Independent Pre-Adhan Reminder (legacy quick control kept synced)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("تذكير قبل الأذان (${cfg.preReminderMinutes} د)", style = MaterialTheme.typography.labelLarge)
                            Switch(
                                checked = cfg.preReminderEnabled,
                                onCheckedChange = { onSaveConfig(cfg.copy(preReminderEnabled = it)) }
                            )
                        }
                        if (cfg.preReminderEnabled) {
                            Slider(
                                value = cfg.preReminderMinutes.toFloat(),
                                onValueChange = { onSaveConfig(cfg.copy(preReminderMinutes = it.toInt())) },
                                valueRange = 5f..60f,
                                steps = 10
                            )
                            SoundPickerField(
                                label = "نغمة التذكير قبل الأذان",
                                selectedSoundKey = cfg.preReminderSoundKey,
                                selectedSoundUri = cfg.preReminderSoundUri,
                                isAdhan = false,
                                usageCategory = AudioUsageCategory.ALARM,
                                customSounds = customSounds,
                                volume = cfg.adhanVolume,
                                onSelect = { key, uri ->
                                    onSaveConfig(cfg.copy(preReminderSoundKey = key, preReminderSoundUri = uri))
                                },
                                onAddCustomSound = onAddCustomSound,
                                onRemoveCustomSound = onRemoveCustomSound,
                                onRenameCustomSound = onRenameCustomSound,
                                onCheckSoundUsages = onCheckSoundUsages,
                                testTag = "prayer_pre_sound_${prayer.key.name}"
                            )
                        }

                        // Independent Post-Adhan Reminder
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("تذكير بعد الأذان (${cfg.postReminderMinutes} د)", style = MaterialTheme.typography.labelLarge)
                            Switch(
                                checked = cfg.postReminderEnabled,
                                onCheckedChange = { onSaveConfig(cfg.copy(postReminderEnabled = it)) }
                            )
                        }
                        if (cfg.postReminderEnabled) {
                            Text(
                                "يُحسب من وقت الأذان نفسه وليس من نهاية الصوت.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Slider(
                                value = cfg.postReminderMinutes.toFloat(),
                                onValueChange = { onSaveConfig(cfg.copy(postReminderMinutes = it.toInt())) },
                                valueRange = 5f..45f,
                                steps = 7
                            )
                            SoundPickerField(
                                label = "نغمة التذكير بعد الأذان",
                                selectedSoundKey = cfg.postReminderSoundKey,
                                selectedSoundUri = cfg.postReminderSoundUri,
                                isAdhan = false,
                                usageCategory = AudioUsageCategory.ALARM,
                                customSounds = customSounds,
                                volume = cfg.adhanVolume,
                                onSelect = { key, uri ->
                                    onSaveConfig(cfg.copy(postReminderSoundKey = key, postReminderSoundUri = uri))
                                },
                                onAddCustomSound = onAddCustomSound,
                                onRemoveCustomSound = onRemoveCustomSound,
                                onRenameCustomSound = onRenameCustomSound,
                                onCheckSoundUsages = onCheckSoundUsages,
                                testTag = "prayer_post_sound_${prayer.key.name}"
                            )
                        }

                        // Multiple Independent Notifications per Prayer (Part 2)
                        Spacer(Modifier.height(10.dp))
                        HorizontalDivider(color = tokens.cardBorderColor)
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("تنبيهات متعددة ومستقلة", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                Text(
                                    "أضف عدة تنبيهات قبل أو عند أو بعد الصلاة مع صوت وطريقة عرض مستقلة.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            FilledTonalButton(
                                onClick = {
                                    editingNotification = PrayerNotificationEntity(
                                        prayerKey = prayer.key.name,
                                        label = "تنبيه ${prayer.key.labelAr}",
                                        triggerType = "BEFORE",
                                        offsetMinutes = 10,
                                        alertMode = "POPUP",
                                        soundKey = if (prayer.key.isSunrise) BuiltInSounds.KEY_DEFAULT else BuiltInSounds.KEY_ADHAN_MOHAMMED_ALQASSAS
                                    )
                                },
                                modifier = Modifier.heightIn(min = 48.dp).testTag("prayer_add_notif_${prayer.key.name}")
                            ) {
                                Icon(Icons.Rounded.AddAlert, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("إضافة")
                            }
                        }

                        val prayerNotifs = notifsByPrayer[prayer.key.name].orEmpty()
                        if (prayerNotifs.isNotEmpty()) {
                            Spacer(Modifier.height(6.dp))
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                prayerNotifs.forEach { n ->
                                    val timingDesc = when (n.triggerType.uppercase()) {
                                        "BEFORE" -> "قبل الأذان بـ ${n.offsetMinutes} د"
                                        "AFTER" -> "بعد الأذان بـ ${n.offsetMinutes} د"
                                        else -> "عند وقت الصلاة تماماً"
                                    }
                                    val modeDesc = when (n.alertMode.uppercase()) {
                                        "FULLSCREEN" -> "ملء الشاشة"
                                        "STANDARD" -> "إشعار نظام"
                                        else -> "نافذة منبثقة"
                                    }
                                    Surface(
                                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                        shape = RoundedCornerShape(tokens.corners.small),
                                        modifier = Modifier.fillMaxWidth().border(1.dp, tokens.cardBorderColor, RoundedCornerShape(tokens.corners.small))
                                    ) {
                                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        n.label.ifBlank { timingDesc },
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        fontWeight = FontWeight.SemiBold
                                                    )
                                                    Text(
                                                        "$timingDesc • $modeDesc • ${BuiltInSounds.displayLabel(n.soundKey, customSounds.firstOrNull { it.uriString == n.soundUri }?.displayName, !prayer.key.isSunrise)}",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = tokens.secondaryText
                                                    )
                                                }
                                                Switch(
                                                    checked = n.isEnabled,
                                                    onCheckedChange = { onUpsertPrayerNotification(n.copy(isEnabled = it)) }
                                                )
                                            }
                                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                                TextButton(
                                                    onClick = { previewingNotification = prayer.key.labelAr to n },
                                                    modifier = Modifier.heightIn(min = 48.dp).testTag("prayer_preview_notif_${n.id}")
                                                ) {
                                                    Icon(Icons.Rounded.Visibility, contentDescription = null, modifier = Modifier.size(16.dp))
                                                    Spacer(Modifier.width(4.dp))
                                                    Text("معاينة التنبيه")
                                                }
                                                IconButton(onClick = { editingNotification = n }) {
                                                    Icon(Icons.Rounded.Edit, contentDescription = "تعديل التنبيه", modifier = Modifier.size(18.dp))
                                                }
                                                IconButton(onClick = { deleteNotifConfirm = n }) {
                                                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "حذف التنبيه", tint = tokens.errorColor, modifier = Modifier.size(18.dp))
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        item {
            Text(
                text = "ملاحظة: حالة \"انتهى وقتها\" بعد 10 دقائق هي إعداد عرض افتراضي داخل التطبيق وليست حكماً شرعياً لخروج وقت الصلاة.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
            )
        }
    }
}

@Composable
fun SunnahRawatibScreen(
    progress: SunnahRawatibProgressEntity,
    onTapCell: (String) -> Unit
) {
    val tokens = LocalMawaqeetTokens.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = tokens.spacing.screenPadding, vertical = 10.dp)
    ) {
        // Daily Progress + Total & Consecutive Days (NO monthly calendar history)
        MawaqeetCard(modifier = Modifier.fillMaxWidth(), tintColor = tokens.goldContainer, borderColor = tokens.gold.copy(alpha = 0.4f)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("إنجاز اليوم", style = MaterialTheme.typography.labelLarge, color = tokens.goldText)
                    Text(
                        FormatUtils.ltr("${progress.dailyTotal} / 12"),
                        style = MaterialTheme.typography.displaySmall,
                        fontWeight = FontWeight.Bold
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text("إجمالي الأيام المكتملة: ${progress.totalCompletedDays}", style = MaterialTheme.typography.labelLarge)
                    Text("الأيام المتتالية الحالية: ${progress.consecutiveCompletedDays}", style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        Spacer(Modifier.height(14.dp))
        Text(
            text = "اضغط على المربع للإنجاز",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(10.dp))

        // Real Interactive RTL Table: السنة القبلية | الصلاة | السنة البعدية
        MawaqeetCard(modifier = Modifier.fillMaxWidth(), contentPadding = 0.dp) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .padding(vertical = 12.dp, horizontal = 8.dp)
            ) {
                Text("السنة القبلية", style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
                Text("الصلاة", style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
                Text("السنة البعدية", style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
            }

            SunnahRow("الفجر", beforeMax = 2, beforeVal = progress.fajrBefore, beforeKey = "FAJR_BEFORE", afterMax = 0, afterVal = 0, afterKey = null, onTapCell = onTapCell)
            HorizontalDivider(color = tokens.cardBorderColor)
            SunnahRow("الظهر", beforeMax = 4, beforeVal = progress.dhuhrBefore, beforeKey = "DHUHR_BEFORE", afterMax = 2, afterVal = progress.dhuhrAfter, afterKey = "DHUHR_AFTER", onTapCell = onTapCell)
            HorizontalDivider(color = tokens.cardBorderColor)
            SunnahRow("المغرب", beforeMax = 0, beforeVal = 0, beforeKey = null, afterMax = 2, afterVal = progress.maghribAfter, afterKey = "MAGHRIB_AFTER", onTapCell = onTapCell)
            HorizontalDivider(color = tokens.cardBorderColor)
            SunnahRow("العشاء", beforeMax = 0, beforeVal = 0, beforeKey = null, afterMax = 2, afterVal = progress.ishaAfter, afterKey = "ISHA_AFTER", onTapCell = onTapCell)
        }

        Spacer(Modifier.height(14.dp))
        Text(
            text = "التتبع اختياري، وسيُضاف النص الموثق لفضل السنن الرواتب فور تزويد المستخدم به.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun SunnahRow(
    prayerName: String,
    beforeMax: Int,
    beforeVal: Int,
    beforeKey: String?,
    afterMax: Int,
    afterVal: Int,
    afterKey: String?,
    onTapCell: (String) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp, horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
            if (beforeKey != null) SunnahCheckBoxCell(beforeVal, beforeMax) { onTapCell(beforeKey) }
            else Text("—", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(prayerName, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
            if (afterKey != null) SunnahCheckBoxCell(afterVal, afterMax) { onTapCell(afterKey) }
            else Text("—", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SunnahCheckBoxCell(current: Int, max: Int, onClick: () -> Unit) {
    val tokens = LocalMawaqeetTokens.current
    val fillFraction = (current.toFloat() / max.coerceAtLeast(1)).coerceIn(0f, 1f)
    Box(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .width(72.dp)
            .height(48.dp)
            .clip(RoundedCornerShape(12.dp))
            .border(1.5.dp, if (fillFraction > 0f) tokens.gold else MaterialTheme.colorScheme.outline, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .testTag("sunnah_cell_${current}_$max"),
        contentAlignment = Alignment.Center
    ) {
        if (fillFraction > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(fillFraction)
                    .align(Alignment.CenterStart)
                    .background(tokens.gold.copy(alpha = 0.35f))
            )
        }
        Text(
            text = FormatUtils.ltr("$current / $max"),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
fun PrayerArticleScreen(title: String) {
    val tokens = LocalMawaqeetTokens.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = tokens.spacing.screenPadding, vertical = 12.dp)
    ) {
        MawaqeetEmptyState(
            icon = Icons.Rounded.AutoStories,
            title = title,
            subtitle = "البنية الكاملة للصفحة جاهزة لعرض العناوين والنصوص الطويلة والأدلة والمراجع والصور التوضيحية. بانتظار تزويدنا بالمحتوى الشرعي المعتمد دون أي إضافة أو اختلاق."
        )
    }
}

@Composable
private fun PrayerNotificationEditorDialog(
    initial: PrayerNotificationEntity,
    customSounds: List<CustomSoundEntity>,
    onAddCustomSound: (CustomSoundEntity) -> Unit,
    onRemoveCustomSound: (CustomSoundEntity) -> Unit,
    onRenameCustomSound: ((CustomSoundEntity, String) -> Unit)?,
    onCheckSoundUsages: (suspend (String) -> List<String>)?,
    onDismiss: () -> Unit,
    onSave: (PrayerNotificationEntity) -> Unit
) {
    val tokens = LocalMawaqeetTokens.current
    var label by remember { mutableStateOf(initial.label) }
    var triggerType by remember { mutableStateOf(initial.triggerType.ifBlank { "BEFORE" }) }
    var offsetMinutes by remember { mutableIntStateOf(initial.offsetMinutes.coerceIn(0, 120)) }
    var alertMode by remember { mutableStateOf(initial.alertMode.ifBlank { "POPUP" }) }
    var soundKey by remember { mutableStateOf(initial.soundKey) }
    var soundUri by remember { mutableStateOf(initial.soundUri) }
    var volume by remember { mutableFloatStateOf(initial.volume.coerceIn(0.1f, 1f)) }
    var shakeOnlyMode by remember { mutableStateOf(initial.shakeOnlyMode.ifBlank { ShakePolicy.MODE_INHERIT }) }
    var enabled by remember { mutableStateOf(initial.isEnabled) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial.id == 0L) "إضافة تنبيه صلاة" else "تعديل تنبيه صلاة") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it.take(60) },
                    label = { Text("عنوان التنبيه (اختياري)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("التوقيت", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    listOf("BEFORE" to "قبل", "AT_TIME" to "عند الوقت", "AFTER" to "بعد").forEach { (k, lbl) ->
                        FilterChip(
                            selected = triggerType == k,
                            onClick = { triggerType = k },
                            label = { Text(lbl, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center) },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        )
                    }
                }
                if (triggerType != "AT_TIME") {
                    Text("الفاصل الزمني: $offsetMinutes دقيقة", style = MaterialTheme.typography.bodySmall)
                    Slider(
                        value = offsetMinutes.toFloat(),
                        onValueChange = { offsetMinutes = it.toInt().coerceIn(1, 120) },
                        valueRange = 1f..120f
                    )
                }
                Text("طريقة العرض", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    listOf("POPUP" to "منبثقة", "FULLSCREEN" to "ملء الشاشة", "STANDARD" to "إشعار عادي").forEach { (k, lbl) ->
                        FilterChip(
                            selected = alertMode == k,
                            onClick = { alertMode = k },
                            label = { Text(lbl, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center) },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        )
                    }
                }
                SoundPickerField(
                    label = "صوت التنبيه",
                    selectedSoundKey = soundKey,
                    selectedSoundUri = soundUri,
                    isAdhan = true,
                    usageCategory = AudioUsageCategory.ALARM,
                    customSounds = customSounds,
                    volume = volume,
                    onSelect = { k, u -> soundKey = k; soundUri = u },
                    onAddCustomSound = onAddCustomSound,
                    onRemoveCustomSound = onRemoveCustomSound,
                    onRenameCustomSound = onRenameCustomSound,
                    onCheckSoundUsages = onCheckSoundUsages
                )
                Text("مستوى الصوت: ${(volume * 100).toInt()}%", style = MaterialTheme.typography.bodySmall)
                Slider(value = volume, onValueChange = { volume = it })
                Text("الإيقاف بالهز فقط", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    listOf(
                        ShakePolicy.MODE_INHERIT to "الإعداد العام",
                        ShakePolicy.MODE_ON to "مفعّل",
                        ShakePolicy.MODE_OFF to "غير مفعّل"
                    ).forEach { (modeKey, modeLabel) ->
                        FilterChip(
                            selected = shakeOnlyMode.equals(modeKey, ignoreCase = true),
                            onClick = { shakeOnlyMode = modeKey },
                            label = { Text(modeLabel, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center) },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                                .testTag("prayer_notif_shake_only_$modeKey")
                        )
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("مفعّل", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = enabled, onCheckedChange = { enabled = it })
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        initial.copy(
                            label = label.trim(),
                            triggerType = triggerType,
                            offsetMinutes = if (triggerType == "AT_TIME") 0 else offsetMinutes.coerceAtLeast(1),
                            alertMode = alertMode,
                            soundKey = soundKey,
                            soundUri = soundUri,
                            volume = volume,
                            shakeOnlyMode = shakeOnlyMode,
                            isEnabled = enabled
                        )
                    )
                },
                modifier = Modifier.heightIn(min = 48.dp)
            ) { Text("حفظ") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("إلغاء") }
        }
    )
}

/**
 * Pure in-app preview of how a prayer notification looks & sounds using the app's current
 * theme, typography, and AudioUsageCategory.ALARM — schedules ZERO real alarms.
 */
@Composable
private fun PrayerNotificationPreviewDialog(
    prayerLabel: String,
    notification: PrayerNotificationEntity,
    previewPlayer: AudioPreviewPlayer,
    onDismiss: () -> Unit
) {
    val tokens = LocalMawaqeetTokens.current
    var isPlaying by remember { mutableStateOf(false) }

    val title = notification.label.ifBlank {
        when (notification.triggerType.uppercase()) {
            "BEFORE" -> "اقترب وقت صلاة $prayerLabel"
            "AFTER" -> "تذكير بعد أذان $prayerLabel"
            else -> "حان وقت صلاة $prayerLabel"
        }
    }
    val subtitle = when (notification.triggerType.uppercase()) {
        "BEFORE" -> "معاينة تجريبية • متبقٍ ${notification.offsetMinutes} دقيقة"
        "AFTER" -> "معاينة تجريبية • مضى ${notification.offsetMinutes} دقيقة"
        else -> "معاينة تجريبية داخل التطبيق دون جدولة منبّه"
    }

    LaunchedEffect(notification.id) {
        previewPlayer.playPreview(
            soundKey = notification.soundKey,
            volume = notification.volume,
            customUri = notification.soundUri,
            isAdhan = true,
            usageCategory = AudioUsageCategory.ALARM
        )
        isPlaying = true
    }

    val isFullScreen = notification.alertMode.equals("FULLSCREEN", ignoreCase = true)
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = !isFullScreen)
    ) {
        if (isFullScreen) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(tokens.heroGradient())
                    .padding(28.dp)
                    .testTag("prayer_notif_preview_fullscreen"),
                contentAlignment = Alignment.Center
            ) {
                val fg = if (tokens.isDark) NightTextPrimary else WarmIvoryElevated
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Icon(Icons.Rounded.Mosque, contentDescription = null, tint = NightGoldText, modifier = Modifier.size(64.dp))
                    Text("معاينة ملء الشاشة", style = MaterialTheme.typography.labelLarge, color = NightGoldText)
                    Text(title, style = MaterialTheme.typography.headlineMedium, color = fg, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                    Text(subtitle, style = MaterialTheme.typography.bodyLarge, color = fg.copy(alpha = 0.85f), textAlign = TextAlign.Center)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(onClick = {
                            if (isPlaying) { previewPlayer.stop(); isPlaying = false }
                            else {
                                previewPlayer.playPreview(notification.soundKey, notification.volume, notification.soundUri, isAdhan = true, usageCategory = AudioUsageCategory.ALARM)
                                isPlaying = true
                            }
                        }, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text(if (isPlaying) "إيقاف الصوت" else "إعادة تشغيل", color = fg)
                        }
                        Button(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text("إغلاق المعاينة")
                        }
                    }
                }
            }
        } else {
            MawaqeetCard(
                modifier = Modifier.fillMaxWidth().widthIn(max = 360.dp).testTag("prayer_notif_preview_card"),
                cornerRadius = tokens.corners.hero,
                contentPadding = 18.dp
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(
                            modifier = Modifier.size(44.dp).clip(RoundedCornerShape(tokens.corners.small)).background(tokens.gold.copy(alpha = 0.2f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.Mosque, contentDescription = null, tint = tokens.goldText)
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                if (notification.alertMode.equals("STANDARD", ignoreCase = true)) "معاينة إشعار النظام" else "معاينة نافذة منبثقة",
                                style = MaterialTheme.typography.labelSmall,
                                color = tokens.goldText
                            )
                            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = tokens.secondaryText)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(onClick = {
                            if (isPlaying) { previewPlayer.stop(); isPlaying = false }
                            else {
                                previewPlayer.playPreview(notification.soundKey, notification.volume, notification.soundUri, isAdhan = true, usageCategory = AudioUsageCategory.ALARM)
                                isPlaying = true
                            }
                        }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                            Text(if (isPlaying) "إيقاف" else "تشغيل")
                        }
                        Button(onClick = onDismiss, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                            Text("إغلاق")
                        }
                    }
                }
            }
        }
    }
}
