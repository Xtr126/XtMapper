package xtr.keymapper.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import xtr.keymapper.R
import xtr.keymapper.TouchPointer
import xtr.keymapper.activity.MainActivity
import xtr.keymapper.keymap.KeymapProfiles
import xtr.keymapper.server.RemoteServiceHelper

// ============ MAIN APP COMPOSABLE ============

@Composable
internal fun KeymapperApp(
    state: AppState,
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
    onHelp: () -> Unit = {},
    onAddProfile: () -> Unit = {},
    onExportProfiles: () -> Unit = {},
    onImportProfiles: () -> Unit = {},
    onToggleOverlay: () -> Unit = {},
    onSettings: () -> Unit = {},
    onLogs: () -> Unit = {},
) {
    KeymapperMaterialTheme {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(KeymapperTheme.Background),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(modifier = Modifier.widthIn(max = 500.dp).fillMaxHeight()) {

                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = KeymapperTheme.Background,
                    shadowElevation = 4.dp
                ) {
                    AppTopBarRow(
                        onSettings = onSettings,
                        onHelp = onHelp,
                    )
                }

                Box(
                    modifier = Modifier.fillMaxWidth()
                        .widthIn(max = 100.dp)
                        .weight(1f),
                    contentAlignment = Alignment.TopCenter
                ) {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        contentPadding = PaddingValues(vertical = 16.dp)
                    ) {
                        item {
                            Box(
                                modifier = Modifier.padding(horizontal = 16.dp)
                            ) {
                                GlobalStatusToggle(
                                    state = state,
                                    onToggleService = onToggleService,
                                    onToggleInputMode = onToggleInputMode,
                                    onFixPermission = onFixPermission
                                )
                            }

                            Spacer(modifier = Modifier.height(20.dp))

                            Box(
                                modifier = Modifier.padding(horizontal = 16.dp)
                            ) {
                                VirtualDesktopCard(
                                    useVirtualDesktop = state.useVirtualDesktop,
                                    isSupported = state.isVirtualDesktopSupported,
                                    onToggleVirtualDesktop = onToggleVirtualDesktop,
                                    onOpenVirtualDesktop = onOpenVirtualDesktop,
                                )
                            }

                            Spacer(modifier = Modifier.height(20.dp))

                            Box(
                                modifier = Modifier.padding(horizontal = 16.dp)
                            ) {
                                HardwareStatus(
                                    devices = state.connectedDevices,
                                    onTestInput = onTestInput
                                )
                            }

                            Spacer(modifier = Modifier.height(20.dp))
                        }

                        profileGrid(
                            profiles = state.profiles,
                            isOverlayChecked = state.hasOverlayPermission,
                            onSelectProfile = onSelectProfile,
                            onLaunchProfile = onLaunchProfile,
                            onEditProfile = onEditProfile,
                            onRenameProfile = onRenameProfile,
                            onChangeProfileApp = onChangeProfileApp,
                            onDeleteProfile = onDeleteProfile,
                            onToggleProfileEnabled = onToggleProfileEnabled,
                            onStopService = onStopService,
                            onHelp = onHelp,
                            onToggleOverlay = onToggleOverlay,
                            onExport = onExportProfiles,
                            onImport = onImportProfiles
                        )

                        item {
                            TextButton(onClick = onLogs, modifier = Modifier.fillMaxWidth()) {
                                Text(stringResource(R.string.logs))
                            }
                            Spacer(modifier = Modifier.height(60.dp))
                        }
                    }
                }
            }

            AddProfileFAB(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(16.dp),
                onAddProfile = onAddProfile
            )
        }
    }
}

// ============ REAL ACTIVITY HOST ============

@Composable
internal fun GameKeyMapperActivityContent(activity: MainActivity) {
    val state = remember(activity.profileListRevision.intValue) { mutableStateOf(createComposeState(activity)) }

    fun refresh() {
        state.value = createComposeState(activity)
    }

    KeymapperApp(
        state = state.value.copy(
            isServiceActive = TouchPointer.isRunning,
            waydroidServiceReady = RemoteServiceHelper.isWaydroidShellServiceReady,
            waydroidCaptureEnabled = RemoteServiceHelper.isWaydroidShellCaptureEnabled,
        ),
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
        onHelp = {
            activity.openHelpFromCompose()
        },
        onAddProfile = {
            activity.createNewProfileFromCompose { refresh() }
        },
        onExportProfiles = {
            activity.openExportImportFromCompose()
        },
        onImportProfiles = {
            activity.openExportImportFromCompose()
        },
        onToggleOverlay = {
            activity.toggleOverlayFromCompose()
            refresh()
        },
        onSettings = {
            activity.openSettingsFromCompose()
        },
        onLogs = { activity.openLogsFromCompose() },
    )
}
