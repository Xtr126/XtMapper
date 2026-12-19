package xtr.keymapper.desktop

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import xtr.keymapper.keymap.KeymapProfiles
import xtr.keymapper.profiles.ProfileSelector
import java.lang.reflect.Proxy

class VirtualDesktopProfilePolicyTest {

    private fun createProfiles(initialData: MutableMap<String, Any?> = mutableMapOf()): KeymapProfiles {
        val storage = initialData
        val editorProxy = Proxy.newProxyInstance(
            SharedPreferences.Editor::class.java.classLoader,
            arrayOf(SharedPreferences.Editor::class.java),
        ) { proxy, method, args ->
            when (method.name) {
                "putString" -> {
                    storage[args[0] as String] = args[1]
                    proxy
                }
                "putStringSet" -> {
                    storage[args[0] as String] = args[1]
                    proxy
                }
                "remove" -> {
                    storage.remove(args[0] as String)
                    proxy
                }
                "apply", "commit" -> true
                else -> proxy
            }
        } as SharedPreferences.Editor

        val prefs = Proxy.newProxyInstance(
            SharedPreferences::class.java.classLoader,
            arrayOf(SharedPreferences::class.java),
        ) { _, method, args ->
            when (method.name) {
                "getAll" -> HashMap(storage)
                "getString" -> {
                    val key = args[0] as String
                    val def = args.getOrNull(1) as? String
                    when (val value = storage[key]) {
                        null -> def
                        is String -> value
                        else -> throw ClassCastException("Value for $key is not a String")
                    }
                }
                "getStringSet" -> {
                    val key = args[0] as String
                    val def = args.getOrNull(1) as? Set<*>
                    when (val value = storage[key]) {
                        null -> def
                        is Set<*> -> value.toSet()
                        else -> throw ClassCastException("Value for $key is not a Set")
                    }
                }
                "contains" -> storage.containsKey(args[0] as String)
                "edit" -> editorProxy
                else -> null
            }
        } as SharedPreferences

        val context: Context = object : ContextWrapper(null) {
            override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences = prefs
        }
        return KeymapProfiles(context, prefs)
    }

    @Test
    fun validateNewProfileNameRejectsExistingAndReservedNames() {
        val profiles = createProfiles(
            mutableMapOf(
                "com.example.game" to setOf("APPLICATION com.example.game", "ENABLED"),
                KeymapProfiles.KEY_LAST_SELECTED_PROFILE to "com.example.game",
                "designated_profile_com.example.game" to "com.example.game",
            )
        )

        assertEquals(
            ProfileSelector.Companion.NewProfileNameValidation.NAME_EXISTS,
            ProfileSelector.validateNewProfileName("com.example.game", profiles),
        )
        assertEquals(
            ProfileSelector.Companion.NewProfileNameValidation.INVALID_NAME,
            ProfileSelector.validateNewProfileName("   ", profiles),
        )
        assertEquals(
            ProfileSelector.Companion.NewProfileNameValidation.INVALID_NAME,
            ProfileSelector.validateNewProfileName(KeymapProfiles.KEY_LAST_SELECTED_PROFILE, profiles),
        )
        assertEquals(
            ProfileSelector.Companion.NewProfileNameValidation.INVALID_NAME,
            ProfileSelector.validateNewProfileName("designated_profile_com.other", profiles),
        )
        assertEquals(
            ProfileSelector.Companion.NewProfileNameValidation.VALID,
            ProfileSelector.validateNewProfileName("com.example.game alt", profiles),
        )
    }

    @Test
    fun shouldOfferCreateProfileOnlyWhenNoExistingDisabledProfile() {
        // No app profile and no saved Default -> offer to create.
        assertTrue(
            VirtualDesktopActivity.shouldOfferCreateProfileBeforeEditor(
                packageName = "com.example.newgame",
                currentProfileName = KeymapProfiles.DEFAULT_PROFILE_NAME,
                profileExplicitlySelected = false,
                profiles = createProfiles(),
            )
        )

        // No app profile, Default exists and is intentionally disabled -> do NOT offer/enable.
        assertFalse(
            VirtualDesktopActivity.shouldOfferCreateProfileBeforeEditor(
                packageName = "com.example.newgame",
                currentProfileName = KeymapProfiles.DEFAULT_PROFILE_NAME,
                profileExplicitlySelected = false,
                profiles = createProfiles(
                    mutableMapOf(KeymapProfiles.DEFAULT_PROFILE_NAME to setOf("APPLICATION "))
                ),
            )
        )

        // No app profile, Default exists and is enabled as fallback -> offer to create app profile.
        assertTrue(
            VirtualDesktopActivity.shouldOfferCreateProfileBeforeEditor(
                packageName = "com.example.newgame",
                currentProfileName = KeymapProfiles.DEFAULT_PROFILE_NAME,
                profileExplicitlySelected = false,
                profiles = createProfiles(
                    mutableMapOf(KeymapProfiles.DEFAULT_PROFILE_NAME to setOf("APPLICATION ", "ENABLED"))
                ),
            )
        )

        // Explicitly selected existing enabled Default -> open editor directly.
        assertFalse(
            VirtualDesktopActivity.shouldOfferCreateProfileBeforeEditor(
                packageName = "com.example.newgame",
                currentProfileName = KeymapProfiles.DEFAULT_PROFILE_NAME,
                profileExplicitlySelected = true,
                profiles = createProfiles(
                    mutableMapOf(KeymapProfiles.DEFAULT_PROFILE_NAME to setOf("APPLICATION ", "ENABLED"))
                ),
            )
        )

        // Existing app profile intentionally disabled -> do NOT offer/enable.
        assertFalse(
            VirtualDesktopActivity.shouldOfferCreateProfileBeforeEditor(
                packageName = "com.example.game",
                currentProfileName = "game-disabled",
                profileExplicitlySelected = false,
                profiles = createProfiles(
                    mutableMapOf("game-disabled" to setOf("APPLICATION com.example.game"))
                ),
            )
        )
    }

