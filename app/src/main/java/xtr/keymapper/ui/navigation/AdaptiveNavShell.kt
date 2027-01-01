package xtr.keymapper.ui.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.PermanentDrawerSheet
import androidx.compose.material3.PermanentNavigationDrawer
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffoldLayout
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteType
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import androidx.window.core.layout.WindowSizeClass
import kotlinx.coroutines.launch
import xtr.keymapper.R
import xtr.keymapper.ui.home.KeymapperTheme

@Composable
internal fun AdaptiveNavShell(
    isServiceActive: Boolean,
    initialDestination: XtDestination = XtDestination.Profiles,
    initialDrawerOpen: Boolean = false,
    onToggleServiceShortcut: () -> Unit = {},
    onAddProfileShortcut: () -> Unit = {},
    onServiceStatusPillClick: () -> Unit = {},
    onRegisterShortcutHandler: (((XtShortcutAction) -> Boolean)?) -> Unit = {},
    rootModifier: Modifier = Modifier,
    backStack: NavBackStack<NavKey> = rememberNavBackStack(initialDestination),
    destinationContent: @Composable (
        destination: XtDestination,
        onOpenDrawer: (() -> Unit)?,
        navigateTo: (XtDestination) -> Unit,
    ) -> Unit,
) {
    val windowSizeClass = currentWindowAdaptiveInfo().windowSizeClass
    val widthDp = when {
        windowSizeClass.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_EXPANDED_LOWER_BOUND) ->
            AdaptiveNavigationPolicy.EXPANDED_BREAKPOINT_DP
        windowSizeClass.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND) ->
            AdaptiveNavigationPolicy.MEDIUM_BREAKPOINT_DP
        else -> 0
    }
    val navLayout = AdaptiveNavigationPolicy.layoutForWidthDp(widthDp)
    val usesModalDrawer = AdaptiveNavigationPolicy.usesModalDrawer(navLayout)
    val suiteType = when (navLayout) {
        AdaptiveNavLayout.COMPACT_BAR_WITH_MODAL_DRAWER -> NavigationSuiteType.NavigationBar
        AdaptiveNavLayout.MEDIUM_RAIL -> NavigationSuiteType.NavigationRail
        AdaptiveNavLayout.EXPANDED_PERMANENT_DRAWER -> NavigationSuiteType.NavigationDrawer
    }

    val currentDestination = (backStack.lastOrNull() as? XtDestination) ?: initialDestination
    val drawerState = rememberDrawerState(
        initialValue = if (initialDrawerOpen && usesModalDrawer) {
            DrawerValue.Open
        } else {
            DrawerValue.Closed
        }
    )
    val scope = rememberCoroutineScope()

    LaunchedEffect(usesModalDrawer, initialDrawerOpen) {
        if (!usesModalDrawer) {
            if (drawerState.currentValue != DrawerValue.Closed || drawerState.targetValue != DrawerValue.Closed) {
                drawerState.snapTo(DrawerValue.Closed)
            }
        } else if (initialDrawerOpen) {
            drawerState.open()
        }
    }

    val currentInitialDestination by rememberUpdatedState(initialDestination)
    val currentOnAddProfileShortcut by rememberUpdatedState(onAddProfileShortcut)
    val currentOnToggleServiceShortcut by rememberUpdatedState(onToggleServiceShortcut)

    val navigateTo: (XtDestination) -> Unit = { target ->
        val activeDestination = (backStack.lastOrNull() as? XtDestination) ?: currentInitialDestination
        if (target != activeDestination) {
            backStack.clear()
            backStack.add(target)
        }
    }

    val dispatchShortcutAction: (XtShortcutAction) -> Unit = { action ->
        when (action) {
            is XtShortcutAction.Navigate -> {
                if (drawerState.isOpen || drawerState.targetValue == DrawerValue.Open) {
                    scope.launch { drawerState.close() }
                }
                navigateTo(action.destination)
            }
            XtShortcutAction.AddProfile -> currentOnAddProfileShortcut()
            XtShortcutAction.ToggleService -> currentOnToggleServiceShortcut()
        }
    }
    val latestDispatchShortcutAction by rememberUpdatedState(dispatchShortcutAction)

    DisposableEffect(onRegisterShortcutHandler) {
        val dispatcher: (XtShortcutAction) -> Boolean = { action ->
            latestDispatchShortcutAction(action)
            true
        }
        onRegisterShortcutHandler(dispatcher)
        onDispose {
            onRegisterShortcutHandler(null)
        }
    }

    val view = LocalView.current

    val openDrawerCallback: (() -> Unit)? = if (usesModalDrawer) {
        { scope.launch { drawerState.open() } }
    } else {
        null
    }

    val content: @Composable () -> Unit = {
        NavDisplay(
            backStack = backStack,
            entryDecorators = listOf(rememberSaveableStateHolderNavEntryDecorator()),
            onBack = {
                if (backStack.size > 1) {
                    backStack.removeLastOrNull()
                }
            },
            entryProvider = { key ->
                val destination = (key as? XtDestination) ?: XtDestination.Profiles
                NavEntry(key = key) {
                    destinationContent(destination, openDrawerCallback, navigateTo)
                }
            },
        )
    }

    val shellContent: @Composable () -> Unit = {
        NavigationSuiteScaffoldLayout(
            layoutType = suiteType,
            navigationSuite = {
                when (navLayout) {
                    AdaptiveNavLayout.COMPACT_BAR_WITH_MODAL_DRAWER -> {
                        XtCompactNavigationBar(
                            currentDestination = currentDestination,
                            onSelectDestination = navigateTo,
                        )
                    }
                    AdaptiveNavLayout.MEDIUM_RAIL -> {
                        XtNavigationRail(
                            currentDestination = currentDestination,
                            isServiceActive = isServiceActive,
                            onSelectDestination = navigateTo,
                            onStatusClick = {
                                onServiceStatusPillClick()
                                navigateTo(XtDestination.Status)
                            },
                        )
                    }
                    AdaptiveNavLayout.EXPANDED_PERMANENT_DRAWER -> {
                        XtDrawerSheetContent(
                            currentDestination = currentDestination,
                            isServiceActive = isServiceActive,
                            onSelectDestination = navigateTo,
                            onStatusClick = {
                                onServiceStatusPillClick()
                                navigateTo(XtDestination.Status)
                            },
                            isPermanent = true,
                        )
                    }
                }
            },
            content = {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(KeymapperTheme.Background)
                ) {
                    content()
                }
            },
        )
    }

    Box(
        modifier = rootModifier
            .fillMaxSize()
            .xtKeyboardShortcuts(
                onAction = { action -> latestDispatchShortcutAction(action) },
                isTextInputFocused = { view.findFocus()?.onCheckIsTextEditor() == true },
            )
    ) {
        ModalNavigationDrawer(
            drawerState = drawerState,
            gesturesEnabled = usesModalDrawer && (drawerState.isOpen || currentDestination != XtDestination.Help),
            drawerContent = {
                if (usesModalDrawer) {
                    ModalDrawerSheet(
                        drawerState = drawerState,
                        drawerContainerColor = KeymapperTheme.Surface,
                        drawerContentColor = KeymapperTheme.TextPrimary,
                    ) {
                        XtDrawerItems(
                            currentDestination = currentDestination,
                            isServiceActive = isServiceActive,
                            onSelectDestination = { target ->
                                scope.launch { drawerState.close() }
                                navigateTo(target)
                            },
                            onStatusClick = {
                                scope.launch { drawerState.close() }
                                onServiceStatusPillClick()
                                navigateTo(XtDestination.Status)
                            },
                        )
                    }
                }
            },
            content = shellContent,
        )
    }
}

