package xtr.keymapper.ui.home.destinations

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.view.KeyCharacterMap
import android.view.KeyEvent
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import xtr.keymapper.keymap.KeymapConfig

class SettingsScreenTest {

    private fun fakeContext(): Pair<Context, MutableMap<String, Any?>> {
        val storage = mutableMapOf<String, Any?>()

        fun newEditor(): SharedPreferences.Editor {
            val staged = mutableMapOf<String, Any?>()
            val removals = mutableSetOf<String>()
            var clear = false

            return Proxy.newProxyInstance(
                SharedPreferences.Editor::class.java.classLoader,
                arrayOf(SharedPreferences.Editor::class.java),
            ) { proxy, method, args ->
                when (method.name) {
                    "putBoolean", "putFloat", "putInt", "putString" -> {
                        val key = args[0] as String
                        removals.remove(key)
                        staged[key] = args[1]
                        proxy
                    }
                    "remove" -> {
                        val key = args[0] as String
                        staged.remove(key)
                        removals.add(key)
                        proxy
                    }
                    "clear" -> {
                        staged.clear()
                        removals.clear()
                        clear = true
                        proxy
                    }
                    "commit", "apply" -> {
                        if (clear) {
                            storage.clear()
                            clear = false
                        }
                        removals.forEach { storage.remove(it) }
                        removals.clear()
                        storage.putAll(staged)
                        staged.clear()
                        if (method.name == "commit") true else null
                    }
                    else -> proxy
                }
            } as SharedPreferences.Editor
        }

        val prefs = Proxy.newProxyInstance(
            SharedPreferences::class.java.classLoader,
            arrayOf(SharedPreferences::class.java),
        ) { _, method, args ->
            when (method.name) {
                "getAll" -> HashMap(storage)
                "getBoolean" -> (storage[args[0] as String] as? Boolean) ?: (args[1] as Boolean)
                "getFloat" -> (storage[args[0] as String] as? Float) ?: (args[1] as Float)
                "getInt" -> (storage[args[0] as String] as? Int) ?: (args[1] as Int)
                "getString" -> (storage[args[0] as String] as? String) ?: (args[1] as? String)
                "contains" -> storage.containsKey(args[0] as String)
                "edit" -> newEditor()
                else -> null
            }
        } as SharedPreferences

        val context = object : ContextWrapper(null) {
            override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences = prefs
        }
        return context to storage
    }

    @Test
    fun sliderConstantsMatchEditorRangesAndSteps() {
        assertEquals(0f, OPACITY_MIN, 0.0001f)
        assertEquals(1f, OPACITY_MAX, 0.0001f)
        assertEquals(0f, FLOATING_KEYS_SIZE_MIN, 0.0001f)
        assertEquals(1f, FLOATING_KEYS_SIZE_MAX, 0.0001f)
        assertEquals(0f, MOUSE_SENSITIVITY_MIN, 0.0001f)
        assertEquals(5f, MOUSE_SENSITIVITY_MAX, 0.0001f)
        assertEquals(0f, SCROLL_SPEED_MIN, 0.0001f)
        assertEquals(5f, SCROLL_SPEED_MAX, 0.0001f)
        assertEquals(0, SWIPE_DELAY_MIN)
        assertEquals(500, SWIPE_DELAY_MAX)
        assertEquals(0, SHIFT_TRANSITION_MIN)
        assertEquals(500, SHIFT_TRANSITION_MAX)
        assertEquals(10, SHIFT_TRANSITION_STEP)
        assertEquals(49, SHIFT_TRANSITION_SLIDER_STEPS)
        assertEquals(1f, TOUCH_JITTER_SPREAD_MIN, 0.0001f)
        assertEquals(50f, TOUCH_JITTER_SPREAD_MAX, 0.0001f)
        assertEquals(48, TOUCH_JITTER_SPREAD_SLIDER_STEPS)
    }

