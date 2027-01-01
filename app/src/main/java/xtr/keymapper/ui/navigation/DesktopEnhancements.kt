package xtr.keymapper.ui.navigation

import android.content.Context
import android.os.Build
import android.view.KeyEvent
import android.view.KeyboardShortcutGroup
import android.view.KeyboardShortcutInfo
import androidx.annotation.RequiresApi
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import xtr.keymapper.R

/**
 * Reusable Material 3 plain tooltip wrapper positioned above its anchor.
 *
 * Uses the Material 3 1.4+ [TooltipDefaults.rememberTooltipPositionProvider] API with
 * [TooltipAnchorPosition.Above], and gives each tooltip instance its own [rememberTooltipState].
 *
 * Intended attachment points:
 * - Compact TopAppBar hamburger icon (`"Open navigation menu"`)
 * - `ProfileCard` Play (`"Launch profile"`) and Menu (`"Profile options"`) icon buttons
 * - `ProfilesScreen` `+ Add Games` FAB (`"Add Games (Ctrl+N)"`)
 * - Service Status header pill/dot (`"Open service status"`)
 * - Navigation Rail items when labels are collapsed
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun XtTooltip(
    text: String,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
            positioning = TooltipAnchorPosition.Above,
        ),
        tooltip = {
            PlainTooltip {
                Text(text = text)
            }
        },
        state = rememberTooltipState(),
        modifier = modifier,
        content = content,
    )
}

/**
 * Actions triggered by desktop keyboard shortcuts inside the adaptive app shell.
 */
sealed interface XtShortcutAction {
    data class Navigate(val destination: XtDestination) : XtShortcutAction
    data object AddProfile : XtShortcutAction
    data object ToggleService : XtShortcutAction
}

/**
 * Platform-independent shortcut key abstraction for pure JVM unit testing.
 */
enum class XtShortcutKey {
    DIGIT_1,
    DIGIT_2,
    DIGIT_3,
    DIGIT_4,
    DIGIT_5,
    DIGIT_6,
    DIGIT_7,
    DIGIT_8,
    N,
    S,
    SLASH,
    F1,
}

/**
 * Resolves a key press and modifier state to an [XtShortcutAction], or `null` if unhandled.
 *
 * Rules:
 * - Never intercepts while [isTextInputFocused] is `true`.
 * - Ignores `null` keys and any chord with Alt pressed.
 * - `F1` (no Ctrl/Shift/Alt) and `Ctrl+/` (no Shift/Alt) navigate to [XtDestination.Help].
 * - `Ctrl+1..8` (no Shift/Alt) navigate to `XtDestination.byShortcutIndex(1..8)`.
 * - `Ctrl+N` (no Shift/Alt) dispatches [XtShortcutAction.AddProfile].
 * - `Ctrl+Shift+S` (no Alt) dispatches [XtShortcutAction.ToggleService]; plain `Ctrl+S` returns `null`.
 * - All other plain keys without Ctrl return `null`.
 */
fun resolveShortcutAction(
    key: XtShortcutKey?,
    isCtrlPressed: Boolean,
    isShiftPressed: Boolean,
    isAltPressed: Boolean,
    isTextInputFocused: Boolean = false,
): XtShortcutAction? {
    if (isTextInputFocused || isAltPressed || key == null) {
        return null
    }

    if (!isCtrlPressed) {
        return if (key == XtShortcutKey.F1 && !isShiftPressed) {
            XtShortcutAction.Navigate(XtDestination.Help)
        } else {
            null
        }
    }

    if (isShiftPressed) {
        return if (key == XtShortcutKey.S) {
            XtShortcutAction.ToggleService
        } else {
            null
        }
    }

    return when (key) {
        XtShortcutKey.DIGIT_1 -> XtDestination.byShortcutIndex(1)?.let(XtShortcutAction::Navigate)
        XtShortcutKey.DIGIT_2 -> XtDestination.byShortcutIndex(2)?.let(XtShortcutAction::Navigate)
        XtShortcutKey.DIGIT_3 -> XtDestination.byShortcutIndex(3)?.let(XtShortcutAction::Navigate)
        XtShortcutKey.DIGIT_4 -> XtDestination.byShortcutIndex(4)?.let(XtShortcutAction::Navigate)
        XtShortcutKey.DIGIT_5 -> XtDestination.byShortcutIndex(5)?.let(XtShortcutAction::Navigate)
        XtShortcutKey.DIGIT_6 -> XtDestination.byShortcutIndex(6)?.let(XtShortcutAction::Navigate)
        XtShortcutKey.DIGIT_7 -> XtDestination.byShortcutIndex(7)?.let(XtShortcutAction::Navigate)
        XtShortcutKey.DIGIT_8 -> XtDestination.byShortcutIndex(8)?.let(XtShortcutAction::Navigate)
        XtShortcutKey.N -> XtShortcutAction.AddProfile
        XtShortcutKey.SLASH -> XtShortcutAction.Navigate(XtDestination.Help)
        XtShortcutKey.S,
        XtShortcutKey.F1,
        -> null
    }
}

