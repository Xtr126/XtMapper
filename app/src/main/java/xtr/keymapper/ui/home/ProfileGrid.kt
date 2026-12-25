package xtr.keymapper.ui.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Gamepad
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import xtr.keymapper.R

// ============ SECTION 3: PROFILE GRID ============

@Composable
internal fun ProfilesHeaderRow(
    isOverlayChecked: Boolean,
    onToggleOverlay: () -> Unit,
    modifier: Modifier = Modifier,
    showImportExport: Boolean = false,
    onImportExport: () -> Unit = {},
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = stringResource(R.string.game_profiles_title),
            color = KeymapperTheme.TextPrimary,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )

        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (showImportExport) {
                Button(
                    onClick = onImportExport,
                    modifier = Modifier.height(34.dp),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = KeymapperTheme.Accent.copy(alpha = 0.2f)
                    ),
                    border = BorderStroke(1.dp, KeymapperTheme.Accent.copy(alpha = 0.5f))
                ) {
                    Icon(
                        imageVector = Icons.Default.Sync,
                        contentDescription = null,
                        tint = KeymapperTheme.Accent,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.import_export),
                        color = KeymapperTheme.Accent,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.overlay),
                    color = KeymapperTheme.TextSecondary,
                    fontSize = 12.sp
                )
                Switch(
                    checked = isOverlayChecked,
                    onCheckedChange = { onToggleOverlay() },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = KeymapperTheme.Accent,
                        checkedTrackColor = KeymapperTheme.Accent.copy(alpha = 0.4f),
                        uncheckedThumbColor = KeymapperTheme.TextSecondary,
                        uncheckedTrackColor = KeymapperTheme.Border
                    )
                )
            }
        }
    }
}

@Composable
internal fun ProfilesEmptyState(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 32.dp, vertical = 48.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                imageVector = Icons.Default.Gamepad,
                contentDescription = null,
                tint = KeymapperTheme.TextSecondary,
                modifier = Modifier.size(48.dp)
            )
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = stringResource(R.string.no_profiles_yet),
                color = KeymapperTheme.TextPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = stringResource(R.string.no_profiles_hint),
                color = KeymapperTheme.TextSecondary,
                fontSize = 12.sp
            )
        }
    }
}

@Composable
internal fun ImportExportButton(
    onImport: () -> Unit,
    modifier: Modifier = Modifier
) {
    Button(
        onClick = onImport,
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = KeymapperTheme.Accent.copy(alpha = 0.2f)
        ),
        border = BorderStroke(1.dp, KeymapperTheme.Accent.copy(alpha = 0.5f))
    ) {
        Icon(
            imageVector = Icons.Default.Sync,
            contentDescription = null,
            tint = KeymapperTheme.Accent,
            modifier = Modifier.size(20.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = stringResource(R.string.import_export),
            color = KeymapperTheme.Accent,
            fontWeight = FontWeight.Medium
        )
    }
}

