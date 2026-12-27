package com.vortex.gravador

import android.annotation.SuppressLint
import android.media.*
import android.media.projection.MediaProjection
import android.os.Bundle
import android.view.Surface
import java.io.FileDescriptor
import java.nio.ByteBuffer
import kotlin.concurrent.thread
import kotlin.math.abs

class Sample(val video: Boolean, val data: ByteArray, val pts: Long, val flags: Int) {
    val key get() = video && flags and MediaCodec.BUFFER_FLAG_KEY_FRAME != 0
}

private fun nowUs() = System.nanoTime() / 1000

private fun MediaMuxer.put(track: Int, s: Sample, base: Long) {
    val info = MediaCodec.BufferInfo()
    info.set(0, s.data.size, s.pts - base, s.flags)
    writeSampleData(track, ByteBuffer.wrap(s.data), info)
}

/**
 * Codifica tela (H.264) e áudio (AAC).
 * Com `output` grava direto no arquivo. Sem `output` guarda na memória só os últimos `clipSeconds`.
 */
class Engine(
    width: Int,
    height: Int,
    fps: Int,
    bitrate: Int,
    projection: MediaProjection,
    private val gameAudio: Boolean,
    private val mic: Boolean,
    /** Só usa o microfone enquanto o jogo não entrega som. */
    private val micFallback: Boolean,
    private val output: FileDescriptor?,
    private val clipSeconds: Int
) {
    private val rate = 44100
    private val video = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
    private var audio: MediaCodec? = null
    private var game: AudioRecord? = null
    private var voice: AudioRecord? = null
    val surface: Surface

    private val lock = Any()
    private var videoFormat: MediaFormat? = null
    private var audioFormat: MediaFormat? = null
    private var muxer: MediaMuxer? = null
    private var videoTrack = 0
    private var audioTrack = 0
    private val buffer = ArrayDeque<Sample>()
    private var bytes = 0L
    private val maxBytes = 100L * 1024 * 1024
    private var firstPts = -1L
    private var wrote = false

    @Volatile private var alive = true
    @Volatile var paused = false
        private set
    @Volatile private var offset = 0L
    @Volatile private var needKey = false
    private var pausedAt = 0L
    @Volatile private var muteMicUntil = 0L

    // Medidas para o diagnóstico: o maior volume que cada fonte entregou e o que o Android disse do microfone.
    @Volatile private var gameMax = 0
    @Volatile private var micMax = 0
    @Volatile private var micStarted = false
    @Volatile private var micBlocked = false

    private fun percent(peak: Int) = if (peak == 0) "só silêncio" else "chegou (pico ${maxOf(1, peak * 100 / 32768)}%)"

    fun soundReport(): List<String> = listOf(
        "Som interno: " + when {
            !gameAudio -> "desligado"
            game == null -> "o Android recusou a captura"
            else -> percent(gameMax)
        },
        "Microfone: " + when {
            !mic -> "desligado"
            voice == null -> "o Android recusou"
            !micStarted -> "não iniciou"
            else -> percent(micMax) + if (micBlocked) ", BLOQUEADO pelo Android (outro app usando ou permissão)" else ""
        }
    )

    /** Deixa o microfone de fora por um instante, para o aviso sonoro não entrar no próximo clipe. */
    fun muteMic(ms: Long) {
        muteMicUntil = nowUs() + ms * 1000
    }

    /** Nível atual do áudio (0 a 1) e se algum som já chegou. */
    @Volatile var level = 0f
        private set
    @Volatile var heardSound = false
        private set
    @Volatile var heardGame = false
        private set
    /** true quando o microfone está entrando no vídeo neste momento. */
    @Volatile var usingMic = false
        private set

    private val threads = mutableListOf<Thread>()

    init {
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            setLong(MediaFormat.KEY_REPEAT_PREVIOUS_FRAME_AFTER, 1_000_000L / fps)
        }
        video.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        surface = video.createInputSurface()
        if (gameAudio || mic) setupAudio(projection)
    }

    @SuppressLint("MissingPermission")
    private fun setupAudio(projection: MediaProjection) {
        val pcm = AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_IN_MONO).build()
        val size = maxOf(AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT), 8192) * 2
        if (gameAudio) {
            val config = AudioPlaybackCaptureConfiguration.Builder(projection)
                .addMatchingUsage(AudioAttributes.USAGE_GAME)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                .build()
            // Se o aparelho recusar a captura interna, a gravação continua com o que sobrar.
            game = runCatching {
                AudioRecord.Builder().setAudioFormat(pcm).setBufferSizeInBytes(size)
                    .setAudioPlaybackCaptureConfig(config).build()
            }.getOrNull()?.takeIf { ready(it) }
        }
        if (mic) {
            voice = runCatching {
                AudioRecord.Builder().setAudioSource(MediaRecorder.AudioSource.MIC)
                    .setAudioFormat(pcm).setBufferSizeInBytes(size).build()
            }.getOrNull()?.takeIf { ready(it) }
        }
        if (game == null && voice == null) error("o Android não liberou nenhuma fonte de áudio")
        audio = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).apply {
            configure(MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, rate, 1).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, 128_000)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 8192)
            }, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        }
    }

    private fun ready(record: AudioRecord): Boolean {
        if (record.state == AudioRecord.STATE_INITIALIZED) return true
        record.release()
        return false
    }

    fun start() {
        video.start()
        threads += thread { while (alive) drain(video, true, 10_000) }
        val encoder = audio ?: return
        encoder.start()
        game?.startRecording()
        voice?.startRecording()
        micStarted = voice?.recordingState == AudioRecord.RECORDSTATE_RECORDING
        threads += thread { audioLoop(encoder) }
    }

    private fun audioLoop(encoder: MediaCodec) {
        val main = game ?: voice ?: return
        val second = if (game != null) voice else null
        val a = ShortArray(1024)
        val b = ShortArray(1024)
        var base = -1L
        var samples = 0L
        // Começa como "jogo mudo" para o automático já gravar o microfone desde o primeiro instante.
        var silentGame = 3L * rate
        var rounds = 0
        while (alive) {
            var n = main.read(a, 0, a.size)
            if (n <= 0) {
                // Falha de leitura: segue com silêncio para o vídeo não se perder.
                runCatching { Thread.sleep(20) }
                a.fill(0)
                n = a.size
            }
            var gamePeak = 0
            if (main === game) for (i in 0 until n) gamePeak = maxOf(gamePeak, abs(a[i].toInt()))
            gameMax = maxOf(gameMax, gamePeak)
            if (main === voice) for (i in 0 until n) micMax = maxOf(micMax, abs(a[i].toInt()))
            if (rounds++ % 40 == 0 && voice?.activeRecordingConfiguration?.isClientSilenced == true) micBlocked = true
            if (gamePeak > 40) {
                heardGame = true
                silentGame = 0
            } else {
                silentGame += n
            }
            // No automático o microfone só entra depois de 3 s sem som do jogo, e sai assim que o som volta.
            val addMic = !micFallback || game == null || silentGame >= 3L * rate
            usingMic = voice != null && addMic
            val muted = nowUs() < muteMicUntil
            if (muted && main === voice) a.fill(0)
            if (second != null) {
                // Lê sempre, mesmo sem misturar, para não sobrar som atrasado na fila.
                val m = second.read(b, 0, n, AudioRecord.READ_NON_BLOCKING)
                for (i in 0 until maxOf(m, 0)) micMax = maxOf(micMax, abs(b[i].toInt()))
                if (addMic && !muted) for (i in 0 until maxOf(m, 0)) a[i] = (a[i] + b[i]).coerceIn(-32768, 32767).toShort()
            }
            var peak = 0
            for (i in 0 until n) peak = maxOf(peak, abs(a[i].toInt()))
            level = peak / 32768f
            if (peak > 40) heardSound = true

            val duration = n * 1_000_000L / rate
            if (base < 0) base = nowUs() - duration
            var pts = base + samples * 1_000_000L / rate
            val expected = nowUs() - duration
            if (expected - pts > 200_000) {
                base += expected - pts
                pts = expected
            }
            samples += n

            val index = encoder.dequeueInputBuffer(10_000)
            if (index >= 0) {
                val input = encoder.getInputBuffer(index)!!
                input.clear()
                input.asShortBuffer().put(a, 0, n)
                encoder.queueInputBuffer(index, 0, n * 2, pts, 0)
            }
            drain(encoder, false, 0)
        }
    }

    private fun drain(codec: MediaCodec, isVideo: Boolean, timeout: Long) {
        val info = MediaCodec.BufferInfo()
        var wait = timeout
        while (true) {
            val index = codec.dequeueOutputBuffer(info, wait)
            wait = 0
            if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                synchronized(lock) {
                    if (isVideo) videoFormat = codec.outputFormat else audioFormat = codec.outputFormat
                }
                continue
            }
            if (index < 0) return
            val config = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
            if (!config && info.size > 0 && !paused) {
                val data = ByteArray(info.size)
                val out = codec.getOutputBuffer(index)!!
                out.position(info.offset)
                out.get(data)
                add(Sample(isVideo, data, info.presentationTimeUs - offset, info.flags))
            }
            codec.releaseOutputBuffer(index, false)
        }
    }

    private fun add(s: Sample) = synchronized(lock) {
        if (needKey && s.video) {
            if (!s.key) return@synchronized
            needKey = false
        }
        if (output == null) {
            buffer.addLast(s)
            bytes += s.data.size
            trim(s.pts)
            return@synchronized
        }
        buffer.addLast(s)
        if (muxer == null) {
            val vf = videoFormat ?: return@synchronized
            if (audio != null && audioFormat == null) return@synchronized
            val m = MediaMuxer(output, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            videoTrack = m.addTrack(vf)
            audioFormat?.let { audioTrack = m.addTrack(it) }
            m.start()
            muxer = m
        }
        while (buffer.isNotEmpty()) {
            val next = buffer.removeFirst()
            if (firstPts < 0) {
                if (!next.key) continue
                firstPts = next.pts
            }
            if (next.pts < firstPts) continue
            muxer!!.put(if (next.video) videoTrack else audioTrack, next, firstPts)
            wrote = true
        }
    }

    /** Mantém na memória pouco mais que a duração do clipe, sempre começando num quadro-chave. */
    private fun trim(latest: Long) {
        val cutoff = latest - clipSeconds * 1_000_000L
        while (true) {
            var next = -1
            for (i in 1 until buffer.size) if (buffer[i].key) { next = i; break }
            if (next < 0) return
            if (buffer[next].pts > cutoff && bytes <= maxBytes) return
            repeat(next) { bytes -= buffer.removeFirst().data.size }
        }
    }

    /** Grava num arquivo o que está na memória. Não interrompe a captura. */
    fun saveClip(file: FileDescriptor): Boolean {
        val list: List<Sample>
        val vf: MediaFormat
        val af: MediaFormat?
        synchronized(lock) {
            vf = videoFormat ?: return false
            af = audioFormat
            list = buffer.toList()
        }
        val start = list.indexOfFirst { it.key }
        if (start < 0) return false
        val base = list[start].pts
        val m = MediaMuxer(file, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        return try {
            val v = m.addTrack(vf)
            val a = af?.let { m.addTrack(it) }
            m.start()
            for (s in list) {
                if (s.pts < base) continue
                if (s.video) m.put(v, s, base) else if (a != null) m.put(a, s, base)
            }
            m.stop()
            true
        } finally {
            m.release()
        }
    }

    fun togglePause() {
        if (paused) {
            offset += nowUs() - pausedAt
            needKey = true
            paused = false
            video.setParameters(Bundle().apply { putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0) })
        } else {
            pausedAt = nowUs()
            paused = true
        }
    }

    /** Retorna true se o arquivo da gravação ficou válido. */
    fun stop(): Boolean {
        alive = false
        threads.forEach { it.join(2000) }
        var ok = false
        synchronized(lock) {
            muxer?.let {
                ok = runCatching { it.stop() }.isSuccess && wrote
                runCatching { it.release() }
            }
            muxer = null
            buffer.clear()
        }
        listOfNotNull(game, voice).forEach { runCatching { it.stop() }; it.release() }
        listOfNotNull(video, audio).forEach { runCatching { it.stop() }; it.release() }
        surface.release()
        return ok
    }
}
