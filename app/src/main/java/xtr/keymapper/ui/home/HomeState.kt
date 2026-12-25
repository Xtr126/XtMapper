package xtr.keymapper.ui.home

import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.provider.Settings
import android.view.InputDevice
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Gamepad
import androidx.compose.ui.graphics.vector.ImageVector
import xtr.keymapper.activity.MainActivity
import xtr.keymapper.keymap.KeymapConfig
import xtr.keymapper.keymap.KeymapProfiles

// ============ DATA MODELS ============

internal data class GameProfile(
    val id: String,
    val appName: String,
    val packageName: String,
    val icon: Drawable? = null,
    val fallbackIcon: ImageVector? = Icons.Default.Gamepad,
    val isActive: Boolean = false,
    val isEnabled: Boolean = true,
    val keyCount: Int = 0,
    val lastUsed: String? = null
)

internal data class HardwareDevice(
    val name: String,
    val type: DeviceType,
    val isConnected: Boolean
)

internal enum class DeviceType {
    BLUETOOTH_CONTROLLER,
    USB_KEYBOARD,
    GAMEPAD,
    NONE
}

internal data class AppState(
    val isServiceActive: Boolean = false,
    val isShizukuInstalled: Boolean = true,
    val isShizukuRunning: Boolean = true,
    val hasShizukuPermission: Boolean = true,
    val hasOverlayPermission: Boolean = false,
    val inputMode: Int = KeymapConfig.MODE_ROOT,
    val waydroidServiceReady: Boolean = false,
    val waydroidCaptureEnabled: Boolean = false,
    val useVirtualDesktop: Boolean = false,
    val isVirtualDesktopSupported: Boolean = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S,
    val connectedDevices: List<HardwareDevice> = emptyList(),
    val profiles: List<GameProfile> = emptyList()
)

internal fun createComposeState(activity: MainActivity): AppState {
    val keymapProfiles = KeymapProfiles(activity)
    val storedProfiles = keymapProfiles.getAllProfiles()
    val defaultProfile = KeymapProfiles.DEFAULT_PROFILE_NAME
    val profileNames = listOf(defaultProfile) + (storedProfiles.keys - defaultProfile)
    val profiles = profileNames.map { profileName ->
        val profile = storedProfiles[profileName] ?: keymapProfiles.getProfile(profileName, false)
        val packageName = profile.packageName
        var appName = profileName
        var icon: Drawable? = null

        try {
            val appInfo = activity.packageManager.getApplicationInfo(packageName, 0)
            if (profileName != defaultProfile) {
                appName = activity.packageManager.getApplicationLabel(appInfo).toString()
            }
            icon = activity.packageManager.getApplicationIcon(appInfo)
        } catch (_: PackageManager.NameNotFoundException) {
            // Keep the profile name and Compose fallback icon.
        }

        val keyCount = keymapProfiles.sharedPref
            .getStringSet(profileName, emptySet())
            ?.size ?: 0

        GameProfile(
            id = profileName,
            appName = appName,
            packageName = packageName,
            icon = icon,
            isActive = profileName == activity.selectedProfileNameForCompose(),
            isEnabled = !profile.disabled,
            keyCount = keyCount
        )
    }

    val config = KeymapConfig(activity)
    val isShizukuInstalled = activity.isShizukuInstalled()
    val isShizukuRunning = try {
        rikka.shizuku.Shizuku.pingBinder()
    } catch (_: Exception) {
        false
    }
    val hasShizuku = try {
        isShizukuRunning && rikka.shizuku.Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    } catch (_: Exception) {
        false
    }
    return AppState(
        isShizukuInstalled = isShizukuInstalled,
        isShizukuRunning = isShizukuRunning,
        hasShizukuPermission = hasShizuku,
        hasOverlayPermission = Settings.canDrawOverlays(activity),
        inputMode = config.inputMode,
        useVirtualDesktop = config.useVirtualDesktop,
        isVirtualDesktopSupported = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S,
        connectedDevices = loadComposeDevices(),
        profiles = profiles
    )
}

internal fun loadComposeDevices(): List<HardwareDevice> {
    val devices = mutableListOf<HardwareDevice>()
    for (deviceId in InputDevice.getDeviceIds()) {
        val device = InputDevice.getDevice(deviceId) ?: continue
        if (device.isVirtual) continue

        val sources = device.sources
        val type = when {
            sources and InputDevice.SOURCE_KEYBOARD == InputDevice.SOURCE_KEYBOARD -> DeviceType.USB_KEYBOARD
            sources and InputDevice.SOURCE_GAMEPAD == InputDevice.SOURCE_GAMEPAD -> DeviceType.GAMEPAD
            sources and InputDevice.SOURCE_JOYSTICK == InputDevice.SOURCE_JOYSTICK -> DeviceType.BLUETOOTH_CONTROLLER
            else -> null
        } ?: continue

        devices += HardwareDevice(device.name, type, true)
    }
    return devices
}

/*
 * MainActivity keeps the profile name separately for compatibility with the
 * existing Java service/editor code.  This adapter makes the Kotlin UI's id
 * unambiguously point at that same profile name.
 */
internal fun GameProfile.profileNameForActivity(): String = id
