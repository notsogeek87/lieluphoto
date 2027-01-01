package com.hinnka.mycamera.phantom

import kotlinx.coroutines.flow.MutableStateFlow

/** Main-thread only. No package names, screen contents or event history retained. */
internal class CameraWindowSignal {
    data class Window(val camera: Boolean, val at: Long)
    val visible = MutableStateFlow<Window?>(null)

    private var pendingReopen: Window? = null

    // A close is confirmed 500 ms after the sensor became free. A new Samsung
    // window can arrive in that gap, before the next sensor callback.
    fun confirmRelease(releasedAt: Long) {
        val window = visible.value ?: return
        if (!active || !window.camera) return
        pendingReopen = window.takeIf { it.at > releasedAt }
        visible.value = Window(false, releasedAt)
    }

    fun sensorStarted(now: Long) {
        val pending = pendingReopen ?: return
        pendingReopen = null
        if (active && now - pending.at in 0L..4000L) visible.value = pending
    }

    fun resolve(usage: Boolean, usageAt: Long): Boolean {
        val window = visible.value ?: return usage
        // A confirmed exit wins even on a quick back gesture. Only a later
        // camera resume can override an accessibility exit.
        if (usageAt > window.at) return usage
        return window.camera
    }
    var active = false
        set(value) {
            field = value
            if (!value) disconnected()
        }

    fun window(pkg: String?, fullScreen: Boolean, ownOverlay: Boolean, now: Long, className: String? = null) {
        if (!active || pkg.isNullOrBlank() || ownOverlay) return
        if (now < (pendingReopen?.at ?: visible.value?.at ?: 0L)) return
        when (pkg) {
            "com.sec.android.app.camera" -> {
                pendingReopen = null
                visible.value = Window(true, now)
            }
            "com.android.systemui", "com.samsung.android.honeyboard",
            "com.google.android.inputmethod.latin" -> Unit
            else -> {
                // One UI and third-party launchers often report non-fullscreen activities.
                if (!fullScreen && (className?.contains("Dialog") == true ||
                        className?.contains("PopupWindow") == true)) return
                pendingReopen = null
                visible.value = Window(false, now)
            }
        }
    }

    fun camerasReleased(now: Long) {
        pendingReopen = null
        if (active && visible.value?.camera == true) visible.value = Window(false, now)
    }

    fun disconnected() {
        pendingReopen = null
        visible.value = null
    }
}

/** Replay only events that can change the foreground activity, in timestamp order. */
internal class PhantomForeground {
    var at = 0L
        private set
    var camera = false
        private set
    private var activity: String? = null

    fun resume(pkg: String?, name: String?, time: Long) {
        if (time < at || pkg.isNullOrBlank() || pkg == "com.android.systemui" ||
            pkg == "com.samsung.android.honeyboard" || pkg == "com.google.android.inputmethod.latin") return
        at = time
        camera = pkg == "com.sec.android.app.camera"
        activity = if (camera) name else null
    }

    fun leave(pkg: String?, name: String?, time: Long) {
        if (pkg != "com.sec.android.app.camera" || time < at) return
        if (camera && activity != null && name != null && name != activity) return
        clear(time)
    }

    fun clear(time: Long) {
        at = time
        camera = false
        activity = null
    }
}

/** Locked access needs both a recent Samsung window and a live camera session. */
internal class LockedCameraGate {
    private var confirmed = false

    fun allow(window: CameraWindowSignal.Window?, interactive: Boolean, busy: Boolean, now: Long): Boolean {
        confirmed = interactive && busy && window?.camera == true &&
            (confirmed || now - window.at in 0L..4000L)
        return confirmed
    }
}
