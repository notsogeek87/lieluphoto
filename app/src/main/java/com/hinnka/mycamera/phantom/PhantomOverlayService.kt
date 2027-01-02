package com.hinnka.mycamera.phantom

import android.app.KeyguardManager
import android.app.Service
import android.content.*
import android.graphics.PixelFormat
import android.hardware.camera2.CameraManager
import android.hardware.display.DisplayManager
import android.os.*
import android.provider.Settings
import android.util.Log
import android.view.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import androidx.core.view.doOnPreDraw
import androidx.lifecycle.*
import androidx.savedstate.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow

private const val SETTINGS = 1
private const val STATUS = 2
private const val CHECK = 3

internal data class CapsuleState(
    val portrait: Boolean, val ai: Boolean, val aperture: Float, val remaining: Int,
    val expanded: Boolean, val allowed: Boolean, val filter: String? = null, val hidden: Boolean = false
) {
    fun pack() = Bundle().apply {
        putBoolean("portrait", portrait)
        putBoolean("ai", ai)
        putFloat("aperture", aperture)
        putInt("remaining", remaining)
        putBoolean("expanded", expanded)
        putBoolean("allowed", allowed)
        putString("filter", filter?.take(160))
        putBoolean("hidden", hidden)
    }
}

private fun Messenger.post(code: Int, payload: Bundle, reply: Messenger? = null) {
    try {
        send(Message.obtain().apply { what = code; data = payload; replyTo = reply })
    } catch (_: RemoteException) {
        // Android reconnects bound services and the client replays the latest settings.
    }
}

private suspend fun withOverlay(
    context: Context, diagnostic: Boolean, connected: (Messenger?) -> Unit,
    block: suspend () -> Unit
) {
    val intent = Intent(context, PhantomOverlayService::class.java)
    if (diagnostic) intent.action = "check"
    val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) = connected(Messenger(binder))
        override fun onServiceDisconnected(name: ComponentName) = connected(null)
    }
    if (!context.bindService(intent, connection, Context.BIND_AUTO_CREATE)) return
    try {
        block()
    } finally {
        context.unbindService(connection)
    }
}

internal suspend fun bindCapsule(
    context: Context, states: Flow<CapsuleState>, status: (Boolean, Boolean, Boolean, Int) -> Unit
) {
    val job = currentCoroutineContext().job
    val reply = Messenger(Handler(Looper.getMainLooper()) { message ->
        if (job.isActive && message.what == STATUS) with(message.data) {
            status(getBoolean("visible"), getBoolean("locked"), getBoolean("tap"), getInt("y"))
        }
        true
    })
    var latest: CapsuleState? = null
    var remote: Messenger? = null
    withOverlay(context, false, { service ->
        remote = service
        if (service == null) status(false, true, false, 0)
        else latest?.let { service.post(SETTINGS, it.pack(), reply) }
    }) {
        states.collect {
            latest = it
            remote?.post(SETTINGS, it.pack(), reply)
        }
    }
}

internal suspend fun overlayCheck(context: Context): Bundle {
    val result = CompletableDeferred<Bundle>()
    val reply = Messenger(Handler(Looper.getMainLooper()) {
        result.complete(it.data)
        true
    })
    var snapshot = Bundle()
    withTimeoutOrNull(1500L) {
        withOverlay(context, true, { it?.post(CHECK, Bundle(), reply) }) {
            snapshot = result.await()
        }
    }
    return snapshot
}

/** Private bound service. No repository, media observer or photo data in this process. */
class PhantomOverlayService : Service(), SavedStateRegistryOwner {
    private val scope = MainScope()
    private val registry = LifecycleRegistry(this)
    override val lifecycle: Lifecycle get() = registry
    private val saved = SavedStateRegistryController.create(this)
    override val savedStateRegistry get() = saved.savedStateRegistry
    private var monitorJob: Job? = null
    private var client: Messenger? = null
    private var state by mutableStateOf<Bundle?>(null)
    private var cameraBusyAt = 0L
    private var cameraDetectedAt = 0L
    private var cameraVisible = false
    private var secureCamera = true
    private lateinit var manager: WindowManager
    private lateinit var params: WindowManager.LayoutParams
    private lateinit var view: ComposeView
    private val context get() = this

    override fun onCreate() {
        super.onCreate()
        saved.performRestore(null)
        registry.currentState = Lifecycle.State.RESUMED
    }

