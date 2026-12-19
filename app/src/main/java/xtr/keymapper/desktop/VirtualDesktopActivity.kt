package xtr.keymapper.desktop

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.ContextThemeWrapper
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.Toast
import androidx.annotation.RequiresApi
import androidx.appcompat.app.AlertDialog
import androidx.compose.ui.platform.ComposeView
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import rikka.shizuku.Shizuku
import xtr.compound.CompoundDesktopActivity
import xtr.compound.DesktopWindowHostDelegate
import xtr.compound.HostedWindowHandle
import xtr.compound.IRemoteService
import xtr.compound.server.RemoteServiceHelper
import xtr.keymapper.BuildConfig
import xtr.keymapper.R
import xtr.keymapper.activity.MainActivity
import xtr.keymapper.databinding.CursorBinding
import xtr.keymapper.editor.EditorCallback
import xtr.keymapper.editor.EditorUI
import xtr.keymapper.keymap.KeymapConfig
import xtr.keymapper.keymap.KeymapProfiles
import xtr.keymapper.profiles.ProfileSelector
import xtr.keymapper.ui.DialogWindowMode
import kotlin.math.roundToInt

/**
 * Hosts Android apps on virtual displays via Compound-desktop with in-window XtMapper
 * keymapping, profile switching, Controls HUD, and in-window Keymap Editor support.
 */
@RequiresApi(Build.VERSION_CODES.S)
class VirtualDesktopActivity : CompoundDesktopActivity() {

    private var serviceBackend: XtMapperCompoundServiceBackend? = null
    private lateinit var themedContext: Context
    private val windowStates = LinkedHashMap<HostedWindowHandle, WindowKeymapState>()

    private var pendingLaunchPackage: String? = null
    private var pendingLaunchProfile: String? = null
    private var pendingLaunchMaximized: Boolean = false

    private var assigningPackage: String? = null
    private var assigningProfile: String? = null
    private var setupDialog: AlertDialog? = null

    private inner class WindowKeymapState(
        val handle: HostedWindowHandle,
        var profileName: String,
        var profileExplicitlySelected: Boolean = false,
    ) {
        var session: VirtualDisplayInputSession? = null
        var activeEditor: EditorUI? = null
        var controlsHud: EditorUI? = null
        var cursorView: View? = null
        var toggleButton: MaterialButton? = null
        var profileButton: MaterialButton? = null
        var editButton: MaterialButton? = null
        var pausedBeforeEditor: Boolean = false
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        themedContext = ContextThemeWrapper(this, R.style.Theme_XtMapper)
        val backend = XtMapperCompoundServiceBackend(applicationContext)
        serviceBackend = backend
        RemoteServiceHelper.setExternalBackend(backend)
        readLaunchExtras(intent)
        super.onCreate(savedInstanceState)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readLaunchExtras(intent)
        tryLaunchPendingPackage()
    }

