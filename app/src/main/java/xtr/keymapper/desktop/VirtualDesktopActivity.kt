package xtr.keymapper.desktop

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.text.TextUtils
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.RequiresApi
import androidx.appcompat.app.AlertDialog
import androidx.compose.ui.platform.ComposeView
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.color.MaterialColors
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
        var onboardingBanner: View? = null
        var noProfileButton: MaterialButton? = null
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

    override val startMenuIconRes: Int = R.drawable.ic_start_menu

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
            refreshKeymapStatusUi(state)
        }

        override fun onWindowDisplayReady(window: HostedWindowHandle, displayId: Int, width: Int, height: Int) {
            val state = windowStates[window] ?: return
            createOrReplaceInputSession(state, displayId, width, height)
            refreshControlsHud(state)
            updateNoProfileBanner(state)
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
            removeNoProfileBanner(state)
            state.activeEditor?.closeEditor()
            state.activeEditor = null
            state.session?.stop()
            state.session = null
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

        val noProfileBtn = createNoProfileStatusChip {
            if (state.onboardingBanner == null) {
                showNoProfileBanner(state, forceShow = true)
            } else {
                openProfilePickerForWindow(state)
            }
            state.handle.surfaceView.requestFocus()
        }

        val toggleBtn = createTitlebarIconButton(
            iconRes = R.drawable.ic_baseline_touch_app_24,
            contentDescriptionRes = R.string.vd_toggle_mapping,
        ) {
            if (computeWindowKeymapStatus(state) == WindowKeymapStatus.NO_PROFILE) {
                Toast.makeText(this, R.string.vd_no_profile_toast, Toast.LENGTH_SHORT).show()
                showNoProfileBanner(state, forceShow = true)
                state.handle.surfaceView.requestFocus()
                return@createTitlebarIconButton
            }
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

        state.noProfileButton = noProfileBtn
        state.toggleButton = toggleBtn
        state.profileButton = profileBtn
        state.editButton = editBtn

        container.addView(noProfileBtn)
        container.addView(toggleBtn)
        container.addView(profileBtn)
        container.addView(editBtn)
    }

    @SuppressLint("PrivateResource")
    private fun createNoProfileStatusChip(onClick: () -> Unit): MaterialButton {
        val density = resources.displayMetrics.density
        val padH = (8 * density).roundToInt()
        val heightPx = (22 * density).roundToInt()
        val marginEnd = (4 * density).roundToInt()
        return MaterialButton(themedContext, null, com.google.android.material.R.attr.materialButtonTonalStyle).apply {
            isFocusable = false
            isFocusableInTouchMode = false
            isAllCaps = false
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            text = getString(R.string.vd_no_profile_status)
            textSize = 11f
            minimumWidth = 0
            minWidth = 0
            minimumHeight = 0
            minHeight = 0
            insetTop = 0
            insetBottom = 0
            setPadding(padH, 0, padH, 0)
            cornerRadius = (11 * density).roundToInt()
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                heightPx,
            ).apply {
                this.marginEnd = marginEnd
            }
            setOnClickListener { onClick() }
        }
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

    private fun desktopPrefs() = getSharedPreferences(PREFS_VIRTUAL_DESKTOP, MODE_PRIVATE)

    private fun readDismissedNoProfilePackages(): Set<String> =
        desktopPrefs().getStringSet(PREF_DISMISSED_NO_PROFILE_PACKAGES, null).orEmpty().toSet()

    private fun persistDismissedNoProfilePackage(packageName: String) {
        val updated = addDismissedNoProfilePackage(readDismissedNoProfilePackages(), packageName)
        desktopPrefs().edit().putStringSet(PREF_DISMISSED_NO_PROFILE_PACKAGES, updated).apply()
    }

    private fun clearDismissedNoProfilePackage(packageName: String) {
        val current = readDismissedNoProfilePackages()
        if (packageName !in current) return
        val updated = removeDismissedNoProfilePackage(current, packageName)
        desktopPrefs().edit().putStringSet(PREF_DISMISSED_NO_PROFILE_PACKAGES, updated).apply()
    }

    private fun computeWindowKeymapStatus(
        state: WindowKeymapState,
        profiles: KeymapProfiles = KeymapProfiles(this),
    ): WindowKeymapStatus {
        val sessionPaused = state.session?.isPaused
            ?: profiles.getProfile(state.profileName, false).disabled
        return resolveWindowKeymapStatus(
            packageName = state.handle.packageName,
            currentProfileName = state.profileName,
            profileExplicitlySelected = state.profileExplicitlySelected,
            sessionIsPaused = sessionPaused,
            profiles = profiles,
        )
    }

    private fun refreshKeymapStatusUi(
        state: WindowKeymapState,
        profiles: KeymapProfiles = KeymapProfiles(this),
    ) {
        val status = computeWindowKeymapStatus(state, profiles)
        state.noProfileButton?.visibility =
            if (status == WindowKeymapStatus.NO_PROFILE) View.VISIBLE else View.GONE
        val button = state.toggleButton ?: return
        val tint = when (status) {
            WindowKeymapStatus.NO_PROFILE -> Color.parseColor("#9E9E9E")
            WindowKeymapStatus.DISABLED, WindowKeymapStatus.PAUSED -> Color.parseColor("#A2847E")
            WindowKeymapStatus.ACTIVE -> Color.parseColor("#3FB900")
        }
        button.iconTint = ColorStateList.valueOf(tint)
    }

    private fun updateNoProfileBanner(state: WindowKeymapState, forceShow: Boolean = false) {
        if (state.handle.isClosed) return
        val profiles = KeymapProfiles(this)
        val status = computeWindowKeymapStatus(state, profiles)
        val shouldShow = if (forceShow) {
            status == WindowKeymapStatus.NO_PROFILE
        } else {
            shouldShowNoProfileBanner(
                status = status,
                packageName = state.handle.packageName,
                dismissedPackages = readDismissedNoProfilePackages(),
            )
        }
        if (!shouldShow) {
            removeNoProfileBanner(state)
            return
        }
        showNoProfileBanner(state, forceShow = true, profiles = profiles)
    }

    @SuppressLint("PrivateResource")
    private fun showNoProfileBanner(
        state: WindowKeymapState,
        forceShow: Boolean = false,
        profiles: KeymapProfiles = KeymapProfiles(this),
    ) {
        if (state.handle.isClosed || state.activeEditor != null) return
        if (!forceShow && !shouldShowNoProfileBanner(
                status = computeWindowKeymapStatus(state, profiles),
                packageName = state.handle.packageName,
                dismissedPackages = readDismissedNoProfilePackages(),
            )
        ) {
            return
        }
        removeNoProfileBanner(state)

        val density = resources.displayMetrics.density
        fun dp(value: Int): Int = (value * density).roundToInt()

        val cardBg = MaterialColors.getColor(
            themedContext,
            com.google.android.material.R.attr.colorSurfaceContainerHigh,
            Color.parseColor("#2B2B2E"),
        )
        val titleColor = MaterialColors.getColor(
            themedContext,
            com.google.android.material.R.attr.colorOnSurface,
            Color.WHITE,
        )
        val bodyColor = MaterialColors.getColor(
            themedContext,
            com.google.android.material.R.attr.colorOnSurfaceVariant,
            Color.LTGRAY,
        )

        val card = MaterialCardView(themedContext).apply {
            isClickable = true
            isFocusable = false
            isFocusableInTouchMode = false
            radius = dp(12).toFloat()
            cardElevation = dp(4).toFloat()
            strokeWidth = 0
            setCardBackgroundColor(cardBg)
        }

        val content = LinearLayout(themedContext).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(8))
            isFocusable = false
            isFocusableInTouchMode = false
        }

        val titleView = TextView(themedContext).apply {
            text = getString(R.string.vd_no_profile_banner_title, state.handle.title)
            setTextColor(titleColor)
            textSize = 13f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }

        val messageRes = if (
            state.profileName == KeymapProfiles.DEFAULT_PROFILE_NAME &&
            profiles.profileExists(state.profileName)
        ) {
            R.string.vd_no_profile_banner_message_default_fallback
        } else {
            R.string.vd_no_profile_banner_message
        }
        val messageView = TextView(themedContext).apply {
            text = getString(messageRes)
            setTextColor(bodyColor)
            textSize = 12f
        }

        val actions = LinearLayout(themedContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            isFocusable = false
            isFocusableInTouchMode = false
        }

        val dismissBtn = MaterialButton(
            themedContext,
            null,
            androidx.appcompat.R.attr.borderlessButtonStyle,
        ).apply {
            isFocusable = false
            isFocusableInTouchMode = false
            isAllCaps = false
            text = getString(R.string.vd_no_profile_dismiss_action)
            textSize = 12f
            minHeight = 0
            minimumHeight = 0
            minWidth = 0
            minimumWidth = 0
            setPadding(dp(8), dp(4), dp(8), dp(4))
            setOnClickListener {
                persistDismissedNoProfilePackage(state.handle.packageName)
                removeNoProfileBanner(state)
                refreshKeymapStatusUi(state)
                state.handle.surfaceView.requestFocus()
            }
        }
        actions.addView(dismissBtn)

        val hasExistingProfiles = profiles.getAllProfilesForApp(state.handle.packageName).isNotEmpty() ||
            profiles.profileExists(KeymapProfiles.DEFAULT_PROFILE_NAME)
        if (hasExistingProfiles) {
            val chooseBtn = MaterialButton(
                themedContext,
                null,
                androidx.appcompat.R.attr.borderlessButtonStyle,
            ).apply {
                isFocusable = false
                isFocusableInTouchMode = false
                isAllCaps = false
                text = getString(R.string.vd_no_profile_choose_action)
                textSize = 12f
                minHeight = 0
                minimumHeight = 0
                minWidth = 0
                minimumWidth = 0
                setPadding(dp(8), dp(4), dp(8), dp(4))
                setOnClickListener {
                    openProfilePickerForWindow(state)
                }
            }
            actions.addView(chooseBtn)
        }

        val createBtn = MaterialButton(
            themedContext,
            null,
            com.google.android.material.R.attr.materialButtonTonalStyle,
        ).apply {
            isFocusable = false
            isFocusableInTouchMode = false
            isAllCaps = false
            text = getString(R.string.vd_create_app_profile_action)
            textSize = 12f
            minHeight = 0
            minimumHeight = 0
            minWidth = 0
            minimumWidth = 0
            setPadding(dp(12), dp(4), dp(12), dp(4))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { marginStart = dp(4) }
            setOnClickListener {
                startCreateAppProfileThenEdit(state)
            }
        }
        actions.addView(createBtn)

        val actionsScroll = HorizontalScrollView(themedContext).apply {
            isHorizontalScrollBarEnabled = false
            isFillViewport = true
            isFocusable = false
            isFocusableInTouchMode = false
            addView(
                actions,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
        }

        content.addView(titleView)
        content.addView(
            messageView,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(2) },
        )
        content.addView(
            actionsScroll,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(4) },
        )
        card.addView(content)

        val lp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.CENTER_HORIZONTAL,
        ).apply {
            setMargins(dp(8), dp(8), dp(8), dp(8))
        }
        state.handle.overlayContainer.addView(card, lp)
        card.bringToFront()
        state.onboardingBanner = card
    }

    private fun removeNoProfileBanner(state: WindowKeymapState) {
        state.onboardingBanner?.let { (it.parent as? ViewGroup)?.removeView(it) }
        state.onboardingBanner = null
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
                    refreshKeymapStatusUi(state)
                }

                // The host system pointer is already visible over the virtual display.
                override fun onSetCursorVisible(visible: Boolean) = Unit

                override fun onMoveCursorX(x: Int) = Unit

                override fun onMoveCursorY(y: Int) = Unit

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
        refreshKeymapStatusUi(state)
    }

    private fun refreshControlsHud(state: WindowKeymapState) {
        state.controlsHud?.closeEditor()
        state.controlsHud = null
        if (state.handle.isClosed || state.activeEditor != null) return
        if (computeWindowKeymapStatus(state) == WindowKeymapStatus.NO_PROFILE) {
            state.onboardingBanner?.bringToFront()
            return
        }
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
        state.onboardingBanner?.bringToFront()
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
                startCreateAppProfileThenEdit(state)
            }
            .setNegativeButton(R.string.cancel, null)
            .setOnDismissListener {
                if (!state.handle.isClosed && state.activeEditor == null) {
                    state.handle.surfaceView.requestFocus()
                }
            }
            .show()
    }

    private fun startCreateAppProfileThenEdit(state: WindowKeymapState) {
        if (isFinishing || isDestroyed || state.handle.isClosed) return
        state.session?.releaseHeldInputs()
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

    private fun openInWindowEditor(
        state: WindowKeymapState,
        pausedBeforeEditorOverride: Boolean? = null,
    ) {
        val editingProfileName = state.profileName
        val conflictingWindow = findConflictingEditorWindow(
            targetProfileName = editingProfileName,
            targetWindow = state.handle,
            entries = windowStates.values.map {
                EditorOwnershipEntry(it.handle, it.profileName, it.activeEditor != null)
            },
        )
        if (conflictingWindow != null) {
            Toast.makeText(
                this,
                getString(R.string.vd_profile_already_editing, editingProfileName),
                Toast.LENGTH_SHORT,
            ).show()
            state.handle.surfaceView.requestFocus()
            return
        }

        val session = state.session
        state.pausedBeforeEditor = pausedBeforeEditorOverride ?: (session?.isPaused ?: false)
        session?.setPaused(true)
        state.controlsHud?.closeEditor()
        state.controlsHud = null
        removeNoProfileBanner(state)

        val composeView = ComposeView(themedContext)
        val editor = EditorUI(
            themedContext,
            EditorCallback {
                state.activeEditor = null
                val reloadTargets = selectReloadTargetsForSavedProfile(
                    savedProfileName = editingProfileName,
                    sourceWindow = state.handle,
                    entries = windowStates.values.map {
                        it.handle to it.profileName
                    },
                )
                reloadTargets.forEach { target ->
                    val targetState = windowStates[target.window] ?: return@forEach
                    if (target.isSourceWindow) {
                        targetState.session?.reloadProfile(targetState.profileName, preservePausedState = false)
                        if (targetState.pausedBeforeEditor) {
                            targetState.session?.setPaused(true)
                        }
                    } else {
                        targetState.session?.reloadProfile(targetState.profileName, preservePausedState = true)
                    }
                    refreshKeymapStatusUi(targetState)
                    refreshControlsHud(targetState)
                    updateNoProfileBanner(targetState)
                }
                state.handle.surfaceView.requestFocus()
            },
            editingProfileName,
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
        if (state.activeEditor != null && state.profileName != profileName) {
            state.activeEditor?.closeEditor()
        }
        if (designateForApp) {
            KeymapProfiles(this).setDesignatedProfileForApp(state.handle.packageName, profileName)
            clearDismissedNoProfilePackage(state.handle.packageName)
        }
        state.profileName = profileName
        state.profileExplicitlySelected = true
        state.session?.reloadProfile(profileName, preservePausedState = preservePausedState)
        refreshKeymapStatusUi(state)
        refreshControlsHud(state)
        updateNoProfileBanner(state)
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
        internal const val PREFS_VIRTUAL_DESKTOP = "virtual_desktop"
        internal const val PREF_DISMISSED_NO_PROFILE_PACKAGES = "dismissed_no_profile_packages"

        internal enum class WindowKeymapStatus {
            NO_PROFILE,
            DISABLED,
            PAUSED,
            ACTIVE,
        }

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

        internal data class EditorOwnershipEntry<T>(
            val window: T,
            val profileName: String,
            val isEditing: Boolean,
        )

        internal data class ReloadTarget<T>(
            val window: T,
            val isSourceWindow: Boolean,
        )

        internal fun <T> findConflictingEditorWindow(
            targetProfileName: String,
            targetWindow: T,
            entries: List<EditorOwnershipEntry<T>>,
        ): T? = entries.firstOrNull {
            it.isEditing && it.profileName == targetProfileName && it.window !== targetWindow
        }?.window

        internal fun resolveWindowKeymapStatus(
            packageName: String,
            currentProfileName: String,
            profileExplicitlySelected: Boolean,
            sessionIsPaused: Boolean,
            profiles: KeymapProfiles,
        ): WindowKeymapStatus {
            val hasAppProfile = profiles.getAllProfilesForApp(packageName).isNotEmpty()
            val currentExists = !isReservedProfileKey(currentProfileName) &&
                profiles.profileExists(currentProfileName)
            if (currentExists && profiles.getProfile(currentProfileName, false).disabled) {
                return WindowKeymapStatus.DISABLED
            }
            val isUnassignedFallbackToDefault = !hasAppProfile &&
                currentProfileName == KeymapProfiles.DEFAULT_PROFILE_NAME &&
                !profileExplicitlySelected
            if ((!hasAppProfile && !currentExists) || isUnassignedFallbackToDefault) {
                return WindowKeymapStatus.NO_PROFILE
            }
            return if (sessionIsPaused) WindowKeymapStatus.PAUSED else WindowKeymapStatus.ACTIVE
        }

        internal fun shouldShowNoProfileBanner(
            status: WindowKeymapStatus,
            packageName: String,
            dismissedPackages: Set<String>,
        ): Boolean = status == WindowKeymapStatus.NO_PROFILE && packageName !in dismissedPackages

        internal fun addDismissedNoProfilePackage(
            existing: Set<String>?,
            packageName: String,
        ): Set<String> = existing.orEmpty().toMutableSet().apply { add(packageName) }.toSet()

        internal fun removeDismissedNoProfilePackage(
            existing: Set<String>?,
            packageName: String,
        ): Set<String> = existing.orEmpty().toMutableSet().apply { remove(packageName) }.toSet()

        internal fun <T> selectReloadTargetsForSavedProfile(
            savedProfileName: String,
            sourceWindow: T,
            entries: List<Pair<T, String>>,
        ): List<ReloadTarget<T>> = entries
            .filter { (_, profileName) -> profileName == savedProfileName }
            .map { (window, _) -> ReloadTarget(window, isSourceWindow = window === sourceWindow) }
    }
}