    private fun createCapsule() {
        val display = getSystemService(DisplayManager::class.java)!!.getDisplay(Display.DEFAULT_DISPLAY)
        val overlay = createDisplayContext(display).createWindowContext(
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
        manager = overlay.getSystemService(WindowManager::class.java)!!
        val bounds = manager.maximumWindowMetrics.bounds
        params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (bounds.width() * .035f).toInt()
            y = (bounds.height() * .71f - 24 * overlay.resources.displayMetrics.density).toInt().coerceAtLeast(0)
        }
        view = ComposeView(overlay).apply {
            setViewTreeLifecycleOwner(this@PhantomOverlayService)
            setViewTreeSavedStateRegistryOwner(this@PhantomOverlayService)
            setContent {
                val data = state ?: return@setContent
                Row(Modifier.padding(horizontal = 4.dp, vertical = 6.dp)
                    .background(Color(0x4D000000), RoundedCornerShape(24.dp))
                    .padding(horizontal = 4.dp, vertical = 2.dp)
                    .pointerInput(Unit) {
                        detectDragGestures { change, amount ->
                            change.consume()
                            params.y += amount.y.toInt()
                            if (view.isAttachedToWindow) manager.updateViewLayout(view, params)
                        }
                    }.clickable { report(true) }) {
                    PhantomCapsule(data.getBoolean("portrait"), data.getBoolean("ai"),
                        data.getFloat("aperture"), data.getString("filter"), data.getInt("remaining"))
                }
            }
        }
    }

    private fun report(tap: Boolean = false) {
        client?.post(STATUS, Bundle().apply {
            putBoolean("visible", cameraVisible)
            putBoolean("locked", secureCamera)
            putBoolean("tap", tap)
            putInt("y", params.y)
        })
    }

    private fun canShow() = state?.let {
        it.getBoolean("allowed") && !it.getBoolean("expanded") && !it.getBoolean("hidden")
    } == true

    private fun render() {
        if (!cameraVisible || !canShow() || !Settings.canDrawOverlays(this)) {
            if (view.parent != null) {
                manager.removeViewImmediate(view)
                PhantomTiming.timeline.mark(TracePoint.HIDDEN)
            }
            return
        }
        if (view.parent != null) return
        val attempt = PhantomTiming.timeline.request()
        try {
            manager.addView(view, params)
            PhantomTiming.timeline.mark(TracePoint.ADD)
            val detected = cameraDetectedAt
            val sensor = cameraBusyAt
            view.doOnPreDraw {
                if (cameraVisible && detected == cameraDetectedAt) {
                    PhantomTiming.timeline.frame(attempt, TracePoint.DRAW)
                    if (view.isHardwareAccelerated) {
                        view.viewTreeObserver.registerFrameCommitCallback {
                            PhantomTiming.timeline.frame(attempt, TracePoint.FRAME)
                        }
                    }
                    PhantomTiming.sensorDelay = (detected - sensor)
                        .takeIf { sensor > 0L && it in 0L..15000L }
                    PhantomTiming.drawDelay = SystemClock.elapsedRealtime() - detected
                }
            }
        } catch (e: RuntimeException) {
            PhantomTiming.timeline.mark(TracePoint.ERROR)
            Log.w("PhantomOverlay", "Cannot attach capsule", e)
        }
    }

    private fun diagnostics(ready: Boolean) = Bundle().apply {
        putBoolean("ready", ready)
        putBoolean("foreground", PhantomMonitorService.running)
        putBoolean("monitor", monitorJob?.isActive == true)
        val timeline = PhantomTiming.timeline
        val history = timeline.snapshot()
        putInt("count", history.size)
        history.forEachIndexed { index, entries ->
            putLongArray("events$index", entries.flatMap {
                listOf(it.ms, it.point.ordinal.toLong(), it.deliveryMs ?: -1L)
            }.toLongArray())
        }
        timeline.delays().forEachIndexed { index, delay ->
            delay?.let { putLongArray("delay$index", longArrayOf(it.worker, it.main)) }
        }
        PhantomTiming.sensorDelay?.let { putLong("sensor", it) }
        PhantomTiming.drawDelay?.let { putLong("draw", it) }
    }

    override fun onBind(intent: Intent): IBinder {
        val diagnostic = intent.action == "check"
        val token = if (diagnostic) null else Any().also { activeBinding = it }
        return Messenger(Handler(Looper.getMainLooper()) { msg ->
            val reply = msg.replyTo
            if (diagnostic && msg.what == CHECK) {
                scope.launch { reply.post(CHECK, diagnostics(PhantomWindowService.windowAccessReady())) }
            } else if (!diagnostic && token === activeBinding && msg.what == SETTINGS) {
                if (!::view.isInitialized) createCapsule()
                client = reply
                state = msg.data
                if (monitorJob == null) startMonitoring()
                render()
            }
            true
        }).binder
    }

    private var activeBinding: Any? = null
    override fun onUnbind(intent: Intent): Boolean {
        if (intent.action != "check") stopMonitoring()
        return false
    }

    private fun stopMonitoring() {
        activeBinding = null
        client = null
        monitorJob?.cancel()
        monitorJob = null
        PhantomWindowService.signal.configure(false, System.currentTimeMillis())
        state = null
        cameraVisible = false
        if (::view.isInitialized) render()
    }

    override fun onDestroy() {
        stopMonitoring()
        scope.cancel()
        registry.currentState = Lifecycle.State.DESTROYED
        super.onDestroy()
    }