@Composable
private fun XtCompactNavigationBar(
    currentDestination: XtDestination,
    onSelectDestination: (XtDestination) -> Unit,
) {
    NavigationBar(
        containerColor = KeymapperTheme.Surface,
        contentColor = KeymapperTheme.TextPrimary,
    ) {
        AdaptiveNavigationPolicy.visiblePrimaryDestinations(
            AdaptiveNavLayout.COMPACT_BAR_WITH_MODAL_DRAWER
        ).forEach { destination ->
            val selected = destination == currentDestination
            NavigationBarItem(
                selected = selected,
                onClick = { onSelectDestination(destination) },
                icon = {
                    Icon(
                        imageVector = destination.icon,
                        contentDescription = stringResource(destination.labelRes),
                    )
                },
                label = {
                    Text(
                        text = stringResource(destination.labelRes),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = KeymapperTheme.Accent,
                    selectedTextColor = KeymapperTheme.Accent,
                    indicatorColor = KeymapperTheme.Accent.copy(alpha = 0.16f),
                    unselectedIconColor = KeymapperTheme.TextSecondary,
                    unselectedTextColor = KeymapperTheme.TextSecondary,
                ),
            )
        }
    }
}

@Composable
private fun XtNavigationRail(
    currentDestination: XtDestination,
    isServiceActive: Boolean,
    onSelectDestination: (XtDestination) -> Unit,
    onStatusClick: () -> Unit,
) {
    NavigationRail(
        containerColor = KeymapperTheme.Surface,
        contentColor = KeymapperTheme.TextPrimary,
        header = {
            Spacer(modifier = Modifier.height(8.dp))
            CompactServiceStatusDot(
                isServiceActive = isServiceActive,
                onClick = onStatusClick,
            )
            Spacer(modifier = Modifier.height(8.dp))
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            AdaptiveNavigationPolicy.visiblePrimaryDestinations(
                AdaptiveNavLayout.MEDIUM_RAIL
            ).forEach { destination ->
                val selected = destination == currentDestination
                val labelText = stringResource(destination.labelRes)
                XtTooltip(text = "$labelText (${destination.shortcutHint})") {
                    NavigationRailItem(
                        selected = selected,
                        onClick = { onSelectDestination(destination) },
                        icon = {
                            Icon(
                                imageVector = destination.icon,
                                contentDescription = labelText,
                            )
                        },
                        label = {
                            Text(
                                text = labelText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                fontSize = 11.sp,
                            )
                        },
                        colors = NavigationRailItemDefaults.colors(
                            selectedIconColor = KeymapperTheme.Accent,
                            selectedTextColor = KeymapperTheme.Accent,
                            indicatorColor = KeymapperTheme.Accent.copy(alpha = 0.16f),
                            unselectedIconColor = KeymapperTheme.TextSecondary,
                            unselectedTextColor = KeymapperTheme.TextSecondary,
                        ),
                    )
                }
            }
        }
    }
}

@Composable
private fun XtDrawerSheetContent(
    currentDestination: XtDestination,
    isServiceActive: Boolean,
    onSelectDestination: (XtDestination) -> Unit,
    onStatusClick: () -> Unit,
    isPermanent: Boolean,
) {
    if (isPermanent) {
        PermanentDrawerSheet(
            modifier = Modifier.width(280.dp),
            drawerContainerColor = KeymapperTheme.Surface,
            drawerContentColor = KeymapperTheme.TextPrimary,
        ) {
            XtDrawerItems(
                currentDestination = currentDestination,
                isServiceActive = isServiceActive,
                onSelectDestination = onSelectDestination,
                onStatusClick = onStatusClick,
            )
        }
    }
}

@Composable
private fun XtDrawerItems(
    currentDestination: XtDestination,
    isServiceActive: Boolean,
    onSelectDestination: (XtDestination) -> Unit,
    onStatusClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxHeight()
            .verticalScroll(rememberScrollState())
            .padding(vertical = 12.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.titleMedium,
                color = KeymapperTheme.TextPrimary,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            ServiceStatusPill(
                isServiceActive = isServiceActive,
                onClick = onStatusClick,
            )
        }

        HorizontalDivider(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            color = KeymapperTheme.Border,
        )

        DrawerSectionLabel(stringResource(R.string.nav_status_section_primary))
        XtDestination.primaryCompactDestinations.forEach { destination ->
            DrawerDestinationItem(
                destination = destination,
                selected = destination == currentDestination,
                onClick = { onSelectDestination(destination) },
            )
        }

        HorizontalDivider(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            color = KeymapperTheme.Border,
        )

        DrawerSectionLabel(stringResource(R.string.nav_status_section_tools))
        XtDestination.secondaryDrawerDestinations.forEach { destination ->
            DrawerDestinationItem(
                destination = destination,
                selected = destination == currentDestination,
                onClick = { onSelectDestination(destination) },
            )
        }
    }
}

