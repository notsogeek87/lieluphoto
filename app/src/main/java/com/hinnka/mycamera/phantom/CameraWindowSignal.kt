package com.hinnka.mycamera.phantom

import kotlinx.coroutines.flow.MutableStateFlow

/** Main-thread only. No package names, screen contents or event history retained. */
internal class CameraWindowSignal {
    data class Window(val camera: Boolean, val at: Long, val provisional: Boolean = false)
    val visible = MutableStateFlow<Window?>(null)

    private var pendingReopen: Window? = null

    // A close is confirmed after a quiet period. A new Samsung
    // window can arrive in that gap, before the next sensor callback.
    // During cold startup Samsung may briefly close the first sensor before
    // opening the preview. An explicit window exit still applies immediately.
    fun releaseDelayMs(releasedAt: Long): Long {
        val window = visible.value ?: return 500L
        val age = releasedAt - window.at
        return if (window.camera && age in 0L..3000L) maxOf(500L, 3000L - age) else 500L
    }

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

    private var previewWindowId = -1
    private var previewAt = 0L

    // On a cold start Samsung sometimes sends content before window state.
    // Only the first fresh event gets a short preview, never extend it on redraw.
    fun previewContent(at: Long, now: Long, windowId: Int = 0): Window? {
        val current = visible.value
        if (!active || current?.camera == true || now - at !in 0L..300L) return null
        if (current != null && at <= current.at) return null
        // Suppress repeated redraws only for the same window. A newly created
        // Samsung activity must not inherit the previous launch's cooldown.
        if (windowId < 0 || (previewWindowId == windowId && now - previewAt in 0L..749L)) return null
        previewWindowId = windowId
        previewAt = now
        return Window(true, at, provisional = true).also { publish(it) }
    }

    fun expirePreview(preview: Window) {
        if (preview.provisional && visible.value === preview) publish(Window(false, preview.at))
    }

    // A missing root during a window transition is inconclusive. Confirm exits
    // promptly, but let the launcher finish handing off a new camera window.
    fun verifyFocus(camera: Boolean?, sampledAt: Long) {
        if (!active || camera == null) return
        val current = visible.value
        if (current != null) {
            val age = sampledAt - current.at
            if (age < 0) return
            if (current.provisional) {
                publish(Window(camera, sampledAt))
                return
            }
            if (!camera && current.camera && age < 400L) return
            if (camera == current.camera && age < 500L) return
        }
        publish(Window(camera, sampledAt))
    }

    fun resolve(usage: Boolean, usageAt: Long, cameraPaused: Boolean = false,
                sensorBusy: Boolean = false): Boolean {
        val window = visible.value ?: return usage
        // A pause during the launch handoff is not an exit if the sensor
        // is still in use. STOP, a different foreground app or release wins.
        if (window.camera && cameraPaused && sensorBusy && usageAt - window.at in 0L..3000L) return true
        // A confirmed exit wins even on a quick back gesture. Only a later
        // camera resume can override an accessibility exit.
        if (usageAt > window.at) return usage
        return window.camera
    }
    // Accessibility may bind before DataStore delivers the first preference.
    // Keep only the last window flag in memory until that first decision.
    private var initializing = true
    private var startupWindow: Window? = null
    var active = false
        private set
    val acceptsEvents get() = initializing || active

    fun configure(enabled: Boolean, now: Long) {
        val pending = startupWindow
        startupWindow = null
        initializing = false
        active = enabled
        if (!enabled) disconnected()
        else if (pending?.camera == true && now - pending.at in 0L..4000L) {
            visible.value = pending
        }
    }

    private fun publish(window: Window) {
        pendingReopen = null
        if (initializing) startupWindow = window else visible.value = window
    }

    fun window(pkg: String?, fullScreen: Boolean, ownOverlay: Boolean, now: Long, className: String? = null) {
        if (!acceptsEvents || pkg.isNullOrBlank() || ownOverlay) return
        if (now < (startupWindow?.at ?: pendingReopen?.at ?: visible.value?.at ?: 0L)) return
        when (pkg) {
            "com.sec.android.app.camera" -> {
                publish(Window(true, now))
            }
            "com.android.systemui", "com.samsung.android.honeyboard",
            "com.google.android.inputmethod.latin" -> Unit
            else -> {
                // One UI and third-party launchers often report non-fullscreen activities.
                if (!fullScreen && (className?.contains("Dialog") == true ||
                        className?.contains("PopupWindow") == true)) return
                publish(Window(false, now))
            }
        }
    }

    fun camerasReleased(now: Long) {
        startupWindow = null
        pendingReopen = null
        if (active && visible.value?.camera == true) visible.value = Window(false, now)
    }

    fun disconnected() {
        previewWindowId = -1
        startupWindow = null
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
    var cameraPaused = false
        private set
    private var activity: String? = null

    fun resume(pkg: String?, name: String?, time: Long) {
        if (time < at || pkg.isNullOrBlank() || pkg == "com.android.systemui" ||
            pkg == "com.samsung.android.honeyboard" || pkg == "com.google.android.inputmethod.latin") return
        at = time
        cameraPaused = false
        camera = pkg == "com.sec.android.app.camera"
        activity = if (camera) name else null
    }

    fun leave(pkg: String?, name: String?, time: Long, paused: Boolean = false) {
        if (pkg != "com.sec.android.app.camera" || time < at) return
        if (camera && activity != null && name != null && name != activity) return
        clear(time)
        cameraPaused = paused
    }

    fun clear(time: Long) {
        at = time
        camera = false
        cameraPaused = false
        activity = null
    }
}

/** Locked access needs both a recent Samsung window and a live camera session. */
internal class LockedCameraGate {
    private var confirmed = false

    fun allow(window: CameraWindowSignal.Window?, interactive: Boolean, busy: Boolean, now: Long): Boolean {
        confirmed = interactive && busy && window?.camera == true && !window.provisional &&
            (confirmed || now - window.at in 0L..4000L)
        return confirmed
    }
}
