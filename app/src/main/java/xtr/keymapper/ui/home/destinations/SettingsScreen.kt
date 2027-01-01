package xtr.keymapper.ui.home.destinations

import android.view.KeyCharacterMap
import android.view.KeyEvent
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Mouse
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import kotlin.math.roundToInt
import xtr.keymapper.R
import xtr.keymapper.editor.KeyUtils
import xtr.keymapper.keymap.KeymapConfig
import xtr.keymapper.ui.home.KeymapperTheme
import xtr.keymapper.ui.navigation.ServiceStatusPill

internal const val OPACITY_MIN = 0f
internal const val OPACITY_MAX = 1f
internal const val FLOATING_KEYS_SIZE_MIN = 0f
internal const val FLOATING_KEYS_SIZE_MAX = 1f
internal const val MOUSE_SENSITIVITY_MIN = 0f
internal const val MOUSE_SENSITIVITY_MAX = 5f
internal const val SCROLL_SPEED_MIN = 0f
internal const val SCROLL_SPEED_MAX = 5f
internal const val SWIPE_DELAY_MIN = 0
internal const val SWIPE_DELAY_MAX = 500
internal const val SHIFT_TRANSITION_MIN = 0
internal const val SHIFT_TRANSITION_MAX = 500
internal const val SHIFT_TRANSITION_STEP = 10
internal const val SHIFT_TRANSITION_SLIDER_STEPS =
    (SHIFT_TRANSITION_MAX - SHIFT_TRANSITION_MIN) / SHIFT_TRANSITION_STEP - 1
internal const val TOUCH_JITTER_SPREAD_MIN = 1f
internal const val TOUCH_JITTER_SPREAD_MAX = 50f
internal const val TOUCH_JITTER_SPREAD_STEP = 1f
internal const val TOUCH_JITTER_SPREAD_SLIDER_STEPS =
    ((TOUCH_JITTER_SPREAD_MAX - TOUCH_JITTER_SPREAD_MIN) / TOUCH_JITTER_SPREAD_STEP).toInt() - 1

private val SHORTCUT_WHITESPACE_REGEX = Regex("\\s+")

internal fun snapShiftTransitionMs(value: Int): Int {
    val clamped = value.coerceIn(SHIFT_TRANSITION_MIN, SHIFT_TRANSITION_MAX)
    return ((clamped + SHIFT_TRANSITION_STEP / 2) / SHIFT_TRANSITION_STEP) * SHIFT_TRANSITION_STEP
}

internal fun snapTouchJitterSpread(value: Float): Float =
    value.roundToInt()
        .coerceIn(TOUCH_JITTER_SPREAD_MIN.toInt(), TOUCH_JITTER_SPREAD_MAX.toInt())
        .toFloat()

internal fun normalizeShortcutModifier(modifier: String?): String =
    if (modifier.equals(KeymapConfig.KEY_ALT, ignoreCase = true)) {
        KeymapConfig.KEY_ALT
    } else {
        KeymapConfig.KEY_CTRL
    }

internal fun normalizeShortcutKey(
    raw: String?,
    allowEmpty: Boolean = false,
    fallback: String = "",
): String {
    val trimmed = raw?.trim().orEmpty().uppercase(Locale.ROOT)
    val stripped = trimmed.removePrefix("KEY_").trim()
    val sanitized = stripped.replace(SHORTCUT_WHITESPACE_REGEX, "_")
    if (sanitized.isEmpty()) {
        return if (allowEmpty) "" else fallback
    }
    return "KEY_$sanitized"
}

internal fun formatShortcutKeyLabel(key: String?): String =
    key?.trim()?.removePrefix("KEY_")?.trim().orEmpty()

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
    val pauseResumeShortcutKey: String = "KEY_P",
    val pauseResumeShortcutModifier: String = KeymapConfig.KEY_CTRL,
    val launchEditorShortcutKey: String = "KEY_E",
    val launchEditorShortcutModifier: String = KeymapConfig.KEY_CTRL,
    val switchProfileShortcutKey: String = "KEY_S",
    val switchProfileShortcutModifier: String = KeymapConfig.KEY_CTRL,
    val blockKeyboardShortcutKey: String = "KEY_B",
    val blockKeyboardShortcutModifier: String = KeymapConfig.KEY_CTRL,
    val mouseAimShortcutKey: String = "",
)

