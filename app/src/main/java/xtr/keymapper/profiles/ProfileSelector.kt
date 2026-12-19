package xtr.keymapper.profiles

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import androidx.annotation.UiContext
import androidx.appcompat.app.AlertDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import xtr.keymapper.R
import xtr.keymapper.databinding.AppViewBinding
import xtr.keymapper.databinding.TextFieldBinding
import xtr.keymapper.keymap.KeymapProfiles
import xtr.keymapper.ui.DialogWindowMode
import xtr.keymapper.ui.showDialog

class ProfileSelector {

    fun interface OnProfileSelectedListener {
        fun onProfileSelected(profile: String)
    }

    fun interface OnAppSelectedListener {
        fun onAppSelected(packageName: String)
    }

    fun interface OnProfileEnabledListener {
        fun onEnabled(enabled: Boolean)
    }

    companion object {

        fun select(
            context: Context,
            listener: OnProfileSelectedListener,
            packageName: String,
            windowMode: DialogWindowMode
        ) {
            context.setTheme(R.style.Theme_XtMapper)
            val allProfiles = ArrayList(
                KeymapProfiles(context).getAllProfilesForApp(packageName).keys
            )

            if (allProfiles.size == 1) {
                listener.onProfileSelected(allProfiles[0])
                return
            } else if (allProfiles.isEmpty()) {
                createNewProfileForApp(context, packageName, true, windowMode, listener)
                return
            }
            val items = allProfiles.toTypedArray()

            val pm = context.packageManager

            var appName: CharSequence = ""
            var appIcon: Drawable? = null
            try {
                appName = pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0))
                appIcon = pm.getApplicationIcon(packageName)
            } catch (ignored: PackageManager.NameNotFoundException) {
            }
            val builder = MaterialAlertDialogBuilder(context)
            builder.setTitle(context.getString(R.string.dialog_alert_select_profile) + appName)
                .setItems(items) { _, which ->
                    val selectedProfile = allProfiles[which]
                    listener.onProfileSelected(selectedProfile)
                }
                .setIcon(appIcon)
            showDialog(builder, windowMode)
        }

        fun createNewProfile(@UiContext context: Context, listener: OnProfileSelectedListener) {
            showAppSelectionDialog(context) { packageName ->
                createNewProfileForApp(
                    context,
                    packageName,
                    true,
                    DialogWindowMode.ACTIVITY,
                    listener
                )
            }
        }

        fun showEnableProfileDialog(
            @UiContext context: Context,
            packageName: String,
            windowMode: DialogWindowMode,
            listener: OnProfileEnabledListener
        ) {
            context.setTheme(R.style.Theme_XtMapper)
            val builder = MaterialAlertDialogBuilder(context)
            val binding = AppViewBinding.inflate(LayoutInflater.from(context))
            val pm = context.packageManager
            try {
                binding.appName.text = pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0))
                binding.appIcon.setImageDrawable(pm.getApplicationIcon(packageName))
            } catch (ignored: PackageManager.NameNotFoundException) {
            }

            builder.setTitle(R.string.dialog_alert_enable_profile)
                .setPositiveButton(R.string.yes) { _, _ -> listener.onEnabled(true) }
                .setNegativeButton(R.string.no) { _, _ -> listener.onEnabled(false) }
                .setView(binding.root)
            showDialog(builder, windowMode)
        }

        internal enum class NewProfileNameValidation {
            VALID,
            INVALID_NAME,
            NAME_EXISTS,
        }

        internal fun validateNewProfileName(
            profileName: String,
            profiles: KeymapProfiles,
        ): NewProfileNameValidation {
            if (profileName.isBlank() ||
                profileName == KeymapProfiles.KEY_LAST_SELECTED_PROFILE ||
                profileName.startsWith("designated_profile_")
            ) {
                return NewProfileNameValidation.INVALID_NAME
            }
            if (profiles.sharedPref.contains(profileName)) {
                return NewProfileNameValidation.NAME_EXISTS
            }
            return NewProfileNameValidation.VALID
        }

        fun createNewProfileForApp(
            @UiContext context: Context,
            packageName: String,
            enabled: Boolean,
            windowMode: DialogWindowMode,
            listener: OnProfileSelectedListener
        ) {
            val builder = MaterialAlertDialogBuilder(context)
            val binding = TextFieldBinding.inflate(LayoutInflater.from(context))
            binding.root.setHint(R.string.profile_name)
            binding.editText.setText(packageName)
            binding.editText.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: Editable?) {
                    binding.root.error = null
                }
            })

            builder.setTitle(R.string.dialog_alert_add_profile)
                .setPositiveButton(R.string.ok, null)
                .setNegativeButton(R.string.cancel, null)
                .setView(binding.root)
            val dialog = showDialog(builder, windowMode) ?: return
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setOnClickListener {
                val selectedProfile = binding.editText.text?.toString()?.trim().orEmpty()
                val keymapProfiles = KeymapProfiles(context)
                when (validateNewProfileName(selectedProfile, keymapProfiles)) {
                    NewProfileNameValidation.INVALID_NAME -> {
                        binding.root.error = context.getString(R.string.profile_name_invalid)
                    }
                    NewProfileNameValidation.NAME_EXISTS -> {
                        binding.root.error = context.getString(R.string.profile_name_exists)
                    }
                    NewProfileNameValidation.VALID -> {
                        binding.root.error = null
                        if (keymapProfiles.saveProfile(selectedProfile, arrayListOf(), packageName, enabled, 0, 0)) {
                            dialog.dismiss()
                            listener.onProfileSelected(selectedProfile)
                        }
                    }
                }
            }
        }

        fun showAppSelectionDialog(context: Context, listener: OnAppSelectedListener) {
            val builder = MaterialAlertDialogBuilder(context)
            ProfilesApps.asyncLoadAppsAndThen(
                context,
                builder,
                DialogWindowMode.ACTIVITY
            ) { p, adapter, loadingDialog ->
                p.binding.appsGrid.adapter = adapter
                loadingDialog.dismiss()
                val dialog = showDialog(
                    builder.setView(p.appsView),
                    DialogWindowMode.ACTIVITY
                ) ?: return@asyncLoadAppsAndThen

                p.setListener {
                    listener.onAppSelected(it)
                    p.onDestroyView()
                    dialog.dismiss()
                }
            }
        }

    }
}
