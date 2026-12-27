package com.vortex.gravador

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * Aviso sonoro do clipe: "plim" quando salva, um toque grave quando falha.
 * Toca como som de sistema, que fica fora da captura do áudio do jogo.
 */
object Chime {
    private const val RATE = 44100

    fun play(ok: Boolean) {
        runCatching {
            val data = if (ok) plim() else tone(220.0, 0.25)
            val track = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build())
                .setAudioFormat(AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build())
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(data.size * 2)
                .build()
            track.write(data, 0, data.size)
            track.play()
            Handler(Looper.getMainLooper()).postDelayed({ runCatching { track.release() } }, 900)
        }
    }

    /** Duas notas curtas e agudas, a segunda entrando logo depois da primeira. */
    private fun plim(): ShortArray {
        val first = tone(1318.5, 0.45)
        val second = tone(1975.5, 0.36)
        val start = (RATE * 0.09).toInt()
        for (i in second.indices) {
            val at = start + i
            if (at < first.size) first[at] = (first[at] + second[i]).coerceIn(-32768, 32767).toShort()
        }
        return first
    }

    private fun tone(hz: Double, seconds: Double) = ShortArray((RATE * seconds).toInt()) { i ->
        val t = i.toDouble() / RATE
        val attack = minOf(1.0, t / 0.005)
        (sin(2 * PI * hz * t) * exp(-t * 9) * attack * 11000).toInt().toShort()
    }
}