/**
 * Maps a Compose [Key] to its corresponding [XtShortcutKey], or `null` if not a shortcut key.
 */
internal fun Key.toXtShortcutKey(): XtShortcutKey? = when (this) {
    Key.One -> XtShortcutKey.DIGIT_1
    Key.Two -> XtShortcutKey.DIGIT_2
    Key.Three -> XtShortcutKey.DIGIT_3
    Key.Four -> XtShortcutKey.DIGIT_4
    Key.Five -> XtShortcutKey.DIGIT_5
    Key.Six -> XtShortcutKey.DIGIT_6
    Key.Seven -> XtShortcutKey.DIGIT_7
    Key.Eight -> XtShortcutKey.DIGIT_8
    Key.N -> XtShortcutKey.N
    Key.S -> XtShortcutKey.S
    Key.Slash -> XtShortcutKey.SLASH
    Key.F1 -> XtShortcutKey.F1
    else -> null
}

/**
 * Maps an Android [KeyEvent] keyCode to its corresponding [XtShortcutKey], or `null` if not a shortcut key.
 */
fun keyCodeToXtShortcutKey(keyCode: Int): XtShortcutKey? = when (keyCode) {
    KeyEvent.KEYCODE_1 -> XtShortcutKey.DIGIT_1
    KeyEvent.KEYCODE_2 -> XtShortcutKey.DIGIT_2
    KeyEvent.KEYCODE_3 -> XtShortcutKey.DIGIT_3
    KeyEvent.KEYCODE_4 -> XtShortcutKey.DIGIT_4
    KeyEvent.KEYCODE_5 -> XtShortcutKey.DIGIT_5
    KeyEvent.KEYCODE_6 -> XtShortcutKey.DIGIT_6
    KeyEvent.KEYCODE_7 -> XtShortcutKey.DIGIT_7
    KeyEvent.KEYCODE_8 -> XtShortcutKey.DIGIT_8
    KeyEvent.KEYCODE_N -> XtShortcutKey.N
    KeyEvent.KEYCODE_S -> XtShortcutKey.S
    KeyEvent.KEYCODE_SLASH -> XtShortcutKey.SLASH
    KeyEvent.KEYCODE_F1 -> XtShortcutKey.F1
    else -> null
}

/**
 * Resolves raw Android [KeyEvent] fields to an [XtShortcutAction], or `null` if unhandled.
 */
internal fun resolveAndroidKeyEventShortcut(
    action: Int,
    repeatCount: Int,
    keyCode: Int,
    isCtrlPressed: Boolean,
    isShiftPressed: Boolean,
    isAltPressed: Boolean,
    isTextInputFocused: Boolean = false,
): XtShortcutAction? {
    if (action != KeyEvent.ACTION_DOWN || repeatCount != 0) {
        return null
    }
    return resolveShortcutAction(
        key = keyCodeToXtShortcutKey(keyCode),
        isCtrlPressed = isCtrlPressed,
        isShiftPressed = isShiftPressed,
        isAltPressed = isAltPressed,
        isTextInputFocused = isTextInputFocused,
    )
}