    private fun startMonitoring() {
        val signal = PhantomWindowService.signal
        signal.configure(true, System.currentTimeMillis())
        PhantomWindowService.requestCheck()
        monitorJob = scope.launch {
            val tracker = SamsungCameraTracker(context)
            val wakeJob = coroutineContext[Job]!!
            val wake = Channel<Unit>(Channel.CONFLATED)
            cameraBusyAt = 0L
            val cameras = context.getSystemService(CameraManager::class.java)
            // Availability alone never opens Phantom. Track actual busy -> free
            // transitions so the initial list of available cameras cannot hide it.
            var sensorBusy = false
            val monitorScope = this
            var releaseJob: Job? = null
            val monitor = PhantomSensorMonitor(
                cameras, context.getSystemService(PowerManager::class.java)
            ) { busy, received, lag ->
                if (!wakeJob.isCancelled) {
                    sensorBusy = busy
                    PhantomTiming.timeline.sensor(busy, received, lag)
                    releaseJob?.cancel()
                    if (busy) {
                        signal.sensorStarted(System.currentTimeMillis())
                        if (!cameraVisible) cameraBusyAt = received
                        PhantomWindowService.requestCheck(immediate = true)
                    } else {
                        val releasedAt = System.currentTimeMillis()
                        releaseJob = monitorScope.launch {
                            // One UI may briefly release all cameras when switching lenses.
                            delay(signal.releaseDelayMs(releasedAt))
                            if (!sensorBusy) {
                                if (signal.visible.value?.camera == true) PhantomTiming.timeline.mark(TracePoint.RELEASE)
                                signal.confirmRelease(releasedAt)
                            }
                        }
                    }
                    wake.trySend(Unit)
                }
            }
            val lockedGate = LockedCameraGate()
            fun applyVisibility(normalVisible: Boolean, viaUsage: Boolean = false) {
                val interactive = context.getSystemService(PowerManager::class.java)?.isInteractive == true
                val locked = context.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked != false
                if (!interactive) signal.camerasReleased(System.currentTimeMillis())
                val allowed = lockedGate.allow(signal.visible.value, interactive && locked,
                    sensorBusy, System.currentTimeMillis())
                val visible = interactive && (if (locked) allowed else normalVisible)
                if (secureCamera != locked) {
                    secureCamera = locked
                    report()
                }
                // Retry a rejected or detached overlay even without a new activity event.
                val missing = visible && canShow() &&
                    view.parent == null
                if (visible != cameraVisible || missing) {
                    if (visible && !cameraVisible) {
                        PhantomTiming.timeline.signal(if (viaUsage) TracePoint.USAGE else TracePoint.DETECTED)
                        if (!canShow()) PhantomTiming.timeline.mark(TracePoint.DEFER)
                        cameraDetectedAt = SystemClock.elapsedRealtime()
                        val lag = cameraDetectedAt - cameraBusyAt
                        Log.i("PhantomOverlay", "Phantom detected, sensorToDetectionMs=${lag.takeIf { cameraBusyAt > 0 && it in 0L..15000L }}")
                    }
                    if (!visible) {
                        PhantomTiming.timeline.mark(when {
                            !interactive || locked -> TracePoint.HIDE_LOCK
                            viaUsage -> TracePoint.HIDE_USAGE
                            else -> TracePoint.HIDE_WINDOW
                        })
                        cameraBusyAt = 0L
                    }
                    cameraVisible = visible
                    render()
                    report()
                }
            }

            // A fresh window event can arrive while UsageStats is still querying One UI.
            // Keep tracker state on the polling coroutine and check the lock independently.
            launch {
                signal.visible.collect { window ->
                    wake.trySend(Unit)
                    if (window != null && System.currentTimeMillis() - window.at in 0L..800L) {
                        applyVisibility(window.camera)
                    }
                }
            }
            // Replay the validated launch before waiting on a cold UsageStats query.
            if (signal.visible.value?.camera == true) applyVisibility(true)
            try {
                monitor.start()
                while (isActive) {
                    // Restart checks after a screen wake or a slow Samsung launch,
                    // even when One UI sends no second accessibility event.
                    if (sensorBusy && !cameraVisible) PhantomWindowService.requestCheck()
                    val before = signal.visible.value
                    val usage = withContext(Dispatchers.IO) { tracker.isVisible() }
                    val visible = tracker.unlocked && signal.resolve(
                        usage, tracker.lastTransition, tracker.cameraPaused,
                        sensorBusy || releaseJob?.isActive == true
                    )
                    if (signal.visible.value != before) continue
                    applyVisibility(visible, tracker.unlocked && tracker.lastTransition > (before?.at ?: 0L))
                    val interval = when {
                        secureCamera && visible -> 200L
                        visible && before != null && view.isAttachedToWindow -> 1200L
                        !visible && tracker.unlocked && cameraBusyAt > 0L &&
                            SystemClock.elapsedRealtime() - cameraBusyAt < 1500L -> 100L
                        else -> 400L
                    }
                    withTimeoutOrNull(interval) { wake.receive() }
                }
            } finally {
                releaseJob?.cancel()
                monitor.close()
                wake.close()
            }
        }
    }
}