    override fun createWindowHostDelegate(): DesktopWindowHostDelegate = object : DesktopWindowHostDelegate {
        override fun onWindowCreated(window: HostedWindowHandle) {
            val resolution = resolveInitialProfileForPackage(window.packageName)
            val state = WindowKeymapState(
                handle = window,
                profileName = resolution.profileName,
                profileExplicitlySelected = resolution.explicitlySelected,
            )
            windowStates[window] = state
            installTitlebarButtons(state)
            updateToggleButtonAppearance(state, paused = KeymapProfiles(this@VirtualDesktopActivity).getProfile(resolution.profileName, false).disabled)
        }

        override fun onWindowDisplayReady(window: HostedWindowHandle, displayId: Int, width: Int, height: Int) {
            val state = windowStates[window] ?: return
            attachCursorView(state)
            createOrReplaceInputSession(state, displayId, width, height)
            refreshControlsHud(state)
        }

        override fun onWindowResized(window: HostedWindowHandle, width: Int, height: Int) {
            val state = windowStates[window] ?: return
            state.session?.updateViewport(width, height)
        }

        override fun onWindowFocused(window: HostedWindowHandle?) {
            windowStates.values.forEach { state ->
                if (state.handle !== window) {
                    state.session?.releaseHeldInputs()
                }
            }
        }

        override fun onWindowMinimized(window: HostedWindowHandle) {
            windowStates[window]?.session?.releaseHeldInputs()
        }

        override fun onWindowRestored(window: HostedWindowHandle) {
            window.surfaceView.requestFocus()
        }

        override fun onWindowClosed(window: HostedWindowHandle) {
            val state = windowStates.remove(window) ?: return
            state.controlsHud?.closeEditor()
            state.controlsHud = null
            state.activeEditor?.closeEditor()
            state.activeEditor = null
            state.session?.stop()
            state.session = null
            state.cursorView?.let { (it.parent as? ViewGroup)?.removeView(it) }
            state.cursorView = null
        }

        override fun onWindowTouchEvent(window: HostedWindowHandle, view: View, event: MotionEvent): Boolean {
            val state = windowStates[window] ?: return false
            if (state.activeEditor != null) return true
            return state.session?.onTouchEvent(event) ?: false
        }

        override fun onWindowGenericMotionEvent(window: HostedWindowHandle, view: View, event: MotionEvent): Boolean {
            val state = windowStates[window] ?: return false
            if (state.activeEditor != null) return true
            return state.session?.onGenericMotionEvent(event) ?: false
        }

        override fun onWindowKeyEvent(window: HostedWindowHandle, view: View?, keyCode: Int, event: KeyEvent): Boolean {
            val state = windowStates[window] ?: return false
            val editor = state.activeEditor
            if (editor != null) {
                return editor.onKey(keyCode, event)
            }
            return state.session?.onKeyEvent(event) ?: false
        }

        override fun onWindowCapturedPointerEvent(window: HostedWindowHandle, view: View, event: MotionEvent): Boolean {
            val state = windowStates[window] ?: return false
            if (state.activeEditor != null) return false
            return state.session?.onCapturedPointerEvent(event) ?: false
        }

        override fun onWindowPointerCaptureChanged(window: HostedWindowHandle, hasCapture: Boolean) {
            windowStates[window]?.session?.onPointerCaptureChanged(hasCapture)
        }
    }

    override fun onRemoteServiceConnected(remote: IRemoteService) {
        tryLaunchPendingPackage()
    }

