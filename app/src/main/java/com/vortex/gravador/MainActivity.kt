package com.vortex.gravador

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.content.pm.PackageManager
import android.graphics.Color
import android.media.projection.MediaProjectionConfig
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

    private var newVersion = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        checkUpdate(false)
    }

    private fun checkUpdate(asked: Boolean) {
        Updates.latest { number ->
            if (isDestroyed) return@latest
            if (number != null && number > BuildConfig.VERSION_CODE) {
                newVersion = number
                render()
            }
            if (asked) toast(when {
                number == null -> "Não deu para verificar. Confira a internet."
                number > BuildConfig.VERSION_CODE -> "Há uma versão nova"
                else -> "Você já está na versão mais recente"
            })
        }
    }

    private fun updateCard(box: LinearLayout) {
        val card = Ui.column(this, Ui.card)
        card.addView(feature(Icon.Kind.SHARE, "Atualização disponível", "Versão $newVersion", null))
        card.gap(Ui.button(this, "Baixar atualização", Ui.text, Ui.bg) { download() }, 10)
        box.gap(card, 16)
    }

    private fun download() = launch(Intent(Intent.ACTION_VIEW, Uri.parse(Updates.DOWNLOAD)))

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

    private var scroll: ScrollView? = null
    private var shown = ""

    private fun render() {
        live = null
        wasRunning = RecorderService.current != null
        val key = if (screen == "home" && wasRunning) "rec" else screen
        val keep = if (key == shown) scroll?.scrollY ?: 0 else 0
        val box = Ui.column(this).apply { setPadding(d(20), d(16), d(20), d(24)) }
        when (key) {
            "settings" -> settings(box)
            "history" -> history(box)
            "rec" -> recording(box)
            else -> home(box)
        }
        val view = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            addView(box)
        }
        val root = Ui.column(this).apply {
            setBackgroundColor(Ui.bg)
            fitsSystemWindows = true
            addView(view, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(navigation())
        }
        setContentView(root)
        scroll = view
        view.post { view.scrollTo(0, keep) }
        if (key != shown && animations()) {
            box.alpha = 0f
            box.animate().alpha(1f).setDuration(160).start()
        }
        shown = key
    }

    private fun animations() = prefs.getInt("anim", 0) == 0 && android.animation.ValueAnimator.areAnimatorsEnabled()

    private fun navigation(): View {
        val row = Ui.row(this).apply {
            setBackgroundColor(Ui.card)
            setPadding(d(12), d(6), d(12), d(6))
        }
        val items = listOf(
            Triple("home", "Gravar", Icon.Kind.RECORD),
            Triple("history", "Histórico", Icon.Kind.HISTORY),
            Triple("settings", "Ajustes", Icon.Kind.SLIDERS)
        )
        for ((to, name, kind) in items) {
            val on = screen == to
            row.addView(Ui.iconButton(this, kind, name, if (on) Ui.button else Color.TRANSPARENT, if (on) Ui.text else Ui.soft) { go(to) },
                LinearLayout.LayoutParams(0, -2, 1f))
        }
        return row
    }

    private fun title(box: LinearLayout, value: String, chip: String, chipColor: Int) {
        val row = Ui.row(this)
        val names = Ui.column(this)
        names.addView(Ui.label(this, "VORTEX", 11f, Ui.soft).apply { letterSpacing = 0.45f })
        names.addView(Ui.label(this, value, 28f).apply { typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) })
        row.addView(names, LinearLayout.LayoutParams(0, -2, 1f))
        if (chip.isNotEmpty()) row.addView(Ui.label(this, chip, 12f, chipColor).apply {
            setPadding(d(12), d(7), d(12), d(7))
            background = Ui.round(context, Ui.card, 20, Ui.line)
        })
        box.addView(row)
    }

    /** Linha de cartão com ícone, título, descrição e um controle opcional à direita. */
    private fun feature(kind: Icon.Kind, name: String, detail: String, end: View?): LinearLayout {
        val row = Ui.row(this)
        row.addView(ImageView(this).apply {
            setImageDrawable(Icon(kind, Ui.text))
            setPadding(d(10), d(10), d(10), d(10))
            background = Ui.round(context, Ui.button, 14)
        }, LinearLayout.LayoutParams(d(44), d(44)))
        val words = Ui.column(this).apply { setPadding(d(12), 0, d(8), 0) }
        words.addView(Ui.label(this, name, 15f).apply { typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) })
        words.addView(Ui.label(this, detail, 12f, Ui.soft))
        row.addView(words, LinearLayout.LayoutParams(0, -2, 1f))
        if (end != null) row.addView(end)
        return row
    }

    private fun summary(): String {
        val cloud = prefs.getBoolean("xcloud", true)
        val res = if (cloud) "720p" else listOf("480p", "720p", "1080p")[prefs.getInt("res", 1)]
        val fps = if (cloud) "30" else listOf("24", "30", "60")[prefs.getInt("fps", 1)]
        val audio = listOf("áudio automático", "áudio do jogo", "microfone", "jogo + mic", "sem áudio")[Sound.mode(prefs)]
        return "$res  ·  $fps FPS  ·  $audio"
    }

    /** O que aconteceu com o áudio da última gravação ou clipe, para mandar uma foto quando sair mudo. */
    private fun reportCard(box: LinearLayout) {
        val report = prefs.getString("report", null) ?: return
        val card = Ui.column(this, Ui.card)
        card.addView(feature(Icon.Kind.SOUND, "Diagnóstico do som", "Da última gravação ou clipe", null))
        card.gap(Ui.label(this, report, 13f), 10)
        card.gap(Ui.button(this, "Copiar") {
            getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("VORTEX", report))
            toast("Copiado")
        }, 10)
        box.gap(card, 16)
    }

    private fun home(box: LinearLayout) {
        title(box, "Gravador", "● Pronto", Ui.text)
        if (newVersion > 0) updateCard(box)

        val record = RecordButton(this, false, false).apply { setOnClickListener { begin(false) } }
        box.addView(record, LinearLayout.LayoutParams(d(200), d(200)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            topMargin = d(20)
        })
        box.gap(Ui.label(this, "Toque para gravar", 16f).apply { gravity = Gravity.CENTER }, 8)
        box.gap(Ui.label(this, summary(), 12f, Ui.soft).apply { gravity = Gravity.CENTER }, 4)
        reportCard(box)

        val clips = Ui.column(this, Ui.card)
        val clip = listOf(30, 60, 90, 120)[prefs.getInt("clip", 1)]
        clips.addView(feature(Icon.Kind.SCISSORS, "Clipes", "Salva os últimos ${clip}s com um toque", null))
        segments(clips, "clip", listOf("30s", "60s", "90s", "120s"), 1)
        clips.gap(Ui.button(this, "Ativar clipes", Ui.text, Ui.bg) { begin(true) }, 10)
        box.gap(clips, 24)

        val cloud = Ui.column(this, Ui.card)
        val toggle = Switch(this).apply {
            contentDescription = "Modo xCloud"
            isChecked = prefs.getBoolean("xcloud", true)
            val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
            thumbTintList = ColorStateList(states, intArrayOf(Color.WHITE, Ui.soft))
            trackTintList = ColorStateList(states, intArrayOf(Ui.red, Ui.line))
            minWidth = d(52)
            minHeight = d(48)
            setOnCheckedChangeListener { _, v -> prefs.edit().putBoolean("xcloud", v).apply(); render() }
        }
        cloud.addView(feature(Icon.Kind.GAMEPAD, "Modo xCloud", "720p 30 FPS, prioriza estabilidade", toggle))
        box.gap(cloud, 12)

        val stat = StatFs(Environment.getExternalStorageDirectory().path)
        val space = Ui.column(this, Ui.card)
        space.addView(Ui.label(this, "%.1f GB livres".format(stat.availableBytes / 1e9), 14f))
        space.gap(ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = ((stat.totalBytes - stat.availableBytes) * 100 / stat.totalBytes).toInt()
            progressTintList = ColorStateList.valueOf(Ui.soft)
            progressBackgroundTintList = ColorStateList.valueOf(Ui.line)
        }, 8, d(6))
        box.gap(space, 12)
    }

    private fun recording(box: LinearLayout) {
        val service = RecorderService.current ?: return
        title(box, if (service.clips) "Clipes" else "Gravando", "● AO VIVO", Color.rgb(255, 77, 90))
        val time = Ui.label(this, "", 64f).apply {
            gravity = Gravity.CENTER
            typeface = Typeface.create("sans-serif-thin", Typeface.NORMAL)
            fontFeatureSettings = "tnum"
        }
        val status = Ui.label(this, "", 13f, Ui.soft).apply { gravity = Gravity.CENTER }
        box.gap(time, 28)
        box.gap(status, 0)

        val stop = RecordButton(this, true, animations()).apply { setOnClickListener { service.finish(); render() } }
        box.addView(stop, LinearLayout.LayoutParams(d(180), d(180)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            topMargin = d(20)
        })
        box.gap(Ui.label(this, "Toque para finalizar", 13f, Ui.soft).apply { gravity = Gravity.CENTER }, 4)

        val meter = LevelView(this)
        val audio = Ui.label(this, "", 13f)
        val card = Ui.column(this, Ui.card)
        card.addView(audio)
        card.gap(meter, 10, d(40))
        box.gap(card, 24)

        var icon = Icon.Kind.PAUSE
        val action = Ui.iconButton(this, if (service.clips) Icon.Kind.SCISSORS else Icon.Kind.PAUSE, "") {
            if (service.clips) service.saveClip() else service.togglePause()
        }
        box.gap(action, 12)
        reportCard(box)
        live = {
            status.text = if (service.clips) "Guardando os últimos ${service.clipSeconds}s" else if (service.paused) "Pausado" else "Gravação em andamento"
            time.text = Ui.time(service.elapsed())
            time.alpha = if (service.paused) 0.45f else 1f
            action.text = if (service.clips) "Salvar clipe" else if (service.paused) "Continuar" else "Pausar"
            val wanted = if (service.clips) Icon.Kind.SCISSORS else if (service.paused) Icon.Kind.PLAY else Icon.Kind.PAUSE
            if (wanted != icon) {
                icon = wanted
                action.setCompoundDrawablesWithIntrinsicBounds(null, Icon(wanted, Ui.text, d(20)), null, null)
            }
            audio.text = service.soundStatus()
            meter.push(if (service.paused) 0f else service.level)
        }
        live?.invoke()
    }

    private fun segments(box: LinearLayout, key: String, labels: List<String>, def: Int) {
        val row = Ui.row(this).apply {
            background = Ui.round(context, Ui.bg, 14, Ui.line)
            setPadding(d(4), d(4), d(4), d(4))
        }
        val selected = prefs.getInt(key, def)
        labels.forEachIndexed { i, name ->
            val on = i == selected
            row.addView(Ui.button(this, name, if (on) Ui.button else Color.TRANSPARENT, if (on) Ui.text else Ui.soft) {
                prefs.edit().putInt(key, i).apply()
                render()
            }.apply {
                textSize = if (labels.size > 4) 12f else 13f
                if (labels.size > 4) setPadding(d(2), d(8), d(2), d(8))
                maxLines = 1
                minHeight = d(44)
                isSelected = on
            }, LinearLayout.LayoutParams(0, -1, 1f))
        }
        box.gap(row, 8)
    }

    private fun options(box: LinearLayout, name: String, key: String, labels: List<String>, def: Int) {
        box.gap(Ui.label(this, name, 13f, Ui.soft), 14)
        segments(box, key, labels, def)
    }

    private fun section(box: LinearLayout, kind: Icon.Kind, name: String, detail: String): LinearLayout {
        val card = Ui.column(this, Ui.card)
        card.addView(feature(kind, name, detail, null))
        box.gap(card, 16)
        return card
    }

    private fun settings(box: LinearLayout) {
        title(box, "Ajustes", "", Ui.text)

        val video = section(box, Icon.Kind.RECORD, "Vídeo", "Vale na próxima gravação")
        options(video, "Resolução (Modo xCloud desligado)", "res", listOf("480p", "720p", "1080p"), 1)
        options(video, "Quadros por segundo", "fps", listOf("24", "30", "60"), 1)
        options(video, "Qualidade", "quality", listOf("Econômica", "Média", "Alta"), 1)
        options(video, "Orientação", "orient", listOf("Paisagem", "Retrato"), 0)
        video.gap(Ui.label(this, "1080p e 60 FPS ainda precisam ser testados no seu aparelho.", 12f, Ui.soft), 10)

        val sound = section(box, Icon.Kind.SOUND, "Áudio", "O app de origem pode bloquear a captura")
        options(sound, "Fonte", "sound", Sound.labels, Sound.mode(prefs))
        sound.gap(Ui.label(this, "Só jogo não liga o microfone. O Android exige a permissão de áudio mesmo assim. Se sair mudo, tente outro navegador. Auto usa o microfone quando o jogo não libera o som.", 12f, Ui.soft), 10)

        val float = section(box, Icon.Kind.GAMEPAD, "Botão flutuante", "Aparece sobre o jogo")
        options(float, "Estilo", "style", listOf("Ilha", "Bolinha"), 0)
        val size = Ui.label(this, "Tamanho: ${prefs.getInt("size", 100)}%", 13f, Ui.soft)
        float.gap(size, 14)
        float.gap(SeekBar(this).apply {
            max = 100
            progress = prefs.getInt("size", 100) - 80
            thumbTintList = ColorStateList.valueOf(Ui.text)
            progressTintList = ColorStateList.valueOf(Ui.red)
            progressBackgroundTintList = ColorStateList.valueOf(Ui.line)
            contentDescription = "Tamanho do botão flutuante"
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, user: Boolean) {
                    prefs.edit().putInt("size", p + 80).apply()
                    size.text = "Tamanho: ${p + 80}%"
                }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        }, 4, d(48))

        val look = section(box, Icon.Kind.SLIDERS, "Aparência", "Animações leves")
        options(look, "Animações", "anim", listOf("Ligadas", "Desligadas"), 0)

        val about = section(box, Icon.Kind.SHARE, "Atualizações", "Versão instalada: ${BuildConfig.VERSION_NAME}")
        about.gap(Ui.button(this, "Verificar agora") { checkUpdate(true) }, 12)
        if (newVersion > 0) about.gap(Ui.button(this, "Baixar versão $newVersion", Ui.text, Ui.bg) { download() }, 8)
    }

    private fun history(box: LinearLayout) {
        val videos = Videos.list(this)
        title(box, "Histórico", "${videos.size} vídeos", Ui.soft)
        if (videos.isEmpty()) {
            val empty = Ui.column(this, Ui.card)
            empty.addView(feature(Icon.Kind.HISTORY, "Nada gravado ainda", "Suas gravações e clipes aparecem aqui", null))
            box.gap(empty, 24)
        }
        val date = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale("pt", "BR"))
        for (v in videos) {
            val card = Ui.column(this, Ui.card)
            val frame = FrameLayout(this).apply {
                background = Ui.round(context, Ui.button, 14)
                clipToOutline = true
                contentDescription = "Reproduzir ${v.name}"
                isClickable = true
                setOnClickListener { open(v.uri) }
            }
            frame.addView(ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                runCatching { setImageBitmap(contentResolver.loadThumbnail(v.uri, Size(640, 360), null)) }
            }, FrameLayout.LayoutParams(-1, -1))
            frame.addView(ImageView(this).apply {
                setImageDrawable(Icon(Icon.Kind.PLAY, Color.WHITE))
                setPadding(d(12), d(12), d(12), d(12))
                background = Ui.round(context, Color.argb(160, 0, 0, 0), 24)
            }, FrameLayout.LayoutParams(d(48), d(48), Gravity.CENTER))
            frame.addView(Ui.label(this, Ui.time(v.ms), 12f, Color.WHITE).apply {
                setPadding(d(8), d(3), d(8), d(3))
                background = Ui.round(context, Color.argb(190, 0, 0, 0), 8)
            }, FrameLayout.LayoutParams(-2, -2, Gravity.END or Gravity.BOTTOM).apply { setMargins(d(8), d(8), d(8), d(8)) })
            card.addView(frame, LinearLayout.LayoutParams(-1, d(160)))
            val fps = Regex("_(\\d+)fps").find(v.name)?.groupValues?.get(1)?.let { "  ·  $it FPS" } ?: ""
            card.gap(Ui.label(this, v.name.removeSuffix(".mp4"), 14f), 10)
            card.gap(Ui.label(this, "${v.width}x${v.height}$fps  ·  %.1f MB  ·  %s".format(v.bytes / 1e6, date.format(Date(v.date))), 12f, Ui.soft), 2)
            val actions = Ui.row(this)
            actions.cell(Ui.iconButton(this, Icon.Kind.EDIT, "Renomear") { rename(v) }, true)
            actions.cell(Ui.iconButton(this, Icon.Kind.SHARE, "Enviar") { share(v.uri) }, false)
            actions.cell(Ui.iconButton(this, Icon.Kind.GALLERY, "Galeria") { gallery() }, false)
            actions.cell(Ui.iconButton(this, Icon.Kind.TRASH, "Excluir") { delete(v) }, false)
            card.gap(actions, 10)
            box.gap(card, 14)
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
        if (Sound.mode(prefs) != Sound.MUTE) need.add(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33) need.add(Manifest.permission.POST_NOTIFICATIONS)
        val missing = need.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        when {
            missing.isEmpty() -> askCapture()
            // O Android chama essa permissão de "gravar áudio": explica antes, para não parecer que vai usar o microfone.
            Sound.mode(prefs) == Sound.GAME && Manifest.permission.RECORD_AUDIO in missing -> AlertDialog.Builder(this)
                .setTitle("Permissão para o som do jogo")
                .setMessage("Para gravar o som do jogo, o Android exige a permissão de áudio. O microfone não será ligado.")
                .setPositiveButton("Continuar") { _, _ -> requestPermissions(missing.toTypedArray(), 1) }
                .setNegativeButton("Cancelar", null)
                .show()
            else -> requestPermissions(missing.toTypedArray(), 1)
        }
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        if (Sound.mode(prefs) != Sound.MUTE &&
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED
        ) return toast("Autorize o áudio ou escolha 'Mudo' nas configurações.")
        askCapture()
    }

    private fun askCapture() {
        val manager = getSystemService(MediaProjectionManager::class.java)
        // Do Android 14 em diante, pede a tela inteira: gravar "um único app" deixaria o jogo de fora por engano.
        val intent = if (Build.VERSION.SDK_INT >= 34) {
            manager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
        } else manager.createScreenCaptureIntent()
        startActivityForResult(intent, 2)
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
