package xtr.keymapper.ui.home

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import xtr.keymapper.R
import xtr.keymapper.TouchPointer
import xtr.keymapper.activity.MainActivity
import xtr.keymapper.keymap.KeymapConfig
import xtr.keymapper.keymap.KeymapProfiles
import xtr.keymapper.log.FileSystemLogStore
import xtr.keymapper.log.XtLogger
import xtr.keymapper.server.RemoteServiceHelper
import xtr.keymapper.ui.home.destinations.HardwareScreen
import xtr.keymapper.ui.home.destinations.HelpScreen
import xtr.keymapper.ui.home.destinations.ImportExportProfileItem
import xtr.keymapper.ui.home.destinations.ImportExportScreen
import xtr.keymapper.ui.home.destinations.LogsScreen
import xtr.keymapper.ui.home.destinations.LogsUiState
import xtr.keymapper.ui.home.destinations.ProfilesScreen
import xtr.keymapper.ui.home.destinations.SettingsScreen
import xtr.keymapper.ui.home.destinations.SettingsUiState
import xtr.keymapper.ui.home.destinations.StatusScreen
import xtr.keymapper.ui.home.destinations.VirtualDesktopScreen
import xtr.keymapper.ui.home.destinations.applyChangedTo
import xtr.keymapper.ui.home.destinations.buildProfilesZipBytes
import xtr.keymapper.ui.home.destinations.importProfilesFromZipUri
import xtr.keymapper.ui.home.destinations.loadLogsUiState
import xtr.keymapper.ui.home.destinations.toSettingsUiState
import xtr.keymapper.ui.home.destinations.writeZipBytesToUri
import xtr.keymapper.ui.navigation.AdaptiveNavShell
import xtr.keymapper.ui.navigation.XtDestination

// ============ MAIN APP COMPOSABLE ============

