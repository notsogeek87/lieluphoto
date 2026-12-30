package com.hinnka.mycamera.phantom

import kotlinx.coroutines.delay

internal object PhantomPortrait {
    // At 960 px even a full camera frame can be well below 1 MiB.
    fun eligible(size: Long, shortSide: Int?, portrait: Boolean, minBytes: Long, minSide: Int): Boolean {
        if (size <= 0) return false
        if (portrait && shortSide != null) return shortSide >= 960
        return size > minBytes && (shortSide == null || shortSide > minSide)
    }

    // DepthBokehProcessor returns the input object when no image could be rendered.
    suspend fun <T : Any> render(input: T, attempt: suspend () -> T): T? {
        val first = attempt()
        if (first !== input) return first
        delay(300)
        return attempt().takeUnless { it === input }
    }
}
