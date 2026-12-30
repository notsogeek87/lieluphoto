package com.hinnka.mycamera.phantom

import android.content.ContentResolver
import android.net.Uri
import android.os.SystemClock
import android.provider.MediaStore.MediaColumns
import java.io.File
import kotlinx.coroutines.delay

data class SamsungFrame(
    val bytes: Long, val generation: Long, val modified: Long, val fileModified: Long,
    val width: Int, val height: Int, val indexedBytes: Long
)

internal class SamsungSource(
    private val resolver: ContentResolver,
    private val uri: Uri,
    private val path: String,
    private val name: String
) {
    private val columns = arrayOf(
        MediaColumns.IS_PENDING, MediaColumns.IS_TRASHED, MediaColumns.DISPLAY_NAME,
        MediaColumns.SIZE, MediaColumns.GENERATION_MODIFIED, MediaColumns.DATE_MODIFIED,
        MediaColumns.WIDTH, MediaColumns.HEIGHT
    )

    fun snapshot(): SamsungFrame? = resolver.query(uri, columns, null, null, null)?.use { row ->
        if (!row.moveToFirst() || row.getInt(0) != 0 || row.getInt(1) != 0 ||
            row.getString(2) != name) return@use null
        val file = File(path)
        val indexed = row.getLong(3)
        val bytes = if (file.isFile) file.length() else indexed
        if (bytes <= 0L) return@use null
        SamsungFrame(bytes, row.getLong(4), row.getLong(5), file.lastModified(),
            row.getInt(6), row.getInt(7), indexed)
    }

    suspend fun awaitReady(): SamsungFrame? = awaitStableFrame(
        SystemClock::elapsedRealtime, { delay(500L) }, ::snapshot
    )
}

// A published MediaStore row can still be rewritten by Samsung's post-processing.
internal suspend fun awaitStableFrame(
    clock: () -> Long, pause: suspend () -> Unit, read: () -> SamsungFrame?
): SamsungFrame? {
    val started = clock()
    var unchangedSince = started
    var last: SamsungFrame? = null
    while (clock() - started <= 15_000L) {
        val frame = read()
        val now = clock()
        if (frame == null || frame != last) {
            unchangedSince = now
            last = frame
        } else if (now - unchangedSince >= 2_500L) {
            return frame
        }
        pause()
    }
    return null
}

internal class SourceRewritten(val importedId: String? = null) : Exception()