@Composable
internal fun KeymapperApp(
    state: AppState,
    initialDestination: XtDestination = XtDestination.Profiles,
    settingsState: SettingsUiState = SettingsUiState(),
    onSettingsStateChange: (SettingsUiState) -> Unit = {},
    onCommitSettingsState: (SettingsUiState) -> Unit = onSettingsStateChange,
    logsState: LogsUiState = LogsUiState(),
    onGrantLogsAccess: () -> Unit = {},
    onRefreshLogs: () -> Unit = {},
    onSelectLogFile: (xtr.keymapper.log.LogFileInfo) -> Unit = {},
    onDismissLogPreview: () -> Unit = {},
    onCopyLogFile: (xtr.keymapper.log.LogFileInfo) -> Unit = {},
    onShareLogFile: (xtr.keymapper.log.LogFileInfo) -> Unit = {},
    onCopyLogText: (String) -> Unit = {},
    onShareLogText: (String, String) -> Unit = { _, _ -> },
    onExportProfilesZip: (List<String>) -> ByteArray? = { null },
    onImportProfilesZip: (android.net.Uri) -> Int = { 0 },
    onWriteProfilesZip: (android.net.Uri, ByteArray) -> Boolean = { _, _ -> false },
    onProfilesChanged: () -> Unit = {},
    onOpenHelpExternal: (String) -> Unit = {},
    onToggleService: () -> Unit = {},
    onToggleInputMode: () -> Unit = {},
    onFixPermission: () -> Unit = {},
    onToggleVirtualDesktop: (Boolean) -> Unit = {},
    onOpenVirtualDesktop: () -> Unit = {},
    onTestInput: () -> Unit = {},
    onSelectProfile: (GameProfile) -> Unit = {},
    onLaunchProfile: (GameProfile) -> Unit = {},
    onEditProfile: (GameProfile) -> Unit = {},
    onRenameProfile: (GameProfile) -> Unit = {},
    onChangeProfileApp: (GameProfile) -> Unit = {},
    onDeleteProfile: (GameProfile) -> Unit = {},
    onToggleProfileEnabled: (GameProfile) -> Unit = {},
    onStopService: () -> Unit = {},
    onAddProfile: () -> Unit = {},
    onToggleOverlay: () -> Unit = {},
    onRegisterShortcutHandler: (((xtr.keymapper.ui.navigation.XtShortcutAction) -> Boolean)?) -> Unit = {},
) {
    KeymapperMaterialTheme {
        AdaptiveNavShell(
            isServiceActive = state.isServiceActive,
            initialDestination = initialDestination,
            onToggleServiceShortcut = onToggleService,
            onAddProfileShortcut = onAddProfile,
            onRegisterShortcutHandler = onRegisterShortcutHandler,
        ) { destination, onOpenDrawer, navigateTo ->
            val onStatusClick = { navigateTo(XtDestination.Status) }
            when (destination) {
                XtDestination.Status -> {
                    StatusScreen(
                        state = state,
                        onToggleService = onToggleService,
                        onToggleInputMode = onToggleInputMode,
                        onFixPermission = onFixPermission,
                        onOpenDrawer = onOpenDrawer,
                        onServiceStatusClick = onStatusClick,
                    )
                }

                XtDestination.Profiles -> {
                    ProfilesScreen(
                        profiles = state.profiles,
                        isServiceActive = state.isServiceActive,
                        isOverlayChecked = state.hasOverlayPermission,
                        onSelectProfile = onSelectProfile,
                        onLaunchProfile = onLaunchProfile,
                        onEditProfile = onEditProfile,
                        onRenameProfile = onRenameProfile,
                        onChangeProfileApp = onChangeProfileApp,
                        onDeleteProfile = onDeleteProfile,
                        onToggleProfileEnabled = onToggleProfileEnabled,
                        onStopService = onStopService,
                        onHelp = { navigateTo(XtDestination.Help) },
                        onToggleOverlay = onToggleOverlay,
                        onAddProfile = onAddProfile,
                        onOpenDrawer = onOpenDrawer,
                        onServiceStatusClick = onStatusClick,
                    )
                }

                XtDestination.VirtualDesktop -> {
                    VirtualDesktopScreen(
                        useVirtualDesktop = state.useVirtualDesktop,
                        isSupported = state.isVirtualDesktopSupported,
                        isServiceActive = state.isServiceActive,
                        onToggleVirtualDesktop = onToggleVirtualDesktop,
                        onOpenVirtualDesktop = onOpenVirtualDesktop,
                        onOpenDrawer = onOpenDrawer,
                        onServiceStatusClick = onStatusClick,
                    )
                }

                XtDestination.Hardware -> {
                    HardwareScreen(
                        devices = state.connectedDevices,
                        isServiceActive = state.isServiceActive,
                        onTestInput = onTestInput,
                        onOpenDrawer = onOpenDrawer,
                        onServiceStatusClick = onStatusClick,
                    )
                }

                XtDestination.ImportExport -> {
                    ImportExportScreen(
                        profiles = state.profiles.map {
                            ImportExportProfileItem(
                                name = it.id,
                                packageName = it.packageName,
                                keyCount = it.keyCount,
                            )
                        },
                        isServiceActive = state.isServiceActive,
                        onExportProfiles = onExportProfilesZip,
                        onImportZip = onImportProfilesZip,
                        onWriteZip = onWriteProfilesZip,
                        onProfilesChanged = onProfilesChanged,
                        onOpenDrawer = onOpenDrawer,
                        onServiceStatusClick = onStatusClick,
                    )
                }

                XtDestination.Logs -> {
                    LogsScreen(
                        state = logsState,
                        isServiceActive = state.isServiceActive,
                        onGrantAccess = onGrantLogsAccess,
                        onRefresh = onRefreshLogs,
                        onSelectFile = onSelectLogFile,
                        onDismissPreview = onDismissLogPreview,
                        onCopyFile = onCopyLogFile,
                        onShareFile = onShareLogFile,
                        onCopyText = onCopyLogText,
                        onShareText = onShareLogText,
                        onOpenDrawer = onOpenDrawer,
                        onServiceStatusClick = onStatusClick,
                    )
                }

                XtDestination.Settings -> {
                    SettingsScreen(
                        state = settingsState,
                        onStateChange = onSettingsStateChange,
                        onCommitState = onCommitSettingsState,
                        isRootMode = state.inputMode == KeymapConfig.MODE_ROOT,
                        isServiceActive = state.isServiceActive,
                        onOpenDrawer = onOpenDrawer,
                        onServiceStatusClick = onStatusClick,
                    )
                }

                XtDestination.Help -> {
                    HelpScreen(
                        docsUrl = stringResource(R.string.help_docs_url),
                        isServiceActive = state.isServiceActive,
                        onOpenExternal = onOpenHelpExternal,
                        onOpenDrawer = onOpenDrawer,
                        onServiceStatusClick = onStatusClick,
                    )
                }
            }
        }
    }
}

