package xtr.keymapper.ui.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeLayoutPolicyTest {

    @Test
    fun classifyWidth_compactBreakpoints() {
        assertEquals(HomeLayoutMode.COMPACT, HomeLayoutPolicy.classifyWidth(0))
        assertEquals(HomeLayoutMode.COMPACT, HomeLayoutPolicy.classifyWidth(360))
        assertEquals(HomeLayoutMode.COMPACT, HomeLayoutPolicy.classifyWidth(411))
        assertEquals(HomeLayoutMode.COMPACT, HomeLayoutPolicy.classifyWidth(599))
    }

    @Test
    fun classifyWidth_mediumBreakpoints() {
        assertEquals(HomeLayoutMode.MEDIUM, HomeLayoutPolicy.classifyWidth(600))
        assertEquals(HomeLayoutMode.MEDIUM, HomeLayoutPolicy.classifyWidth(673))
        assertEquals(HomeLayoutMode.MEDIUM, HomeLayoutPolicy.classifyWidth(760))
        assertEquals(HomeLayoutMode.MEDIUM, HomeLayoutPolicy.classifyWidth(839))
    }

    @Test
    fun classifyWidth_expandedBreakpoints() {
        assertEquals(HomeLayoutMode.EXPANDED, HomeLayoutPolicy.classifyWidth(840))
        assertEquals(HomeLayoutMode.EXPANDED, HomeLayoutPolicy.classifyWidth(1024))
        assertEquals(HomeLayoutMode.EXPANDED, HomeLayoutPolicy.classifyWidth(1280))
        assertEquals(HomeLayoutMode.EXPANDED, HomeLayoutPolicy.classifyWidth(1920))
    }

    @Test
    fun defaultCardsExpanded_onlyLargeScreensExpandedByDefault() {
        assertFalse(HomeLayoutPolicy.defaultCardsExpanded(HomeLayoutMode.COMPACT))
        assertTrue(HomeLayoutPolicy.defaultCardsExpanded(HomeLayoutMode.MEDIUM))
        assertTrue(HomeLayoutPolicy.defaultCardsExpanded(HomeLayoutMode.EXPANDED))
    }

    @Test
    fun contentMaxWidthDp_matchesLayoutModes() {
        assertNull(HomeLayoutPolicy.contentMaxWidthDp(HomeLayoutMode.COMPACT))
        assertEquals(760, HomeLayoutPolicy.contentMaxWidthDp(HomeLayoutMode.MEDIUM))
        assertEquals(1400, HomeLayoutPolicy.contentMaxWidthDp(HomeLayoutMode.EXPANDED))
    }

    @Test
    fun profileGridColumns_compactAlwaysTwo() {
        assertEquals(2, HomeLayoutPolicy.profileGridColumns(320, HomeLayoutMode.COMPACT))
        assertEquals(2, HomeLayoutPolicy.profileGridColumns(411, HomeLayoutMode.COMPACT))
        assertEquals(2, HomeLayoutPolicy.profileGridColumns(599, HomeLayoutMode.COMPACT))
    }

    @Test
    fun profileGridColumns_mediumScalesBetweenTwoAndThree() {
        assertEquals(2, HomeLayoutPolicy.profileGridColumns(600, HomeLayoutMode.MEDIUM))
        assertEquals(3, HomeLayoutPolicy.profileGridColumns(673, HomeLayoutMode.MEDIUM))
        assertEquals(3, HomeLayoutPolicy.profileGridColumns(760, HomeLayoutMode.MEDIUM))
        assertEquals(3, HomeLayoutPolicy.profileGridColumns(839, HomeLayoutMode.MEDIUM))
    }

    @Test
    fun profileGridColumns_expandedScalesWithRightPaneWidthAndCapsAtContainerMax() {
        // 840 - 380 - 16 - 32 = 412dp -> 2 columns
        assertEquals(2, HomeLayoutPolicy.profileGridColumns(840, HomeLayoutMode.EXPANDED))
        // 1080 - 380 - 16 - 32 = 652dp -> 3 columns
        assertEquals(3, HomeLayoutPolicy.profileGridColumns(1080, HomeLayoutMode.EXPANDED))
        // 1280 - 380 - 16 - 32 = 852dp -> 4 columns
        assertEquals(4, HomeLayoutPolicy.profileGridColumns(1280, HomeLayoutMode.EXPANDED))
        // Capped at container max 1400dp: 1400 - 380 - 16 - 32 = 972dp -> 4 columns
        assertEquals(4, HomeLayoutPolicy.profileGridColumns(1920, HomeLayoutMode.EXPANDED))
    }
}
