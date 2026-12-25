package xtr.keymapper.desktop

import android.view.KeyEvent
import xtr.keymapper.InputEventLabels
import xtr.keymapper.editor.KeyUtils
import xtr.keymapper.keymap.KeymapConfig
import xtr.keymapper.keymap.KeymapProfile
import java.util.Locale

object VirtualDisplayKeyTranslator {

    private val modifierKeyLabels = setOf(
        "KEY_LEFTCTRL",
        "KEY_RIGHTCTRL",
        "KEY_LEFTALT",
        "KEY_RIGHTALT",
    )

    @JvmStatic
    fun resolveEvdevKeyLabel(
        scanCode: Int,
        keyCode: Int,
        displayLabel: Char = '\u0000',
    ): String? {
        if (scanCode > 0) {
            val scanLabel = InputEventLabels.keyLabels[scanCode]
            if (scanLabel != null && scanLabel.startsWith("KEY_")) {
                return scanLabel
            }
        }

        val resolved = KeyUtils.resolveKeyName(keyCode, null)
            ?: displayLabel.takeIf { it != '\u0000' }
                ?.toString()
                ?.uppercase(Locale.ROOT)
                ?.takeIf { it.length == 1 && (it[0] in 'A'..'Z' || it[0] in '0'..'9') }
        return resolved
            ?.takeIf { it.isNotEmpty() }
            ?.let { if (it.startsWith("KEY_")) it else "KEY_$it" }
    }

    @JvmStatic
    fun resolveEvdevKeyLabel(event: KeyEvent): String? =
        resolveEvdevKeyLabel(event.scanCode, event.keyCode, event.displayLabel)

    @JvmStatic
    fun isModifierKeyLabel(evdevKeyLabel: String): Boolean = evdevKeyLabel in modifierKeyLabels

    @JvmStatic
    fun isShortcutTriggered(
        evdevKeyLabel: String,
        config: KeymapConfig,
        ctrlPressed: Boolean,
        altPressed: Boolean,
    ): Boolean {
        if (!(ctrlPressed || altPressed)) return false
        val modifier = if (ctrlPressed) KeymapConfig.KEY_CTRL else KeymapConfig.KEY_ALT
        if (config.launchEditorShortcutKeyModifier == modifier &&
            evdevKeyLabel == config.launchEditorShortcutKey
        ) {
            return true
        }
        if (config.pauseResumeShortcutKeyModifier == modifier &&
            evdevKeyLabel == config.pauseResumeShortcutKey
        ) {
            return true
        }
        if (config.switchProfileShortcutKeyModifier == modifier &&
            evdevKeyLabel == config.switchProfileShortcutKey
        ) {
            return true
        }
        return false
    }

    @JvmStatic
    fun isKeyMapped(
        evdevKeyLabel: String,
        profile: KeymapProfile,
        config: KeymapConfig,
        ctrlPressed: Boolean,
        altPressed: Boolean,
    ): Boolean {
        if (isShortcutTriggered(evdevKeyLabel, config, ctrlPressed, altPressed)) {
            return true
        }
        if (profile.disabled) return false

        if (config.keyGraveMouseAim && evdevKeyLabel == config.graveMouseAimShortcutKey) {
            return true
        }
        if (!config.mouseAimShortcutKey.isNullOrBlank() &&
            evdevKeyLabel == config.mouseAimShortcutKey
        ) {
            return true
        }
        if (profile.camera?.triggerKeyCode == evdevKeyLabel) {
            return true
        }
        if (profile.keys.any { it.code == evdevKeyLabel }) {
            return true
        }
        if (profile.dpadArray.any { dpad ->
                dpad != null && with(dpad.keycodes) {
                    evdevKeyLabel == Up || evdevKeyLabel == Down ||
                        evdevKeyLabel == Left || evdevKeyLabel == Right
                }
            }
        ) {
            return true
        }
        if (profile.swipeKeys.any { swipeKey ->
                "KEY_${swipeKey.key1.code}" == evdevKeyLabel ||
                    "KEY_${swipeKey.key2.code}" == evdevKeyLabel
            }
        ) {
            return true
        }
        if (profile.shiftKeys.any { shiftKey ->
                "KEY_${shiftKey.key1.code?.uppercase(Locale.ROOT).orEmpty()}" == evdevKeyLabel ||
                    "KEY_${shiftKey.key2.code?.uppercase(Locale.ROOT).orEmpty()}" == evdevKeyLabel
            }
        ) {
            return true
        }
        if (profile.macroIdMap.values.any { macro ->
                val trigger = macro.triggerKey
                !trigger.isNullOrBlank() && trigger != "null" && "KEY_$trigger" == evdevKeyLabel
            }
        ) {
            return true
        }
        return false
    }
}
