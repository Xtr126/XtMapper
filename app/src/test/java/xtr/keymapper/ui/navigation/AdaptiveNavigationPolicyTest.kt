package xtr.keymapper.ui.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AdaptiveNavigationPolicyTest {

    private val expectedAllDestinations = listOf(
        XtDestination.Status,
        XtDestination.Profiles,
        XtDestination.VirtualDesktop,
        XtDestination.Hardware,
        XtDestination.ImportExport,
        XtDestination.Logs,
        XtDestination.Settings,
        XtDestination.Help,
    )

    private val expectedCompactPrimaryDestinations = listOf(
        XtDestination.Status,
        XtDestination.Profiles,
        XtDestination.VirtualDesktop,
        XtDestination.Hardware,
    )

    @Test
    fun layoutForWidthDpMapsBreakpointsCorrectly() {
        listOf(0, 320, 411, 599).forEach { widthDp ->
            assertEquals(
                "Expected compact layout for widthDp=$widthDp",
                AdaptiveNavLayout.COMPACT_BAR_WITH_MODAL_DRAWER,
                AdaptiveNavigationPolicy.layoutForWidthDp(widthDp),
            )
        }

        listOf(600, 673, 839).forEach { widthDp ->
            assertEquals(
                "Expected medium rail layout for widthDp=$widthDp",
                AdaptiveNavLayout.MEDIUM_RAIL,
                AdaptiveNavigationPolicy.layoutForWidthDp(widthDp),
            )
        }

        listOf(840, 1280, 1920).forEach { widthDp ->
            assertEquals(
                "Expected expanded permanent drawer layout for widthDp=$widthDp",
                AdaptiveNavLayout.EXPANDED_PERMANENT_DRAWER,
                AdaptiveNavigationPolicy.layoutForWidthDp(widthDp),
            )
        }
    }

    @Test
    fun visiblePrimaryDestinationsMatchLayout() {
        assertEquals(
            expectedCompactPrimaryDestinations,
            AdaptiveNavigationPolicy.visiblePrimaryDestinations(
                AdaptiveNavLayout.COMPACT_BAR_WITH_MODAL_DRAWER,
            ),
        )
        assertEquals(
            expectedAllDestinations,
            AdaptiveNavigationPolicy.visiblePrimaryDestinations(AdaptiveNavLayout.MEDIUM_RAIL),
        )
        assertEquals(
            expectedAllDestinations,
            AdaptiveNavigationPolicy.visiblePrimaryDestinations(
                AdaptiveNavLayout.EXPANDED_PERMANENT_DRAWER,
            ),
        )
    }

    @Test
    fun drawerDestinationsContainAllDestinationsInOrder() {
        assertEquals(expectedAllDestinations, AdaptiveNavigationPolicy.drawerDestinations())
    }

    @Test
    fun usesModalDrawerOnlyForCompactLayout() {
        assertTrue(
            AdaptiveNavigationPolicy.usesModalDrawer(
                AdaptiveNavLayout.COMPACT_BAR_WITH_MODAL_DRAWER,
            ),
        )
        assertFalse(AdaptiveNavigationPolicy.usesModalDrawer(AdaptiveNavLayout.MEDIUM_RAIL))
        assertFalse(
            AdaptiveNavigationPolicy.usesModalDrawer(
                AdaptiveNavLayout.EXPANDED_PERMANENT_DRAWER,
            ),
        )
    }

    @Test
    fun byShortcutIndexMatchesAllDestinationsAndReturnsNullOutOfRange() {
        assertEquals(expectedAllDestinations, XtDestination.allDestinations)
        expectedAllDestinations.forEachIndexed { zeroBasedIndex, destination ->
            val shortcutIndex = zeroBasedIndex + 1
            assertEquals(
                "Expected shortcutIndex=$shortcutIndex to map to $destination",
                destination,
                XtDestination.byShortcutIndex(shortcutIndex),
            )
        }

        assertNull(XtDestination.byShortcutIndex(0))
        assertNull(XtDestination.byShortcutIndex(9))
        assertNull(XtDestination.byShortcutIndex(-1))
    }
}
