package xtr.keymapper.desktop

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import xtr.keymapper.dpad.DpadKeyCodes
import xtr.keymapper.keymap.KeymapConfig
import xtr.keymapper.keymap.KeymapProfile
import xtr.keymapper.keymap.element.Camera
import xtr.keymapper.keymap.element.Dpad
import xtr.keymapper.keymap.element.Key
import xtr.keymapper.keymap.element.ShiftKey
import xtr.keymapper.keymap.element.SwipeKey
import xtr.keymapper.macro.Macro

class VirtualDisplayKeyTranslatorTest {

    @Test
    fun scanCodeTakesPrecedenceOverKeyCode() {
        // Linux evdev scanCode 30 is KEY_A even if Android keyCode differs.
        assertEquals(
            "KEY_A",
            VirtualDisplayKeyTranslator.resolveEvdevKeyLabel(30, KeyEvent.KEYCODE_B),
        )
    }

    @Test
    fun fallsBackToKeyCodeAndDisplayLabelWhenScanCodeMissing() {
        assertEquals(
            "KEY_SPACE",
            VirtualDisplayKeyTranslator.resolveEvdevKeyLabel(0, KeyEvent.KEYCODE_SPACE),
        )
        assertEquals(
            "KEY_LEFTCTRL",
            VirtualDisplayKeyTranslator.resolveEvdevKeyLabel(0, KeyEvent.KEYCODE_CTRL_LEFT),
        )
        assertEquals(
            "KEY_K",
            VirtualDisplayKeyTranslator.resolveEvdevKeyLabel(0, KeyEvent.KEYCODE_UNKNOWN, 'k'),
        )
        assertNull(
            VirtualDisplayKeyTranslator.resolveEvdevKeyLabel(0, KeyEvent.KEYCODE_UNKNOWN, '\u0000'),
        )
    }

    @Test
    fun detectsMappedElementsAndShortcuts() {
        val config = KeymapConfig(null).apply {
            mouseAimShortcutKey = "KEY_F1"
            keyGraveMouseAim = true
            pauseResumeShortcutKey = "KEY_P"
            pauseResumeShortcutKeyModifier = KeymapConfig.KEY_CTRL
            launchEditorShortcutKey = "KEY_E"
            launchEditorShortcutKeyModifier = KeymapConfig.KEY_ALT
            switchProfileShortcutKey = "KEY_S"
            switchProfileShortcutKeyModifier = KeymapConfig.KEY_CTRL
        }
        val profile = KeymapProfile().apply {
            disabled = false
            keys.add(Key().apply { code = "KEY_SPACE" })
            dpadArray[0] = Dpad(
                arrayOf("DPAD", "0", "0", "50", "50", "50", "100", "100", "KEY_W", "KEY_S", "KEY_A", "KEY_D")
            )
            swipeKeys.add(SwipeKey().apply {
                key1.code = "Q"
                key2.code = "R"
            })
            shiftKeys.add(ShiftKey().apply {
                key1.code = "z"
                key2.code = "c"
            })
            macroIdMap["m1"] = Macro().apply { triggerKey = "M" }
            camera = Camera().apply { triggerKeyCode = "KEY_LEFTALT" }
        }

        // Key / Dpad / Swipe / Shift / Macro / Camera / Aim
        assertTrue(VirtualDisplayKeyTranslator.isKeyMapped("KEY_SPACE", profile, config, false, false))
        assertTrue(VirtualDisplayKeyTranslator.isKeyMapped("KEY_W", profile, config, false, false))
        assertTrue(VirtualDisplayKeyTranslator.isKeyMapped("KEY_Q", profile, config, false, false))
        assertTrue(VirtualDisplayKeyTranslator.isKeyMapped("KEY_Z", profile, config, false, false))
        assertTrue(VirtualDisplayKeyTranslator.isKeyMapped("KEY_M", profile, config, false, false))
        assertTrue(VirtualDisplayKeyTranslator.isKeyMapped("KEY_LEFTALT", profile, config, false, false))
        assertTrue(VirtualDisplayKeyTranslator.isKeyMapped("KEY_F1", profile, config, false, false))
        assertTrue(VirtualDisplayKeyTranslator.isKeyMapped("KEY_GRAVE", profile, config, false, false))

        // Ctrl / Alt shortcuts
        assertTrue(VirtualDisplayKeyTranslator.isKeyMapped("KEY_P", profile, config, ctrlPressed = true, altPressed = false))
        assertFalse(VirtualDisplayKeyTranslator.isKeyMapped("KEY_P", profile, config, ctrlPressed = false, altPressed = false))
        assertTrue(VirtualDisplayKeyTranslator.isKeyMapped("KEY_E", profile, config, ctrlPressed = false, altPressed = true))
        assertFalse(VirtualDisplayKeyTranslator.isKeyMapped("KEY_E", profile, config, ctrlPressed = true, altPressed = false))

        // Unmapped keys pass through to app
        assertFalse(VirtualDisplayKeyTranslator.isKeyMapped("KEY_H", profile, config, false, false))
        assertFalse(VirtualDisplayKeyTranslator.isKeyMapped("KEY_ENTER", profile, config, false, false))
    }

    @Test
    fun disabledProfileSuppressesBindingsWhileAllowingShortcuts() {
        val config = KeymapConfig(null).apply {
            pauseResumeShortcutKey = "KEY_P"
            pauseResumeShortcutKeyModifier = KeymapConfig.KEY_CTRL
        }
        val profile = KeymapProfile().apply {
            disabled = true
            keys.add(Key().apply { code = "KEY_W" })
        }

        assertFalse(VirtualDisplayKeyTranslator.isKeyMapped("KEY_W", profile, config, false, false))
        assertTrue(VirtualDisplayKeyTranslator.isKeyMapped("KEY_P", profile, config, ctrlPressed = true, altPressed = false))
    }
}
