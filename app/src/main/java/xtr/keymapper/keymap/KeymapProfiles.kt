togglesDefaultWithoutAnAppAndPreservesItsContents() {        val original = setOf("APPLICATION ", "SCREENSIZE 1080 1920", "KEY_A 100 100")        val data = mutableMapOf<String, Any?>("Default" to original)        val (context, prefs) = createFakeContextAndPrefs(data)        val profiles = KeymapProfiles(context, prefs)        profiles.setProfileEnabled("Default", true)        assertTrue(!profiles.getProfile("Default", false).disabled)        assertEquals(original + "ENABLED", data["Default"])        profiles.setProfileEnabled("Default", false)        assertTrue(profiles.getProfile("Default", false).disabled)        assertEquals(original, data["Default"])    }    @Test    fun enablingAnUnsavedDefaultCreatesOnlyItsEnabledFlag() {        val data = mutableMapOf<String, Any?>(            "Game" to setOf("ENABLED"),            KeymapProfiles.KEY_LAST_SELECTED_PROFILE to "Game"        )        val (context, prefs) = createFakeContextAndPrefs(data)        val profiles = KeymapProfiles(context, prefs)        profiles.setProfileEnabled("Default", false)        assertFalse(profiles.profileExists("Default"))        assertEquals(emptySet<String>(), data["Default"])        profiles.setProfileEnabled("Default", true)        assertEquals(setOf("ENABLED"), data["Default"])
    package xtr.keymapper.keymap

import android.content.Context
import android.content.Context.MODE_PRIVATE
import android.content.SharedPreferences
import xtr.keymapper.R
import xtr.keymapper.keymap.element.Camera
import xtr.keymapper.keymap.element.Dpad
import xtr.keymapper.keymap.element.Key
import xtr.keymapper.keymap.element.MouseAimConfig
import xtr.keymapper.keymap.element.MouseWalk
import xtr.keymapper.keymap.element.ShiftKey
import xtr.keymapper.keymap.element.SwipeKey
import xtr.keymapper.macro.Macro
import xtr.keymapper.macro.MacroIdUtils

class KeymapProfiles @JvmOverloads constructor(
    context: Context,
    @JvmField val sharedPref: SharedPreferences = context.getSharedPreferences("profiles", MODE_PRIVATE)
) {

    private val context: Context = context

    @Suppress("UNCHECKED_CAST")
    fun getAllProfiles(): Map<String, KeymapProfile> {
        val allProfiles = HashMap<String, KeymapProfile>()
        sharedPref.all.forEach { (key, lines) ->
            if (key.startsWith("designated_profile_") || key == KEY_LAST_SELECTED_PROFILE) return@forEach
            if (lines is Set<*>) {
                allProfiles[key] = getProfile(lines as Set<String>)
            }
        }
        return allProfiles
    }

    @Suppress("UNCHECKED_CAST")
    fun getAllProfilesForApp(packageName: String): Map<String, KeymapProfile> {
        val appProfiles = HashMap<String, KeymapProfile>()
        sharedPref.all.forEach { (key, lines) ->
            if (key.startsWith("designated_profile_") || key == KEY_LAST_SELECTED_PROFILE) return@forEach
            if (lines is Set<*>) {
                val profile = getProfile(lines as Set<String>)
                if (profile.packageName == packageName)
                    appProfiles[key] = profile
            }
        }
        return appProfiles
    }

    fun getDesignatedProfileForApp(packageName: String?): String? {
        if (packageName.isNullOrEmpty()) return null
        val designationKey = "designated_profile_$packageName"
        val designated = sharedPref.getString(designationKey, null)
        val profiles = getAllProfilesForApp(packageName)
        if (profiles.isEmpty()) {
            if (designated != null) sharedPref.edit().remove(designationKey).apply()
            return null
        }
        if (designated != null && profiles.containsKey(designated)) {
            val profile = profiles[designated]
            if (profile != null && !profile.disabled) {
                return designated
            }
            return profiles.entries.firstOrNull { !it.value.disabled }?.key
                ?: designated
        }

        val fallback = profiles.entries.firstOrNull { !it.value.disabled }?.key
            ?: profiles.keys.firstOrNull()
        if (fallback != null) {
            // Repair stale or disabled designations so future saves can keep the choice stable.
            setDesignatedProfileForApp(packageName, fallback)
        } else if (designated != null) {
            sharedPref.edit().remove(designationKey).apply()
        }
        return fallback
    }

    fun setDesignatedProfileForApp(packageName: String?, profileName: String?) {
        if (!packageName.isNullOrEmpty() && profileName != null) {
            sharedPref.edit().putString("designated_profile_$packageName", profileName).apply()
        }
    }

    fun renameProfile(profileName: String, newProfile: String): Boolean {
        if (newProfile == KEY_LAST_SELECTED_PROFILE) return false
        ensureDefaultProfile(profileName)
        migrateProfileCollidingWithMetadataKey()
        val designatedKeys = sharedPref.all
            .filter { (key, value) -> key.startsWith("designated_profile_") && value == profileName }
            .keys
        val wasLastSelected = sharedPref.getString(KEY_LAST_SELECTED_PROFILE, null) == profileName
        val stringSet = sharedPref.getStringSet(profileName, null)
        deleteProfile(profileName)
        sharedPref.edit()
            .putStringSet(newProfile, stringSet)
            .also { editor -> designatedKeys.forEach { editor.putString(it, newProfile) } }
            .apply()
        if (wasLastSelected) {
            setLastSelectedProfile(newProfile)
        }
        return true
    }

    fun setProfilePackageName(profileName: String?, packageName: String) {
        // getStringSet on the reserved metadata key would read a String on Android.
        if (profileName == KEY_LAST_SELECTED_PROFILE) return
        if (profileName != null) ensureDefaultProfile(profileName)
        val stringSet = sharedPref.getStringSet(profileName, null) ?: return
        saveProfile(profileName, ArrayList<String?>(stringSet), packageName, stringSet.contains("ENABLED"), 0, 0)
    }

    fun isProfileEnabled(profileName: String?): Boolean {
        val stringSet = sharedPref.getStringSet(profileName, null)
        return stringSet?.contains("ENABLED") == true
    }

    fun profileExists(profileName: String?): Boolean {
        return !profileName.isNullOrEmpty() && sharedPref.contains(profileName) && sharedPref.getStringSet(profileName, null) != null
    }

    fun profileExistsWithPackageName(packageName: String): Boolean {
        return getAllProfilesForApp(packageName).isNotEmpty()
    }

    @Suppress("UNCHECKED_CAST")
    private fun migrateProfileCollidingWithMetadataKey(): String? {
        val all = sharedPref.all
        val value = all[KEY_LAST_SELECTED_PROFILE]
        if (value !is Set<*>) return null
        var recovered = "${KEY_LAST_SELECTED_PROFILE}_profile"
        while (sharedPref.contains(recovered)) recovered = "${recovered}_1"
        val editor = sharedPref.edit()
            .putStringSet(recovered, value as Set<String>)
            .putString(KEY_LAST_SELECTED_PROFILE, recovered)
        all.forEach { (key, v) ->
            if (key.startsWith("designated_profile_") && v == KEY_LAST_SELECTED_PROFILE) {
                editor.putString(key, recovered)
            }
        }
        editor.apply()
        return recovered
    }

    fun getLastSelectedProfile(): String {
        migrateProfileCollidingWithMetadataKey()
        val last = sharedPref.getString(KEY_LAST_SELECTED_PROFILE, null)
        if (last != null && profileExists(last)) {
            return last
        }
        return getAllProfiles().keys.firstOrNull() ?: DEFAULT_PROFILE_NAME
    }

    fun setLastSelectedProfile(profileName: String?) {
        if (!profileName.isNullOrEmpty()) {
            val recovered = migrateProfileCollidingWithMetadataKey()
            val name = if (profileName == KEY_LAST_SELECTED_PROFILE) recovered ?: return
                       else profileName
            sharedPref.edit().putString(KEY_LAST_SELECTED_PROFILE, name).apply()
        }
    }

    private fun ensureDefaultProfile(profileName: String) {
        if (profileName == DEFAULT_PROFILE_NAME && !profileExists(profileName)) {
            sharedPref.edit().putStringSet(profileName, setOf("ENABLED")).apply()
        }
    }

    fun setProfileEnabled(profileName: String, enabled: Boolean) {
        val storedLines = sharedPref.getStringSet(profileName, null)
        if (storedLines == null && profileName != DEFAULT_PROFILE_NAME) return
        val lines = storedLines.orEmpty().toMutableSet()
        if (enabled) lines.add("ENABLED") else lines.remove("ENABLED")
        sharedPref.edit().putStringSet(profileName, lines).apply()
    }

    fun saveProfile(
        profileName: String?,
        lines: ArrayList<String?>,
        packageName: String,
        enabled: Boolean,
        xRes: Int,
        yRes: Int
    ): Boolean {
        if (profileName == KEY_LAST_SELECTED_PROFILE) return false
        lines.removeIf { it!!.contains("APPLICATION") }
        lines.add("APPLICATION $packageName")

        if (xRes > 0 && yRes > 0) {
            lines.removeIf { it!!.contains("SCREENSIZE") }
            lines.add("SCREENSIZE $xRes $yRes")
        }

        lines.removeIf { it!!.contains("ENABLED") }
        if (enabled) lines.add("ENABLED")
        val stringSet = HashSet(lines)
        sharedPref.edit()
            .putStringSet(profileName, stringSet)
            .apply()

        if (!packageName.isNullOrEmpty()) {
            if (sharedPref.getString("designated_profile_$packageName", null) == null) {
                setDesignatedProfileForApp(packageName, profileName)
            }
        }
        return true
    }

    fun deleteProfile(profileName: String?) {
        migrateProfileCollidingWithMetadataKey()
        val editor = sharedPref.edit().remove(profileName)
        if (profileName != null) {
            if (sharedPref.getString(KEY_LAST_SELECTED_PROFILE, null) == profileName) {
                editor.remove(KEY_LAST_SELECTED_PROFILE)
            }
            sharedPref.all.forEach { (key, value) ->
                if (key.startsWith("designated_profile_") && value == profileName) {
                    editor.remove(key)
                }
            }
        }
        editor.apply()
    }

    fun getProfile(profileName: String?, loadMacros: Boolean): KeymapProfile {
        val stringSet = sharedPref.getStringSet(profileName, null)
        val keymapProfile = getProfile(stringSet)
        if (loadMacros) keymapProfile.loadMacros(context)
        return keymapProfile
    }

    fun getProfile(lines: Set<String>?): KeymapProfile = parse(lines)

    internal enum class MigrationSaveResult { SAVED, INVALID_NAME, NAME_EXISTS, SOURCE_CHANGED }

    internal fun availableMigrationCopyName(baseName: String): String {
        var candidate = baseName
        var number = 2
        while (sharedPref.contains(candidate)) {
            candidate = context.getString(R.string.waydroid_profile_copy_numbered_name, baseName, number++)
        }
        return candidate
    }

    internal fun saveMigrationCopy(
        sourceName: String,
        sourceLines: Set<String>,
        copyName: String,
        copyLines: Set<String>
    ): MigrationSaveResult {
        if (copyName.isBlank() || copyName == KEY_LAST_SELECTED_PROFILE ||
            copyName.startsWith("designated_profile_")
        ) return MigrationSaveResult.INVALID_NAME
        if (sharedPref.contains(copyName)) return MigrationSaveResult.NAME_EXISTS
        if (sharedPref.getStringSet(sourceName, null) != sourceLines) return MigrationSaveResult.SOURCE_CHANGED
        sharedPref.edit().putStringSet(copyName, copyLines).apply()
        return MigrationSaveResult.SAVED
    }

    companion object {
        const val MOUSE_RIGHT = "MOUSE_RIGHT"
        const val KEY_LAST_SELECTED_PROFILE = "last_selected_profile"
        internal const val DEFAULT_PROFILE_NAME = "Default"

        fun parse(lines: Set<String>?): KeymapProfile {
            val profile = KeymapProfile()
            if (lines != null) profile.disabled = true
            profile.keySemantics = ProfileKeySemantics.parse(
                lines?.singleOrNull { it.startsWith(ProfileKeySemantics.TAG) }
            )
            if (profile.keySemantics == ProfileKeySemantics.PHYSICAL_EVDEV) {
                profile.waydroidShortcuts = ProfileShortcuts.parse(lines.orEmpty())
            }
            lines?.forEach { line ->

                val data = line.split("\\s+".toRegex()).dropLastWhile { it.isEmpty() }.toTypedArray() // Split a String like KEY_G 760.86346 426.18607
                when (data[0]) {
                    MouseAimConfig.TAG ->
                        profile.mouseAimConfig = MouseAimConfig(data)

                    Dpad.TAG,
                    Dpad.TAG_ARROW_KEYS ->
                        if (data.size >= 12)
                            for (i in profile.dpadArray.indices)
                                if (profile.dpadArray[i] == null) {
                                    profile.dpadArray[i] = Dpad(data)
                                    break
                                }

                    MOUSE_RIGHT -> if (data.size >= 3) {
                        profile.rightClick = Key()
                        profile.rightClick!!.x = data[1].toFloat()
                        profile.rightClick!!.y = data[2].toFloat()
                    }

                    "APPLICATION" -> if (data.size >= 2)
                        profile.packageName = data[1]

                    "ENABLED" ->
                        profile.disabled = false

                    "SCREENSIZE" -> if (data.size >= 3) {
                        profile.xRes = data[1].toInt()
                        profile.yRes = data[2].toInt()
                    }

                    MacroIdUtils.TAG ->
                        if (data.size >= 3) {
                            val macroId = data[1]
                            val macro = Macro()
                            macro.triggerKey = data[2]
                            profile.macroIdMap[macroId] = macro
                        }

                    SwipeKey.TAG ->
                        if (data.size > 6) profile.swipeKeys.add(SwipeKey(data))

                    ShiftKey.TAG ->
                        if (ShiftKey.isValidData(data)) profile.shiftKeys.add(ShiftKey(data))

                    Camera.TAG ->
                        if (data.size >= 6)
                            profile.camera = Camera(data)

                    MouseWalk.TAG ->
                        if (data.size == 4)
                            profile.mouseWalk = MouseWalk(data)

                    else -> {
                        if (data.size == 4 && data[0].startsWith("KEY_")) {
                            val key = Key(data)
                            profile.keys.add(key)
                        }
                    }
                }
            }
            return profile
        }
    }
}
