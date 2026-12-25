package xtr.keymapper.ui.home

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Gamepad
import androidx.compose.material.icons.filled.Shield
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import xtr.keymapper.keymap.KeymapConfig

@Preview(
    name = "Phone",
    device = "spec:width=411dp,height=891dp,dpi=420",
    showBackground = true,
)
@Preview(
    name = "Foldable",
    device = "spec:width=673dp,height=841dp,dpi=420",
    showBackground = true,
)
@Preview(
    name = "Tablet",
    device = "spec:width=1280dp,height=800dp,dpi=240",
    showBackground = true,
)
@Preview(
    name = "Desktop",
    device = "spec:width=1920dp,height=1080dp,dpi=160",
    showBackground = true,
)
annotation class FormFactorPreviews

private fun sampleScreenshotState(): AppState = AppState(
    isServiceActive = true,
    hasShizukuPermission = true,
    hasOverlayPermission = true,
    inputMode = KeymapConfig.MODE_ROOT,
    isVirtualDesktopSupported = true,
    useVirtualDesktop = true,
    connectedDevices = listOf(
        HardwareDevice("Xbox Wireless Controller", DeviceType.BLUETOOTH_CONTROLLER, true),
        HardwareDevice("Logitech USB Keyboard", DeviceType.USB_KEYBOARD, true),
        HardwareDevice("DualShock 4", DeviceType.GAMEPAD, false),
    ),
    profiles = listOf(
        GameProfile(
            id = "1",
            appName = "Call of Duty: Mobile",
            packageName = "com.activision.callofduty.shooter",
            fallbackIcon = Icons.Default.Shield,
            isActive = true,
            keyCount = 24,
            lastUsed = "2 hours ago",
            isEnabled = false,
        ),
        GameProfile(
            id = "2",
            appName = "PPSSPP Emulator",
            packageName = "org.ppsspp.ppsspp",
            fallbackIcon = Icons.Default.Gamepad,
            keyCount = 18,
            lastUsed = "1 day ago",
        ),
        GameProfile(
            id = "3",
            appName = "Genshin Impact",
            packageName = "com.miHoYo.GenshinImpact",
            fallbackIcon = Icons.Default.Gamepad,
            keyCount = 32,
            lastUsed = "3 days ago",
        ),
        GameProfile(
            id = "4",
            appName = "Minecraft",
            packageName = "com.mojang.minecraftpe",
            fallbackIcon = Icons.Default.Gamepad,
            keyCount = 16,
            lastUsed = "1 week ago",
        ),
        GameProfile(
            id = "5",
            appName = "Roblox",
            packageName = "com.roblox.client",
            fallbackIcon = Icons.Default.Gamepad,
            keyCount = 12,
            lastUsed = "2 weeks ago",
        ),
        GameProfile(
            id = "6",
            appName = "PUBG Mobile",
            packageName = "com.tencent.ig",
            fallbackIcon = Icons.Default.Shield,
            keyCount = 28,
            lastUsed = "3 days ago",
        ),
    ),
)

@PreviewTest
@FormFactorPreviews
@Composable
fun GameKeyMapperScreenFormFactors() {
    KeymapperApp(state = sampleScreenshotState())
}
