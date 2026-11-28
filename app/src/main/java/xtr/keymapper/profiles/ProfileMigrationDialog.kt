package xtr.keymapper.profiles

import android.content.Context
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import com.google.android.material.card.MaterialCardView
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.divider.MaterialDivider
import xtr.keymapper.R
import xtr.keymapper.keymap.KeymapConfig
import xtr.keymapper.keymap.KeymapProfiles
import xtr.keymapper.keymap.KeymapProfiles.MigrationSaveResult
import xtr.keymapper.keymap.ProfileKeyMigration
import xtr.keymapper.keymap.ProfileKeySemantics
import xtr.keymapper.keymap.ProfileShortcut
import xtr.keymapper.keymap.ProfileShortcuts

internal object ProfileMigrationDialog {
    fun show(context: Context, profileName: String, onCopied: (String) -> Unit): AlertDialog? {
        val profiles = KeymapProfiles(context)
        val source = profiles.sharedPref.getStringSet(profileName, null)?.toSet() ?: return null
        val profile = KeymapProfiles.parse(source)
        val shortcuts = profile.waydroidShortcuts ?: ProfileShortcuts.fromSettings(KeymapConfig(context))
        val migration = ProfileKeyMigration(source, shortcuts)
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val padding = context.dp(24)
            setPadding(padding, 0, padding, padding)
            descendantFocusability = ViewGroup.FOCUS_BEFORE_DESCENDANTS
            isFocusableInTouchMode = true
        }
        val scroll = ScrollView(context).apply { addView(content) }
        val name = EditText(context).apply {
            setSingleLine()
            setHint(R.string.profile_name)
            setText(profiles.availableMigrationCopyName(context.getString(R.string.waydroid_profile_copy_name, profileName)))
        }
        val status = TextView(context).apply { setText(R.string.waydroid_profile_copy_instructions) }
        content.addView(name)
        content.addView(status)
        val inflater = LayoutInflater.from(context)
        val keepBindings = inflater.inflate(R.layout.waydroid_profile_keep_bindings, content, false)
        content.addView(keepBindings)
        val bindingList = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        if (migration.bindings.isNotEmpty()) {
            val card = MaterialCardView(context).apply {
                radius = context.dp(20).toFloat()
                cardElevation = 0f
                strokeWidth = 0
                clipToOutline = true
                setCardBackgroundColor(MaterialColors.getColor(this, com.google.android.material.R.attr.colorSurfaceContainer))
                addView(bindingList)
            }
            content.addView(card, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = context.dp(8) })
        }
        val dialog = MaterialAlertDialogBuilder(context)
            .setTitle(R.string.waydroid_profile_copy_title)
            .setView(scroll)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.waydroid_profile_save_copy, null)
            .create()
        var activeIndex: Int? = null
        var finishBinding: (() -> Unit)? = null
        val refreshBindings = migration.bindings.mapIndexed { index, binding ->
            if (index > 0) {
                bindingList.addView(MaterialDivider(context).apply {
                    dividerInsetStart = context.dp(16)
                    dividerInsetEnd = context.dp(16)
                })
            }
            val row = inflater.inflate(R.layout.waydroid_profile_binding_row, bindingList, false) as Button
            bindingList.addView(row)
            with(row) {
                val label = context.getString(binding.title())
                fun showBinding() {
                    val replacement = migration.replacement(index)
                    text = if (replacement == binding.original) {
                        context.getString(R.string.waydroid_profile_binding_kept, label, replacement)
                    } else {
                        context.getString(
                            R.string.waydroid_profile_binding, label, binding.original,
                            replacement ?: context.getString(R.string.waydroid_profile_unresolved)
                        )
                    }
                }
                showBinding()
                setOnFocusChangeListener { _, focused ->
                    if (!focused) isFocusableInTouchMode = false
                    if (!focused && activeIndex == index) {
                        activeIndex = null
                        finishBinding = null
                        showBinding()
                    }
                }
                setOnClickListener {
                    isFocusableInTouchMode = true
                    requestFocus()
                    finishBinding?.invoke()
                    finishBinding = ::showBinding
                    activeIndex = index
                    context.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(windowToken, 0)
                    text = context.getString(R.string.waydroid_profile_press_key, label, binding.original)
                }
                ::showBinding
            }
        }
        name.setOnFocusChangeListener { _, focused ->
            if (focused) {
                finishBinding?.invoke()
                finishBinding = null
                activeIndex = null
            }
        }
        keepBindings.setOnClickListener {
            migration.keepUnchangedBindings()
            activeIndex = null
            finishBinding = null
            refreshBindings.forEach { it() }
        }
        dialog.setOnKeyListener { _, _, event ->
            if (name.hasFocus()) return@setOnKeyListener false
            val index = activeIndex ?: return@setOnKeyListener false
            if (event.action != KeyEvent.ACTION_UP) return@setOnKeyListener true
            val key = ProfileKeySemantics.physicalKey(event.scanCode)
            if (key == null || !migration.bind(index, key)) {
                Toast.makeText(context, R.string.waydroid_profile_no_scan_code, Toast.LENGTH_SHORT).show()
                return@setOnKeyListener true
            }
            finishBinding?.invoke()
            finishBinding = null
            activeIndex = null
            true
        }
        dialog.setOnShowListener {
            content.requestFocus()
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val copy = migration.buildCopy()
                if (copy == null) {
                    Toast.makeText(context, R.string.waydroid_profile_incomplete, Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                val copyName = name.text.toString().trim()
                when (profiles.saveMigrationCopy(profileName, source, copyName, copy)) {
                    MigrationSaveResult.SAVED -> {
                        dialog.dismiss()
                        onCopied(copyName)
                    }
                    MigrationSaveResult.NAME_EXISTS ->
                        name.error = context.getString(R.string.waydroid_profile_copy_name_exists)
                    MigrationSaveResult.INVALID_NAME ->
                        name.error = context.getString(R.string.waydroid_profile_copy_invalid_name)
                    MigrationSaveResult.SOURCE_CHANGED ->
                        Toast.makeText(context, R.string.waydroid_profile_copy_source_changed, Toast.LENGTH_LONG).show()
                }
            }
        }
        dialog.show()
        return dialog
    }

    private fun Context.dp(value: Int) =
        (value * resources.displayMetrics.density + 0.5f).toInt()

    private fun ProfileKeyMigration.Binding.title(): Int {
        return when (kind) {
            ProfileKeyMigration.Kind.KEY -> R.string.waydroid_profile_key
            ProfileKeyMigration.Kind.DPAD_UP -> R.string.waydroid_profile_dpad_up
            ProfileKeyMigration.Kind.DPAD_DOWN -> R.string.waydroid_profile_dpad_down
            ProfileKeyMigration.Kind.DPAD_LEFT -> R.string.waydroid_profile_dpad_left
            ProfileKeyMigration.Kind.DPAD_RIGHT -> R.string.waydroid_profile_dpad_right
            ProfileKeyMigration.Kind.SWIPE_START -> R.string.waydroid_profile_swipe_start
            ProfileKeyMigration.Kind.SWIPE_END -> R.string.waydroid_profile_swipe_end
            ProfileKeyMigration.Kind.SHIFT_START -> R.string.waydroid_profile_shift_start
            ProfileKeyMigration.Kind.SHIFT_END -> R.string.waydroid_profile_shift_end
            ProfileKeyMigration.Kind.MACRO -> R.string.waydroid_profile_macro
            ProfileKeyMigration.Kind.CAMERA -> R.string.waydroid_profile_camera
            ProfileKeyMigration.Kind.SHORTCUT -> when (checkNotNull(shortcut)) {
                ProfileShortcut.PAUSE -> R.string.waydroid_profile_pause_shortcut
                ProfileShortcut.EDITOR -> R.string.waydroid_profile_editor_shortcut
                ProfileShortcut.SWITCH -> R.string.waydroid_profile_switch_shortcut
                ProfileShortcut.BLOCK -> R.string.waydroid_profile_block_shortcut
                ProfileShortcut.AIM -> R.string.waydroid_profile_aim_shortcut
                ProfileShortcut.GRAVE_AIM -> R.string.waydroid_profile_grave_shortcut
            }
        }
    }
}
