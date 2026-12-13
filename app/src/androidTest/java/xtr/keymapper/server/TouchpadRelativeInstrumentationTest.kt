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
            cleanupInputService(service)
        }
    }

    @Test
    fun inputServiceAndSessionRegistryRecoverCleanlyAcrossRelativeTouchpadSessions() {
        val registry = TouchpadSessionRegistry(RealTouchpadNativeOps)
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
            secondService.startTouchpad()
            secondService.stopTouchpad()
            assertEquals(TouchpadStopOutcome.STOPPED, registry.stop(secondService))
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
