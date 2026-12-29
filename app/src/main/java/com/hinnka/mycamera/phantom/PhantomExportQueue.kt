package com.hinnka.mycamera.phantom

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Serializes heavy work after MediaStore debounce and RAW/JPEG pairing.
 * Only completed exports are remembered, keyed by their source, never by the preview.
 */
internal class PhantomExportQueue<K, V : Any> {
    private val mutex = Mutex()
    private val completed = LinkedHashMap<K, V>()

    suspend fun runExport(key: K, export: suspend (V?) -> V?) {
        mutex.withLock {
            val result = export(completed[key]) ?: return@withLock
            completed.remove(key)
            completed[key] = result
            if (completed.size > 64) completed.remove(completed.keys.first())
        }
    }
}