    @Test
    fun toSettingsUiStateClampsAndSnapsAllSliderRanges() {
        val config = KeymapConfig(null).apply {
            showControlsOpacity = 1.8f
            floatingKeysSize = 1.75f
            mouseSensitivity = -0.5f
            scrollSpeed = 8.2f
            swipeDelayMs = 750
            shiftTransitionMs = 126
            touchJitterSpread = 15.6f
        }

        val state = config.toSettingsUiState()

        assertEquals(1f, state.showControlsOpacity, 0.0001f)
        assertEquals(1f, state.floatingKeysSize, 0.0001f)
        assertEquals(0f, state.mouseSensitivity, 0.0001f)
        assertEquals(5f, state.scrollSpeed, 0.0001f)
        assertEquals(500, state.swipeDelayMs)
        assertEquals(130, state.shiftTransitionMs)
        assertEquals(16f, state.touchJitterSpread, 0.0001f)
    }

    @Test
    fun toSettingsUiStateAllowsZeroForFloatingKeysMouseSensitivityScrollSpeedAndSwipeDelay() {
        val config = KeymapConfig(null).apply {
            showControlsOpacity = 0f
            floatingKeysSize = 0f
            mouseSensitivity = 0f
            scrollSpeed = 0f
            swipeDelayMs = 0
            shiftTransitionMs = 0
            touchJitterSpread = 0f
        }

        val state = config.toSettingsUiState()

        assertEquals(0f, state.showControlsOpacity, 0.0001f)
        assertEquals(0f, state.floatingKeysSize, 0.0001f)
        assertEquals(0f, state.mouseSensitivity, 0.0001f)
        assertEquals(0f, state.scrollSpeed, 0.0001f)
        assertEquals(0, state.swipeDelayMs)
        assertEquals(0, state.shiftTransitionMs)
        assertEquals(1f, state.touchJitterSpread, 0.0001f)
    }

    @Test
    fun applyToPersistsAllSettingsAndShortcutsViaSharedPrefs() {
        val (context, _) = fakeContext()
        val config = KeymapConfig(context).apply {
            inputMode = KeymapConfig.MODE_ROOT
        }

        val edited = SettingsUiState(
            disableAutoProfiling = false,
            editorOverlay = true,
            showControls = true,
            showControlsOpacity = 0.65f,
            floatingKeysSize = 0.8f,
            blockKeyboardInput = true,
            mouseSensitivity = 2.75f,
            scrollSpeed = 0.25f,
            ctrlMouseWheelZoom = true,
            ctrlDragMouseGesture = false,
            rightClickMouseAim = false,
            keyGraveMouseAim = false,
            mouseAimToggle = false,
            touchpadInputMode = KeymapConfig.TOUCHPAD_RELATIVE,
            touchJitter = true,
            touchJitterSpread = 24.4f,
            swipeDelayMs = 350,
            shiftTransitionMs = 244,
            pauseResumeShortcutKey = "f1",
            pauseResumeShortcutModifier = KeymapConfig.KEY_ALT,
            launchEditorShortcutKey = "KEY_G",
            launchEditorShortcutModifier = KeymapConfig.KEY_CTRL,
            switchProfileShortcutKey = "tab",
            switchProfileShortcutModifier = KeymapConfig.KEY_ALT,
            blockKeyboardShortcutKey = "k",
            blockKeyboardShortcutModifier = KeymapConfig.KEY_ALT,
            mouseAimShortcutKey = "mmb",
        )

        edited.applyTo(config)

        val reloaded = KeymapConfig(context).toSettingsUiState()
        assertFalse(reloaded.disableAutoProfiling)
        assertTrue(reloaded.editorOverlay)
        assertTrue(reloaded.showControls)
        assertEquals(0.65f, reloaded.showControlsOpacity, 0.0001f)
        assertEquals(0.8f, reloaded.floatingKeysSize, 0.0001f)
        assertTrue(reloaded.blockKeyboardInput)
        assertEquals(2.75f, reloaded.mouseSensitivity, 0.0001f)
        assertEquals(0.25f, reloaded.scrollSpeed, 0.0001f)
        assertTrue(reloaded.ctrlMouseWheelZoom)
        assertFalse(reloaded.ctrlDragMouseGesture)
        assertFalse(reloaded.rightClickMouseAim)
        assertFalse(reloaded.keyGraveMouseAim)
        assertFalse(reloaded.mouseAimToggle)
        assertEquals(KeymapConfig.TOUCHPAD_RELATIVE, reloaded.touchpadInputMode)
        assertTrue(reloaded.touchJitter)
        assertEquals(24f, reloaded.touchJitterSpread, 0.0001f)
        assertEquals(350, reloaded.swipeDelayMs)
        assertEquals(240, reloaded.shiftTransitionMs)
        assertEquals("KEY_F1", reloaded.pauseResumeShortcutKey)
        assertEquals(KeymapConfig.KEY_ALT, reloaded.pauseResumeShortcutModifier)
        assertEquals("KEY_G", reloaded.launchEditorShortcutKey)
        assertEquals(KeymapConfig.KEY_CTRL, reloaded.launchEditorShortcutModifier)
        assertEquals("KEY_TAB", reloaded.switchProfileShortcutKey)
        assertEquals(KeymapConfig.KEY_ALT, reloaded.switchProfileShortcutModifier)
        assertEquals("KEY_K", reloaded.blockKeyboardShortcutKey)
        assertEquals(KeymapConfig.KEY_ALT, reloaded.blockKeyboardShortcutModifier)
        assertEquals("KEY_MMB", reloaded.mouseAimShortcutKey)
    }

