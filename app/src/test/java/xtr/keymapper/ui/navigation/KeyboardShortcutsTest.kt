package xtr.keymapper.ui.navigation

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class KeyboardShortcutsTest {

    private val digitKeys = listOf(
        XtShortcutKey.DIGIT_1,
        XtShortcutKey.DIGIT_2,
        XtShortcutKey.DIGIT_3,
        XtShortcutKey.DIGIT_4,
        XtShortcutKey.DIGIT_5,
        XtShortcutKey.DIGIT_6,
        XtShortcutKey.DIGIT_7,
        XtShortcutKey.DIGIT_8,
    )

    @Test
    fun ctrlDigitsMapToAllDestinationsInOrder() {
        assertEquals(digitKeys.size, XtDestination.allDestinations.size)

        digitKeys.forEachIndexed { index, key ->
            val expected = XtShortcutAction.Navigate(XtDestination.allDestinations[index])
            val actual = resolveShortcutAction(
                key = key,
                isCtrlPressed = true,
                isShiftPressed = false,
                isAltPressed = false,
            )
            assertEquals("Expected Ctrl+${index + 1} to map to $expected", expected, actual)
        }
    }

    @Test
    fun ctrlNResolvesToAddProfile() {
        assertEquals(
            XtShortcutAction.AddProfile,
            resolveShortcutAction(
                key = XtShortcutKey.N,
                isCtrlPressed = true,
                isShiftPressed = false,
                isAltPressed = false,
            ),
        )
    }

    @Test
    fun ctrlShiftSResolvesToToggleService() {
        assertEquals(
            XtShortcutAction.ToggleService,
            resolveShortcutAction(
                key = XtShortcutKey.S,
                isCtrlPressed = true,
                isShiftPressed = true,
                isAltPressed = false,
            ),
        )
    }

    @Test
    fun f1AndCtrlSlashResolveToHelp() {
        assertEquals(
            XtShortcutAction.Navigate(XtDestination.Help),
            resolveShortcutAction(
                key = XtShortcutKey.F1,
                isCtrlPressed = false,
                isShiftPressed = false,
                isAltPressed = false,
            ),
        )
        assertEquals(
            XtShortcutAction.Navigate(XtDestination.Help),
            resolveShortcutAction(
                key = XtShortcutKey.SLASH,
                isCtrlPressed = true,
                isShiftPressed = false,
                isAltPressed = false,
            ),
        )
    }

    @Test
    fun plainKeysWithoutCtrlReturnNullExceptF1() {
        val plainKeys = digitKeys + listOf(
            XtShortcutKey.N,
            XtShortcutKey.S,
            XtShortcutKey.SLASH,
        )
        plainKeys.forEach { key ->
            assertNull(
                "Expected plain $key to return null",
                resolveShortcutAction(
                    key = key,
                    isCtrlPressed = false,
                    isShiftPressed = false,
                    isAltPressed = false,
                ),
            )
        }
    }

    @Test
    fun modifierGuardsReturnNull() {
        // Ctrl+S without Shift
        assertNull(
            resolveShortcutAction(
                key = XtShortcutKey.S,
                isCtrlPressed = true,
                isShiftPressed = false,
                isAltPressed = false,
            ),
        )
        // Ctrl+Shift+1
        assertNull(
            resolveShortcutAction(
                key = XtShortcutKey.DIGIT_1,
                isCtrlPressed = true,
                isShiftPressed = true,
                isAltPressed = false,
            ),
        )
        // Ctrl+Alt+1
        assertNull(
            resolveShortcutAction(
                key = XtShortcutKey.DIGIT_1,
                isCtrlPressed = true,
                isShiftPressed = false,
                isAltPressed = true,
            ),
        )
        // Ctrl+Shift+N
        assertNull(
            resolveShortcutAction(
                key = XtShortcutKey.N,
                isCtrlPressed = true,
                isShiftPressed = true,
                isAltPressed = false,
            ),
        )
        // Alt+F1
        assertNull(
            resolveShortcutAction(
                key = XtShortcutKey.F1,
                isCtrlPressed = false,
                isShiftPressed = false,
                isAltPressed = true,
            ),
        )
        // Ctrl+F1
        assertNull(
            resolveShortcutAction(
                key = XtShortcutKey.F1,
                isCtrlPressed = true,
                isShiftPressed = false,
                isAltPressed = false,
            ),
        )
        // Shift+F1
        assertNull(
            resolveShortcutAction(
                key = XtShortcutKey.F1,
                isCtrlPressed = false,
                isShiftPressed = true,
                isAltPressed = false,
            ),
        )
        // Ctrl+Shift+F1
        assertNull(
            resolveShortcutAction(
                key = XtShortcutKey.F1,
                isCtrlPressed = true,
                isShiftPressed = true,
                isAltPressed = false,
            ),
        )
        // Ctrl+Shift+Slash
        assertNull(
            resolveShortcutAction(
                key = XtShortcutKey.SLASH,
                isCtrlPressed = true,
                isShiftPressed = true,
                isAltPressed = false,
            ),
        )
        // Ctrl+Alt+Shift+S
        assertNull(
            resolveShortcutAction(
                key = XtShortcutKey.S,
                isCtrlPressed = true,
                isShiftPressed = true,
                isAltPressed = true,
            ),
        )
        // Null key
        assertNull(
            resolveShortcutAction(
                key = null,
                isCtrlPressed = true,
                isShiftPressed = false,
                isAltPressed = false,
            ),
        )
        assertNull(
            resolveShortcutAction(
                key = null,
                isCtrlPressed = false,
                isShiftPressed = false,
                isAltPressed = false,
            ),
        )
    }

    @Test
    fun textInputFocusedSuppressesAllShortcuts() {
        digitKeys.forEach { key ->
            assertNull(
                resolveShortcutAction(
                    key = key,
                    isCtrlPressed = true,
                    isShiftPressed = false,
                    isAltPressed = false,
                    isTextInputFocused = true,
                ),
            )
        }
        assertNull(
            resolveShortcutAction(
                key = XtShortcutKey.N,
                isCtrlPressed = true,
                isShiftPressed = false,
                isAltPressed = false,
                isTextInputFocused = true,
            ),
        )
        assertNull(
            resolveShortcutAction(
                key = XtShortcutKey.S,
                isCtrlPressed = true,
                isShiftPressed = true,
                isAltPressed = false,
                isTextInputFocused = true,
            ),
        )
        assertNull(
            resolveShortcutAction(
                key = XtShortcutKey.SLASH,
                isCtrlPressed = true,
                isShiftPressed = false,
                isAltPressed = false,
                isTextInputFocused = true,
            ),
        )
        assertNull(
            resolveShortcutAction(
                key = XtShortcutKey.F1,
                isCtrlPressed = false,
                isShiftPressed = false,
                isAltPressed = false,
                isTextInputFocused = true,
            ),
        )
    }

    @Test
    fun keyCodeToXtShortcutKeyMapsAllSupportedAndRejectsUnknown() {
        val expectedMappings = mapOf(
            KeyEvent.KEYCODE_1 to XtShortcutKey.DIGIT_1,
            KeyEvent.KEYCODE_2 to XtShortcutKey.DIGIT_2,
            KeyEvent.KEYCODE_3 to XtShortcutKey.DIGIT_3,
            KeyEvent.KEYCODE_4 to XtShortcutKey.DIGIT_4,
            KeyEvent.KEYCODE_5 to XtShortcutKey.DIGIT_5,
            KeyEvent.KEYCODE_6 to XtShortcutKey.DIGIT_6,
            KeyEvent.KEYCODE_7 to XtShortcutKey.DIGIT_7,
            KeyEvent.KEYCODE_8 to XtShortcutKey.DIGIT_8,
            KeyEvent.KEYCODE_N to XtShortcutKey.N,
            KeyEvent.KEYCODE_S to XtShortcutKey.S,
            KeyEvent.KEYCODE_SLASH to XtShortcutKey.SLASH,
            KeyEvent.KEYCODE_F1 to XtShortcutKey.F1,
        )

        expectedMappings.forEach { (keyCode, expected) ->
            assertEquals("Expected keyCode=$keyCode to map to $expected", expected, keyCodeToXtShortcutKey(keyCode))
        }

        listOf(
            KeyEvent.KEYCODE_0,
            KeyEvent.KEYCODE_9,
            KeyEvent.KEYCODE_A,
            KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_ESCAPE,
            KeyEvent.KEYCODE_UNKNOWN,
        ).forEach { unsupportedKeyCode ->
            assertNull(
                "Expected keyCode=$unsupportedKeyCode to return null",
                keyCodeToXtShortcutKey(unsupportedKeyCode),
            )
        }
    }

    @Test
    fun resolveAndroidKeyEventShortcutHandlesActionRepeatAndFocus() {
        // ACTION_DOWN with repeatCount = 0 resolves shortcuts
        assertEquals(
            XtShortcutAction.Navigate(XtDestination.Settings),
            resolveAndroidKeyEventShortcut(
                action = KeyEvent.ACTION_DOWN,
                repeatCount = 0,
                keyCode = KeyEvent.KEYCODE_4,
                isCtrlPressed = true,
                isShiftPressed = false,
                isAltPressed = false,
                isTextInputFocused = false,
            ),
        )
        assertEquals(
            XtShortcutAction.ToggleService,
            resolveAndroidKeyEventShortcut(
                action = KeyEvent.ACTION_DOWN,
                repeatCount = 0,
                keyCode = KeyEvent.KEYCODE_S,
                isCtrlPressed = true,
                isShiftPressed = true,
                isAltPressed = false,
                isTextInputFocused = false,
            ),
        )

        // ACTION_UP is ignored
        assertNull(
            resolveAndroidKeyEventShortcut(
                action = KeyEvent.ACTION_UP,
                repeatCount = 0,
                keyCode = KeyEvent.KEYCODE_4,
                isCtrlPressed = true,
                isShiftPressed = false,
                isAltPressed = false,
                isTextInputFocused = false,
            ),
        )

        // Key repeats (repeatCount > 0) are ignored
        assertNull(
            resolveAndroidKeyEventShortcut(
                action = KeyEvent.ACTION_DOWN,
                repeatCount = 1,
                keyCode = KeyEvent.KEYCODE_4,
                isCtrlPressed = true,
                isShiftPressed = false,
                isAltPressed = false,
                isTextInputFocused = false,
            ),
        )

        // Text input focus suppresses all Android key event shortcuts
        assertNull(
            resolveAndroidKeyEventShortcut(
                action = KeyEvent.ACTION_DOWN,
                repeatCount = 0,
                keyCode = KeyEvent.KEYCODE_4,
                isCtrlPressed = true,
                isShiftPressed = false,
                isAltPressed = false,
                isTextInputFocused = true,
            ),
        )
        assertNull(
            resolveAndroidKeyEventShortcut(
                action = KeyEvent.ACTION_DOWN,
                repeatCount = 0,
                keyCode = KeyEvent.KEYCODE_N,
                isCtrlPressed = true,
                isShiftPressed = false,
                isAltPressed = false,
                isTextInputFocused = true,
            ),
        )
        assertNull(
            resolveAndroidKeyEventShortcut(
                action = KeyEvent.ACTION_DOWN,
                repeatCount = 0,
                keyCode = KeyEvent.KEYCODE_S,
                isCtrlPressed = true,
                isShiftPressed = true,
                isAltPressed = false,
                isTextInputFocused = true,
            ),
        )
        assertNull(
            resolveAndroidKeyEventShortcut(
                action = KeyEvent.ACTION_DOWN,
                repeatCount = 0,
                keyCode = KeyEvent.KEYCODE_F1,
                isCtrlPressed = false,
                isShiftPressed = false,
                isAltPressed = false,
                isTextInputFocused = true,
            ),
        )
    }

    @Test
    fun consecutiveAndroidKeyEventShortcutsResolveIndependently() {
        val sequence = listOf(
            Triple(KeyEvent.KEYCODE_4, true, false) to XtShortcutAction.Navigate(XtDestination.Settings),
            Triple(KeyEvent.KEYCODE_2, true, false) to XtShortcutAction.Navigate(XtDestination.Profiles),
            Triple(KeyEvent.KEYCODE_N, true, false) to XtShortcutAction.AddProfile,
            Triple(KeyEvent.KEYCODE_S, true, true) to XtShortcutAction.ToggleService,
            Triple(KeyEvent.KEYCODE_F1, false, false) to XtShortcutAction.Navigate(XtDestination.Help),
            Triple(KeyEvent.KEYCODE_SLASH, true, false) to XtShortcutAction.Navigate(XtDestination.Help),
        )

        sequence.forEach { (input, expected) ->
            val (keyCode, ctrl, shift) = input
            assertEquals(
                expected,
                resolveAndroidKeyEventShortcut(
                    action = KeyEvent.ACTION_DOWN,
                    repeatCount = 0,
                    keyCode = keyCode,
                    isCtrlPressed = ctrl,
                    isShiftPressed = shift,
                    isAltPressed = false,
                    isTextInputFocused = false,
                ),
            )
            // Paired ACTION_UP between consecutive shortcuts must not emit an action
            assertNull(
                resolveAndroidKeyEventShortcut(
                    action = KeyEvent.ACTION_UP,
                    repeatCount = 0,
                    keyCode = keyCode,
                    isCtrlPressed = ctrl,
                    isShiftPressed = shift,
                    isAltPressed = false,
                    isTextInputFocused = false,
                ),
            )
        }
    }
}
