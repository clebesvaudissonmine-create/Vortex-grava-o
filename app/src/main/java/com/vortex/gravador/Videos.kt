package com.vortex.gravador

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class Video(val uri: Uri, val name: String, val ms: Long, val width: Int, val height: Int, val bytes: Long, val date: Long)

object Videos {
    private val table = MediaStore.Video.Media.EXTERNAL_CONTENT_URI

    fun create(context: Context, prefix: String, fps: Int): Uri {
        val name = "${prefix}_" + SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date()) + "_${fps}fps.mp4"
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, name)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/VORTEX")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        return context.contentResolver.insert(table, values) ?: error("sem acesso ao armazenamento")
    }

    fun publish(context: Context, uri: Uri) {
        context.contentResolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
    }

    fun delete(context: Context, uri: Uri) = context.contentResolver.delete(uri, null, null)

    fun rename(context: Context, uri: Uri, name: String) {
        context.contentResolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.DISPLAY_NAME, "$name.mp4") }, null, null)
    }

    fun list(context: Context): List<Video> {
        val columns = arrayOf("_id", "_display_name", "duration", "width", "height", "_size", "date_added")
        val out = mutableListOf<Video>()
        context.contentResolver.query(table, columns, "relative_path LIKE ?", arrayOf("Movies/VORTEX%"), "date_added DESC")?.use {
            while (it.moveToNext() && out.size < 40) {
                out.add(Video(ContentUris.withAppendedId(table, it.getLong(0)), it.getString(1) ?: "video",
                    it.getLong(2), it.getInt(3), it.getInt(4), it.getLong(5), it.getLong(6) * 1000))
            }
        }
        return out
    }
}
