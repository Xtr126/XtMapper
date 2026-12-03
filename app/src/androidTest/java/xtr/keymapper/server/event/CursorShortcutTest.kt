package xtr.keymapper.server.event

import android.view.Display
import android.view.InputEvent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import xtr.keymapper.IRemoteServiceCallback
import xtr.keymapper.InputEventCodes.KEY_C
import xtr.keymapper.InputEventCodes.KEY_GRAVE
import xtr.keymapper.keymap.KeymapConfig
import xtr.keymapper.keymap.KeymapProfile
import xtr.keymapper.keymap.element.Camera
import xtr.keymapper.keymap.element.MouseAimConfig
import xtr.keymapper.server.Input
import xtr.keymapper.server.InputService
import xtr.keymapper.server.RealTouchpadNativeOps
import xtr.keymapper.server.TouchpadSessionRegistry
import xtr.keymapper.server.WaydroidInputReleaseTest.InputRecorder

@RunWith(AndroidJUnit4::class)
class CursorShortcutTest {
    @Test
    fun graveTogglesVisibilityWithoutActivatingAimAndResetsOnInputRelease() {
        withService { service ->
            val mouse = service.mouseEventHandler
            mouse.canToggleStandaloneCursor = { true }
            mouse.canActivateAim = { false }

            service.press(KEY_GRAVE)
            assertTrue(mouse.isStandaloneCursorHidden)
            assertFalse(mouse.mouseAimActive)
            service.press(KEY_GRAVE)
            assertFalse(mouse.isStandaloneCursorHidden)

            service.onWaylandKey(KEY_GRAVE, true)
            assertTrue(mouse.isStandaloneCursorHidden)
            service.releaseWaylandEvents()
            assertFalse(mouse.isStandaloneCursorHidden)
            service.onWaylandKey(KEY_GRAVE, false)
            assertFalse(mouse.isStandaloneCursorHidden)
        }
    }

    @Test
    fun graveRequiresCursorShapeSupportForStandaloneHide() {
        withService { service ->
            service.press(KEY_GRAVE)
            assertFalse(service.mouseEventHandler.isStandaloneCursorHidden)
            assertFalse(service.mouseEventHandler.mouseAimActive)
        }
    }

    @Test
    fun configuredAimWithNoRelativeSupportDoesNotFallBackToHiding() {
        withService(KeymapProfile().apply { mouseAimConfig = MouseAimConfig() }) { service ->
            val mouse = service.mouseEventHandler
            mouse.canToggleStandaloneCursor = { true }
            mouse.canActivateAim = { false }
            service.press(KEY_GRAVE)
            assertFalse(mouse.isStandaloneCursorHidden)
            assertFalse(mouse.mouseAimActive)
        }
    }

    @Test
    fun graveTogglesConfiguredAimOncePerPressWhenAlsoThePrimaryBinding() {
        withService(KeymapProfile().apply { mouseAimConfig = MouseAimConfig() }) { service ->
            service.keymapConfig.mouseAimShortcutKey = "KEY_GRAVE"
            service.keymapConfig.mouseAimToggle = true
            service.press(KEY_GRAVE)
            assertTrue(service.mouseEventHandler.mouseAimActive)
            assertFalse(service.mouseEventHandler.isStandaloneCursorHidden)
            service.press(KEY_GRAVE)
            assertFalse(service.mouseEventHandler.mouseAimActive)
        }
    }

    @Test
    fun graveLeavesActiveCameraAloneWithOrWithoutAnAimRule() {
        for (aim in listOf(null, MouseAimConfig())) {
            val profile = KeymapProfile().apply {
                camera = Camera().apply { triggerKeyCode = "KEY_C" }
                mouseAimConfig = aim
            }
            withService(profile) { service ->
                val mouse = service.mouseEventHandler
                mouse.canToggleStandaloneCursor = { true }
                service.press(KEY_C)
                assertTrue(mouse.mouseAimActive)
                service.press(KEY_GRAVE)
                assertTrue(mouse.mouseAimActive)
                assertFalse(mouse.isStandaloneCursorHidden)
                service.press(KEY_C)
                assertFalse(mouse.mouseAimActive)
            }
        }
    }

    @Test
    fun graveStillWorksAsAHoldCameraBinding() {
        val profile = KeymapProfile().apply {
            camera = Camera().apply {
                triggerKeyCode = "KEY_GRAVE"
                toggle = false
            }
        }
        withService(profile) { service ->
            service.mouseEventHandler.canToggleStandaloneCursor = { true }
            service.onWaylandKey(KEY_GRAVE, true)
            assertTrue(service.mouseEventHandler.mouseAimActive)
            service.onWaylandKey(KEY_GRAVE, false)
            assertFalse(service.mouseEventHandler.mouseAimActive)
            assertFalse(service.mouseEventHandler.isStandaloneCursorHidden)
        }
    }

    private fun InputService.press(code: Int) {
        onWaylandKey(code, true)
        onWaylandKey(code, false)
    }

    private fun withService(profile: KeymapProfile = KeymapProfile(), test: (InputService) -> Unit) {
        var result = Result.success(Unit)
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            result = runCatching { runWithService(profile, test) }
        }
        result.getOrThrow()
    }

    private fun runWithService(profile: KeymapProfile, test: (InputService) -> Unit) {
        val previousManager = Input.inputManager
        val previousMethod = Input.injectInputEventMethod
        try {
            Input.inputManager = InputRecorder()
            Input.injectInputEventMethod = InputRecorder::class.java.getMethod(
                "inject", InputEvent::class.java, Int::class.javaPrimitiveType,
            )
            val config = KeymapConfig(null).apply {
                usePhysicalWaylandShortcuts = true
                keyGraveMouseAim = true
                graveMouseAimShortcutKey = "KEY_GRAVE"
            }
            val service = InputService(
                profile, config, IRemoteServiceCallback.Default(), 800, 600,
                null, true, Display.DEFAULT_DISPLAY, TouchpadSessionRegistry(RealTouchpadNativeOps),
            )
            try {
                test(service)
            } finally {
                service.releaseWaylandEvents()
                service.stop()
            }
        } finally {
            Input.inputManager = previousManager
            Input.injectInputEventMethod = previousMethod
        }
    }
}