internal fun KeymapConfig.toSettingsUiState(): SettingsUiState = SettingsUiState(
    disableAutoProfiling = disableAutoProfiling,
    editorOverlay = editorOverlay,
    showControls = showControls,
    showControlsOpacity = showControlsOpacity.coerceIn(OPACITY_MIN, OPACITY_MAX),
    floatingKeysSize = floatingKeysSize.coerceIn(FLOATING_KEYS_SIZE_MIN, FLOATING_KEYS_SIZE_MAX),
    blockKeyboardInput = blockKeyboardInput,
    mouseSensitivity = (mouseSensitivity ?: 1f).coerceIn(MOUSE_SENSITIVITY_MIN, MOUSE_SENSITIVITY_MAX),
    scrollSpeed = (scrollSpeed ?: 1f).coerceIn(SCROLL_SPEED_MIN, SCROLL_SPEED_MAX),
    ctrlMouseWheelZoom = ctrlMouseWheelZoom,
    ctrlDragMouseGesture = ctrlDragMouseGesture,
    rightClickMouseAim = rightClickMouseAim,
    keyGraveMouseAim = keyGraveMouseAim,
    mouseAimToggle = mouseAimToggle,
    touchpadInputMode = touchpadInputMode,
    touchJitter = touchJitter,
    touchJitterSpread = snapTouchJitterSpread(touchJitterSpread),
    swipeDelayMs = swipeDelayMs.coerceIn(SWIPE_DELAY_MIN, SWIPE_DELAY_MAX),
    shiftTransitionMs = snapShiftTransitionMs(shiftTransitionMs),
    pauseResumeShortcutKey = normalizeShortcutKey(pauseResumeShortcutKey, fallback = "KEY_"),
    pauseResumeShortcutModifier = normalizeShortcutModifier(pauseResumeShortcutKeyModifier),
    launchEditorShortcutKey = normalizeShortcutKey(launchEditorShortcutKey, fallback = "KEY_"),
    launchEditorShortcutModifier = normalizeShortcutModifier(launchEditorShortcutKeyModifier),
    switchProfileShortcutKey = normalizeShortcutKey(switchProfileShortcutKey, fallback = "KEY_"),
    switchProfileShortcutModifier = normalizeShortcutModifier(switchProfileShortcutKeyModifier),
    blockKeyboardShortcutKey = normalizeShortcutKey(blockKeyboardShortcutKey, fallback = "KEY_"),
    blockKeyboardShortcutModifier = normalizeShortcutModifier(blockKeyboardShortcutKeyModifier),
    mouseAimShortcutKey = normalizeShortcutKey(mouseAimShortcutKey, allowEmpty = true),
)

internal fun SettingsUiState.applyTo(config: KeymapConfig) {
    applyChangedTo(previous = null, config = config)
}

