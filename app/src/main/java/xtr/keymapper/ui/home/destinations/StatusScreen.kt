package xtr.keymapper.ui.home.destinations

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import xtr.keymapper.R
import xtr.keymapper.activity.inputModeLabel
import xtr.keymapper.ui.home.AppState
import xtr.keymapper.ui.home.GlobalStatusToggle
import xtr.keymapper.ui.home.KeymapperTheme
import xtr.keymapper.ui.navigation.ServiceStatusPill
import xtr.keymapper.ui.navigation.XtTooltip

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun StatusScreen(
    state: AppState,
    onToggleService: () -> Unit,
    onToggleInputMode: () -> Unit,
    onFixPermission: () -> Unit,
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
                        text = stringResource(R.string.status_title),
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
                            isServiceActive = state.isServiceActive,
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
                GlobalStatusToggle(
                    state = state,
                    onToggleService = onToggleService,
                    onToggleInputMode = onToggleInputMode,
                    onFixPermission = onFixPermission,
                )

                QuickSummaryCard(state = state)
            }
        }
    }
}

@Composable
private fun QuickSummaryCard(
    state: AppState,
    modifier: Modifier = Modifier,
) {
    val connectedCount = state.connectedDevices.count { it.isConnected }
    val connectedSummary = if (connectedCount == 0) {
        stringResource(R.string.connected_hardware_summary_none)
    } else {
        stringResource(R.string.connected_hardware_summary_count, connectedCount)
    }
    val overlayValue = stringResource(
        if (state.hasOverlayPermission) R.string.status_permission_granted
        else R.string.status_permission_required
    )
    val overlayColor = if (state.hasOverlayPermission) KeymapperTheme.Success else KeymapperTheme.Warning
    val virtualDesktopValue = stringResource(
        when {
            !state.isVirtualDesktopSupported -> R.string.virtual_desktop_status_unavailable
            state.useVirtualDesktop -> R.string.virtual_desktop_status_enabled
            else -> R.string.virtual_desktop_status_disabled
        }
    )
    val virtualDesktopColor = when {
        !state.isVirtualDesktopSupported -> KeymapperTheme.Warning
        state.useVirtualDesktop -> KeymapperTheme.Success
        else -> KeymapperTheme.TextSecondary
    }

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = KeymapperTheme.Surface),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.status_quick_summary),
                color = KeymapperTheme.TextPrimary,
                fontSize = 16.sp,
                lineHeight = 22.sp,
                fontWeight = FontWeight.SemiBold,
            )

            SummaryRow(
                label = stringResource(R.string.status_input_mode_label),
                value = stringResource(inputModeLabel(state.inputMode)),
                valueColor = KeymapperTheme.TextPrimary,
            )

            HorizontalDivider(color = KeymapperTheme.Border.copy(alpha = 0.6f))

            SummaryRow(
                label = stringResource(R.string.status_overlay_permission),
                value = overlayValue,
                valueColor = overlayColor,
            )

            HorizontalDivider(color = KeymapperTheme.Border.copy(alpha = 0.6f))

            SummaryRow(
                label = stringResource(R.string.connected_hardware_title),
                value = connectedSummary,
                valueColor = if (connectedCount > 0) KeymapperTheme.Success else KeymapperTheme.TextSecondary,
            )

            HorizontalDivider(color = KeymapperTheme.Border.copy(alpha = 0.6f))

            SummaryRow(
                label = stringResource(R.string.virtual_desktop_title),
                value = virtualDesktopValue,
                valueColor = virtualDesktopColor,
            )
        }
    }
}

@Composable
private fun SummaryRow(
    label: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            color = KeymapperTheme.TextSecondary,
            fontSize = 14.sp,
            lineHeight = 20.sp,
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp),
        )
        Text(
            text = value,
            color = valueColor,
            fontSize = 14.sp,
            lineHeight = 20.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
