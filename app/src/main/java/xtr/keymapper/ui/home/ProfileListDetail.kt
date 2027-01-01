package xtr.keymapper.ui.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Gamepad
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import xtr.keymapper.R
import xtr.keymapper.ui.navigation.XtTooltip

@Composable
internal fun ProfileIconAvatar(
    profile: GameProfile,
    containerSize: Dp,
    iconSize: Dp,
    isHighlighted: Boolean,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (isHighlighted) {
            KeymapperTheme.StopHighlight.copy(alpha = 0.28f)
        } else {
            KeymapperTheme.Border.copy(alpha = 0.3f)
        },
        modifier = modifier.size(containerSize),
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
                        .size(iconSize)
                        .padding(2.dp),
                )
            } else {
                Icon(
                    imageVector = profile.fallbackIcon ?: Icons.Default.Gamepad,
                    contentDescription = profile.appName,
                    tint = if (isHighlighted) {
                        KeymapperTheme.StopHighlight
                    } else {
                        KeymapperTheme.TextSecondary
                    },
                    modifier = Modifier.size(iconSize * 0.72f),
                )
            }
        }
    }
}

@Composable
internal fun ProfileStatusBadge(
    profile: GameProfile,
    showEnabledFallback: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val badgeConfig: Triple<String, Color, Color>? = when {
        !profile.isEnabled -> Triple(
            stringResource(R.string.profile_disabled_label),
            KeymapperTheme.Warning,
            KeymapperTheme.Warning.copy(alpha = 0.16f),
        )
        profile.isActive -> Triple(
            stringResource(R.string.profile_selected_badge),
            Color.White,
            KeymapperTheme.StopHighlight,
        )
        showEnabledFallback -> Triple(
            stringResource(R.string.profile_status_enabled),
            KeymapperTheme.Success,
            KeymapperTheme.Success.copy(alpha = 0.16f),
        )
        else -> null
    }

    if (badgeConfig != null) {
        val (label, textColor, containerColor) = badgeConfig
        Box(
            modifier = modifier
                .heightIn(min = 20.dp)
                .background(containerColor, RoundedCornerShape(6.dp))
                .padding(horizontal = 8.dp, vertical = 2.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                color = textColor,
                fontSize = 10.sp,
                lineHeight = 14.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ProfileListItem(
    profile: GameProfile,
    isSelected: Boolean,
    onSelect: () -> Unit,
    onLaunch: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val selectedContainerColor = KeymapperTheme.StopHighlight
        .copy(alpha = 0.18f)
        .compositeOver(KeymapperTheme.Surface)
    val highlighted = isSelected || profile.isActive

    Card(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onSelect),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) selectedContainerColor else KeymapperTheme.Card,
        ),
        border = when {
            isSelected -> BorderStroke(1.5.dp, KeymapperTheme.StopHighlight.copy(alpha = 0.75f))
            profile.isActive -> BorderStroke(1.dp, KeymapperTheme.StopHighlight.copy(alpha = 0.35f))
            else -> null
        },
        elevation = CardDefaults.cardElevation(
            defaultElevation = if (isSelected) 4.dp else 1.dp,
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 68.dp)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ProfileIconAvatar(
                profile = profile,
                containerSize = 44.dp,
                iconSize = 32.dp,
                isHighlighted = highlighted,
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = profile.appName,
                    color = KeymapperTheme.TextPrimary,
                    fontSize = 14.sp,
                    lineHeight = 19.sp,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.profile_keys_mapped, profile.keyCount),
                        color = KeymapperTheme.TextSecondary,
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    ProfileStatusBadge(profile = profile)
                }
            }

            XtTooltip(text = stringResource(R.string.profile_launch_cd)) {
                IconButton(onClick = onLaunch) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = stringResource(R.string.profile_launch_cd),
                        tint = KeymapperTheme.Success,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
        }
    }
}

