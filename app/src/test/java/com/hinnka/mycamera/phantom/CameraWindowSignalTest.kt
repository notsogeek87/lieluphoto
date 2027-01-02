package com.hinnka.mycamera.phantom

import org.junit.Assert.*
import org.junit.Test

class CameraWindowSignalTest {
    private val signal = CameraWindowSignal().apply { configure(true, 0L) }
    private fun camera() = signal.window("com.sec.android.app.camera", true, false, 2000L)

    @Test fun cameraWorksWithoutUsageAccess() {
        camera()
        assertTrue(signal.resolve(false, 0))
    }

    @Test fun temporaryWindowsDoNotHideCamera() {
        camera()
        signal.window("com.android.systemui", true, false, 3000)
        signal.window("self", true, true, 3100)
        signal.window("dialog", false, false, 3200, "android.app.Dialog")
        assertTrue(signal.resolve(false, 1500))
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
        signal.configure(false, 3000L)
        camera()
        assertNull(signal.visible.value)
    }

    @Test fun nonFullscreenLauncherClosesEvenWithoutUsageAccess() {
        camera()
        signal.window("other.launcher", false, false, 2100)
        assertFalse(signal.resolve(true, 2000))
    }

    @Test fun quickExitAndOverlappingQueriesDoNotReopen() {
        camera()
        val state = PhantomForeground()
        state.resume("com.sec.android.app.camera", "Camera", 2000)
        state.leave("com.sec.android.app.camera", "Camera", 2100)
        state.resume("com.sec.android.app.camera", "Camera", 2000)
        assertFalse(signal.resolve(state.camera, state.at))
        state.resume("com.sec.android.app.camera", "Camera", 2300)
        assertTrue(signal.resolve(state.camera, state.at))
    }

    @Test fun repeatedWindowDuringSensorReleaseDoesNotCancelExit() {
        camera()
        signal.window("com.sec.android.app.camera", true, false, 2400)
        signal.camerasReleased(2500)
        assertFalse(signal.resolve(true, 2400))
        signal.window("com.sec.android.app.camera", true, false, 2600)
        assertTrue(signal.resolve(false, 2500))
    }

    @Test fun oldActivityStoppingDoesNotCloseNewCameraActivity() {
        val state = PhantomForeground()
        state.resume("com.sec.android.app.camera", "New", 3000)
        state.leave("com.sec.android.app.camera", "Old", 3100)
        assertTrue(state.camera)
    }

    @Test fun lockedCameraRequiresWindowAndSensorInEitherOrder() {
        val gate = LockedCameraGate()
        assertFalse(gate.allow(null, true, true, 2000))
        camera()
        assertFalse(gate.allow(signal.visible.value, true, false, 2100))
        assertTrue(gate.allow(signal.visible.value, true, true, 2200))
        assertTrue(gate.allow(signal.visible.value, true, true, 30000))
        assertFalse(gate.allow(signal.visible.value, true, false, 30100))
        assertFalse(gate.allow(signal.visible.value, true, true, 31000))
    }

    @Test fun lockedCameraRejectsScreenOffAndExit() {
        val gate = LockedCameraGate()
        camera()
        assertTrue(gate.allow(signal.visible.value, true, true, 2100))
        assertFalse(gate.allow(signal.visible.value, false, true, 2200))
        signal.window("com.sec.android.app.launcher", false, false, 2300)
        assertFalse(gate.allow(signal.visible.value, true, true, 2400))
    }

    @Test fun delayedCloseCannotEraseNewResume() {
        camera()
        signal.confirmRelease(2100)
        assertFalse(signal.resolve(true, 2000))
        assertTrue(signal.resolve(true, 2300))
    }

    @Test fun sensorArrivingAfterCloseTimerRecoversFreshWindow() {
        camera()
        signal.window("com.sec.android.app.camera", true, false, 2300)
        signal.confirmRelease(2100)
        assertFalse(signal.resolve(false, 0))
        signal.sensorStarted(2800)
        assertTrue(signal.resolve(false, 0))
    }

    @Test fun delayedHomeDoesNotHideNewerCamera() {
        camera()
        signal.window("com.sec.android.app.launcher", true, false, 1900)
        assertTrue(signal.resolve(false, 0))
    }

    @Test fun otherAppCannotRevivePendingCamera() {
        camera()
        signal.confirmRelease(1800)
        signal.window("other", true, false, 2400)
        signal.sensorStarted(2500)
        assertFalse(signal.resolve(false, 0))
    }

    @Test fun oldCameraCannotBeRevivedBySensorAlone() {
        camera()
        signal.confirmRelease(2100)
        signal.sensorStarted(2800)
        assertFalse(signal.resolve(false, 0))
        signal.window("com.sec.android.app.camera", true, false, 2500)
        signal.confirmRelease(2400)
        signal.sensorStarted(7000)
        assertFalse(signal.resolve(false, 0))
    }

