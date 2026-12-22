package xtr.keymapper.server

import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.InputEvent
import android.view.MotionEvent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import xtr.keymapper.IRemoteServiceCallback
import xtr.keymapper.InputEventCodes.BTN_MOUSE
import xtr.keymapper.InputEventCodes.REL_X
import xtr.keymapper.InputEventCodes.REL_Y
import xtr.keymapper.keymap.KeymapConfig
import xtr.keymapper.keymap.KeymapProfile
import xtr.keymapper.keymap.KeymapProfiles
import xtr.keymapper.keymap.element.MouseAimConfig
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

@RunWith(AndroidJUnit4::class)
class InputConcurrencyInstrumentationTest {

    data class MotionSnapshot(
        val action: Int,
        val actionMasked: Int,
        val actionIndex: Int,
        val pointerIds: List<Int>,
    )

    class MotionRecorder {
        val events = mutableListOf<MotionSnapshot>()

        @Suppress("unused")
        fun inject(event: InputEvent, mode: Int) {
            val motion = event as MotionEvent
            val ids = (0 until motion.pointerCount).map { idx -> motion.getPointerId(idx) }
            synchronized(events) {
                events.add(
                    MotionSnapshot(
                        action = motion.action,
                        actionMasked = motion.actionMasked,
                        actionIndex = motion.actionIndex,
                        pointerIds = ids,
                    )
                )
            }
        }
    }

    @Test
    fun concurrentKeyAimAndScrollProduceValidMotionEventStream() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val recorder = MotionRecorder()
        val previousManager = Input.inputManager
        val previousMethod = Input.injectInputEventMethod
        lateinit var service: InputService

