package com.hinnka.mycamera.phantom

internal enum class TracePoint {
    WINDOW,
    CONTENT,
    BUSY,
    FREE,
    FOCUS,
    LOST,
    EARLY,
    EXPIRED,
    RELEASE,
    DETECTED,
    USAGE,
    HIDE_WINDOW,
    HIDE_USAGE,
    HIDE_LOCK,
    DEFER,
    REQUEST,
    REUSE,
    ADD,
    DRAW,
    FRAME,
    HIDDEN,
    BLOCKED,
    DISABLED,
    ERROR,
    CANCEL,
    STOP,
    GAP
}

/** Main thread, monotonic milliseconds. No content, app identifiers or disk storage. */
internal class PhantomTimeline(private val clock: () -> Long) {
    data class Entry(val ms: Long, val point: TracePoint, val deliveryMs: Long? = null)
    private class Session(val start: Long) {
        val entries = mutableListOf<Entry>()
        var focused: Boolean? = null
        var ended = false
        var hasWindow = false
        var hasContent = false
        fun append(time: Long, point: TracePoint, lag: Long? = null) {
            val offset = (time - start).coerceAtLeast(0L)
            if (entries.lastOrNull()?.point == point) return
            // Preserve the launch and the most recent transitions even on a noisy device.
            if (entries.size >= 64) {
                entries.subList(32, 34).clear()
                entries.add(32, Entry(entries[31].ms, TracePoint.GAP))
            }
            entries.add(Entry(offset, point, lag))
        }
    }

    private val sessions = mutableListOf<Session>()
    private var busyAt: Long? = null
    private var current: Session? = null
    private var attempt = 0L

    fun snapshot() = sessions.asReversed().map { it.entries.toList() }

    fun sensor(busy: Boolean) {
        val now = clock()
        if (busy == (busyAt != null)) return
        busyAt = if (busy) now else null
        val s = current ?: return
        if (s.ended) return
        s.append(now, if (busy) TracePoint.BUSY else TracePoint.FREE)
        if (!busy && s.focused == false) s.ended = true
    }

    fun signal(point: TracePoint, deliveryMs: Long? = null) {
        val now = clock()
        var s = current
        if (s == null || s.ended) {
            // Sensor callbacks alone cannot identify Samsung. Backfill only a recent one.
            val sensor = busyAt?.takeIf { now - it in 0L..15000L }
            s = Session(sensor ?: now)
            if (sensor != null) s.append(sensor, TracePoint.BUSY)
            if (sessions.size == 3) sessions.removeAt(0)
            sessions.add(s)
            current = s
            attempt++
        }
        when (point) {
            TracePoint.WINDOW -> { if (s.hasWindow) return else s.hasWindow = true }
            TracePoint.CONTENT -> { if (s.hasContent) return else s.hasContent = true }
            TracePoint.FOCUS -> { if (s.focused == true) return else s.focused = true }
            else -> Unit
        }
        s.append(now, point, deliveryMs)
    }

    fun mark(point: TracePoint) {
        val s = current ?: return
        if (point == TracePoint.LOST) {
            if (s.ended || s.focused == false) return
            s.focused = false
        }
        if (point == TracePoint.HIDDEN) attempt++
        s.append(clock(), point)
        if (point == TracePoint.STOP || (busyAt == null &&
            point in listOf(TracePoint.LOST, TracePoint.RELEASE, TracePoint.HIDE_USAGE))) s.ended = true
        if (point == TracePoint.STOP) busyAt = null
    }

    fun request(): Long {
        mark(TracePoint.REQUEST)
        return ++attempt
    }

    fun frame(token: Long, point: TracePoint) {
        if (token == attempt) mark(point)
    }
}