@Composable
internal fun EmptyProfileDetailPlaceholder(
    hasProfiles: Boolean,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(32.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (!hasProfiles) {
            EmptyProfilesState()
        } else {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Gamepad,
                    contentDescription = null,
                    tint = KeymapperTheme.TextSecondary,
                    modifier = Modifier.size(44.dp),
                )
                Text(
                    text = stringResource(R.string.no_profile_selected),
                    color = KeymapperTheme.TextPrimary,
                    fontSize = 15.sp,
                    lineHeight = 20.sp,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = stringResource(R.string.profile_detail_select_hint),
                    color = KeymapperTheme.TextSecondary,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ProfileDetailPane(
    profile: GameProfile,
    isServiceActive: Boolean,
    showBackButton: Boolean,
    onBack: () -> Unit,
    onLaunch: () -> Unit,
    onEdit: () -> Unit,
    onRename: () -> Unit,
    onChangeApp: () -> Unit,
    onToggleEnabled: () -> Unit,
    onDelete: () -> Unit,
    onStopService: () -> Unit,
    onHelp: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scrollState = rememberScrollState()

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (showBackButton) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 44.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                XtTooltip(text = stringResource(R.string.profile_detail_back_cd)) {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.profile_detail_back_cd),
                            tint = KeymapperTheme.TextPrimary,
                        )
                    }
                }
                Text(
                    text = profile.appName,
                    color = KeymapperTheme.TextPrimary,
                    fontSize = 16.sp,
                    lineHeight = 22.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        // Metadata header card
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = KeymapperTheme.Surface),
            border = BorderStroke(
                1.dp,
                if (profile.isActive) {
                    KeymapperTheme.StopHighlight.copy(alpha = 0.55f)
                } else {
                    KeymapperTheme.Border
                },
            ),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    ProfileIconAvatar(
                        profile = profile,
                        containerSize = 60.dp,
                        iconSize = 44.dp,
                        isHighlighted = profile.isActive,
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = profile.appName,
                            color = KeymapperTheme.TextPrimary,
                            fontSize = 18.sp,
                            lineHeight = 24.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        ProfileStatusBadge(
                            profile = profile,
                            showEnabledFallback = true,
                        )
                    }
                }

                HorizontalDivider(color = KeymapperTheme.Border)

                ProfileMetadataRow(
                    label = stringResource(R.string.profile_detail_package_label),
                    value = profile.packageName,
                )
                ProfileMetadataRow(
                    label = stringResource(R.string.profile_detail_keys_label),
                    value = stringResource(R.string.profile_keys_mapped, profile.keyCount),
                )
                ProfileMetadataRow(
                    label = stringResource(R.string.profile_detail_last_used_label),
                    value = profile.lastUsed ?: stringResource(R.string.profile_detail_last_used_never),
                )
                ProfileMetadataRow(
                    label = stringResource(R.string.profile_detail_status_label),
                    value = when {
                        !profile.isEnabled -> stringResource(R.string.profile_disabled_label)
                        profile.isActive -> stringResource(R.string.profile_status_active)
                        else -> stringResource(R.string.profile_status_enabled)
                    },
                    valueColor = when {
                        !profile.isEnabled -> KeymapperTheme.Warning
                        profile.isActive -> KeymapperTheme.StopHighlight
                        else -> KeymapperTheme.Success
                    },
                )
            }
        }

        // Primary actions section
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = stringResource(R.string.profile_detail_actions_section),
                color = KeymapperTheme.TextSecondary,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 4.dp),
            )

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                XtTooltip(text = stringResource(R.string.profile_launch_cd)) {
                    Button(
                        onClick = onLaunch,
                        modifier = Modifier.heightIn(min = 42.dp),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = KeymapperTheme.Success,
                            contentColor = Color.White,
                        ),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.profile_menu_launch),
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }

                XtTooltip(text = stringResource(R.string.profile_menu_edit)) {
                    Button(
                        onClick = onEdit,
                        modifier = Modifier.heightIn(min = 42.dp),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = KeymapperTheme.StopHighlight,
                            contentColor = Color.White,
                        ),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Edit,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.profile_menu_edit),
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }

                XtTooltip(text = stringResource(R.string.stop_service)) {
                    OutlinedButton(
                        onClick = onStopService,
                        modifier = Modifier.heightIn(min = 42.dp),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(
                            1.dp,
                            if (isServiceActive) KeymapperTheme.Warning else KeymapperTheme.Border,
                        ),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = if (isServiceActive) {
                                KeymapperTheme.Warning
                            } else {
                                KeymapperTheme.TextSecondary
                            },
                        ),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Stop,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.profile_menu_stop),
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }
        }

        // Management actions card
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = stringResource(R.string.profile_detail_manage_section),
                color = KeymapperTheme.TextSecondary,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 4.dp),
            )

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = KeymapperTheme.Surface),
                border = BorderStroke(1.dp, KeymapperTheme.Border),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    // Enable / Disable switch row
                    XtTooltip(
                        text = stringResource(
                            if (profile.isEnabled) R.string.disable_profile else R.string.enable_profile
                        ),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 54.dp)
                                .clickable(onClick = onToggleEnabled)
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(
                                imageVector = if (profile.isEnabled) {
                                    Icons.Default.CheckCircle
                                } else {
                                    Icons.Default.Block
                                },
                                contentDescription = null,
                                tint = if (profile.isEnabled) {
                                    KeymapperTheme.Success
                                } else {
                                    KeymapperTheme.Warning
                                },
                                modifier = Modifier.size(20.dp),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(
                                        if (profile.isEnabled) R.string.disable_profile else R.string.enable_profile
                                    ),
                                    color = KeymapperTheme.TextPrimary,
                                    fontSize = 14.sp,
                                    lineHeight = 19.sp,
                                    fontWeight = FontWeight.Medium,
                                )
                                Text(
                                    text = stringResource(R.string.profile_detail_enable_desc),
                                    color = KeymapperTheme.TextSecondary,
                                    fontSize = 12.sp,
                                    lineHeight = 16.sp,
                                )
                            }
                            Switch(
                                checked = profile.isEnabled,
                                onCheckedChange = { onToggleEnabled() },
                                modifier = Modifier.scale(0.88f),
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = KeymapperTheme.Success,
                                    checkedTrackColor = KeymapperTheme.Success.copy(alpha = 0.35f),
                                    uncheckedThumbColor = KeymapperTheme.TextSecondary,
                                    uncheckedTrackColor = KeymapperTheme.Border,
                                ),
                            )
                        }
                    }

                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        color = KeymapperTheme.Border,
                    )

                    ProfileDetailActionRow(
                        label = stringResource(R.string.profile_menu_rename),
                        icon = Icons.Default.DriveFileRenameOutline,
                        onClick = onRename,
                    )

                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        color = KeymapperTheme.Border,
                    )

                    ProfileDetailActionRow(
                        label = stringResource(R.string.profile_menu_change_app),
                        icon = Icons.Default.Apps,
                        onClick = onChangeApp,
                    )

                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        color = KeymapperTheme.Border,
                    )

                    ProfileDetailActionRow(
                        label = stringResource(R.string.help),
                        icon = Icons.AutoMirrored.Filled.HelpOutline,
                        onClick = onHelp,
                    )

                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        color = KeymapperTheme.Border,
                    )

                    ProfileDetailActionRow(
                        label = stringResource(R.string.profile_menu_delete),
                        icon = Icons.Default.Delete,
                        tint = KeymapperTheme.Error,
                        textColor = KeymapperTheme.Error,
                        onClick = onDelete,
                    )
                }
            }
        }
    }
}

@Composable
private fun ProfileMetadataRow(
    label: String,
    value: String,
    valueColor: Color = KeymapperTheme.TextPrimary,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 24.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            color = KeymapperTheme.TextSecondary,
            fontSize = 12.sp,
            lineHeight = 16.sp,
            modifier = Modifier.padding(end = 12.dp),
        )
        Text(
            text = value,
            color = valueColor,
            fontSize = 13.sp,
            lineHeight = 18.sp,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.End,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ProfileDetailActionRow(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    tint: Color = KeymapperTheme.TextSecondary,
    textColor: Color = KeymapperTheme.TextPrimary,
) {
    XtTooltip(text = label) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable(onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = label,
                color = textColor,
                fontSize = 14.sp,
                lineHeight = 19.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f),
            )
        }
    }
}
