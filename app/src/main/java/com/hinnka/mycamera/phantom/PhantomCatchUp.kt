package com.hinnka.mycamera.phantom

import android.content.ContentResolver
import android.content.ContentUris
import android.net.Uri
import android.provider.MediaStore.Images.Media
import android.provider.MediaStore.MediaColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext

/** One observation session. MediaStore can notify a collection or omit a publication event. */
internal class PhantomCatchUp(private val resolver: ContentResolver) {
    private val started = System.currentTimeMillis()
    private val scheduled = mutableMapOf<Long, Long>()
    private val notifications = Channel<Unit>(Channel.CONFLATED)

    fun requestScan() {
        notifications.trySend(Unit)
    }

    suspend fun awaitScan() {
        withTimeoutOrNull(5_000L) { notifications.receive() }
    }

    fun scheduled(uri: Uri, taken: Long) {
        uri.lastPathSegment?.toLongOrNull()?.let { scheduled[it] = taken }
    }

    suspend fun scan(deliver: (Uri) -> Unit) {
        val since = maxOf(started, System.currentTimeMillis() - 300_000L)
        scheduled.values.removeAll { it < since }
        val collection = Media.EXTERNAL_CONTENT_URI
        val ids = withContext(Dispatchers.IO) {
            val selection =
                "${MediaColumns.DATE_TAKEN} >= ? AND ${MediaColumns.IS_PENDING}=0 AND " +
                    "${MediaColumns.IS_TRASHED}=0 AND ${MediaColumns.SIZE}>0 AND " +
                    "(${MediaColumns.RELATIVE_PATH} LIKE 'DCIM/Camera%' OR " +
                    "${MediaColumns.RELATIVE_PATH} LIKE 'DCIM/100IMAGE%')"
            val rows = mutableListOf<Long>()
            resolver.query(collection, arrayOf(Media._ID), selection, arrayOf(since.toString()),
                "${MediaColumns.DATE_TAKEN} ASC")?.use { cursor ->
                while (cursor.moveToNext()) rows.add(cursor.getLong(0))
            }
            rows
        }
        for (id in ids) {
            if (id !in scheduled) deliver(ContentUris.withAppendedId(collection, id))
        }
    }
}
