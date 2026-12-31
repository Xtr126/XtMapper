package xtr.keymapper.ui.home.destinations

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Mouse
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import xtr.keymapper.R
import xtr.keymapper.keymap.KeymapConfig
import xtr.keymapper.ui.home.KeymapperTheme
import xtr.keymapper.ui.navigation.ServiceStatusPill

internal data class SettingsUiState(
    val disableAutoProfiling: Boolean = true,
    val editorOverlay: Boolean = false,
    val showControls: Boolean = false,
    val showControlsOpacity: Float = 0.2f,
    val floatingKeysSize: Float = 1f,
    val blockKeyboardInput: Boolean = false,
    val mouseSensitivity: Float = 1f,
    val scrollSpeed: Float = 1f,
    val ctrlMouseWheelZoom: Boolean = false,
    val ctrlDragMouseGesture: Boolean = true,
    val rightClickMouseAim: Boolean = true,
    val keyGraveMouseAim: Boolean = true,
    val mouseAimToggle: Boolean = true,
    val touchpadInputMode: Int = KeymapConfig.TOUCHPAD_DISABLED,
    val touchJitter: Boolean = false,
    val touchJitterSpread: Float = 15f,
    val swipeDelayMs: Int = 10,
    val shiftTransitionMs: Int = 100,
    val pauseResumeShortcut: String = "Ctrl + KEY_P",
    val launchEditorShortcut: String = "Ctrl + KEY_E",
    val switchProfileShortcut: String = "Ctrl + KEY_S",
    val blockKeyboardShortcut: String = "Ctrl + KEY_B",
)

internal fun KeymapConfig.toSettingsUiState(): SettingsUiState = SettingsUiState(
    disableAutoProfiling = disableAutoProfiling,
    editorOverlay = editorOverlay,
    showControls = showControls,
    showControlsOpacity = showControlsOpacity.coerceIn(0f, 1f),
    floatingKeysSize = floatingKeysSize.coerceIn(0.5f, 2f),
    blockKeyboardInput = blockKeyboardInput,
    mouseSensitivity = (mouseSensitivity ?: 1f).coerceIn(0.1f, 5f),
    scrollSpeed = (scrollSpeed ?: 1f).coerceIn(0.1f, 5f),
    ctrlMouseWheelZoom = ctrlMouseWheelZoom,
    ctrlDragMouseGesture = ctrlDragMouseGesture,
    rightClickMouseAim = rightClickMouseAim,
    keyGraveMouseAim = keyGraveMouseAim,
    mouseAimToggle = mouseAimToggle,
    touchpadInputMode = touchpadInputMode,
    touchJitter = touchJitter,
    touchJitterSpread = touchJitterSpread.coerceIn(1f, 50f),
    swipeDelayMs = swipeDelayMs.coerceIn(0, 200),
    shiftTransitionMs = shiftTransitionMs.coerceIn(0, 500),
    pauseResumeShortcut = formatShortcutPair(pauseResumeShortcutKeyModifier, pauseResumeShortcutKey),
    launchEditorShortcut = formatShortcutPair(launchEditorShortcutKeyModifier, launchEditorShortcutKey),
    switchProfileShortcut = formatShortcutPair(switchProfileShortcutKeyModifier, switchProfileShortcutKey),
    blockKeyboardShortcut = formatShortcutPair(blockKeyboardShortcutKeyModifier, blockKeyboardShortcutKey),
)

