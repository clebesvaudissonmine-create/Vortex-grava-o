package com.vortex.gravador

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.*

class MainActivity : Activity() {
    private val prefs by lazy { getSharedPreferences("vortex", MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (20 * resources.displayMetrics.density).toInt()
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }
        fun label(t: String) = box.addView(TextView(this).apply {
            text = t; textSize = 14f; setTextColor(Color.LTGRAY); setPadding(0, pad, 0, 0)
        })
        fun choice(title: String, key: String, options: List<String>, def: Int) {
            label(title)
            box.addView(Spinner(this).apply {
                adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item, options)
                setSelection(prefs.getInt(key, def))
                minimumHeight = pad * 3
                onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                    override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                        prefs.edit().putInt(key, pos).apply()
                    }
                    override fun onNothingSelected(p: AdapterView<*>?) {}
                }
            })
        }
        box.addView(TextView(this).apply { text = "VORTEX Gravador"; textSize = 24f; setTextColor(Color.WHITE) })
        choice("Resolução", "res", listOf("480p", "720p", "1080p (teste antes)"), 1)
        choice("FPS", "fps", listOf("24", "30", "60 (teste antes)"), 1)
        choice("Orientação do vídeo", "orient", listOf("Paisagem (jogos)", "Retrato"), 0)
        choice("Áudio", "audio", listOf("Sem áudio", "Microfone"), 0)

        label("Tamanho da barra flutuante")
        box.addView(SeekBar(this).apply {
            max = 100
            progress = prefs.getInt("size", 100) - 80
            minimumHeight = pad * 3
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, user: Boolean) {
                    prefs.edit().putInt("size", p + 80).apply()
                }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        })
        box.addView(Button(this).apply { text = "Iniciar gravação"; setOnClickListener { begin() } })
        label("Os vídeos ficam na galeria, em Movies/VORTEX. O áudio interno do jogo ainda não é gravado nesta versão.")

        setContentView(ScrollView(this).apply {
            setBackgroundColor(Color.rgb(14, 15, 17))
            fitsSystemWindows = true
            addView(box)
        })
    }

    private fun begin() {
        if (RecorderService.running) return toast("Já está gravando")
        if (!Settings.canDrawOverlays(this)) {
            toast("Ative 'Sobrepor a outros apps' para o VORTEX e volte")
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            return
        }
        val need = mutableListOf<String>()
        if (prefs.getInt("audio", 0) == 1) need.add(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33) need.add(Manifest.permission.POST_NOTIFICATIONS)
        val missing = need.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) requestPermissions(missing.toTypedArray(), 1) else askCapture()
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        if (prefs.getInt("audio", 0) == 1 &&
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED
        ) return toast("Sem permissão de microfone. Escolha 'Sem áudio' ou autorize.")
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
            .putExtra("code", resultCode).putExtra("data", data))
        moveTaskToBack(true)
    }

    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_LONG).show()
}