    @Test
    fun applyToDoesNotOverwriteBlockKeyboardInputOutsideRootMode() {
        val (context, _) = fakeContext()
        val config = KeymapConfig(context).apply {
            inputMode = KeymapConfig.MODE_SHIZUKU
            blockKeyboardInput = false
        }

        SettingsUiState(blockKeyboardInput = true).applyTo(config)

        assertFalse(config.blockKeyboardInput)
        assertFalse(KeymapConfig(context).blockKeyboardInput)
    }

    @Test
    fun applyToClearsMouseAimShortcutKeyWhenEmpty() {
        val (context, _) = fakeContext()
        val config = KeymapConfig(context).apply {
            mouseAimShortcutKey = "KEY_RMB"
            applySharedPrefs()
        }

        val cleared = config.toSettingsUiState().copy(mouseAimShortcutKey = "")
        cleared.applyTo(config)

        assertEquals("", KeymapConfig(context).mouseAimShortcutKey)
        assertEquals("", KeymapConfig(context).toSettingsUiState().mouseAimShortcutKey)
    }

    @Test
    fun shortcutNormalizationHelpersHandlePrefixesCaseAndEmptyValues() {
        assertEquals(KeymapConfig.KEY_CTRL, normalizeShortcutModifier(null))
        assertEquals(KeymapConfig.KEY_CTRL, normalizeShortcutModifier(""))
        assertEquals(KeymapConfig.KEY_CTRL, normalizeShortcutModifier("ctrl"))
        assertEquals(KeymapConfig.KEY_ALT, normalizeShortcutModifier("alt"))
        assertEquals(KeymapConfig.KEY_ALT, normalizeShortcutModifier("ALT"))

        assertEquals("KEY_P", normalizeShortcutKey("p", fallback = "KEY_P"))
        assertEquals("KEY_F12", normalizeShortcutKey("  key_f12 ", fallback = "KEY_P"))
        assertEquals("KEY_P", normalizeShortcutKey("", allowEmpty = false, fallback = "KEY_P"))
        assertEquals("KEY_P", normalizeShortcutKey("KEY_", allowEmpty = false, fallback = "KEY_P"))
        assertEquals("", normalizeShortcutKey("", allowEmpty = true))
        assertEquals("", normalizeShortcutKey("KEY_", allowEmpty = true))
        assertEquals("KEY_MMB", normalizeShortcutKey("mmb", allowEmpty = true))
        assertEquals("KEY_RMB", normalizeShortcutKey("KEY_RMB", allowEmpty = true))

        assertEquals("P", formatShortcutKeyLabel("KEY_P"))
        assertEquals("MMB", formatShortcutKeyLabel("KEY_MMB"))
        assertEquals("", formatShortcutKeyLabel("KEY_"))
        assertEquals("", formatShortcutKeyLabel(null))
    }

    @Test
    fun snapHelpersHandleBoundariesAndRounding() {
        assertEquals(0, snapShiftTransitionMs(-20))
        assertEquals(0, snapShiftTransitionMs(4))
        assertEquals(10, snapShiftTransitionMs(5))
        assertEquals(500, snapShiftTransitionMs(496))
        assertEquals(500, snapShiftTransitionMs(900))

        assertEquals(1f, snapTouchJitterSpread(-5f), 0.0001f)
        assertEquals(1f, snapTouchJitterSpread(0.4f), 0.0001f)
        assertEquals(15f, snapTouchJitterSpread(15.4f), 0.0001f)
        assertEquals(16f, snapTouchJitterSpread(15.5f), 0.0001f)
        assertEquals(50f, snapTouchJitterSpread(80f), 0.0001f)
    }

