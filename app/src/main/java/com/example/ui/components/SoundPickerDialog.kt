package com.example.ui.components

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.CustomSoundEntity
import com.example.platform.AudioPreviewPlayer
import com.example.platform.BuiltInSounds
import com.example.platform.PlaybackStatus
import com.example.ui.theme.LocalMawaqeetTokens

/**
 * Reusable inline sound selector button showing the currently active sound for a specific alert
 * and opening [SoundPickerDialog] to choose default, built-in (including أذان محمد القصاص for Adhan),
 * or imported device audio files with live preview.
 */
@Composable
fun SoundPickerField(
    label: String,
    selectedSoundKey: String,
    selectedSoundUri: String?,
    isAdhan: Boolean,
    customSounds: List<CustomSoundEntity>,
    volume: Float = 0.85f,
    onSelect: (soundKey: String, soundUri: String?) -> Unit,
    onAddCustomSound: (CustomSoundEntity) -> Unit,
    onRemoveCustomSound: (CustomSoundEntity) -> Unit,
    modifier: Modifier = Modifier,
    testTag: String = "sound_picker_field"
) {
    val tokens = LocalMawaqeetTokens.current
    val context = LocalContext.current
    var showDialog by remember { mutableStateOf(false) }

    val customName = remember(selectedSoundUri, customSounds) {
        selectedSoundUri?.let { uri ->
            customSounds.firstOrNull { it.uriString == uri }?.displayName
                ?: runCatching { BuiltInSounds.queryDisplayName(context, Uri.parse(uri)) }.getOrNull()
        }
    }
    val displayLabel = remember(selectedSoundKey, selectedSoundUri, customName, isAdhan) {
        if (!selectedSoundUri.isNullOrBlank()) {
            BuiltInSounds.displayLabel(BuiltInSounds.KEY_CUSTOM, customName, isAdhan)
        } else {
            BuiltInSounds.displayLabel(selectedSoundKey, null, isAdhan)
        }
    }

    if (showDialog) {
        SoundPickerDialog(
            title = label,
            isAdhan = isAdhan,
            initialSoundKey = selectedSoundKey,
            initialSoundUri = selectedSoundUri,
            customSounds = customSounds,
            volume = volume,
            onAddCustomSound = onAddCustomSound,
            onRemoveCustomSound = onRemoveCustomSound,
            onDismiss = { showDialog = false },
            onConfirm = { key, uri ->
                onSelect(key, uri)
                showDialog = false
            }
        )
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(tokens.corners.medium))
            .border(1.dp, tokens.cardBorderColor, RoundedCornerShape(tokens.corners.medium))
            .clickable { showDialog = true }
            .testTag(testTag),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = if (selectedSoundKey == BuiltInSounds.KEY_SILENT) Icons.Rounded.VolumeOff else Icons.Rounded.MusicNote,
                contentDescription = label,
                tint = tokens.goldText,
                modifier = Modifier.size(20.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.labelSmall, color = tokens.secondaryText)
                Text(
                    text = displayLabel,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = "تغيير",
                style = MaterialTheme.typography.labelLarge,
                color = tokens.goldText,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
fun SoundPickerDialog(
    title: String,
    isAdhan: Boolean,
    initialSoundKey: String,
    initialSoundUri: String?,
    customSounds: List<CustomSoundEntity>,
    volume: Float = 0.85f,
    onAddCustomSound: (CustomSoundEntity) -> Unit,
    onRemoveCustomSound: (CustomSoundEntity) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: (soundKey: String, soundUri: String?) -> Unit
) {
    val context = LocalContext.current
    val tokens = LocalMawaqeetTokens.current
    val player = remember(context) { AudioPreviewPlayer(context) }
    DisposableEffect(Unit) { onDispose { player.stop() } }

    val scope = if (isAdhan) "ADHAN" else "ALERT"
    val defaultKey = if (isAdhan) BuiltInSounds.KEY_DEFAULT_ADHAN else BuiltInSounds.KEY_DEFAULT
    val builtInPool = if (isAdhan) BuiltInSounds.adhanSounds else BuiltInSounds.reminderSounds
    val scopedCustomSounds = remember(customSounds, scope) {
        customSounds.filter { it.scope == scope }
    }

    var tempKey by remember { mutableStateOf(initialSoundKey) }
    var tempUri by remember { mutableStateOf(initialSoundUri) }
    var playingId by remember { mutableStateOf<String?>(null) }
    var warningText by remember { mutableStateOf<String?>(null) }

    val audioPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val persisted = BuiltInSounds.takePersistableReadPermission(context, uri)
            val displayName = BuiltInSounds.queryDisplayName(context, uri)
            val newSound = CustomSoundEntity(
                displayName = displayName,
                uriString = uri.toString(),
                scope = scope
            )
            onAddCustomSound(newSound)
            tempKey = BuiltInSounds.KEY_CUSTOM
            tempUri = uri.toString()
            warningText = if (persisted) null else "تم اختيار الملف (قد يطلب النظام إعادة اختياره بعد إعادة التشغيل)."
        }
    }

    fun togglePreview(id: String, soundKey: String, customUri: String?) {
        if (playingId == id) {
            player.stop()
            playingId = null
            warningText = null
            return
        }
        val res = player.playPreview(
            soundKey = soundKey,
            volume = volume,
            customUri = customUri,
            isAdhan = isAdhan
        )
        playingId = if (res.status == PlaybackStatus.SILENT) null else id
        warningText = res.messageAr
    }

    AlertDialog(
        onDismissRequest = {
            player.stop()
            onDismiss()
        },
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.LibraryMusic, contentDescription = null, tint = tokens.goldText)
                Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!warningText.isNullOrBlank()) {
                    Surface(
                        color = tokens.errorColor.copy(alpha = 0.12f),
                        shape = RoundedCornerShape(tokens.corners.small),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = warningText!!,
                            style = MaterialTheme.typography.labelSmall,
                            color = tokens.errorColor,
                            modifier = Modifier.padding(8.dp)
                        )
                    }
                }

                // Import audio from device (SAF, no broad storage permissions)
                OutlinedButton(
                    onClick = { audioPicker.launch(arrayOf("audio/*")) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("sound_picker_import_btn")
                ) {
                    Icon(Icons.Rounded.AudioFile, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (isAdhan) "استيراد ملف أذان من الجهاز" else "اختيار نغمة من الجهاز")
                }

                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 310.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    item {
                        Text("الأصوات المدمجة في التطبيق", style = MaterialTheme.typography.labelMedium, color = tokens.secondaryText)
                    }
                    items(builtInPool, key = { it.key }) { snd ->
                        val isSelected = tempUri.isNullOrBlank() && tempKey == snd.key
                        val isPlaying = playingId == snd.key
                        SoundOptionRow(
                            label = snd.labelAr,
                            subtitle = if (snd.rawResId != null) "مضمّن محلياً (دون إنترنت)" else null,
                            isSelected = isSelected,
                            isPlaying = isPlaying,
                            showPlayButton = snd.key != BuiltInSounds.KEY_SILENT,
                            onSelect = {
                                tempKey = snd.key
                                tempUri = null
                                warningText = null
                            },
                            onTogglePlay = { togglePreview(snd.key, snd.key, null) },
                            onDelete = null,
                            testTag = "sound_option_${snd.key}"
                        )
                    }

                    if (scopedCustomSounds.isNotEmpty()) {
                        item {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "الأصوات المستوردة من الجهاز",
                                style = MaterialTheme.typography.labelMedium,
                                color = tokens.secondaryText
                            )
                        }
                        items(scopedCustomSounds, key = { "custom_${it.id}_${it.uriString}" }) { cs ->
                            val isSelected = tempUri == cs.uriString
                            val isPlaying = playingId == cs.uriString
                            val readable = remember(cs.uriString) {
                                runCatching { BuiltInSounds.isUriReadable(context, Uri.parse(cs.uriString)) }.getOrDefault(false)
                            }
                            SoundOptionRow(
                                label = cs.displayName,
                                subtitle = if (readable) "ملف محلي على الجهاز" else "غير متاح — سيُستخدم الصوت الافتراضي",
                                isSelected = isSelected,
                                isPlaying = isPlaying,
                                showPlayButton = true,
                                onSelect = {
                                    tempKey = BuiltInSounds.KEY_CUSTOM
                                    tempUri = cs.uriString
                                    warningText = if (readable) null else "الملف غير متاح حالياً، سيُستخدم الصوت الافتراضي عند التنبيه."
                                },
                                onTogglePlay = { togglePreview(cs.uriString, BuiltInSounds.KEY_CUSTOM, cs.uriString) },
                                onDelete = {
                                    if (playingId == cs.uriString) {
                                        player.stop()
                                        playingId = null
                                    }
                                    if (tempUri == cs.uriString) {
                                        tempKey = defaultKey
                                        tempUri = null
                                    }
                                    onRemoveCustomSound(cs)
                                },
                                testTag = "sound_custom_${cs.id}"
                            )
                        }
                    }
                }

                // Restore Default shortcut
                TextButton(
                    onClick = {
                        player.stop()
                        playingId = null
                        tempKey = defaultKey
                        tempUri = null
                        warningText = null
                    },
                    modifier = Modifier.align(Alignment.Start).heightIn(min = 48.dp).testTag("sound_picker_restore_default")
                ) {
                    Icon(Icons.Rounded.RestartAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("استعادة الصوت الافتراضي")
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    player.stop()
                    onConfirm(tempKey, tempUri)
                },
                modifier = Modifier.heightIn(min = 48.dp).testTag("sound_picker_confirm")
            ) { Text("حفظ الاختيار") }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    player.stop()
                    onDismiss()
                },
                modifier = Modifier.heightIn(min = 48.dp)
            ) { Text("إلغاء") }
        }
    )
}

