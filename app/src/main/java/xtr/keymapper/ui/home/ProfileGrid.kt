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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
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

// ============ PROFILE CARD & EMPTY STATE ============

@Composable
internal fun EmptyProfilesState(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.padding(horizontal = 32.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = Icons.Default.Gamepad,
            contentDescription = null,
            tint = KeymapperTheme.TextSecondary,
            modifier = Modifier.size(48.dp),
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = stringResource(R.string.no_profiles_yet),
            color = KeymapperTheme.TextPrimary,
            fontSize = 15.sp,
            lineHeight = 20.sp,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center,
        )
        Text(
            text = stringResource(R.string.no_profiles_hint),
            color = KeymapperTheme.TextSecondary,
            fontSize = 12.sp,
            lineHeight = 16.sp,
            textAlign = TextAlign.Center,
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
    onHelp: () -> Unit,
) {
    var showMenu by rememberSaveable(profile.id) { mutableStateOf(false) }
    val activeContainerColor = KeymapperTheme.StopHighlight
        .copy(alpha = 0.16f)
        .compositeOver(KeymapperTheme.Surface)

    Card(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 216.dp)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (profile.isActive) activeContainerColor else KeymapperTheme.Card,
        ),
        border = if (profile.isActive) {
            BorderStroke(1.dp, KeymapperTheme.StopHighlight.copy(alpha = 0.55f))
        } else {
            null
        },
        elevation = CardDefaults.cardElevation(
            defaultElevation = if (profile.isActive) 8.dp else 2.dp,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 216.dp)
                .padding(top = 16.dp, bottom = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (profile.isActive) {
                    KeymapperTheme.StopHighlight.copy(alpha = 0.3f)
                } else {
                    KeymapperTheme.Border.copy(alpha = 0.3f)
                },
                modifier = Modifier.size(56.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    val drawable = profile.icon
                    if (drawable != null) {
                        val bitmap = remember(profile.id, drawable) {
                            drawable.toBitmap().asImageBitmap()
                        }
                        Image(
                            bitmap = bitmap,
                            contentDescription = profile.appName,
                            modifier = Modifier
                                .size(40.dp)
                                .padding(2.dp),
                        )
                    } else {
                        Icon(
                            imageVector = profile.fallbackIcon ?: Icons.Default.Gamepad,
                            contentDescription = profile.appName,
                            tint = if (profile.isActive) {
                                KeymapperTheme.StopHighlight
                            } else {
                                KeymapperTheme.TextSecondary
                            },
                            modifier = Modifier.size(28.dp),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Text(
                text = profile.appName,
                color = KeymapperTheme.TextPrimary,
                fontSize = 13.sp,
                lineHeight = 18.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .heightIn(min = 36.dp)
                    .padding(horizontal = 10.dp),
            )

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = stringResource(R.string.profile_keys_mapped, profile.keyCount),
                color = KeymapperTheme.TextSecondary,
                fontSize = 11.sp,
                lineHeight = 15.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 8.dp),
            )

            Box(
                modifier = Modifier
                    .padding(top = 2.dp)
                    .height(16.dp),
                contentAlignment = Alignment.Center,
            ) {
                profile.lastUsed?.let { lastUsed ->
                    Text(
                        text = stringResource(R.string.profile_last_used, lastUsed),
                        color = KeymapperTheme.TextSecondary.copy(alpha = 0.7f),
                        fontSize = 10.sp,
                        lineHeight = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 8.dp),
                    )
                }
            }

            Box(
                modifier = Modifier
                    .padding(top = 6.dp)
                    .heightIn(min = 22.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (!profile.isEnabled) {
                    Text(
                        text = stringResource(R.string.profile_disabled_label),
                        color = KeymapperTheme.Warning,
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                        fontWeight = FontWeight.Medium,
                    )
                } else if (profile.isActive) {
                    Box(
                        modifier = Modifier
                            .background(
                                KeymapperTheme.StopHighlight,
                                RoundedCornerShape(6.dp),
                            )
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.profile_selected_badge),
                            color = Color.White,
                            fontSize = 10.sp,
                            lineHeight = 14.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.weight(1f))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                xtr.keymapper.ui.navigation.XtTooltip(
                    text = stringResource(R.string.profile_launch_cd)
                ) {
                    IconButton(onClick = onLaunch) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = stringResource(R.string.profile_launch_cd),
                            tint = KeymapperTheme.Success,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                Box {
                    xtr.keymapper.ui.navigation.XtTooltip(
                        text = stringResource(R.string.profile_options_cd)
                    ) {
                        IconButton(onClick = { showMenu = true }) {
                            Icon(
                                imageVector = Icons.Default.MoreVert,
                                contentDescription = stringResource(R.string.profile_options_cd),
                                tint = KeymapperTheme.TextSecondary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                    DropdownMenu(
                        expanded = showMenu,
                        onDismissRequest = { showMenu = false },
                    ) {
                        ProfileMenuItem(
                            label = stringResource(
                                if (profile.isEnabled) R.string.disable_profile else R.string.enable_profile
                            ),
                            icon = if (profile.isEnabled) Icons.Default.Block else Icons.Default.CheckCircle,
                            onClick = onToggleEnabled,
                            dismiss = { showMenu = false },
                        )
                        ProfileMenuItem(
                            label = stringResource(R.string.profile_menu_edit),
                            icon = Icons.Default.Edit,
                            onClick = onEdit,
                            dismiss = { showMenu = false },
                        )
                        ProfileMenuItem(
                            label = stringResource(R.string.profile_menu_rename),
                            icon = Icons.Default.DriveFileRenameOutline,
                            onClick = onRename,
                            dismiss = { showMenu = false },
                        )
                        ProfileMenuItem(
                            label = stringResource(R.string.profile_menu_change_app),
                            icon = Icons.Default.Apps,
                            onClick = onChangeApp,
                            dismiss = { showMenu = false },
                        )
                        ProfileMenuItem(
                            label = stringResource(R.string.profile_menu_stop),
                            icon = Icons.Default.Stop,
                            onClick = onStop,
                            dismiss = { showMenu = false },
                        )
                        ProfileMenuItem(
                            label = stringResource(R.string.profile_menu_launch),
                            icon = Icons.Default.PlayArrow,
                            onClick = onLaunch,
                            dismiss = { showMenu = false },
                        )
                        ProfileMenuItem(
                            label = stringResource(R.string.help),
                            icon = Icons.AutoMirrored.Filled.HelpOutline,
                            onClick = onHelp,
                            dismiss = { showMenu = false },
                        )
                        ProfileMenuItem(
                            label = stringResource(R.string.profile_menu_delete),
                            icon = Icons.Default.Delete,
                            onClick = onDelete,
                            dismiss = { showMenu = false },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ProfileMenuItem(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    dismiss: () -> Unit,
) {
    DropdownMenuItem(
        leadingIcon = {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = KeymapperTheme.TextSecondary,
            )
        },
        text = {
            Text(
                text = label,
                color = KeymapperTheme.TextPrimary,
                lineHeight = 18.sp,
            )
        },
        onClick = {
            onClick()
            dismiss()
        },
    )
}