    override fun onShowSetupDialog(): Boolean {
        if (isFinishing || isDestroyed) return true
        setupDialog?.dismiss()
        val state = RemoteServiceHelper.getState()
        val statusMsg = RemoteServiceHelper.getStatusMessage()
        val builder = MaterialAlertDialogBuilder(themedContext)
            .setTitle(R.string.vd_setup_title)
            .setMessage(statusMsg)
            .setNegativeButton(android.R.string.cancel, null)
            .setNeutralButton(R.string.vd_setup_open_main) { _, _ ->
                startActivity(Intent(this, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                })
            }

        val shizukuRunning = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        val shizukuNeedsAuth = shizukuRunning && runCatching {
            Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)

        if (state == RemoteServiceHelper.State.PERMISSION_REQUIRED ||
            state == RemoteServiceHelper.State.PERMISSION_DENIED ||
            shizukuNeedsAuth
        ) {
            builder.setPositiveButton(R.string.vd_setup_authorize_shizuku) { _, _ ->
                RemoteServiceHelper.requestPermission()
            }
        } else {
            builder.setPositiveButton(R.string.action_retry) { _, _ ->
                RemoteServiceHelper.retry(applicationContext)
            }
        }
        setupDialog = builder.show()
        return true
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // Let F11 fullscreen toggle and other Activity-level handling run first when needed.
        if (event.keyCode == KeyEvent.KEYCODE_F11) {
            return super.dispatchKeyEvent(event)
        }

        val focusedHandle = windows.getFocusedWindow()
        val state = focusedHandle?.let { windowStates[it] }
        if (state != null) {
            val editor = state.activeEditor
            if (editor != null) {
                if (editor.onKey(event.keyCode, event)) return true
                return super.dispatchKeyEvent(event)
            }

            if (binding.startMenu.visibility != View.VISIBLE &&
                !focusedHandle.isMinimized &&
                currentFocus !== focusedHandle.surfaceView &&
                currentFocus !is EditText
            ) {
                val handled = state.session?.onKeyEvent(event) ?: false
                if (handled) return true
                if (event.action == KeyEvent.ACTION_DOWN) {
                    focusedHandle.surfaceView.requestFocus()
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onPause() {
        windowStates.values.forEach { it.session?.releaseHeldInputs() }
        super.onPause()
    }

    override fun onDestroy() {
        setupDialog?.dismiss()
        setupDialog = null
        windowStates.values.toList().forEach { state ->
            state.controlsHud?.closeEditor()
            state.activeEditor?.closeEditor()
            state.session?.stop()
        }
        windowStates.clear()
        super.onDestroy()
        if (RemoteServiceHelper.getExternalBackend() === serviceBackend) {
            RemoteServiceHelper.setExternalBackend(null)
        }
        serviceBackend?.release()
        serviceBackend = null
    }

    private fun readLaunchExtras(sourceIntent: Intent?) {
        val pkg = sourceIntent?.getStringExtra(EXTRA_LAUNCH_PACKAGE)?.takeIf { it.isNotBlank() }
        val profile = sourceIntent?.getStringExtra(EXTRA_PROFILE_NAME)?.takeIf { it.isNotBlank() }
        val maximized = sourceIntent?.getBooleanExtra(EXTRA_START_MAXIMIZED, false) ?: false
        if (pkg != null) {
            pendingLaunchPackage = pkg
            pendingLaunchProfile = profile
            pendingLaunchMaximized = maximized
        } else if (profile != null) {
            pendingLaunchPackage = null
            pendingLaunchProfile = profile
            pendingLaunchMaximized = false
        }
    }

    private fun tryLaunchPendingPackage() {
        val pkg = pendingLaunchPackage ?: return
        if (service == null) return
        val profile = pendingLaunchProfile
        val maximized = pendingLaunchMaximized
        pendingLaunchPackage = null
        pendingLaunchProfile = null
        pendingLaunchMaximized = false

        binding.appsContainer.post {
            if (isDestroyed || isFinishing) return@post
            assigningPackage = pkg
            assigningProfile = profile
            val launched = launchPackage(pkg, maximized)
            assigningPackage = null
            assigningProfile = null
            if (!launched) {
                Toast.makeText(
                    this,
                    getString(R.string.vd_launch_failed, pkg),
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private fun resolveInitialProfileForPackage(packageName: String): PendingProfileResolution {
        val resolution = resolveInitialProfile(
            packageName = packageName,
            ownPackageName = this.packageName,
            buildAppId = BuildConfig.APPLICATION_ID,
            assigningPackage = assigningPackage,
            assigningProfile = assigningProfile,
            pendingLaunchPackage = pendingLaunchPackage,
            pendingLaunchProfile = pendingLaunchProfile,
            profiles = KeymapProfiles(this),
        )
        if (resolution.consumedPendingProfile) {
            pendingLaunchProfile = null
        }
        return resolution
    }

    private fun installTitlebarButtons(state: WindowKeymapState) {
        val container = state.handle.titlebarExtraContainer
        container.removeAllViews()

        val toggleBtn = createTitlebarIconButton(
            iconRes = R.drawable.ic_baseline_touch_app_24,
            contentDescriptionRes = R.string.vd_toggle_mapping,
        ) {
            val session = state.session
            if (session != null) {
                session.setPaused(!session.isPaused)
                val toastRes = if (session.isPaused) R.string.vd_mapping_paused else R.string.vd_mapping_enabled
                val msg = if (session.isPaused) getString(toastRes) else getString(toastRes, state.profileName)
                Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
            }
            state.handle.surfaceView.requestFocus()
        }

        val profileBtn = createTitlebarIconButton(
            iconRes = R.drawable.ic_baseline_swap_horiz_24,
            contentDescriptionRes = R.string.vd_switch_profile,
        ) {
            openProfilePickerForWindow(state)
        }

        val editBtn = createTitlebarIconButton(
            iconRes = R.drawable.ic_create_white_36dp,
            contentDescriptionRes = R.string.vd_edit_keymap,
        ) {
            toggleInWindowEditor(state)
        }

        state.toggleButton = toggleBtn
        state.profileButton = profileBtn
        state.editButton = editBtn

        container.addView(toggleBtn)
        container.addView(profileBtn)
        container.addView(editBtn)
    }

    @SuppressLint("PrivateResource")
    private fun createTitlebarIconButton(
        iconRes: Int,
        contentDescriptionRes: Int,
        onClick: () -> Unit,
    ): MaterialButton {
        val sizePx = (28 * resources.displayMetrics.density).roundToInt()
        return MaterialButton(themedContext, null, com.google.android.material.R.attr.materialIconButtonStyle).apply {
            isFocusable = false
            isFocusableInTouchMode = false
            minimumWidth = 0
            minWidth = 0
            minimumHeight = 0
            minHeight = 0
            setPadding(0, 0, 0, 0)
            insetTop = 0
            insetBottom = 0
            icon = ContextCompat.getDrawable(themedContext, iconRes)
            iconSize = (18 * resources.displayMetrics.density).roundToInt()
            iconGravity = MaterialButton.ICON_GRAVITY_TEXT_START
            iconPadding = 0
            contentDescription = getString(contentDescriptionRes)
            layoutParams = ViewGroup.LayoutParams(sizePx, ViewGroup.LayoutParams.MATCH_PARENT)
            setOnClickListener { onClick() }
        }
    }

    private fun updateToggleButtonAppearance(state: WindowKeymapState, paused: Boolean) {
        val button = state.toggleButton ?: return
        val tint = if (paused) Color.parseColor("#A2847E") else Color.parseColor("#3FB900")
        button.iconTint = ColorStateList.valueOf(tint)
    }

    private fun attachCursorView(state: WindowKeymapState) {
        state.cursorView?.let { (it.parent as? ViewGroup)?.removeView(it) }
        val view = CursorBinding.inflate(LayoutInflater.from(themedContext)).root
        view.isClickable = false
        view.isFocusable = false
        view.visibility = View.GONE
        state.handle.overlayContainer.addView(view)
        view.bringToFront()
        state.cursorView = view
    }

    private fun createOrReplaceInputSession(
        state: WindowKeymapState,
        displayId: Int,
        width: Int,
        height: Int,
    ) {
        state.session?.stop()
        val session = VirtualDisplayInputSession(
            context = this,
            displayId = displayId,
            windowHandle = state.handle,
            initialProfileName = state.profileName,
            initialWidth = width,
            initialHeight = height,
            callbacks = object : VirtualDisplayInputSession.SessionCallbacks {
                override fun onLaunchEditor() {
                    if (!state.handle.isClosed) toggleInWindowEditor(state)
                }

                override fun onSwitchProfiles() {
                    if (!state.handle.isClosed) openProfilePickerForWindow(state)
                }

                override fun onPausedChanged(paused: Boolean) {
                    updateToggleButtonAppearance(state, paused)
                }

                override fun onSetCursorVisible(visible: Boolean) {
                    val cursor = state.cursorView ?: return
                    cursor.visibility = if (visible && state.activeEditor == null) View.VISIBLE else View.GONE
                    if (visible) cursor.bringToFront()
                }

                override fun onMoveCursorX(x: Int) {
                    state.cursorView?.x = x.toFloat()
                }

                override fun onMoveCursorY(y: Int) {
                    state.cursorView?.y = y.toFloat()
                }

                override fun onPointerCaptureUnavailable() {
                    Toast.makeText(
                        this@VirtualDesktopActivity,
                        R.string.vd_pointer_capture_unavailable,
                        Toast.LENGTH_LONG
                    ).show()
                }

                override fun onToastMessage(message: String) {
                    Toast.makeText(this@VirtualDesktopActivity, message, Toast.LENGTH_SHORT).show()
                }
            },
        )
        state.session = session
        updateToggleButtonAppearance(state, session.isPaused)
    }

    private fun refreshControlsHud(state: WindowKeymapState) {
        state.controlsHud?.closeEditor()
        state.controlsHud = null
        if (state.handle.isClosed || state.activeEditor != null) return
        val config = KeymapConfig(this)
        if (!config.showControls) return
        val hud = EditorUI(
            themedContext,
            EditorCallback { state.controlsHud = null },
            state.profileName,
            EditorUI.SHOW_KEYMAP_ONLY,
            null,
        )
        state.controlsHud = hud
        hud.showControlsInContainer(state.handle.overlayContainer, config.showControlsOpacity)
        state.cursorView?.bringToFront()
    }

    private fun toggleInWindowEditor(state: WindowKeymapState) {
        val currentEditor = state.activeEditor
        if (currentEditor != null) {
            currentEditor.closeEditor()
            return
        }
        val profiles = KeymapProfiles(this)
        if (shouldOfferCreateProfileBeforeEditor(
                packageName = state.handle.packageName,
                currentProfileName = state.profileName,
                profileExplicitlySelected = state.profileExplicitlySelected,
                profiles = profiles,
            )
        ) {
            offerCreateAppProfileThenEdit(state)
            return
        }
        openInWindowEditor(state)
    }

    private fun offerCreateAppProfileThenEdit(state: WindowKeymapState) {
        state.session?.releaseHeldInputs()
        MaterialAlertDialogBuilder(themedContext)
            .setTitle(getString(R.string.vd_create_app_profile_title, state.handle.title))
            .setMessage(R.string.vd_create_app_profile_message)
            .setPositiveButton(R.string.vd_create_app_profile_action) { _, _ ->
                if (isFinishing || isDestroyed || state.handle.isClosed) return@setPositiveButton
                ProfileSelector.createNewProfileForApp(
                    themedContext,
                    state.handle.packageName,
                    enabled = true,
                    windowMode = DialogWindowMode.ACTIVITY,
                ) { created ->
                    if (isFinishing || isDestroyed || state.handle.isClosed) return@createNewProfileForApp
                    val preservePausedState = shouldPreservePausedStateOnCreateAndEdit(
                        currentProfileName = state.profileName,
                        sessionIsPaused = state.session?.isPaused ?: false,
                        profiles = KeymapProfiles(this),
                    )
                    switchWindowProfile(
                        state,
                        created,
                        designateForApp = true,
                        preservePausedState = preservePausedState,
                    )
                    openInWindowEditor(state, pausedBeforeEditorOverride = preservePausedState)
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .setOnDismissListener {
                if (!state.handle.isClosed && state.activeEditor == null) {
                    state.handle.surfaceView.requestFocus()
                }
            }
            .show()
    }

    private fun openInWindowEditor(
        state: WindowKeymapState,
        pausedBeforeEditorOverride: Boolean? = null,
    ) {
        val session = state.session
        state.pausedBeforeEditor = pausedBeforeEditorOverride ?: (session?.isPaused ?: false)
        session?.setPaused(true)
        state.controlsHud?.closeEditor()
        state.controlsHud = null
        state.cursorView?.visibility = View.GONE

        val composeView = ComposeView(themedContext)
        val editor = EditorUI(
            themedContext,
            EditorCallback {
                state.activeEditor = null
                state.session?.reloadProfile(state.profileName, preservePausedState = false)
                if (state.pausedBeforeEditor) {
                    state.session?.setPaused(true)
                }
                refreshControlsHud(state)
                state.handle.surfaceView.requestFocus()
            },
            state.profileName,
            EditorUI.START_EDITOR,
            composeView,
        )
        state.activeEditor = editor
        editor.openInContainer(state.handle.overlayContainer)
    }

    private fun openProfilePickerForWindow(state: WindowKeymapState) {
        state.session?.releaseHeldInputs()
        val profiles = KeymapProfiles(this)
        val appProfiles = profiles.getAllProfilesForApp(state.handle.packageName).keys.sorted()
        val candidates = LinkedHashSet<String>().apply {
            addAll(appProfiles)
            if (profiles.profileExists(KeymapProfiles.DEFAULT_PROFILE_NAME) || isEmpty()) {
                add(KeymapProfiles.DEFAULT_PROFILE_NAME)
            }
            add(state.profileName)
        }.toList()

        val createOptionLabel = getString(R.string.dialog_alert_add_profile)
        val items = (candidates + createOptionLabel).toTypedArray()

        MaterialAlertDialogBuilder(themedContext)
            .setTitle(getString(R.string.dialog_alert_select_profile) + state.handle.title)
            .setItems(items) { _, index ->
                if (index == candidates.size) {
                    ProfileSelector.createNewProfileForApp(
                        themedContext,
                        state.handle.packageName,
                        true,
                        DialogWindowMode.ACTIVITY,
                    ) { created ->
                        switchWindowProfile(state, created, designateForApp = true)
                    }
                } else {
                    val chosen = candidates[index]
                    switchWindowProfile(state, chosen, designateForApp = chosen in appProfiles)
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .setOnDismissListener { state.handle.surfaceView.requestFocus() }
            .show()
    }

    private fun switchWindowProfile(
        state: WindowKeymapState,
        profileName: String,
        designateForApp: Boolean,
        preservePausedState: Boolean = false,
    ) {
        if (designateForApp) {
            KeymapProfiles(this).setDesignatedProfileForApp(state.handle.packageName, profileName)
        }
        state.profileName = profileName
        state.profileExplicitlySelected = true
        state.session?.reloadProfile(profileName, preservePausedState = preservePausedState)
        refreshControlsHud(state)
        Toast.makeText(
            this,
            getString(R.string.vd_profile_switched, profileName),
            Toast.LENGTH_SHORT
        ).show()
        state.handle.surfaceView.requestFocus()
    }

    companion object {
        const val EXTRA_LAUNCH_PACKAGE = "xtr.keymapper.extra.VD_LAUNCH_PACKAGE"
        const val EXTRA_PROFILE_NAME = "xtr.keymapper.extra.VD_PROFILE_NAME"
        const val EXTRA_START_MAXIMIZED = "xtr.keymapper.extra.VD_START_MAXIMIZED"

        internal data class PendingProfileResolution(
            val profileName: String,
            val explicitlySelected: Boolean,
            val consumedPendingProfile: Boolean,
        )

        private fun isReservedProfileKey(name: String): Boolean =
            name == KeymapProfiles.KEY_LAST_SELECTED_PROFILE ||
                name.startsWith("designated_profile_")

        internal fun resolveInitialProfile(
            packageName: String,
            ownPackageName: String,
            buildAppId: String,
            assigningPackage: String?,
            assigningProfile: String?,
            pendingLaunchPackage: String?,
            pendingLaunchProfile: String?,
            profiles: KeymapProfiles,
        ): PendingProfileResolution {
            val explicit = if (assigningPackage == packageName) {
                assigningProfile?.takeIf { it.isNotBlank() }
            } else {
                null
            }
            if (explicit != null) {
                return PendingProfileResolution(
                    profileName = explicit,
                    explicitlySelected = true,
                    consumedPendingProfile = false,
                )
            }

            if (pendingLaunchPackage == null && !pendingLaunchProfile.isNullOrBlank()) {
                val pending = pendingLaunchProfile
                if (isReservedProfileKey(pending) || !profiles.profileExists(pending)) {
                    val appProfile = profiles.getDesignatedProfileForApp(packageName)
                        ?: profiles.getAllProfilesForApp(packageName).keys.firstOrNull()
                    return PendingProfileResolution(
                        profileName = appProfile ?: KeymapProfiles.DEFAULT_PROFILE_NAME,
                        explicitlySelected = false,
                        consumedPendingProfile = true,
                    )
                }
                val targetPkg = profiles.getProfile(pending, false).packageName
                if (targetPkg == packageName) {
                    return PendingProfileResolution(
                        profileName = pending,
                        explicitlySelected = true,
                        consumedPendingProfile = true,
                    )
                }
                val isUnscoped = targetPkg.isBlank() ||
                    targetPkg == ownPackageName ||
                    targetPkg == buildAppId
                val appProfile = profiles.getDesignatedProfileForApp(packageName)
                    ?: profiles.getAllProfilesForApp(packageName).keys.firstOrNull()
                if (isUnscoped && appProfile == null) {
                    return PendingProfileResolution(
                        profileName = pending,
                        explicitlySelected = true,
                        consumedPendingProfile = true,
                    )
                }
                return PendingProfileResolution(
                    profileName = appProfile ?: KeymapProfiles.DEFAULT_PROFILE_NAME,
                    explicitlySelected = false,
                    consumedPendingProfile = false,
                )
            }

            val appProfile = profiles.getDesignatedProfileForApp(packageName)
                ?: profiles.getAllProfilesForApp(packageName).keys.firstOrNull()
            return PendingProfileResolution(
                profileName = appProfile ?: KeymapProfiles.DEFAULT_PROFILE_NAME,
                explicitlySelected = false,
                consumedPendingProfile = false,
            )
        }

        internal fun shouldOfferCreateProfileBeforeEditor(
            packageName: String,
            currentProfileName: String,
            profileExplicitlySelected: Boolean,
            profiles: KeymapProfiles,
        ): Boolean {
            if (profiles.getAllProfilesForApp(packageName).isNotEmpty()) return false
            val currentExists = !isReservedProfileKey(currentProfileName) &&
                profiles.profileExists(currentProfileName)
            if (currentExists && profiles.getProfile(currentProfileName, false).disabled) {
                return false
            }
            if (!currentExists) return true
            return currentProfileName == KeymapProfiles.DEFAULT_PROFILE_NAME &&
                !profileExplicitlySelected
        }

        internal fun shouldPreservePausedStateOnCreateAndEdit(
            currentProfileName: String,
            sessionIsPaused: Boolean,
            profiles: KeymapProfiles,
        ): Boolean {
            if (!sessionIsPaused) return false
            if (isReservedProfileKey(currentProfileName) || !profiles.profileExists(currentProfileName)) {
                return false
            }
            return !profiles.getProfile(currentProfileName, false).disabled
        }
    }
}
