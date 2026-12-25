package xtr.keymapper.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(KeymapperTheme.Background),
            contentAlignment = Alignment.TopCenter,
        ) {
            val widthDp = maxWidth.value.toInt()
            val layoutMode = HomeLayoutPolicy.classifyWidth(widthDp)
            val columns = HomeLayoutPolicy.profileGridColumns(widthDp, layoutMode)
            val contentMaxWidth = HomeLayoutPolicy.contentMaxWidthDp(layoutMode)
            val defaultExpanded = HomeLayoutPolicy.defaultCardsExpanded(layoutMode)

            var virtualDesktopExpanded by rememberSaveable { mutableStateOf(defaultExpanded) }
            var hardwareExpanded by rememberSaveable { mutableStateOf(defaultExpanded) }

            val listState = rememberLazyListState()
            val gridState = rememberLazyGridState()

            val centeredWidthModifier = if (contentMaxWidth != null) {
                Modifier.widthIn(max = contentMaxWidth.dp).fillMaxWidth()
            } else {
                Modifier.fillMaxWidth()
            }

            Column(modifier = Modifier.fillMaxSize()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = KeymapperTheme.Background,
                    shadowElevation = 4.dp
                ) {
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        AppTopBarRow(
                            modifier = centeredWidthModifier,
                            onSettings = onSettings,
                            onHelp = onHelp,
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.TopCenter
                ) {
                    if (layoutMode == HomeLayoutMode.EXPANDED) {
                        Row(
                            modifier = centeredWidthModifier.fillMaxHeight(),
                            horizontalArrangement = Arrangement.spacedBy(HomeLayoutPolicy.EXPANDED_PANE_GAP_DP.dp)
                        ) {
                            LazyColumn(
                                state = listState,
                                modifier = Modifier
                                    .width(HomeLayoutPolicy.EXPANDED_LEFT_PANE_WIDTH_DP.dp)
                                    .fillMaxHeight(),
                                contentPadding = PaddingValues(
                                    start = HomeLayoutPolicy.HORIZONTAL_PADDING_DP.dp,
                                    top = 16.dp,
                                    bottom = HomeLayoutPolicy.FAB_BOTTOM_CLEARANCE_DP.dp
                                ),
                                verticalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                item(key = "global_status") {
                                    GlobalStatusToggle(
                                        state = state,
                                        onToggleService = onToggleService,
                                        onToggleInputMode = onToggleInputMode,
                                        onFixPermission = onFixPermission
                                    )
                                }

                                item(key = "virtual_desktop") {
                                    VirtualDesktopCard(
                                        useVirtualDesktop = state.useVirtualDesktop,
                                        isSupported = state.isVirtualDesktopSupported,
                                        expanded = virtualDesktopExpanded,
                                        onExpandedChange = { virtualDesktopExpanded = it },
                                        onToggleVirtualDesktop = onToggleVirtualDesktop,
                                        onOpenVirtualDesktop = onOpenVirtualDesktop,
                                    )
                                }

                                item(key = "hardware_status") {
                                    HardwareStatus(
                                        devices = state.connectedDevices,
                                        expanded = hardwareExpanded,
                                        onExpandedChange = { hardwareExpanded = it },
                                        onTestInput = onTestInput
                                    )
                                }

                                item(key = "logs") {
                                    TextButton(
                                        onClick = onLogs,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(stringResource(R.string.logs))
                                    }
                                }
                            }

                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .padding(top = 8.dp)
                            ) {
                                ProfilesHeaderRow(
                                    isOverlayChecked = state.hasOverlayPermission,
                                    onToggleOverlay = onToggleOverlay,
                                    showImportExport = true,
                                    onImportExport = onImportProfiles,
                                )

                                if (state.profiles.isEmpty()) {
                                    ProfilesEmptyState(
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxWidth()
                                            .padding(bottom = HomeLayoutPolicy.FAB_BOTTOM_CLEARANCE_DP.dp)
                                    )
                                } else {
                                    LazyVerticalGrid(
                                        columns = GridCells.Fixed(columns),
                                        state = gridState,
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxWidth(),
                                        contentPadding = PaddingValues(
                                            start = HomeLayoutPolicy.HORIZONTAL_PADDING_DP.dp,
                                            end = HomeLayoutPolicy.HORIZONTAL_PADDING_DP.dp,
                                            top = 8.dp,
                                            bottom = HomeLayoutPolicy.FAB_BOTTOM_CLEARANCE_DP.dp
                                        ),
                                        horizontalArrangement = Arrangement.spacedBy(
                                            HomeLayoutPolicy.GRID_ITEM_SPACING_DP.dp
                                        ),
                                        verticalArrangement = Arrangement.spacedBy(
                                            HomeLayoutPolicy.GRID_ITEM_SPACING_DP.dp
                                        )
                                    ) {
                                        items(
                                            items = state.profiles,
                                            key = { it.id }
                                        ) { profile ->
                                            ProfileCard(
                                                profile = profile,
                                                onClick = { onSelectProfile(profile) },
                                                onLaunch = { onLaunchProfile(profile) },
                                                onEdit = { onEditProfile(profile) },
                                                onRename = { onRenameProfile(profile) },
                                                onChangeApp = { onChangeProfileApp(profile) },
                                                onDelete = { onDeleteProfile(profile) },
                                                onToggleEnabled = { onToggleProfileEnabled(profile) },
                                                onStop = onStopService,
                                                onHelp = onHelp
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        LazyColumn(
                            state = listState,
                            modifier = centeredWidthModifier.fillMaxHeight(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            contentPadding = PaddingValues(
                                top = 16.dp,
                                bottom = HomeLayoutPolicy.FAB_BOTTOM_CLEARANCE_DP.dp
                            )
                        ) {
                            item(key = "global_status") {
                                GlobalStatusToggle(
                                    state = state,
                                    modifier = Modifier.padding(horizontal = HomeLayoutPolicy.HORIZONTAL_PADDING_DP.dp),
                                    onToggleService = onToggleService,
                                    onToggleInputMode = onToggleInputMode,
                                    onFixPermission = onFixPermission
                                )
                                Spacer(modifier = Modifier.height(16.dp))
                            }

                            item(key = "virtual_desktop") {
                                VirtualDesktopCard(
                                    useVirtualDesktop = state.useVirtualDesktop,
                                    isSupported = state.isVirtualDesktopSupported,
                                    modifier = Modifier.padding(horizontal = HomeLayoutPolicy.HORIZONTAL_PADDING_DP.dp),
                                    expanded = virtualDesktopExpanded,
                                    onExpandedChange = { virtualDesktopExpanded = it },
                                    onToggleVirtualDesktop = onToggleVirtualDesktop,
                                    onOpenVirtualDesktop = onOpenVirtualDesktop,
                                )
                                Spacer(modifier = Modifier.height(16.dp))
                            }

                            item(key = "hardware_status") {
                                HardwareStatus(
                                    devices = state.connectedDevices,
                                    modifier = Modifier.padding(horizontal = HomeLayoutPolicy.HORIZONTAL_PADDING_DP.dp),
                                    expanded = hardwareExpanded,
                                    onExpandedChange = { hardwareExpanded = it },
                                    onTestInput = onTestInput
                                )
                                Spacer(modifier = Modifier.height(16.dp))
                            }

                            profileGrid(
                                profiles = state.profiles,
                                columns = columns,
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

                            item(key = "logs") {
                                Spacer(modifier = Modifier.height(8.dp))
                                TextButton(onClick = onLogs, modifier = Modifier.fillMaxWidth()) {
                                    Text(stringResource(R.string.logs))
                                }
                            }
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
