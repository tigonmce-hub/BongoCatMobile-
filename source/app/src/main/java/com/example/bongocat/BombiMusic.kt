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
    private val tricks = Track(
        "tricks", "Tricks",
        "https://purrplecat-audio.pages.dev/audio/endless-forest/03-tricks.mp3"
    )
    private val paranormal = Track(
        "paranormal", "Paranormal",
        "https://purrplecat-audio.pages.dev/audio/endless-forest/04-paranormal.mp3"
    )
    private val turnBack = Track(
        "turn-back", "Turn Back",
        "https://purrplecat-audio.pages.dev/audio/endless-forest/05-turn-back.mp3"
    )
    private val goingInCircles = Track(
        "going-in-circles", "Going in Circles",
        "https://purrplecat-audio.pages.dev/audio/endless-forest/07-going-in-circles.mp3"
    )
    private val middleOfNowhere = Track(
        "middle-of-nowhere", "Middle of Nowhere",
        "https://purrplecat-audio.pages.dev/audio/endless-forest/08-middle-of-nowhere.mp3"
    )
    private val spirits = Track(
        "spirits", "Spirits",
        "https://purrplecat-audio.pages.dev/audio/endless-forest/11-spirits.mp3"
    )
    private val untilDawn = Track(
        "until-dawn", "Until Dawn",
        "https://purrplecat-audio.pages.dev/audio/endless-forest/13-until-dawn.mp3"
    )

    fun setEnabled(value: Boolean) {
        enabled = value
        if (!value) stop() else onStatusChanged?.invoke("Música ativada")
    }

    fun playForScreen(screen: Int) {
        if (!enabled) return
        val track = when (screen) {
            in 0..5 -> silence       // Tutorial: faixa mais suave.
            6 -> forest              // Início.
            7 -> middleOfNowhere     // IA.
            8 -> ancient             // Perfil.
            9 -> silence             // Saldo diário.
            10 -> goingInCircles     // Creator Studio.
            11 -> ancient            // Configurações.
            12 -> middleOfNowhere    // Personalização.
            13 -> untilDawn          // Loja: faixa ambiente.
            14 -> spirits            // Conquistas.
            15 -> silence            // Tutorial de roupas.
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
            next.setVolume(0.28f, 0.28f)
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
