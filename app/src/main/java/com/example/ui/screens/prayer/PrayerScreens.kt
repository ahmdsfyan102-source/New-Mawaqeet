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
import androidx.compose.ui.unit.dp
import com.example.data.local.AppSettingsEntity
import com.example.data.local.CustomSoundEntity
import com.example.data.local.PrayerConfigEntity
import com.example.data.local.SunnahRawatibProgressEntity
import com.example.domain.format.FormatUtils
import com.example.domain.prayer.PrayerCalculator
import com.example.domain.prayer.PrayerStatus
import com.example.platform.AudioPreviewPlayer
import com.example.platform.BuiltInSounds
import com.example.ui.components.MawaqeetCard
import com.example.ui.components.MawaqeetEmptyState
import com.example.ui.components.SoundPickerField
import com.example.ui.theme.*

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
        contentPadding = PaddingValues(top = 8.dp, bottom = 100.dp),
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
    customSounds: List<CustomSoundEntity> = emptyList(),
    onSaveConfig: (PrayerConfigEntity) -> Unit,
    onTogglePrayerSnooze: (Boolean) -> Unit,
    onAddCustomSound: (CustomSoundEntity) -> Unit = {},
    onRemoveCustomSound: (CustomSoundEntity) -> Unit = {}
) {
    val context = LocalContext.current
    val tokens = LocalMawaqeetTokens.current
    val previewPlayer = remember(context) { AudioPreviewPlayer(context) }
    var playingPreviewKey by remember { mutableStateOf<String?>(null) }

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
    // Initially all collapsed; only ONE expanded at a time.
    var expandedKey by remember { mutableStateOf<String?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = tokens.spacing.screenPadding),
        contentPadding = PaddingValues(top = 8.dp, bottom = 100.dp),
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

                        // Independent Pre-Adhan Reminder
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
                                customSounds = customSounds,
                                volume = cfg.adhanVolume,
                                onSelect = { key, uri ->
                                    onSaveConfig(cfg.copy(preReminderSoundKey = key, preReminderSoundUri = uri))
                                },
                                onAddCustomSound = onAddCustomSound,
                                onRemoveCustomSound = onRemoveCustomSound,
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
                                customSounds = customSounds,
                                volume = cfg.adhanVolume,
                                onSelect = { key, uri ->
                                    onSaveConfig(cfg.copy(postReminderSoundKey = key, postReminderSoundUri = uri))
                                },
                                onAddCustomSound = onAddCustomSound,
                                onRemoveCustomSound = onRemoveCustomSound,
                                testTag = "prayer_post_sound_${prayer.key.name}"
                            )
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
