package xtr.keymapper.desktop

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import androidx.annotation.RequiresApi
import xtr.compound.HostedWindowHandle
import xtr.keymapper.IRemoteServiceCallback
import xtr.keymapper.InputEventCodes.BTN_EXTRA
import xtr.keymapper.InputEventCodes.BTN_MIDDLE
import xtr.keymapper.InputEventCodes.BTN_MOUSE
import xtr.keymapper.InputEventCodes.BTN_RIGHT
import xtr.keymapper.InputEventCodes.BTN_SIDE
import xtr.keymapper.InputEventCodes.REL_WHEEL
import xtr.keymapper.InputEventCodes.REL_X
import xtr.keymapper.InputEventCodes.REL_Y
import xtr.keymapper.R
import xtr.keymapper.keymap.KeymapConfig
import xtr.keymapper.keymap.KeymapProfile
import xtr.keymapper.keymap.KeymapProfiles
import xtr.keymapper.log.XtLogger
import xtr.keymapper.server.IInputInterface
import xtr.keymapper.server.InputService
import xtr.keymapper.server.TouchJitter
import xtr.keymapper.server.event.KeyEventHandler
import xtr.keymapper.server.event.MouseEventHandler
import xtr.keymapper.server.pid.PointerId
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * In-process XtMapper input session for a single Compound virtual display window.
 * Captures key, mouse, scroll, and pointer-capture events from the hosted window's SurfaceView
 * and injects translated touch/mouse/scroll MotionEvents into that virtual display.
 */
