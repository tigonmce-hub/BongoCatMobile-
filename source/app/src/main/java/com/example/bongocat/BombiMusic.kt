package com.example.bongocat

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.sin

/** Trilhas chiptune originais geradas localmente; cada seção tem uma melodia própria. */
class BombiMusic {
    private var track: AudioTrack? = null
    private var activeSection = ""
    private var enabled = true

    fun setEnabled(value: Boolean) {
        enabled = value
        if (!value) stop()
    }

    fun playForScreen(screen: Int) {
        if (!enabled) return
        val section = when (screen) {
            in 0..5 -> "tutorial"
            6 -> "home"
            7 -> "ai"
            8 -> "profile"
            9 -> "rewards"
            10 -> "creator"
            11, 12 -> "settings"
            13 -> "store"
            14 -> "achievements"
            else -> return
        }
        if (section == activeSection && track?.playState == AudioTrack.PLAYSTATE_PLAYING) return
        stop()
        val melodies = mapOf(
            "tutorial" to intArrayOf(523,659,784,659,587,698,880,698,523,659,784,988,784,659,587,523),
            "home" to intArrayOf(392,494,587,784,659,587,494,440,392,494,587,659,784,659,587,494),
            "ai" to intArrayOf(440,554,659,880,784,659,554,494,440,554,659,740,880,740,659,554),
            "profile" to intArrayOf(587,698,784,988,880,784,698,659,587,698,784,880,988,880,784,698),
            "rewards" to intArrayOf(659,784,988,784,880,1046,1175,1046,988,880,784,659,784,880,988,1175),
            "creator" to intArrayOf(330,440,554,659,554,440,494,587,740,587,494,440,330,440,554,659),
            "settings" to intArrayOf(392,440,494,587,494,440,392,330,392,494,587,659,587,494,440,392),
            "store" to intArrayOf(523,659,784,1046,988,784,659,587,523,659,784,880,1046,880,784,659),
            "achievements" to intArrayOf(523,659,784,1046,1175,1046,880,784,659,784,880,1046,1318,1175,1046,880)
        )
        val notes = melodies[section] ?: return
        runCatching {
            val sampleRate = 22050
            val noteSamples = (sampleRate * 0.145f).toInt()
            val samples = ShortArray(noteSamples * notes.size)
            notes.forEachIndexed { noteIndex, frequency ->
                for (i in 0 until noteSamples) {
                    val t = i.toDouble() / sampleRate
                    val edge = minOf(1.0, i / 180.0, (noteSamples - i) / 260.0).coerceAtLeast(0.0)
                    samples[noteIndex * noteSamples + i] = (sin(2.0 * PI * frequency * t) * edge * 1800.0).toInt().toShort()
                }
            }
            val audioFormat = AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(sampleRate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()
            val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
            val player = AudioTrack.Builder().setAudioAttributes(attributes).setAudioFormat(audioFormat)
                .setBufferSizeInBytes(samples.size * 2).setTransferMode(AudioTrack.MODE_STATIC).build()
            player.setVolume(0.10f)
            player.write(samples, 0, samples.size)
            player.setLoopPoints(0, samples.size, -1)
            player.play()
            track = player
            activeSection = section
        }.onFailure { stop() }
    }

    fun stop() {
        val old = track
        track = null
        activeSection = ""
        runCatching { old?.pause() }
        runCatching { old?.flush() }
        runCatching { old?.release() }
    }

    fun release() = stop()
}