    @Test
    fun savingUnrelatedControlPreservesExistingUnsetKeyPrefixBinding() {
        val (context, storage) = fakeContext()
        storage["pause_resume_shortcut"] = "KEY_"
        storage["launch_editor_shortcut"] = "KEY_"
        storage["switch_profile_shortcut"] = "KEY_"
        storage["block_keyboard_shortcut"] = "KEY_"

        val initialConfig = KeymapConfig(context)
        assertEquals("KEY_", initialConfig.pauseResumeShortcutKey)

        val loadedState = initialConfig.toSettingsUiState()
        assertEquals("KEY_", loadedState.pauseResumeShortcutKey)
        assertEquals("", formatShortcutKeyLabel(loadedState.pauseResumeShortcutKey))

        val updatedState = loadedState.copy(disableAutoProfiling = !loadedState.disableAutoProfiling)
        updatedState.applyTo(initialConfig)

        val reloadedConfig = KeymapConfig(context)
        assertEquals("KEY_", reloadedConfig.pauseResumeShortcutKey)
        assertEquals("KEY_", reloadedConfig.launchEditorShortcutKey)
        assertEquals("KEY_", reloadedConfig.switchProfileShortcutKey)
        assertEquals("KEY_", reloadedConfig.blockKeyboardShortcutKey)
        assertEquals("KEY_", reloadedConfig.toSettingsUiState().pauseResumeShortcutKey)
    }

    @Test
    fun missingShortcutPreferencesUseKeymapConfigDefaults() {
        val (context, _) = fakeContext()

        val loadedState = KeymapConfig(context).toSettingsUiState()

        assertEquals("KEY_P", loadedState.pauseResumeShortcutKey)
        assertEquals("KEY_E", loadedState.launchEditorShortcutKey)
        assertEquals("KEY_S", loadedState.switchProfileShortcutKey)
        assertEquals("KEY_B", loadedState.blockKeyboardShortcutKey)
    }

    @Test
    fun previewKeyHandlerSkipsFocusNavigationAndModifierKeysWhileCapturingShortcutKeys() {
        val physicalDeviceId = 1

        // Focus navigation keys must pass through so keyboard users can reach Save / Cancel.
        assertNull(resolveCapturedShortcutKeyOrNull(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_TAB, physicalDeviceId))
        assertNull(resolveCapturedShortcutKeyOrNull(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP, physicalDeviceId))
        assertNull(resolveCapturedShortcutKeyOrNull(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN, physicalDeviceId))
        assertNull(resolveCapturedShortcutKeyOrNull(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, physicalDeviceId))
        assertNull(resolveCapturedShortcutKeyOrNull(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT, physicalDeviceId))
        assertNull(resolveCapturedShortcutKeyOrNull(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, physicalDeviceId))

        // Modifier-only presses (e.g. Shift in Shift+Tab) must not overwrite the draft shortcut.
        assertNull(resolveCapturedShortcutKeyOrNull(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SHIFT_LEFT, physicalDeviceId))
        assertNull(resolveCapturedShortcutKeyOrNull(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SHIFT_RIGHT, physicalDeviceId))
        assertNull(resolveCapturedShortcutKeyOrNull(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_CTRL_LEFT, physicalDeviceId))
        assertNull(resolveCapturedShortcutKeyOrNull(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ALT_LEFT, physicalDeviceId))

        // Virtual keyboard and key-up events are not captured by the preview handler.
        assertNull(
            resolveCapturedShortcutKeyOrNull(
                KeyEvent.ACTION_DOWN,
                KeyEvent.KEYCODE_F1,
                KeyCharacterMap.VIRTUAL_KEYBOARD,
            ),
        )
        assertNull(resolveCapturedShortcutKeyOrNull(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_F1, physicalDeviceId))

        // Physical shortcut keys are still captured.
        assertEquals("F1", resolveCapturedShortcutKeyOrNull(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_F1, physicalDeviceId))
        assertEquals("P", resolveCapturedShortcutKeyOrNull(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_P, physicalDeviceId))
    }
}
