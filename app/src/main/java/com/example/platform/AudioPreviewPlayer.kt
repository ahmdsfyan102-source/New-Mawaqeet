package com.example.platform

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.net.Uri

data class BuiltInSound(val key: String, val labelAr: String)

object BuiltInSounds {
    val adhanSounds = listOf(
        BuiltInSound("DEFAULT_ADHAN", "الأذان الافتراضي (نغمة النظام)"),
        BuiltInSound("SOFT_ADHAN", "تنبيه هادئ للصلاة"),
        BuiltInSound("FAJR_TONE", "نغمة الفجر الهادئة")
    )

    val reminderSounds = listOf(
        BuiltInSound("SOFT_BELL", "جرس ناعم"),
        BuiltInSound("SOFT_CHIME", "رنين لطيف"),
        BuiltInSound("GENTLE_PING", "نقرة صوتية خفيفة"),
        BuiltInSound("SILENT", "صامت")
    )
}

class AudioPreviewPlayer(private val context: Context) {
    private var mediaPlayer: MediaPlayer? = null
    private var toneGenerator: ToneGenerator? = null
    private var activeKey: String? = null

    val isPlaying: Boolean get() = mediaPlayer?.isPlaying == true || toneGenerator != null
    val currentKey: String? get() = activeKey

    fun playPreview(soundKey: String, volume: Float, customUri: String? = null) {
        stop()
        if (soundKey == "SILENT") return
        activeKey = soundKey
        val vol = volume.coerceIn(0f, 1f)

        try {
            val uri: Uri? = when {
                !customUri.isNullOrBlank() -> Uri.parse(customUri)
                soundKey == "DEFAULT_ADHAN" -> RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                soundKey == "SOFT_ADHAN" || soundKey == "FAJR_TONE" -> RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                else -> RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            }
            if (uri != null) {
                val mp = MediaPlayer().apply {
                    setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    setDataSource(context, uri)
                    setVolume(vol, vol)
                    isLooping = false
                    setOnCompletionListener { stop() }
                    prepare()
                    start()
                }
                mediaPlayer = mp
            } else {
                playFallbackTone(vol)
            }
        } catch (_: Exception) {
            playFallbackTone(vol)
        }
    }

    private fun playFallbackTone(volume: Float) {
        try {
            val gen = ToneGenerator(AudioManager.STREAM_MUSIC, (volume * 100).toInt().coerceIn(5, 100))
            gen.startTone(ToneGenerator.TONE_PROP_BEEP, 350)
            toneGenerator = gen
        } catch (_: Exception) {
            // Device may be muted/restricted
        }
    }

    fun updateVolume(volume: Float) {
        val vol = volume.coerceIn(0f, 1f)
        mediaPlayer?.setVolume(vol, vol)
    }

    fun playSoftClick(enabled: Boolean) {
        if (!enabled) return
        try {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            am?.playSoundEffect(AudioManager.FX_KEY_CLICK, 0.35f)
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
    }
}