internal fun SettingsUiState.applyTo(config: KeymapConfig) {
    config.disableAutoProfiling = disableAutoProfiling
    config.editorOverlay = editorOverlay
    config.showControls = showControls
    config.showControlsOpacity = showControlsOpacity.coerceIn(0f, 1f)
    config.floatingKeysSize = floatingKeysSize.coerceIn(0.5f, 2f)
    config.blockKeyboardInput = blockKeyboardInput
    config.mouseSensitivity = mouseSensitivity.coerceIn(0.1f, 5f)
    config.scrollSpeed = scrollSpeed.coerceIn(0.1f, 5f)
    config.ctrlMouseWheelZoom = ctrlMouseWheelZoom
    config.ctrlDragMouseGesture = ctrlDragMouseGesture
    config.rightClickMouseAim = rightClickMouseAim
    config.keyGraveMouseAim = keyGraveMouseAim
    config.mouseAimToggle = mouseAimToggle
    config.touchpadInputMode = touchpadInputMode
    config.touchJitter = touchJitter
    config.touchJitterSpread = touchJitterSpread.coerceIn(1f, 50f)
    config.swipeDelayMs = swipeDelayMs.coerceIn(0, 200)
    config.shiftTransitionMs = shiftTransitionMs.coerceIn(0, 500)
    config.applySharedPrefs()
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun SettingsScreen(
    state: SettingsUiState,
    onStateChange: (SettingsUiState) -> Unit,
    isServiceActive: Boolean = false,
    onOpenDrawer: (() -> Unit)? = null,
    onServiceStatusClick: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val scrollBehavior = TopAppBarDefaults.enterAlwaysScrollBehavior()
    val listState = rememberLazyListState()

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = KeymapperTheme.Background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.nav_settings),
                        color = KeymapperTheme.TextPrimary,
                        fontWeight = FontWeight.Bold,
                    )
                },
                navigationIcon = {
                    if (onOpenDrawer != null) {
                        xtr.keymapper.ui.navigation.XtTooltip(text = stringResource(R.string.nav_open_menu)) {
                            IconButton(onClick = onOpenDrawer) {
                                Icon(
                                    imageVector = Icons.Default.Menu,
                                    contentDescription = stringResource(R.string.nav_open_menu),
                                    tint = KeymapperTheme.TextPrimary,
                                )
                            }
                        }
                    }
                },
                actions = {
                    if (onOpenDrawer != null) {
                        ServiceStatusPill(
                            isServiceActive = isServiceActive,
                            onClick = onServiceStatusClick,
                            modifier = Modifier.padding(end = 12.dp),
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = KeymapperTheme.Background,
                    scrolledContainerColor = KeymapperTheme.Surface,
                    titleContentColor = KeymapperTheme.TextPrimary,
                ),
                scrollBehavior = scrollBehavior,
            )
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .widthIn(max = 840.dp)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                item(key = "general") {
                    SettingsSectionCard(
                        title = stringResource(R.string.settings_section_general),
                        icon = Icons.Default.Tune,
                    ) {
                        SettingsSwitchRow(
                            title = stringResource(R.string.disable_auto_profile),
                            description = stringResource(R.string.settings_auto_profile_desc),
                            checked = state.disableAutoProfiling,
                            onCheckedChange = {
                                onStateChange(state.copy(disableAutoProfiling = it))
                            },
                        )
                        SettingsDivider()
                        SettingsSwitchRow(
                            title = stringResource(R.string.open_editor_as_overlay),
                            description = stringResource(R.string.settings_editor_overlay_desc),
                            checked = state.editorOverlay,
                            onCheckedChange = {
                                onStateChange(state.copy(editorOverlay = it))
                            },
                        )
                        SettingsDivider()
                        SettingsSwitchRow(
                            title = stringResource(R.string.show_controls_on_screen),
                            description = stringResource(R.string.settings_show_controls_desc),
                            checked = state.showControls,
                            onCheckedChange = {
                                onStateChange(state.copy(showControls = it))
                            },
                        )
                        SettingsDivider()
                        SettingsSliderRow(
                            title = stringResource(R.string.opacity),
                            valueLabel = stringResource(
                                R.string.settings_opacity_value,
                                (state.showControlsOpacity * 100f).roundToInt(),
                            ),
                            value = state.showControlsOpacity,
                            valueRange = 0f..1f,
                            enabled = state.showControls,
                            onValueChange = {
                                onStateChange(state.copy(showControlsOpacity = it))
                            },
                        )
                        SettingsDivider()
                        SettingsSliderRow(
                            title = stringResource(R.string.floating_keys_size),
                            valueLabel = stringResource(
                                R.string.settings_sensitivity_value,
                                state.floatingKeysSize,
                            ),
                            value = state.floatingKeysSize,
                            valueRange = 0.5f..2.0f,
                            onValueChange = {
                                onStateChange(state.copy(floatingKeysSize = it))
                            },
                        )
                        SettingsDivider()
                        SettingsSwitchRow(
                            title = stringResource(R.string.block_keyboard_input),
                            description = stringResource(R.string.settings_block_keyboard_desc),
                            checked = state.blockKeyboardInput,
                            onCheckedChange = {
                                onStateChange(state.copy(blockKeyboardInput = it))
                            },
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = KeymapperTheme.SurfaceElevated,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = stringResource(R.string.settings_overlay_note),
                                color = KeymapperTheme.TextSecondary,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(12.dp),
                            )
                        }
                    }
                }

                item(key = "mouse") {
                    SettingsSectionCard(
                        title = stringResource(R.string.settings_section_mouse),
                        icon = Icons.Default.Mouse,
                    ) {
                        SettingsSliderRow(
                            title = stringResource(R.string.mouse_sensitivity),
                            valueLabel = stringResource(
                                R.string.settings_sensitivity_value,
                                state.mouseSensitivity,
                            ),
                            value = state.mouseSensitivity,
                            valueRange = 0.1f..5.0f,
                            onValueChange = {
                                onStateChange(state.copy(mouseSensitivity = it))
                            },
                        )
                        SettingsDivider()
                        SettingsSliderRow(
                            title = stringResource(R.string.scroll_speed),
                            valueLabel = stringResource(
                                R.string.settings_sensitivity_value,
                                state.scrollSpeed,
                            ),
                            value = state.scrollSpeed,
                            valueRange = 0.1f..5.0f,
                            onValueChange = {
                                onStateChange(state.copy(scrollSpeed = it))
                            },
                        )
                        SettingsDivider()
                        Text(
                            text = stringResource(R.string.pinch_to_zoom_gesture_info),
                            color = KeymapperTheme.TextSecondary,
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(top = 8.dp, bottom = 4.dp),
                        )
                        SettingsSwitchRow(
                            title = stringResource(R.string.drag_mouse),
                            description = null,
                            checked = state.ctrlDragMouseGesture,
                            onCheckedChange = {
                                onStateChange(state.copy(ctrlDragMouseGesture = it))
                            },
                        )
                        SettingsSwitchRow(
                            title = stringResource(R.string.mouse_wheel),
                            description = null,
                            checked = state.ctrlMouseWheelZoom,
                            onCheckedChange = {
                                onStateChange(state.copy(ctrlMouseWheelZoom = it))
                            },
                        )
                        SettingsDivider()
                        Text(
                            text = stringResource(R.string.trigger_mouse_aim_with),
                            color = KeymapperTheme.TextSecondary,
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(top = 8.dp, bottom = 4.dp),
                        )
                        SettingsSwitchRow(
                            title = stringResource(R.string.right_click),
                            description = null,
                            checked = state.rightClickMouseAim,
                            onCheckedChange = {
                                onStateChange(state.copy(rightClickMouseAim = it))
                            },
                        )
                        SettingsSwitchRow(
                            title = stringResource(R.string.key_grave),
                            description = null,
                            checked = state.keyGraveMouseAim,
                            onCheckedChange = {
                                onStateChange(state.copy(keyGraveMouseAim = it))
                            },
                        )
                        SettingsDivider()
                        SettingsSwitchRow(
                            title = stringResource(R.string.settings_mouse_aim_toggle),
                            description = stringResource(R.string.settings_mouse_aim_toggle_desc),
                            checked = state.mouseAimToggle,
                            onCheckedChange = {
                                onStateChange(state.copy(mouseAimToggle = it))
                            },
                        )
                        SettingsDivider()
                        Text(
                            text = stringResource(R.string.touchpad_input),
                            color = KeymapperTheme.TextPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(top = 8.dp, bottom = 8.dp),
                        )
                        val touchpadOptions = listOf(
                            KeymapConfig.TOUCHPAD_DISABLED to R.string.disabled,
                            KeymapConfig.TOUCHPAD_DIRECT to R.string.direct,
                            KeymapConfig.TOUCHPAD_RELATIVE to R.string.relative,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            touchpadOptions.forEach { (mode, labelRes) ->
                                val selected = state.touchpadInputMode == mode
                                FilterChip(
                                    selected = selected,
                                    onClick = {
                                        onStateChange(state.copy(touchpadInputMode = mode))
                                    },
                                    label = { Text(text = stringResource(labelRes)) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = KeymapperTheme.Accent.copy(alpha = 0.2f),
                                        selectedLabelColor = KeymapperTheme.Accent,
                                        containerColor = KeymapperTheme.SurfaceElevated,
                                        labelColor = KeymapperTheme.TextSecondary,
                                    ),
                                    border = FilterChipDefaults.filterChipBorder(
                                        enabled = true,
                                        selected = selected,
                                        borderColor = KeymapperTheme.Border,
                                        selectedBorderColor = KeymapperTheme.Accent,
                                    ),
                                )
                            }
                        }
                    }
                }

                item(key = "timing") {
                    SettingsSectionCard(
                        title = stringResource(R.string.settings_section_tuning),
                        icon = Icons.Default.Timer,
                    ) {
                        SettingsSliderRow(
                            title = stringResource(R.string.swipe_delay_ms, state.swipeDelayMs),
                            valueLabel = stringResource(R.string.settings_ms_value, state.swipeDelayMs),
                            value = state.swipeDelayMs.toFloat(),
                            valueRange = 0f..200f,
                            onValueChange = {
                                onStateChange(state.copy(swipeDelayMs = it.roundToInt()))
                            },
                        )
                        SettingsDivider()
                        SettingsSliderRow(
                            title = stringResource(R.string.shift_transition_ms, state.shiftTransitionMs),
                            valueLabel = stringResource(
                                R.string.settings_ms_value,
                                state.shiftTransitionMs,
                            ),
                            value = state.shiftTransitionMs.toFloat(),
                            valueRange = 0f..500f,
                            onValueChange = {
                                onStateChange(state.copy(shiftTransitionMs = it.roundToInt()))
                            },
                        )
                        SettingsDivider()
                        SettingsSwitchRow(
                            title = stringResource(R.string.touch_jitter),
                            description = null,
                            checked = state.touchJitter,
                            onCheckedChange = {
                                onStateChange(state.copy(touchJitter = it))
                            },
                        )
                        SettingsSliderRow(
                            title = stringResource(R.string.touch_jitter_spread),
                            valueLabel = stringResource(
                                R.string.settings_px_value,
                                state.touchJitterSpread.roundToInt(),
                            ),
                            value = state.touchJitterSpread,
                            valueRange = 1f..50f,
                            enabled = state.touchJitter,
                            onValueChange = {
                                onStateChange(state.copy(touchJitterSpread = it))
                            },
                        )
                    }
                }

                item(key = "shortcuts") {
                    SettingsSectionCard(
                        title = stringResource(R.string.settings_section_shortcuts),
                        icon = Icons.Default.Keyboard,
                    ) {
                        ShortcutSummaryRow(
                            label = stringResource(R.string.settings_shortcut_pause_resume),
                            shortcut = state.pauseResumeShortcut,
                        )
                        SettingsDivider()
                        ShortcutSummaryRow(
                            label = stringResource(R.string.settings_shortcut_launch_editor),
                            shortcut = state.launchEditorShortcut,
                        )
                        SettingsDivider()
                        ShortcutSummaryRow(
                            label = stringResource(R.string.settings_shortcut_switch_profile),
                            shortcut = state.switchProfileShortcut,
                        )
                        SettingsDivider()
                        ShortcutSummaryRow(
                            label = stringResource(R.string.settings_shortcut_block_keyboard),
                            shortcut = state.blockKeyboardShortcut,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    icon: ImageVector,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = KeymapperTheme.Surface),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(bottom = 12.dp),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = KeymapperTheme.Accent,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = title,
                    color = KeymapperTheme.TextPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            content()
        }
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    description: String?,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp),
        ) {
            Text(
                text = title,
                color = KeymapperTheme.TextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
            )
            if (!description.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = description,
                    color = KeymapperTheme.TextSecondary,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = KeymapperTheme.Success,
                checkedTrackColor = KeymapperTheme.Success.copy(alpha = 0.4f),
                uncheckedThumbColor = KeymapperTheme.TextSecondary,
                uncheckedTrackColor = KeymapperTheme.Border,
            ),
        )
    }
}

