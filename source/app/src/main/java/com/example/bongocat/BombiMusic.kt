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

    private val warmHorizon = Track(
        "warm-horizon", "Warm Horizon",
        "https://purrplecat-audio.pages.dev/audio/mellow-skies/01-warm-horizon.mp3"
    )
    private val gentleBreeze = Track(
        "gentle-breeze", "Gentle Breeze",
        "https://purrplecat-audio.pages.dev/audio/mellow-skies/03-gentle-breeze.mp3"
    )
    private val calmWaters = Track(
        "calm-waters", "Calm Waters",
        "https://purrplecat-audio.pages.dev/audio/mellow-skies/10-calm-waters.mp3"
    )
    private val serenityNow = Track(
        "serenity-now", "Serenity Now",
        "https://purrplecat-audio.pages.dev/audio/tranquil-trails/01-serenity-now.mp3"
    )
    private val coolBreeze = Track(
        "cool-breeze", "Cool Breeze",
        "https://purrplecat-audio.pages.dev/audio/tranquil-trails/05-cool-breeze.mp3"
    )
    private val morningDew = Track(
        "morning-dew", "Morning Dew",
        "https://purrplecat-audio.pages.dev/audio/tranquil-trails/10-morning-dew.mp3"
    )

    fun setEnabled(value: Boolean) {
        enabled = value
        if (!value) stop() else onStatusChanged?.invoke("Música ativada")
    }

    fun playForScreen(screen: Int) {
        if (!enabled) return
        val track = when (screen) {
            in 0..5 -> coolBreeze       // Tutorial inicial: faixa suave.
            6 -> warmHorizon           // Início.
            7 -> gentleBreeze           // IA.
            8 -> calmWaters             // Perfil.
            9 -> morningDew             // Saldo diário.
            10 -> gentleBreeze          // Creator Studio.
            11 -> morningDew            // Configurações.
            12 -> calmWaters             // Personalização.
            13 -> serenityNow           // Loja: faixa própria.
            14 -> coolBreeze            // Conquistas.
            15 -> coolBreeze            // Tutorial de roupas.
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
            next.setVolume(0.22f, 0.22f)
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