    @Test
    fun pendingProfileWithoutPackageIsConsumedOnlyWhenApplicable() {
        val profiles = createProfiles(
            mutableMapOf(
                "GameA-Default" to setOf("APPLICATION com.example.a", "ENABLED"),
                "GameA-Alt" to setOf("APPLICATION com.example.a", "ENABLED"),
                "Global" to setOf("APPLICATION xtr.keymapper", "ENABLED"),
                "designated_profile_com.example.a" to "GameA-Default",
                KeymapProfiles.KEY_LAST_SELECTED_PROFILE to "GameA-Alt",
            )
        )

        // Pending WITH launch package is NOT consumed by a manually opened different app.
        val scopedOther = VirtualDesktopActivity.resolveInitialProfile(
            packageName = "com.example.b",
            ownPackageName = "xtr.keymapper",
            buildAppId = "xtr.keymapper",
            assigningPackage = null,
            assigningProfile = null,
            pendingLaunchPackage = "com.example.a",
            pendingLaunchProfile = "GameA-Alt",
            profiles = profiles,
        )
        assertEquals(KeymapProfiles.DEFAULT_PROFILE_NAME, scopedOther.profileName)
        assertFalse(scopedOther.consumedPendingProfile)

        // Pending WITHOUT launch package targeting com.example.a is ignored for com.example.b.
        val wrongApp = VirtualDesktopActivity.resolveInitialProfile(
            packageName = "com.example.b",
            ownPackageName = "xtr.keymapper",
            buildAppId = "xtr.keymapper",
            assigningPackage = null,
            assigningProfile = null,
            pendingLaunchPackage = null,
            pendingLaunchProfile = "GameA-Alt",
            profiles = profiles,
        )
        assertEquals(KeymapProfiles.DEFAULT_PROFILE_NAME, wrongApp.profileName)
        assertFalse(wrongApp.consumedPendingProfile)

        // Pending WITHOUT launch package targeting com.example.a IS consumed when com.example.a opens.
        val matchingApp = VirtualDesktopActivity.resolveInitialProfile(
            packageName = "com.example.a",
            ownPackageName = "xtr.keymapper",
            buildAppId = "xtr.keymapper",
            assigningPackage = null,
            assigningProfile = null,
            pendingLaunchPackage = null,
            pendingLaunchProfile = "GameA-Alt",
            profiles = profiles,
        )
        assertEquals("GameA-Alt", matchingApp.profileName)
        assertTrue(matchingApp.explicitlySelected)
        assertTrue(matchingApp.consumedPendingProfile)

        // Unscoped pending profile applies and is consumed for an app with no profile.
        val unscopedForNewApp = VirtualDesktopActivity.resolveInitialProfile(
            packageName = "com.example.new",
            ownPackageName = "xtr.keymapper",
            buildAppId = "xtr.keymapper",
            assigningPackage = null,
            assigningProfile = null,
            pendingLaunchPackage = null,
            pendingLaunchProfile = "Global",
            profiles = profiles,
        )
        assertEquals("Global", unscopedForNewApp.profileName)
        assertTrue(unscopedForNewApp.explicitlySelected)
        assertTrue(unscopedForNewApp.consumedPendingProfile)

        // Unscoped pending profile does not override an app that already has its own profile.
        val unscopedForExistingApp = VirtualDesktopActivity.resolveInitialProfile(
            packageName = "com.example.a",
            ownPackageName = "xtr.keymapper",
            buildAppId = "xtr.keymapper",
            assigningPackage = null,
            assigningProfile = null,
            pendingLaunchPackage = null,
            pendingLaunchProfile = "Global",
            profiles = profiles,
        )
        assertEquals("GameA-Default", unscopedForExistingApp.profileName)
        assertFalse(unscopedForExistingApp.consumedPendingProfile)

        // Reserved key is safely consumed without throwing.
        val reserved = VirtualDesktopActivity.resolveInitialProfile(
            packageName = "com.example.new",
            ownPackageName = "xtr.keymapper",
            buildAppId = "xtr.keymapper",
            assigningPackage = null,
            assigningProfile = null,
            pendingLaunchPackage = null,
            pendingLaunchProfile = KeymapProfiles.KEY_LAST_SELECTED_PROFILE,
            profiles = profiles,
        )
        assertEquals(KeymapProfiles.DEFAULT_PROFILE_NAME, reserved.profileName)
        assertTrue(reserved.consumedPendingProfile)
    }

