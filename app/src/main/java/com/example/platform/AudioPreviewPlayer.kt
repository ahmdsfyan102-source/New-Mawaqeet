package com.example.platform

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.net.Uri
import android.provider.OpenableColumns
import androidx.annotation.RawRes
import com.example.R

enum class AudioUsageCategory(
    val audioAttributesUsage: Int,
    val toneGeneratorStream: Int,
    val audioFocusGain: Int,
    val labelAr: String
) {
    ALARM(
        audioAttributesUsage = AudioAttributes.USAGE_ALARM,
        toneGeneratorStream = AudioManager.STREAM_ALARM,
        audioFocusGain = AudioManager.AUDIOFOCUS_GAIN_TRANSIENT,
        labelAr = "منبّه"
    ),
    NOTIFICATION(
        audioAttributesUsage = AudioAttributes.USAGE_NOTIFICATION,
        toneGeneratorStream = AudioManager.STREAM_NOTIFICATION,
        audioFocusGain = AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK,
        labelAr = "إشعار"
    ),
    RINGTONE(
        audioAttributesUsage = AudioAttributes.USAGE_NOTIFICATION_RINGTONE,
        toneGeneratorStream = AudioManager.STREAM_RING,
        audioFocusGain = AudioManager.AUDIOFOCUS_GAIN_TRANSIENT,
        labelAr = "رنين"
    ),
    MEDIA(
        audioAttributesUsage = AudioAttributes.USAGE_MEDIA,
        toneGeneratorStream = AudioManager.STREAM_MUSIC,
        audioFocusGain = AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK,
        labelAr = "وسائط"
    );

    companion object {
        fun forSection(section: String): AudioUsageCategory = when (section.trim().uppercase()) {
            "PRAYER", "MEDICATION", "APPOINTMENT", "ALARM" -> ALARM
            "RINGTONE", "CALL" -> RINGTONE
            "MEDIA", "AUDIO_PREVIEW_MEDIA" -> MEDIA
            else -> NOTIFICATION
        }
    }
}

data class BuiltInSound(
    val key: String,
    val labelAr: String,
    @RawRes val rawResId: Int? = null,
    val isAdhan: Boolean = false
)

enum class PlaybackStatus {
    PLAYING_SELECTED,
    PLAYING_FALLBACK_MISSING_URI,
    SILENT,
    FAILED
}

data class PlaybackResult(
    val status: PlaybackStatus,
    val resolvedUri: Uri? = null,
    val messageAr: String? = null
)

object BuiltInSounds {
    const val KEY_DEFAULT = "DEFAULT"
    const val KEY_DEFAULT_ADHAN = "DEFAULT_ADHAN"
    const val KEY_ADHAN_MOHAMMED_ALQASSAS = "ADHAN_MOHAMMED_ALQASSAS"
    const val KEY_ADHAN_ALI_ALMULLA = "ADHAN_ALI_ALMULLA"
    const val KEY_ADHAN_MOHAMMED_RAMADAN = "ADHAN_MOHAMMED_RAMADAN"
    const val KEY_ADHAN_AL_AQSA = "ADHAN_AL_AQSA"
    const val KEY_ADHAN_ABDELBASIT = "ADHAN_ABDELBASIT"
    const val KEY_ADHAN_NASSER_ALQATAMI = "ADHAN_NASSER_ALQATAMI"
    const val KEY_CUSTOM = "CUSTOM"
    const val KEY_SILENT = "SILENT"

