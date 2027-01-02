package com.hinnka.mycamera.phantom

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent

/** Optional window notifications only. No node access, gestures or screen capture. */
class PhantomWindowService : AccessibilityService() {
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (!signal.acceptsEvents || event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString()
        // Compare occurrence times with UsageEvents, not delivery times on the main thread.
        val age = (android.os.SystemClock.uptimeMillis() - event.eventTime).coerceAtLeast(0L)
        val occurredAt = System.currentTimeMillis() - age
        if (pkg == "com.android.systemui" &&
            getSystemService(android.app.KeyguardManager::class.java)?.isKeyguardLocked == true &&
            event.isFullScreen
        ) {
            signal.camerasReleased(System.currentTimeMillis())
            return
        }
        signal.window(pkg, event.isFullScreen, pkg == packageName &&
            event.className?.toString() != "com.hinnka.mycamera.MainActivity", occurredAt,
            event.className?.toString())
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        signal.disconnected()
        super.onDestroy()
    }

    companion object {
        internal val signal = CameraWindowSignal()
    }
}
