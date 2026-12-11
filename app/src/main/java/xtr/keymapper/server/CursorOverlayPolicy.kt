package xtr.keymapper.server

import android.os.Build
import android.view.WindowManager
import xtr.keymapper.keymap.KeymapConfig

internal object CursorOverlayPolicy {
    fun shouldAttemptServerCursorOverlay(
        sdkInt: Int,
        myUid: Int,
        appUid: Int?,
        pointerMode: Int,
        isNativeWayland: Boolean,
        serverCursorUnavailable: Boolean,
    ): Boolean {
        if (isNativeWayland) return false
        if (pointerMode == KeymapConfig.POINTER_SYSTEM) return false
        if (serverCursorUnavailable) return false
        if (sdkInt >= Build.VERSION_CODES.VANILLA_ICE_CREAM && (appUid == null || myUid != appUid)) {
            return false
        }
        return true
    }

    fun isExpectedServerCursorRejection(error: Throwable): Boolean {
        var current: Throwable? = error
        while (current != null) {
            if (current is IllegalStateException ||
                current is SecurityException ||
                current is WindowManager.BadTokenException
            ) {
                return true
            }
            current = current.cause
        }
        return false
    }

    fun usesUinputCursor(pointerMode: Int, usesHostCursor: Boolean): Boolean =
        !usesHostCursor && pointerMode != KeymapConfig.POINTER_OVERLAY

    fun usesOverlayCursor(pointerMode: Int, usesHostCursor: Boolean): Boolean =
        !usesHostCursor && pointerMode != KeymapConfig.POINTER_SYSTEM

    fun usesTouchHover(pointerMode: Int): Boolean =
        pointerMode == KeymapConfig.POINTER_OVERLAY
}
