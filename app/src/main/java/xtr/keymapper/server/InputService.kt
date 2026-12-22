package xtr.keymapper.server

import android.os.Handler
import android.os.Looper
import android.os.RemoteException
import android.util.Log
import android.view.MotionEvent
import android.view.View
import xtr.keymapper.InputEventCodes
import xtr.keymapper.InputEventLabels
import xtr.keymapper.InputEventCodes.BTN_MIDDLE
import xtr.keymapper.InputEventCodes.BTN_MOUSE
import xtr.keymapper.InputEventCodes.BTN_RIGHT
import xtr.keymapper.InputEventCodes.REL_WHEEL
import xtr.keymapper.InputEventCodes.REL_X
import xtr.keymapper.InputEventCodes.REL_Y
import xtr.keymapper.IRemoteServiceCallback
import xtr.keymapper.keymap.KeymapConfig
import xtr.keymapper.keymap.KeymapProfile
import xtr.keymapper.log.XtLogger
import xtr.keymapper.server.event.KeyEventHandler
import xtr.keymapper.server.event.MouseEventHandler

internal interface MouseCursorNativeOps {
    fun init(service: InputService, width: Int, height: Int): Int
    fun setX(service: InputService, x: Int)
    fun setY(service: InputService, y: Int)
}

internal object RealMouseCursorNativeOps : MouseCursorNativeOps {
    override fun init(service: InputService, width: Int, height: Int): Int =
        service.initNativeMouseCursor(width, height)

    override fun setX(service: InputService, x: Int) {
        service.cursorSetX(x)
    }

    override fun setY(service: InputService, y: Int) {
        service.cursorSetY(y)
    }
}

