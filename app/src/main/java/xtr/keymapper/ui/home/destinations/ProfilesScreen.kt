package xtr.keymapper.ui.home.destinations

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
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
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import xtr.keymapper.R
import xtr.keymapper.ui.home.AddProfileFAB
import xtr.keymapper.ui.home.EmptyProfilesState
import xtr.keymapper.ui.home.GameProfile
import xtr.keymapper.ui.home.KeymapperTheme
import xtr.keymapper.ui.home.ProfileCard
import xtr.keymapper.ui.navigation.ServiceStatusPill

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
    val gridState = rememberLazyGridState()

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
                        xtr.keymapper.ui.navigation.XtTooltip(text = stringResource(R.string.nav_open_menu)) {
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
        if (profiles.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center,
            ) {
                EmptyProfilesState()
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 180.dp),
                state = gridState,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 16.dp,
                    bottom = 88.dp,
                ),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(
                    items = profiles,
                    key = { it.id },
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
                        onHelp = onHelp,
                    )
                }
            }
        }
    }
}