    @Test fun startupSensorGapHasBoundedGrace() {
        camera()
        assertEquals(2700L, signal.releaseDelayMs(2300))
        assertEquals(500L, signal.releaseDelayMs(4900))
        assertEquals(500L, signal.releaseDelayMs(15000))
        signal.window("com.sec.android.app.launcher", false, false, 2400)
        assertFalse(signal.resolve(false, 2200, cameraPaused = true, sensorBusy = true))
    }

    @Test fun startupPauseWithActiveSensorKeepsPreviewUntilStop() {
        camera()
        val state = PhantomForeground()
        state.resume("com.sec.android.app.camera", "Camera", 2000)
        state.leave("com.sec.android.app.camera", "Camera", 2100, paused = true)
        assertTrue(signal.resolve(state.camera, state.at, state.cameraPaused, true))
        assertFalse(signal.resolve(state.camera, state.at, state.cameraPaused, false))
        state.leave("com.sec.android.app.camera", "Camera", 2200)
        assertFalse(signal.resolve(state.camera, state.at, state.cameraPaused, true))
    }

    @Test fun otherActivityOverridesStartupPause() {
        camera()
        val state = PhantomForeground()
        state.leave("com.sec.android.app.camera", "Camera", 2100, paused = true)
        state.resume("other", "Other", 2200)
        assertFalse(signal.resolve(state.camera, state.at, state.cameraPaused, true))
        assertFalse(signal.resolve(false, 9000, cameraPaused = true, sensorBusy = true))
    }

    @Test fun firstWindowArrivesBeforePreferences() {
        val cold = CameraWindowSignal()
        cold.window("com.sec.android.app.camera", true, false, 1000)
        assertNull(cold.visible.value)
        cold.configure(true, 3200)
        assertTrue(cold.resolve(false, 0))
        assertEquals(1000L, cold.visible.value?.at)
    }

    @Test fun homeDuringStartupCancelsPendingLaunch() {
        val cold = CameraWindowSignal()
        cold.window("com.sec.android.app.camera", true, false, 1000)
        cold.window("com.sec.android.app.launcher", false, false, 1200)
        cold.configure(true, 1400)
        assertNull(cold.visible.value)
    }

    @Test fun disabledModeCannotReplayOldLaunch() {
        val cold = CameraWindowSignal()
        cold.window("com.sec.android.app.camera", true, false, 1000)
        cold.configure(false, 1200)
        assertFalse(cold.acceptsEvents)
        cold.configure(true, 1500)
        assertNull(cold.visible.value)
    }

    @Test fun expiredOrDisconnectedLaunchIsDiscarded() {
        for (disconnect in listOf(false, true)) {
            val cold = CameraWindowSignal()
            cold.window("com.sec.android.app.camera", true, false, 1000)
            if (disconnect) cold.disconnected()
            cold.configure(true, if (disconnect) 1100 else 5100)
            assertNull(cold.visible.value)
        }
    }

    @Test fun focusedCameraRecoversMissedLaunchAndExit() {
        signal.verifyFocus(true, 2200)
        assertTrue(signal.resolve(false, 0))
        signal.verifyFocus(null, 2800)
        assertTrue(signal.resolve(false, 0))
        signal.verifyFocus(false, 2900)
        assertFalse(signal.resolve(true, 2400))
    }

    @Test fun slowScanCannotUndoNewerWindowOrDisabledMode() {
        camera()
        signal.verifyFocus(false, 1900)
        signal.verifyFocus(false, 2100)
        assertTrue(signal.resolve(false, 0))
        signal.configure(false, 2300)
        signal.verifyFocus(true, 2500)
        assertNull(signal.visible.value)
    }

    @Test fun repeatedConfirmationRecoversFromLateUsageExit() {
        camera()
        assertFalse(signal.resolve(false, 2300))
        signal.verifyFocus(true, 2600)
        assertTrue(signal.resolve(false, 2300))
    }

    @Test fun coldContentShowsBeforeConfirmationAndSurvivesExpiry() {
        val preview = checkNotNull(signal.previewContent(2000, 2040))
        assertTrue(signal.resolve(false, 0))
        signal.verifyFocus(true, 2080)
        signal.expirePreview(preview)
        assertTrue(signal.resolve(false, 0))
    }

    @Test fun unconfirmedContentCannotPersistOrShowOnKeyguard() {
        val preview = checkNotNull(signal.previewContent(2000, 2040))
        assertFalse(LockedCameraGate().allow(preview, true, true, 2100))
        assertNull(signal.previewContent(2400, 2400))
        signal.expirePreview(preview)
        assertFalse(signal.resolve(false, 0))
        assertTrue(signal.resolve(true, 2150))
    }

