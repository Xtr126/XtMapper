package xtr.keymapper.ui.home

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// ============ THEME COLORS ============

internal object KeymapperTheme {
    val Background = Color(0xFF16110D)
    val Surface = Color(0xFF1F161E)
    val SurfaceElevated = Color(0xFF311F30)
    val Card = Color(0xFF3F2835)
    val Accent = Color(0xFFFF1442)
    val Success = Color(0xFF3FB900)
    val Warning = Color(0xFFF06159)
    val Error = Color(0xFFFF3B2D)
    val StopHighlight = Color(0xFF8B5CF6)
    val TextPrimary = Color(0xFFFFDDE5)
    val TextSecondary = Color(0xFFA2847E)
    val Border = Color(0xFF30363D)
}

@Composable
internal fun KeymapperMaterialTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = KeymapperTheme.Accent,
            secondary = KeymapperTheme.StopHighlight,
            surface = KeymapperTheme.Surface
        ),
        content = content
    )
}
