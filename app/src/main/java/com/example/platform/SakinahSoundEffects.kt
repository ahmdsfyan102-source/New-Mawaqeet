package com.example.platform

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.util.Log
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Generates and plays gentle, short, non-alarm focus sound effects for Sakinah session
 * start and completion using pure in-memory PCM synthesis (`AudioTrack`).
 *
 * Design decisions:
 * - Zero internet dependencies or external downloads required.
 * - Compatible with Android 8.0 (API 26) and newer.
 * - Routed through `USAGE_NOTIFICATION_EVENT` (not the media channel) so gentle cues behave
 *   appropriately without sounding like a loud alarm or hijacking media playback.
 */
object SakinahSoundEffects {
    private const val TAG = "SakinahSoundEffects"
    private const val SAMPLE_RATE = 44_100
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    data class TonePreset(val key: String, val labelAr: String, val notesHz: List<Double>, val noteDurationMs: Int)

    const val KEY_SILENT = "SILENT"
    const val KEY_START_DEFAULT = "GENTLE_FOCUS_START"
    const val KEY_COMPLETE_DEFAULT = "GENTLE_FOCUS_COMPLETE"

    val startPresets: List<TonePreset> = listOf(
        TonePreset(KEY_START_DEFAULT, "بداية هادئة (نغمتان لطيفـتان)", listOf(392.0, 523.25), 240),
        TonePreset("SOFT_CHIME_START", "رنين دافئ خفيف", listOf(440.0, 554.37), 220),
        TonePreset("QUIET_WOOD_START", "نقرة خشبية مريحة", listOf(329.63, 392.0), 180),
        TonePreset(KEY_SILENT, "صامت", emptyList(), 0)
    )

    val completePresets: List<TonePreset> = listOf(
        TonePreset(KEY_COMPLETE_DEFAULT, "إنجاز متناغم (ثلاث نغمات)", listOf(523.25, 659.25, 783.99), 260),
        TonePreset("WARM_CHORD_COMPLETE", "نغمة إتمام دافئة", listOf(440.0, 554.37, 659.25), 290),
        TonePreset("CALM_BELL_COMPLETE", "جرس إتمام هادئ", listOf(587.33, 880.0), 340),
        TonePreset(KEY_SILENT, "صامت", emptyList(), 0)
    )

    fun startLabel(key: String): String =
        startPresets.firstOrNull { it.key == key }?.labelAr ?: startPresets.first().labelAr

    fun completeLabel(key: String): String =
        completePresets.firstOrNull { it.key == key }?.labelAr ?: completePresets.first().labelAr

    fun playStartPreview(context: Context, key: String) {
        playPresetAsync(context, startPresets.firstOrNull { it.key == key } ?: startPresets.first(), volume = 0.45f)
    }

    fun playCompletePreview(context: Context, key: String) {
        playPresetAsync(context, completePresets.firstOrNull { it.key == key } ?: completePresets.first(), volume = 0.50f)
    }

    fun playSessionStart(context: Context, enabled: Boolean, key: String) {
        if (!enabled || key == KEY_SILENT) return
        val preset = startPresets.firstOrNull { it.key == key } ?: startPresets.first()
        playPresetAsync(context, preset, volume = 0.42f)
    }

    fun playSessionComplete(context: Context, enabled: Boolean, key: String) {
        if (!enabled || key == KEY_SILENT) return
        val preset = completePresets.firstOrNull { it.key == key } ?: completePresets.first()
        playPresetAsync(context, preset, volume = 0.48f)
    }

    internal fun synthesizePcm16(preset: TonePreset, volume: Float): ShortArray {
        if (preset.notesHz.isEmpty() || preset.noteDurationMs <= 0) return ShortArray(0)
        val noteSamples = (SAMPLE_RATE * preset.noteDurationMs) / 1000
        val overlapSamples = (noteSamples * 0.25).toInt()
        val tailSamples = (SAMPLE_RATE * 0.35).toInt()
        val step = (noteSamples - overlapSamples).coerceAtLeast(1)
        val totalSamples = step * preset.notesHz.size + tailSamples
        val mix = DoubleArray(totalSamples)
        val amp = volume.coerceIn(0.05f, 0.85f).toDouble() * 0.55

        preset.notesHz.forEachIndexed { idx, freq ->
            val start = idx * step
            val durationSamples = noteSamples + tailSamples
            for (i in 0 until durationSamples) {
                val pos = start + i
                if (pos >= totalSamples) break
                val t = i.toDouble() / SAMPLE_RATE
                val attack = (t / 0.018).coerceIn(0.0, 1.0)
                val decay = exp(-t * 4.8)
                val fundamental = sin(2.0 * PI * freq * t)
                val overtone = 0.22 * sin(2.0 * PI * (freq * 2.0) * t) * exp(-t * 8.0)
                mix[pos] += (fundamental + overtone) * attack * decay * amp
            }
        }

        val out = ShortArray(totalSamples)
        for (i in 0 until totalSamples) {
            val clamped = mix[i].coerceIn(-0.98, 0.98)
            out[i] = (clamped * Short.MAX_VALUE).toInt().toShort()
        }
        return out
    }

    private fun playPresetAsync(context: Context, preset: TonePreset, volume: Float) {
        if (preset.key == KEY_SILENT || preset.notesHz.isEmpty()) return
        scope.launch {
            runCatching {
                val pcm = synthesizePcm16(preset, volume)
                if (pcm.isEmpty()) return@launch
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                val format = AudioFormat.Builder()
                    .setSampleRate(SAMPLE_RATE)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
                val byteLen = pcm.size * 2
                val builder = AudioTrack.Builder()
                    .setAudioAttributes(attrs)
                    .setAudioFormat(format)
                    .setBufferSizeInBytes(byteLen)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    builder.setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                }
                val track = builder.build()
                try {
                    track.write(pcm, 0, pcm.size)
                    track.play()
                    val sleepMs = ((pcm.size.toLong() * 1000L) / SAMPLE_RATE) + 120L
                    Thread.sleep(sleepMs)
                } finally {
                    runCatching { track.stop() }
                    runCatching { track.release() }
                }
            }.onFailure { err ->
                Log.w(TAG, "Unable to play Sakinah tone preset=${preset.key}", err)
            }
        }
    }
}