class InputService internal constructor(
    profile: KeymapProfile,
    keymapConfig: KeymapConfig,
    private val mCallback: IRemoteServiceCallback,
    screenWidth: Int,
    screenHeight: Int,
    private val cursorView: View?,
    private val isWaylandClient: Boolean,
    displayId: Int,
    private val touchpadSessions: TouchpadSessionRegistry<InputService>,
    private val mouseCursorOps: MouseCursorNativeOps,
) : IInputInterface {

    @Throws(RemoteException::class)
    constructor(
        profile: KeymapProfile,
        keymapConfig: KeymapConfig,
        mCallback: IRemoteServiceCallback,
        screenWidth: Int,
        screenHeight: Int,
        cursorView: View?,
        isWaylandClient: Boolean,
        displayId: Int,
        touchpadSessions: TouchpadSessionRegistry<InputService>,
    ) : this(
        profile,
        keymapConfig,
        mCallback,
        screenWidth,
        screenHeight,
        cursorView,
        isWaylandClient,
        displayId,
        touchpadSessions,
        RealMouseCursorNativeOps,
    )

    override var keymapConfig: KeymapConfig = keymapConfig
    override var keymapProfile: KeymapProfile = profile
    override val mouseEventHandler: MouseEventHandler
    override val keyEventHandler: KeyEventHandler
    override val callback: IRemoteServiceCallback = mCallback
    private val input: Input
    private val touchpadInputMode: Int
    private val currentPointerMode: Int
    private val usesHostCursor = keymapConfig.usePhysicalWaylandShortcuts

    private val mHandler = Handler(Looper.getMainLooper())
    private var supportsAbsEvents = false
    private val waylandKeys = mutableMapOf<Int, String>()
    private val waylandButtons = mutableSetOf<Int>()
    internal var onWaylandPauseChanged: (() -> Unit)? = null

    internal var stopEvents = false
    val touchJitter = TouchJitter(keymapConfig.touchJitter, keymapConfig.touchJitterSpread)
    var keyListener: ((String) -> Unit)? = null
    var isKeyboardGrabbed: Boolean = false
        private set
    override var isKeyboardBlocked: Boolean = false
        private set

    init {
        profile.scale(screenWidth.toFloat(), screenHeight.toFloat())
        currentPointerMode = keymapConfig.pointerMode
        input = Input(displayId)

        if (CursorOverlayPolicy.usesOverlayCursor(currentPointerMode, usesHostCursor) && cursorView == null) {
            val message = "Server cursor unavailable; using client cursor overlay for pointerMode=$currentPointerMode"
            Log.i(RemoteService.TAG, message)
            XtLogger.info(RemoteService.TAG, message)
        }
        if (CursorOverlayPolicy.usesUinputCursor(currentPointerMode, usesHostCursor)) {
            mouseCursorOps.init(this, screenWidth, screenHeight)
            // Reduce visibility of system pointer
            mouseCursorOps.setX(this, 0)
            mouseCursorOps.setY(this, 0)
        }
        if (CursorOverlayPolicy.usesOverlayCursor(currentPointerMode, usesHostCursor)) {
            showCursor()
        }

        this.touchpadInputMode = if (isWaylandClient) KeymapConfig.TOUCHPAD_DISABLED else keymapConfig.touchpadInputMode


        mouseEventHandler = MouseEventHandler(this)
        mouseEventHandler.init(screenWidth, screenHeight)

        keyEventHandler = KeyEventHandler(this)
        keyEventHandler.init()
        touchJitter.setScreenDimensions(screenWidth, screenHeight)

        if (keymapConfig.isRootMode && keymapConfig.blockKeyboardInput && !isWaylandClient) {
            try {
                isKeyboardGrabbed = startKeyboardGrab()
                isKeyboardBlocked = isKeyboardGrabbed
            } catch (e: Exception) {
                XtLogger.error(RemoteService.TAG, "Failed to start keyboard grab", e)
            }
        }
    }

    override fun injectEvent(x: Float, y: Float, action: Int, pointerId: Int): Boolean {
        val target = touchJitter.wrapCoordinates(x, y, action, pointerId)
        return when (action) {
            UP -> input.injectTouch(MotionEvent.ACTION_UP, pointerId, 0.0f, target.x, target.y)
            DOWN -> input.injectTouch(MotionEvent.ACTION_DOWN, pointerId, 1.0f, target.x, target.y)
            MOVE -> input.injectTouch(MotionEvent.ACTION_MOVE, pointerId, 0.0f, target.x, target.y)
            else -> false
        }
    }

    override fun injectHoverEvent(x: Float, y: Float, pointerId: Int) {
        if (CursorOverlayPolicy.usesTouchHover(currentPointerMode)) {
            input.injectHoverIfIdle(pointerId, x, y)
        }
    }

    override fun injectRightClickEvent(x: Float, y: Float, pointerId: Int, pressed: Boolean) {
        input.injectMouseClick(pointerId.toLong(), x, y, pressed, MotionEvent.BUTTON_SECONDARY)
    }

    override fun injectMiddleClickEvent(x: Float, y: Float, pointerId: Int, pressed: Boolean) {
        input.injectMouseClick(pointerId.toLong(), x, y, pressed, MotionEvent.BUTTON_TERTIARY)
    }

    override fun injectScroll(x: Float, y: Float, value: Float) {
        input.onScrollEvent(x, y, value)
    }

    override fun pauseResumeKeymap() {
        stopEvents = !stopEvents
        onWaylandPauseChanged?.invoke()
        if (!isWaylandClient) {
            setMouseLock(!stopEvents)
            if (isKeyboardGrabbed) {
                setKeyboardGrabLock(!stopEvents && isKeyboardBlocked)
            }
        }
    }

    override fun toggleKeyboardBlock() {
        if (!keymapConfig.isRootMode || isWaylandClient) return
        if (!isKeyboardGrabbed) {
            try {
                isKeyboardGrabbed = startKeyboardGrab()
                if (!isKeyboardGrabbed) {
                    XtLogger.warn(RemoteService.TAG, "startKeyboardGrab returned false, no keyboard device grabbed")
                    return
                }
                isKeyboardBlocked = true
                setKeyboardGrabLock(!stopEvents)
            } catch (e: Exception) {
                XtLogger.error(RemoteService.TAG, "Failed to start keyboard grab", e)
                return
            }
        } else {
            isKeyboardBlocked = !isKeyboardBlocked
            setKeyboardGrabLock(isKeyboardBlocked && !stopEvents)
        }
        try {
            mCallback.alertKeyboardBlocked(isKeyboardBlocked && !stopEvents)
        } catch (e: RemoteException) {
            XtLogger.error(RemoteService.TAG, "Failed to send alertKeyboardBlocked", e)
        }
    }

    override fun moveCursorX(x: Int) {
        if (CursorOverlayPolicy.usesOverlayCursor(currentPointerMode, usesHostCursor)) {
            val view = cursorView
            if (view != null) {
                mHandler.post { view.x = x.toFloat() }
            } else {
                try {
                    mCallback.setCursorX(x)
                } catch (ignored: RemoteException) {
                }
            }
        }
        if (CursorOverlayPolicy.usesUinputCursor(currentPointerMode, usesHostCursor)) {
            // To avoid conflict with touch input when moving virtual pointer
            if (input.noPointersDown()) mouseCursorOps.setX(this, x)
        }
    }

    override fun moveCursorY(y: Int) {
        if (CursorOverlayPolicy.usesOverlayCursor(currentPointerMode, usesHostCursor)) {
            val view = cursorView
            if (view != null) {
                mHandler.post { view.y = y.toFloat() }
            } else {
                try {
                    mCallback.setCursorY(y)
                } catch (ignored: RemoteException) {
                }
            }
        }
        if (CursorOverlayPolicy.usesUinputCursor(currentPointerMode, usesHostCursor)) {
            // To avoid conflict with touch input when moving virtual pointer
            if (input.noPointersDown()) mouseCursorOps.setY(this, y)
        }
    }

    override fun hideCursor() {
        if (!CursorOverlayPolicy.usesOverlayCursor(currentPointerMode, usesHostCursor)) return
        val view = cursorView
        if (view != null) {
            mHandler.post { view.visibility = View.GONE }
        } else {
            try {
                mCallback.disablePointer()
            } catch (e: RemoteException) {
                throw RuntimeException(e)
            }
        }
    }

    override fun showCursor() {
        if (!CursorOverlayPolicy.usesOverlayCursor(currentPointerMode, usesHostCursor)) return
        val view = cursorView
        if (view != null) {
            mHandler.post { view.visibility = View.VISIBLE }
        } else {
            try {
                mCallback.enablePointer()
            } catch (e: RemoteException) {
                throw RuntimeException(e)
            }
        }
    }

    fun reloadKeymap() {
        try {
            val profile = mCallback.requestKeymapProfile()
            val config = mCallback.requestKeymapConfig()
            if (keymapConfig.usePhysicalWaylandShortcuts) {
                if (!profile.isNativeWaylandReady()) {
                    XtLogger.warn(RemoteService.TAG, "Wayland reload rejected an unverified physical-key profile")
                    return
                }
                releaseWaylandEvents()
                profile.waydroidShortcuts?.applyTo(config)
            }
            this.keymapProfile = profile
            this.keymapConfig = config
            this.stop()
            touchJitter.updateConfig(this.keymapConfig.touchJitter, this.keymapConfig.touchJitterSpread)
            touchJitter.clear()
            keyEventHandler.init()
            mouseEventHandler.init()
            if (keymapConfig.isRootMode && keymapConfig.blockKeyboardInput && !isWaylandClient) {
                try {
                    isKeyboardGrabbed = startKeyboardGrab()
                    isKeyboardBlocked = isKeyboardGrabbed
                    if (isKeyboardGrabbed) setKeyboardGrabLock(!stopEvents)
                } catch (e: Exception) {
                    XtLogger.error(RemoteService.TAG, "Failed to start keyboard grab", e)
                }
            }
        } catch (e: Exception) {
            XtLogger.error(RemoteService.TAG, "Keyboard/input operation failed", e)
        }
    }

    fun stop() {
        if (isKeyboardGrabbed) {
            try {
                stopKeyboardGrab()
            } catch (e: Exception) {
                XtLogger.error(RemoteService.TAG, "Failed to stop keyboard grab", e)
            }
            isKeyboardGrabbed = false
            isKeyboardBlocked = false
        }
        keyEventHandler.stop()
        mouseEventHandler.stop()
    }

    fun startTouchpad() {
        if (touchpadInputMode == KeymapConfig.TOUCHPAD_DISABLED) return
        when (val outcome = touchpadSessions.start(this, touchpadInputMode)) {
            TouchpadStartOutcome.Started -> Unit
            TouchpadStartOutcome.NoDevice ->
                XtLogger.info(RemoteService.TAG, "No touchpad devices found; continuing without touchpad")
            TouchpadStartOutcome.StartIncomplete ->
                XtLogger.error(RemoteService.TAG, "Touchpad start incomplete; native cleanup retained for retry")
            TouchpadStartOutcome.Blocked ->
                XtLogger.error(RemoteService.TAG, "Touchpad start blocked: another session owns the worker or cleanup is pending")
            is TouchpadStartOutcome.Failed ->
                XtLogger.error(
                    RemoteService.TAG,
                    "Touchpad start failed (mode=$touchpadInputMode code=${outcome.code}); continuing without touchpad"
                )
        }
    }

    fun stopTouchpad() {
        if (touchpadInputMode == KeymapConfig.TOUCHPAD_DISABLED) return
        when (touchpadSessions.stop(this)) {
            TouchpadStopOutcome.STOPPED -> Unit
            TouchpadStopOutcome.INCOMPLETE ->
                XtLogger.error(RemoteService.TAG, "Touchpad stop incomplete; native cleanup retained for retry")
        }
    }

    @Volatile
    private var mouseReaderOpened = false

    @Synchronized
    fun openMouseDevice(device: String): Int {
        if (mouseReaderOpened) {
            stopMouse()
            mouseReaderOpened = false
        }

        val fd = openDevice(device)
        mouseReaderOpened = fd >= 0
        return fd
    }

    @Synchronized
    fun stopMouseIfStarted() {
        if (!mouseReaderOpened) return
        try {
            stopMouse()
        } finally {
            mouseReaderOpened = false
        }
    }

    private external fun openDevice(device: String): Int
    private external fun stopMouse()

    // mouse cursor created with uinput in mouse_cursor.cpp
    external fun cursorSetX(x: Int)
    external fun cursorSetY(y: Int)
    private external fun initMouseCursor(width: Int, height: Int): Int
    external fun destroyUinputDev()

    internal fun initNativeMouseCursor(width: Int, height: Int): Int = initMouseCursor(width, height)

    external fun setMouseLock(lock: Boolean)

    // keyboard_grab.cpp
    external fun startKeyboardGrab(): Boolean
    external fun stopKeyboardGrab()
    external fun setKeyboardGrabLock(lock: Boolean)
    external fun grabKeyboardDevice(device: String): Boolean

    private external fun startTouchpadDirect(): Int
    private external fun stopTouchpadDirect(): Int

    private external fun startTouchpadRelative(): Int
    private external fun stopTouchpadRelative(): Int

    internal fun startNativeTouchpad(mode: Int): Int = when (mode) {
        KeymapConfig.TOUCHPAD_DIRECT -> startTouchpadDirect()
        KeymapConfig.TOUCHPAD_RELATIVE -> startTouchpadRelative()
        else -> error("unsupported touchpad mode $mode")
    }

    internal fun stopNativeTouchpad(): Int = when (touchpadInputMode) {
        KeymapConfig.TOUCHPAD_DIRECT -> stopTouchpadDirect()
        KeymapConfig.TOUCHPAD_RELATIVE -> stopTouchpadRelative()
        else -> TouchpadStopCodes.ALREADY_STOPPED
    }

    /*
     * Called from native code to send mouse event to client
     */
    fun sendMouseEvent(code: Int, value: Int) {
        if (!stopEvents) mouseEventHandler.handleEvent(code, value)
    }

    /*
     * Called from native code when keyboard is grabbed
     */
    fun sendKeyboardEvent(codeName: String, action: Int) {
        dispatchKeyboardEvent(codeName, action, capturedByWayland = false)
    }

    private fun dispatchKeyboardEvent(codeName: String, action: Int, capturedByWayland: Boolean) {
        val actionStr = if (action == DOWN) "DOWN" else "UP"
        val line = "EV_KEY $codeName $actionStr"
        try {
            if (shouldHandleMappedKeyboardEvent(stopEvents, isKeyboardBlocked, capturedByWayland)) {
                keyEventHandler.handleEvent(line)
            } else {
                keyEventHandler.handleKeyboardShortcutEvent(line)
            }
        } catch (e: Exception) {
            XtLogger.error(RemoteService.TAG, "Error handling keyboard event", e)
        }
        try {
            keyListener?.invoke(line)
        } catch (e: Exception) {
            XtLogger.error(RemoteService.TAG, "Error invoking keyListener", e)
        }
    }

    internal fun releaseWaylandEvents() {
        input.cancelScroll()
        val keys = waylandKeys.values.toList()
        val buttons = waylandButtons.toList()
        waylandKeys.clear()
        waylandButtons.clear()
        try {
            for (key in keys) {
                try {
                    keyEventHandler.handleEvent("EV_KEY $key UP")
                } catch (e: RemoteException) {
                    XtLogger.warn(RemoteService.TAG, "Client disconnected while releasing Wayland key", e)
                }
            }
            buttons.forEach { mouseEventHandler.handleEvent(it, UP) }
        } finally {
            OrderedCleanup.run(
                "cancel Waydroid keyboard actions" to { keyEventHandler.cancelPendingActions() },
                "cancel Waydroid pointer actions" to { mouseEventHandler.cancelWaylandActions() },
                "cancel Waydroid touches" to { input.cancelTouches() },
            )
        }
    }

    internal fun onWaylandKey(code: Int, pressed: Boolean) {
        val label = if (pressed) {
            if (code in waylandKeys) return
            InputEventLabels.label(InputEventCodes.EV_KEY, code)?.also { waylandKeys[code] = it }
        } else {
            waylandKeys.remove(code)
        } ?: return
        dispatchKeyboardEvent(label, if (pressed) DOWN else UP, capturedByWayland = true)
    }

    internal fun onWaylandButton(code: Int, pressed: Boolean) {
        val changed = if (pressed) waylandButtons.add(code) else waylandButtons.remove(code)
        if (changed) sendMouseEvent(code, if (pressed) DOWN else UP)
    }

    fun onWaylandMouseEvent(line: String) {
        val input_event = line.split("\\s+".toRegex()).dropLastWhile { it.isEmpty() }.toTypedArray()
        val value = input_event[3].toInt()
        when (input_event[2]) {
            "ABS_X" -> {
                supportsAbsEvents = true
                if (!mouseEventHandler.mouseAimActive)
                    mouseEventHandler.evAbsX(value)
            }
            "ABS_Y" -> if (!mouseEventHandler.mouseAimActive) mouseEventHandler.evAbsY(value)
            "REL_WHEEL" -> mouseEventHandler.handleEvent(REL_WHEEL, value)
            "BTN_LEFT" -> mouseEventHandler.handleEvent(BTN_MOUSE, value)
            "BTN_RIGHT" -> mouseEventHandler.handleEvent(BTN_RIGHT, value)
            "BTN_MIDDLE" -> mouseEventHandler.handleEvent(BTN_MIDDLE, value)
            "REL_X" -> if (mouseEventHandler.mouseAimActive || !supportsAbsEvents)
                mouseEventHandler.handleEvent(REL_X, value)
            "REL_Y" -> if (mouseEventHandler.mouseAimActive || !supportsAbsEvents)
                mouseEventHandler.handleEvent(REL_Y, value)
        }
    }

    companion object {
        const val UP = 0
        const val DOWN = 1
        const val MOVE = 2
    }
}

internal fun shouldHandleMappedKeyboardEvent(
    stopEvents: Boolean,
    isKeyboardBlocked: Boolean,
    capturedByWayland: Boolean = false,
): Boolean = !stopEvents && (isKeyboardBlocked || capturedByWayland)
