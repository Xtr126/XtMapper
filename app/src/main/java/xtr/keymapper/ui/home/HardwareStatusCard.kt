package xtr.keymapper.ui.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.filled.DeviceUnknown
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Gamepad
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import xtr.keymapper.R

// ============ SECTION 2: CONNECTED HARDWARE ============

@Composable
internal fun HardwareStatus(
    devices: List<HardwareDevice>,
    modifier: Modifier = Modifier,
    expanded: Boolean = true,
    onExpandedChange: (Boolean) -> Unit = {},
    onTestInput: () -> Unit
) {
    val connectedDevices = devices.filter { it.isConnected }
    val summaryText = if (connectedDevices.isEmpty()) {
        stringResource(R.string.connected_hardware_summary_none)
    } else {
        stringResource(R.string.connected_hardware_summary_count, connectedDevices.size)
    }
    val summaryColor = if (connectedDevices.isEmpty()) {
        KeymapperTheme.TextSecondary
    } else {
        KeymapperTheme.Success
    }

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = KeymapperTheme.Surface)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(
                        role = Role.Button,
                        onClickLabel = stringResource(
                            if (expanded) R.string.card_collapse else R.string.card_expand
                        )
                    ) { onExpandedChange(!expanded) }
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.connected_hardware_title),
                    color = KeymapperTheme.TextPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (!expanded) {
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = summaryText,
                        color = summaryColor,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier
                            .background(
                                summaryColor.copy(alpha = 0.14f),
                                RoundedCornerShape(8.dp)
                            )
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Icon(
                    imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = stringResource(
                        if (expanded) R.string.card_collapse else R.string.card_expand
                    ),
                    tint = KeymapperTheme.TextSecondary,
                    modifier = Modifier.size(22.dp)
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, bottom = 16.dp)
                ) {
                    if (connectedDevices.isNotEmpty()) {
                        connectedDevices.forEach { device ->
                            HardwareDeviceItem(device = device, modifier = Modifier.fillMaxWidth())
                            Spacer(modifier = Modifier.height(8.dp))
                        }

                        Spacer(modifier = Modifier.height(4.dp))
                        Button(
                            onClick = onTestInput,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = KeymapperTheme.Accent.copy(alpha = 0.2f)
                            ),
                            border = BorderStroke(1.dp, KeymapperTheme.Accent.copy(alpha = 0.5f))
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_baseline_touch_app_24),
                                contentDescription = null,
                                tint = KeymapperTheme.Accent,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.connected_hardware_test_input),
                                color = KeymapperTheme.Accent,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(64.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = stringResource(R.string.connected_hardware_empty),
                                color = KeymapperTheme.TextSecondary,
                                fontSize = 14.sp
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HardwareDeviceItem(
    device: HardwareDevice,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(
                KeymapperTheme.Border.copy(alpha = 0.3f),
                RoundedCornerShape(10.dp)
            )
            .padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = KeymapperTheme.Success.copy(alpha = 0.15f),
            modifier = Modifier.size(36.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = when (device.type) {
                        DeviceType.BLUETOOTH_CONTROLLER -> Icons.Default.Gamepad
                        DeviceType.USB_KEYBOARD -> Icons.Default.Keyboard
                        DeviceType.GAMEPAD -> Icons.Default.Gamepad
                        DeviceType.NONE -> Icons.Default.DeviceUnknown
                    },
                    contentDescription = null,
                    tint = KeymapperTheme.Success,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = device.name,
                color = KeymapperTheme.TextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = device.type.name.replace("_", " "),
                color = KeymapperTheme.TextSecondary,
                fontSize = 11.sp
            )
        }

        Surface(
            modifier = Modifier.size(10.dp),
            shape = CircleShape,
            color = KeymapperTheme.Success
        ) {}
    }
}
