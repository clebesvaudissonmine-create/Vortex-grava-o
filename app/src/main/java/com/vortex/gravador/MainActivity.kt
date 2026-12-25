package com.vortex.gravador

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.*
import android.provider.MediaStore
import android.provider.Settings
import android.util.Size
import android.view.Gravity
import android.view.View
import android.widget.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : Activity() {
    private val prefs by lazy { getSharedPreferences("vortex", MODE_PRIVATE) }
    private val handler = Handler(Looper.getMainLooper())
    private var screen = "home"
    private var wantClips = false
    private var live: (() -> Unit)? = null
    private var wasRunning = false
    private val tick = object : Runnable {
        override fun run() {
            val running = RecorderService.current != null
            if (running != wasRunning && screen == "home") render() else live?.invoke()
            handler.postDelayed(this, 250)
        }
    }

    override fun onResume() {
        super.onResume()
        render()
        handler.post(tick)
    }

    override fun onPause() {
        handler.removeCallbacks(tick)
        super.onPause()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (screen != "home") go("home") else {
            @Suppress("DEPRECATION")
            super.onBackPressed()
        }
    }

    private fun go(to: String) {
        screen = to
        render()
    }

    private fun d(v: Int) = Ui.dp(this, v)
    private fun LinearLayout.gap(view: View, top: Int = 16, height: Int = -2) =
        addView(view, LinearLayout.LayoutParams(-1, height).apply { topMargin = d(top) })
    private fun LinearLayout.cell(view: View, first: Boolean) =
        addView(view, LinearLayout.LayoutParams(0, -2, 1f).apply { if (!first) marginStart = d(8) })

    private fun render() {
        live = null
        wasRunning = RecorderService.current != null
        val box = Ui.column(this).apply { setPadding(d(20), d(20), d(20), d(20)) }
        when {
            screen == "settings" -> settings(box)
            screen == "history" -> history(box)
            wasRunning -> recording(box)
            else -> home(box)
        }
        setContentView(ScrollView(this).apply {
            setBackgroundColor(Ui.bg)
            fitsSystemWindows = true
            isFillViewport = true
            addView(box)
        })
    }

    private fun header(box: LinearLayout, title: String) {
        val row = Ui.row(this)
        row.addView(Ui.button(this, "‹") { go("home") }, LinearLayout.LayoutParams(d(52), -2))
        row.addView(Ui.label(this, title, 22f).apply { setPadding(d(14), 0, 0, 0) })
        box.addView(row)
    }

    private fun home(box: LinearLayout) {
        box.addView(Ui.label(this, "V O R T E X", 12f, Ui.soft))
        box.addView(Ui.label(this, "Gravador", 26f))

        val stat = StatFs(Environment.getExternalStorageDirectory().path)
        val space = Ui.column(this, Ui.card)
        space.addView(Ui.label(this, "Espaço disponível: %.1f GB".format(stat.availableBytes / 1e9)))
        space.gap(ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = (stat.availableBytes * 100 / stat.totalBytes).toInt()
        }, 6)
        box.gap(space)

        val record = Ui.label(this, "●", 72f, Ui.red).apply {
            gravity = Gravity.CENTER
            background = Ui.round(context, Ui.card, 80)
            contentDescription = "Iniciar gravação"
            setOnClickListener { begin(false) }
        }
        box.addView(record, LinearLayout.LayoutParams(d(150), d(150)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            topMargin = d(28)
        })
        box.gap(Ui.label(this, "Toque para gravar", 15f, Ui.soft).apply { gravity = Gravity.CENTER }, 10)

        val clip = listOf(30, 60, 90, 120)[prefs.getInt("clip", 1)]
        box.gap(Ui.button(this, "✂  Ativar clipes (últimos ${clip}s)") { begin(true) }, 24)
        box.gap(Ui.label(this, "Toque na bolinha para salvar. Segure para encerrar.", 12f, Ui.soft), 6)

        val on = prefs.getBoolean("xcloud", true)
        val cloud = Ui.column(this, Ui.card)
        cloud.addView(Switch(this).apply {
            text = "Modo xCloud\n720p · 30 FPS · prioriza estabilidade"
            setTextColor(Ui.text)
            isChecked = on
            setOnCheckedChangeListener { _, v -> prefs.edit().putBoolean("xcloud", v).apply() }
        })
        box.gap(cloud)

        val row = Ui.row(this)
        row.cell(Ui.button(this, "Configurações") { go("settings") }, true)
        row.cell(Ui.button(this, "Histórico") { go("history") }, false)
        box.gap(row)
    }

    private fun recording(box: LinearLayout) {
        val service = RecorderService.current ?: return
        val status = Ui.label(this, "", 16f)
        val time = Ui.label(this, "", 56f).apply { gravity = Gravity.CENTER }
        val audio = Ui.label(this, "", 14f, Ui.soft)
        val meter = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100 }
        box.addView(status)
        box.gap(time, 80)
        val card = Ui.column(this, Ui.card)
        card.addView(audio)
        card.gap(meter, 8)
        box.gap(card, 80)
        val row = Ui.row(this)
        val pause = Ui.button(this, "Pausar") {
            if (service.clips) service.saveClip() else service.togglePause()
        }
        row.cell(pause, true)
        row.cell(Ui.button(this, "Finalizar", Ui.red) { service.finish(); render() }, false)
        box.gap(row)
        box.gap(Ui.button(this, "Histórico") { go("history") }, 12)
        live = {
            status.text = if (service.clips) "● Clipes ativos (${service.clipSeconds}s)" else if (service.paused) "Pausado" else "● Gravando"
            time.text = Ui.time(service.elapsed())
            pause.text = if (service.clips) "Salvar clipe" else if (service.paused) "Continuar" else "Pausar"
            audio.text = if (!service.capturesGame) "Áudio do jogo: desligado"
                else if (service.heardGame) "Áudio do jogo: captando" else "Áudio do jogo: nenhum som ainda"
            meter.progress = (service.level * 100).toInt()
        }
        live?.invoke()
    }

    private fun options(box: LinearLayout, title: String, key: String, labels: List<String>, def: Int) {
        box.gap(Ui.label(this, title, 13f, Ui.soft), 18)
        val row = Ui.row(this).apply {
            background = Ui.round(context, Ui.card, 14)
            setPadding(d(4), d(4), d(4), d(4))
        }
        val selected = prefs.getInt(key, def)
        labels.forEachIndexed { i, name ->
            val on = i == selected
            row.addView(Ui.button(this, name, if (on) Ui.text else Color.TRANSPARENT, if (on) Ui.bg else Ui.text) {
                prefs.edit().putInt(key, i).apply()
                render()
            }.apply { textSize = 13f }, LinearLayout.LayoutParams(0, -1, 1f))
        }
        box.gap(row, 6)
    }

    private fun settings(box: LinearLayout) {
        header(box, "Configurações")
        options(box, "Áudio", "audiomode", listOf("Mudo", "Jogo", "Mic", "Os dois"), 1)
        options(box, "Duração do clipe", "clip", listOf("30s", "60s", "90s", "120s"), 1)
        options(box, "Botão flutuante", "style", listOf("Ilha", "Bolinha"), 0)
        box.gap(Ui.label(this, "Tamanho do botão", 13f, Ui.soft), 18)
        box.gap(SeekBar(this).apply {
            max = 100
            progress = prefs.getInt("size", 100) - 80
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, user: Boolean) {
                    prefs.edit().putInt("size", p + 80).apply()
                }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        }, 6, d(48))
        options(box, "Resolução (com Modo xCloud desligado)", "res", listOf("480p", "720p", "1080p"), 1)
        options(box, "Quadros por segundo", "fps", listOf("24", "30", "60"), 1)
        options(box, "Qualidade", "quality", listOf("Econômica", "Equilibrada", "Alta"), 1)
        options(box, "Orientação do vídeo", "orient", listOf("Paisagem", "Retrato"), 0)
        box.gap(Ui.label(this, "1080p e 60 FPS ainda precisam ser testados no seu aparelho. As mudanças valem na próxima gravação.", 12f, Ui.soft))
    }

    private fun history(box: LinearLayout) {
        header(box, "Histórico")
        val videos = Videos.list(this)
        if (videos.isEmpty()) box.gap(Ui.label(this, "Nenhum vídeo ainda.", 14f, Ui.soft))
        val date = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale("pt", "BR"))
        for (v in videos) {
            val card = Ui.column(this, Ui.card)
            val row = Ui.row(this)
            val thumb = ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                setBackgroundColor(Ui.button)
                contentDescription = "Reproduzir"
                runCatching { setImageBitmap(contentResolver.loadThumbnail(v.uri, Size(320, 180), null)) }
                setOnClickListener { open(v.uri) }
            }
            row.addView(thumb, LinearLayout.LayoutParams(d(112), d(64)))
            val fps = Regex("_(\\d+)fps").find(v.name)?.groupValues?.get(1)?.let { " · $it FPS" } ?: ""
            row.addView(Ui.label(this, "${v.name}\n${Ui.time(v.ms)} · ${v.width}x${v.height}$fps\n" +
                "%.1f MB · %s".format(v.bytes / 1e6, date.format(Date(v.date))), 12f).apply { setPadding(d(10), 0, 0, 0) },
                LinearLayout.LayoutParams(0, -2, 1f))
            card.addView(row)
            val actions = Ui.row(this)
            actions.cell(Ui.button(this, "Renomear") { rename(v) }.apply { textSize = 12f }, true)
            actions.cell(Ui.button(this, "Enviar") { share(v.uri) }.apply { textSize = 12f }, false)
            actions.cell(Ui.button(this, "Galeria") { gallery() }.apply { textSize = 12f }, false)
            actions.cell(Ui.button(this, "Excluir") { delete(v) }.apply { textSize = 12f }, false)
            card.gap(actions, 10)
            box.gap(card, 12)
        }
    }

    private fun open(uri: Uri) = launch(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "video/mp4")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))

    private fun share(uri: Uri) = launch(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("video/mp4")
        .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Enviar vídeo"))

    private fun gallery() = launch(Intent(Intent.ACTION_VIEW, MediaStore.Video.Media.EXTERNAL_CONTENT_URI))

    private fun launch(intent: Intent) {
        runCatching { startActivity(intent) }.onFailure { toast("Nenhum app para abrir") }
    }

    private fun rename(v: Video) {
        val input = EditText(this).apply { setText(v.name.removeSuffix(".mp4")) }
        AlertDialog.Builder(this).setTitle("Renomear").setView(input)
            .setPositiveButton("Salvar") { _, _ ->
                val name = input.text.toString().trim()
                if (name.isNotEmpty()) runCatching { Videos.rename(this, v.uri, name) }.onFailure { toast("Não foi possível renomear") }
                render()
            }
            .setNegativeButton("Cancelar", null).show()
    }

    private fun delete(v: Video) {
        AlertDialog.Builder(this).setTitle("Excluir ${v.name}?")
            .setPositiveButton("Excluir") { _, _ ->
                runCatching { Videos.delete(this, v.uri) }.onFailure { toast("Não foi possível excluir") }
                render()
            }
            .setNegativeButton("Cancelar", null).show()
    }

    private fun begin(clips: Boolean) {
        wantClips = clips
        if (RecorderService.current != null) return toast("Já está gravando")
        if (!Settings.canDrawOverlays(this)) {
            toast("Ative 'Sobrepor a outros apps' para o VORTEX e volte")
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            return
        }
        val need = mutableListOf<String>()
        if (prefs.getInt("audiomode", 1) > 0) need.add(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33) need.add(Manifest.permission.POST_NOTIFICATIONS)
        val missing = need.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) requestPermissions(missing.toTypedArray(), 1) else askCapture()
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        if (prefs.getInt("audiomode", 1) > 0 &&
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED
        ) return toast("Autorize o áudio ou escolha 'Mudo' nas configurações.")
        askCapture()
    }

    private fun askCapture() {
        val manager = getSystemService(MediaProjectionManager::class.java)
        startActivityForResult(manager.createScreenCaptureIntent(), 2)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode != 2) return
        if (resultCode != RESULT_OK || data == null) return toast("Captura não autorizada")
        startForegroundService(Intent(this, RecorderService::class.java)
            .putExtra("code", resultCode).putExtra("data", data).putExtra("clips", wantClips))
        moveTaskToBack(true)
    }

    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_LONG).show()
}