    // Bundled Adhan library. All files are local raw resources and work fully offline.
    val adhanSounds: List<BuiltInSound> = listOf(
        BuiltInSound(KEY_ADHAN_MOHAMMED_ALQASSAS, "أذان محمد القصاص", rawResId = R.raw.adhan_mohammed_alqassas, isAdhan = true),
        BuiltInSound(KEY_ADHAN_ALI_ALMULLA, "علي الملا", rawResId = R.raw.adhan_ali_almulla, isAdhan = true),
        BuiltInSound(KEY_ADHAN_MOHAMMED_RAMADAN, "محمد رمضان", rawResId = R.raw.adhan_mohammed_ramadan, isAdhan = true),
        BuiltInSound(KEY_ADHAN_AL_AQSA, "المسجد الأقصى", rawResId = R.raw.adhan_al_aqsa_mosque, isAdhan = true),
        BuiltInSound(KEY_ADHAN_ABDELBASIT, "عبدالباسط عبدالصمد", rawResId = R.raw.adhan_abdelbaset_abdelsamad, isAdhan = true),
        BuiltInSound(KEY_ADHAN_NASSER_ALQATAMI, "ناصر القطامي", rawResId = R.raw.adhan_nasser_alqatami, isAdhan = true),
        BuiltInSound(KEY_DEFAULT_ADHAN, "الأذان الافتراضي (نغمة النظام)", isAdhan = true),
        BuiltInSound("SOFT_ADHAN", "تنبيه هادئ للصلاة", isAdhan = true),
        BuiltInSound("FAJR_TONE", "نغمة الفجر الهادئة", isAdhan = true),
        BuiltInSound(KEY_SILENT, "صامت", isAdhan = true)
    )

    val reminderSounds: List<BuiltInSound> = listOf(
        BuiltInSound(KEY_DEFAULT, "النغمة الافتراضية للنظام"),
        BuiltInSound("SOFT_BELL", "جرس ناعم"),
        BuiltInSound("SOFT_CHIME", "رنين لطيف"),
        BuiltInSound("GENTLE_PING", "نقرة صوتية خفيفة"),
        BuiltInSound(KEY_SILENT, "صامت")
    )

    val allBuiltInSounds: List<BuiltInSound> = adhanSounds + reminderSounds.filter { it.key != KEY_SILENT }

    fun findByKey(key: String): BuiltInSound? =
        adhanSounds.firstOrNull { it.key == key } ?: reminderSounds.firstOrNull { it.key == key }

    fun displayLabel(key: String, customName: String? = null, isAdhan: Boolean = false): String {
        if (key == KEY_CUSTOM) return customName?.takeIf { it.isNotBlank() } ?: "ملف صوتي من الجهاز"
        findByKey(key)?.let { return it.labelAr }
        return if (isAdhan) "الأذان الافتراضي (نغمة النظام)" else "النغمة الافتراضية للنظام"
    }

    fun rawResourceUri(context: Context, @RawRes resId: Int): Uri =
        Uri.parse("android.resource://${context.packageName}/$resId")

    fun resolveAudioUri(
        context: Context,
        soundKey: String,
        customUri: String?,
        isAdhan: Boolean = false
    ): Pair<Uri?, Boolean> {
        if (soundKey == KEY_SILENT) return null to false
        if (!customUri.isNullOrBlank()) {
            val parsed = runCatching { Uri.parse(customUri) }.getOrNull()
            if (parsed != null && isUriReadable(context, parsed)) {
                return parsed to false
            }
            // Custom URI is missing, moved, or permission revoked -> fallback to default sound
            return defaultSystemUri(isAdhan) to true
        }
        val builtIn = findByKey(soundKey)
        if (builtIn?.rawResId != null) {
            return rawResourceUri(context, builtIn.rawResId) to false
        }
        return when (soundKey) {
            KEY_DEFAULT_ADHAN -> RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM) to false
            "SOFT_ADHAN", "FAJR_TONE" -> RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION) to false
            "SOFT_BELL", "SOFT_CHIME", "GENTLE_PING", KEY_DEFAULT -> defaultSystemUri(isAdhan) to false
            else -> defaultSystemUri(isAdhan) to false
        }
    }

    fun defaultSystemUri(isAdhan: Boolean): Uri? {
        return if (isAdhan) {
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        } else {
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
        }
    }

    fun isUriReadable(context: Context, uri: Uri): Boolean {
        return try {
            context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { true } ?: false
        } catch (_: Exception) {
            false
        }
    }

    fun takePersistableReadPermission(context: Context, uri: Uri): Boolean {
        return runCatching {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION
            context.contentResolver.takePersistableUriPermission(uri, flags)
            true
        }.getOrDefault(false)
    }

    fun queryDisplayName(context: Context, uri: Uri): String {
        val fromCursor = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
        val raw = fromCursor?.takeIf { it.isNotBlank() }
            ?: uri.lastPathSegment?.substringAfterLast('/')?.substringAfterLast(':')
            ?: "ملف صوتي مخصص"
        return raw.trim().take(80)
    }
}