internal fun SettingsUiState.applyChangedTo(
    previous: SettingsUiState?,
    config: KeymapConfig,
) {
    if (previous == null || disableAutoProfiling != previous.disableAutoProfiling) {
        config.disableAutoProfiling = disableAutoProfiling
    }
    if (previous == null || editorOverlay != previous.editorOverlay) {
        config.editorOverlay = editorOverlay
    }
    if (previous == null || showControls != previous.showControls) {
        config.showControls = showControls
    }
    if (previous == null || showControlsOpacity != previous.showControlsOpacity) {
        config.showControlsOpacity = showControlsOpacity.coerceIn(OPACITY_MIN, OPACITY_MAX)
    }
    if (previous == null || floatingKeysSize != previous.floatingKeysSize) {
        config.floatingKeysSize = floatingKeysSize.coerceIn(FLOATING_KEYS_SIZE_MIN, FLOATING_KEYS_SIZE_MAX)
    }
    if (config.isRootMode && (previous == null || blockKeyboardInput != previous.blockKeyboardInput)) {
        config.blockKeyboardInput = blockKeyboardInput
    }
    if (previous == null || mouseSensitivity != previous.mouseSensitivity) {
        config.mouseSensitivity = mouseSensitivity.coerceIn(MOUSE_SENSITIVITY_MIN, MOUSE_SENSITIVITY_MAX)
    }
    if (previous == null || scrollSpeed != previous.scrollSpeed) {
        config.scrollSpeed = scrollSpeed.coerceIn(SCROLL_SPEED_MIN, SCROLL_SPEED_MAX)
    }
    if (previous == null || ctrlMouseWheelZoom != previous.ctrlMouseWheelZoom) {
        config.ctrlMouseWheelZoom = ctrlMouseWheelZoom
    }
    if (previous == null || ctrlDragMouseGesture != previous.ctrlDragMouseGesture) {
        config.ctrlDragMouseGesture = ctrlDragMouseGesture
    }
    if (previous == null || rightClickMouseAim != previous.rightClickMouseAim) {
        config.rightClickMouseAim = rightClickMouseAim
    }
    if (previous == null || keyGraveMouseAim != previous.keyGraveMouseAim) {
        config.keyGraveMouseAim = keyGraveMouseAim
    }
    if (previous == null || mouseAimToggle != previous.mouseAimToggle) {
        config.mouseAimToggle = mouseAimToggle
    }
    if (previous == null || touchpadInputMode != previous.touchpadInputMode) {
        config.touchpadInputMode = touchpadInputMode
    }
    if (previous == null || touchJitter != previous.touchJitter) {
        config.touchJitter = touchJitter
    }
    if (previous == null || touchJitterSpread != previous.touchJitterSpread) {
        config.touchJitterSpread = snapTouchJitterSpread(touchJitterSpread)
    }
    if (previous == null || swipeDelayMs != previous.swipeDelayMs) {
        config.swipeDelayMs = swipeDelayMs.coerceIn(SWIPE_DELAY_MIN, SWIPE_DELAY_MAX)
    }
    if (previous == null || shiftTransitionMs != previous.shiftTransitionMs) {
        config.shiftTransitionMs = snapShiftTransitionMs(shiftTransitionMs)
    }
    if (previous == null || pauseResumeShortcutKey != previous.pauseResumeShortcutKey) {
        config.pauseResumeShortcutKey = normalizeShortcutKey(pauseResumeShortcutKey, fallback = "KEY_")
    }
    if (previous == null || pauseResumeShortcutModifier != previous.pauseResumeShortcutModifier) {
        config.pauseResumeShortcutKeyModifier = normalizeShortcutModifier(pauseResumeShortcutModifier)
    }
    if (previous == null || launchEditorShortcutKey != previous.launchEditorShortcutKey) {
        config.launchEditorShortcutKey = normalizeShortcutKey(launchEditorShortcutKey, fallback = "KEY_")
    }
    if (previous == null || launchEditorShortcutModifier != previous.launchEditorShortcutModifier) {
        config.launchEditorShortcutKeyModifier = normalizeShortcutModifier(launchEditorShortcutModifier)
    }
    if (previous == null || switchProfileShortcutKey != previous.switchProfileShortcutKey) {
        config.switchProfileShortcutKey = normalizeShortcutKey(switchProfileShortcutKey, fallback = "KEY_")
    }
    if (previous == null || switchProfileShortcutModifier != previous.switchProfileShortcutModifier) {
        config.switchProfileShortcutKeyModifier = normalizeShortcutModifier(switchProfileShortcutModifier)
    }
    if (previous == null || blockKeyboardShortcutKey != previous.blockKeyboardShortcutKey) {
        config.blockKeyboardShortcutKey = normalizeShortcutKey(blockKeyboardShortcutKey, fallback = "KEY_")
    }
    if (previous == null || blockKeyboardShortcutModifier != previous.blockKeyboardShortcutModifier) {
        config.blockKeyboardShortcutKeyModifier = normalizeShortcutModifier(blockKeyboardShortcutModifier)
    }
    if (previous == null || mouseAimShortcutKey != previous.mouseAimShortcutKey) {
        config.mouseAimShortcutKey = normalizeShortcutKey(mouseAimShortcutKey, allowEmpty = true)
    }
    config.applySharedPrefs()
}