    @Test
    fun assigningProfileTakesPrecedenceForRequestedLaunch() {
        val profiles = createProfiles(
            mutableMapOf(
                "GameA-Default" to setOf("APPLICATION com.example.a", "ENABLED"),
                "GameA-Alt" to setOf("APPLICATION com.example.a", "ENABLED"),
                "designated_profile_com.example.a" to "GameA-Default",
            )
        )
        val assigned = VirtualDesktopActivity.resolveInitialProfile(
            packageName = "com.example.a",
            ownPackageName = "xtr.keymapper",
            buildAppId = "xtr.keymapper",
            assigningPackage = "com.example.a",
            assigningProfile = "GameA-Alt",
            pendingLaunchPackage = null,
            pendingLaunchProfile = "GameA-Default",
            profiles = profiles,
        )
        assertEquals("GameA-Alt", assigned.profileName)
        assertTrue(assigned.explicitlySelected)
        assertFalse(assigned.consumedPendingProfile)
    }

    @Test
    fun shouldPreservePausedStateOnlyForManualPauseOnCreateAndEdit() {
        val enabledDefault = createProfiles(
            mutableMapOf(KeymapProfiles.DEFAULT_PROFILE_NAME to setOf("APPLICATION ", "ENABLED"))
        )
        val missingDefault = createProfiles()
        val disabledDefault = createProfiles(
            mutableMapOf(KeymapProfiles.DEFAULT_PROFILE_NAME to setOf("APPLICATION "))
        )

        // Manual pause on an enabled fallback Default -> preserve paused state.
        assertTrue(
            VirtualDesktopActivity.shouldPreservePausedStateOnCreateAndEdit(
                currentProfileName = KeymapProfiles.DEFAULT_PROFILE_NAME,
                sessionIsPaused = true,
                profiles = enabledDefault,
            )
        )
        // Running on enabled fallback Default -> do not pause.
        assertFalse(
            VirtualDesktopActivity.shouldPreservePausedStateOnCreateAndEdit(
                currentProfileName = KeymapProfiles.DEFAULT_PROFILE_NAME,
                sessionIsPaused = false,
                profiles = enabledDefault,
            )
        )
        // Missing Default is paused only because parse(null).disabled == true -> newly created enabled profile runs.
        assertFalse(
            VirtualDesktopActivity.shouldPreservePausedStateOnCreateAndEdit(
                currentProfileName = KeymapProfiles.DEFAULT_PROFILE_NAME,
                sessionIsPaused = true,
                profiles = missingDefault,
            )
        )
        // Disabled existing profile is not a manual pause override (and remains disabled via reloadProfile).
        assertFalse(
            VirtualDesktopActivity.shouldPreservePausedStateOnCreateAndEdit(
                currentProfileName = KeymapProfiles.DEFAULT_PROFILE_NAME,
                sessionIsPaused = true,
                profiles = disabledDefault,
            )
        )
    }
    @Test
    fun remoteServiceHelperModeCheckRejectsMismatchedCachedBackend() {
        assertFalse(
            xtr.keymapper.server.RemoteServiceHelper.shouldReuseCachedServiceForMode(
                requestedShizuku = true,
                cachedServiceIsShizuku = false,
                isShellOrSystemBinder = false,
            )
        )
        assertFalse(
            xtr.keymapper.server.RemoteServiceHelper.shouldReuseCachedServiceForMode(
                requestedShizuku = false,
                cachedServiceIsShizuku = true,
                isShellOrSystemBinder = false,
            )
        )
        assertFalse(
            xtr.keymapper.server.RemoteServiceHelper.shouldReuseCachedServiceForMode(
                requestedShizuku = true,
                cachedServiceIsShizuku = null,
                isShellOrSystemBinder = false,
            )
        )
        assertTrue(
            xtr.keymapper.server.RemoteServiceHelper.shouldReuseCachedServiceForMode(
                requestedShizuku = true,
                cachedServiceIsShizuku = true,
                isShellOrSystemBinder = false,
            )
        )
        assertTrue(
            xtr.keymapper.server.RemoteServiceHelper.shouldReuseCachedServiceForMode(
                requestedShizuku = true,
                cachedServiceIsShizuku = null,
                isShellOrSystemBinder = true,
            )
        )
    }

}
