package xtr.keymapper.ui.home

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import xtr.keymapper.R
import xtr.keymapper.ui.navigation.XtTooltip

// ============ TOP BAR ============

@Composable
internal fun AppTopBarRow(
    modifier: Modifier = Modifier,
    onSettings: () -> Unit,
    onHelp: () -> Unit,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = stringResource(R.string.app_name),
            color = KeymapperTheme.TextPrimary,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold
        )

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ActionButton(
                icon = R.drawable.ic_baseline_help_outline_24,
                label = stringResource(R.string.help),
                onClick = onHelp,
                tint = KeymapperTheme.TextSecondary
            )

            ActionButton(
                icon = R.drawable.ic_baseline_settings_24,
                label = stringResource(R.string.configure),
                onClick = onSettings,
                tint = KeymapperTheme.Accent
            )
        }
    }
}

@Composable
private fun ActionButton(
    @DrawableRes icon: Int,
    label: String,
    onClick: () -> Unit,
    tint: Color,
    modifier: Modifier = Modifier
) {
    Button(
        onClick = onClick,
        modifier = modifier.height(36.dp),
        shape = RoundedCornerShape(18.dp),
        colors = ButtonDefaults.buttonColors(containerColor = tint.copy(alpha = 0.15f)),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(16.dp)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = label,
            color = tint,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium
        )
    }
}

// ============ FAB ============

@Composable
internal fun AddProfileFAB(
    modifier: Modifier = Modifier,
    onAddProfile: () -> Unit
) {
    XtTooltip(
        text = stringResource(R.string.tooltip_add_games_shortcut),
        modifier = modifier,
    ) {
        ExtendedFloatingActionButton(
            onClick = onAddProfile,
            containerColor = KeymapperTheme.Accent,
            contentColor = Color.White,
            icon = {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = null,
                    modifier = Modifier.size(24.dp)
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.add_games),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        )
    }
}
