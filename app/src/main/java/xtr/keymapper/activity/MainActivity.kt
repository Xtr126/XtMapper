package xtr.keymapper.activity

import android.util.Log
import android.Manifest.permission.POST_NOTIFICATIONS
import android.app.Activity
import android.app.Dialog
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.RemoteException
import android.provider.Settings
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.DialogFragment
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.compose.runtime.mutableIntStateOf
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.topjohnwu.superuser.Shell
import rikka.shizuku.Shizuku
import xtr.keymapper.BuildConfig
import xtr.keymapper.Environment
import xtr.keymapper.GameKeyMapperBridge
import xtr.keymapper.IRemoteService
import xtr.keymapper.R
import xtr.keymapper.Server
import xtr.keymapper.TouchPointer
import xtr.keymapper.databinding.TextFieldBinding
import xtr.keymapper.editor.EditorActivity
import xtr.keymapper.editor.EditorUI
import xtr.keymapper.keymap.KeymapConfig
import xtr.keymapper.keymap.KeymapProfiles
import xtr.keymapper.log.XtLogger
import xtr.keymapper.profiles.ProfileSelector
import xtr.keymapper.profiles.ProfileMigrationDialog
import xtr.keymapper.profiles.ProfilesApps
import xtr.keymapper.ui.DialogWindowMode
import xtr.keymapper.server.RemoteServiceHelper
import xtr.keymapper.server.ShellServiceAuthenticator
import java.util.concurrent.atomic.AtomicBoolean
import java.io.IOException

class MainActivity : AppCompatActivity() {

    var pointerOverlay: TouchPointer? = null
    private var selectedProfileName: String? = null
    internal val profileListRevision = mutableIntStateOf(0)
    internal val logsRevision = mutableIntStateOf(0)
    private var pendingShellStartup = PendingShellStartup(null)
    private var isRequestingShellOverlayPermission = false
    private var verifiedShellBinder: IBinder? = null
    private var canStartShellProfile = false
    private var isServiceBound = false
    private var displaySelector: DisplaySelector? = null
    internal var hasWaydroidCustomDimensions: () -> Boolean = { Environment.hasWaydroidCustomDimensions }
    internal var isWaydroidShellServiceReady: () -> Boolean = { RemoteServiceHelper.isWaydroidShellServiceReady }
    internal var isWaydroidShellCaptureEnabled: () -> Boolean = { RemoteServiceHelper.isWaydroidShellCaptureEnabled }
    internal var isShellServiceAuthenticationPending: () -> Boolean = { RemoteServiceHelper.isShellServiceAuthenticationPending() }
    internal var canDrawOverlays: () -> Boolean = { Settings.canDrawOverlays(this) }
    internal var overlayPermissionRequester: ((onGranted: (() -> Unit)?) -> Unit)? = null
    internal var pointerServiceStarter: ((Intent) -> Unit)? = null
    internal var alertDialogShownListener: ((AlertDialog) -> Unit)? = null
    internal var shortcutActionHandler: ((xtr.keymapper.ui.navigation.XtShortcutAction) -> Boolean)? = null