/**
 * Resolves an Android [KeyEvent] to an [XtShortcutAction], or `null` if unhandled.
 */
fun resolveAndroidKeyEventShortcut(
    event: KeyEvent,
    isTextInputFocused: Boolean = false,
): XtShortcutAction? = resolveAndroidKeyEventShortcut(
    action = event.action,
    repeatCount = event.repeatCount,
    keyCode = event.keyCode,
    isCtrlPressed = event.isCtrlPressed,
    isShiftPressed = event.isShiftPressed,
    isAltPressed = event.isAltPressed,
    isTextInputFocused = isTextInputFocused,
)

/**
 * Installs preview key handling for global navigation and action shortcuts.
 *
 * Only non-repeating [KeyEventType.KeyDown] events matching [resolveShortcutAction] are consumed.
 */
fun Modifier.xtKeyboardShortcuts(
    onAction: (XtShortcutAction) -> Unit,
    isTextInputFocused: () -> Boolean = { false },
): Modifier = onPreviewKeyEvent { event ->
    if (event.type != KeyEventType.KeyDown || event.nativeKeyEvent.repeatCount != 0) {
        return@onPreviewKeyEvent false
    }
    val action = resolveShortcutAction(
        key = event.key.toXtShortcutKey(),
        isCtrlPressed = event.isCtrlPressed,
        isShiftPressed = event.isShiftPressed,
        isAltPressed = event.isAltPressed,
        isTextInputFocused = isTextInputFocused(),
    ) ?: return@onPreviewKeyEvent false
    onAction(action)
    true
}

/**
 * Builds Android system Keyboard Shortcuts Helper groups aligned with [resolveShortcutAction].
 */
@RequiresApi(Build.VERSION_CODES.N)
fun buildKeyboardShortcutGroups(context: Context): List<KeyboardShortcutGroup> {
    val navigationShortcuts = buildList {
        XtDestination.allDestinations.forEachIndexed { index, destination ->
            val keyCode = navigationDigitKeyCode(index + 1) ?: return@forEachIndexed
            add(
                KeyboardShortcutInfo(
                    context.getString(destination.labelRes),
                    keyCode,
                    KeyEvent.META_CTRL_ON,
                )
            )
        }
        add(
            KeyboardShortcutInfo(
                context.getString(XtDestination.Help.labelRes),
                KeyEvent.KEYCODE_F1,
                0,
            )
        )
        add(
            KeyboardShortcutInfo(
                context.getString(XtDestination.Help.labelRes),
                KeyEvent.KEYCODE_SLASH,
                KeyEvent.META_CTRL_ON,
            )
        )
    }

    val actionShortcuts = listOf(
        KeyboardShortcutInfo(
            context.getString(R.string.shortcut_add_profile),
            KeyEvent.KEYCODE_N,
            KeyEvent.META_CTRL_ON,
        ),
        KeyboardShortcutInfo(
            context.getString(R.string.shortcut_toggle_service),
            KeyEvent.KEYCODE_S,
            KeyEvent.META_CTRL_ON or KeyEvent.META_SHIFT_ON,
        ),
    )

    return listOf(
        KeyboardShortcutGroup(
            context.getString(R.string.shortcut_group_navigation),
            navigationShortcuts,
        ),
        KeyboardShortcutGroup(
            context.getString(R.string.shortcut_group_actions),
            actionShortcuts,
        ),
    )
}

private fun navigationDigitKeyCode(shortcutIndex: Int): Int? = when (shortcutIndex) {
    1 -> KeyEvent.KEYCODE_1
    2 -> KeyEvent.KEYCODE_2
    3 -> KeyEvent.KEYCODE_3
    4 -> KeyEvent.KEYCODE_4
    5 -> KeyEvent.KEYCODE_5
    6 -> KeyEvent.KEYCODE_6
    7 -> KeyEvent.KEYCODE_7
    8 -> KeyEvent.KEYCODE_8
    else -> null
}
