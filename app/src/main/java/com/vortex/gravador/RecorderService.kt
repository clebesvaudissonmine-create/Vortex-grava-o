package com.vortex.gravador

import android.Manifest
import android.app.*
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.MediaCodecList
import android.media.MediaFormat
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.*
import android.view.WindowManager
import android.widget.Toast
import kotlin.concurrent.thread

class Config(val width: Int, val height: Int, val fps: Int, val bitrate: Int)

class RecorderService : Service() {
    companion object {
        var current: RecorderService? = null
            private set
        private const val STOP = "stop"
        private const val CHANNEL = "rec"
    }

    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var engine: Engine? = null
    private var file: ParcelFileDescriptor? = null
    private var uri: Uri? = null
    private var overlay: Overlay? = null
    var clips = false
        private set
    var clipSeconds = 60
        private set
    private var fps = 30
    private var sound = Sound.AUTO
    private val diagnosis by lazy { Diagnosis(applicationContext) }
    private var ticks = 0
    private var saving = false
    private var since = 0L
    private var total = 0L
    private val handler = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            if (ticks++ % 4 == 0) diagnosis.sample()
            val silent = elapsed() > 8000 && missingSound(engine) != null
            overlay?.update(elapsed(), paused, silent, clipSeconds)
            handler.postDelayed(this, 500)
        }
    }

    val paused get() = engine?.paused ?: false
    val level get() = engine?.level ?: 0f
    /** Texto curto sobre o que está entrando no áudio agora. */
    fun soundStatus(): String {
        val e = engine
        return when {
            sound == Sound.MUTE -> "Áudio desligado"
            e == null || !e.heardSound -> "Nenhum som ainda"
            sound == Sound.MIC -> "Som: microfone"
            sound == Sound.GAME -> if (e.heardGame) "Som: jogo" else "Nenhum som do jogo"
            sound == Sound.BOTH -> if (e.heardGame) "Som: jogo e microfone" else "Som: só o microfone"
            e.usingMic -> "Som: microfone (o jogo está sem som)"
            else -> "Som: jogo"
        }
    }

    /** O que ficou faltando no áudio, ou null se está tudo certo. */
    private fun missingSound(e: Engine?): String? = when {
        sound == Sound.MUTE || e == null -> null
        !e.heardSound -> "SEM som: nada foi capturado."
        sound == Sound.GAME && !e.heardGame -> "SEM o som do jogo: o app não liberou. Tente outro navegador."
        sound == Sound.BOTH && !e.heardGame -> "só com o microfone: o app não liberou o som do jogo."
        sound == Sound.AUTO && !e.heardGame -> "com o som do microfone: o app não liberou o som do jogo."
        else -> null
    }
    fun elapsed() = total + if (paused) 0 else SystemClock.elapsedRealtime() - since

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) {
            finish()
            return START_NOT_STICKY
        }
        if (current != null) return START_NOT_STICKY
        @Suppress("DEPRECATION")
        val data = intent?.getParcelableExtra<Intent>("data")
        if (data == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        current = this
        try {
            val prefs = getSharedPreferences("vortex", MODE_PRIVATE)
            sound = Sound.mode(prefs)
            clips = intent.getBooleanExtra("clips", false)
            clipSeconds = listOf(30, 60, 90, 120)[prefs.getInt("clip", 1)]
            foreground(sound != Sound.MUTE)
            start(intent.getIntExtra("code", 0), data)
        } catch (e: Exception) {
            toast("Não foi possível gravar: ${e.message}")
            finish()
        }
        return START_NOT_STICKY
    }

    private fun foreground(audio: Boolean) {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Gravação", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(this, 0,
            Intent(this, RecorderService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE)
        val note = Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.presence_video_online)
            .setContentTitle(if (clips) "VORTEX capturando a tela para clipes" else "VORTEX está gravando a tela")
            .addAction(Notification.Action.Builder(null, "Finalizar", stop).build())
            .setOngoing(true)
            .build()
        var type = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
        // Também vale para o som do jogo: alguns aparelhos silenciam o áudio de um serviço sem este tipo.
        if (audio && Build.VERSION.SDK_INT >= 30 &&
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        ) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        startForeground(1, note, type)
    }

    private fun supported(c: Config): Boolean =
        MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any { info ->
            info.isEncoder && info.supportedTypes.any { it.equals(MediaFormat.MIMETYPE_VIDEO_AVC, true) } &&
                info.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC).videoCapabilities
                    .areSizeAndRateSupported(c.width, c.height, c.fps.toDouble())
        }

    private fun config(metrics: android.util.DisplayMetrics): Config {
        val prefs = getSharedPreferences("vortex", MODE_PRIVATE)
        val ratio = maxOf(metrics.widthPixels, metrics.heightPixels).toFloat() /
            minOf(metrics.widthPixels, metrics.heightPixels)
        fun build(res: Int, fps: Int): Config {
            val short = listOf(480, 720, 1080)[res]
            val long = (short * ratio).toInt() / 16 * 16
            val rate = listOf(2.5, 5.0, 8.0)[res] * (if (fps == 60) 1.5 else 1.0) *
                listOf(0.65, 1.0, 1.4)[prefs.getInt("quality", 1)]
            val landscape = prefs.getInt("orient", 0) == 0
            return Config(if (landscape) long else short, if (landscape) short else long, fps, (rate * 1_000_000).toInt())
        }
        if (prefs.getBoolean("xcloud", true)) return build(1, 30)
        val chosen = build(prefs.getInt("res", 1), listOf(24, 30, 60)[prefs.getInt("fps", 1)])
        if (supported(chosen)) return chosen
        toast("Configuração não suportada. Usando 720p 30 FPS.")
        return build(1, 30)
    }

    private fun start(code: Int, data: Intent) {
        val prefs = getSharedPreferences("vortex", MODE_PRIVATE)
        val metrics = android.util.DisplayMetrics()
        @Suppress("DEPRECATION")
        getSystemService(WindowManager::class.java).defaultDisplay.getRealMetrics(metrics)
        val c = config(metrics)
        fps = c.fps

        val p = getSystemService(MediaProjectionManager::class.java).getMediaProjection(code, data)
            ?: error("captura indisponível")
        projection = p
        p.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() = finish()
        }, handler)

        if (!clips) {
            uri = Videos.create(this, "VORTEX", c.fps)
            file = contentResolver.openFileDescriptor(uri!!, "rw") ?: error("arquivo indisponível")
        }
        val e = Engine(c.width, c.height, c.fps, c.bitrate, p, Sound.usesGame(sound), Sound.usesMic(sound),
            sound == Sound.AUTO, file?.fileDescriptor, clipSeconds)
        engine = e
        display = p.createVirtualDisplay("vortex", c.width, c.height, metrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, e.surface, null, null)
        e.start()
        since = SystemClock.elapsedRealtime()
        overlay = Overlay(this, prefs.getInt("size", 100) / 100f, prefs.getInt("style", 0) == 1, clips,
            ::togglePause, ::saveClip, ::finish).also { it.show() }
        handler.post(tick)
    }

    fun togglePause() {
        val e = engine ?: return
        if (clips) return
        if (e.paused) {
            since = SystemClock.elapsedRealtime()
        } else {
            total = elapsed()
        }
        e.togglePause()
    }

    fun saveClip() {
        val e = engine ?: return
        if (saving) return
        saving = true
        overlay?.flash("...")
        val app = applicationContext
        val rate = fps
        val missing = missingSound(e)
        diagnosis.save(e, sound)
        thread {
            var target: Uri? = null
            val ok = runCatching {
                target = Videos.create(app, "CLIPE", rate)
                app.contentResolver.openFileDescriptor(target!!, "rw")!!.use { e.saveClip(it.fileDescriptor) }
            }.getOrDefault(false)
            target?.let { if (ok) Videos.publish(app, it) else Videos.delete(app, it) }
            handler.post {
                saving = false
                overlay?.flash(if (ok) "✓" else "!")
                overlay?.glow(ok)
                engine?.muteMic(900)
                Chime.play(ok)
                toast(when {
                    !ok -> "Não deu para salvar o clipe. Espere alguns segundos."
                    missing != null -> "Clipe salvo $missing"
                    else -> "Clipe salvo"
                })
            }
        }
    }

    /** Encerra tudo. Pode ser chamado mais de uma vez. */
    fun finish() {
        if (current !== this) {
            stopSelf()
            return
        }
        current = null
        handler.removeCallbacks(tick)
        overlay?.hide()
        overlay = null
        val missing = missingSound(engine)
        if (!clips) engine?.let { diagnosis.save(it, sound) }
        val saved = runCatching { engine?.stop() == true }.getOrDefault(false)
        runCatching { display?.release() }
        runCatching { projection?.stop() }
        runCatching { file?.close() }
        uri?.let {
            if (saved) {
                Videos.publish(this, it)
                toast(if (missing != null) "Vídeo salvo $missing" else "Vídeo salvo em Movies/VORTEX")
            } else {
                Videos.delete(this, it)
            }
        }
        engine = null; display = null; projection = null; file = null; uri = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        if (current === this) finish()
        super.onDestroy()
    }

    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_LONG).show()
}
