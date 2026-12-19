package xtr.keymapper.desktop

import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import com.genymobile.scrcpy.Point
import com.genymobile.scrcpy.PointersState
import xtr.keymapper.log.XtLogger
import xtr.keymapper.server.event.MouseEventHandler
import java.lang.reflect.Method
import kotlin.math.abs

/**
 * Translates XtMapper pointer and scroll operations into multi-pointer Android MotionEvents
 * for injection onto a Compound virtual display. Uses a pure [MotionEventSpec] representation
 * so pointer state transitions can be tested deterministically on the JVM.
 */
class VirtualDisplayMotionInjector @JvmOverloads constructor(
    private val dispatcher: MotionEventDispatcher,
    private val uptimeClock: () -> Long = SystemClock::uptimeMillis,
) {
    data class PointerSpec(
        val id: Int,
        val toolType: Int,
        val x: Float,
        val y: Float,
        val pressure: Float,
    )

    data class MotionEventSpec(
        val downTime: Long,
        val eventTime: Long,
        val action: Int,
        val pointers: List<PointerSpec>,
        val buttonState: Int,
        val source: Int,
        val actionButton: Int = 0,
        val verticalScroll: Float = 0f,
    )

    fun interface MotionEventDispatcher {
        fun dispatch(spec: MotionEventSpec)
    }

    private data class TrackedPointer(
        val id: Long,
        val localId: Int,
        var toolType: Int = MotionEvent.TOOL_TYPE_FINGER,
        var x: Float = 0f,
        var y: Float = 0f,
        var pressure: Float = 0f,
        var isUp: Boolean = false,
    )

    private val lock = Any()
    private val pointersState = PointersState()
    private val trackedPointers = ArrayList<TrackedPointer>()
    private var lastTouchDown: Long = 0L
    private var pointerCount = 0

    @Volatile
    private var scrollThread: SmoothScrollThread? = null

    fun noPointersDown(): Boolean = synchronized(lock) {
        if (pointerCount > 0) {
            pointerCount = cleanAndCountLocked()
            return@synchronized trackedPointers.none { !it.isUp }
        }
        true
    }

    fun cancelTouches() {
        val spec = synchronized(lock) {
            if (trackedPointers.isEmpty()) return
            val source = if (trackedPointers.firstOrNull()?.toolType == MotionEvent.TOOL_TYPE_MOUSE) {
                InputDevice.SOURCE_MOUSE
            } else {
                InputDevice.SOURCE_TOUCHSCREEN
            }
            val snapshot = snapshotPointersLocked()
            pointersState.clear()
            trackedPointers.clear()
            pointerCount = 0
            MotionEventSpec(
                downTime = lastTouchDown,
                eventTime = uptimeClock(),
                action = MotionEvent.ACTION_CANCEL,
                pointers = snapshot,
                buttonState = 0,
                source = source,
            )
        }
        dispatcher.dispatch(spec)
    }

    fun injectTouch(actionIn: Int, pointerId: Int, pressure: Float, x: Float, y: Float) {
        val spec = synchronized(lock) {
            var action = actionIn
            val now = uptimeClock()
            val pointerIndex = pointersState.getPointerIndex(pointerId.toLong())
            if (pointerIndex == -1) {
                XtLogger.error(TAG, "Too many pointers for virtual-display touch event")
                return
            }
            val scrcpyPointer = pointersState[pointerIndex]
            scrcpyPointer.point = Point(x, y)
            scrcpyPointer.pressure = pressure

            val tracked = getOrAddTrackedLocked(pointerId.toLong(), scrcpyPointer.localId)
            tracked.toolType = MotionEvent.TOOL_TYPE_FINGER
            tracked.x = x
            tracked.y = y
            tracked.pressure = pressure

            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_HOVER_MOVE) {
                scrcpyPointer.isUp = true
                tracked.isUp = true
            } else if (action == MotionEvent.ACTION_DOWN) {
                scrcpyPointer.isUp = false
                tracked.isUp = false
            }

            val snapshot = snapshotPointersLocked()
            pointerCount = cleanAndCountLocked()

            if (snapshot.size == 1) {
                if (action == MotionEvent.ACTION_DOWN) {
                    lastTouchDown = now
                }
            } else {
                if (action == MotionEvent.ACTION_UP) {
                    action = MotionEvent.ACTION_POINTER_UP or
                        (pointerIndex shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
                } else if (action == MotionEvent.ACTION_DOWN) {
                    action = MotionEvent.ACTION_POINTER_DOWN or
                        (pointerIndex shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
                }
            }

            MotionEventSpec(
                downTime = lastTouchDown,
                eventTime = now,
                action = action,
                pointers = snapshot,
                buttonState = 0,
                source = InputDevice.SOURCE_TOUCHSCREEN,
            )
        }
        dispatcher.dispatch(spec)
    }

    fun injectMouseClick(
        pointerId: Long,
        x: Float,
        y: Float,
        pressed: Boolean,
        actionButton: Int,
    ) {
        val specs = synchronized(lock) {
            val now = uptimeClock()
            val pressure = 1.0f
            var action = if (pressed) MotionEvent.ACTION_DOWN else MotionEvent.ACTION_UP
            var buttons = if (pressed) actionButton else 0

            val pointerIndex = pointersState.getPointerIndex(pointerId)
            if (pointerIndex == -1) {
                XtLogger.error(TAG, "Too many pointers for virtual-display mouse click")
                return
            }
            val scrcpyPointer = pointersState[pointerIndex]
            scrcpyPointer.point = Point(x, y)
            scrcpyPointer.pressure = pressure

            val tracked = getOrAddTrackedLocked(pointerId, scrcpyPointer.localId)
            tracked.x = x
            tracked.y = y
            tracked.pressure = pressure

            val source: Int
            if (pointerId == MouseEventHandler.pointerId.toLong()) {
                tracked.toolType = MotionEvent.TOOL_TYPE_MOUSE
                source = InputDevice.SOURCE_MOUSE
                val up = buttons == 0
                scrcpyPointer.isUp = up
                tracked.isUp = up
            } else {
                tracked.toolType = MotionEvent.TOOL_TYPE_FINGER
                source = InputDevice.SOURCE_TOUCHSCREEN
                buttons = 0
                val up = action == MotionEvent.ACTION_UP
                scrcpyPointer.isUp = up
                tracked.isUp = up
            }

            val snapshot = snapshotPointersLocked()
            pointerCount = cleanAndCountLocked()

            if (snapshot.size == 1) {
                if (action == MotionEvent.ACTION_DOWN) {
                    lastTouchDown = now
                }
            } else {
                if (action == MotionEvent.ACTION_UP) {
                    action = MotionEvent.ACTION_POINTER_UP or
                        (pointerIndex shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
                } else if (action == MotionEvent.ACTION_DOWN) {
                    action = MotionEvent.ACTION_POINTER_DOWN or
                        (pointerIndex shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
                }
            }

            if (source == InputDevice.SOURCE_MOUSE && action == MotionEvent.ACTION_DOWN) {
                listOf(
                    MotionEventSpec(lastTouchDown, now, MotionEvent.ACTION_DOWN, snapshot, buttons, source),
                    MotionEventSpec(
                        lastTouchDown,
                        now,
                        MotionEvent.ACTION_BUTTON_PRESS,
                        snapshot,
                        buttons,
                        source,
                        actionButton = actionButton,
                    ),
                )
            } else if (source == InputDevice.SOURCE_MOUSE && action == MotionEvent.ACTION_UP) {
                listOf(
                    MotionEventSpec(
                        lastTouchDown,
                        now,
                        MotionEvent.ACTION_BUTTON_RELEASE,
                        snapshot,
                        buttons,
                        source,
                        actionButton = actionButton,
                    ),
                    MotionEventSpec(lastTouchDown, now, MotionEvent.ACTION_UP, snapshot, buttons, source),
                )
            } else {
                listOf(MotionEventSpec(lastTouchDown, now, action, snapshot, buttons, source))
            }
        }
        specs.forEach { dispatcher.dispatch(it) }
    }

    @Synchronized
    fun onScrollEvent(x: Float, y: Float, value: Float) {
        val worker = scrollThread ?: SmoothScrollThread().also { scrollThread = it }
        worker.onScrollEvent(x, y, value)
    }

    @Synchronized
    fun cancelScroll() {
        scrollThread?.close()
        scrollThread = null
    }

    fun injectScrollStep(x: Float, y: Float, value: Float) {
        val downTime = synchronized(lock) { lastTouchDown }
        dispatcher.dispatch(
            MotionEventSpec(
                downTime = downTime,
                eventTime = uptimeClock(),
                action = MotionEvent.ACTION_SCROLL,
                pointers = listOf(PointerSpec(0, MotionEvent.TOOL_TYPE_MOUSE, x, y, 0f)),
                buttonState = 0,
                source = InputDevice.SOURCE_MOUSE,
                verticalScroll = value,
            )
        )
    }

    private fun getOrAddTrackedLocked(id: Long, localId: Int): TrackedPointer {
        val existing = trackedPointers.firstOrNull { it.id == id }
        if (existing != null) return existing
        return TrackedPointer(id, localId).also { trackedPointers.add(it) }
    }

    private fun snapshotPointersLocked(): List<PointerSpec> =
        trackedPointers.map { p -> PointerSpec(p.localId, p.toolType, p.x, p.y, p.pressure) }

    private fun cleanAndCountLocked(): Int {
        val count = trackedPointers.size
        // Keep PointersState internal cleanup in sync with trackedPointers.
        val dummyProps = Array<MotionEvent.PointerProperties?>(PointersState.MAX_POINTERS) {
            MotionEvent.PointerProperties()
        }
        val dummyCoords = Array<MotionEvent.PointerCoords?>(PointersState.MAX_POINTERS) {
            MotionEvent.PointerCoords()
        }
        pointersState.update(dummyProps, dummyCoords)
        trackedPointers.removeAll { it.isUp }
        return count
    }

    private class ScrollEvent {
        var x = 0f
        var y = 0f
        var value = 0f
    }

    private inner class SmoothScrollThread : HandlerThread("xtmapper-vd-scroll") {
        private val event = ScrollEvent()
        private val handler: Handler
        private var active = false
        private var value = 0f
        private var delayMs = 50L
        private var closed = false

        init {
            start()
            handler = Handler(looper)
        }

        @Synchronized
        fun onScrollEvent(x: Float, y: Float, value: Float) {
            if (closed) return
            event.x = x
            event.y = y
            this.value += value
            if (!active && this.value != 0f) {
                active = true
                if (!handler.post(::scroll)) {
                    active = false
                }
            }
        }

        @Synchronized
        fun close() {
            closed = true
            value = 0f
            active = false
            quit()
            interrupt()
        }

        private fun scroll() {
            try {
                while (true) {
                    val sleepMs: Long
                    val unit: Float
                    synchronized(this) {
                        if (closed || value == 0f) {
                            active = false
                            delayMs = 50L
                            return
                        }
                        val remainingBefore = value
                        unit = if (remainingBefore > 0f) 0.02f else -0.02f
                        value = if (abs(remainingBefore) <= abs(unit)) 0f else remainingBefore - unit
                        sleepMs = delayMs
                    }
                    sleep(sleepMs)
                    synchronized(this) {
                        if (closed) {
                            active = false
                            delayMs = 50L
                            return
                        }
                        var step = unit
                        val remaining = abs(value)
                        when {
                            remaining > 4 -> {
                                delayMs = 1L
                                step *= remaining - 1
                            }
                            remaining > 2.5 -> {
                                delayMs = 1L
                                step *= 2
                            }
                            remaining > 1.5 -> delayMs = 1L
                            remaining > 0.9 -> delayMs = 3L
                            remaining > 0.4 -> delayMs = 6L
                            remaining > 0.1 -> delayMs = 10L
                        }
                        injectScrollStep(event.x, event.y, step)
                    }
                }
            } catch (_: InterruptedException) {
                synchronized(this) {
                    active = false
                    delayMs = 50L
                }
            }
        }
    }

    class AndroidMotionEventDispatcher(
        private val eventSink: (MotionEvent) -> Unit,
    ) : MotionEventDispatcher {

        private val bufferLock = Any()
        private val props = Array(PointersState.MAX_POINTERS) { MotionEvent.PointerProperties() }
        private val coords = Array(PointersState.MAX_POINTERS) { MotionEvent.PointerCoords() }

        override fun dispatch(spec: MotionEventSpec) {
            val count = spec.pointers.size.coerceAtMost(PointersState.MAX_POINTERS)
            if (count <= 0) return
            val event = synchronized(bufferLock) {
                for (i in 0 until count) {
                    val p = spec.pointers[i]
                    props[i].clear()
                    props[i].id = p.id
                    props[i].toolType = p.toolType
                    coords[i].clear()
                    coords[i].x = p.x
                    coords[i].y = p.y
                    coords[i].pressure = p.pressure
                    coords[i].size = 0f
                    coords[i].orientation = 0f
                    if (spec.action == MotionEvent.ACTION_SCROLL && i == 0) {
                        coords[i].setAxisValue(MotionEvent.AXIS_VSCROLL, spec.verticalScroll)
                    }
                }
                MotionEvent.obtain(
                    spec.downTime,
                    spec.eventTime,
                    spec.action,
                    count,
                    props,
                    coords,
                    0,
                    spec.buttonState,
                    1f,
                    1f,
                    0,
                    0,
                    spec.source,
                    0,
                )
            } ?: return
            try {
                if (spec.actionButton != 0) {
                    runCatching { setActionButtonMethod?.invoke(event, spec.actionButton) }
                }
                eventSink(event)
            } finally {
                event.recycle()
            }
        }

        private companion object {
            private val setActionButtonMethod: Method? = runCatching {
                MotionEvent::class.java.getDeclaredMethod("setActionButton", Int::class.javaPrimitiveType).apply {
                    isAccessible = true
                }
            }.getOrNull()
        }
    }

    companion object {
        private const val TAG = "xtmapper-vd-input"
    }
}
