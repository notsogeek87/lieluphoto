package com.hinnka.mycamera.phantom

import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class PhantomExportQueueTest {
    @Test fun rapidShotsKeepSeparateDestinations() = runBlocking {
        val queue = PhantomExportQueue<String, String>()
        val files = mutableMapOf<String, String>()
        val release = CompletableDeferred<Unit>()
        val first = launch(start = CoroutineStart.UNDISPATCHED) {
            queue.runExport("A") {
                assertNull(it)
                release.await()
                files["copyA"] = "A"
                "copyA"
            }
        }
        val second = launch(start = CoroutineStart.UNDISPATCHED) {
            queue.runExport("B") { previous ->
                assertTrue(first.isCompleted)
                val destination = previous ?: "copyB"
                files[destination] = "B"
                destination
            }
        }
        assertTrue(files.isEmpty())
        release.complete(Unit)
        joinAll(first, second)
        assertEquals(mapOf("copyA" to "A", "copyB" to "B"), files)
        queue.runExport("A") { assertEquals("copyA", it); null }
        queue.runExport("B") { assertEquals("copyB", it); null }
    }

    @Test fun failureAndCancellationReleaseQueue() = runBlocking {
        val queue = PhantomExportQueue<String, String>()
        val failed = runCatching { queue.runExport("A") { error("write failed") } }
        assertTrue(failed.isFailure)
        val cancelled = launch(start = CoroutineStart.UNDISPATCHED) {
            queue.runExport("A") { awaitCancellation() }
        }
        cancelled.cancelAndJoin()
        queue.runExport("B") { assertNull(it); "copyB" }
        queue.runExport("A") { assertNull(it); "copyA" }
    }

    @Test fun repeatedEventsInBurstWriteOncePerSource() = runBlocking {
        val queue = PhantomExportQueue<Int, Int>()
        val writes = mutableListOf<Int>()
        coroutineScope {
            repeat(3) {
                repeat(20) { id ->
                    launch {
                        queue.runExport(id) { previous ->
                            if (previous != null) return@runExport null
                            yield()
                            writes.add(id)
                            id
                        }
                    }
                }
            }
        }
        assertEquals((0 until 20).toList(), writes)
    }
}
