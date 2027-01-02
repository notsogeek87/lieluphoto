package com.hinnka.mycamera.phantom

import android.accessibilityservice.AccessibilityService
import android.os.PowerManager
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo
import kotlinx.coroutines.*

/** Only compare the focused root's package. Never read text or traverse children. */
class PhantomWindowService : AccessibilityService() {
    private val scope = MainScope()
    private var polling: Job? = null
    private var until = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        current = this
        requestCheck()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (!signal.acceptsEvents || event?.packageName?.toString() != CAMERA) return
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val age = (SystemClock.uptimeMillis() - event.eventTime).coerceAtLeast(0L)
            signal.window(CAMERA, event.isFullScreen, false, System.currentTimeMillis() - age)
        }
        // Content changes only wake verification, never imply foreground ownership.
        requestCheck()
    }

    private fun schedule() {
        until = SystemClock.elapsedRealtime() + 5000L
        if (polling?.isActive == true) return
        polling = scope.launch {
            while (signal.active && (signal.visible.value?.camera == true ||
                    SystemClock.elapsedRealtime() < until)) {
                if (getSystemService(PowerManager::class.java)?.isInteractive != true) break
                val before = signal.visible.value
                val sampledAt = System.currentTimeMillis()
                val camera = withContext(Dispatchers.IO) { focusedCamera() }
                if (before === signal.visible.value) signal.verifyFocus(camera, sampledAt)
                delay(250L)
            }
        }
    }

    private fun focusedCamera(): Boolean? {
        return try {
            val focused = windows.firstOrNull { it.isFocused }
            if (focused != null && focused.type != AccessibilityWindowInfo.TYPE_APPLICATION) return false
            // One UI can supply the active root before populating the window list.
            val owner = focused?.root?.packageName ?: rootInActiveWindow?.packageName ?: return null
            owner.toString() == CAMERA
        } catch (_: RuntimeException) {
            null // Service rebinding or window already removed. Keep the existing fallback.
        }
    }

    override fun onInterrupt() = Unit

    private fun disconnect() {
        polling?.cancel()
        if (current === this) {
            current = null
            signal.disconnected()
        }
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        disconnect()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        disconnect()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CAMERA = "com.sec.android.app.camera"
        internal val signal = CameraWindowSignal()
        private var current: PhantomWindowService? = null
        internal val connected get() = current != null

        internal suspend fun windowAccessReady(): Boolean {
            val service = current ?: return false
            val info = service.serviceInfo ?: return false
            val flags = android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            val capability = android.accessibilityservice.AccessibilityServiceInfo.CAPABILITY_CAN_RETRIEVE_WINDOW_CONTENT
            if (info.flags and flags == 0 || info.capabilities and capability == 0) return false
            val readable = withContext(Dispatchers.IO) {
                try {
                    service.windows.any { it.isFocused && it.type == AccessibilityWindowInfo.TYPE_APPLICATION &&
                        it.root?.packageName == service.packageName } ||
                        service.rootInActiveWindow?.packageName == service.packageName
                } catch (_: RuntimeException) {
                    false
                }
            }
            return service === current && readable
        }

        internal fun requestCheck() {
            if (signal.active) current?.schedule()
        }
    }
}
