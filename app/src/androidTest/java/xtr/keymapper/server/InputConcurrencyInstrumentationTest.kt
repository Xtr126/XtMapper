package xtr.keymapper.server

import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.InputEvent
import android.view.MotionEvent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.genymobile.scrcpy.PointersState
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
import kotlin.math.abs

@RunWith(AndroidJUnit4::class)
class InputConcurrencyInstrumentationTest {

    data class MotionSnapshot(
        val action: Int,
        val actionMasked: Int,
        val actionIndex: Int,
        val pointerIds: List<Int>,
        val actionX: Float = 0f,
        val actionY: Float = 0f,
    )

    class MotionRecorder {
        val events = mutableListOf<MotionSnapshot>()

        @Suppress("unused")
        fun inject(event: InputEvent, mode: Int) {
            val motion = event as MotionEvent
            val ids = (0 until motion.pointerCount).map { idx -> motion.getPointerId(idx) }
            val actionIdx = if (motion.pointerCount > 0) {
                motion.actionIndex.coerceIn(0, motion.pointerCount - 1)
            } else {
                0
            }
            val x = if (motion.pointerCount > 0) motion.getX(actionIdx) else 0f
            val y = if (motion.pointerCount > 0) motion.getY(actionIdx) else 0f
            synchronized(events) {
                events.add(
                    MotionSnapshot(
                        action = motion.action,
                        actionMasked = motion.actionMasked,
                        actionIndex = motion.actionIndex,
                        pointerIds = ids,
                        actionX = x,
                        actionY = y,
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

    @Test
    fun overlayModeUsesClientCursorAndHoverWhileHostCursorSkipsClientCallbacks() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val overlayRecorder = MotionRecorder()
        val hostCursorRecorder = MotionRecorder()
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
        val hostCursorCallback = TrackingCallback()
        var overlayService: InputService? = null
        var hostCursorService: InputService? = null

        try {
            instrumentation.runOnMainSync {
                Input.injectInputEventMethod =
                    MotionRecorder::class.java.getMethod("inject", InputEvent::class.java, Int::class.javaPrimitiveType)

                Input.inputManager = overlayRecorder
                val overlayConfig = KeymapConfig(null).apply {
                    inputMode = KeymapConfig.MODE_SHIZUKU
                    usePhysicalWaylandShortcuts = false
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

                Input.inputManager = hostCursorRecorder
                val hostCursorConfig = KeymapConfig(null).apply {
                    inputMode = KeymapConfig.MODE_SHIZUKU
                    usePhysicalWaylandShortcuts = true
                }
                hostCursorService = InputService(
                    profile = KeymapProfile(),
                    keymapConfig = hostCursorConfig,
                    mCallback = hostCursorCallback,
                    screenWidth = 800,
                    screenHeight = 600,
                    cursorView = null,
                    isWaylandClient = false,
                    displayId = Display.DEFAULT_DISPLAY,
                    touchpadSessions = TouchpadSessionRegistry(RealTouchpadNativeOps),
                ).also { svc ->
                    svc.moveCursorX(120)
                    svc.moveCursorY(240)
                    svc.injectHoverEvent(120f, 240f, 36)
                    svc.hideCursor()
                }

                assertEquals(0, hostCursorCallback.enableCount.get())
                assertEquals(0, hostCursorCallback.setXCount.get())
                assertEquals(0, hostCursorCallback.setYCount.get())
                assertEquals(0, hostCursorCallback.disableCount.get())
                assertEquals(1, synchronized(hostCursorRecorder.events) {
                    hostCursorRecorder.events.count { it.actionMasked == MotionEvent.ACTION_HOVER_MOVE }
                })
            }
        } finally {
            instrumentation.runOnMainSync {
                try {
                    overlayService?.stop()
                    hostCursorService?.stop()
                } finally {
                    Input.inputManager = previousManager
                    Input.injectInputEventMethod = previousMethod
                }
            }
        }
    }

    @Test
    fun reloadKeymapStopsRetiredAimRetriesAndAllowsNewAimHandlerToRetry() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val recorder = MotionRecorder()
        val previousManager = Input.inputManager
        val previousMethod = Input.injectInputEventMethod

        class ReloadableCallback(
            @Volatile var profile: KeymapProfile,
            @Volatile var config: KeymapConfig,
        ) : IRemoteServiceCallback.Stub() {
            override fun launchEditor() {}
            override fun alertMouseAimActivated() {}
            override fun requestKeymapProfile(): KeymapProfile = profile
            override fun requestKeymapConfig(): KeymapConfig = config
            override fun switchProfiles() {}
            override fun enablePointer() {}
            override fun disablePointer() {}
            override fun setCursorX(x: Int) {}
            override fun setCursorY(y: Int) {}
            override fun alertKeyboardBlocked(blocked: Boolean) {}
            override fun onWaydroidCaptureFocusLost() {}
            override fun onWaydroidCaptureDisconnected() {}
        }

        fun hasDownAt(targetX: Float, targetY: Float): Boolean = synchronized(recorder.events) {
            recorder.events.any {
                (it.actionMasked == MotionEvent.ACTION_DOWN || it.actionMasked == MotionEvent.ACTION_POINTER_DOWN) &&
                    abs(it.actionX - targetX) < 1f && abs(it.actionY - targetY) < 1f
            }
        }

        fun awaitMainLooper(delayMs: Long) {
            val latch = CountDownLatch(1)
            Handler(Looper.getMainLooper()).postDelayed({ latch.countDown() }, delayMs)
            assertTrue(latch.await(5, TimeUnit.SECONDS))
        }

        val profile1 = KeymapProfile().apply {
            mouseAimConfig = MouseAimConfig(100f, 100f, 50f, 50f, 40f, 40f, true, 1f, 1f, false)
        }
        val config = KeymapConfig(null).apply {
            inputMode = KeymapConfig.MODE_SHIZUKU
            usePhysicalWaylandShortcuts = false
            swipeDelayMs = 2
        }
        val callback = ReloadableCallback(profile1, config)
        var service: InputService? = null

        try {
            instrumentation.runOnMainSync {
                Input.inputManager = recorder
                Input.injectInputEventMethod =
                    MotionRecorder::class.java.getMethod("inject", InputEvent::class.java, Int::class.javaPrimitiveType)
                service = InputService(
                    profile = profile1,
                    keymapConfig = config,
                    mCallback = callback,
                    screenWidth = 1000,
                    screenHeight = 1000,
                    cursorView = null,
                    isWaylandClient = false,
                    displayId = Display.DEFAULT_DISPLAY,
                    touchpadSessions = TouchpadSessionRegistry(RealTouchpadNativeOps),
                )
                val svc = checkNotNull(service)
                for (i in 0 until PointersState.MAX_POINTERS) {
                    assertTrue(svc.injectEvent(10f + i, 10f, InputService.DOWN, 100 + i))
                }
                assertTrue(svc.mouseEventHandler.triggerMouseAim())
            }

            // Let handler 1's reset DOWN execute, get rejected, and enter its 10ms retry loop.
            awaitMainLooper(30)
            assertFalse("Profile 1 aim DOWN should be rejected while all pointer slots are full", hasDownAt(100f, 100f))

            val profile2 = KeymapProfile().apply {
                mouseAimConfig = MouseAimConfig(600f, 600f, 50f, 50f, 40f, 40f, true, 1f, 1f, false)
            }
            callback.profile = profile2
            instrumentation.runOnMainSync {
                val svc = checkNotNull(service)
                svc.reloadKeymap()
                assertFalse(svc.mouseEventHandler.mouseAimActive)
                for (i in 0 until PointersState.MAX_POINTERS) {
                    svc.injectEvent(10f + i, 10f, InputService.UP, 100 + i)
                }
            }

            awaitMainLooper(50)
            assertFalse("Retired Profile 1 aim handler must not retry after reloadKeymap()", hasDownAt(100f, 100f))

            instrumentation.runOnMainSync {
                val svc = checkNotNull(service)
                for (i in 0 until PointersState.MAX_POINTERS) {
                    assertTrue(svc.injectEvent(10f + i, 10f, InputService.DOWN, 100 + i))
                }
                assertTrue(svc.mouseEventHandler.triggerMouseAim())
            }

            awaitMainLooper(30)
            assertFalse("Profile 2 aim DOWN should remain blocked while all pointer slots are full", hasDownAt(600f, 600f))

            instrumentation.runOnMainSync {
                checkNotNull(service).injectEvent(10f, 10f, InputService.UP, 100)
            }

            val deadlineMs = System.currentTimeMillis() + 1_000L
            while (!hasDownAt(600f, 600f) && System.currentTimeMillis() < deadlineMs) {
                Thread.sleep(10)
            }
            assertTrue("Active Profile 2 aim handler should retry and acquire the freed slot", hasDownAt(600f, 600f))
            assertFalse("Retired Profile 1 aim handler must never fire after Profile 2 activates", hasDownAt(100f, 100f))
        } finally {
            instrumentation.runOnMainSync {
                try {
                    service?.let { svc ->
                        for (i in 0 until PointersState.MAX_POINTERS) {
                            svc.injectEvent(10f + i, 10f, InputService.UP, 100 + i)
                        }
                        svc.stop()
                    }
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