internal const val MAX_CLIPBOARD_LOG_CHARS = 100_000
private const val LOG_PREVIEW_MAX_LINES = 200

internal fun truncateForClipboard(
    text: String,
    maxChars: Int = MAX_CLIPBOARD_LOG_CHARS,
): Pair<String, Boolean> {
    if (text.length <= maxChars) return text to false
    return text.takeLast(maxChars) to true
}

// ============ REAL ACTIVITY HOST ============

internal fun commitSettingsChanges(
    context: Context,
    previous: SettingsUiState,
    updated: SettingsUiState,
    reloadKeymap: (Context) -> Unit = RemoteServiceHelper::reloadKeymap,
): SettingsUiState {
    val config = KeymapConfig(context)
    updated.applyChangedTo(previous, config)
    reloadKeymap(context)
    return config.toSettingsUiState()
}

@Composable
internal fun GameKeyMapperActivityContent(activity: MainActivity) {
    val state = remember(activity.profileListRevision.intValue) {
        mutableStateOf(createComposeState(activity))
    }
    var settingsState by remember {
        mutableStateOf(KeymapConfig(activity).toSettingsUiState())
    }
    var committedSettingsState by remember {
        mutableStateOf(settingsState)
    }
    var logsState by remember {
        mutableStateOf(loadLogsUiState())
    }

    fun refresh() {
        state.value = createComposeState(activity)
        val refreshedSettings = KeymapConfig(activity).toSettingsUiState()
        settingsState = refreshedSettings
        committedSettingsState = refreshedSettings
    }

    DisposableEffect(activity) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refresh()
            }
        }
        activity.lifecycle.addObserver(observer)
        onDispose {
            activity.lifecycle.removeObserver(observer)
        }
    }

    fun refreshLogs() {
        val updated = loadLogsUiState()
        val selectedName = logsState.selectedFileName
        logsState = if (selectedName != null && updated.files.any { it.name == selectedName }) {
            updated.copy(
                selectedFileName = selectedName,
                previewLines = logsState.previewLines,
            )
        } else {
            updated
        }
    }

    LaunchedEffect(activity.logsRevision.intValue) {
        refreshLogs()
    }

    fun commitSettings(updated: SettingsUiState) {
        val merged = commitSettingsChanges(
            context = activity,
            previous = committedSettingsState,
            updated = updated,
        )
        settingsState = merged
        committedSettingsState = merged
    }

    fun readLogTailLines(file: xtr.keymapper.log.LogFileInfo): List<String> = runCatching {
        FileSystemLogStore(XtLogger.canonicalDirectory()).readTail(file.name, LOG_PREVIEW_MAX_LINES)
    }.getOrDefault(emptyList())

    fun readLogContentForAction(file: xtr.keymapper.log.LogFileInfo): String =
        if (logsState.selectedFileName == file.name && logsState.previewLines.isNotEmpty()) {
            logsState.previewLines.joinToString("\n")
        } else {
            readLogTailLines(file).joinToString("\n")
        }

    val copiedToast = stringResource(R.string.logs_copied)
    val copiedTruncatedToast = stringResource(R.string.logs_copied_truncated)
    val copyFailedToast = stringResource(R.string.logs_copy_failed)
    val shareFailedToast = stringResource(R.string.logs_share_failed)

    fun copyLogText(text: String) {
        val (safeText, wasTruncated) = truncateForClipboard(text)
        val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        if (clipboard == null) {
            Toast.makeText(activity, copyFailedToast, Toast.LENGTH_SHORT).show()
            return
        }
        val copied = runCatching {
            clipboard.setPrimaryClip(ClipData.newPlainText("XtMapper Log", safeText))
        }.isSuccess
        val message = when {
            !copied -> copyFailedToast
            wasTruncated -> copiedTruncatedToast
            else -> copiedToast
        }
        Toast.makeText(activity, message, Toast.LENGTH_SHORT).show()
    }

    fun shareLogText(title: String, text: String) {
        val (safeText, _) = truncateForClipboard(text)
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, title)
            putExtra(Intent.EXTRA_TEXT, safeText)
        }
        runCatching {
            activity.startActivity(Intent.createChooser(shareIntent, title))
        }.onFailure {
            Toast.makeText(activity, shareFailedToast, Toast.LENGTH_SHORT).show()
        }
    }

    KeymapperApp(
        state = state.value.copy(
            isServiceActive = TouchPointer.isRunning,
            waydroidServiceReady = RemoteServiceHelper.isWaydroidShellServiceReady,
            waydroidCaptureEnabled = RemoteServiceHelper.isWaydroidShellCaptureEnabled,
        ),
        settingsState = settingsState,
        onSettingsStateChange = { settingsState = it },
        onCommitSettingsState = ::commitSettings,
        logsState = logsState,
        onGrantLogsAccess = {
            activity.openLogAccessSettings()
        },
        onRefreshLogs = {
            refreshLogs()
        },
        onSelectLogFile = { file ->
            logsState = logsState.copy(
                selectedFileName = file.name,
                previewLines = readLogTailLines(file),
            )
        },
        onDismissLogPreview = {
            logsState = logsState.copy(selectedFileName = null, previewLines = emptyList())
        },
        onCopyLogFile = { file ->
            copyLogText(readLogContentForAction(file))
        },
        onShareLogFile = { file ->
            shareLogText(file.name, readLogContentForAction(file))
        },
        onCopyLogText = ::copyLogText,
        onShareLogText = ::shareLogText,
        onExportProfilesZip = { names ->
            buildProfilesZipBytes(activity, names)
        },
        onImportProfilesZip = { uri ->
            importProfilesFromZipUri(activity, uri)
        },
        onWriteProfilesZip = { uri, bytes ->
            writeZipBytesToUri(activity, uri, bytes)
        },
        onProfilesChanged = {
            refresh()
        },
        onOpenHelpExternal = { url ->
            try {
                activity.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
            } catch (_: Exception) {
                // Ignore if no activity can handle the external help URL.
            }
        },
        onToggleService = {
            activity.toggleServiceFromCompose()
            refresh()
        },
        onToggleInputMode = {
            activity.chooseInputModeFromCompose { refresh() }
        },
        onFixPermission = {
            activity.fixPermissionFromCompose()
            refresh()
        },
        onToggleVirtualDesktop = { enabled ->
            activity.setUseVirtualDesktopFromCompose(enabled)
            refresh()
        },
        onOpenVirtualDesktop = {
            activity.openVirtualDesktopFromCompose()
        },
        onTestInput = {
            activity.testInputFromCompose()
        },
        onSelectProfile = {
            activity.selectProfileFromCompose(it.profileNameForActivity())
            refresh()
        },
        onLaunchProfile = {
            activity.selectProfileFromCompose(it.profileNameForActivity())
            activity.activateSelectedProfileFromCompose()
            refresh()
        },
        onEditProfile = {
            activity.selectProfileFromCompose(it.profileNameForActivity())
            activity.startEditorFromCompose()
            refresh()
        },
        onRenameProfile = {
            activity.renameProfileFromCompose(it.profileNameForActivity()) { refresh() }
        },
        onChangeProfileApp = {
            activity.changeProfileAppFromCompose(it.profileNameForActivity()) { refresh() }
        },
        onToggleProfileEnabled = {
            KeymapProfiles(activity).setProfileEnabled(it.id, !it.isEnabled)
            refresh()
        },
        onDeleteProfile = {
            activity.deleteProfileFromCompose(it.profileNameForActivity())
            refresh()
        },
        onStopService = {
            activity.stopPointerFromCompose()
            refresh()
        },
        onAddProfile = {
            activity.createNewProfileFromCompose { refresh() }
        },
        onToggleOverlay = {
            activity.toggleOverlayFromCompose()
            refresh()
        },
        onRegisterShortcutHandler = { handler ->
            activity.shortcutActionHandler = handler
        },
    )
}