    companion object {
        const val SHELL_INIT = "shell"
        const val SHELL_SERVICE_BINDER = "xtr.keymapper.extra.SHELL_SERVICE_BINDER"
        const val WAYDROID_SHELL_SERVICE = "xtr.keymapper.extra.WAYDROID_SHELL_SERVICE"
        private const val SERVER_CRASH_DIALOG_TAG = "server_crash_dialog"
        private const val SERVER_CRASH_DISMISSED_REQUEST = "server_crash_dismissed"
        private const val MAX_DIAGNOSTIC_MESSAGE_CHARS = 16 * 1024
        private const val OVERLAY_PERMISSION_REQUEST_TIMEOUT_MILLIS = 10_000L
        private const val SELECTED_PROFILE_NAME_STATE = "selected_profile_name"
        private const val PENDING_SHELL_PROFILE_STATE = "pending_shell_profile"

        init {
            // Set settings before the main shell can be created
            Shell.enableVerboseLogging = BuildConfig.DEBUG
            Shell.setDefaultBuilder(
                Shell.Builder.create()
                    .setFlags(Shell.FLAG_REDIRECT_STDERR)
                    .setTimeout(10)
            )
        }

        fun checkOverlayPermission(context: Context) {
            if (!Settings.canDrawOverlays(context)) {
                val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)
                if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        supportFragmentManager.setFragmentResultListener(
            SERVER_CRASH_DISMISSED_REQUEST,
            this
        ) { _, _ ->
            handleActivationFlow(KeymapConfig(this))
        }
        val keymapConfig = KeymapConfig(this)
        val shellBinder = intent.extras?.getBinder(SHELL_SERVICE_BINDER)
        val waydroidLaunch = intent.getBooleanExtra(WAYDROID_SHELL_SERVICE, false)
        val acceptsShellLaunch = shellBinder != null && waydroidLaunch == keymapConfig.isWaydroidMode
        val authenticatedShellLaunch = acceptsShellLaunch && isAuthenticatedShellLaunch()
        Log.i("xtmapper-startup", "MainActivity.onCreate: shellMarker=${intent.getStringExtra("data") == SHELL_INIT} binderPresent=${shellBinder != null}")

        val launchData = intent.getStringExtra("data")

        intent.removeExtra("data")
        if (savedInstanceState == null && launchData != null && launchData != SHELL_INIT) {
            showServerCrashDialog(launchData)
        }

        val profiles = KeymapProfiles(this)
        profiles.initializeDefaultProfileIfNeeded()
        val availableProfiles = profiles.getAllProfiles().keys
        val pendingProfile = StartupLaunch.pendingShellProfile(
            authenticatedShellLaunch,
            awaitingWaydroidVerification = waydroidLaunch && acceptsShellLaunch,
            availableProfiles,
            isRecreation = savedInstanceState != null,
            savedProfile = savedInstanceState?.getString(PENDING_SHELL_PROFILE_STATE),
        )
        pendingShellStartup = PendingShellStartup(pendingProfile)
        selectedProfileName = savedInstanceState
            ?.getString(SELECTED_PROFILE_NAME_STATE)
            ?.takeIf { it == KeymapProfiles.DEFAULT_PROFILE_NAME || it in availableProfiles }
            ?: KeymapProfiles.DEFAULT_PROFILE_NAME.takeIf { authenticatedShellLaunch }
            ?: profiles.getLastSelectedProfile()
        Log.i("xtmapper-startup", "MainActivity: profile=$selectedProfileName shizuku=${keymapConfig.isShizukuMode} autoStart=${pendingShellStartup.profileName != null}")
        TouchPointer.currentSelectedProfile = selectedProfileName
        GameKeyMapperBridge.installGameKeyMapperContent(this)

        RemoteServiceHelper.useShizuku = keymapConfig.isShizukuMode
        Server.setupServer(this, mCallback)

        val dialogPending = supportFragmentManager.findFragmentByTag(SERVER_CRASH_DIALOG_TAG) != null
        if (acceptsShellLaunch) {
            val onVerified = {
                verifiedShellBinder = shellBinder
                if (waydroidLaunch && !isDestroyed && !isFinishing) {
                    pendingShellStartup.profileName?.let { profile ->
                        selectedProfileName = profile
                        TouchPointer.currentSelectedProfile = profile
                    }
                }
                startPendingShellProfile()
            }
            if (authenticatedShellLaunch) {
                RemoteServiceHelper.setAuthenticatedShellServiceBinder(shellBinder, waydroidLaunch, onVerified)
            } else {
                RemoteServiceHelper.authenticateShellServiceBinder(shellBinder, waydroidLaunch, onVerified)
            }
        } else if (!dialogPending && pendingShellStartup.profileName == null) {
            handleActivationFlow(keymapConfig)
        }

        displaySelector = DisplaySelector(this).register { displayId -> startPointer(displayId) }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        canStartShellProfile = false
        selectedProfileName?.let { outState.putString(SELECTED_PROFILE_NAME_STATE, it) }
        pendingShellStartup.profileName?.let { outState.putString(PENDING_SHELL_PROFILE_STATE, it) }
        super.onSaveInstanceState(outState)
    }

    override fun onPostResume() {
        super.onPostResume()
        canStartShellProfile = true
        startPendingShellProfile()
    }

    override fun onPause() {
        canStartShellProfile = false
        super.onPause()
    }

    private fun startPendingShellProfile() {
        if (pendingShellStartup.profileName == null) return
        val binder = verifiedShellBinder ?: return
        if (!canStartShellProfile || isFinishing || isDestroyed ||
            supportFragmentManager.findFragmentByTag(SERVER_CRASH_DIALOG_TAG) != null ||
            !RemoteServiceHelper.hasLiveShellService(binder)
        ) return
        if (KeymapConfig(this).isWaydroidMode) {
            if (!RemoteServiceHelper.isWaydroidShellCaptureEnabled) return
            val profile = KeymapProfiles(this).getProfile(pendingShellStartup.profileName, false)
            if (profile.disabled || !profile.isNativeWaylandReady()) {
                pendingShellStartup = PendingShellStartup(null)
                return
            }
        }

        val hasOverlayPermission = Settings.canDrawOverlays(this)
        if (!hasOverlayPermission) {
            if (isRequestingShellOverlayPermission) return
            isRequestingShellOverlayPermission = true
            requestOverlayPermission(
                onGranted = { startPendingShellProfile() },
                onComplete = { isRequestingShellOverlayPermission = false }
            )
            return
        }

        pendingShellStartup.startIfOverlayGranted(hasOverlayPermission) { profileName ->
            startPointer(null, autoStart = true, profileName = profileName)
        }
    }

    private fun handleActivationFlow(keymapConfig: KeymapConfig) {
        if (keymapConfig.isWaydroidMode || RemoteServiceHelper.hasLiveShellService() ||
            RemoteServiceHelper.isShellServiceAuthenticationPending()
        ) return

        if (!RemoteServiceHelper.useShizuku) {
            Shell.getShell {
                if (!KeymapConfig(this).isRootMode) return@getShell
                if (!Environment.isWaydroid && (Shizuku.pingBinder() ||
                        packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api") != null)
                ) {
                    showAlertDialog(R.string.detected_shizuku, R.string.use_shizuku_for_activation, { _, _ ->
                        if (!KeymapConfig(this).isRootMode) return@showAlertDialog
                        RemoteServiceHelper.useShizuku = true
                        keymapConfig.selectInputMode(KeymapConfig.MODE_SHIZUKU)
                        alertShizukuNotAuthorized()
                    }, R.string.ok)
                } else if (Shell.isAppGrantedRoot() == false &&
                    !RemoteServiceHelper.hasLiveShellService() &&
                    !RemoteServiceHelper.isShellServiceAuthenticationPending()
                ) {
                    alertRootAccessNotFound()
                }
            }
        } else {
            when {
                !isShizukuInstalled() -> alertShizukuNotInstalled()
                !Shizuku.pingBinder() -> alertShizukuNotRunning()
                Shizuku.checkSelfPermission() != PERMISSION_GRANTED -> alertShizukuNotAuthorized()
            }
        }
    }

    private fun showServerCrashDialog(message: String) {
        if (supportFragmentManager.isStateSaved ||
            supportFragmentManager.findFragmentByTag(SERVER_CRASH_DIALOG_TAG) != null
        ) return
        val safeMessage = if (message.length > MAX_DIAGNOSTIC_MESSAGE_CHARS) {
            message.take(MAX_DIAGNOSTIC_MESSAGE_CHARS) + "\n\n[Message truncated]"
        } else {
            message
        }
        ServerCrashDialogFragment.newInstance(safeMessage)
            .showNow(supportFragmentManager, SERVER_CRASH_DIALOG_TAG)
    }

    private fun launchSettings() {
        val context: Context = this
        val remoteServiceCallback = object : RemoteServiceHelper.RootRemoteServiceCallback {
            var editorUi: EditorUI? = EditorUI(context, { editorUi = null }, null, EditorUI.START_SETTINGS, null)

            override fun onConnection(service: IRemoteService?) {
                if (service != null && editorUi != null) try {
                    editorUi!!.registerOnKeyEventListener(service)
                } catch (e: RemoteException) {
                    XtLogger.error("MainActivity", "Failed to register remote key-event listener", e)
                    editorUi!!.unregisterOnKeyEventListener()
                }
            }
        }
        remoteServiceCallback.editorUi?.openSettings()
        RemoteServiceHelper.getInstance(context, remoteServiceCallback)
    }

    private fun activateSelectedProfile() {
        val name = selectedProfileName
        if (name == null) {
            showAlertDialog(R.string.no_profile_selected, R.string.select_profile_from_below, null, R.string.ok)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && KeymapConfig(this).useVirtualDesktop) {
            val profiles = KeymapProfiles(this)
            profiles.setLastSelectedProfile(name)
            val targetProfile = profiles.getProfile(name, false)
            val targetPkg = targetProfile.packageName.takeIf {
                it.isNotBlank() && it != packageName && it != BuildConfig.APPLICATION_ID
            }
            openVirtualDesktopFromCompose(
                packageName = targetPkg,
                profileName = name,
                startMaximized = targetPkg != null,
            )
        } else {
            if (offerWaydroidProfileMigration(KeymapConfig(this), name)) return
            if (isServiceBound) pointerOverlay?.launchProfile(name)
            else startPointer()
        }
    }

    fun setUseVirtualDesktopFromCompose(enabled: Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            Toast.makeText(this, R.string.virtual_desktop_requires_android_12, Toast.LENGTH_SHORT).show()
            return
        }
        KeymapConfig(this).setUseVirtualDesktop(enabled)
    }

    fun openVirtualDesktopFromCompose(
        packageName: String? = null,
        profileName: String? = selectedProfileName,
        startMaximized: Boolean = false,
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            Toast.makeText(this, R.string.virtual_desktop_requires_android_12, Toast.LENGTH_SHORT).show()
            return
        }
        val intent = Intent(this, xtr.keymapper.desktop.VirtualDesktopActivity::class.java).apply {
            if (!packageName.isNullOrBlank()) {
                putExtra(xtr.keymapper.desktop.VirtualDesktopActivity.EXTRA_LAUNCH_PACKAGE, packageName)
            }
            if (!profileName.isNullOrBlank()) {
                putExtra(xtr.keymapper.desktop.VirtualDesktopActivity.EXTRA_PROFILE_NAME, profileName)
            }
            putExtra(xtr.keymapper.desktop.VirtualDesktopActivity.EXTRA_START_MAXIMIZED, startMaximized)
        }
        startActivity(intent)
    }

