package xtr.keymapper.server

import android.os.Build
import android.view.WindowManager
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import xtr.keymapper.keymap.KeymapConfig

class CursorOverlayPolicyTest {

    @Test
    fun skipsServerOverlayOnAndroid15PlusOutsideAppUid() {
        assertFalse(
            CursorOverlayPolicy.shouldAttemptServerCursorOverlay(
                sdkInt = Build.VERSION_CODES.VANILLA_ICE_CREAM,
                myUid = 0,
                appUid = 10250,
                pointerMode = KeymapConfig.POINTER_OVERLAY,
                isNativeWayland = false,
                serverCursorUnavailable = false,
            )
        )
        assertFalse(
            CursorOverlayPolicy.shouldAttemptServerCursorOverlay(
                sdkInt = 36,
                myUid = 2000,
                appUid = 10250,
                pointerMode = KeymapConfig.POINTER_COMBINED,
                isNativeWayland = false,
                serverCursorUnavailable = false,
            )
        )
        assertFalse(
            CursorOverlayPolicy.shouldAttemptServerCursorOverlay(
                sdkInt = 36,
                myUid = 10250,
                appUid = null,
                pointerMode = KeymapConfig.POINTER_OVERLAY,
                isNativeWayland = false,
                serverCursorUnavailable = false,
            )
        )
    }

    @Test
    fun allowsInProcessSystemAppAndPreAndroid15ProbeUntilRejected() {
        assertTrue(
            CursorOverlayPolicy.shouldAttemptServerCursorOverlay(
                sdkInt = 36,
                myUid = 10250,
                appUid = 10250,
                pointerMode = KeymapConfig.POINTER_OVERLAY,
                isNativeWayland = false,
                serverCursorUnavailable = false,
            )
        )
        assertTrue(
            CursorOverlayPolicy.shouldAttemptServerCursorOverlay(
                sdkInt = Build.VERSION_CODES.UPSIDE_DOWN_CAKE,
                myUid = 0,
                appUid = 10250,
                pointerMode = KeymapConfig.POINTER_OVERLAY,
                isNativeWayland = false,
                serverCursorUnavailable = false,
            )
        )
        assertFalse(
            CursorOverlayPolicy.shouldAttemptServerCursorOverlay(
                sdkInt = Build.VERSION_CODES.UPSIDE_DOWN_CAKE,
                myUid = 0,
                appUid = 10250,
                pointerMode = KeymapConfig.POINTER_OVERLAY,
                isNativeWayland = false,
                serverCursorUnavailable = true,
            )
        )
    }

    @Test
    fun skipsServerOverlayForSystemPointerAndNativeWayland() {
        assertFalse(
            CursorOverlayPolicy.shouldAttemptServerCursorOverlay(
                sdkInt = Build.VERSION_CODES.TIRAMISU,
                myUid = 0,
                appUid = 10250,
                pointerMode = KeymapConfig.POINTER_SYSTEM,
                isNativeWayland = false,
                serverCursorUnavailable = false,
            )
        )
        assertFalse(
            CursorOverlayPolicy.shouldAttemptServerCursorOverlay(
                sdkInt = Build.VERSION_CODES.TIRAMISU,
                myUid = 2000,
                appUid = 10250,
                pointerMode = KeymapConfig.POINTER_OVERLAY,
                isNativeWayland = true,
                serverCursorUnavailable = false,
            )
        )
    }

    @Test
    fun classifiesExpectedWindowManagerRejections() {
        assertTrue(CursorOverlayPolicy.isExpectedServerCursorRejection(IllegalStateException("Unknown pid=7898 uid=0")))
        assertTrue(CursorOverlayPolicy.isExpectedServerCursorRejection(SecurityException("Permission denied")))
        assertTrue(CursorOverlayPolicy.isExpectedServerCursorRejection(WindowManager.BadTokenException("Invalid token")))
        assertTrue(
            CursorOverlayPolicy.isExpectedServerCursorRejection(
                RuntimeException("wrapped", IllegalStateException("Unknown pid=7898 uid=0"))
            )
        )
        assertFalse(CursorOverlayPolicy.isExpectedServerCursorRejection(NullPointerException("boom")))
    }

    @Test
    fun pointerModeHelpersPreserveOverlayOnlyAndSystemOnlySemantics() {
        // POINTER_OVERLAY: overlay only, touch hover, no uinput
        assertTrue(CursorOverlayPolicy.usesOverlayCursor(KeymapConfig.POINTER_OVERLAY, usesHostCursor = false))
        assertFalse(CursorOverlayPolicy.usesUinputCursor(KeymapConfig.POINTER_OVERLAY, usesHostCursor = false))
        assertTrue(CursorOverlayPolicy.usesTouchHover(KeymapConfig.POINTER_OVERLAY))

        // POINTER_COMBINED: overlay + uinput, no touch hover
        assertTrue(CursorOverlayPolicy.usesOverlayCursor(KeymapConfig.POINTER_COMBINED, usesHostCursor = false))
        assertTrue(CursorOverlayPolicy.usesUinputCursor(KeymapConfig.POINTER_COMBINED, usesHostCursor = false))
        assertFalse(CursorOverlayPolicy.usesTouchHover(KeymapConfig.POINTER_COMBINED))

        // POINTER_SYSTEM: uinput only, no overlay, no touch hover
        assertFalse(CursorOverlayPolicy.usesOverlayCursor(KeymapConfig.POINTER_SYSTEM, usesHostCursor = false))
        assertTrue(CursorOverlayPolicy.usesUinputCursor(KeymapConfig.POINTER_SYSTEM, usesHostCursor = false))
        assertFalse(CursorOverlayPolicy.usesTouchHover(KeymapConfig.POINTER_SYSTEM))

        // Host cursor (Wayland): neither uinput nor Android overlay
        assertFalse(CursorOverlayPolicy.usesOverlayCursor(KeymapConfig.POINTER_COMBINED, usesHostCursor = true))
        assertFalse(CursorOverlayPolicy.usesUinputCursor(KeymapConfig.POINTER_COMBINED, usesHostCursor = true))
    }
}
