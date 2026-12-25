package com.vortex.gravador

import android.app.*
import android.content.ContentValues
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.MediaCodecList
import android.media.MediaFormat
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.*
import android.provider.MediaStore
import android.view.WindowManager
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class RecorderService : Service() {
    companion object {
        var running = false
            private set
        private const val STOP = "stop"
        private const val CHANNEL = "rec"
    }

    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var recorder: MediaRecorder? = null
    private var file: ParcelFileDescriptor? = null
    private var uri: Uri? = null
    private var overlay: Overlay? = null
    private var started = false
    private var paused = false
    private var since = 0L
    private var total = 0L
    private val handler = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            overlay?.update(elapsed(), paused)
            handler.postDelayed(this, 500)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) {
            finish()
            return START_NOT_STICKY
        }
        if (running) return START_NOT_STICKY
        @Suppress("DEPRECATION")
        val data = intent?.getParcelableExtra<Intent>("data")
        if (data == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        running = true
        try {
            val mic = getSharedPreferences("vortex", MODE_PRIVATE).getInt("audio", 0) == 1
            foreground(mic)
            start(intent.getIntExtra("code", 0), data, mic)
        } catch (e: Exception) {
            toast("Não foi possível gravar: ${e.message}. Tente 720p 30 FPS.")
            finish()
        }
        return START_NOT_STICKY
    }

    private fun foreground(mic: Boolean) {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Gravação", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(this, 0,
            Intent(this, RecorderService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE)
        val note = Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.presence_video_online)
            .setContentTitle("VORTEX está gravando a tela")
            .addAction(Notification.Action.Builder(null, "Finalizar", stop).build())
            .setOngoing(true)
            .build()
        var type = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
        if (mic && Build.VERSION.SDK_INT >= 30) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        startForeground(1, note, type)
    }

    private fun supported(w: Int, h: Int, fps: Int): Boolean =
        MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any { info ->
            info.isEncoder && info.supportedTypes.any { it.equals(MediaFormat.MIMETYPE_VIDEO_AVC, true) } &&
                info.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC).videoCapabilities
                    .areSizeAndRateSupported(w, h, fps.toDouble())
        }

    private fun start(code: Int, data: Intent, mic: Boolean) {
        val prefs = getSharedPreferences("vortex", MODE_PRIVATE)
        val metrics = android.util.DisplayMetrics()
        @Suppress("DEPRECATION")
        getSystemService(WindowManager::class.java).defaultDisplay.getRealMetrics(metrics)
        val ratio = maxOf(metrics.widthPixels, metrics.heightPixels).toFloat() /
            minOf(metrics.widthPixels, metrics.heightPixels)
        var short = listOf(480, 720, 1080)[prefs.getInt("res", 1)]
        var fps = listOf(24, 30, 60)[prefs.getInt("fps", 1)]
        fun long(s: Int) = (s * ratio).toInt() / 16 * 16
        val landscape = prefs.getInt("orient", 0) == 0
        fun width() = if (landscape) long(short) else short
        fun height() = if (landscape) short else long(short)
        if (!supported(width(), height(), fps)) {
            short = 720
            fps = 30
            toast("Configuração não suportada. Gravando em 720p 30 FPS.")
        }
        val bitrate = (mapOf(480 to 2.5, 720 to 5.0, 1080 to 8.0)[short]!! *
            (if (fps == 60) 1.5 else 1.0) * 1_000_000).toInt()

        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME,
                "VORTEX_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".mp4")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/VORTEX")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        uri = contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            ?: error("sem acesso ao armazenamento")
        file = contentResolver.openFileDescriptor(uri!!, "rw") ?: error("arquivo indisponível")

        @Suppress("DEPRECATION")
        val rec = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(this) else MediaRecorder()
        recorder = rec
        if (mic) rec.setAudioSource(MediaRecorder.AudioSource.MIC)
        rec.setVideoSource(MediaRecorder.VideoSource.SURFACE)
        rec.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
        rec.setVideoEncoder(MediaRecorder.VideoEncoder.H264)
        rec.setVideoSize(width(), height())
        rec.setVideoFrameRate(fps)
        rec.setVideoEncodingBitRate(bitrate)
        if (mic) {
            rec.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            rec.setAudioSamplingRate(44100)
            rec.setAudioEncodingBitRate(128_000)
        }
        rec.setOutputFile(file!!.fileDescriptor)
        rec.setOnErrorListener { _, _, _ -> finish() }
        rec.prepare()

        val p = getSystemService(MediaProjectionManager::class.java).getMediaProjection(code, data)
            ?: error("captura indisponível")
        projection = p
        p.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() = finish()
        }, handler)
        display = p.createVirtualDisplay("vortex", width(), height(), metrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, rec.surface, null, null)
        rec.start()
        started = true
        since = SystemClock.elapsedRealtime()
        overlay = Overlay(this, prefs.getInt("size", 100) / 100f, ::togglePause, ::finish).also { it.show() }
        handler.post(tick)
    }

    private fun elapsed() = total + if (paused) 0 else SystemClock.elapsedRealtime() - since

    private fun togglePause() {
        val rec = recorder ?: return
        if (paused) {
            rec.resume()
            since = SystemClock.elapsedRealtime()
        } else {
            rec.pause()
            total = elapsed()
        }
        paused = !paused
        overlay?.update(elapsed(), paused)
    }

    /** Encerra tudo. Pode ser chamado mais de uma vez. */
    private fun finish() {
        if (!running) {
            stopSelf()
            return
        }
        running = false
        handler.removeCallbacks(tick)
        overlay?.hide()
        overlay = null
        var saved = false
        if (started) saved = runCatching { recorder?.stop() }.isSuccess
        runCatching { recorder?.release() }
        runCatching { display?.release() }
        runCatching { projection?.stop() }
        runCatching { file?.close() }
        uri?.let {
            if (saved) {
                contentResolver.update(it, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
                toast("Vídeo salvo em Movies/VORTEX")
            } else {
                contentResolver.delete(it, null, null)
            }
        }
        recorder = null; display = null; projection = null; file = null; uri = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        finish()
        super.onDestroy()
    }

    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_LONG).show()
}
