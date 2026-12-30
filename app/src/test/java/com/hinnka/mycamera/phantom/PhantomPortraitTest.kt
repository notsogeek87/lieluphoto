package com.hinnka.mycamera.phantom

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class PhantomPortraitTest {
    @Test fun smallPortraitFrames() {
        fun accepted(side: Int?, portrait: Boolean) =
            PhantomPortrait.eligible(500_000L, side, portrait, 1048576L, 1080)
        assertTrue(accepted(960, true))
        assertTrue(accepted(1080, true))
        assertFalse(accepted(960, false))
        assertFalse(accepted(320, true))
        assertFalse(accepted(null, true))
    }

    @Test fun successNeedsOneRender() = runBlocking {
        var calls = 0
        val output = Any()
        assertSame(output, PhantomPortrait.render(Any()) { calls++; output })
        assertEquals(1, calls)
    }

    @Test fun recoversTransientFailure() = runBlocking {
        val input = Any()
        val output = Any()
        var calls = 0
        assertSame(output, PhantomPortrait.render(input) { if (++calls == 1) input else output })
        assertEquals(2, calls)
    }

    @Test fun persistentFailureIsExplicit() = runBlocking {
        val input = Any()
        var calls = 0
        assertNull(PhantomPortrait.render(input) { calls++; input })
        assertEquals(2, calls)
    }
}