@RequiresApi(Build.VERSION_CODES.S)
class VirtualDisplayInputSession(
    private val context: Context,
    private val displayId: Int,
    private val windowHandle: HostedWindowHandle,
    initialProfileName: String,
    initialWidth: Int,
    initialHeight: Int,
    private val callbacks: SessionCallbacks,
) : IInputInterface {

    interface SessionCallbacks {
        fun onLaunchEditor()
        fun onSwitchProfiles()
        fun onPausedChanged(paused: Boolean)
        fun onSetCursorVisible(visible: Boolean)
        fun onMoveCursorX(x: Int)
        fun onMoveCursorY(y: Int)
        fun onPointerCaptureUnavailable()
        fun onToastMessage(message: String)
    }

    var profileName: String = initialProfileName
        private set

    var isPaused: Boolean = false
        private set

    @Volatile
    private var stopped = false

    @Volatile
    private var ipcClosed = false

    private val releasingTerminalInputs = ThreadLocal.withInitial { false }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val ipcExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "xtmapper-vd-$displayId-input").apply { isDaemon = true }
    }

    private val injector = VirtualDisplayMotionInjector(
        VirtualDisplayMotionInjector.AndroidMotionEventDispatcher { event ->
            if (ipcClosed || !canInjectRelease() || windowHandle.isClosed) return@AndroidMotionEventDispatcher
            val copy = MotionEvent.obtain(event) ?: return@AndroidMotionEventDispatcher
            try {
                ipcExecutor.execute {
                    try {
                        if (!windowHandle.isClosed) {
                            windowHandle.injectEventToDisplay(copy)
                        }
                    } catch (t: Throwable) {
                        XtLogger.warn(TAG, "Virtual display event injection failed for display=$displayId", t)
                    } finally {
                        copy.recycle()
                    }
                }
            } catch (_: RejectedExecutionException) {
                copy.recycle()
            }
        }
    )

    override var keymapConfig: KeymapConfig = KeymapConfig(context)
        private set

    override var keymapProfile: KeymapProfile = KeymapProfile()
        private set

    private var viewportWidth = initialWidth.coerceAtLeast(1)
    private var viewportHeight = initialHeight.coerceAtLeast(1)
    private var currentPointerMode = KeymapConfig.POINTER_OVERLAY
    // The host virtual desktop window already displays the system pointer, so avoid drawing a duplicate overlay cursor.
    private val usesHostCursor: Boolean = true

    val touchJitter = TouchJitter(keymapConfig.touchJitter, keymapConfig.touchJitterSpread)

    override val callback: IRemoteServiceCallback = object : IRemoteServiceCallback.Stub() {
        override fun launchEditor() {
            mainHandler.post { if (!stopped) callbacks.onLaunchEditor() }
        }

        override fun alertMouseAimActivated() {
            val message = context.getString(R.string.mouse_aim_activated).trim()
            mainHandler.post { if (!stopped) callbacks.onToastMessage(message) }
        }

        override fun requestKeymapProfile(): KeymapProfile =
            KeymapProfiles(context).getProfile(profileName, true)

        override fun requestKeymapConfig(): KeymapConfig = KeymapConfig(context)

        override fun switchProfiles() {
            mainHandler.post { if (!stopped) callbacks.onSwitchProfiles() }
        }

        override fun enablePointer() {
            if (!usesHostCursor) {
                mainHandler.post {
                    if (!stopped) callbacks.onSetCursorVisible(shouldShowVirtualCursor())
                }
            }
        }

        override fun disablePointer() {
            mainHandler.post { if (!stopped) callbacks.onSetCursorVisible(false) }
        }

        override fun setCursorX(x: Int) {
            if (!usesHostCursor) {
                mainHandler.post { if (!stopped) callbacks.onMoveCursorX(x) }
            }
        }

        override fun setCursorY(y: Int) {
            if (!usesHostCursor) {
                mainHandler.post { if (!stopped) callbacks.onMoveCursorY(y) }
            }
        }

        override fun alertKeyboardBlocked(blocked: Boolean) = Unit
        override fun onWaydroidCaptureFocusLost() = Unit
        override fun onWaydroidCaptureDisconnected() = Unit
    }

    override val mouseEventHandler: MouseEventHandler = MouseEventHandler(this)
    override val keyEventHandler: KeyEventHandler = KeyEventHandler(this, cancellableMacros = true)
    override val isKeyboardBlocked: Boolean = false

    private val heldMappedKeys = LinkedHashSet<String>()
    private val heldShortcutKeys = LinkedHashSet<String>()
    private val activeMouseAimPointerIds: MutableSet<Int> = ConcurrentHashMap.newKeySet()
    private var trackedMouseButtons = 0
    private var suppressedMouseButtons = 0
    private var pointerCaptureRequested = false
    private var hasPointerCapture = false
    private var capturedDxAccum = 0f
    private var capturedDyAccum = 0f

    private val pointerCaptureTimeoutRunnable = Runnable {
        if (stopped) return@Runnable
        if (pointerCaptureRequested && !hasPointerCapture && mouseEventHandler.mouseAimActive) {
            exitMouseAimLocked()
            callbacks.onPointerCaptureUnavailable()
        }
    }

    init {
        mouseEventHandler.canActivateAim = { !isPaused && !stopped && !keymapProfile.disabled }
        loadAndInitializeHandlers()
    }

    private fun loadAndInitializeHandlers(requestedPaused: Boolean = isPaused) {
        keymapConfig = KeymapConfig(context)
        currentPointerMode = if (keymapConfig.pointerMode == KeymapConfig.POINTER_SYSTEM) {
            KeymapConfig.POINTER_SYSTEM
        } else {
            keymapConfig.pointerMode
        }
        keymapProfile = KeymapProfiles(context).getProfile(profileName, true).also {
            it.scale(viewportWidth.toFloat(), viewportHeight.toFloat(), allowSystemInsetTolerance = false)
        }
        touchJitter.updateConfig(keymapConfig.touchJitter, keymapConfig.touchJitterSpread)
        touchJitter.setScreenDimensions(viewportWidth, viewportHeight)
        touchJitter.clear()

        mouseEventHandler.init(viewportWidth, viewportHeight)
        keyEventHandler.init()
        isPaused = keymapProfile.disabled || requestedPaused
        callbacks.onSetCursorVisible(shouldShowVirtualCursor())
        if (!usesHostCursor) {
            callbacks.onMoveCursorX(mouseEventHandler.x1)
            callbacks.onMoveCursorY(mouseEventHandler.y1)
        }
        callbacks.onPausedChanged(isPaused)
    }

    fun updateViewport(width: Int, height: Int) {
        if (stopped || width <= 0 || height <= 0) return
        if (width == viewportWidth && height == viewportHeight) return
        viewportWidth = width
        viewportHeight = height
        reloadProfile(profileName, preservePausedState = true)
    }

    fun reloadProfile(newProfileName: String = profileName, preservePausedState: Boolean = false) {
        if (stopped) return
        val wasPaused = isPaused
        profileName = newProfileName
        releaseHeldInputs()
        keyEventHandler.stop()
        mouseEventHandler.stop()
        loadAndInitializeHandlers(requestedPaused = if (preservePausedState) wasPaused else false)
    }

    fun setPaused(paused: Boolean) {
        if (stopped || isPaused == paused) return
        if (!paused && keymapProfile.disabled) {
            isPaused = true
            callbacks.onPausedChanged(true)
            return
        }
        isPaused = paused
        if (paused) {
            releaseHeldInputs()
        }
        callbacks.onSetCursorVisible(shouldShowVirtualCursor())
        callbacks.onPausedChanged(isPaused)
    }

    override fun pauseResumeKeymap() {
        setPaused(!isPaused)
    }

    override fun injectEvent(x: Float, y: Float, action: Int, pointerId: Int) {
        if (if (action == InputService.UP) !canInjectRelease() else stopped) return
        if (pointerId in MOUSE_OWNED_POINTER_IDS) {
            when (action) {
                InputService.UP -> activeMouseAimPointerIds.remove(pointerId)
                InputService.DOWN, InputService.MOVE -> activeMouseAimPointerIds.add(pointerId)
            }
        }
        val target = touchJitter.wrapCoordinates(x, y, action, pointerId)
        when (action) {
            InputService.UP -> injector.injectTouch(MotionEvent.ACTION_UP, pointerId, 0.0f, target.x, target.y)
            InputService.DOWN -> injector.injectTouch(MotionEvent.ACTION_DOWN, pointerId, 1.0f, target.x, target.y)
            InputService.MOVE -> injector.injectTouch(MotionEvent.ACTION_MOVE, pointerId, 0.0f, target.x, target.y)
        }
    }

    override fun injectHoverEvent(x: Float, y: Float, pointerId: Int) {
        if (stopped) return
        if (injector.noPointersDown() && currentPointerMode != KeymapConfig.POINTER_SYSTEM) {
            injector.injectTouch(MotionEvent.ACTION_HOVER_MOVE, pointerId, 1.0f, x, y)
        }
    }

    override fun injectRightClickEvent(x: Float, y: Float, pointerId: Int, pressed: Boolean) {
        if (if (!pressed) !canInjectRelease() else stopped) return
        injector.injectMouseClick(pointerId.toLong(), x, y, pressed, MotionEvent.BUTTON_SECONDARY)
    }

    override fun injectMiddleClickEvent(x: Float, y: Float, pointerId: Int, pressed: Boolean) {
        if (if (!pressed) !canInjectRelease() else stopped) return
        injector.injectMouseClick(pointerId.toLong(), x, y, pressed, MotionEvent.BUTTON_TERTIARY)
    }

    override fun injectScroll(x: Float, y: Float, value: Float) {
        if (stopped) return
        injector.onScrollEvent(x, y, value)
    }

    override fun moveCursorX(x: Int) {
        if (!stopped && !usesHostCursor) {
            mainHandler.post { if (!stopped) callbacks.onMoveCursorX(x) }
        }
    }

    override fun moveCursorY(y: Int) {
        if (!stopped && !usesHostCursor) {
            mainHandler.post { if (!stopped) callbacks.onMoveCursorY(y) }
        }
    }

    override fun hideCursor() {
        if (!stopped && !usesHostCursor) {
            mainHandler.post { if (!stopped) callbacks.onSetCursorVisible(false) }
        }
    }

    override fun showCursor() {
        if (!stopped && !usesHostCursor) {
            mainHandler.post { if (!stopped) callbacks.onSetCursorVisible(shouldShowVirtualCursor()) }
        }
    }

    override fun toggleKeyboardBlock() = Unit

    fun onKeyEvent(event: KeyEvent): Boolean {
        if (stopped) return false
        val label = VirtualDisplayKeyTranslator.resolveEvdevKeyLabel(event) ?: return false

        when (event.action) {
            KeyEvent.ACTION_DOWN -> {
                if (event.repeatCount > 0) {
                    if (label in heldShortcutKeys) return true
                    return !isPaused && label in heldMappedKeys
                }
                val actionLine = "EV_KEY $label DOWN"
                if (VirtualDisplayKeyTranslator.isModifierKeyLabel(label)) {
                    keyEventHandler.updateModifierState(actionLine)
                }
                val effectiveCtrl = keyEventHandler.ctrlKeyPressed || event.isCtrlPressed
                val effectiveAlt = keyEventHandler.altKeyPressed || event.isAltPressed

                if (VirtualDisplayKeyTranslator.isShortcutTriggered(label, keymapConfig, effectiveCtrl, effectiveAlt)) {
                    val dispatched = keyEventHandler.handleKeyboardShortcuts(label, effectiveCtrl, effectiveAlt)
                    if (dispatched) {
                        heldShortcutKeys.add(label)
                        syncPointerCaptureState()
                    }
                    return dispatched
                }

                if (isPaused || keymapProfile.disabled) {
                    return false
                }

                if (!VirtualDisplayKeyTranslator.isKeyMapped(
                        label, keymapProfile, keymapConfig, effectiveCtrl, effectiveAlt
                    )
                ) {
                    return false
                }

                heldMappedKeys.add(label)
                keyEventHandler.handleEvent(actionLine)
                syncPointerCaptureState()
                return true
            }

            KeyEvent.ACTION_UP -> {
                val actionLine = "EV_KEY $label UP"
                if (VirtualDisplayKeyTranslator.isModifierKeyLabel(label)) {
                    keyEventHandler.updateModifierState(actionLine)
                }
                val wasShortcut = heldShortcutKeys.remove(label)
                val wasHeld = heldMappedKeys.remove(label)
                if (wasHeld) {
                    keyEventHandler.handleEvent(actionLine)
                    syncPointerCaptureState()
                }
                return wasShortcut || wasHeld
            }

            else -> return false
        }
    }

    fun onTouchEvent(event: MotionEvent): Boolean {
        if (stopped || isPaused || keymapProfile.disabled) return false
        if (!isMouseEvent(event)) return false
        if (mouseEventHandler.mouseAimActive) {
            return true
        }

        val x = clampX(event.x)
        val y = clampY(event.y)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                mouseEventHandler.absolutePosition(x, y)
                val nextButtons = if (event.buttonState != 0) event.buttonState else MotionEvent.BUTTON_PRIMARY
                syncMouseButtons(nextButtons)
                syncPointerCaptureState()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                mouseEventHandler.absolutePosition(x, y)
                if (event.buttonState != trackedMouseButtons) {
                    syncMouseButtons(event.buttonState)
                    syncPointerCaptureState()
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                mouseEventHandler.absolutePosition(x, y)
                syncMouseButtons(0)
                syncPointerCaptureState()
                return true
            }
        }
        return false
    }

    fun onGenericMotionEvent(event: MotionEvent): Boolean {
        if (stopped || isPaused || keymapProfile.disabled) return false
        if (!isPointerMotionSource(event)) return false

        val x = clampX(event.x)
        val y = clampY(event.y)
        when (event.actionMasked) {
            MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_MOVE -> {
                if (!mouseEventHandler.mouseAimActive) {
                    if (suppressedMouseButtons != 0 && event.buttonState == 0) {
                        syncMouseButtons(0)
                    }
                    mouseEventHandler.absolutePosition(x, y)
                }
                return true
            }
            MotionEvent.ACTION_HOVER_EXIT -> return true
            MotionEvent.ACTION_SCROLL -> {
                if (!mouseEventHandler.mouseAimActive) {
                    mouseEventHandler.absolutePosition(x, y)
                }
                dispatchVerticalScroll(event)
                return true
            }
            MotionEvent.ACTION_BUTTON_PRESS -> {
                if (!mouseEventHandler.mouseAimActive) {
                    mouseEventHandler.absolutePosition(x, y)
                }
                val newState = if (event.buttonState != 0) event.buttonState else trackedMouseButtons or event.actionButton
                syncMouseButtons(newState)
                syncPointerCaptureState()
                return true
            }
            MotionEvent.ACTION_BUTTON_RELEASE -> {
                if (!mouseEventHandler.mouseAimActive) {
                    mouseEventHandler.absolutePosition(x, y)
                }
                val newState = event.buttonState and event.actionButton.inv()
                syncMouseButtons(newState)
                syncPointerCaptureState()
                return true
            }
        }
        return false
    }

    fun onCapturedPointerEvent(event: MotionEvent): Boolean {
        if (stopped || isPaused || keymapProfile.disabled || !mouseEventHandler.mouseAimActive) {
            releasePointerCapture()
            return false
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_HOVER_MOVE -> {
                dispatchCapturedRelativeMove(event)
                if (event.buttonState != trackedMouseButtons) {
                    syncMouseButtons(event.buttonState)
                }
                syncPointerCaptureState()
                return true
            }
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_BUTTON_PRESS -> {
                val buttonHint = event.actionButton.takeIf { it != 0 } ?: MotionEvent.BUTTON_PRIMARY
                val newState = if (event.buttonState != 0) event.buttonState else trackedMouseButtons or buttonHint
                syncMouseButtons(newState)
                syncPointerCaptureState()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                syncMouseButtons(0)
                syncPointerCaptureState()
                return true
            }
            MotionEvent.ACTION_BUTTON_RELEASE -> {
                val newState = event.buttonState and event.actionButton.inv()
                syncMouseButtons(newState)
                syncPointerCaptureState()
                return true
            }
            MotionEvent.ACTION_SCROLL -> {
                dispatchVerticalScroll(event)
                return true
            }
        }
        return true
    }

    fun onPointerCaptureChanged(hasCapture: Boolean) {
        hasPointerCapture = hasCapture
        if (hasCapture) {
            mainHandler.removeCallbacks(pointerCaptureTimeoutRunnable)
            return
        }
        if (pointerCaptureRequested || mouseEventHandler.mouseAimActive) {
            exitMouseAimLocked()
        }
    }

    private fun dispatchCapturedRelativeMove(event: MotionEvent) {
        // Under pointer capture (SOURCE_MOUSE_RELATIVE) getX()/getY() stay at the frozen cursor
        // position; the movement delta is only reported through AXIS_RELATIVE_X/Y.
        for (h in 0 until event.historySize) {
            capturedDxAccum += event.getHistoricalAxisValue(MotionEvent.AXIS_RELATIVE_X, h)
            capturedDyAccum += event.getHistoricalAxisValue(MotionEvent.AXIS_RELATIVE_Y, h)
        }
        capturedDxAccum += event.getAxisValue(MotionEvent.AXIS_RELATIVE_X)
        capturedDyAccum += event.getAxisValue(MotionEvent.AXIS_RELATIVE_Y)

        val dx = capturedDxAccum.toInt()
        val dy = capturedDyAccum.toInt()
        capturedDxAccum -= dx
        capturedDyAccum -= dy

        if (dx != 0) mouseEventHandler.handleEvent(REL_X, dx)
        if (dy != 0) mouseEventHandler.handleEvent(REL_Y, dy)
    }

    private fun dispatchVerticalScroll(event: MotionEvent) {
        val vscroll = event.getAxisValue(MotionEvent.AXIS_VSCROLL)
        if (vscroll == 0f) return
        val wheelTicks = if (abs(vscroll) < 1f) {
            if (vscroll > 0f) 1 else -1
        } else {
            vscroll.roundToInt()
        }
        mouseEventHandler.handleEvent(REL_WHEEL, wheelTicks)
    }

    private fun syncMouseButtons(newButtonState: Int) {
        suppressedMouseButtons = suppressedMouseButtons and newButtonState
        val effectiveButtonState = newButtonState and suppressedMouseButtons.inv()
        if (effectiveButtonState == trackedMouseButtons) return
        for ((mask, evdevCode) in MOUSE_BUTTON_MAP) {
            val wasPressed = (trackedMouseButtons and mask) != 0
            val nowPressed = (effectiveButtonState and mask) != 0
            if (wasPressed != nowPressed) {
                mouseEventHandler.handleEvent(evdevCode, if (nowPressed) 1 else 0)
            }
        }
        trackedMouseButtons = effectiveButtonState
    }

    private fun syncPointerCaptureState() {
        val wantsAim = !stopped && !isPaused && !keymapProfile.disabled && mouseEventHandler.mouseAimActive
        if (wantsAim && !pointerCaptureRequested) {
            pointerCaptureRequested = true
            capturedDxAccum = 0f
            capturedDyAccum = 0f
            val targetView = windowHandle.surfaceView
            if (!targetView.hasFocus()) {
                targetView.requestFocus()
            }
            targetView.requestPointerCapture()
            mainHandler.removeCallbacks(pointerCaptureTimeoutRunnable)
            mainHandler.postDelayed(pointerCaptureTimeoutRunnable, POINTER_CAPTURE_TIMEOUT_MS)
        } else if (!wantsAim && pointerCaptureRequested) {
            releasePointerCapture()
        }
    }

    private fun releasePointerCapture() {
        mainHandler.removeCallbacks(pointerCaptureTimeoutRunnable)
        pointerCaptureRequested = false
        capturedDxAccum = 0f
        capturedDyAccum = 0f
        if (hasPointerCapture) {
            hasPointerCapture = false
            windowHandle.surfaceView.releasePointerCapture()
        }
    }

    private fun exitMouseAimLocked() {
        mainHandler.removeCallbacks(pointerCaptureTimeoutRunnable)
        pointerCaptureRequested = false
        val hadCapture = hasPointerCapture
        hasPointerCapture = false
        capturedDxAccum = 0f
        capturedDyAccum = 0f
        if (hadCapture) {
            windowHandle.surfaceView.releasePointerCapture()
        }
        mouseEventHandler.cancelWaylandActions()
        val mousePointersToRelease = activeMouseAimPointerIds.toList()
        activeMouseAimPointerIds.clear()
        injector.cancelMouse()
        if (mousePointersToRelease.isNotEmpty()) {
            injector.releaseTouchPointers(mousePointersToRelease)
        }
        suppressedMouseButtons = suppressedMouseButtons or trackedMouseButtons
        trackedMouseButtons = 0
        callbacks.onSetCursorVisible(shouldShowVirtualCursor())
    }

    fun releaseHeldInputs() {
        mainHandler.removeCallbacks(pointerCaptureTimeoutRunnable)
        releasePointerCapture()
        val keysToRelease = heldMappedKeys.toList()
        heldMappedKeys.clear()
        keysToRelease.forEach { label ->
            runCatching { keyEventHandler.handleEvent("EV_KEY $label UP") }
        }
        syncMouseButtons(0)
        keyEventHandler.cancelPendingActions()
        mouseEventHandler.cancelWaylandActions()
        activeMouseAimPointerIds.clear()
        injector.cancelScroll()
        injector.cancelTouches()
        callbacks.onSetCursorVisible(shouldShowVirtualCursor())
    }

    fun stop() {
        if (stopped) return
        stopped = true
        val prevReleasing = releasingTerminalInputs.get() ?: false
        releasingTerminalInputs.set(true)
        try {
            releaseHeldInputs()
        } finally {
            releasingTerminalInputs.set(prevReleasing)
        }
        keyEventHandler.stop()
        mouseEventHandler.stop()
        heldShortcutKeys.clear()
        suppressedMouseButtons = 0
        callbacks.onSetCursorVisible(false)
        ipcClosed = true
        ipcExecutor.shutdown()
    }

    private fun canInjectRelease(): Boolean = !stopped || releasingTerminalInputs.get() == true

    private fun shouldShowVirtualCursor(): Boolean =
        !stopped && !isPaused && !keymapProfile.disabled &&
            !usesHostCursor && currentPointerMode != KeymapConfig.POINTER_SYSTEM &&
            !mouseEventHandler.mouseAimActive

    private fun clampX(x: Float): Int = x.roundToInt().coerceIn(0, viewportWidth)

    private fun clampY(y: Float): Int = y.roundToInt().coerceIn(0, viewportHeight)

    private fun isMouseEvent(event: MotionEvent): Boolean =
        event.isFromSource(InputDevice.SOURCE_MOUSE) ||
            (event.pointerCount > 0 && event.getToolType(0) == MotionEvent.TOOL_TYPE_MOUSE)

    private fun isPointerMotionSource(event: MotionEvent): Boolean =
        event.isFromSource(InputDevice.SOURCE_MOUSE) ||
            event.isFromSource(InputDevice.SOURCE_CLASS_POINTER)

    companion object {
        private const val TAG = "xtmapper-vd-session"
        private const val POINTER_CAPTURE_TIMEOUT_MS = 350L

        private val MOUSE_OWNED_POINTER_IDS = setOf(
            PointerId.pid1.id,
            PointerId.pid2.id,
            PointerId.pid3.id,
        )

        private val MOUSE_BUTTON_MAP = listOf(
            MotionEvent.BUTTON_PRIMARY to BTN_MOUSE,
            MotionEvent.BUTTON_SECONDARY to BTN_RIGHT,
            MotionEvent.BUTTON_TERTIARY to BTN_MIDDLE,
            MotionEvent.BUTTON_BACK to BTN_SIDE,
            MotionEvent.BUTTON_FORWARD to BTN_EXTRA,
        )
    }
}
