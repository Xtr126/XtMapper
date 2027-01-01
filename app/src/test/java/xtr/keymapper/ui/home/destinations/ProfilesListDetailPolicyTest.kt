package xtr.keymapper.ui.home.destinations

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import xtr.keymapper.ui.home.GameProfile

class ProfilesListDetailPolicyTest {

    private fun sampleProfile(
        id: String,
        isActive: Boolean = false,
        isEnabled: Boolean = true,
    ): GameProfile = GameProfile(
        id = id,
        appName = "App $id",
        packageName = "com.example.$id",
        isActive = isActive,
        isEnabled = isEnabled,
        keyCount = 10,
    )

    @Test
    fun layoutForWidthDpMapsCompactAndTwoPaneBreakpoints() {
        listOf(0, 320, 411, 599).forEach { widthDp ->
            assertEquals(
                "Expected compact single-pane layout for widthDp=$widthDp",
                ProfilesPaneLayout.COMPACT_SINGLE_PANE,
                ProfilesListDetailPolicy.layoutForWidthDp(widthDp),
            )
        }

        listOf(600, 720, 840, 1280).forEach { widthDp ->
            assertEquals(
                "Expected two-pane layout for widthDp=$widthDp",
                ProfilesPaneLayout.TWO_PANE,
                ProfilesListDetailPolicy.layoutForWidthDp(widthDp),
            )
        }
    }

    @Test
    fun resolveSelectedProfileIdPreservesSavedSelectionWhenPresent() {
        val profiles = listOf(
            sampleProfile("default", isActive = true),
            sampleProfile("game-a"),
            sampleProfile("game-b"),
        )

        assertEquals(
            "game-b",
            ProfilesListDetailPolicy.resolveSelectedProfileId(profiles, savedSelectedId = "game-b"),
        )
        assertEquals(
            "game-b",
            ProfilesListDetailPolicy.resolveSelectedProfile(profiles, savedSelectedId = "game-b")?.id,
        )
    }

    @Test
    fun resolveSelectedProfileIdFallsBackToActiveProfileWhenSavedIsMissingOrDeleted() {
        val profiles = listOf(
            sampleProfile("default"),
            sampleProfile("game-a", isActive = true),
            sampleProfile("game-b"),
        )

        assertEquals(
            "game-a",
            ProfilesListDetailPolicy.resolveSelectedProfileId(profiles, savedSelectedId = null),
        )
        assertEquals(
            "game-a",
            ProfilesListDetailPolicy.resolveSelectedProfileId(profiles, savedSelectedId = "deleted-id"),
        )
    }

    @Test
    fun resolveSelectedProfileIdFallsBackToFirstProfileWhenNoneActive() {
        val profiles = listOf(
            sampleProfile("first"),
            sampleProfile("second"),
        )

        assertEquals(
            "first",
            ProfilesListDetailPolicy.resolveSelectedProfileId(profiles, savedSelectedId = null),
        )
        assertEquals(
            "first",
            ProfilesListDetailPolicy.resolveSelectedProfileId(profiles, savedSelectedId = "missing"),
        )
    }

    @Test
    fun resolveSelectedProfileIdReturnsNullWhenProfilesEmpty() {
        assertNull(
            ProfilesListDetailPolicy.resolveSelectedProfileId(emptyList(), savedSelectedId = "default"),
        )
        assertNull(
            ProfilesListDetailPolicy.resolveSelectedProfile(emptyList(), savedSelectedId = "default"),
        )
    }

    @Test
    fun resolveCompactPaneRequiresNonEmptyProfilesDetailFlagAndSelection() {
        val profiles = listOf(sampleProfile("default", isActive = true))

        assertEquals(
            ProfilesCompactPane.DETAIL,
            ProfilesListDetailPolicy.resolveCompactPane(
                profiles = profiles,
                isDetailOpen = true,
                resolvedSelectedId = "default",
            ),
        )
        assertEquals(
            ProfilesCompactPane.LIST,
            ProfilesListDetailPolicy.resolveCompactPane(
                profiles = profiles,
                isDetailOpen = false,
                resolvedSelectedId = "default",
            ),
        )
        assertEquals(
            ProfilesCompactPane.LIST,
            ProfilesListDetailPolicy.resolveCompactPane(
                profiles = profiles,
                isDetailOpen = true,
                resolvedSelectedId = null,
            ),
        )
        assertEquals(
            ProfilesCompactPane.LIST,
            ProfilesListDetailPolicy.resolveCompactPane(
                profiles = emptyList(),
                isDetailOpen = true,
                resolvedSelectedId = "default",
            ),
        )
    }

    @Test
    fun shouldHandleBackToListOnlyInCompactDetailPane() {
        assertTrue(
            ProfilesListDetailPolicy.shouldHandleBackToList(
                layout = ProfilesPaneLayout.COMPACT_SINGLE_PANE,
                compactPane = ProfilesCompactPane.DETAIL,
            ),
        )
        assertFalse(
            ProfilesListDetailPolicy.shouldHandleBackToList(
                layout = ProfilesPaneLayout.COMPACT_SINGLE_PANE,
                compactPane = ProfilesCompactPane.LIST,
            ),
        )
        assertFalse(
            ProfilesListDetailPolicy.shouldHandleBackToList(
                layout = ProfilesPaneLayout.TWO_PANE,
                compactPane = ProfilesCompactPane.DETAIL,
            ),
        )
        assertFalse(
            ProfilesListDetailPolicy.shouldHandleBackToList(
                layout = ProfilesPaneLayout.TWO_PANE,
                compactPane = ProfilesCompactPane.LIST,
            ),
        )
    }
}
