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
    @Volatile var onStatusChanged: ((String) -> Unit)? = null
    @Volatile var currentTrackTitle: String = "Nenhuma faixa"

    private data class Track(val id: String, val title: String, val url: String)

    private val forest = Track(
        "endless-forest", "Endless Forest",
        "https://purrplecat-audio.pages.dev/audio/endless-forest/01-endless-forest.mp3"
    )
    private val ancient = Track(
        "ancient-trees", "Ancient Trees",
        "https://purrplecat-audio.pages.dev/audio/endless-forest/02-ancient-trees.mp3"
    )
    private val silence = Track(
        "where-silence-grows", "Where Silence Grows",
        "https://purrplecat-audio.pages.dev/audio/endless-forest/06-where-silence-grows.mp3"
    )

    fun setEnabled(value: Boolean) {
        enabled = value
        if (!value) stop() else onStatusChanged?.invoke("Música ativada")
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
        currentTrackTitle = track.title
        onStatusChanged?.invoke("Carregando: ${track.title}")
        val next = MediaPlayer()
        player = next
        activeSection = track.id

        try {
            next.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            next.isLooping = true
            next.setVolume(0.42f, 0.42f)
            next.setOnPreparedListener { ready ->
                if (player === ready && enabled) {
                    runCatching {
                        ready.start()
                        onStatusChanged?.invoke("Tocando: ${track.title}")
                    }
                } else {
                    runCatching { ready.release() }
                }
            }
            next.setOnErrorListener { failed, _, _ ->
                if (player === failed) {
                    player = null
                    activeSection = ""
                    onStatusChanged?.invoke("Não foi possível carregar a faixa. Verifique a conexão.")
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
                onStatusChanged?.invoke("Falha ao iniciar a música. Verifique a conexão.")
            }
            runCatching { next.release() }
        }
    }

    fun stop() {
        val old = player
        player = null
        activeSection = ""
        runCatching { old?.release() }
        if (enabled) onStatusChanged?.invoke("Música pausada")
    }

    fun release() = stop()
}
