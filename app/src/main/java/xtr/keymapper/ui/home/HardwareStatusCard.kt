package xtr.keymapper.ui.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import xtr.keymapper.R

// ============ CONNECTED HARDWARE ============

@Composable
internal fun HardwareStatus(
    devices: List<HardwareDevice>,
    modifier: Modifier = Modifier,
    onTestInput: () -> Unit,
) {
    val connectedDevices = devices.filter { it.isConnected }
    val summaryText = if (connectedDevices.isEmpty()) {
        stringResource(R.string.connected_hardware_summary_none)
    } else {
        stringResource(R.string.connected_hardware_summary_count, connectedDevices.size)
    }

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = KeymapperTheme.Surface),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.connected_hardware_title),
                    color = KeymapperTheme.TextPrimary,
                    fontSize = 16.sp,
                    lineHeight = 22.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = summaryText,
                    color = if (connectedDevices.isEmpty()) KeymapperTheme.TextSecondary else KeymapperTheme.Success,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    fontWeight = FontWeight.Medium,
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            if (connectedDevices.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    connectedDevices.forEach { device ->
                        HardwareDeviceItem(device = device, modifier = Modifier.fillMaxWidth())
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                TestInputButton(onTestInput = onTestInput)
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(80.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(R.string.connected_hardware_empty),
                        color = KeymapperTheme.TextSecondary,
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                    )
                }
            }
        }
    }
}

@Composable
internal fun TestInputButton(
    onTestInput: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Button(
        onClick = onTestInput,
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = KeymapperTheme.Accent.copy(alpha = 0.2f),
        ),
        border = BorderStroke(1.dp, KeymapperTheme.Accent.copy(alpha = 0.5f)),
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_baseline_touch_app_24),
            contentDescription = null,
            tint = KeymapperTheme.Accent,
            modifier = Modifier.size(20.dp),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = stringResource(R.string.connected_hardware_test_input),
            color = KeymapperTheme.Accent,
            lineHeight = 18.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
internal fun HardwareDeviceItem(
    device: HardwareDevice,
    modifier: Modifier = Modifier,
) {
    val badgeColor = if (device.isConnected) KeymapperTheme.Success else KeymapperTheme.TextSecondary
    val badgeLabel = stringResource(
        if (device.isConnected) R.string.hardware_connected_badge else R.string.hardware_disconnected_badge
    )
    val typeLabel = device.type.name
        .lowercase(Locale.ROOT)
        .replace('_', ' ')
        .replaceFirstChar { it.titlecase(Locale.ROOT) }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(
                KeymapperTheme.Border.copy(alpha = 0.3f),
                RoundedCornerShape(10.dp),
            )
            .padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = badgeColor.copy(alpha = 0.15f),
            modifier = Modifier.size(36.dp),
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
                    tint = badgeColor,
                    modifier = Modifier.size(20.dp),
                )
            }
        }

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = device.name,
                color = KeymapperTheme.TextPrimary,
                fontSize = 14.sp,
                lineHeight = 19.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = typeLabel,
                color = KeymapperTheme.TextSecondary,
                fontSize = 11.sp,
                lineHeight = 15.sp,
            )
        }

        Surface(
            shape = RoundedCornerShape(50),
            color = badgeColor.copy(alpha = 0.16f),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Surface(
                    modifier = Modifier.size(8.dp),
                    shape = CircleShape,
                    color = badgeColor,
                ) {}
                Text(
                    text = badgeLabel,
                    color = badgeColor,
                    fontSize = 10.sp,
                    lineHeight = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
            }
        }
    }
}
