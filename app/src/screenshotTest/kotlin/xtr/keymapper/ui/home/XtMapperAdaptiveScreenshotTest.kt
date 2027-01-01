package xtr.keymapper.ui.home

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Gamepad
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Devices
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import xtr.keymapper.keymap.KeymapConfig
import xtr.keymapper.log.LogFileInfo
import xtr.keymapper.ui.home.destinations.LogSinkStatus
import xtr.keymapper.ui.home.destinations.LogsScreen
import xtr.keymapper.ui.home.destinations.LogsUiState
import xtr.keymapper.ui.home.destinations.ProfilesScreen
import xtr.keymapper.ui.home.destinations.SettingsScreen
import xtr.keymapper.ui.home.destinations.SettingsUiState
import xtr.keymapper.ui.home.destinations.StatusScreen
import xtr.keymapper.ui.navigation.AdaptiveNavShell
import xtr.keymapper.ui.navigation.XtDestination

@Preview(name = "Phone", device = Devices.PHONE, showBackground = true)
@Preview(name = "Foldable", device = Devices.FOLDABLE, showBackground = true)
@Preview(name = "Tablet", device = Devices.TABLET, showBackground = true)
@Preview(name = "Desktop", device = Devices.DESKTOP, showBackground = true)
annotation class FormFactorPreviews

private val sampleProfiles = listOf(
    GameProfile(
        id = "Default",
        appName = "Default",
        packageName = "xtr.keymapper",
        fallbackIcon = Icons.Default.Gamepad,
        isActive = true,
        isEnabled = true,
        keyCount = 8,
        lastUsed = "2026-01-15 18:30",
    ),
    GameProfile(
        id = "Call of Duty Mobile",
        appName = "Call of Duty Mobile",
        packageName = "com.activision.callofduty.shooter",
        fallbackIcon = Icons.Default.SportsEsports,
        isActive = false,
        isEnabled = true,
        keyCount = 24,
        lastUsed = "2026-01-14 21:05",
    ),
    GameProfile(
        id = "Genshin Impact",
        appName = "Genshin Impact",
        packageName = "com.miHoYo.GenshinImpact",
        fallbackIcon = Icons.Default.Gamepad,
        isActive = false,
        isEnabled = false,
        keyCount = 16,
        lastUsed = "2026-01-10 14:42",
    ),
)

private val sampleDevices = listOf(
    HardwareDevice(
        name = "Logitech G Pro Keyboard",
        type = DeviceType.USB_KEYBOARD,
        isConnected = true,
    ),
    HardwareDevice(
        name = "Xbox Wireless Controller",
        type = DeviceType.BLUETOOTH_CONTROLLER,
        isConnected = true,
    ),
    HardwareDevice(
        name = "8BitDo Pro 2",
        type = DeviceType.GAMEPAD,
        isConnected = false,
    ),
)

private val sampleAppState = AppState(
    isServiceActive = true,
    isShizukuInstalled = true,
    isShizukuRunning = true,
    hasShizukuPermission = true,
    hasOverlayPermission = true,
    inputMode = KeymapConfig.MODE_ROOT,
    waydroidServiceReady = false,
    waydroidCaptureEnabled = false,
    useVirtualDesktop = true,
    isVirtualDesktopSupported = true,
    connectedDevices = sampleDevices,
    profiles = sampleProfiles,
)

private val sampleSettingsState = SettingsUiState()

private val sampleLogsState = LogsUiState(
    sinkStatus = LogSinkStatus.ACTIVE,
    directoryPath = "/storage/emulated/0/Documents/XtMapper/logs",
    files = listOf(
        LogFileInfo(name = "xtmapper-2026-01-15.log", sizeBytes = 48_210L),
        LogFileInfo(name = "xtmapper-2026-01-14.log", sizeBytes = 102_400L),
        LogFileInfo(name = "xtmapper-2026-01-13.log", sizeBytes = 19_872L),
    ),
)

