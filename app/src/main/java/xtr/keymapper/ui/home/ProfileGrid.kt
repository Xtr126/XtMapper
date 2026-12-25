package xtr.keymapper.ui.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import xtr.keymapper.R

// ============ SECTION 3: PROFILE GRID ============

internal fun LazyListScope.profileGrid(
    profiles: List<GameProfile>,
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
    item {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Game Profiles",
                color = KeymapperTheme.TextPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold
            )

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

        Spacer(modifier = Modifier.height(12.dp))
    }

    if (profiles.isEmpty()) {
        item {
            Box(
                modifier = Modifier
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
                        text = "No profiles yet",
                        color = KeymapperTheme.TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = "Use Add Game to create a profile.",
                        color = KeymapperTheme.TextSecondary,
                        fontSize = 12.sp
                    )
                }
            }
        }
    }

    val chunkedProfiles = profiles.chunked(2)
    items(chunkedProfiles.size) { rowIndex ->
        val rowItems = chunkedProfiles[rowIndex]

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(modifier = Modifier.weight(1f)) {
                ProfileCard(
                    profile = rowItems[0],
                    onClick = { onSelectProfile(rowItems[0]) },
                    onLaunch = { onLaunchProfile(rowItems[0]) },
                    onEdit = { onEditProfile(rowItems[0]) },
                    onRename = { onRenameProfile(rowItems[0]) },
                    onChangeApp = { onChangeProfileApp(rowItems[0]) },
                    onDelete = { onDeleteProfile(rowItems[0]) },
                    onToggleEnabled = { onToggleProfileEnabled(rowItems[0]) },
                    onStop = onStopService,
                    onHelp = onHelp
                )
            }

            if (rowItems.size > 1) {
                Box(modifier = Modifier.weight(1f)) {
                    ProfileCard(
                        profile = rowItems[1],
                        onClick = { onSelectProfile(rowItems[1]) },
                        onLaunch = { onLaunchProfile(rowItems[1]) },
                        onEdit = { onEditProfile(rowItems[1]) },
                        onRename = { onRenameProfile(rowItems[1]) },
                        onChangeApp = { onChangeProfileApp(rowItems[1]) },
                        onDelete = { onDeleteProfile(rowItems[1]) },
                        onToggleEnabled = { onToggleProfileEnabled(rowItems[1]) },
                        onStop = onStopService,
                        onHelp = onHelp
                    )
                }
            } else {
                Spacer(modifier = Modifier.weight(1f))
            }
        }
    }

    item {
        Button(
            onClick = onImport,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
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
}

@Composable
private fun ProfileCard(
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

    Card(
        modifier = modifier
            .aspectRatio(1f)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (profile.isActive) KeymapperTheme.StopHighlight.copy(alpha = 0.15f)
            else KeymapperTheme.Card
        ),
        elevation = CardDefaults.cardElevation(
            defaultElevation = if (profile.isActive) 8.dp else 2.dp
        )
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(modifier = Modifier.height(16.dp))

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (profile.isActive) KeymapperTheme.StopHighlight.copy(alpha = 0.3f)
                else KeymapperTheme.Border.copy(alpha = 0.3f),
                modifier = Modifier.size(56.dp)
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
                                .size(40.dp)
                                .padding(2.dp)
                        )
                    } else {
                        Icon(
                            imageVector = profile.fallbackIcon ?: Icons.Default.Gamepad,
                            contentDescription = profile.appName,
                            tint = if (profile.isActive) KeymapperTheme.StopHighlight
                            else KeymapperTheme.TextSecondary,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Text(
                text = profile.appName,
                color = KeymapperTheme.TextPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 8.dp)
            )

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = "${profile.keyCount} keys mapped",
                color = KeymapperTheme.TextSecondary,
                fontSize = 11.sp
            )

            profile.lastUsed?.let {
                Text(
                    text = "Last used: $it",
                    color = KeymapperTheme.TextSecondary.copy(alpha = 0.7f),
                    fontSize = 10.sp
                )
            }

            if (!profile.isEnabled) {
                Text(
                    text = stringResource(R.string.profile_disabled_label),
                    color = KeymapperTheme.Warning,
                    fontSize = 11.sp
                )
            } else if (profile.isActive) {
                Spacer(modifier = Modifier.height(8.dp))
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
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Spacer(modifier = Modifier.weight(1f))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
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
