package xtr.keymapper.server.event

import android.os.Handler
import android.os.HandlerThread
import android.os.RemoteException
import xtr.keymapper.dpad.DpadHandler
import xtr.keymapper.keymap.KeymapConfig
import xtr.keymapper.keymap.KeymapConfig.Companion.KEY_ALT
import xtr.keymapper.keymap.KeymapConfig.Companion.KEY_CTRL
import xtr.keymapper.keymap.KeymapProfile
import xtr.keymapper.keymap.KeymapProfile.Companion.MAX_DPADS
import xtr.keymapper.keymap.element.Camera
import xtr.keymapper.keymap.element.Key
import xtr.keymapper.keymap.element.ShiftKey
import xtr.keymapper.keymap.element.SwipeKey
import xtr.keymapper.macro.Macro
import xtr.keymapper.server.IInputInterface
import xtr.keymapper.server.InputService
import xtr.keymapper.server.pid.PidProvider
import xtr.keymapper.server.pid.PointerId
import xtr.keymapper.server.pid.PointerId.dpadpid1
import xtr.keymapper.shiftkey.ShiftKeyHandler
import xtr.keymapper.swipekey.SwipeKeyHandler

class KeyEventHandler(
    private val mInput: IInputInterface,
    private val cancellableMacros: Boolean = false,
) {
    @JvmField
    @Volatile
    var ctrlKeyPressed = false
    @JvmField
    @Volatile
    var altKeyPressed = false
    private var dpadHandlers: Array<DpadHandler?>? = null
    private var swipeKeyHandlers: ArrayList<SwipeKeyHandler>? = null
    private var shiftKeyHandlers: ArrayList<ShiftKeyHandler>? = null
    private val pidProvider = PidProvider()
    private var mHandlerThread: HandlerThread? = null
    private var eventHandler: Handler? = null
    private val heldModifiers = mutableSetOf<String>()
    private val macroLock = Any()
    private val playback = mutableMapOf<String, Thread>()
    private val activeMacroPids = mutableSetOf<Int>()
    private var nextMacroPid = MACRO_POINTER_ID_BASE

    fun init() {
        mHandlerThread = HandlerThread("events").also { it.start() }
        eventHandler = Handler(mHandlerThread!!.looper)

        val keymapConfig = mInput.keymapConfig
        val profile = mInput.keymapProfile

        dpadHandlers = arrayOfNulls(MAX_DPADS)
        for (i in 0 until MAX_DPADS) {
            val pid = dpadpid1.id + i
            if (profile.dpadArray[i] != null) {
                dpadHandlers!![i] = DpadHandler(profile.dpadArray[i]!!, pid, eventHandler, keymapConfig.swipeDelayMs)
                dpadHandlers!![i]!!.setInterface(mInput)
            }
        }

        // Center offset is applied non-destructively in handleEvent when injecting touch

        swipeKeyHandlers = ArrayList()
        for (key in profile.swipeKeys) {
            swipeKeyHandlers!!.add(SwipeKeyHandler(key))
        }

        shiftKeyHandlers = ArrayList()
        for (key in profile.shiftKeys) {
            shiftKeyHandlers!!.add(ShiftKeyHandler(key))
        }
    }

    fun stop() {
        cancelPendingActions()
        dpadHandlers = null
        swipeKeyHandlers = null
        shiftKeyHandlers = null
        mHandlerThread?.quit()
        mHandlerThread = null
        eventHandler = null
    }

    internal fun cancelPendingActions() {
        dpadHandlers?.forEach { it?.cancelPendingEvents() }
        eventHandler?.removeCallbacksAndMessages(null)
        shiftKeyHandlers?.forEach { it.stop(mInput, pidProvider) }
        synchronized(macroLock) {
            playback.values.forEach { it.interrupt() }
            playback.clear()
            activeMacroPids.clear()
        }
        synchronized(heldModifiers) {
            heldModifiers.clear()
            ctrlKeyPressed = false
            altKeyPressed = false
        }
    }

    class KeyEvent {
        @JvmField
        var code: String = ""
        @JvmField
        var action: Int = 0
    }

    @Throws(RemoteException::class)
    fun handleEvent(line: String) {
        // line: EV_KEY KEY_X DOWN

        val event = getEvent(line) ?: return

        val keymapConfig = mInput.keymapConfig

        detectCtrlAltKeys(event)
        if (event.action == InputService.DOWN) if (handleKeyboardShortcuts(event.code)) return
        val profile = mInput.keymapProfile
        if (event.code == keymapConfig.graveMouseAimShortcutKey && keymapConfig.keyGraveMouseAim) {
            if ((event.code == keymapConfig.mouseAimShortcutKey && profile.mouseAimConfig != null) ||
                event.code == profile.camera?.triggerKeyCode
            ) {
                handleMouseAimAndCamera(event.code, event.action)
            } else if (event.action == InputService.DOWN) {
                mInput.mouseEventHandler.triggerAdditionalMouseAimShortcut()
            }
            return
        }
        handleMouseAimAndCamera(event.code, event.action)

        dpadHandlers?.forEach { dpadHandler ->
            dpadHandler?.handleEvent(event.code, event.action)
        }

        val keyList = mInput.keymapProfile.keys
        keyList.withIndex().forEach { (i, key) ->
            if (event.code == key.code)
                mInput.injectEvent(key.x + key.offset, key.y + key.offset, event.action, directKeyPointerId(i))
        }

        swipeKeyHandlers?.forEach { swipeKeyHandler ->
            swipeKeyHandler.handleEvent(event, mInput, pidProvider, eventHandler, keymapConfig.swipeDelayMs)
        }

        shiftKeyHandlers?.forEach { shiftKeyHandler ->
            shiftKeyHandler.handleEvent(event, mInput, pidProvider, eventHandler, keymapConfig.shiftTransitionMs)
        }

        val macroIdMap = mInput.keymapProfile.macroIdMap
        val native = keymapConfig.usePhysicalWaylandShortcuts
        val cancellable = native || cancellableMacros
        if (!cancellable || event.action == InputService.DOWN)
            macroIdMap.forEach { (macroId, macro) ->
                if (event.code != "KEY_" + macro.triggerKey) return@forEach
                if (cancellable) {
                    startCancellableMacro(macroId, macro)
                } else {
                    Thread {
                        try {
                            macro.runMacro(mInput, pidProvider.getPid(macroId))
                        } finally {
                            pidProvider.releasePidFor(macroId)
                        }
                    }.start()
                }
            }
    }

    private fun directKeyPointerId(index: Int): Int =
        if (index < PointerId.pid1.id) index else DIRECT_KEY_OVERFLOW_PID_BASE + (index - PointerId.pid1.id)

    private fun allocateMacroPidLocked(): Int {
        var candidate = nextMacroPid
        while (candidate in activeMacroPids) {
            candidate = if (candidate == Int.MAX_VALUE) MACRO_POINTER_ID_BASE else candidate + 1
        }
        nextMacroPid = if (candidate == Int.MAX_VALUE) MACRO_POINTER_ID_BASE else candidate + 1
        activeMacroPids.add(candidate)
        return candidate
    }

    private fun startCancellableMacro(id: String, macro: Macro) {
        synchronized(macroLock) {
            if (id in playback) return
            val pid = allocateMacroPidLocked()
            val thread = Thread({
                val current = Thread.currentThread()
                try {
                    macro.runMacro(mInput, pid) { x, y, action, pointerId ->
                        synchronized(macroLock) {
                            if (playback[id] == current) mInput.injectEvent(x, y, action, pointerId)
                        }
                    }
                } finally {
                    synchronized(macroLock) {
                        if (playback[id] == current) {
                            playback.remove(id)
                            activeMacroPids.remove(pid)
                        }
                    }
                }
            }, "xtmapper-macro")
            playback[id] = thread
            thread.start()
        }
    }

    private fun detectCtrlAltKeys(event: KeyEvent) {
        val pressed = event.action == InputService.DOWN
        if (!mInput.keymapConfig.usePhysicalWaylandShortcuts) {
            if (event.code.contains("CTRL")) ctrlKeyPressed = pressed
            if (event.code.contains("ALT")) altKeyPressed = pressed
            return
        }
        when (event.code) {
            "KEY_LEFTCTRL", "KEY_RIGHTCTRL", "KEY_LEFTALT", "KEY_RIGHTALT" -> Unit
            else -> return
        }
        synchronized(heldModifiers) {
            if (pressed) heldModifiers.add(event.code) else heldModifiers.remove(event.code)
            ctrlKeyPressed = heldModifiers.any { it.contains("CTRL") }
            altKeyPressed = heldModifiers.any { it.contains("ALT") }
        }
    }

    private fun getEvent(line: String): KeyEvent? {
        val event = KeyEvent()
        // line: EV_KEY KEY_X DOWN (or with device prefix e.g. /dev/input/eventX: EV_KEY KEY_X DOWN)
        val tokens = line.split("\\s+".toRegex()).filter { it.isNotEmpty() }
        val evIndex = tokens.indexOf("EV_KEY")
        if (evIndex == -1 || evIndex + 2 >= tokens.size) return null
        event.code = tokens[evIndex + 1]
        if (!event.code.contains("KEY_")) return null

        when (tokens[evIndex + 2]) {
            "UP", "00000000" -> event.action = InputService.UP
            "DOWN", "00000001" -> event.action = InputService.DOWN
            else -> return null
        }
        return event
    }

    internal fun updateModifierState(line: String) {
        getEvent(line)?.let(::detectCtrlAltKeys)
    }

    @Throws(RemoteException::class)
    internal fun handleKeyboardShortcuts(
        keycode: String,
        ctrlPressed: Boolean = ctrlKeyPressed,
        altPressed: Boolean = altKeyPressed,
    ): Boolean {
        if (!(altPressed || ctrlPressed)) return false
        val modifier = if (ctrlPressed) KEY_CTRL else KEY_ALT
        val keymapConfig = mInput.keymapConfig

        if (keymapConfig.launchEditorShortcutKeyModifier == modifier)
            if (keycode == keymapConfig.launchEditorShortcutKey) {
                mInput.callback.launchEditor()
                return true
            }

        if (keymapConfig.pauseResumeShortcutKeyModifier == modifier)
            if (keycode == keymapConfig.pauseResumeShortcutKey) {
                mInput.pauseResumeKeymap()
                return true
            }

        if (keymapConfig.switchProfileShortcutKeyModifier == modifier)
            if (keycode == keymapConfig.switchProfileShortcutKey) {
                mInput.callback.switchProfiles()
                return true
            }

        if (keymapConfig.isRootMode && keymapConfig.blockKeyboardShortcutKeyModifier == modifier)
            if (keycode == keymapConfig.blockKeyboardShortcutKey) {
                mInput.toggleKeyboardBlock()
                return true
            }
        return false
    }

    @Throws(RemoteException::class)
    fun handleKeyboardShortcutEvent(line: String) {
        val event = getEvent(line)
        if (event != null) {
            detectCtrlAltKeys(event)
            if (event.action == InputService.DOWN) handleKeyboardShortcuts(event.code)
        }
    }

    private fun handleMouseAimAndCamera(keycode: String, action: Int) {
        val keymapConfig = mInput.keymapConfig
        if (keycode == keymapConfig.mouseAimShortcutKey && mInput.keymapProfile.mouseAimConfig != null) {
            // if not toggle then hold down key to aim
            if (keymapConfig.mouseAimToggle && action == InputService.UP) return
            mInput.mouseEventHandler.triggerMouseAim()
        } else {
            val camera: Camera? = mInput.keymapProfile.camera
            if (camera != null) {
                if (keycode == camera.triggerKeyCode) {
                    // If not toggle then hold down key to move camera
                    if (camera.toggle && action == InputService.UP) return
                    mInput.mouseEventHandler.triggerCamera()
                }
            }
        }
    }

    companion object {
        // Keep cancellable macro pointer IDs disjoint from direct keys (0..35, 2M+),
        // mouse pointers (36..38), dpad pointers (39..41), and PidProvider (42+).
        internal const val MACRO_POINTER_ID_BASE = 1_000_000
        internal const val DIRECT_KEY_OVERFLOW_PID_BASE = 2_000_000
    }
}
