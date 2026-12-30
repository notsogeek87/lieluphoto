package com.hinnka.mycamera.phantom

import kotlinx.coroutines.flow.MutableStateFlow

/** Main-thread only. No package names, screen contents or event history retained. */
internal class CameraWindowSignal {
    data class Window(val camera: Boolean, val at: Long)
    val visible = MutableStateFlow<Window?>(null)

    fun resolve(usage: Boolean, usageAt: Long): Boolean {
        val window = visible.value ?: return usage
        // Ignore delayed activity transitions from the same launch.
        return if (usageAt > window.at + 800L) usage else window.camera
    }
    var active = false
        set(value) {
            field = value
            if (!value) visible.value = null
        }

    fun window(pkg: String?, fullScreen: Boolean, ownOverlay: Boolean, now: Long) {
        if (!active || pkg.isNullOrBlank() || ownOverlay) return
        when (pkg) {
            "com.sec.android.app.camera" -> visible.value = Window(true, now)
            "com.android.systemui", "com.samsung.android.honeyboard",
            "com.google.android.inputmethod.latin" -> Unit
            else -> if (fullScreen || pkg == "com.sec.android.app.launcher") visible.value = Window(false, now)
        }
    }

    fun disconnected() {
        visible.value = null
    }
}
