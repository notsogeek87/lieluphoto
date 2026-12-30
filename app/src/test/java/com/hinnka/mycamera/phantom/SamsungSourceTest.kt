package com.hinnka.mycamera.phantom

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class SamsungSourceTest {
    private val first = SamsungFrame(3000000, 1, 1, 1, 4000, 3000, 3000000)
    private var now = 0L
    private suspend fun waitFor(read: (Long) -> SamsungFrame?) =
        awaitStableFrame({ now }, { now += 500L }, { read(now) })

    @Test fun noEarlyImport() = runBlocking {
        assertEquals(first, waitFor { first })
        assertEquals(2500L, now)
    }

    @Test fun rewriteAtTwoSecondsWithSameSize() = runBlocking {
        val final = first.copy(generation = 2)
        assertEquals(final, waitFor { if (it < 2000) first else final })
        assertEquals(4500L, now)
    }

    @Test fun pendingThenSmallerFinalPhoto() = runBlocking {
        val final = first.copy(bytes = 2500000)
        assertEquals(final, waitFor { when {
            it < 1500 -> first
            it < 3000 -> null
            else -> final
        } })
        assertEquals(5500L, now)
    }

    @Test fun unindexedRewriteRestartsDelay() = runBlocking {
        val final = first.copy(fileModified = 2)
        assertEquals(final, waitFor { if (it < 2000) first else final })
        assertEquals(4500L, now)
    }

    @Test fun neverImportsAnUnstableFile() = runBlocking {
        assertNull(waitFor { first.copy(generation = it) })
    }
}