private enum class ShortcutEditTarget {
    PAUSE_RESUME,
    LAUNCH_EDITOR,
    SWITCH_PROFILE,
    BLOCK_KEYBOARD,
    MOUSE_AIM,
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun SettingsScreen(
    state: SettingsUiState,
    onStateChange: (SettingsUiState) -> Unit,
    onCommitState: (SettingsUiState) -> Unit = onStateChange,
    isRootMode: Boolean = true,
    isServiceActive: Boolean = false,
    onOpenDrawer: (() -> Unit)? = null,
    onServiceStatusClick: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val scrollBehavior = TopAppBarDefaults.enterAlwaysScrollBehavior()
    val listState = rememberLazyListState()
    var editingShortcut by remember { mutableStateOf<ShortcutEditTarget?>(null) }

    val updateAndCommit: (SettingsUiState) -> Unit = { updated ->
        onStateChange(updated)
        if (onCommitState !== onStateChange) {
            onCommitState(updated)
        }
    }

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
                                updateAndCommit(state.copy(disableAutoProfiling = it))
                            },
                        )
                        SettingsDivider()
                        SettingsSwitchRow(
                            title = stringResource(R.string.open_editor_as_overlay),
                            description = stringResource(R.string.settings_editor_overlay_desc),
                            checked = state.editorOverlay,
                            onCheckedChange = {
                                updateAndCommit(state.copy(editorOverlay = it))
                            },
                        )
                        SettingsDivider()
                        SettingsSwitchRow(
                            title = stringResource(R.string.show_controls_on_screen),
                            description = stringResource(R.string.settings_show_controls_desc),
                            checked = state.showControls,
                            onCheckedChange = {
                                updateAndCommit(state.copy(showControls = it))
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
                            valueRange = OPACITY_MIN..OPACITY_MAX,
                            enabled = state.showControls,
                            onValueChange = {
                                onStateChange(state.copy(showControlsOpacity = it.coerceIn(OPACITY_MIN, OPACITY_MAX)))
                            },
                            onValueChangeFinished = { finalVal ->
                                onCommitState(state.copy(showControlsOpacity = finalVal.coerceIn(OPACITY_MIN, OPACITY_MAX)))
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
                            valueRange = FLOATING_KEYS_SIZE_MIN..FLOATING_KEYS_SIZE_MAX,
                            onValueChange = {
                                onStateChange(
                                    state.copy(
                                        floatingKeysSize = it.coerceIn(FLOATING_KEYS_SIZE_MIN, FLOATING_KEYS_SIZE_MAX),
                                    ),
                                )
                            },
                            onValueChangeFinished = { finalVal ->
                                onCommitState(
                                    state.copy(
                                        floatingKeysSize = finalVal.coerceIn(
                                            FLOATING_KEYS_SIZE_MIN,
                                            FLOATING_KEYS_SIZE_MAX,
                                        ),
                                    ),
                                )
                            },
                        )
                        if (isRootMode) {
                            SettingsDivider()
                            SettingsSwitchRow(
                                title = stringResource(R.string.block_keyboard_input),
                                description = stringResource(R.string.settings_block_keyboard_desc),
                                checked = state.blockKeyboardInput,
                                onCheckedChange = {
                                    updateAndCommit(state.copy(blockKeyboardInput = it))
                                },
                            )
                        }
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
                            valueRange = MOUSE_SENSITIVITY_MIN..MOUSE_SENSITIVITY_MAX,
                            onValueChange = {
                                onStateChange(
                                    state.copy(
                                        mouseSensitivity = it.coerceIn(MOUSE_SENSITIVITY_MIN, MOUSE_SENSITIVITY_MAX),
                                    ),
                                )
                            },
                            onValueChangeFinished = { finalVal ->
                                onCommitState(
                                    state.copy(
                                        mouseSensitivity = finalVal.coerceIn(
                                            MOUSE_SENSITIVITY_MIN,
                                            MOUSE_SENSITIVITY_MAX,
                                        ),
                                    ),
                                )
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
                            valueRange = SCROLL_SPEED_MIN..SCROLL_SPEED_MAX,
                            onValueChange = {
                                onStateChange(
                                    state.copy(scrollSpeed = it.coerceIn(SCROLL_SPEED_MIN, SCROLL_SPEED_MAX)),
                                )
                            },
                            onValueChangeFinished = { finalVal ->
                                onCommitState(
                                    state.copy(scrollSpeed = finalVal.coerceIn(SCROLL_SPEED_MIN, SCROLL_SPEED_MAX)),
                                )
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
                                updateAndCommit(state.copy(ctrlDragMouseGesture = it))
                            },
                        )
                        SettingsSwitchRow(
                            title = stringResource(R.string.mouse_wheel),
                            description = null,
                            checked = state.ctrlMouseWheelZoom,
                            onCheckedChange = {
                                updateAndCommit(state.copy(ctrlMouseWheelZoom = it))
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
                                updateAndCommit(state.copy(rightClickMouseAim = it))
                            },
                        )
                        SettingsSwitchRow(
                            title = stringResource(R.string.key_grave),
                            description = null,
                            checked = state.keyGraveMouseAim,
                            onCheckedChange = {
                                updateAndCommit(state.copy(keyGraveMouseAim = it))
                            },
                        )
                        SettingsDivider()
                        SettingsSwitchRow(
                            title = stringResource(R.string.settings_mouse_aim_toggle),
                            description = stringResource(R.string.settings_mouse_aim_toggle_desc),
                            checked = state.mouseAimToggle,
                            onCheckedChange = {
                                updateAndCommit(state.copy(mouseAimToggle = it))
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
                                        updateAndCommit(state.copy(touchpadInputMode = mode))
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
                            valueRange = SWIPE_DELAY_MIN.toFloat()..SWIPE_DELAY_MAX.toFloat(),
                            onValueChange = {
                                onStateChange(
                                    state.copy(swipeDelayMs = it.roundToInt().coerceIn(SWIPE_DELAY_MIN, SWIPE_DELAY_MAX)),
                                )
                            },
                            onValueChangeFinished = { finalVal ->
                                onCommitState(
                                    state.copy(
                                        swipeDelayMs = finalVal.roundToInt().coerceIn(SWIPE_DELAY_MIN, SWIPE_DELAY_MAX),
                                    ),
                                )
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
                            valueRange = SHIFT_TRANSITION_MIN.toFloat()..SHIFT_TRANSITION_MAX.toFloat(),
                            steps = SHIFT_TRANSITION_SLIDER_STEPS,
                            onValueChange = {
                                onStateChange(state.copy(shiftTransitionMs = snapShiftTransitionMs(it.roundToInt())))
                            },
                            onValueChangeFinished = { finalVal ->
                                onCommitState(
                                    state.copy(shiftTransitionMs = snapShiftTransitionMs(finalVal.roundToInt())),
                                )
                            },
                        )
                        SettingsDivider()
                        SettingsSwitchRow(
                            title = stringResource(R.string.touch_jitter),
                            description = null,
                            checked = state.touchJitter,
                            onCheckedChange = {
                                updateAndCommit(state.copy(touchJitter = it))
                            },
                        )
                        SettingsSliderRow(
                            title = stringResource(R.string.touch_jitter_spread),
                            valueLabel = stringResource(
                                R.string.settings_px_value,
                                state.touchJitterSpread.roundToInt(),
                            ),
                            value = state.touchJitterSpread,
                            valueRange = TOUCH_JITTER_SPREAD_MIN..TOUCH_JITTER_SPREAD_MAX,
                            steps = TOUCH_JITTER_SPREAD_SLIDER_STEPS,
                            enabled = state.touchJitter,
                            onValueChange = {
                                onStateChange(state.copy(touchJitterSpread = snapTouchJitterSpread(it)))
                            },
                            onValueChangeFinished = { finalVal ->
                                onCommitState(state.copy(touchJitterSpread = snapTouchJitterSpread(finalVal)))
                            },
                        )
                    }
                }

                item(key = "shortcuts") {
                    SettingsSectionCard(
                        title = stringResource(R.string.settings_section_shortcuts),
                        icon = Icons.Default.Keyboard,
                    ) {
                        ShortcutEditorRow(
                            label = stringResource(R.string.settings_shortcut_pause_resume),
                            modifierValue = state.pauseResumeShortcutModifier,
                            shortcutKey = state.pauseResumeShortcutKey,
                            onModifierChange = { mod ->
                                updateAndCommit(state.copy(pauseResumeShortcutModifier = mod))
                            },
                            onEditKeyClick = { editingShortcut = ShortcutEditTarget.PAUSE_RESUME },
                        )
                        SettingsDivider()
                        ShortcutEditorRow(
                            label = stringResource(R.string.settings_shortcut_launch_editor),
                            modifierValue = state.launchEditorShortcutModifier,
                            shortcutKey = state.launchEditorShortcutKey,
                            onModifierChange = { mod ->
                                updateAndCommit(state.copy(launchEditorShortcutModifier = mod))
                            },
                            onEditKeyClick = { editingShortcut = ShortcutEditTarget.LAUNCH_EDITOR },
                        )
                        SettingsDivider()
                        ShortcutEditorRow(
                            label = stringResource(R.string.settings_shortcut_switch_profile),
                            modifierValue = state.switchProfileShortcutModifier,
                            shortcutKey = state.switchProfileShortcutKey,
                            onModifierChange = { mod ->
                                updateAndCommit(state.copy(switchProfileShortcutModifier = mod))
                            },
                            onEditKeyClick = { editingShortcut = ShortcutEditTarget.SWITCH_PROFILE },
                        )
                        if (isRootMode) {
                            SettingsDivider()
                            ShortcutEditorRow(
                                label = stringResource(R.string.settings_shortcut_block_keyboard),
                                modifierValue = state.blockKeyboardShortcutModifier,
                                shortcutKey = state.blockKeyboardShortcutKey,
                                onModifierChange = { mod ->
                                    updateAndCommit(state.copy(blockKeyboardShortcutModifier = mod))
                                },
                                onEditKeyClick = { editingShortcut = ShortcutEditTarget.BLOCK_KEYBOARD },
                            )
                        }
                        SettingsDivider()
                        ShortcutEditorRow(
                            label = stringResource(R.string.settings_shortcut_mouse_aim),
                            modifierValue = null,
                            shortcutKey = state.mouseAimShortcutKey,
                            onModifierChange = null,
                            onEditKeyClick = { editingShortcut = ShortcutEditTarget.MOUSE_AIM },
                            onClearClick = if (state.mouseAimShortcutKey.isNotBlank()) {
                                { updateAndCommit(state.copy(mouseAimShortcutKey = "")) }
                            } else {
                                null
                            },
                        )
                    }
                }
            }
        }
    }

    editingShortcut?.let { target ->
        val (labelRes, currentKey, allowEmpty, allowMouseButtons) = when (target) {
            ShortcutEditTarget.PAUSE_RESUME -> Quadruple(
                R.string.settings_shortcut_pause_resume,
                state.pauseResumeShortcutKey,
                false,
                false,
            )
            ShortcutEditTarget.LAUNCH_EDITOR -> Quadruple(
                R.string.settings_shortcut_launch_editor,
                state.launchEditorShortcutKey,
                false,
                false,
            )
            ShortcutEditTarget.SWITCH_PROFILE -> Quadruple(
                R.string.settings_shortcut_switch_profile,
                state.switchProfileShortcutKey,
                false,
                false,
            )
            ShortcutEditTarget.BLOCK_KEYBOARD -> Quadruple(
                R.string.settings_shortcut_block_keyboard,
                state.blockKeyboardShortcutKey,
                false,
                false,
            )
            ShortcutEditTarget.MOUSE_AIM -> Quadruple(
                R.string.settings_shortcut_mouse_aim,
                state.mouseAimShortcutKey,
                true,
                true,
            )
        }

        ShortcutKeyEditDialog(
            shortcutLabel = stringResource(labelRes),
            initialKey = currentKey,
            allowEmpty = allowEmpty,
            allowMouseButtons = allowMouseButtons,
            onDismiss = { editingShortcut = null },
            onSave = { normalizedKey ->
                val updated = when (target) {
                    ShortcutEditTarget.PAUSE_RESUME -> state.copy(
                        pauseResumeShortcutKey = normalizeShortcutKey(
                            normalizedKey,
                            fallback = state.pauseResumeShortcutKey,
                        ),
                    )
                    ShortcutEditTarget.LAUNCH_EDITOR -> state.copy(
                        launchEditorShortcutKey = normalizeShortcutKey(
                            normalizedKey,
                            fallback = state.launchEditorShortcutKey,
                        ),
                    )
                    ShortcutEditTarget.SWITCH_PROFILE -> state.copy(
                        switchProfileShortcutKey = normalizeShortcutKey(
                            normalizedKey,
                            fallback = state.switchProfileShortcutKey,
                        ),
                    )
                    ShortcutEditTarget.BLOCK_KEYBOARD -> state.copy(
                        blockKeyboardShortcutKey = normalizeShortcutKey(
                            normalizedKey,
                            fallback = state.blockKeyboardShortcutKey,
                        ),
                    )
                    ShortcutEditTarget.MOUSE_AIM -> state.copy(
                        mouseAimShortcutKey = normalizeShortcutKey(normalizedKey, allowEmpty = true),
                    )
                }
                updateAndCommit(updated)
                editingShortcut = null
            },
        )
    }
}

