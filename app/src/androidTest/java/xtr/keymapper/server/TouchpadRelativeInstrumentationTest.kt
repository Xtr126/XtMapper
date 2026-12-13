package xtr.keymapper.server

import android.view.Display
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import xtr.keymapper.IRemoteServiceCallback
import xtr.keymapper.keymap.KeymapConfig
import xtr.keymapper.keymap.KeymapProfile

@RunWith(AndroidJUnit4::class)
class TouchpadRelativeInstrumentationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Before
    fun loadNativeLibraries() {
        RemoteService.loadLibraries()
    }

    @Test
    fun relativeTouchpadJniStartStopAndRepeatedStopAreIdempotent() {
        val registry = TouchpadSessionRegistry(RealTouchpadNativeOps)
        val service = createInputService(
            touchpadMode = KeymapConfig.TOUCHPAD_RELATIVE,
            isWaylandClient = false,
            registry = registry,
        )
        try {
            val expectedNonPrivilegedOutcomes = setOf(
                TouchpadStartCodes.STARTED,
                TouchpadStartCodes.NO_DEVICE,
                TouchpadStartCodes.SCAN_ERROR,
                TouchpadStartCodes.ACCESS_ERROR,
                TouchpadStartCodes.ACQUISITION_FAILED,
            )

            val firstStart = service.startNativeTouchpad(KeymapConfig.TOUCHPAD_RELATIVE)
            assertTrue(
                "Unexpected JNI startTouchpadRelative() outcome: $firstStart",
                firstStart in expectedNonPrivilegedOutcomes,
            )

            val expectedFirstStop = if (firstStart == TouchpadStartCodes.STARTED) {
                TouchpadStopCodes.COMPLETED
            } else {
                TouchpadStopCodes.ALREADY_STOPPED
            }
            assertEquals(expectedFirstStop, service.stopNativeTouchpad())
            // Repeated stops must remain idempotent and never report INCOMPLETE or NOT_OWNER.
            assertEquals(TouchpadStopCodes.ALREADY_STOPPED, service.stopNativeTouchpad())
            assertEquals(TouchpadStopCodes.ALREADY_STOPPED, service.stopNativeTouchpad())

            // A failed or stopped run must not leave the native lifecycle wedged in BUSY/STARTING/STOPPING.
            val secondStart = service.startNativeTouchpad(KeymapConfig.TOUCHPAD_RELATIVE)
            assertTrue(
                "Unexpected JNI startTouchpadRelative() outcome on retry: $secondStart",
                secondStart in expectedNonPrivilegedOutcomes,
            )
            val expectedSecondStop = if (secondStart == TouchpadStartCodes.STARTED) {
                TouchpadStopCodes.COMPLETED
            } else {
                TouchpadStopCodes.ALREADY_STOPPED
            }
            assertEquals(expectedSecondStop, service.stopNativeTouchpad())
            assertEquals(TouchpadStopCodes.ALREADY_STOPPED, service.stopNativeTouchpad())
        } finally {
            // Stop the directly started native session even if an assertion above failed
            // or the stop returned INCOMPLETE; handle any retained cleanup outcome explicitly.
            val cleanupStop = service.stopNativeTouchpad()
            if (cleanupStop == TouchpadStopCodes.INCOMPLETE) {
                System.err.println("Native touchpad cleanup remained INCOMPLETE")
            }
            cleanupInputService(service)
            assertTrue(
                "Native touchpad cleanup left unexpected outcome: $cleanupStop",
                cleanupStop != TouchpadStopCodes.NOT_OWNER,
            )
        }
    }

    @Test
    fun inputServiceAndSessionRegistryRecoverCleanlyAcrossRelativeTouchpadSessions() {
        val recorder = RecordingTouchpadNativeOps()
        val registry = TouchpadSessionRegistry(recorder)
        val firstService = createInputService(
            touchpadMode = KeymapConfig.TOUCHPAD_RELATIVE,
            isWaylandClient = false,
            registry = registry,
        )
        val secondService = createInputService(
            touchpadMode = KeymapConfig.TOUCHPAD_RELATIVE,
            isWaylandClient = false,
            registry = registry,
        )
        try {
            firstService.startTouchpad()
            firstService.stopTouchpad()
            firstService.stopTouchpad()

            val outcome = registry.start(firstService, KeymapConfig.TOUCHPAD_RELATIVE)
            val validOutcome = outcome == TouchpadStartOutcome.Started ||
                outcome == TouchpadStartOutcome.NoDevice ||
                (outcome is TouchpadStartOutcome.Failed && outcome.code in setOf(
                    TouchpadStartCodes.SCAN_ERROR,
                    TouchpadStartCodes.ACCESS_ERROR,
                    TouchpadStartCodes.ACQUISITION_FAILED,
                ))
            assertTrue("Unexpected registry relative start outcome: $outcome", validOutcome)

            assertEquals(TouchpadStopOutcome.STOPPED, registry.stop(firstService))
            assertEquals(TouchpadStopOutcome.STOPPED, registry.stop(firstService))

            // Stopping the first session must allow a subsequent InputService session to run.
            recorder.events.clear()
            secondService.startTouchpad()
            secondService.stopTouchpad()
            assertEquals(TouchpadStopOutcome.STOPPED, registry.stop(secondService))

            val acceptedStarts = setOf(
                TouchpadStartCodes.STARTED,
                TouchpadStartCodes.NO_DEVICE,
                TouchpadStartCodes.SCAN_ERROR,
                TouchpadStartCodes.ACCESS_ERROR,
                TouchpadStartCodes.ACQUISITION_FAILED,
            )
            val startIndex = recorder.events.indexOfFirst { it.isStart && it.owner === secondService }
            val stopIndex = recorder.events.indexOfFirst { !it.isStart && it.owner === secondService }
            assertTrue("secondService never invoked native start: ${recorder.events}", startIndex >= 0)
            assertTrue(
                "Unexpected secondService start result: ${recorder.events[startIndex].result}",
                recorder.events[startIndex].result in acceptedStarts,
            )
            if (recorder.events[startIndex].result == TouchpadStartCodes.STARTED) {
                assertTrue("Native stop must follow start: ${recorder.events}", stopIndex > startIndex)
            }
        } finally {
            cleanupInputService(secondService)
            cleanupInputService(firstService)
        }
    }

    @Test
    fun waylandClientDisablesRelativeTouchpadStartupAndAllowsSafeStop() {
        val registry = TouchpadSessionRegistry(RealTouchpadNativeOps)
        val service = createInputService(
            touchpadMode = KeymapConfig.TOUCHPAD_RELATIVE,
            isWaylandClient = true,
            registry = registry,
        )
        try {
            service.startTouchpad()
            assertEquals(TouchpadStopCodes.ALREADY_STOPPED, service.stopNativeTouchpad())
            service.stopTouchpad()
            service.stopTouchpad()
            assertEquals(TouchpadStopOutcome.STOPPED, registry.stop(service))
        } finally {
            cleanupInputService(service)
        }
    }

    @Test
    fun unsupportedTouchpadModeIsRejectedBeforeJniCall() {
        val registry = TouchpadSessionRegistry(RealTouchpadNativeOps)
        val service = createInputService(
            touchpadMode = KeymapConfig.TOUCHPAD_DISABLED,
            isWaylandClient = false,
            registry = registry,
        )
        try {
            assertThrows(IllegalStateException::class.java) {
                service.startNativeTouchpad(KeymapConfig.TOUCHPAD_DISABLED)
            }
            assertEquals(TouchpadStopCodes.ALREADY_STOPPED, service.stopNativeTouchpad())
        } finally {
            cleanupInputService(service)
        }
    }

    private class RecordingTouchpadNativeOps : TouchpadNativeOps<InputService> {
        data class Event(val isStart: Boolean, val owner: InputService, val result: Int)

        val events = java.util.concurrent.CopyOnWriteArrayList<Event>()

        override fun start(owner: InputService, mode: Int): Int =
            RealTouchpadNativeOps.start(owner, mode).also { events += Event(true, owner, it) }

        override fun stop(owner: InputService): Int =
            RealTouchpadNativeOps.stop(owner).also { events += Event(false, owner, it) }
    }

    private fun createInputService(
        touchpadMode: Int,
        isWaylandClient: Boolean,
        registry: TouchpadSessionRegistry<InputService>,
    ): InputService {
        lateinit var service: InputService
        instrumentation.runOnMainSync {
            val config = KeymapConfig(null).apply {
                usePhysicalWaylandShortcuts = true
                pointerMode = KeymapConfig.POINTER_SYSTEM
                blockKeyboardInput = false
                touchpadInputMode = touchpadMode
            }
            service = InputService(
                KeymapProfile(),
                config,
                IRemoteServiceCallback.Default(),
                800,
                600,
                null,
                isWaylandClient,
                Display.DEFAULT_DISPLAY,
                registry,
            )
        }
        return service
    }

    private fun cleanupInputService(service: InputService) {
        instrumentation.runOnMainSync {
            service.stopTouchpad()
            service.stop()
        }
    }
}
