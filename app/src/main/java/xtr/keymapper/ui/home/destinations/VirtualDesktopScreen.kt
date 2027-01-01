package xtr.keymapper.ui.home.destinations

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import xtr.keymapper.R
import xtr.keymapper.ui.home.KeymapperTheme
import xtr.keymapper.ui.home.VirtualDesktopCard
import xtr.keymapper.ui.navigation.ServiceStatusPill

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun VirtualDesktopScreen(
    useVirtualDesktop: Boolean,
    isSupported: Boolean,
    isServiceActive: Boolean,
    onToggleVirtualDesktop: (Boolean) -> Unit,
    onOpenVirtualDesktop: () -> Unit,
    onOpenDrawer: (() -> Unit)? = null,
    onServiceStatusClick: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val scrollBehavior = TopAppBarDefaults.enterAlwaysScrollBehavior()

    Scaffold(
        modifier = modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = KeymapperTheme.Background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.virtual_desktop_title),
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
                            modifier = Modifier.padding(end = 12.dp),
                            onClick = onServiceStatusClick,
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
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 840.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                VirtualDesktopCard(
                    useVirtualDesktop = useVirtualDesktop,
                    isSupported = isSupported,
                    onToggleVirtualDesktop = onToggleVirtualDesktop,
                    onOpenVirtualDesktop = onOpenVirtualDesktop,
                )
            }
        }
    }
}