@Composable
private fun DrawerSectionLabel(text: String) {
    Text(
        text = text,
        color = KeymapperTheme.TextSecondary,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(horizontal = 24.dp, vertical = 6.dp),
    )
}

@Composable
private fun DrawerDestinationItem(
    destination: XtDestination,
    selected: Boolean,
    onClick: () -> Unit,
) {
    NavigationDrawerItem(
        label = {
            Text(
                text = stringResource(destination.labelRes),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        icon = {
            Icon(
                imageVector = destination.icon,
                contentDescription = null,
            )
        },
        badge = {
            Text(
                text = destination.shortcutHint,
                fontSize = 10.sp,
                color = KeymapperTheme.TextSecondary,
            )
        },
        selected = selected,
        onClick = onClick,
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
        colors = NavigationDrawerItemDefaults.colors(
            selectedContainerColor = KeymapperTheme.Accent.copy(alpha = 0.16f),
            selectedIconColor = KeymapperTheme.Accent,
            selectedTextColor = KeymapperTheme.Accent,
            unselectedIconColor = KeymapperTheme.TextSecondary,
            unselectedTextColor = KeymapperTheme.TextPrimary,
        ),
    )
}

@Composable
internal fun ServiceStatusPill(
    isServiceActive: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val color = if (isServiceActive) KeymapperTheme.Success else KeymapperTheme.Error
    val label = stringResource(
        if (isServiceActive) R.string.nav_status_active_short else R.string.nav_status_inactive_short
    )
    XtTooltip(
        text = stringResource(R.string.tooltip_open_service_status),
        modifier = modifier,
    ) {
        Surface(
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .clickable(onClick = onClick),
            shape = RoundedCornerShape(50),
            color = color.copy(alpha = 0.16f),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .background(color, CircleShape)
                )
                Text(
                    text = label,
                    color = color,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

@Composable
internal fun CompactServiceStatusDot(
    isServiceActive: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val color = if (isServiceActive) KeymapperTheme.Success else KeymapperTheme.Error
    val description = stringResource(
        if (isServiceActive) R.string.service_active else R.string.service_inactive
    )
    XtTooltip(
        text = stringResource(R.string.tooltip_open_service_status),
        modifier = modifier,
    ) {
        Surface(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .semantics { contentDescription = description }
                .clickable(onClick = onClick),
            shape = CircleShape,
            color = color.copy(alpha = 0.16f),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Box(
                    modifier = Modifier
                        .size(12.dp)
                        .background(color, CircleShape)
                )
            }
        }
    }
}
