package xtr.keymapper.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import xtr.keymapper.R
import xtr.keymapper.activity.inputModeLabel
import xtr.keymapper.keymap.KeymapConfig

// ============ SECTION 1: GLOBAL STATUS TOGGLE ============

@Composable
internal fun GlobalStatusToggle(
    state: AppState,
    modifier: Modifier = Modifier,
    onToggleService: () -> Unit,
    onToggleInputMode: () -> Unit,
    onFixPermission: () -> Unit
) {
    val statusColor = if (state.isServiceActive) KeymapperTheme.Success else KeymapperTheme.Error
    val statusText = stringResource(
        when {
            state.isServiceActive -> R.string.service_active
            state.inputMode == KeymapConfig.MODE_WAYDROID && state.waydroidServiceReady && !state.waydroidCaptureEnabled ->
                R.string.waydroid_capture_unavailable
            else -> R.string.service_inactive
        }
    )

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = KeymapperTheme.SurfaceElevated),
        elevation = CardDefaults.cardElevation(8.dp)
    ) {
        Column(
            modifier = Modifier.padding(20.dp).fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Surface(
                shape = CircleShape,
                color = if (state.isServiceActive) KeymapperTheme.Success.copy(alpha = 0.2f)
                else KeymapperTheme.Error.copy(alpha = 0.2f),
                modifier = Modifier.size(64.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (state.isServiceActive) Icons.Default.CheckCircle
                        else Icons.Default.Error,
                        contentDescription = null,
                        tint = statusColor,
                        modifier = Modifier.size(36.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Text(
                text = statusText,
                color = statusColor,
                fontSize = 18.sp,
                lineHeight = 24.sp,
                fontWeight = FontWeight.Bold
            )

            Spacer(modifier = Modifier.height(8.dp))

            Switch(
                checked = state.isServiceActive,
                onCheckedChange = { onToggleService() },
                colors = SwitchDefaults.colors(
                    checkedThumbColor = KeymapperTheme.Success,
                    checkedTrackColor = KeymapperTheme.Success.copy(alpha = 0.4f),
                    uncheckedThumbColor = KeymapperTheme.TextSecondary,
                    uncheckedTrackColor = KeymapperTheme.Border
                ),
                modifier = Modifier.padding(vertical = 12.dp)
            )

            Row(
                modifier = Modifier
                    .padding(vertical = 4.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(KeymapperTheme.Card)
                    .clickable { onToggleInputMode() }
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val modeText = stringResource(R.string.input_mode_changed, stringResource(inputModeLabel(state.inputMode)))
                val modeIcon = when (state.inputMode) {
                    KeymapConfig.MODE_SHIZUKU, KeymapConfig.MODE_WAYDROID -> Icons.Default.Terminal
                    else -> Icons.Default.Security
                }
                Icon(
                    imageVector = modeIcon,
                    contentDescription = null,
                    tint = KeymapperTheme.Accent,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = modeText,
                    color = KeymapperTheme.TextPrimary,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    fontWeight = FontWeight.Medium
                )
                Spacer(modifier = Modifier.width(6.dp))
                Icon(
                    imageVector = Icons.Default.SwapHoriz,
                    contentDescription = null,
                    tint = KeymapperTheme.TextSecondary,
                    modifier = Modifier.size(16.dp)
                )
            }

            if (state.inputMode == KeymapConfig.MODE_WAYDROID && !state.waydroidServiceReady) {
                PermissionRow(
                    icon = Icons.Default.Terminal,
                    text = stringResource(R.string.waydroid_waiting_for_command),
                    onFixPermission = onFixPermission,
                )
            } else if (state.inputMode == KeymapConfig.MODE_SHIZUKU && !state.isShizukuInstalled) {
                PermissionRow(
                    icon = Icons.Default.Warning,
                    text = stringResource(R.string.shizuku_install_required),
                    onFixPermission = onFixPermission
                )
            } else if (state.inputMode == KeymapConfig.MODE_SHIZUKU && !state.isShizukuRunning) {
                PermissionRow(
                    icon = Icons.Default.Warning,
                    text = stringResource(R.string.shizuku_start_required),
                    onFixPermission = onFixPermission
                )
            } else if (state.inputMode == KeymapConfig.MODE_SHIZUKU && !state.hasShizukuPermission) {
                PermissionRow(
                    icon = Icons.Default.Warning,
                    text = stringResource(R.string.status_shizuku_auth_required),
                    onFixPermission = onFixPermission
                )
            }

            if (!state.hasOverlayPermission) {
                PermissionRow(
                    icon = Icons.Default.DragHandle,
                    text = stringResource(R.string.status_overlay_required),
                    onFixPermission = onFixPermission
                )
            }
        }
    }
}

@Composable
private fun PermissionRow(
    icon: ImageVector,
    text: String,
    onFixPermission: () -> Unit
) {
    Spacer(modifier = Modifier.height(8.dp))
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                KeymapperTheme.Warning.copy(alpha = 0.15f),
                RoundedCornerShape(12.dp)
            )
            .padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = KeymapperTheme.Warning,
            modifier = Modifier.size(20.dp)
        )
        Text(
            text = text,
            color = KeymapperTheme.Warning,
            fontSize = 13.sp,
            lineHeight = 18.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f)
        )
        Button(
            onClick = onFixPermission,
            shape = RoundedCornerShape(8.dp),
            colors = ButtonDefaults.buttonColors(containerColor = KeymapperTheme.Warning),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
        ) {
            Text(
                text = stringResource(R.string.status_fix_now),
                fontSize = 12.sp,
                lineHeight = 16.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}