@Composable
private fun SettingsSliderRow(
    title: String,
    valueLabel: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    enabled: Boolean = true,
    onValueChange: (Float) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                color = if (enabled) KeymapperTheme.TextPrimary else KeymapperTheme.TextSecondary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 8.dp),
            )
            Text(
                text = valueLabel,
                color = if (enabled) KeymapperTheme.Accent else KeymapperTheme.TextSecondary,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Slider(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = onValueChange,
            valueRange = valueRange,
            enabled = enabled,
            colors = SliderDefaults.colors(
                thumbColor = KeymapperTheme.Accent,
                activeTrackColor = KeymapperTheme.Accent,
                inactiveTrackColor = KeymapperTheme.Border,
                disabledThumbColor = KeymapperTheme.TextSecondary,
                disabledActiveTrackColor = KeymapperTheme.Border,
            ),
        )
    }
}

@Composable
private fun ShortcutSummaryRow(
    label: String,
    shortcut: String,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            color = KeymapperTheme.TextPrimary,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp),
        )
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = KeymapperTheme.SurfaceElevated,
        ) {
            Text(
                text = formatShortcutForDisplay(shortcut),
                color = KeymapperTheme.TextPrimary,
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            )
        }
    }
}

@Composable
private fun SettingsDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(vertical = 4.dp),
        color = KeymapperTheme.Border,
    )
}

private fun formatShortcutPair(modifier: String?, key: String): String =
    if (modifier.isNullOrBlank()) key else "$modifier + $key"

private fun formatShortcutForDisplay(raw: String): String =
    raw.split("+").joinToString(" + ") { part ->
        val trimmed = part.trim()
        if (trimmed.startsWith("KEY_") && trimmed.length > 4) {
            trimmed.removePrefix("KEY_").replace('_', ' ')
                .lowercase()
                .replaceFirstChar { it.uppercaseChar() }
        } else {
            trimmed
        }
    }
