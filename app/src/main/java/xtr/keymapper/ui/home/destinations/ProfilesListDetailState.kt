package xtr.keymapper.ui.home.destinations

import xtr.keymapper.ui.home.GameProfile
import xtr.keymapper.ui.navigation.AdaptiveNavigationPolicy

internal enum class ProfilesPaneLayout {
    COMPACT_SINGLE_PANE,
    TWO_PANE,
}

internal enum class ProfilesCompactPane {
    LIST,
    DETAIL,
}

internal object ProfilesListDetailPolicy {
    const val TWO_PANE_BREAKPOINT_DP: Int = AdaptiveNavigationPolicy.MEDIUM_BREAKPOINT_DP

    fun layoutForWidthDp(widthDp: Int): ProfilesPaneLayout =
        if (widthDp >= TWO_PANE_BREAKPOINT_DP) {
            ProfilesPaneLayout.TWO_PANE
        } else {
            ProfilesPaneLayout.COMPACT_SINGLE_PANE
        }

    fun resolveSelectedProfileId(
        profiles: List<GameProfile>,
        savedSelectedId: String?,
    ): String? {
        if (profiles.isEmpty()) return null
        if (savedSelectedId != null && profiles.any { it.id == savedSelectedId }) {
            return savedSelectedId
        }
        return profiles.firstOrNull { it.isActive }?.id ?: profiles.first().id
    }

    fun resolveSelectedProfile(
        profiles: List<GameProfile>,
        savedSelectedId: String?,
    ): GameProfile? {
        val selectedId = resolveSelectedProfileId(profiles, savedSelectedId) ?: return null
        return profiles.firstOrNull { it.id == selectedId }
    }

    fun resolveCompactPane(
        profiles: List<GameProfile>,
        isDetailOpen: Boolean,
        resolvedSelectedId: String?,
    ): ProfilesCompactPane =
        if (profiles.isNotEmpty() && isDetailOpen && resolvedSelectedId != null) {
            ProfilesCompactPane.DETAIL
        } else {
            ProfilesCompactPane.LIST
        }

    fun shouldHandleBackToList(
        layout: ProfilesPaneLayout,
        compactPane: ProfilesCompactPane,
    ): Boolean = layout == ProfilesPaneLayout.COMPACT_SINGLE_PANE &&
        compactPane == ProfilesCompactPane.DETAIL
}