@Composable
private fun SoundOptionRow(
    label: String,
    subtitle: String?,
    isSelected: Boolean,
    isPlaying: Boolean,
    showPlayButton: Boolean,
    onSelect: () -> Unit,
    onTogglePlay: () -> Unit,
    onDelete: (() -> Unit)?,
    testTag: String
) {
    val tokens = LocalMawaqeetTokens.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(tokens.corners.small))
            .background(if (isSelected) tokens.gold.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
            .border(
                width = if (isSelected) 1.5.dp else 1.dp,
                color = if (isSelected) tokens.gold else tokens.cardBorderColor,
                shape = RoundedCornerShape(tokens.corners.small)
            )
            .clickable { onSelect() }
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = isSelected, onClick = onSelect)
        Column(modifier = Modifier.weight(1f).padding(horizontal = 4.dp)) {
            Text(label, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, style = MaterialTheme.typography.labelSmall, color = tokens.secondaryText, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (showPlayButton) {
            IconButton(onClick = onTogglePlay) {
                Icon(
                    imageVector = if (isPlaying) Icons.Rounded.StopCircle else Icons.Rounded.PlayCircle,
                    contentDescription = if (isPlaying) "إيقاف المعاينة" else "معاينة الصوت",
                    tint = tokens.goldText
                )
            }
        }
        if (onDelete != null) {
            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = "إزالة من قائمة التطبيق فقط",
                    tint = tokens.errorColor
                )
            }
        }
    }
}
