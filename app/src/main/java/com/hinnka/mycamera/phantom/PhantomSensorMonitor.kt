package com.hinnka.mycamera.phantom

import android.hardware.camera2.CameraManager
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import java.util.concurrent.atomic.AtomicBoolean

/** Registration and sensor transitions are serialized off the UI thread.
 * Only aggregate transitions and timing data cross back to the main thread. */
internal class PhantomSensorMonitor(
    private val cameras: CameraManager?,
    private val power: PowerManager?,
    private val onChange: (Boolean, Long, Long) -> Unit
) {
    private val thread = HandlerThread("PhantomSensor").apply { start() }
    private val worker = Handler(thread.looper)
    private val main = Handler.createAsync(Looper.getMainLooper())
    private val stopped = AtomicBoolean()
    private val pending = AtomicBoolean()
    private val sensors = SensorOccupancy()
    private var registered = false

    private val callback = object : CameraManager.AvailabilityCallback() {
        override fun onCameraUnavailable(cameraId: String) = transition(cameraId, true)
        override fun onCameraAvailable(cameraId: String) = transition(cameraId, false)
    }

    private fun transition(id: String, busy: Boolean) {
        if (stopped.get() || !sensors.update(id, busy)) return
        val received = SystemClock.elapsedRealtime()
        val sent = SystemClock.uptimeMillis()
        main.post {
            if (!stopped.get()) onChange(busy, received, SystemClock.uptimeMillis() - sent)
        }
    }

    // One outstanding probe at most, even when the main thread is blocked.
    // Uptime excludes deep sleep. Handler messages never wake a sleeping device.
    private fun probe(due: Long) {
        if (stopped.get()) return
        val interactive = power?.isInteractive == true
        val sent = SystemClock.uptimeMillis()
        if (interactive && pending.compareAndSet(false, true)) {
            main.post {
                pending.set(false)
                if (!stopped.get()) PhantomTiming.timeline.probe(
                    (sent - due).coerceAtLeast(0L), SystemClock.uptimeMillis() - sent
                )
            }
        }
        val next = sent + if (interactive) 500L else 3000L
        worker.postAtTime({ probe(next) }, next)
    }

    fun start() {
        worker.post {
            if (stopped.get()) return@post
            // Keep periodic launch diagnostics off the release path.
            if (com.hinnka.mycamera.BuildConfig.DEBUG) probe(SystemClock.uptimeMillis())
            try {
                cameras?.registerAvailabilityCallback(callback, worker)
                registered = cameras != null
            } catch (e: RuntimeException) {
                Log.w("PhantomSensor", "Availability unavailable", e)
            }
        }
    }

    fun close() {
        if (!stopped.compareAndSet(false, true)) return
        worker.post {
            try {
                if (registered) cameras?.unregisterAvailabilityCallback(callback)
            } catch (e: RuntimeException) {
                Log.w("PhantomSensor", "Unregister failed", e)
            } finally {
                thread.quitSafely()
            }
        }
    }
}
