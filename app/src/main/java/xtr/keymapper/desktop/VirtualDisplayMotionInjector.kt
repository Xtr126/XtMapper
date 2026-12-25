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
    private var mouseButtonState: Int = 0
    private var mouseDownTime: Long = 0L
    private var mouseX: Float = 0f
    private var mouseY: Float = 0f

    @Volatile
    private var scrollThread: SmoothScrollThread? = null

    fun noPointersDown(): Boolean = synchronized(lock) { noPointersDownLocked() }

    private fun noPointersDownLocked(): Boolean {
        val touchDown = if (pointerCount > 0) {
            pointerCount = cleanAndCountLocked()
            trackedPointers.any { !it.isUp }
        } else {
            false
        }
        return !touchDown && mouseButtonState == 0
    }

    fun cancelTouches() {
        synchronized(lock) {
            val now = uptimeClock()
            val specs = ArrayList<MotionEventSpec>(2)
            if (trackedPointers.isNotEmpty()) {
                val snapshot = snapshotPointersLocked()
                pointersState.clear()
                trackedPointers.clear()
                pointerCount = 0
                specs.add(
                    MotionEventSpec(
                        downTime = lastTouchDown,
                        eventTime = now,
                        action = MotionEvent.ACTION_CANCEL,
                        pointers = snapshot,
                        buttonState = 0,
                        source = InputDevice.SOURCE_TOUCHSCREEN,
                    )
                )
            }
            if (mouseButtonState != 0) {
                val mouseSnapshot = listOf(PointerSpec(0, MotionEvent.TOOL_TYPE_MOUSE, mouseX, mouseY, 1.0f))
                mouseButtonState = 0
                specs.add(
                    MotionEventSpec(
                        downTime = mouseDownTime,
                        eventTime = now,
                        action = MotionEvent.ACTION_CANCEL,
                        pointers = mouseSnapshot,
                        buttonState = 0,
                        source = InputDevice.SOURCE_MOUSE,
                    )
                )
            }
            specs.forEach { dispatcher.dispatch(it) }
        }
    }

    fun cancelMouse() {
        synchronized(lock) {
            if (mouseButtonState == 0) return
            val now = uptimeClock()
            val mouseSnapshot = listOf(PointerSpec(0, MotionEvent.TOOL_TYPE_MOUSE, mouseX, mouseY, 1.0f))
            mouseButtonState = 0
            dispatcher.dispatch(
                MotionEventSpec(
                    downTime = mouseDownTime,
                    eventTime = now,
                    action = MotionEvent.ACTION_CANCEL,
                    pointers = mouseSnapshot,
                    buttonState = 0,
                    source = InputDevice.SOURCE_MOUSE,
                )
            )
        }
    }

    fun releaseTouchPointers(pointerIds: Collection<Int>) {
        if (pointerIds.isEmpty()) return
        synchronized(lock) {
            for (pointerId in pointerIds) {
                val tracked = trackedPointers.firstOrNull { it.id == pointerId.toLong() && !it.isUp }
                    ?: continue
                val spec = buildTouchSpecLocked(
                    MotionEvent.ACTION_UP,
                    tracked.id,
                    0f,
                    tracked.x,
                    tracked.y,
                ) ?: continue
                dispatcher.dispatch(spec)
            }
        }
    }

    fun injectTouch(actionIn: Int, pointerId: Int, pressure: Float, x: Float, y: Float): Boolean {
        synchronized(lock) {
            val spec = buildTouchSpecLocked(actionIn, pointerId.toLong(), pressure, x, y) ?: return false
            dispatcher.dispatch(spec)
            return true
        }
    }

    fun injectMouseClick(
        pointerId: Long,
        x: Float,
        y: Float,
        pressed: Boolean,
        actionButton: Int,
    ) {
        synchronized(lock) {
            if (pointerId == MouseEventHandler.pointerId.toLong()) {
                if (actionButton == 0) return
                val prevButtons = mouseButtonState
                val newButtons = if (pressed) prevButtons or actionButton else prevButtons and actionButton.inv()
                if (newButtons == prevButtons) return

                val now = uptimeClock()
                mouseButtonState = newButtons
                mouseX = x
                mouseY = y
                val pointer = listOf(PointerSpec(0, MotionEvent.TOOL_TYPE_MOUSE, x, y, 1.0f))
                val specs = if (pressed) {
                    if (prevButtons == 0) {
                        mouseDownTime = now
                        listOf(
                            MotionEventSpec(
                                mouseDownTime,
                                now,
                                MotionEvent.ACTION_DOWN,
                                pointer,
                                newButtons,
                                InputDevice.SOURCE_MOUSE,
                            ),
                            MotionEventSpec(
                                mouseDownTime,
                                now,
                                MotionEvent.ACTION_BUTTON_PRESS,
                                pointer,
                                newButtons,
                                InputDevice.SOURCE_MOUSE,
                                actionButton = actionButton,
                            ),
                        )
                    } else {
                        listOf(
                            MotionEventSpec(
                                mouseDownTime,
                                now,
                                MotionEvent.ACTION_BUTTON_PRESS,
                                pointer,
                                newButtons,
                                InputDevice.SOURCE_MOUSE,
                                actionButton = actionButton,
                            ),
                        )
                    }
                } else {
                    if (newButtons == 0) {
                        listOf(
                            MotionEventSpec(
                                mouseDownTime,
                                now,
                                MotionEvent.ACTION_BUTTON_RELEASE,
                                pointer,
                                newButtons,
                                InputDevice.SOURCE_MOUSE,
                                actionButton = actionButton,
                            ),
                            MotionEventSpec(
                                mouseDownTime,
                                now,
                                MotionEvent.ACTION_UP,
                                pointer,
                                newButtons,
                                InputDevice.SOURCE_MOUSE,
                            ),
                        )
                    } else {
                        listOf(
                            MotionEventSpec(
                                mouseDownTime,
                                now,
                                MotionEvent.ACTION_BUTTON_RELEASE,
                                pointer,
                                newButtons,
                                InputDevice.SOURCE_MOUSE,
                                actionButton = actionButton,
                            ),
                        )
                    }
                }
                specs.forEach { dispatcher.dispatch(it) }
            } else {
                val action = if (pressed) MotionEvent.ACTION_DOWN else MotionEvent.ACTION_UP
                val spec = buildTouchSpecLocked(action, pointerId, 1.0f, x, y) ?: return
                dispatcher.dispatch(spec)
            }
        }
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
        val downTime = synchronized(lock) { mouseDownTime }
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

    private fun buildTouchSpecLocked(
        actionIn: Int,
        pointerId: Long,
        pressure: Float,
        x: Float,
        y: Float,
    ): MotionEventSpec? {
        var action = actionIn
        val now = uptimeClock()
        if (action == MotionEvent.ACTION_HOVER_MOVE) {
            if (!noPointersDownLocked()) return null
            return MotionEventSpec(
                downTime = lastTouchDown,
                eventTime = now,
                action = MotionEvent.ACTION_HOVER_MOVE,
                pointers = listOf(PointerSpec(0, MotionEvent.TOOL_TYPE_FINGER, x, y, pressure)),
                buttonState = 0,
                source = InputDevice.SOURCE_TOUCHSCREEN,
            )
        }

        val pointerIndex = if (action == MotionEvent.ACTION_DOWN) {
            if (trackedPointers.any { it.id == pointerId && !it.isUp }) {
                return null
            }
            pointersState.getPointerIndex(pointerId).also { index ->
                if (index == -1) {
                    XtLogger.error(TAG, "Too many pointers for virtual-display touch event")
                    return null
                }
            }
        } else {
            trackedPointers.indexOfFirst { it.id == pointerId }.also { index ->
                if (index == -1) return null
            }
        }
        val scrcpyPointer = pointersState[pointerIndex]
        scrcpyPointer.point = Point(x, y)
        scrcpyPointer.pressure = pressure

        val tracked = getOrAddTrackedLocked(pointerId, scrcpyPointer.localId)
        tracked.toolType = MotionEvent.TOOL_TYPE_FINGER
        tracked.x = x
        tracked.y = y
        tracked.pressure = pressure

        if (action == MotionEvent.ACTION_UP) {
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

        return MotionEventSpec(
            downTime = lastTouchDown,
            eventTime = now,
            action = action,
            pointers = snapshot,
            buttonState = 0,
            source = InputDevice.SOURCE_TOUCHSCREEN,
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
