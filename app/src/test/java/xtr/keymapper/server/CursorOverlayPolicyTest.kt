package xtr.keymapper.server

import android.os.Build
import android.view.WindowManager
import org.junit.Assert.assertEquals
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
                isNativeWayland = false,
                serverCursorUnavailable = false,
            )
        )
        assertFalse(
            CursorOverlayPolicy.shouldAttemptServerCursorOverlay(
                sdkInt = 36,
                myUid = 2000,
                appUid = 10250,
                isNativeWayland = false,
                serverCursorUnavailable = false,
            )
        )
        assertFalse(
            CursorOverlayPolicy.shouldAttemptServerCursorOverlay(
                sdkInt = 36,
                myUid = 10250,
                appUid = null,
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
                isNativeWayland = false,
                serverCursorUnavailable = false,
            )
        )
        assertTrue(
            CursorOverlayPolicy.shouldAttemptServerCursorOverlay(
                sdkInt = Build.VERSION_CODES.UPSIDE_DOWN_CAKE,
                myUid = 0,
                appUid = 10250,
                isNativeWayland = false,
                serverCursorUnavailable = false,
            )
        )
        assertFalse(
            CursorOverlayPolicy.shouldAttemptServerCursorOverlay(
                sdkInt = Build.VERSION_CODES.UPSIDE_DOWN_CAKE,
                myUid = 0,
                appUid = 10250,
                isNativeWayland = false,
                serverCursorUnavailable = true,
            )
        )
    }

    @Test
    fun skipsServerOverlayForNativeWayland() {
        assertFalse(
            CursorOverlayPolicy.shouldAttemptServerCursorOverlay(
                sdkInt = Build.VERSION_CODES.TIRAMISU,
                myUid = 2000,
                appUid = 10250,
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
    fun usesOverlayCursorOnlyWhenHostCursorIsInactiveAndDefaultsConfigToOverlay() {
        assertTrue(CursorOverlayPolicy.usesOverlayCursor(usesHostCursor = false))
        assertFalse(CursorOverlayPolicy.usesOverlayCursor(usesHostCursor = true))
        assertEquals(KeymapConfig.POINTER_OVERLAY, KeymapConfig(null).pointerMode)
    }
}