    @Test fun otherForegroundImmediatelyRejectsPreviewAndLateContent() {
        signal.previewContent(2000, 2040)
        signal.verifyFocus(false, 2050)
        assertFalse(signal.resolve(false, 0))
        assertNull(signal.previewContent(2040, 2100))
        assertNull(signal.previewContent(2200, 3000))
    }

    @Test fun normalLaunchReplacesPreviewEvenAtSameTimestamp() {
        val preview = checkNotNull(signal.previewContent(2000, 2000))
        camera()
        signal.expirePreview(preview)
        assertTrue(signal.resolve(false, 0))
    }

    @Test fun recreatedWindowCanPreviewImmediatelyAfterExit() {
        assertNotNull(signal.previewContent(1000, 1000, 41))
        signal.verifyFocus(false, 1150)
        assertNull(signal.previewContent(1200, 1200, 41))
        assertNotNull(signal.previewContent(1250, 1250, 42))
    }

    @Test fun sameWindowCanRecoverWithoutWaitingFiveSeconds() {
        val first = checkNotNull(signal.previewContent(1000, 1000, 41))
        signal.expirePreview(first)
        assertNotNull(signal.previewContent(1800, 1800, 41))
    }

    @Test fun delayedSecondDrawDoesNotReplaceFirst() {
        var now = 100L
        val trace = PhantomTimeline { now }
        trace.sensor(true)
        now += 3
        trace.signal(TracePoint.WINDOW, 27)
        val first = trace.request()
        now += 16
        trace.frame(first, TracePoint.DRAW)
        trace.mark(TracePoint.HIDDEN)
        now += 5000
        val second = trace.request()
        trace.frame(first, TracePoint.FRAME)
        trace.frame(second, TracePoint.DRAW)
        val events = trace.snapshot().single()
        assertEquals(listOf(19L, 5019L), events.filter { it.point == TracePoint.DRAW }.map { it.ms })
        assertEquals(27L, events[1].deliveryMs)
        assertFalse(events.any { it.point == TracePoint.FRAME })
    }

    @Test fun onlyThreeLatestSamsungSessionsAreKept() {
        var now = 0L
        val trace = PhantomTimeline { now }
        trace.sensor(true)
        trace.sensor(false)
        assertTrue(trace.snapshot().isEmpty())
        repeat(5) {
            trace.signal(TracePoint.WINDOW, it.toLong())
            trace.signal(TracePoint.FOCUS)
            trace.sensor(true)
            trace.mark(TracePoint.LOST)
            trace.sensor(false)
            now += 1000
        }
        assertEquals(listOf(4L, 3L, 2L), trace.snapshot().map { it.first().deliveryMs })
    }

    @Test fun redrawNoiseDoesNotEraseLaunch() {
        var now = 0L
        val trace = PhantomTimeline { now++ }
        trace.signal(TracePoint.CONTENT)
        repeat(100) {
            trace.signal(TracePoint.CONTENT)
            trace.request()
            trace.mark(TracePoint.HIDDEN)
        }
        val events = trace.snapshot().single()
        assertEquals(64, events.size)
        assertEquals(TracePoint.CONTENT, events.first().point)
        assertEquals(TracePoint.HIDDEN, events.last().point)
        assertTrue(events.any { it.point == TracePoint.GAP })
    }

    @Test fun sensorWorkerOnlyForwardsFirstBusyAndFinalRelease() {
        val sensors = SensorOccupancy()
        assertFalse(sensors.update("0", false))
        assertTrue(sensors.update("0", true))
        assertFalse(sensors.update("0", true))
        assertFalse(sensors.update("1", true))
        assertFalse(sensors.update("0", false))
        assertTrue(sensors.update("1", false))
    }

    @Test fun sensorTimestampSurvivesBlockedMainThread() {
        var now = 5800L
        val trace = PhantomTimeline { now }
        trace.sensor(true, 1000, 4800)
        trace.signal(TracePoint.WINDOW, 4700)
        val rows = trace.snapshot().single()
        assertEquals(4800L, rows.first().deliveryMs)
        assertEquals(4800L, rows.last().ms)
        assertEquals(4700L, rows.last().deliveryMs)
    }

    @Test fun launchDelaysExpireAndRemainSeparate() {
        var now = 0L
        val trace = PhantomTimeline { now }
        trace.probe(5, 4600)
        trace.signal(TracePoint.WINDOW)
        now = 500
        trace.probe(8, 2)
        trace.mark(TracePoint.LOST)
        now = 8000
        trace.probe(4300, 3)
        trace.signal(TracePoint.WINDOW)
        now += 3000
        trace.probe(9000, 9000)
        assertEquals(listOf(PhantomTimeline.Delays(4300, 3), PhantomTimeline.Delays(8, 4600)), trace.delays())
    }
}