    fun startPointer() {
        val displayManager = getSystemService(DisplayManager::class.java)

        if (displayManager.displays.size > 1) {
            displaySelector?.launch()
        } else {
            startPointer(null)
        }
    }

    /** True only when Android itself reports a shell or root launch; Intent extras are not evidence. */
    private fun isAuthenticatedShellLaunch(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
            ShellServiceAuthenticator.isPrivilegedUid(launchedFromUid)

    internal fun startPointer(
        displayId: Int?,
        autoStart: Boolean = false,
        profileName: String? = selectedProfileName,
        skipWaydroidDimensionsWarning: Boolean = false,
    ) {
        val keymapConfig = KeymapConfig(this)
        val profiles = KeymapProfiles(this)
        val targetProfile = profileName ?: profiles.getLastSelectedProfile()
        if (offerWaydroidProfileMigration(keymapConfig, targetProfile)) return
        if (keymapConfig.isWaydroidMode) {
            if (!isWaydroidShellServiceReady()) {
                if (!autoStart && !isShellServiceAuthenticationPending()) {
                    if (!skipWaydroidDimensionsWarning &&
                        warnWaydroidCustomDimensionsIfNeeded { showWaydroidCommand() }
                    ) return
                    showWaydroidCommand()
                }
                return
            }
            if (!isWaydroidShellCaptureEnabled()) {
                if (!autoStart) showWaydroidCaptureUnavailable()
                return
            }
            if (!autoStart && !skipWaydroidDimensionsWarning &&
                warnWaydroidCustomDimensionsIfNeeded {
                    startPointer(
                        displayId,
                        autoStart = false,
                        profileName = profileName,
                        skipWaydroidDimensionsWarning = true,
                    )
                }
            ) return
        }
        if (keymapConfig.isShizukuMode &&
            !RemoteServiceHelper.hasLiveShellService()
        ) {
            if (RemoteServiceHelper.isShellServiceAuthenticationPending()) return
            when {
                !isShizukuInstalled() -> {
                    if (!autoStart) alertShizukuNotInstalled()
                    return
                }
                !Shizuku.pingBinder() -> {
                    if (!autoStart) alertShizukuNotRunning()
                    return
                }
                Shizuku.checkSelfPermission() != PERMISSION_GRANTED -> {
                    if (!autoStart) alertShizukuNotAuthorized()
                    return
                }
            }
        } else if (keymapConfig.isRootMode && Shell.isAppGrantedRoot() == false &&
            !RemoteServiceHelper.hasLiveShellService()
        ) {
            if (!RemoteServiceHelper.isShellServiceAuthenticationPending() && !autoStart) {
                alertRootAccessAndExit()
            }
            return
        }

        if (!canDrawOverlays()) {
            val onGranted = {
                startPointer(
                    displayId,
                    autoStart,
                    profileName,
                    skipWaydroidDimensionsWarning = true,
                )
            }
            val requester = overlayPermissionRequester
            if (requester != null) requester(onGranted)
            else requestOverlayPermission(onGranted = onGranted)
            return
        }
        if (!autoStart) selectedProfileName = targetProfile
        TouchPointer.currentSelectedProfile = targetProfile
        if (canDrawOverlays()) {
            // A shell auto-start must not overwrite the profile the user chose in the app.
            if (!autoStart) profiles.setLastSelectedProfile(targetProfile)
            val intent = Intent(this, TouchPointer::class.java).apply {
                putExtra(EditorActivity.PROFILE_NAME, targetProfile)
                if (displayId != null) putExtra(TouchPointer.DISPLAY_ID, displayId)
            }
            val starter = pointerServiceStarter
            if (starter != null) {
                starter(intent)
            } else {
                isServiceBound = bindService(intent, connection, BIND_AUTO_CREATE)
                ContextCompat.startForegroundService(this, intent)
                if (!autoStart) requestNotificationPermission()
            }
        }
    }

    private fun requestOverlayPermission(
        onGranted: (() -> Unit)? = null,
        onComplete: ((Boolean) -> Unit)? = null,
    ) {
        if (Settings.canDrawOverlays(this)) {
            onGranted?.invoke()
            onComplete?.invoke(true)
            return
        }

        val mainHandler = Handler(Looper.getMainLooper())
        val requestCompleted = AtomicBoolean(false)
        lateinit var timeout: Runnable
        fun completeRequest() {
            if (!requestCompleted.compareAndSet(false, true)) return
            mainHandler.removeCallbacks(timeout)
            if (isFinishing || isDestroyed) return
            val hasOverlayPermission = Settings.canDrawOverlays(this)
            if (hasOverlayPermission) onGranted?.invoke()
            else checkOverlayPermission(this)
            onComplete?.invoke(hasOverlayPermission)
        }
        timeout = Runnable { completeRequest() }
        mainHandler.postDelayed(timeout, OVERLAY_PERMISSION_REQUEST_TIMEOUT_MILLIS)

        try {
            RemoteServiceHelper.getInstance(this) { service ->
                if (!requestCompleted.get()) {
                    if (service == null) {
                        mainHandler.post { completeRequest() }
                    } else {
                        Thread({
                            val granted = runCatching { service.grantOverlayPermission() }
                                .onFailure { Log.w("xtmapper-permission", "Privileged overlay grant failed", it) }
                                .getOrDefault(false)
                            if (!granted) Log.i("xtmapper-permission", "Checking current overlay access after privileged grant failure")
                            mainHandler.post { completeRequest() }
                        }, "overlay-permission-grant").start()
                    }
                }
            }
        } catch (e: RuntimeException) {
            Log.w("xtmapper-permission", "Unable to bind a privileged overlay service", e)
            mainHandler.post { completeRequest() }
        }
    }

    override fun onResume() {
        super.onResume()
        logsRevision.intValue++
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            android.os.Environment.isExternalStorageManager()
        ) {
            XtLogger.enableFileLoggingAsync {
                runOnUiThread {
                    if (!isDestroyed && !isFinishing) {
                        logsRevision.intValue++
                    }
                }
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) showWaydroidCaptureFocusNotice()
    }

    private fun showWaydroidCaptureFocusNotice() {
        if (!hasWindowFocus() || isFinishing || isDestroyed ||
            !TouchPointer.waydroidCaptureFocusNoticePending
        ) return
        TouchPointer.waydroidCaptureFocusNoticePending = false
        showAlertDialog(R.string.waydroid_capture_focus_lost, R.string.waydroid_capture_focus_lost_message, null, R.string.ok)
    }

    fun stopPointer() {
        TouchPointer.activeInstance?.stopKeymapper()
        unbindTouchPointer()
        val intent = Intent(this, TouchPointer::class.java).apply {
            action = TouchPointer.ACTION_STOP
        }
        stopService(intent)
    }

    private fun unbindTouchPointer() {
        pointerOverlay?.activityCallback = null
        pointerOverlay = null
        if (isServiceBound) {
            unbindService(connection)
            isServiceBound = false
        }
    }

    private fun startEditor() {
        if (selectedProfileName == null) {
            showAlertDialog(R.string.no_profile_selected, R.string.select_profile_from_below, null, R.string.ok)
        } else {
            val intent = Intent(this, EditorActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .addFlags(Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
            intent.putExtra(EditorActivity.PROFILE_NAME, selectedProfileName)
            startActivity(intent)
        }
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (checkSelfPermission(POST_NOTIFICATIONS) != PERMISSION_GRANTED)
                requestPermissions(arrayOf(POST_NOTIFICATIONS), 0)
        }
    }

    fun alertRootAccessNotFound() {
        showAlertDialog(R.string.root_not_found_title, R.string.root_not_found_message, { _, _ ->
            val launchIntent = packageManager.getLaunchIntentForPackage("me.weishu.kernelsu")
            if (launchIntent != null) {
                startActivity(launchIntent)
                System.exit(0)
            }
        }, R.string.ok)
    }

    fun alertRootAccessAndExit() {
        showAlertDialog(R.string.root_no_privileges_title, R.string.root_no_privileges_message, { _, _ ->
            finishAffinity()
            System.exit(0)
        }, R.string.ok)
    }

    private fun alertShizukuNotAuthorized() {
        if (!isShizukuInstalled()) {
            alertShizukuNotInstalled()
            return
        }
        if (Shizuku.pingBinder()) Shizuku.requestPermission(0)
        showAlertDialog(R.string.shizuku_not_authorized_title, R.string.shizuku_not_authorized_message, { _, _ -> launchShizukuManager() }, R.string.ok)
    }

    private fun alertShizukuNotRunning() {
        if (!isShizukuInstalled()) {
            alertShizukuNotInstalled()
            return
        }
        showAlertDialog(R.string.shizuku_not_running_title, R.string.shizuku_not_running_message, { _, _ -> launchShizukuManager() }, R.string.start)
    }

    private fun alertShizukuNotInstalled() {
        showAlertDialog(R.string.shizuku_not_installed_title, R.string.shizuku_not_installed_message, null, R.string.ok)
    }

    fun isShizukuInstalled(): Boolean = try {
        packageManager.getPackageInfo("moe.shizuku.privileged.api", 0)
        true
    } catch (_: android.content.pm.PackageManager.NameNotFoundException) {
        false
    }

    private fun launchShizukuManager() {
        val launchIntent = packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")
        if (launchIntent != null) {
            startActivity(launchIntent)
        } else {
            alertShizukuNotInstalled()
        }
    }

    private fun showAlertDialog(@StringRes titleId: Int, @StringRes messageId: Int, listener: DialogInterface.OnClickListener?, @StringRes ok: Int) {
        val builder = MaterialAlertDialogBuilder(this)
            .setTitle(titleId)
            .setMessage(messageId)
            .setPositiveButton(ok, listener)
            .setNegativeButton(R.string.cancel, null)
        runOnUiThread {
            val dialog = builder.create()
            dialog.show()
            alertDialogShownListener?.invoke(dialog)
        }
    }

    fun isComposeServiceActive(): Boolean = TouchPointer.isRunning

    fun selectedProfileNameForCompose(): String? = selectedProfileName

    fun toggleServiceFromCompose() {
        if (isComposeServiceActive()) stopPointer() else startPointer()
    }

    fun fixPermissionFromCompose() {
        val config = KeymapConfig(this)
        if (config.isWaydroidMode && !RemoteServiceHelper.isWaydroidShellServiceReady) {
            showWaydroidCommand()
        } else if (config.isShizukuMode && !isShizukuInstalled()) {
            alertShizukuNotInstalled()
        } else if (config.isShizukuMode && (!Shizuku.pingBinder() || Shizuku.checkSelfPermission() != PERMISSION_GRANTED)) {
            if (Shizuku.pingBinder()) alertShizukuNotAuthorized()
            else alertShizukuNotRunning()
        } else if (!Settings.canDrawOverlays(this)) {
            requestOverlayPermission()
        }
    }

    fun chooseInputModeFromCompose(onChanged: () -> Unit) {
        val config = KeymapConfig(this)
        val modes = intArrayOf(KeymapConfig.MODE_ROOT, KeymapConfig.MODE_SHIZUKU, KeymapConfig.MODE_WAYDROID)
        val labels = modes.map { mode ->
            getString(if (mode == KeymapConfig.MODE_WAYDROID && Environment.isWaydroid) {
                R.string.input_mode_waydroid_detected
            } else {
                inputModeLabel(mode)
            })
        }.toTypedArray()
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.input_mode_title)
            .setSingleChoiceItems(labels, modes.indexOf(config.inputMode)) { dialog, index ->
                dialog.dismiss()
                selectInputMode(modes[index])
                onChanged()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    internal fun selectInputMode(nextMode: Int) {
        val config = KeymapConfig(this)
        if (config.inputMode == nextMode) {
            if (config.isWaydroidMode && !isWaydroidShellServiceReady()) {
                if (!warnWaydroidCustomDimensionsIfNeeded { showWaydroidCommand() }) showWaydroidCommand()
            }
            return
        }
        val wasActive = isComposeServiceActive()
        if (wasActive) stopPointer()
        pendingShellStartup = PendingShellStartup(null)
        verifiedShellBinder = null
        config.selectInputMode(nextMode)
        RemoteServiceHelper.useShizuku = config.useShizuku
        RemoteServiceHelper.prepareForBackendSwitch()
        val modeStr = getString(inputModeLabel(nextMode))
        Toast.makeText(this, getString(R.string.input_mode_changed, modeStr), Toast.LENGTH_SHORT).show()
        if (config.isWaydroidMode) {
            if (!warnWaydroidCustomDimensionsIfNeeded { showWaydroidCommand() }) showWaydroidCommand()
            return
        }
        if (config.isShizukuMode) {
            if (!isShizukuInstalled()) alertShizukuNotInstalled()
            else if (!Shizuku.pingBinder()) alertShizukuNotRunning()
            else if (Shizuku.checkSelfPermission() != PERMISSION_GRANTED) alertShizukuNotAuthorized()
        }
        if (wasActive) startPointer()
    }

    internal fun warnWaydroidCustomDimensionsIfNeeded(onContinue: () -> Unit): Boolean {
        if (!hasWaydroidCustomDimensions()) return false
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.waydroid_custom_dimensions_title)
            .setMessage(R.string.waydroid_custom_dimensions_message)
            .setPositiveButton(R.string.waydroid_custom_dimensions_continue) { _, _ -> onContinue() }
            .setNegativeButton(R.string.waydroid_custom_dimensions_dismiss, null)
            .show()
        alertDialogShownListener?.invoke(dialog)
        return true
    }

    private fun showWaydroidCommand() {
        val command = try {
            Server.prepareWaydroidCommand(this)
        } catch (e: IOException) {
            XtLogger.error("MainActivity", "Failed to prepare the Waydroid launcher", e)
            showAlertDialog(R.string.input_mode_waydroid, R.string.waydroid_script_error, null, R.string.ok)
            return
        }
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.input_mode_waydroid)
            .setMessage(getString(R.string.waydroid_start_command, command))
            .setPositiveButton(R.string.waydroid_copy_command) { _, _ ->
                getSystemService(ClipboardManager::class.java)
                    .setPrimaryClip(ClipData.newPlainText(getString(R.string.input_mode_waydroid), command))
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
        alertDialogShownListener?.invoke(dialog)
    }

    private fun showWaydroidCaptureUnavailable() {
        Toast.makeText(this, R.string.waydroid_capture_unavailable, Toast.LENGTH_LONG).show()
    }

    private fun offerWaydroidProfileMigration(config: KeymapConfig, profileName: String): Boolean {
        if (!config.isWaydroidMode) return false
        val profile = KeymapProfiles(this).getProfile(profileName, false)
        if (profile.disabled || profile.isNativeWaylandReady()) return false
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.waydroid_profile_copy_title)
            .setMessage(R.string.waydroid_profile_migration_required)
            .setPositiveButton(R.string.waydroid_profile_rebind) { _, _ ->
                ProfileMigrationDialog.show(this, profileName) { copy ->
                    onProfileSelected(copy)
                    profileListRevision.intValue++
                    if (isServiceBound) pointerOverlay?.launchProfile(copy) else startPointer()
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
        return true
    }

    fun testInputFromCompose() {
        val config = KeymapConfig(this)
        if (config.isWaydroidMode) {
            if (!RemoteServiceHelper.isWaydroidShellServiceReady) {
                showWaydroidCommand()
                return
            }
            if (!RemoteServiceHelper.isWaydroidShellCaptureEnabled) {
                showWaydroidCaptureUnavailable()
                return
            }
        }
        if (config.isShizukuMode) {
            when {
                !isShizukuInstalled() -> {
                    alertShizukuNotInstalled()
                    return
                }
                !Shizuku.pingBinder() -> {
                    alertShizukuNotRunning()
                    return
                }
                Shizuku.checkSelfPermission() != PERMISSION_GRANTED -> {
                    alertShizukuNotAuthorized()
                    return
                }
            }
        } else if (config.isRootMode && Shell.isAppGrantedRoot() == false &&
            !RemoteServiceHelper.hasLiveShellService() &&
            !RemoteServiceHelper.isShellServiceAuthenticationPending()
        ) {
            Toast.makeText(this, R.string.test_input_root_unavailable, Toast.LENGTH_LONG).show()
            return
        }

        if (!isComposeServiceActive()) {
            Toast.makeText(this, R.string.test_input_service_inactive, Toast.LENGTH_LONG).show()
            return
        }
        val modeName = getString(inputModeLabel(config.inputMode))
        Toast.makeText(this, getString(R.string.test_input_ready, modeName), Toast.LENGTH_SHORT).show()
    }

    fun selectProfileFromCompose(profileName: String) {
        onProfileSelected(profileName)
    }

    fun activateSelectedProfileFromCompose() {
        activateSelectedProfile()
    }

    fun startEditorFromCompose() {
        startEditor()
    }

    fun renameProfileFromCompose(profileName: String, onComplete: Runnable?) {
        val context: Context = this
        val field = TextFieldBinding.inflate(layoutInflater)
        field.root.hint = getString(R.string.profile_name)
        field.editText.setText(profileName)

        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.dialog_alert_add_profile)
            .setView(field.root)
            .setPositiveButton(R.string.ok) { _, _ ->
                val renamed = field.editText.text.toString()
                val profiles = KeymapProfiles(context)
                val renameAccepted = profiles.renameProfile(profileName, renamed)
                if (renameAccepted && selectedProfileName == profileName) {
                    selectedProfileName = renamed
                    TouchPointer.currentSelectedProfile = renamed
                }
                if (onComplete != null) runOnUiThread(onComplete)
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    fun changeProfileAppFromCompose(profileName: String, onComplete: Runnable?) {
        val context: Context = this
        val builder = MaterialAlertDialogBuilder(context)
        ProfilesApps.asyncLoadAppsAndThen(
            context,
            builder,
            DialogWindowMode.ACTIVITY
        ) { p, adapter, loadingDialog ->
            p.binding.appsGrid.adapter = adapter
            loadingDialog.dismiss()

            val dialog = builder.setView(p.appsView).show()
            p.setListener { packageName ->
                KeymapProfiles(context).setProfilePackageName(profileName, packageName)
                p.onDestroyView()
                dialog.dismiss()
                if (onComplete != null) runOnUiThread(onComplete)
            }
        }
    }

    fun deleteProfileFromCompose(profileName: String?) {
        val profiles = KeymapProfiles(this)
        profiles.deleteProfile(profileName)
        if (profileName != null && profileName == selectedProfileName) {
            selectedProfileName = profiles.getLastSelectedProfile()
            TouchPointer.currentSelectedProfile = selectedProfileName
        }
    }

    fun stopPointerFromCompose() {
        stopPointer()
    }

    fun openHelpFromCompose() {
        startActivity(Intent(this, InfoActivity::class.java))
    }

    fun createNewProfileFromCompose(onComplete: Runnable?) {
        ProfileSelector.createNewProfile(this) { profileName ->
            selectedProfileName = profileName
            val profiles = KeymapProfiles(this)
            profiles.setLastSelectedProfile(profileName)
            TouchPointer.currentSelectedProfile = profileName
            if (onComplete != null) runOnUiThread(onComplete)
        }
    }

    fun openExportImportFromCompose() {
        startActivity(Intent(this, ImportExportActivity::class.java))
    }

    fun toggleOverlayFromCompose() {
        if (!Settings.canDrawOverlays(this)) requestOverlayPermission()
    }

    fun openSettingsFromCompose() {
        launchSettings()
    }

    fun openLogsFromCompose() {
        val supported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
        val needsAccess = supported && !android.os.Environment.isExternalStorageManager()
        val message = when {
            !supported -> R.string.logs_unsupported
            needsAccess -> R.string.logs_access_needed
            XtLogger.isFileSinkAvailable -> R.string.logs_active
            else -> R.string.logs_unavailable
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.logs)
            .setMessage(getString(message) + "\n\n" + XtLogger.canonicalDirectory().absolutePath)
            .setNegativeButton(R.string.ok, null)
            .apply {
                if (needsAccess) setPositiveButton(R.string.logs_grant_access) { _, _ ->
                    openLogAccessSettings()
                }
            }
            .show()
    }

    internal fun openLogAccessSettings() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        val intents = listOf(
            Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, "package:$packageName".toUri()),
            Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION),
        )
        for (intent in intents) {
            try {
                startActivity(intent)
                return
            } catch (_: ActivityNotFoundException) {
                // Some OEMs only expose the general All-files access page.
            } catch (_: SecurityException) {
                // Try the general page if the app-specific page is restricted.
            }
        }
        Toast.makeText(this, R.string.logs_settings_unavailable, Toast.LENGTH_LONG).show()
    }

    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        val isTextInputFocused = currentFocus?.onCheckIsTextEditor() == true
        val action = xtr.keymapper.ui.navigation.resolveAndroidKeyEventShortcut(
            event = event,
            isTextInputFocused = isTextInputFocused,
        )
        if (action != null && shortcutActionHandler?.invoke(action) == true) {
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onProvideKeyboardShortcuts(
        data: MutableList<android.view.KeyboardShortcutGroup>?,
        menu: android.view.Menu?,
        deviceId: Int,
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && data != null) {
            data.addAll(xtr.keymapper.ui.navigation.buildKeyboardShortcutGroups(this))
        }
        super.onProvideKeyboardShortcuts(data, menu, deviceId)
    }

    override fun onDestroy() {
        super.onDestroy()
        unbindTouchPointer()
    }

    fun onProfileSelected(profileName: String) {
        selectedProfileName = profileName
        val profiles = KeymapProfiles(this)
        profiles.setLastSelectedProfile(profileName)
        TouchPointer.currentSelectedProfile = profileName
        val p = profiles.getProfile(profileName, false)
        if (!p.packageName.isNullOrEmpty()) {
            profiles.setDesignatedProfileForApp(p.packageName, profileName)
        }
    }

    private val mCallback = object : TouchPointer.MainActivityCallback {
        override fun updateCmdView1(line: String?) {
            runOnUiThread { Toast.makeText(this@MainActivity, line, Toast.LENGTH_SHORT).show() }
        }

        override fun stopPointer() {
            this@MainActivity.stopPointer()
        }

        override fun showWaydroidCaptureFocusNotice() {
            this@MainActivity.showWaydroidCaptureFocusNotice()
        }
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(className: ComponentName, service: IBinder) {
            isServiceBound = true
            val binder = service as TouchPointer.TouchPointerBinder
            pointerOverlay = binder.service.apply {
                activityCallback = this@MainActivity.mCallback
            }
        }

        override fun onServiceDisconnected(arg0: ComponentName) {
            isServiceBound = false
        }
    }
}

@StringRes
internal fun inputModeLabel(mode: Int): Int = when (mode) {
    KeymapConfig.MODE_WAYDROID -> R.string.input_mode_waydroid
    KeymapConfig.MODE_SHIZUKU -> R.string.input_mode_shizuku
    else -> R.string.input_mode_root
}


class ServerCrashDialogFragment : DialogFragment() {
    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val message = requireArguments().getString(ARG_MESSAGE).orEmpty()
        return MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.unverified_diagnostic_title)
            .setMessage(message)
            .setPositiveButton(R.string.ok) { _, _ -> notifyDismissed() }
            .create()
    }

    override fun onCancel(dialog: DialogInterface) {
        super.onCancel(dialog)
        notifyDismissed()
    }

    private fun notifyDismissed() {
        parentFragmentManager.setFragmentResult(
            DISMISSED_REQUEST,
            Bundle.EMPTY
        )
    }

    companion object {
        private const val ARG_MESSAGE = "message"
        private const val DISMISSED_REQUEST = "server_crash_dismissed"

        fun newInstance(message: String): ServerCrashDialogFragment =
            ServerCrashDialogFragment().apply {
                arguments = Bundle().apply { putString(ARG_MESSAGE, message) }
            }
    }
}
