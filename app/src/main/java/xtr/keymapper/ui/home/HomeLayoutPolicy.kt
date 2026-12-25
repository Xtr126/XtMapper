package xtr.keymapper.ui.home

internal enum class HomeLayoutMode {
    COMPACT,
    MEDIUM,
    EXPANDED,
}

internal object HomeLayoutPolicy {
    const val MEDIUM_MIN_WIDTH_DP = 600
    const val EXPANDED_MIN_WIDTH_DP = 840

    const val MEDIUM_CONTENT_MAX_WIDTH_DP = 760
    const val EXPANDED_CONTENT_MAX_WIDTH_DP = 1400
    const val EXPANDED_LEFT_PANE_WIDTH_DP = 380
    const val EXPANDED_PANE_GAP_DP = 16
    const val HORIZONTAL_PADDING_DP = 16
    const val GRID_ITEM_MIN_WIDTH_DP = 200
    const val GRID_ITEM_SPACING_DP = 12
    const val FAB_BOTTOM_CLEARANCE_DP = 88

    private const val COMPACT_COLUMNS = 2
    private const val MEDIUM_MAX_COLUMNS = 3
    private const val EXPANDED_MAX_COLUMNS = 5

    fun classifyWidth(widthDp: Int): HomeLayoutMode = when {
        widthDp >= EXPANDED_MIN_WIDTH_DP -> HomeLayoutMode.EXPANDED
        widthDp >= MEDIUM_MIN_WIDTH_DP -> HomeLayoutMode.MEDIUM
        else -> HomeLayoutMode.COMPACT
    }

    fun defaultCardsExpanded(mode: HomeLayoutMode): Boolean =
        mode != HomeLayoutMode.COMPACT

    fun contentMaxWidthDp(mode: HomeLayoutMode): Int? = when (mode) {
        HomeLayoutMode.COMPACT -> null
        HomeLayoutMode.MEDIUM -> MEDIUM_CONTENT_MAX_WIDTH_DP
        HomeLayoutMode.EXPANDED -> EXPANDED_CONTENT_MAX_WIDTH_DP
    }

    fun profileGridColumns(containerWidthDp: Int, mode: HomeLayoutMode): Int {
        if (mode == HomeLayoutMode.COMPACT) return COMPACT_COLUMNS

        val effectiveWidth = contentMaxWidthDp(mode)
            ?.let { minOf(containerWidthDp, it) }
            ?: containerWidthDp

        val gridAvailableWidth = when (mode) {
            HomeLayoutMode.EXPANDED ->
                (effectiveWidth - EXPANDED_LEFT_PANE_WIDTH_DP - EXPANDED_PANE_GAP_DP - (HORIZONTAL_PADDING_DP * 2))
                    .coerceAtLeast(GRID_ITEM_MIN_WIDTH_DP)
            HomeLayoutMode.MEDIUM ->
                (effectiveWidth - (HORIZONTAL_PADDING_DP * 2))
                    .coerceAtLeast(GRID_ITEM_MIN_WIDTH_DP)
            HomeLayoutMode.COMPACT -> return COMPACT_COLUMNS
        }

        val maxColumns = when (mode) {
            HomeLayoutMode.COMPACT -> COMPACT_COLUMNS
            HomeLayoutMode.MEDIUM -> MEDIUM_MAX_COLUMNS
            HomeLayoutMode.EXPANDED -> EXPANDED_MAX_COLUMNS
        }

        val computed = (gridAvailableWidth + GRID_ITEM_SPACING_DP) /
            (GRID_ITEM_MIN_WIDTH_DP + GRID_ITEM_SPACING_DP)
        return computed.coerceIn(COMPACT_COLUMNS, maxColumns)
    }
}
