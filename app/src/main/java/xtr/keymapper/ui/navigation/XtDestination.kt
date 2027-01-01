package xtr.keymapper.ui.navigation

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.DesktopWindows
import androidx.compose.material.icons.filled.Gamepad
import androidx.compose.material.icons.filled.ImportExport
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Usb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable
import xtr.keymapper.R

@Serializable
sealed interface XtDestination : NavKey {
    @Serializable
    data object Status : XtDestination

    @Serializable
    data object Profiles : XtDestination

    @Serializable
    data object VirtualDesktop : XtDestination

    @Serializable
    data object Hardware : XtDestination

    @Serializable
    data object ImportExport : XtDestination

    @Serializable
    data object Logs : XtDestination

    @Serializable
    data object Settings : XtDestination

    @Serializable
    data object Help : XtDestination

    companion object {
        val allDestinations: List<XtDestination> = listOf(
            Status,
            Profiles,
            VirtualDesktop,
            Settings,
            ImportExport,
            Logs,
            Hardware,
            Help,
        )

        val primaryCompactDestinations: List<XtDestination> = listOf(
            Status,
            Profiles,
            VirtualDesktop,
            Settings,
        )

        val secondaryDrawerDestinations: List<XtDestination> = listOf(
            ImportExport,
            Logs,
            Hardware,
            Help,
        )

        fun byShortcutIndex(index: Int): XtDestination? = allDestinations.getOrNull(index - 1)
    }
}

@get:StringRes
internal val XtDestination.labelRes: Int
    get() = when (this) {
        XtDestination.Status -> R.string.nav_status
        XtDestination.Profiles -> R.string.nav_profiles
        XtDestination.VirtualDesktop -> R.string.nav_virtual_desktop
        XtDestination.Hardware -> R.string.nav_hardware
        XtDestination.ImportExport -> R.string.nav_import_export
        XtDestination.Logs -> R.string.nav_logs
        XtDestination.Settings -> R.string.nav_settings
        XtDestination.Help -> R.string.nav_help
    }

internal val XtDestination.icon: ImageVector
    get() = when (this) {
        XtDestination.Status -> Icons.Default.Home
        XtDestination.Profiles -> Icons.Default.Gamepad
        XtDestination.VirtualDesktop -> Icons.Default.DesktopWindows
        XtDestination.Hardware -> Icons.Default.Usb
        XtDestination.ImportExport -> Icons.Default.ImportExport
        XtDestination.Logs -> Icons.AutoMirrored.Filled.ReceiptLong
        XtDestination.Settings -> Icons.Default.Settings
        XtDestination.Help -> Icons.AutoMirrored.Filled.HelpOutline
    }

internal val XtDestination.isPrimaryOnCompact: Boolean
    get() = this in XtDestination.primaryCompactDestinations

internal val XtDestination.shortcutHint: String
    get() = when (this) {
        XtDestination.Status -> "Ctrl+1"
        XtDestination.Profiles -> "Ctrl+2"
        XtDestination.VirtualDesktop -> "Ctrl+3"
        XtDestination.Settings -> "Ctrl+4"
        XtDestination.ImportExport -> "Ctrl+5"
        XtDestination.Logs -> "Ctrl+6"
        XtDestination.Hardware -> "Ctrl+7"
        XtDestination.Help -> "Ctrl+8 / F1"
    }

enum class AdaptiveNavLayout {
    COMPACT_BAR_WITH_MODAL_DRAWER,
    MEDIUM_RAIL,
    EXPANDED_PERMANENT_DRAWER,
}

object AdaptiveNavigationPolicy {
    const val MEDIUM_BREAKPOINT_DP: Int = 600
    const val EXPANDED_BREAKPOINT_DP: Int = 840

    fun layoutForWidthDp(widthDp: Int): AdaptiveNavLayout = when {
        widthDp < MEDIUM_BREAKPOINT_DP -> AdaptiveNavLayout.COMPACT_BAR_WITH_MODAL_DRAWER
        widthDp < EXPANDED_BREAKPOINT_DP -> AdaptiveNavLayout.MEDIUM_RAIL
        else -> AdaptiveNavLayout.EXPANDED_PERMANENT_DRAWER
    }

    fun visiblePrimaryDestinations(layout: AdaptiveNavLayout): List<XtDestination> = when (layout) {
        AdaptiveNavLayout.COMPACT_BAR_WITH_MODAL_DRAWER -> XtDestination.primaryCompactDestinations
        AdaptiveNavLayout.MEDIUM_RAIL,
        AdaptiveNavLayout.EXPANDED_PERMANENT_DRAWER -> XtDestination.allDestinations
    }

    fun drawerDestinations(): List<XtDestination> = XtDestination.allDestinations

    fun usesModalDrawer(layout: AdaptiveNavLayout): Boolean =
        layout == AdaptiveNavLayout.COMPACT_BAR_WITH_MODAL_DRAWER
}
