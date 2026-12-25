package xtr.keymapper.ui.home

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Gamepad
import androidx.compose.material.icons.filled.Shield
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import xtr.keymapper.keymap.KeymapConfig

// ============ SAMPLE DATA ============

private fun getSampleProfiles(): List<GameProfile> = listOf(
    GameProfile(
        id = "1",
        appName = "Call of Duty: Mobile",
        packageName = "com.activision.callofduty.shooter",
        fallbackIcon = Icons.Default.Shield,
        isActive = true,
        keyCount = 24,
        lastUsed = "2 hours ago",
        isEnabled = false
    ),
    GameProfile(
        id = "2",
        appName = "PPSSPP Emulator",
        packageName = "org.ppsspp.ppsspp",
        fallbackIcon = Icons.Default.Gamepad,
        keyCount = 18,
        lastUsed = "1 day ago"
    ),
)

private fun getSampleDevices(): List<HardwareDevice> = listOf(
    HardwareDevice("Xbox Wireless Controller", DeviceType.BLUETOOTH_CONTROLLER, true),
    HardwareDevice("Logitech USB Keyboard", DeviceType.USB_KEYBOARD, true),
    HardwareDevice("DualShock 4", DeviceType.GAMEPAD, false)
)

private fun getSampleAppState(): AppState = AppState(
    isServiceActive = true,
    hasShizukuPermission = true,
    hasOverlayPermission = true,
    inputMode = KeymapConfig.MODE_ROOT,
    connectedDevices = getSampleDevices(),
    profiles = getSampleProfiles()
)

// ============ PREVIEW ============

@Composable
@Preview(name = "Empty")
fun KeymapperPreviewEmpty() {
    KeymapperApp(
        state = AppState()
    )
}

@Composable
@Preview(name = "Default View")
fun KeymapperPreview() {
    KeymapperApp(
        state = getSampleAppState(),
    )
}

@Composable
@Preview(name = "Service Inactive")
fun KeymapperInactivePreview() {
    KeymapperApp(
        state = getSampleAppState().copy(
            isServiceActive = false,
            hasShizukuPermission = false,
            hasOverlayPermission = false
        ),
    )
}

@Composable
@Preview(name = "No Devices")
fun KeymapperNoDevicesPreview() {
    KeymapperApp(
        state = getSampleAppState().copy(
            connectedDevices = emptyList()
        ),
    )
}

@Composable
@Preview(name = "Empty Profiles")
fun KeymapperEmptyProfilesPreview() {
    KeymapperApp(
        state = getSampleAppState().copy(
            profiles = emptyList()
        ),
    )
}
