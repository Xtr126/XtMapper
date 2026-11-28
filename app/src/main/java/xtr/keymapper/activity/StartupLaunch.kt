package xtr.keymapper.activity

import xtr.keymapper.keymap.KeymapProfiles

internal object StartupLaunch {

    /**
     * Profile to auto-start for an authenticated shell launch, or null for manual startup.
     * Authenticity comes from the launch identity, never from Intent extras.
     */
    fun shellProfile(authenticatedShellLaunch: Boolean, availableProfiles: Set<String>): String? =
        KeymapProfiles.DEFAULT_PROFILE_NAME.takeIf {
            authenticatedShellLaunch && it in availableProfiles
        }

    /** Remembers a launch candidate across recreation while Binder verification is pending. */
    fun pendingShellProfile(
        authenticatedShellLaunch: Boolean,
        awaitingWaydroidVerification: Boolean,
        availableProfiles: Set<String>,
        isRecreation: Boolean,
        savedProfile: String?,
    ): String? {
        val candidate = shellProfile(authenticatedShellLaunch || awaitingWaydroidVerification, availableProfiles)
        return if (isRecreation) savedProfile?.takeIf { it == candidate } else candidate
    }

    fun autoStartProfile(authenticatedShellLaunch: Boolean, availableProfiles: Set<String>): String? =
        shellProfile(authenticatedShellLaunch, availableProfiles)
}

internal class PendingShellStartup(profileName: String?) {
    var profileName: String? = profileName
        private set

    fun startIfOverlayGranted(
        hasOverlayPermission: Boolean,
        startProfile: (String) -> Unit,
    ): Boolean {
        if (!hasOverlayPermission) return false
        val profile = profileName ?: return false
        profileName = null
        startProfile(profile)
        return true
    }
}
