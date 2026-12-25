package xtr.keymapper.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DesktopWindows
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import xtr.keymapper.R

// ============ SECTION 1.5: VIRTUAL DESKTOP ============

@Composable
internal fun VirtualDesktopCard(
    useVirtualDesktop: Boolean,
    isSupported: Boolean,
    modifier: Modifier = Modifier,
    onToggleVirtualDesktop: (Boolean) -> Unit,
    onOpenVirtualDesktop: () -> Unit,
) {
    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = KeymapperTheme.Surface)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.DesktopWindows,
                    contentDescription = null,
                    tint = KeymapperTheme.Accent,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = stringResource(R.string.virtual_desktop_title),
                    color = KeymapperTheme.TextPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = stringResource(
                    if (isSupported) R.string.virtual_desktop_description
                    else R.string.virtual_desktop_requires_android_12
                ),
                color = KeymapperTheme.TextSecondary,
                fontSize = 13.sp
            )

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(R.string.virtual_desktop_launch_profiles_toggle),
                    color = KeymapperTheme.TextPrimary,
                    fontSize = 14.sp,
                    modifier = Modifier.weight(1f).padding(end = 12.dp)
                )
                Switch(
                    checked = isSupported && useVirtualDesktop,
                    onCheckedChange = onToggleVirtualDesktop,
                    enabled = isSupported,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = KeymapperTheme.Success,
                        checkedTrackColor = KeymapperTheme.Success.copy(alpha = 0.4f),
                        uncheckedThumbColor = KeymapperTheme.TextSecondary,
                        uncheckedTrackColor = KeymapperTheme.Border
                    )
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            Button(
                onClick = onOpenVirtualDesktop,
                enabled = isSupported,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(containerColor = KeymapperTheme.Card)
            ) {
                Icon(
                    imageVector = Icons.Default.OpenInNew,
                    contentDescription = null,
                    tint = KeymapperTheme.TextPrimary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.virtual_desktop_open_button),
                    color = KeymapperTheme.TextPrimary,
                    fontWeight = FontWeight.Medium
                )
            }
        }
    }
}
