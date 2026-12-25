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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import xtr.keymapper.R

// ============ SECTION 2: CONNECTED HARDWARE ============

@Composable
internal fun HardwareStatus(
    devices: List<HardwareDevice>,
    modifier: Modifier = Modifier,
    onTestInput: () -> Unit
) {
    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = KeymapperTheme.Surface)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "Connected Hardware",
                color = KeymapperTheme.TextPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold
            )

            Spacer(modifier = Modifier.height(12.dp))

            if (devices.isNotEmpty()) {
                devices.filter { it.isConnected }.forEach { device ->
                    HardwareDeviceItem(device = device, modifier = Modifier.fillMaxWidth())
                }

                Spacer(modifier = Modifier.height(12.dp))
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
                        text = "Test Input",
                        color = KeymapperTheme.Accent,
                        fontWeight = FontWeight.Medium
                    )
                }
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(80.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "No devices connected",
                        color = KeymapperTheme.TextSecondary,
                        fontSize = 14.sp
                    )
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

    Spacer(modifier = Modifier.height(8.dp))
}
