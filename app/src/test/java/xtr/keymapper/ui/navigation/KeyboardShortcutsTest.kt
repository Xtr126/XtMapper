package xtr.keymapper.ui.navigation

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
}