internal fun LazyListScope.profileGrid(
    profiles: List<GameProfile>,
    columns: Int = 2,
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
    onExport: () -> Unit,
    onImport: () -> Unit
) {
    val safeColumns = columns.coerceAtLeast(1)

    item {
        ProfilesHeaderRow(
            isOverlayChecked = isOverlayChecked,
            onToggleOverlay = onToggleOverlay,
        )
        Spacer(modifier = Modifier.height(4.dp))
    }

    if (profiles.isEmpty()) {
        item {
            ProfilesEmptyState()
        }
    }

    val chunkedProfiles = profiles.chunked(safeColumns)
    items(chunkedProfiles.size) { rowIndex ->
        val rowItems = chunkedProfiles[rowIndex]

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(HomeLayoutPolicy.GRID_ITEM_SPACING_DP.dp)
        ) {
            for (columnIndex in 0 until safeColumns) {
                val profile = rowItems.getOrNull(columnIndex)
                if (profile != null) {
                    Box(modifier = Modifier.weight(1f)) {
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
                } else {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }

    item {
        Spacer(modifier = Modifier.height(8.dp))
        ImportExportButton(
            onImport = onImport,
            modifier = Modifier.padding(horizontal = 16.dp)
        )
    }
}

@Composable
internal fun ProfileCard(
    profile: GameProfile,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onLaunch: () -> Unit,
    onEdit: () -> Unit,
    onRename: () -> Unit,
    onChangeApp: () -> Unit,
    onDelete: () -> Unit,
    onToggleEnabled: () -> Unit,
    onStop: () -> Unit,
    onHelp: () -> Unit
) {
    var showMenu by remember { mutableStateOf(false) }

    val cardContainerColor = if (profile.isActive) {
        KeymapperTheme.StopHighlight.copy(alpha = 0.16f).compositeOver(KeymapperTheme.Surface)
    } else {
        KeymapperTheme.Card
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 216.dp)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = cardContainerColor),
        border = if (profile.isActive) {
            BorderStroke(1.dp, KeymapperTheme.StopHighlight.copy(alpha = 0.55f))
        } else {
            null
        },
        elevation = CardDefaults.cardElevation(
            defaultElevation = if (profile.isActive) 4.dp else 2.dp
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 14.dp, bottom = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (profile.isActive) KeymapperTheme.StopHighlight.copy(alpha = 0.28f)
                else KeymapperTheme.Border.copy(alpha = 0.3f),
                modifier = Modifier.size(52.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    val drawable = profile.icon
                    if (drawable != null) {
                        val bitmap = remember(profile.id) {
                            drawable.toBitmap().asImageBitmap()
                        }
                        Image(
                            bitmap = bitmap,
                            contentDescription = profile.appName,
                            modifier = Modifier
                                .size(38.dp)
                                .padding(2.dp)
                        )
                    } else {
                        Icon(
                            imageVector = profile.fallbackIcon ?: Icons.Default.Gamepad,
                            contentDescription = profile.appName,
                            tint = if (profile.isActive) KeymapperTheme.StopHighlight
                            else KeymapperTheme.TextSecondary,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Text(
                text = profile.appName,
                color = KeymapperTheme.TextPrimary,
                fontSize = 13.sp,
                lineHeight = 17.sp,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .heightIn(min = 34.dp)
                    .padding(horizontal = 8.dp)
            )

            Spacer(modifier = Modifier.height(4.dp))

            Text(
                text = "${profile.keyCount} keys mapped",
                color = KeymapperTheme.TextSecondary,
                fontSize = 11.sp,
                lineHeight = 15.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 8.dp)
            )

            Box(
                modifier = Modifier.height(16.dp),
                contentAlignment = Alignment.Center
            ) {
                profile.lastUsed?.let {
                    Text(
                        text = "Last used: $it",
                        color = KeymapperTheme.TextSecondary.copy(alpha = 0.7f),
                        fontSize = 10.sp,
                        lineHeight = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 8.dp)
                    )
                }
            }

            Box(
                modifier = Modifier
                    .padding(top = 4.dp)
                    .height(22.dp),
                contentAlignment = Alignment.Center
            ) {
                if (!profile.isEnabled) {
                    Text(
                        text = stringResource(R.string.profile_disabled_label),
                        color = KeymapperTheme.Warning,
                        fontSize = 11.sp,
                        lineHeight = 14.sp,
                        fontWeight = FontWeight.Medium
                    )
                } else if (profile.isActive) {
                    Box(
                        modifier = Modifier
                            .background(
                                KeymapperTheme.StopHighlight,
                                RoundedCornerShape(6.dp)
                            )
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "SELECTED",
                            color = Color.White,
                            fontSize = 10.sp,
                            lineHeight = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                IconButton(onClick = onLaunch) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = "Launch",
                        tint = KeymapperTheme.Success,
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(onClick = { showMenu = true }) {
                    Icon(
                        imageVector = Icons.Default.MoreVert,
                        contentDescription = "Menu",
                        tint = KeymapperTheme.TextSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }

    DropdownMenu(
        expanded = showMenu,
        onDismissRequest = { showMenu = false }
    ) {
        ProfileMenuItem(
            stringResource(if (profile.isEnabled) R.string.disable_profile else R.string.enable_profile),
            if (profile.isEnabled) Icons.Default.Block else Icons.Default.CheckCircle,
            onToggleEnabled
        ) { showMenu = false }
        ProfileMenuItem("Edit Keymap", Icons.Default.Edit, onEdit) { showMenu = false }
        ProfileMenuItem("Rename", Icons.Default.DriveFileRenameOutline, onRename) { showMenu = false }
        ProfileMenuItem("Change App", Icons.Default.Apps, onChangeApp) { showMenu = false }
        ProfileMenuItem("Stop", Icons.Default.Stop, onStop) { showMenu = false }
        ProfileMenuItem("Launch App", Icons.Default.PlayArrow, onLaunch) { showMenu = false }
        ProfileMenuItem("Help", Icons.AutoMirrored.Filled.HelpOutline, onHelp) { showMenu = false }
        ProfileMenuItem("Delete Profile", Icons.Default.Delete, onDelete) { showMenu = false }
    }
}

@Composable
private fun ProfileMenuItem(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    dismiss: () -> Unit
) {
    DropdownMenuItem(
        leadingIcon = {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = KeymapperTheme.TextSecondary
            )
        },
        text = { Text(label, color = KeymapperTheme.TextPrimary) },
        onClick = {
            onClick()
            dismiss()
        }
    )
}