private data class Quadruple<A, B, C, D>(
    val first: A,
    val second: B,
    val third: C,
    val fourth: D,
)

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
    steps: Int = 0,
    enabled: Boolean = true,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: (Float) -> Unit = {},
) {
    var pendingValue by remember { mutableStateOf<Float?>(null) }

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
            onValueChange = { updated ->
                pendingValue = updated
                onValueChange(updated)
            },
            onValueChangeFinished = {
                val finalValue = (pendingValue ?: value).coerceIn(valueRange.start, valueRange.endInclusive)
                pendingValue = null
                onValueChangeFinished(finalValue)
            },
            valueRange = valueRange,
            steps = steps,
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ShortcutEditorRow(
    label: String,
    modifierValue: String?,
    shortcutKey: String,
    onModifierChange: ((String) -> Unit)?,
    onEditKeyClick: () -> Unit,
    onClearClick: (() -> Unit)? = null,
) {
    val keyLabel = formatShortcutKeyLabel(shortcutKey)
    val displayKey = if (keyLabel.isEmpty()) {
        stringResource(R.string.settings_shortcut_unset)
    } else {
        keyLabel
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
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
            OutlinedButton(
                onClick = onEditKeyClick,
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(1.dp, KeymapperTheme.Border),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Edit,
                    contentDescription = null,
                    tint = KeymapperTheme.Accent,
                    modifier = Modifier.size(14.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = displayKey,
                    color = if (keyLabel.isEmpty()) KeymapperTheme.TextSecondary else KeymapperTheme.TextPrimary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        if (modifierValue != null && onModifierChange != null) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val modifiers = listOf(
                    KeymapConfig.KEY_CTRL to R.string.settings_shortcut_modifier_ctrl,
                    KeymapConfig.KEY_ALT to R.string.settings_shortcut_modifier_alt,
                )
                modifiers.forEach { (mod, modLabelRes) ->
                    val selected = normalizeShortcutModifier(modifierValue) == mod
                    FilterChip(
                        selected = selected,
                        onClick = { onModifierChange(mod) },
                        label = { Text(text = stringResource(modLabelRes)) },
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
        } else if (onClearClick != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(onClick = onClearClick) {
                    Text(
                        text = stringResource(R.string.settings_shortcut_clear),
                        color = KeymapperTheme.TextSecondary,
                    )
                }
            }
        }
    }
}

internal fun isShortcutFocusNavigationKey(keyCode: Int): Boolean = when (keyCode) {
    KeyEvent.KEYCODE_TAB,
    KeyEvent.KEYCODE_DPAD_UP,
    KeyEvent.KEYCODE_DPAD_DOWN,
    KeyEvent.KEYCODE_DPAD_LEFT,
    KeyEvent.KEYCODE_DPAD_RIGHT,
    KeyEvent.KEYCODE_DPAD_CENTER,
    KeyEvent.KEYCODE_SHIFT_LEFT,
    KeyEvent.KEYCODE_SHIFT_RIGHT,
    KeyEvent.KEYCODE_CTRL_LEFT,
    KeyEvent.KEYCODE_CTRL_RIGHT,
    KeyEvent.KEYCODE_ALT_LEFT,
    KeyEvent.KEYCODE_ALT_RIGHT -> true
    else -> false
}

internal fun resolveCapturedShortcutKeyOrNull(
    action: Int,
    keyCode: Int,
    deviceId: Int,
    nativeEvent: KeyEvent? = null,
): String? {
    if (action != KeyEvent.ACTION_DOWN ||
        deviceId == KeyCharacterMap.VIRTUAL_KEYBOARD ||
        isShortcutFocusNavigationKey(keyCode)
    ) {
        return null
    }
    return KeyUtils.resolveKeyName(keyCode, nativeEvent)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ShortcutKeyEditDialog(
    shortcutLabel: String,
    initialKey: String,
    allowEmpty: Boolean,
    allowMouseButtons: Boolean,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var draftKey by remember(initialKey) { mutableStateOf(formatShortcutKeyLabel(initialKey)) }
    val canSave = allowEmpty || draftKey.trim().isNotEmpty()

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = KeymapperTheme.Surface,
        title = {
            Text(
                text = stringResource(R.string.settings_shortcut_edit_title, shortcutLabel),
                color = KeymapperTheme.TextPrimary,
                fontWeight = FontWeight.SemiBold,
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .onPreviewKeyEvent { keyEvent ->
                        val nativeEvent = keyEvent.nativeKeyEvent
                        val resolved = resolveCapturedShortcutKeyOrNull(
                            action = nativeEvent.action,
                            keyCode = nativeEvent.keyCode,
                            deviceId = nativeEvent.deviceId,
                            nativeEvent = nativeEvent,
                        )
                        if (resolved != null) {
                            draftKey = resolved
                            return@onPreviewKeyEvent true
                        }
                        false
                    },
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = stringResource(R.string.settings_shortcut_edit_hint),
                    color = KeymapperTheme.TextSecondary,
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedTextField(
                    value = draftKey,
                    onValueChange = { input ->
                        draftKey = input.uppercase(Locale.ROOT).replace("KEY_", "")
                    },
                    label = { Text(text = stringResource(R.string.settings_shortcut_key_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = KeymapperTheme.TextPrimary,
                        unfocusedTextColor = KeymapperTheme.TextPrimary,
                        focusedBorderColor = KeymapperTheme.Accent,
                        unfocusedBorderColor = KeymapperTheme.Border,
                        focusedLabelColor = KeymapperTheme.Accent,
                        unfocusedLabelColor = KeymapperTheme.TextSecondary,
                    ),
                )
                if (allowMouseButtons) {
                    Text(
                        text = stringResource(R.string.settings_shortcut_mouse_buttons_hint),
                        color = KeymapperTheme.TextSecondary,
                        style = MaterialTheme.typography.labelMedium,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        val quickMouseButtons = listOf(
                            "MMB" to R.string.settings_shortcut_mmb,
                            "RMB" to R.string.settings_shortcut_rmb,
                        )
                        quickMouseButtons.forEach { (code, buttonLabelRes) ->
                            val selected = draftKey.equals(code, ignoreCase = true)
                            FilterChip(
                                selected = selected,
                                onClick = { draftKey = code },
                                label = { Text(text = stringResource(buttonLabelRes)) },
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
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(draftKey) },
                enabled = canSave,
            ) {
                Text(
                    text = stringResource(R.string.save),
                    color = if (canSave) KeymapperTheme.Accent else KeymapperTheme.TextSecondary,
                )
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (allowEmpty && draftKey.isNotBlank()) {
                    TextButton(onClick = { draftKey = "" }) {
                        Text(
                            text = stringResource(R.string.settings_shortcut_clear),
                            color = KeymapperTheme.TextSecondary,
                        )
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text(
                        text = stringResource(R.string.cancel),
                        color = KeymapperTheme.TextSecondary,
                    )
                }
            }
        },
    )
}

@Composable
private fun SettingsDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(vertical = 4.dp),
        color = KeymapperTheme.Border,
    )
}
