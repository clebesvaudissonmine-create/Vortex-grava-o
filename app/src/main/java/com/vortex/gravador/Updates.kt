package com.vortex.gravador

import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/** Consulta a última versão publicada no GitHub. Não envia nenhum dado do aparelho. */
object Updates {
    private const val REPO = "clebesvaudissonmine-create/Vortex-grava-o"
    const val DOWNLOAD = "https://github.com/$REPO/releases/latest/download/vortex-gravador.apk"

    /** Entrega o número da última versão, ou null se não deu para consultar. */
    fun latest(result: (Int?) -> Unit) {
        thread {
            val number = runCatching {
                val connection = URL("https://api.github.com/repos/$REPO/releases/latest").openConnection() as HttpURLConnection
                connection.connectTimeout = 8000
                connection.readTimeout = 8000
                try {
                    val body = connection.inputStream.bufferedReader().use { it.readText() }
                    JSONObject(body).getString("tag_name").substringAfter("teste-").toInt()
                } finally {
                    connection.disconnect()
                }
            }.getOrNull()
            Handler(Looper.getMainLooper()).post { result(number) }
        }
    }
}
