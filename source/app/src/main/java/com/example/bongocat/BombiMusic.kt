package com.example.bongocat

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer

/**
 * Trilhas lo-fi licenciadas para uso no aplicativo.
 * As faixas são reproduzidas diretamente da hospedagem oficial do artista.
 * Crédito obrigatório: Music by Purrple Cat — CC BY 4.0.
 */
class BombiMusic(context: Context) {
    private val appContext = context.applicationContext
    private var player: MediaPlayer? = null
    private var activeSection = ""
    private var enabled = true

    private data class Track(val id: String, val url: String)

    private val forest = Track(
        "endless-forest",
        "https://purrplecat-audio.pages.dev/audio/endless-forest/01-endless-forest.mp3"
    )
    private val ancient = Track(
        "ancient-trees",
        "https://purrplecat-audio.pages.dev/audio/endless-forest/02-ancient-trees.mp3"
    )
    private val silence = Track(
        "where-silence-grows",
        "https://purrplecat-audio.pages.dev/audio/endless-forest/06-where-silence-grows.mp3"
    )

    fun setEnabled(value: Boolean) {
        enabled = value
        if (!value) stop()
    }

    fun playForScreen(screen: Int) {
        if (!enabled) return
        val track = when (screen) {
            in 0..5, 6 -> forest
            7, 8 -> ancient
            9, 13, 14 -> silence
            10, 11, 12 -> ancient
            else -> return
        }
        if (track.id == activeSection && player != null) return

        stop()
        val next = MediaPlayer()
        player = next
        activeSection = track.id

        try {
            next.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            next.isLooping = true
            next.setVolume(0.22f, 0.22f)
            next.setOnPreparedListener { ready ->
                if (player === ready && enabled) {
                    runCatching { ready.start() }
                } else {
                    runCatching { ready.release() }
                }
            }
            next.setOnErrorListener { failed, _, _ ->
                if (player === failed) {
                    player = null
                    activeSection = ""
                }
                runCatching { failed.release() }
                true
            }
            next.setDataSource(track.url)
            next.prepareAsync()
        } catch (_: Exception) {
            if (player === next) {
                player = null
                activeSection = ""
            }
            runCatching { next.release() }
        }
    }

    fun stop() {
        val old = player
        player = null
        activeSection = ""
        runCatching { old?.release() }
    }

    fun release() = stop()
}
