package com.vortex.gravador

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.os.Build
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Anota, durante a gravação, o que o Android informa sobre os sons tocando no aparelho, para explicar um vídeo mudo.
 * O relatório fica só no aparelho; nada é enviado.
 */
class Diagnosis(private val context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val players = linkedSetOf<String>()
    private var call = false
    private var muted = false

    fun sample() {
        runCatching {
            if (audio.mode == AudioManager.MODE_IN_COMMUNICATION) call = true
            if (audio.isMicrophoneMute) muted = true
            for (player in audio.activePlaybackConfigurations) {
                val attributes = player.audioAttributes
                val use = when (attributes.usage) {
                    // Sons do sistema, inclusive o aviso deste app.
                    AudioAttributes.USAGE_ASSISTANCE_SONIFICATION -> continue
                    AudioAttributes.USAGE_MEDIA -> "mídia"
                    AudioAttributes.USAGE_GAME -> "jogo"
                    AudioAttributes.USAGE_UNKNOWN -> "sem tipo"
                    AudioAttributes.USAGE_VOICE_COMMUNICATION -> "chamada de voz"
                    else -> "outro (${attributes.usage})"
                }
                val allowed = when {
                    attributes.usage == AudioAttributes.USAGE_VOICE_COMMUNICATION -> "o Android não deixa gravar"
                    attributes.allowedCapturePolicy == AudioAttributes.ALLOW_CAPTURE_BY_ALL -> "pode gravar"
                    else -> "o app bloqueia a gravação"
                }
                players.add("$use: $allowed")
            }
        }
    }

    fun save(engine: Engine, mode: Int) {
        sample()
        val time = SimpleDateFormat("HH:mm", Locale.US).format(Date())
        val lines = mutableListOf("$time · versão ${BuildConfig.VERSION_NAME} · ${Sound.labels[mode]} · Android ${Build.VERSION.RELEASE}")
        lines += engine.soundReport()
        lines += "Tocando: " + if (players.isEmpty()) "nenhum som visto" else players.joinToString("; ")
        if (call) lines += "Celular em modo de chamada"
        if (muted) lines += "Microfone silenciado no aparelho"
        context.getSharedPreferences("vortex", Context.MODE_PRIVATE).edit()
            .putString("report", lines.joinToString("\n")).apply()
    }
}
