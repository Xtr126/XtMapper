package xtr.keymapper.server

import android.view.Display
import android.view.InputEvent
import android.view.MotionEvent
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import xtr.keymapper.IRemoteServiceCallback
import xtr.keymapper.keymap.KeymapConfig
import xtr.keymapper.keymap.KeymapProfile
import xtr.keymapper.keymap.KeymapProfiles
import xtr.keymapper.wayland.WaylandCaptureNative

class WaydroidInputReleaseTest {
    @Test
    fun onlyKeyboardFocusLossOnAMappedSessionStopsCapture() {
        val mapped = WaylandCaptureNative.CONNECTED or WaylandCaptureNative.MAPPED
        val pointer = WaylandCaptureNative.POINTER_FOCUS
        val keyboard = WaylandCaptureNative.KEYBOARD_FOCUS
        val focused = mapped or pointer or keyboard

        assertTrue(lostWaydroidKeyboardFocus(focused, mapped or pointer))
        assertFalse(lostWaydroidKeyboardFocus(focused, mapped or keyboard))
        assertFalse(lostWaydroidKeyboardFocus(mapped, mapped or pointer))
        assertFalse(lostWaydroidKeyboardFocus(focused, WaylandCaptureNative.CONNECTED))
        assertFalse(lostWaydroidKeyboardFocus(focused, 0))
    }

    @Test
    fun capturedKeysDriveTapAndDpadWithoutAnEvdevGrab() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val recorder = InputRecorder()
        val keyX = 45 // Linux KEY_X
        val keyW = 17 // Linux KEY_W
        val previousManager = Input.inputManager
        val previousMethod = Input.injectInputEventMethod
        var service: InputService? = null
        try {
            instrumentation.runOnMainSync {
                Input.inputManager = recorder
                Input.injectInputEventMethod =
                    InputRecorder::class.java.getMethod("inject", InputEvent::class.java, Int::class.javaPrimitiveType)
                val profile = KeymapProfiles.parse(setOf(
                    "KEY_X 100 200 0",
                    "DPAD 100 100 100 100 150 150 30 KEY_W KEY_S KEY_A KEY_D",
                ))
                val config = KeymapConfig(null).apply { usePhysicalWaylandShortcuts = true }
                val inputService = InputService(
                    profile, config, IRemoteServiceCallback.Default(), 800, 600,
                    null, true, Display.DEFAULT_DISPLAY, TouchpadSessionRegistry(RealTouchpadNativeOps),
                )
                service = inputService
                assertFalse(inputService.isKeyboardBlocked)
                inputService.onWaylandKey(keyX, true)
                inputService.onWaylandKey(keyX, false)
            }
            assertEquals(MotionEvent.ACTION_DOWN, recorder.nextAction())
            assertEquals(MotionEvent.ACTION_UP, recorder.nextAction())

            instrumentation.runOnMainSync { checkNotNull(service).onWaylandKey(keyW, true) }
            assertEquals(MotionEvent.ACTION_DOWN, recorder.nextAction())
            assertEquals(MotionEvent.ACTION_MOVE, recorder.nextAction())
            instrumentation.runOnMainSync { checkNotNull(service).onWaylandKey(keyW, false) }
            assertEquals(MotionEvent.ACTION_UP, recorder.nextAction())
        } finally {
            instrumentation.runOnMainSync {
                try {
                    service?.apply {
                        releaseWaylandEvents()
                        stop()
                    }
                } finally {
                    Input.inputManager = previousManager
                    Input.injectInputEventMethod = previousMethod
                }
            }
        }
    }

    class InputRecorder {
        private val actions = LinkedBlockingQueue<Int>()

        @Suppress("unused")
        fun inject(event: InputEvent, mode: Int) {
            actions.add((event as MotionEvent).actionMasked)
        }

        fun nextAction(): Int = checkNotNull(actions.poll(3, TimeUnit.SECONDS)) {
            "No touch event received"
        }
    }

    @Test
    fun releasingWaydroidInputStopsScrollWorkerAndAllowsFreshInput() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val originalThreads = Thread.getAllStackTraces().keys
        lateinit var service: InputService
        instrumentation.runOnMainSync {
            val config = KeymapConfig(null).apply {
                usePhysicalWaylandShortcuts = true
                pointerMode = KeymapConfig.POINTER_SYSTEM
            }
            service = InputService(
                KeymapProfile(), config, IRemoteServiceCallback.Default(), 800, 600,
                null, true, Display.DEFAULT_DISPLAY, TouchpadSessionRegistry(RealTouchpadNativeOps),
            )
        }
        try {
            repeat(2) {
                instrumentation.runOnMainSync {
                    // Queue an idle scroll so the Android worker starts without injecting input.
                    service.injectScroll(10f, 20f, 0f)
                }
                val worker = Thread.getAllStackTraces().keys.singleOrNull {
                    it.name == "xtmapper-scroll" && it !in originalThreads
                }
                assertNotNull("Each active input session should get a scroll worker on demand", worker)
                instrumentation.runOnMainSync { service.releaseWaylandEvents() }
                checkNotNull(worker).join(2_000)
                assertFalse("Input release should terminate the scroll worker", worker.isAlive)
            }
        } finally {
            instrumentation.runOnMainSync {
                service.releaseWaylandEvents()
                service.stop()
            }
        }
    }
}