class AudioPreviewPlayer(private val context: Context) {
    private var mediaPlayer: MediaPlayer? = null
    private var toneGenerator: ToneGenerator? = null
    private var activeKey: String? = null
    private var activeFocusRequest: android.media.AudioFocusRequest? = null
    private val audioManager by lazy { context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager }

    val isPlaying: Boolean get() = mediaPlayer?.isPlaying == true || toneGenerator != null
    val currentKey: String? get() = activeKey

    fun isAlarmStreamMuted(): Boolean {
        val am = audioManager ?: return false
        return runCatching { am.getStreamVolume(AudioManager.STREAM_ALARM) == 0 }.getOrDefault(false)
    }

    fun playPreview(
        soundKey: String,
        volume: Float,
        customUri: String? = null,
        isAdhan: Boolean = soundKey in BuiltInSounds.adhanSounds.map { it.key },
        usageAlarm: Boolean = false,
        usageCategory: AudioUsageCategory = when {
            usageAlarm || isAdhan -> AudioUsageCategory.ALARM
            else -> AudioUsageCategory.NOTIFICATION
        },
        looping: Boolean = false,
        ignoreTransientFocusLoss: Boolean = false,
        onPlaybackCompleted: ((completedCycles: Int) -> Boolean)? = null
    ): PlaybackResult {
        stop()
        if (soundKey == BuiltInSounds.KEY_SILENT) {
            android.util.Log.i("AudioPreviewPlayer", "Sound explicitly set to SILENT")
            return PlaybackResult(PlaybackStatus.SILENT)
        }
        activeKey = if (!customUri.isNullOrBlank()) customUri else soundKey
        val vol = volume.coerceIn(0f, 1f)

        val (resolvedUri, usedFallback) = BuiltInSounds.resolveAudioUri(
            context = context,
            soundKey = soundKey,
            customUri = customUri,
            isAdhan = isAdhan
        )
        if (usedFallback) {
            android.util.Log.w("AudioPreviewPlayer", "Custom audio URI unreadable ($customUri); falling back for key=$soundKey")
        }

        val audioAttrs = AudioAttributes.Builder()
            .setUsage(usageCategory.audioAttributesUsage)
            .setContentType(if (isAdhan) AudioAttributes.CONTENT_TYPE_MUSIC else AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        requestAudioFocus(audioAttrs, usageCategory, ignoreTransientFocusLoss)

        try {
            if (resolvedUri != null) {
                val mp = MediaPlayer().apply {
                    setAudioAttributes(audioAttrs)
                    setDataSource(context, resolvedUri)
                    setVolume(vol, vol)
                    isLooping = looping
                    var completedCycles = 0
                    setOnCompletionListener {
                        completedCycles += 1
                        val continuePlayback = onPlaybackCompleted?.invoke(completedCycles) ?: false
                        if (looping || continuePlayback) {
                            runCatching {
                                seekTo(0)
                                start()
                            }.onFailure {
                                android.util.Log.e("AudioPreviewPlayer", "Could not restart completed alarm audio", it)
                                stop()
                            }
                        } else {
                            stop()
                        }
                    }
                    setOnErrorListener { _, what, extra ->
                        android.util.Log.e("AudioPreviewPlayer", "MediaPlayer error what=$what extra=$extra key=$soundKey")
                        stop()
                        playFallbackTone(vol, usageCategory)
                        true
                    }
                    prepare()
                    start()
                }
                mediaPlayer = mp
                android.util.Log.i("AudioPreviewPlayer", "Playing key=$soundKey uri=$resolvedUri fallback=$usedFallback looping=$looping usage=${usageCategory.name}")
                return if (usedFallback) {
                    PlaybackResult(
                        status = PlaybackStatus.PLAYING_FALLBACK_MISSING_URI,
                        resolvedUri = resolvedUri,
                        messageAr = "الملف الصوتي غير متاح حالياً، تم استخدام الصوت الافتراضي."
                    )
                } else {
                    PlaybackResult(PlaybackStatus.PLAYING_SELECTED, resolvedUri)
                }
            } else {
                playFallbackTone(vol, usageCategory)
                return PlaybackResult(
                    status = if (usedFallback) PlaybackStatus.PLAYING_FALLBACK_MISSING_URI else PlaybackStatus.PLAYING_SELECTED,
                    messageAr = if (usedFallback) "الملف الصوتي غير متاح حالياً، تم تشغيل نغمة بديلة." else null
                )
            }
        } catch (e: Exception) {
            android.util.Log.e("AudioPreviewPlayer", "Playback failed for key=$soundKey uri=$resolvedUri; playing fallback tone", e)
            playFallbackTone(vol, usageCategory)
            return PlaybackResult(
                status = if (usedFallback || !customUri.isNullOrBlank()) PlaybackStatus.PLAYING_FALLBACK_MISSING_URI else PlaybackStatus.FAILED,
                messageAr = "تعذّر تشغيل الملف الصوتي المحدد، تم تشغيل نغمة بديلة."
            )
        }
    }

    private fun requestAudioFocus(
        attrs: AudioAttributes,
        category: AudioUsageCategory,
        ignoreTransientFocusLoss: Boolean = false
    ) {
        val am = audioManager ?: return
        runCatching {
            val req = android.media.AudioFocusRequest.Builder(category.audioFocusGain)
                .setAudioAttributes(attrs)
                .setWillPauseWhenDucked(false)
                .setOnAudioFocusChangeListener { change ->
                    if (change == AudioManager.AUDIOFOCUS_LOSS && !ignoreTransientFocusLoss) {
                        stop()
                    } else if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT && !ignoreTransientFocusLoss) {
                        stop()
                    } else if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) {
                        runCatching { mediaPlayer?.setVolume(0.35f, 0.35f) }
                    } else if (change == AudioManager.AUDIOFOCUS_GAIN) {
                        runCatching { mediaPlayer?.setVolume(1f, 1f) }
                    }
                }
                .build()
            if (am.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
                activeFocusRequest = req
            }
        }
    }

    private fun abandonAudioFocus() {
        val req = activeFocusRequest ?: return
        activeFocusRequest = null
        runCatching { audioManager?.abandonAudioFocusRequest(req) }
    }

    private fun playFallbackTone(volume: Float, usageCategory: AudioUsageCategory) {
        try {
            val gen = ToneGenerator(usageCategory.toneGeneratorStream, (volume * 100).toInt().coerceIn(10, 100))
            gen.startTone(ToneGenerator.TONE_PROP_BEEP, 550)
            toneGenerator = gen
        } catch (_: Exception) {
            // Device may be muted/restricted or JVM test environment
        }
    }

    fun updateVolume(volume: Float) {
        val vol = volume.coerceIn(0f, 1f)
        runCatching { mediaPlayer?.setVolume(vol, vol) }
    }

    fun playSoftClick(enabled: Boolean) {
        if (!enabled) return
        try {
            audioManager?.playSoundEffect(AudioManager.FX_KEY_CLICK, 0.35f)
        } catch (_: Exception) {
        }
    }

    fun stop() {
        try {
            mediaPlayer?.stop()
        } catch (_: Exception) {
        }
        try {
            mediaPlayer?.release()
        } catch (_: Exception) {
        }
        mediaPlayer = null
        try {
            toneGenerator?.release()
        } catch (_: Exception) {
        }
        toneGenerator = null
        activeKey = null
        abandonAudioFocus()
    }
}
