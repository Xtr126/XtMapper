package xtr.keymapper.server

import android.os.Build
import android.view.WindowManager

internal object CursorOverlayPolicy {
    fun shouldAttemptServerCursorOverlay(
        sdkInt: Int,
        myUid: Int,
        appUid: Int?,
        isNativeWayland: Boolean,
        serverCursorUnavailable: Boolean,
    ): Boolean {
        if (isNativeWayland) return false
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

    fun usesOverlayCursor(usesHostCursor: Boolean): Boolean = !usesHostCursor
}
