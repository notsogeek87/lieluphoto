package com.hinnka.mycamera.phantom

import org.junit.Assert.*
import org.junit.Test

class CameraWindowSignalTest {
    private val signal = CameraWindowSignal().apply { active = true }
    private fun camera() = signal.window("com.sec.android.app.camera", true, false, 2000L)

    @Test fun cameraWorksWithoutUsageAccess() {
        camera()
        assertTrue(signal.resolve(false, 0))
    }

    @Test fun temporaryWindowsDoNotHideCamera() {
        camera()
        signal.window("com.android.systemui", true, false, 3000)
        signal.window("self", true, true, 3100)
        signal.window("dialog", false, false, 3200)
        assertTrue(signal.resolve(false, 2500))
    }

    @Test fun homeAndOtherAppsHideImmediately() {
        camera()
        signal.window("com.sec.android.app.launcher", false, false, 2100)
        assertFalse(signal.resolve(true, 2000))
        signal.window("com.sec.android.app.camera", true, false, 2200)
        assertTrue(signal.resolve(false, 2100))
        signal.window("other", true, false, 2300)
        assertFalse(signal.resolve(true, 2200))
    }

    @Test fun fallbackRecoversMissedChanges() {
        camera()
        assertFalse(signal.resolve(false, 4000))
        signal.disconnected()
        assertTrue(signal.resolve(true, 5000))
        assertFalse(signal.resolve(false, 6000))
    }

    @Test fun disabledListenerDiscardsEvents() {
        camera()
        signal.active = false
        camera()
        assertNull(signal.visible.value)
    }
}
