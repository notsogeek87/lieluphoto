package com.hinnka.mycamera.phantom

import android.content.Context
import android.net.Uri
import android.provider.MediaStore.MediaColumns
import com.hinnka.mycamera.ml.AiModel
import org.json.JSONObject
import java.io.File

/** Keep capture settings until export. A staged JPEG survives interruption of an in-place write. */
internal class PhantomJournal(private val context: Context) {
    private val prefs = context.getSharedPreferences("phantom_pending", Context.MODE_PRIVATE)

    fun entries() = prefs.all.keys.map(Uri::parse)

    fun read(uri: Uri) = prefs.getString(uri.toString(), null)?.let { JSONObject(it) }

    fun enqueue(uri: Uri, path: String, taken: Long, models: Set<AiModel>, aperture: Float?) {
        val record = JSONObject().put("path", path).put("taken", taken)
            .put("models", models.joinToString(",") { it.name }).put("aperture", aperture?.toDouble())
        prefs.edit().putString(uri.toString(), record.toString()).apply()
    }

    fun forget(uri: Uri) {
        prefs.edit().remove(uri.toString()).apply()
    }

    private fun stage(uri: Uri) = File(context.noBackupFilesDir, "phantom_${uri.lastPathSegment}.jpg")

    private fun identity(uri: Uri): String {
        val columns = arrayOf(MediaColumns.GENERATION_ADDED, MediaColumns.DATA)
        return requireNotNull(context.contentResolver.query(uri, columns, null, null, null)).use { row ->
            check(row.moveToFirst())
            row.getLong(0).toString() + "/" + requireNotNull(row.getString(1))
        }
    }

    fun publish(uri: Uri, destination: Uri, photoId: String, source: File, tail: ByteArray? = null) {
        val record = requireNotNull(read(uri))
        val file = stage(uri)
        file.outputStream().use { out ->
            source.inputStream().use { it.copyTo(out) }
            if (tail != null) out.write(tail)
            out.fd.sync()
        }
        record.put("destination", destination.toString()).put("photoId", photoId)
        record.put("identity", identity(destination))
        check(prefs.edit().putString(uri.toString(), record.toString()).commit())
        flush(uri, destination)
    }

    fun flush(uri: Uri, destination: Uri) {
        check(read(uri)?.getString("identity") == identity(destination))
        val file = stage(uri)
        file.inputStream().use { input ->
            requireNotNull(context.contentResolver.openOutputStream(destination, "wt")).use { input.copyTo(it) }
        }
        check(prefs.edit().remove(uri.toString()).commit())
        file.delete()
    }
}
