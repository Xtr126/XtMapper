package xtr.keymapper.ui.home.destinations

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.window.core.layout.WindowSizeClass
import xtr.keymapper.R
import xtr.keymapper.ui.home.AddProfileFAB
import xtr.keymapper.ui.home.EmptyProfileDetailPlaceholder
import xtr.keymapper.ui.home.EmptyProfilesState
import xtr.keymapper.ui.home.GameProfile
import xtr.keymapper.ui.home.KeymapperTheme
import xtr.keymapper.ui.home.ProfileDetailPane
import xtr.keymapper.ui.home.ProfileListItem
import xtr.keymapper.ui.navigation.AdaptiveNavigationPolicy
import xtr.keymapper.ui.navigation.ServiceStatusPill
import xtr.keymapper.ui.navigation.XtTooltip

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ProfilesScreen(
    profiles: List<GameProfile>,
    isServiceActive: Boolean,
    isOverlayChecked: Boolean,
    onSelectProfile: (GameProfile) -> Unit,
    onLaunchProfile: (GameProfile) -> Unit,
    onEditProfile: (GameProfile) -> Unit,
    onRenameProfile: (GameProfile) -> Unit,
    onChangeProfileApp: (GameProfile) -> Unit,
    onDeleteProfile: (GameProfile) -> Unit,
    onToggleProfileEnabled: (GameProfile) -> Unit,
    onStopService: () -> Unit,
    onHelp: () -> Unit,
    onToggleOverlay: () -> Unit,
    onAddProfile: () -> Unit,
    onOpenDrawer: (() -> Unit)? = null,
    onServiceStatusClick: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val scrollBehavior = TopAppBarDefaults.enterAlwaysScrollBehavior()
    val listState = rememberLazyListState()
    val windowSizeClass = currentWindowAdaptiveInfo().windowSizeClass
    val widthDp = when {
        windowSizeClass.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_EXPANDED_LOWER_BOUND) ->
            AdaptiveNavigationPolicy.EXPANDED_BREAKPOINT_DP
        windowSizeClass.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND) ->
            AdaptiveNavigationPolicy.MEDIUM_BREAKPOINT_DP
        else -> 0
    }
    val paneLayout = ProfilesListDetailPolicy.layoutForWidthDp(widthDp)

    var savedSelectedId by rememberSaveable { mutableStateOf<String?>(null) }
    var isCompactDetailOpen by rememberSaveable { mutableStateOf(false) }

    val resolvedSelectedId = ProfilesListDetailPolicy.resolveSelectedProfileId(
        profiles = profiles,
        savedSelectedId = savedSelectedId,
    )
    val selectedProfile = ProfilesListDetailPolicy.resolveSelectedProfile(
        profiles = profiles,
        savedSelectedId = savedSelectedId,
    )
    val compactPane = ProfilesListDetailPolicy.resolveCompactPane(
        profiles = profiles,
        isDetailOpen = isCompactDetailOpen,
        resolvedSelectedId = resolvedSelectedId,
    )

    LaunchedEffect(resolvedSelectedId) {
        if (savedSelectedId != resolvedSelectedId) {
            savedSelectedId = resolvedSelectedId
        }
        if (resolvedSelectedId == null) {
            isCompactDetailOpen = false
        }
    }

    val handleBackToList = ProfilesListDetailPolicy.shouldHandleBackToList(
        layout = paneLayout,
        compactPane = compactPane,
    )
    BackHandler(enabled = handleBackToList) {
        isCompactDetailOpen = false
    }

    val handleSelect: (GameProfile) -> Unit = { profile ->
        savedSelectedId = profile.id
        onSelectProfile(profile)
        if (paneLayout == ProfilesPaneLayout.COMPACT_SINGLE_PANE) {
            isCompactDetailOpen = true
        }
    }

    Scaffold(
        modifier = modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = KeymapperTheme.Background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.game_profiles_title),
                        fontSize = 18.sp,
                        lineHeight = 24.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    if (onOpenDrawer != null) {
                        XtTooltip(text = stringResource(R.string.nav_open_menu)) {
                            IconButton(onClick = onOpenDrawer) {
                                Icon(
                                    imageVector = Icons.Default.Menu,
                                    contentDescription = stringResource(R.string.nav_open_menu),
                                    tint = KeymapperTheme.TextPrimary,
                                )
                            }
                        }
                    }
                },
                actions = {
                    if (onOpenDrawer != null) {
                        ServiceStatusPill(
                            isServiceActive = isServiceActive,
                            modifier = Modifier.padding(end = 4.dp),
                            onClick = onServiceStatusClick,
                        )
                    }
                    Row(
                        modifier = Modifier.padding(end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.overlay),
                            color = KeymapperTheme.TextSecondary,
                            fontSize = 11.sp,
                            lineHeight = 14.sp,
                            maxLines = 1,
                            softWrap = false,
                        )
                        Switch(
                            checked = isOverlayChecked,
                            onCheckedChange = { onToggleOverlay() },
                            modifier = Modifier.scale(0.85f),
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = KeymapperTheme.Accent,
                                checkedTrackColor = KeymapperTheme.Accent.copy(alpha = 0.4f),
                                uncheckedThumbColor = KeymapperTheme.TextSecondary,
                                uncheckedTrackColor = KeymapperTheme.Border,
                            ),
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = KeymapperTheme.Surface,
                    scrolledContainerColor = KeymapperTheme.SurfaceElevated,
                    titleContentColor = KeymapperTheme.TextPrimary,
                ),
                scrollBehavior = scrollBehavior,
            )
        },
        floatingActionButton = {
            AddProfileFAB(onAddProfile = onAddProfile)
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            when (paneLayout) {
                ProfilesPaneLayout.TWO_PANE -> {
                    if (profiles.isEmpty()) {
                        EmptyProfileDetailPlaceholder(
                            hasProfiles = false,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        val listWeight = if (
                            widthDp >= AdaptiveNavigationPolicy.EXPANDED_BREAKPOINT_DP
                        ) {
                            0.38f
                        } else {
                            0.42f
                        }
                        Row(modifier = Modifier.fillMaxSize()) {
                            ProfilesListPane(
                                profiles = profiles,
                                selectedProfileId = resolvedSelectedId,
                                listState = listState,
                                onSelectProfile = handleSelect,
                                onLaunchProfile = onLaunchProfile,
                                modifier = Modifier
                                    .weight(listWeight)
                                    .fillMaxHeight(),
                            )
                            VerticalDivider(color = KeymapperTheme.Border)
                            Box(
                                modifier = Modifier
                                    .weight(1f - listWeight)
                                    .fillMaxHeight(),
                            ) {
                                if (selectedProfile != null) {
                                    ProfileDetailPane(
                                        profile = selectedProfile,
                                        isServiceActive = isServiceActive,
                                        showBackButton = false,
                                        onBack = {},
                                        onLaunch = { onLaunchProfile(selectedProfile) },
                                        onEdit = { onEditProfile(selectedProfile) },
                                        onRename = { onRenameProfile(selectedProfile) },
                                        onChangeApp = { onChangeProfileApp(selectedProfile) },
                                        onToggleEnabled = { onToggleProfileEnabled(selectedProfile) },
                                        onDelete = { onDeleteProfile(selectedProfile) },
                                        onStopService = onStopService,
                                        onHelp = onHelp,
                                    )
                                } else {
                                    EmptyProfileDetailPlaceholder(
                                        hasProfiles = profiles.isNotEmpty(),
                                    )
                                }
                            }
                        }
                    }
                }

                ProfilesPaneLayout.COMPACT_SINGLE_PANE -> {
                    if (profiles.isEmpty()) {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center,
                        ) {
                            EmptyProfilesState()
                        }
                    } else {
                        AnimatedContent(
                            targetState = compactPane,
                            transitionSpec = { fadeIn() togetherWith fadeOut() },
                            label = "profiles_compact_pane",
                        ) { pane ->
                            when (pane) {
                                ProfilesCompactPane.LIST -> {
                                    ProfilesListPane(
                                        profiles = profiles,
                                        selectedProfileId = resolvedSelectedId,
                                        listState = listState,
                                        onSelectProfile = handleSelect,
                                        onLaunchProfile = onLaunchProfile,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }

                                ProfilesCompactPane.DETAIL -> {
                                    val profile = selectedProfile
                                    if (profile != null) {
                                        ProfileDetailPane(
                                            profile = profile,
                                            isServiceActive = isServiceActive,
                                            showBackButton = true,
                                            onBack = { isCompactDetailOpen = false },
                                            onLaunch = { onLaunchProfile(profile) },
                                            onEdit = { onEditProfile(profile) },
                                            onRename = { onRenameProfile(profile) },
                                            onChangeApp = { onChangeProfileApp(profile) },
                                            onToggleEnabled = { onToggleProfileEnabled(profile) },
                                            onDelete = { onDeleteProfile(profile) },
                                            onStopService = onStopService,
                                            onHelp = onHelp,
                                        )
                                    } else {
                                        EmptyProfileDetailPlaceholder(
                                            hasProfiles = profiles.isNotEmpty(),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProfilesListPane(
    profiles: List<GameProfile>,
    selectedProfileId: String?,
    listState: LazyListState,
    onSelectProfile: (GameProfile) -> Unit,
    onLaunchProfile: (GameProfile) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        state = listState,
        modifier = modifier,
        contentPadding = PaddingValues(
            start = 12.dp,
            end = 12.dp,
            top = 12.dp,
            bottom = 88.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(
            items = profiles,
            key = { it.id },
        ) { profile ->
            ProfileListItem(
                profile = profile,
                isSelected = profile.id == selectedProfileId,
                onSelect = { onSelectProfile(profile) },
                onLaunch = { onLaunchProfile(profile) },
            )
        }
    }
}