@Composable
private fun PreviewDestinationContent(
    destination: XtDestination,
    onOpenDrawer: (() -> Unit)?,
) {
    when (destination) {
        XtDestination.Status -> StatusScreen(
            state = sampleAppState,
            onToggleService = {},
            onToggleInputMode = {},
            onFixPermission = {},
            onOpenDrawer = onOpenDrawer,
        )
        XtDestination.Profiles -> ProfilesScreen(
            profiles = sampleProfiles,
            isServiceActive = sampleAppState.isServiceActive,
            isOverlayChecked = sampleAppState.hasOverlayPermission,
            onSelectProfile = {},
            onLaunchProfile = {},
            onEditProfile = {},
            onRenameProfile = {},
            onChangeProfileApp = {},
            onDeleteProfile = {},
            onToggleProfileEnabled = {},
            onStopService = {},
            onHelp = {},
            onToggleOverlay = {},
            onAddProfile = {},
            onOpenDrawer = onOpenDrawer,
        )
        XtDestination.Settings -> SettingsScreen(
            state = sampleSettingsState,
            onStateChange = {},
            isServiceActive = sampleAppState.isServiceActive,
            onOpenDrawer = onOpenDrawer,
        )
        XtDestination.Logs -> LogsScreen(
            state = sampleLogsState,
            isServiceActive = sampleAppState.isServiceActive,
            onOpenDrawer = onOpenDrawer,
        )
        else -> ProfilesScreen(
            profiles = sampleProfiles,
            isServiceActive = sampleAppState.isServiceActive,
            isOverlayChecked = sampleAppState.hasOverlayPermission,
            onSelectProfile = {},
            onLaunchProfile = {},
            onEditProfile = {},
            onRenameProfile = {},
            onChangeProfileApp = {},
            onDeleteProfile = {},
            onToggleProfileEnabled = {},
            onStopService = {},
            onHelp = {},
            onToggleOverlay = {},
            onAddProfile = {},
            onOpenDrawer = onOpenDrawer,
        )
    }
}

@PreviewTest
@FormFactorPreviews
@Composable
fun ProfilesDestinationFormFactors() {
    KeymapperMaterialTheme {
        AdaptiveNavShell(
            isServiceActive = sampleAppState.isServiceActive,
            initialDestination = XtDestination.Profiles,
        ) { destination, onOpenDrawer, _ ->
            PreviewDestinationContent(destination = destination, onOpenDrawer = onOpenDrawer)
        }
    }
}

@PreviewTest
@FormFactorPreviews
@Composable
fun StatusDestinationFormFactors() {
    KeymapperMaterialTheme {
        AdaptiveNavShell(
            isServiceActive = sampleAppState.isServiceActive,
            initialDestination = XtDestination.Status,
        ) { destination, onOpenDrawer, _ ->
            PreviewDestinationContent(destination = destination, onOpenDrawer = onOpenDrawer)
        }
    }
}

@PreviewTest
@FormFactorPreviews
@Composable
fun SettingsDestinationFormFactors() {
    KeymapperMaterialTheme {
        AdaptiveNavShell(
            isServiceActive = sampleAppState.isServiceActive,
            initialDestination = XtDestination.Settings,
        ) { destination, onOpenDrawer, _ ->
            PreviewDestinationContent(destination = destination, onOpenDrawer = onOpenDrawer)
        }
    }
}

@PreviewTest
@FormFactorPreviews
@Composable
fun LogsDestinationFormFactors() {
    KeymapperMaterialTheme {
        AdaptiveNavShell(
            isServiceActive = sampleAppState.isServiceActive,
            initialDestination = XtDestination.Logs,
        ) { destination, onOpenDrawer, _ ->
            PreviewDestinationContent(destination = destination, onOpenDrawer = onOpenDrawer)
        }
    }
}

@PreviewTest
@Preview(name = "PhoneDrawerOpen", device = Devices.PHONE, showBackground = true)
@Composable
fun CompactModalDrawerOpenPreview() {
    KeymapperMaterialTheme {
        AdaptiveNavShell(
            isServiceActive = sampleAppState.isServiceActive,
            initialDestination = XtDestination.Profiles,
            initialDrawerOpen = true,
        ) { destination, onOpenDrawer, _ ->
            PreviewDestinationContent(destination = destination, onOpenDrawer = onOpenDrawer)
        }
    }
}

@PreviewTest
@Preview(
    name = "Profiles600dpLargeFontDisabledProfile",
    widthDp = 600,
    heightDp = 800,
    fontScale = 1.5f,
    showBackground = true,
)
@Composable
fun Profiles600dpLargeFontDisabledProfilePreview() {
    KeymapperMaterialTheme {
        AdaptiveNavShell(
            isServiceActive = sampleAppState.isServiceActive,
            initialDestination = XtDestination.Profiles,
        ) { destination, onOpenDrawer, _ ->
            PreviewDestinationContent(destination = destination, onOpenDrawer = onOpenDrawer)
        }
    }
}
