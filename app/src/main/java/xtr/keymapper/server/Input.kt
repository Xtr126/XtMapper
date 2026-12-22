package xtr.keymapper.server

import android.hardware.input.InputManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.view.InputDevice
import android.view.InputEvent
import android.view.MotionEvent
import com.genymobile.scrcpy.Point
import com.genymobile.scrcpy.Pointer
import com.genymobile.scrcpy.PointersState
import xtr.keymapper.log.XtLogger
import xtr.keymapper.server.event.MouseEventHandler
import java.lang.reflect.Method

class Input internal constructor(
    private val displayId: Int,
    private val uptimeClock: () -> Long = SystemClock::uptimeMillis,
    private val touchDispatcher: ((
        downTime: Long,
        eventTime: Long,
        action: Int,
        pointerCount: Int,
        props: Array<MotionEvent.PointerProperties?>,
        coords: Array<MotionEvent.PointerCoords?>,
        buttonState: Int,
        source: Int,
        actionButton: Int?,
    ) -> Unit)? = null,
) {
    constructor(displayId: Int) : this(displayId, SystemClock::uptimeMillis, null)

    private val touchLock = Any()
    private val scrollLock = Any()
    private val pointersState = PointersState()
    private val pointerProperties = arrayOfNulls<MotionEvent.PointerProperties>(PointersState.MAX_POINTERS)
    private val pointerCoords = arrayOfNulls<MotionEvent.PointerCoords>(PointersState.MAX_POINTERS)
    private val scrollPointerProperties = arrayOfNulls<MotionEvent.PointerProperties>(1)
    private val scrollPointerCoords = arrayOfNulls<MotionEvent.PointerCoords>(1)

    @Volatile
    private var lastTouchDown: Long = 0

    @Volatile
    private var pressedMouseButtons = 0

    private var mScrollThread: SmoothScrollThread? = null

    private fun initPointers() {
        for (i in 0 until PointersState.MAX_POINTERS) {
            val props = MotionEvent.PointerProperties()
            props.toolType = MotionEvent.TOOL_TYPE_FINGER

            val coords = MotionEvent.PointerCoords()
            coords.orientation = 0f
            coords.size = 0f

            pointerProperties[i] = props
            pointerCoords[i] = coords
        }

        scrollPointerProperties[0] = MotionEvent.PointerProperties().apply {
            id = 0
            toolType = MotionEvent.TOOL_TYPE_MOUSE
        }
        scrollPointerCoords[0] = MotionEvent.PointerCoords().apply {
            orientation = 0f
            size = 0f
        }
    }

    fun noPointersDown(): Boolean = synchronized(touchLock) {
        !pointersState.hasActivePointers()
    }

    fun injectHoverIfIdle(pointerId: Int, x: Float, y: Float) {
        synchronized(touchLock) {
            if (pointersState.hasActivePointers()) return
            injectTouchLocked(MotionEvent.ACTION_HOVER_MOVE, pointerId, 1.0f, x, y)
        }
    }

    init {
        initPointers()
    }

    internal fun cancelTouches() {
        synchronized(touchLock) {
            val count = pointersState.update(pointerProperties, pointerCoords)
            if (count == 0) {
                pressedMouseButtons = 0
                return
            }
            val source = if (pointerProperties[0]?.toolType == MotionEvent.TOOL_TYPE_MOUSE) {
                InputDevice.SOURCE_MOUSE
            } else {
                InputDevice.SOURCE_TOUCHSCREEN
            }
            try {
                dispatchMotionEvent(
                    downTime = lastTouchDown,
                    eventTime = uptimeClock(),
                    action = MotionEvent.ACTION_CANCEL,
                    pointerCount = count,
                    props = pointerProperties,
                    coords = pointerCoords,
                    buttonState = 0,
                    source = source,
                )
            } finally {
                pointersState.clear()
                pressedMouseButtons = 0
            }
        }
    }

    fun injectTouch(actionIn: Int, pointerId: Int, pressure: Float, x: Float, y: Float): Boolean {
        synchronized(touchLock) {
            return injectTouchLocked(actionIn, pointerId, pressure, x, y)
        }
    }

    private fun injectTouchLocked(actionIn: Int, pointerId: Int, pressure: Float, x: Float, y: Float): Boolean {
        var action = actionIn
        val now = uptimeClock()
        val id = pointerId.toLong()
        val existingIndex = pointersState.findPointerIndex(id)

        when (action) {
            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_MOVE -> {
                if (existingIndex == -1) return false
            }
            MotionEvent.ACTION_HOVER_MOVE -> {
                if (pointersState.hasActivePointers()) return false
            }
            MotionEvent.ACTION_DOWN -> {
                if (existingIndex != -1) {
                    action = MotionEvent.ACTION_MOVE
                }
            }
        }

        val pointerIndex = if (existingIndex != -1) {
            existingIndex
        } else {
            pointersState.getPointerIndex(id)
        }
        if (pointerIndex == -1) {
            XtLogger.error(RemoteService.TAG, "Too many pointers for touch event")
            return false
        }

        val pointer = pointersState[pointerIndex]
        pointer.point = Point(x, y)
        pointer.pressure = pressure
        pointer.toolType = MotionEvent.TOOL_TYPE_FINGER
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_HOVER_MOVE) {
            pointer.isUp = true
        } else if (action == MotionEvent.ACTION_DOWN) {
            pointer.isUp = false
        }

        val count = pointersState.update(pointerProperties, pointerCoords)

        if (count == 1) {
            if (action == MotionEvent.ACTION_DOWN) {
                lastTouchDown = now
            }
        } else {
            // secondary pointers must use ACTION_POINTER_* ORed with the pointerIndex
            if (action == MotionEvent.ACTION_POINTER_UP || action == MotionEvent.ACTION_UP) {
                if (action == MotionEvent.ACTION_UP) {
                    action = MotionEvent.ACTION_POINTER_UP or
                        (pointerIndex shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
                }
            } else if (action == MotionEvent.ACTION_DOWN) {
                action = MotionEvent.ACTION_POINTER_DOWN or
                    (pointerIndex shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
            }
        }

        dispatchMotionEvent(
            downTime = lastTouchDown,
            eventTime = now,
            action = action,
            pointerCount = count,
            props = pointerProperties,
            coords = pointerCoords,
            buttonState = 0,
            source = InputDevice.SOURCE_TOUCHSCREEN,
        )
        return true
    }

    internal fun injectMouseClick(pointerId: Long, x: Float, y: Float, pressed: Boolean, actionButton: Int) {
        synchronized(touchLock) {
            val now = uptimeClock()
            val existingIndex = pointersState.findPointerIndex(pointerId)
            if (!pressed && existingIndex == -1) {
                if (pointerId == MouseEventHandler.pointerId.toLong()) {
                    pressedMouseButtons = pressedMouseButtons and actionButton.inv()
                }
                return
            }

            val pointerIndex = if (existingIndex != -1) {
                existingIndex
            } else {
                pointersState.getPointerIndex(pointerId)
            }
            if (pointerIndex == -1) {
                XtLogger.error(RemoteService.TAG, "Too many pointers for touch event")
                return
            }

            val pointer = pointersState[pointerIndex]
            val source: Int
            val buttons: Int
            if (pointerId == MouseEventHandler.pointerId.toLong()) {
                // real mouse event, or event incompatible with a finger
                pointer.toolType = MotionEvent.TOOL_TYPE_MOUSE
                source = InputDevice.SOURCE_MOUSE
                if (pressed) {
                    pressedMouseButtons = pressedMouseButtons or actionButton
                } else {
                    pressedMouseButtons = pressedMouseButtons and actionButton.inv()
                }
                buttons = pressedMouseButtons
            } else {
                // POINTER_ID_GENERIC_FINGER, POINTER_ID_VIRTUAL_FINGER or real touch from device
                source = InputDevice.SOURCE_TOUCHSCREEN
                buttons = 0
            }

            val pressure = 1.0f
            var action = when {
                source == InputDevice.SOURCE_MOUSE && pressed && existingIndex != -1 -> MotionEvent.ACTION_BUTTON_PRESS
                source == InputDevice.SOURCE_MOUSE && !pressed && pressedMouseButtons != 0 -> MotionEvent.ACTION_BUTTON_RELEASE
                pressed -> MotionEvent.ACTION_DOWN
                else -> MotionEvent.ACTION_UP
            }

            pointer.point = Point(x, y)
            pointer.pressure = pressure
            if (source == InputDevice.SOURCE_MOUSE) {
                pointer.isUp = pressedMouseButtons == 0
            } else {
                pointer.toolType = MotionEvent.TOOL_TYPE_FINGER
                pointer.isUp = action == MotionEvent.ACTION_UP
            }

            val count = pointersState.update(pointerProperties, pointerCoords)
            if (count == 1) {
                if (action == MotionEvent.ACTION_DOWN) {
                    lastTouchDown = now
                }
            } else {
                // secondary pointers must use ACTION_POINTER_* ORed with the pointerIndex
                if (action == MotionEvent.ACTION_UP) {
                    action = MotionEvent.ACTION_POINTER_UP or (pointerIndex shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
                } else if (action == MotionEvent.ACTION_DOWN) {
                    action = MotionEvent.ACTION_POINTER_DOWN or (pointerIndex shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
                }
            }

            /* If the input device is a mouse (on API >= 23):
             *   - the first button pressed must first generate ACTION_DOWN;
             *   - all button pressed (including the first one) must generate ACTION_BUTTON_PRESS;
             *   - all button released (including the last one) must generate ACTION_BUTTON_RELEASE;
             *   - the last button released must in addition generate ACTION_UP.
             *
             * Otherwise, Chrome does not work properly: <https://github.com/Genymobile/scrcpy/issues/3635>
             */
            if (source == InputDevice.SOURCE_MOUSE) {
                if (action == MotionEvent.ACTION_DOWN) {
                    dispatchMotionEvent(
                        downTime = lastTouchDown,
                        eventTime = now,
                        action = MotionEvent.ACTION_DOWN,
                        pointerCount = count,
                        props = pointerProperties,
                        coords = pointerCoords,
                        buttonState = buttons,
                        source = source,
                    )
                    dispatchMotionEvent(
                        downTime = lastTouchDown,
                        eventTime = now,
                        action = MotionEvent.ACTION_BUTTON_PRESS,
                        pointerCount = count,
                        props = pointerProperties,
                        coords = pointerCoords,
                        buttonState = buttons,
                        source = source,
                        actionButton = actionButton,
                    )
                    return
                }

                if (pressed && existingIndex != -1) {
                    dispatchMotionEvent(
                        downTime = lastTouchDown,
                        eventTime = now,
                        action = MotionEvent.ACTION_BUTTON_PRESS,
                        pointerCount = count,
                        props = pointerProperties,
                        coords = pointerCoords,
                        buttonState = buttons,
                        source = source,
                        actionButton = actionButton,
                    )
                    return
                }

                if (action == MotionEvent.ACTION_UP) {
                    dispatchMotionEvent(
                        downTime = lastTouchDown,
                        eventTime = now,
                        action = MotionEvent.ACTION_BUTTON_RELEASE,
                        pointerCount = count,
                        props = pointerProperties,
                        coords = pointerCoords,
                        buttonState = buttons,
                        source = source,
                        actionButton = actionButton,
                    )
                    dispatchMotionEvent(
                        downTime = lastTouchDown,
                        eventTime = now,
                        action = MotionEvent.ACTION_UP,
                        pointerCount = count,
                        props = pointerProperties,
                        coords = pointerCoords,
                        buttonState = buttons,
                        source = source,
                    )
                    return
                }
            }

            dispatchMotionEvent(
                downTime = lastTouchDown,
                eventTime = now,
                action = action,
                pointerCount = count,
                props = pointerProperties,
                coords = pointerCoords,
                buttonState = buttons,
                source = source,
                actionButton = if (action == MotionEvent.ACTION_BUTTON_RELEASE) actionButton else null,
            )
        }
    }

    @Synchronized
    fun onScrollEvent(x: Float, y: Float, value: Float) {
        val worker = mScrollThread ?: SmoothScrollThread().also { mScrollThread = it }
        worker.onScrollEvent(x, y, value)
    }

    @Synchronized
    internal fun cancelScroll() {
        mScrollThread?.close()
        mScrollThread = null
    }

    internal fun dispatchScrollForTest(x: Float, y: Float, value: Float) {
        injectScroll(ScrollEvent().apply {
            this.x = x
            this.y = y
        }, value)
    }

    private fun injectScroll(event: ScrollEvent, value: Float) {
        synchronized(scrollLock) {
            val now = uptimeClock()

            val props = scrollPointerProperties[0]!!
            props.id = 0
            props.toolType = MotionEvent.TOOL_TYPE_MOUSE

            val coords = scrollPointerCoords[0]!!
            coords.x = event.x
            coords.y = event.y
            coords.setAxisValue(MotionEvent.AXIS_VSCROLL, value)

            dispatchMotionEvent(
                downTime = lastTouchDown,
                eventTime = now,
                action = MotionEvent.ACTION_SCROLL,
                pointerCount = 1,
                props = scrollPointerProperties,
                coords = scrollPointerCoords,
                buttonState = 0,
                source = InputDevice.SOURCE_MOUSE,
            )
        }
    }

    private fun dispatchMotionEvent(
        downTime: Long,
        eventTime: Long,
        action: Int,
        pointerCount: Int,
        props: Array<MotionEvent.PointerProperties?>,
        coords: Array<MotionEvent.PointerCoords?>,
        buttonState: Int,
        source: Int,
        actionButton: Int? = null,
    ) {
        val dispatcher = touchDispatcher
        if (dispatcher != null) {
            dispatcher.invoke(
                downTime,
                eventTime,
                action,
                pointerCount,
                props,
                coords,
                buttonState,
                source,
                actionButton,
            )
            return
        }

        val motionEvent = MotionEvent.obtain(
            downTime,
            eventTime,
            action,
            pointerCount,
            props,
            coords,
            0,
            buttonState,
            1f,
            1f,
            0,
            0,
            source,
            0,
        ) ?: return
        try {
            if (actionButton != null) {
                try {
                    setActionButtonMethod?.invoke(motionEvent, actionButton)
                } catch (e: Exception) {
                    XtLogger.error(RemoteService.TAG, "Input operation failed", e)
                }
            }
            injectInputEvent(motionEvent)
        } finally {
            motionEvent.recycle()
        }
    }

    private fun injectInputEvent(motionEvent: MotionEvent) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && setDisplayIdMethod != null) {
                setDisplayIdMethod!!.invoke(motionEvent, displayId)
            }
            injectInputEventMethod!!.invoke(inputManager, motionEvent, displayId)
        } catch (e: Exception) {
            XtLogger.error(RemoteService.TAG, "Input operation failed", e)
        }
    }

    private class ScrollEvent {
        var x = 0f
        var y = 0f
        var value = 0f
    }

    private inner class SmoothScrollThread : HandlerThread("xtmapper-scroll") {
        private val event = ScrollEvent()
        var active = false
        var value = 0f
        var DELAY_MS = 50
        private val mHandler: Handler
        @Volatile
        private var closed = false

        init {
            start()
            mHandler = Handler(looper)
        }

        // HandlerThread.sleep was used before; Thread.sleep keeps identical behavior
        fun onScrollEvent(x: Float, y: Float, value: Float) {
            event.x = x
            event.y = y
            this.value += value
            if (!active) mHandler.post(this::scroll)
        }

        @Synchronized
        fun close() {
            closed = true
            quit()
            interrupt()
        }

        fun scroll() {
            active = true
            if (value > 0) {
                event.value = 0.02f
                while (!closed && value > 0) {
                    value -= event.value
                    next()
                }
            } else if (value < 0) {
                event.value = -0.02f
                while (!closed && value < 0) {
                    value -= event.value
                    next()
                }
            }
            active = false
            DELAY_MS = 50
        }

        private fun next() {
            try {
                sleep(DELAY_MS.toLong())
                var ivalue = event.value

                val avalue = kotlin.math.abs(value)

                if (avalue > 4) {
                    DELAY_MS = 1
                    ivalue *= avalue - 1
                } else if (avalue > 2.5) {
                    DELAY_MS = 1
                    ivalue *= 2
                } else if (avalue > 1.5) DELAY_MS = 1
                else if (avalue > 0.9) DELAY_MS = 3
                else if (avalue > 0.4) DELAY_MS = 6
                else if (avalue > 0.1) DELAY_MS = 10

                synchronized(this) {
                    if (!closed) injectScroll(event, ivalue)
                }
            } catch (e: InterruptedException) {
                if (!closed) XtLogger.error(RemoteService.TAG, "Input operation failed", e)
            }
        }
    }

    companion object {
        internal var injectInputEventMethod: Method? = null
        internal var inputManager: Any? = null
        internal var setDisplayIdMethod: Method? = null
        internal var setActionButtonMethod: Method? = null

        init {
            var methodName = "getInstance"
            val objArr = arrayOfNulls<Any>(0)
            try {
                val inputManagerClass: Class<*>
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    inputManagerClass = Class.forName("android.hardware.input.InputManagerGlobal")
                } else {
                    inputManagerClass = InputManager::class.java
                }

                inputManager = inputManagerClass.getDeclaredMethod(methodName)
                    .invoke(null, *objArr)
                //Make MotionEvent.obtain() method accessible
                methodName = "obtain"
                MotionEvent::class.java.getDeclaredMethod(methodName)
                    .isAccessible = true

                //Get the reference to injectInputEvent method
                methodName = "injectInputEvent"

                injectInputEventMethod = inputManagerClass.getMethod(methodName, InputEvent::class.java, Int::class.javaPrimitiveType)

                // Get the reference to setDisplayId method
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    methodName = "setDisplayId"
                    setDisplayIdMethod = MotionEvent::class.java.getDeclaredMethod(methodName, Int::class.javaPrimitiveType)
                    setDisplayIdMethod!!.isAccessible = true
                }
                setActionButtonMethod = MotionEvent::class.java.getDeclaredMethod("setActionButton", Int::class.javaPrimitiveType)
                setActionButtonMethod!!.isAccessible = true
            } catch (e: Exception) {
                XtLogger.error(RemoteService.TAG, "Input operation failed", e)
            }
        }
    }
}
