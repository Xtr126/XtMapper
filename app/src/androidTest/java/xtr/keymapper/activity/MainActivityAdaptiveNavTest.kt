package xtr.keymapper.activity

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.view.KeyEvent
import android.view.KeyboardShortcutGroup
import android.view.ViewGroup
import android.widget.EditText
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import xtr.keymapper.R
import xtr.keymapper.TouchPointer
import xtr.keymapper.keymap.KeymapConfig
import xtr.keymapper.keymap.KeymapProfiles
import xtr.keymapper.ui.home.destinations.SettingsUiState
import xtr.keymapper.ui.home.destinations.applyTo
import xtr.keymapper.ui.home.destinations.buildProfilesZipBytes
import xtr.keymapper.ui.home.destinations.importProfilesFromZipUri
import xtr.keymapper.ui.home.destinations.toSettingsUiState
import xtr.keymapper.ui.home.destinations.writeZipBytesToUri
import xtr.keymapper.ui.navigation.XtDestination
import xtr.keymapper.ui.navigation.XtShortcutAction
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class MainActivityAdaptiveNavTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    private fun snapshotPrefs(name: String): Pair<SharedPreferences, Map<String, Any?>> {
        val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        val snapshot = prefs.all.mapValues { (_, value) ->
            if (value is Set<*>) value.filterIsInstance<String>().toSet() else value
        }
        return prefs to snapshot
    }

    private fun restorePrefs(prefs: SharedPreferences, snapshot: Map<String, Any?>) {
        prefs.edit().clear().apply {
            for ((key, value) in snapshot) when (value) {
                is Boolean -> putBoolean(key, value)
                is Float -> putFloat(key, value)
                is Int -> putInt(key, value)
                is Long -> putLong(key, value)
                is String -> putString(key, value)
                is Set<*> -> putStringSet(key, value.filterIsInstance<String>().toSet())
            }
        }.commit()
    }

    @Test
    fun profilesZipExportImportRoundTripRestoresMissingWithoutOverwritingExisting() {
        val (profilesPrefs, savedProfiles) = snapshotPrefs("profiles")
        val profiles = KeymapProfiles(context)
        val runId = UUID.randomUUID().toString()
        val exportProfile = "__inst_test_export_${runId}__"
        val existingProfile = "__inst_test_existing_${runId}__"
        val tempZipFile = File.createTempFile("xtmapper_inst_profiles_", ".zip", context.cacheDir)
        val zipUri = Uri.fromFile(tempZipFile)

        try {
            assertFalse(profiles.profileExists(exportProfile))
            assertFalse(profiles.profileExists(existingProfile))

            val exportPackage = "com.example.inst.export"
            val existingOriginalPackage = "com.example.inst.existing.original"
            val existingMutatedPackage = "com.example.inst.existing.mutated"

            assertTrue(
                profiles.saveProfile(
                    profileName = exportProfile,
                    lines = arrayListOf("KEY_A 120.0 240.0 0.0", "KEY_B 320.0 480.0 0.0"),
                    packageName = exportPackage,
                    enabled = true,
                    xRes = 1920,
                    yRes = 1080,
                )
            )
            assertTrue(
                profiles.saveProfile(
                    profileName = existingProfile,
                    lines = arrayListOf("KEY_X 100.0 200.0 0.0"),
                    packageName = existingOriginalPackage,
                    enabled = true,
                    xRes = 1920,
                    yRes = 1080,
                )
            )

            val zipBytes = buildProfilesZipBytes(context, listOf(exportProfile, existingProfile))
            assertNotNull("Expected non-null ZIP bytes from export", zipBytes)
            assertTrue("Expected non-empty ZIP bytes", zipBytes!!.isNotEmpty())
            assertTrue("Expected ZIP bytes to write to file URI", writeZipBytesToUri(context, zipUri, zipBytes))

            // Delete the first profile and mutate the second profile locally before importing
            profiles.deleteProfile(exportProfile)
            assertFalse(profiles.profileExists(exportProfile))

            assertTrue(
                profiles.saveProfile(
                    profileName = existingProfile,
                    lines = arrayListOf("KEY_Z 555.0 666.0 0.0"),
                    packageName = existingMutatedPackage,
                    enabled = true,
                    xRes = 1920,
                    yRes = 1080,
                )
            )

            val importedCount = importProfilesFromZipUri(context, zipUri)
            assertEquals("Only the missing profile should be imported", 1, importedCount)

            assertTrue(profiles.profileExists(exportProfile))
            val restoredExport = profiles.getProfile(exportProfile, false)
            assertEquals(exportPackage, restoredExport.packageName)
            assertEquals(setOf("KEY_A", "KEY_B"), restoredExport.keys.map { it.code }.toSet())
            assertEquals(2, restoredExport.mappedKeyCount())

            val localExisting = profiles.getProfile(existingProfile, false)
            assertEquals(
                "Existing local profile must not be overwritten by import",
                existingMutatedPackage,
                localExisting.packageName,
            )
            assertEquals(setOf("KEY_Z"), localExisting.keys.map { it.code }.toSet())
        } finally {
            restorePrefs(profilesPrefs, savedProfiles)
            tempZipFile.delete()
        }
    }

    @Test
    fun settingsUiStateApplyToPersistsAcrossKeymapConfigInstances() {
        val (settingsPrefs, savedSettings) = snapshotPrefs("settings")

        try {
            val config = KeymapConfig(context)
            val updatedState = SettingsUiState(
                disableAutoProfiling = false,
                editorOverlay = true,
                showControls = true,
                showControlsOpacity = 0.65f,
                floatingKeysSize = 0.75f,
                blockKeyboardInput = true,
                mouseSensitivity = 2.25f,
                scrollSpeed = 3.5f,
                ctrlMouseWheelZoom = true,
                ctrlDragMouseGesture = false,
                rightClickMouseAim = false,
                keyGraveMouseAim = false,
                mouseAimToggle = false,
                touchpadInputMode = KeymapConfig.TOUCHPAD_RELATIVE,
                touchJitter = true,
                touchJitterSpread = 24f,
                swipeDelayMs = 45,
                shiftTransitionMs = 220,
                pauseResumeShortcutKey = "KEY_F9",
                pauseResumeShortcutModifier = KeymapConfig.KEY_ALT,
                launchEditorShortcutKey = "KEY_F10",
                launchEditorShortcutModifier = KeymapConfig.KEY_CTRL,
                switchProfileShortcutKey = "KEY_F11",
                switchProfileShortcutModifier = KeymapConfig.KEY_ALT,
                blockKeyboardShortcutKey = "KEY_F12",
                blockKeyboardShortcutModifier = KeymapConfig.KEY_ALT,
                mouseAimShortcutKey = "KEY_M",
            )

            updatedState.applyTo(config)

            val reloaded = KeymapConfig(context)
            assertEquals(false, reloaded.disableAutoProfiling)
            assertEquals(true, reloaded.editorOverlay)
            assertEquals(true, reloaded.showControls)
            assertEquals(0.65f, reloaded.showControlsOpacity, 0.001f)
            assertEquals(0.75f, reloaded.floatingKeysSize, 0.001f)
            if (config.isRootMode) {
                assertEquals(true, reloaded.blockKeyboardInput)
            }
            assertEquals(2.25f, reloaded.mouseSensitivity ?: -1f, 0.001f)
            assertEquals(3.5f, reloaded.scrollSpeed ?: -1f, 0.001f)
            assertEquals(true, reloaded.ctrlMouseWheelZoom)
            assertEquals(false, reloaded.ctrlDragMouseGesture)
            assertEquals(false, reloaded.rightClickMouseAim)
            assertEquals(false, reloaded.keyGraveMouseAim)
            assertEquals(false, reloaded.mouseAimToggle)
            assertEquals(KeymapConfig.TOUCHPAD_RELATIVE, reloaded.touchpadInputMode)
            assertEquals(true, reloaded.touchJitter)
            assertEquals(24f, reloaded.touchJitterSpread, 0.001f)
            assertEquals(45, reloaded.swipeDelayMs)
            assertEquals(220, reloaded.shiftTransitionMs)
            assertEquals("KEY_F9", reloaded.pauseResumeShortcutKey)
            assertEquals(KeymapConfig.KEY_ALT, reloaded.pauseResumeShortcutKeyModifier)
            assertEquals("KEY_F10", reloaded.launchEditorShortcutKey)
            assertEquals(KeymapConfig.KEY_CTRL, reloaded.launchEditorShortcutKeyModifier)
            assertEquals("KEY_F11", reloaded.switchProfileShortcutKey)
            assertEquals(KeymapConfig.KEY_ALT, reloaded.switchProfileShortcutKeyModifier)
            assertEquals("KEY_F12", reloaded.blockKeyboardShortcutKey)
            assertEquals(KeymapConfig.KEY_ALT, reloaded.blockKeyboardShortcutKeyModifier)
            assertEquals("KEY_M", reloaded.mouseAimShortcutKey)

            val expectedState = if (config.isRootMode) {
                updatedState
            } else {
                updatedState.copy(blockKeyboardInput = reloaded.blockKeyboardInput)
            }
            assertEquals(expectedState, reloaded.toSettingsUiState())
        } finally {
            restorePrefs(settingsPrefs, savedSettings)
        }
    }

    @Test
    fun mainActivityProvidesKeyboardShortcutsAndGuardsEditTextFocus() {
        val (profilesPrefs, savedProfiles) = snapshotPrefs("profiles")
        val (settingsPrefs, savedSettings) = snapshotPrefs("settings")
        val savedSelectedProfile = TouchPointer.currentSelectedProfile

        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val groups = mutableListOf<KeyboardShortcutGroup>()
                activity.onProvideKeyboardShortcuts(groups, null, -1)

                val navGroupLabel = activity.getString(R.string.shortcut_group_navigation)
                val actionsGroupLabel = activity.getString(R.string.shortcut_group_actions)

                val navGroup = groups.firstOrNull { it.label == navGroupLabel }
                val actionsGroup = groups.firstOrNull { it.label == actionsGroupLabel }
                assertNotNull("Expected Navigation shortcut group", navGroup)
                assertNotNull("Expected Actions shortcut group", actionsGroup)

                val digitNavItems = navGroup!!.items.filter {
                    it.keycode in KeyEvent.KEYCODE_1..KeyEvent.KEYCODE_8 &&
                        it.modifiers == KeyEvent.META_CTRL_ON
                }
                assertEquals(
                    "Expected 8 Ctrl+1..8 navigation shortcuts",
                    8,
                    digitNavItems.size,
                )

                val settingsShortcut = digitNavItems.firstOrNull {
                    it.label == activity.getString(R.string.nav_settings)
                }
                assertNotNull("Expected Settings shortcut in Navigation group", settingsShortcut)
                assertEquals(KeyEvent.KEYCODE_4, settingsShortcut!!.keycode)
                assertEquals(KeyEvent.META_CTRL_ON, settingsShortcut.modifiers)

                val hardwareShortcut = digitNavItems.firstOrNull {
                    it.label == activity.getString(R.string.nav_hardware)
                }
                assertNotNull("Expected Hardware shortcut in Navigation group", hardwareShortcut)
                assertEquals(KeyEvent.KEYCODE_7, hardwareShortcut!!.keycode)
                assertEquals(KeyEvent.META_CTRL_ON, hardwareShortcut.modifiers)

                assertTrue("Expected Actions shortcut group to be non-empty", actionsGroup!!.items.isNotEmpty())

                val originalHandler = activity.shortcutActionHandler
                val dispatchedActions = mutableListOf<XtShortcutAction>()
                val contentRoot = activity.findViewById<ViewGroup>(android.R.id.content)
                var addedEditText: EditText? = null

                try {
                    activity.shortcutActionHandler = { action ->
                        dispatchedActions.add(action)
                        true
                    }
                    activity.currentFocus?.clearFocus()

                    val ctrlFourEvent = KeyEvent(
                        0L,
                        0L,
                        KeyEvent.ACTION_DOWN,
                        KeyEvent.KEYCODE_4,
                        0,
                        KeyEvent.META_CTRL_ON,
                    )

                    assertTrue(
                        "Ctrl+4 should be handled when no EditText is focused",
                        activity.dispatchKeyEvent(ctrlFourEvent),
                    )
                    assertEquals(
                        listOf<XtShortcutAction>(XtShortcutAction.Navigate(XtDestination.Settings)),
                        dispatchedActions,
                    )

                    dispatchedActions.clear()
                    val editText = EditText(activity).apply {
                        isFocusable = true
                        isFocusableInTouchMode = true
                    }
                    addedEditText = editText
                    contentRoot.addView(editText)
                    assertTrue("EditText should take focus", editText.requestFocus())
                    assertTrue(
                        "Focused EditText must report as text editor",
                        activity.currentFocus?.onCheckIsTextEditor() == true,
                    )

                    activity.dispatchKeyEvent(ctrlFourEvent)
                    assertTrue(
                        "Ctrl+4 shortcut must be suppressed while EditText has focus",
                        dispatchedActions.isEmpty(),
                    )
                } finally {
                    addedEditText?.let { contentRoot.removeView(it) }
                    activity.shortcutActionHandler = originalHandler
                }
            }
        }
        } finally {
            TouchPointer.currentSelectedProfile = savedSelectedProfile
            restorePrefs(profilesPrefs, savedProfiles)
            restorePrefs(settingsPrefs, savedSettings)
        }
    }
}