        try {
            instrumentation.runOnMainSync {
                Input.inputManager = recorder
                Input.injectInputEventMethod =
                    MotionRecorder::class.java.getMethod("inject", InputEvent::class.java, Int::class.javaPrimitiveType)

                val profile = KeymapProfiles.parse(
                    setOf(
                        "KEY_W 200 200 0",
                        "KEY_A 250 250 0",
                        "KEY_S 300 300 0",
                        "KEY_D 350 350 0",
                        "KEY_SPACE 400 400 0",
                    )
                ).apply {
                    mouseAimConfig = MouseAimConfig(500f, 500f, 100f, 100f, 40f, 40f, true, 1f, 1f, false)
                }
                val config = KeymapConfig(null).apply {
                    inputMode = KeymapConfig.MODE_SHIZUKU
                    pointerMode = KeymapConfig.POINTER_OVERLAY
                    swipeDelayMs = 2
                }
                service = InputService(
                    profile = profile,
                    keymapConfig = config,
                    mCallback = IRemoteServiceCallback.Default(),
                    screenWidth = 1000,
                    screenHeight = 1000,
                    cursorView = null,
                    isWaylandClient = false,
                    displayId = Display.DEFAULT_DISPLAY,
                    touchpadSessions = TouchpadSessionRegistry(RealTouchpadNativeOps),
                )
            }

            // Force keyboard event routing without needing an actual /dev/input grab
            val blockedField = InputService::class.java.getDeclaredField("isKeyboardBlocked").apply {
                isAccessible = true
            }
            blockedField.setBoolean(service, true)

            // Activate mouse aim via key shortcut / direct trigger
            instrumentation.runOnMainSync {
                service.mouseEventHandler.triggerMouseAim()
            }

            val threads = 4
            val pool = Executors.newFixedThreadPool(threads)
            val start = CountDownLatch(1)
            val done = CountDownLatch(threads)
            val failure = AtomicReference<Throwable?>(null)
            val keys = listOf("KEY_W", "KEY_A", "KEY_S", "KEY_D", "KEY_SPACE")

            // Keyboard grab simulation thread
            pool.execute {
                try {
                    start.await()
                    for (i in 0 until 250) {
                        val key = keys[i % keys.size]
                        val action = if (i % 2 == 0) InputService.DOWN else InputService.UP
                        service.sendKeyboardEvent(key, action)
                    }
                    keys.forEach { service.sendKeyboardEvent(it, InputService.UP) }
                } catch (t: Throwable) {
                    failure.compareAndSet(null, t)
                } finally {
                    done.countDown()
                }
            }

            // Mouse aim + left click + tight-bounds resets thread
            pool.execute {
                try {
                    start.await()
                    for (i in 0 until 250) {
                        service.sendMouseEvent(REL_X, if (i % 3 == 0) 30 else 5)
                        service.sendMouseEvent(REL_Y, if (i % 4 == 0) -30 else 3)
                        if (i % 10 == 0) {
                            service.sendMouseEvent(BTN_MOUSE, 1)
                            service.sendMouseEvent(BTN_MOUSE, 0)
                        }
                    }
                } catch (t: Throwable) {
                    failure.compareAndSet(null, t)
                } finally {
                    done.countDown()
                }
            }

            // Scroll + hover/cursor movement thread
            pool.execute {
                try {
                    start.await()
                    for (i in 0 until 80) {
                        service.injectScroll(100f, 100f, 1.0f)
                        service.injectHoverEvent(20f + i, 30f, 36)
                        Thread.sleep(1)
                    }
                } catch (t: Throwable) {
                    failure.compareAndSet(null, t)
                } finally {
                    done.countDown()
                }
            }

            // Additional simultaneous key press thread
            pool.execute {
                try {
                    start.await()
                    for (i in 0 until 200) {
                        val key = keys[(i + 2) % keys.size]
                        service.sendKeyboardEvent(key, if (i % 3 == 0) InputService.UP else InputService.DOWN)
                    }
                    keys.forEach { service.sendKeyboardEvent(it, InputService.UP) }
                } catch (t: Throwable) {
                    failure.compareAndSet(null, t)
                } finally {
                    done.countDown()
                }
            }

            start.countDown()
            try {
                assertTrue(done.await(20, TimeUnit.SECONDS))
            } finally {
                pool.shutdownNow()
                service.releaseWaylandEvents()
            }
            failure.get()?.let { throw AssertionError("Concurrent InputService dispatch failed", it) }

            // Flush any delayed MouseAimHandler reset callbacks on main looper
            val drained = CountDownLatch(1)
            Handler(Looper.getMainLooper()).postDelayed({ drained.countDown() }, 50)
            assertTrue(drained.await(5, TimeUnit.SECONDS))

            val snapshot = synchronized(recorder.events) { recorder.events.toList() }
            assertTrue("Expected real MotionEvents to be injected", snapshot.isNotEmpty())
            assertTrue("Expected at least one ACTION_SCROLL event", snapshot.any { it.actionMasked == MotionEvent.ACTION_SCROLL })
            assertValidMotionSnapshots(snapshot)
        } finally {
            instrumentation.runOnMainSync {
                try {
                    service.releaseWaylandEvents()
                    service.stop()
                } finally {
                    Input.inputManager = previousManager
                    Input.injectInputEventMethod = previousMethod
                }
            }
        }
    }

    private class RecordingMouseCursorNativeOps : MouseCursorNativeOps {
        val initCalls = mutableListOf<Pair<Int, Int>>()
        val setXCalls = mutableListOf<Int>()
        val setYCalls = mutableListOf<Int>()

        override fun init(service: InputService, width: Int, height: Int): Int {
            initCalls.add(width to height)
            return 1
        }

        override fun setX(service: InputService, x: Int) {
            setXCalls.add(x)
        }

        override fun setY(service: InputService, y: Int) {
            setYCalls.add(y)
        }
    }

    @Test
    fun overlayModeUsesClientCursorWithoutDowngradingWhileSystemModeSkipsClientCursorCallbacks() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val overlayRecorder = MotionRecorder()
        val systemRecorder = MotionRecorder()
        val overlayCursorOps = RecordingMouseCursorNativeOps()
        val systemCursorOps = RecordingMouseCursorNativeOps()
        val previousManager = Input.inputManager
        val previousMethod = Input.injectInputEventMethod

        class TrackingCallback : IRemoteServiceCallback.Stub() {
            val enableCount = AtomicInteger()
            val disableCount = AtomicInteger()
            val setXCount = AtomicInteger()
            val setYCount = AtomicInteger()

            override fun launchEditor() {}
            override fun alertMouseAimActivated() {}
            override fun requestKeymapProfile(): KeymapProfile = KeymapProfile()
            override fun requestKeymapConfig(): KeymapConfig = KeymapConfig(null)
            override fun switchProfiles() {}
            override fun enablePointer() { enableCount.incrementAndGet() }
            override fun disablePointer() { disableCount.incrementAndGet() }
            override fun setCursorX(x: Int) { setXCount.incrementAndGet() }
            override fun setCursorY(y: Int) { setYCount.incrementAndGet() }
            override fun alertKeyboardBlocked(blocked: Boolean) {}
            override fun onWaydroidCaptureFocusLost() {}
            override fun onWaydroidCaptureDisconnected() {}
        }

        val overlayCallback = TrackingCallback()
        val systemCallback = TrackingCallback()
        var overlayService: InputService? = null
        var systemService: InputService? = null

        try {
            instrumentation.runOnMainSync {
                Input.injectInputEventMethod =
                    MotionRecorder::class.java.getMethod("inject", InputEvent::class.java, Int::class.javaPrimitiveType)

                Input.inputManager = overlayRecorder
                val overlayConfig = KeymapConfig(null).apply {
                    inputMode = KeymapConfig.MODE_SHIZUKU
                    pointerMode = KeymapConfig.POINTER_OVERLAY
                }
                overlayService = InputService(
                    profile = KeymapProfile(),
                    keymapConfig = overlayConfig,
                    mCallback = overlayCallback,
                    screenWidth = 800,
                    screenHeight = 600,
                    cursorView = null,
                    isWaylandClient = false,
                    displayId = Display.DEFAULT_DISPLAY,
                    touchpadSessions = TouchpadSessionRegistry(RealTouchpadNativeOps),
                    mouseCursorOps = overlayCursorOps,
                ).also { svc ->
                    svc.moveCursorX(120)
                    svc.moveCursorY(240)
                    svc.injectHoverEvent(120f, 240f, 36)
                    svc.hideCursor()
                }

                assertEquals(1, overlayCallback.enableCount.get())
                assertEquals(1, overlayCallback.setXCount.get())
                assertEquals(1, overlayCallback.setYCount.get())
                assertEquals(1, overlayCallback.disableCount.get())
                assertEquals(1, synchronized(overlayRecorder.events) {
                    overlayRecorder.events.count { it.actionMasked == MotionEvent.ACTION_HOVER_MOVE }
                })
                assertTrue(overlayCursorOps.initCalls.isEmpty())
                assertTrue(overlayCursorOps.setXCalls.isEmpty())
                assertTrue(overlayCursorOps.setYCalls.isEmpty())

                Input.inputManager = systemRecorder
                val systemConfig = KeymapConfig(null).apply {
                    inputMode = KeymapConfig.MODE_SHIZUKU
                    pointerMode = KeymapConfig.POINTER_SYSTEM
                }
                systemService = InputService(
                    profile = KeymapProfile(),
                    keymapConfig = systemConfig,
                    mCallback = systemCallback,
                    screenWidth = 800,
                    screenHeight = 600,
                    cursorView = null,
                    isWaylandClient = false,
                    displayId = Display.DEFAULT_DISPLAY,
                    touchpadSessions = TouchpadSessionRegistry(RealTouchpadNativeOps),
                    mouseCursorOps = systemCursorOps,
                ).also { svc ->
                    svc.moveCursorX(120)
                    svc.moveCursorY(240)
                    svc.injectHoverEvent(120f, 240f, 36)
                    svc.hideCursor()
                }

                assertEquals(0, systemCallback.enableCount.get())
                assertEquals(0, systemCallback.setXCount.get())
                assertEquals(0, systemCallback.setYCount.get())
                assertEquals(0, systemCallback.disableCount.get())
                assertEquals(0, synchronized(systemRecorder.events) {
                    systemRecorder.events.count { it.actionMasked == MotionEvent.ACTION_HOVER_MOVE }
                })
                assertEquals(listOf(800 to 600), systemCursorOps.initCalls)
                assertEquals(listOf(0, 120), systemCursorOps.setXCalls)
                assertEquals(listOf(0, 240), systemCursorOps.setYCalls)
            }
        } finally {
            instrumentation.runOnMainSync {
                try {
                    overlayService?.stop()
                    systemService?.stop()
                } finally {
                    Input.inputManager = previousManager
                    Input.injectInputEventMethod = previousMethod
                }
            }
        }
    }

    private fun assertValidMotionSnapshots(events: List<MotionSnapshot>) {
        val activeIds = mutableSetOf<Int>()
        for ((idx, event) in events.withIndex()) {
            assertEquals("Duplicate pointer IDs at #$idx", event.pointerIds.size, event.pointerIds.toSet().size)
            when (event.actionMasked) {
                MotionEvent.ACTION_SCROLL -> assertEquals(1, event.pointerIds.size)
                MotionEvent.ACTION_HOVER_MOVE -> {
                    assertTrue("Hover injected while activeIds=$activeIds at #$idx", activeIds.isEmpty())
                    assertEquals(1, event.pointerIds.size)
                }
                MotionEvent.ACTION_DOWN -> {
                    assertTrue("ACTION_DOWN while activeIds=$activeIds at #$idx", activeIds.isEmpty())
                    assertEquals(1, event.pointerIds.size)
                    activeIds.add(event.pointerIds[0])
                }
                MotionEvent.ACTION_POINTER_DOWN -> {
                    assertTrue(activeIds.isNotEmpty())
                    assertTrue(
                        "Invalid actionIndex=${event.actionIndex} for count=${event.pointerIds.size} at #$idx",
                        event.actionIndex in event.pointerIds.indices
                    )
                    val newId = event.pointerIds[event.actionIndex]
                    assertFalse("Duplicate pointer ID $newId at #$idx", newId in activeIds)
                    assertEquals(activeIds + newId, event.pointerIds.toSet())
                    activeIds.add(newId)
                }
                MotionEvent.ACTION_MOVE -> {
                    assertTrue(activeIds.isNotEmpty())
                    assertEquals(activeIds, event.pointerIds.toSet())
                }
                MotionEvent.ACTION_POINTER_UP -> {
                    assertTrue(activeIds.size > 1)
                    val liftedId = event.pointerIds[event.actionIndex]
                    assertTrue(liftedId in activeIds)
                    assertEquals(activeIds, event.pointerIds.toSet())
                    activeIds.remove(liftedId)
                }
                MotionEvent.ACTION_UP -> {
                    assertEquals(1, activeIds.size)
                    assertEquals(activeIds, event.pointerIds.toSet())
                    activeIds.clear()
                }
                MotionEvent.ACTION_CANCEL -> {
                    assertEquals(activeIds, event.pointerIds.toSet())
                    activeIds.clear()
                }
                MotionEvent.ACTION_BUTTON_PRESS,
                MotionEvent.ACTION_BUTTON_RELEASE -> {
                    assertEquals(activeIds, event.pointerIds.toSet())
                }
            }
        }
    }
}
