package im.majo.mikufans.feats.export.ui

/**
 * Pure placement and visibility rules for the 3.20.4 detail-page export action.
 *
 * Device hierarchy (`research/player-controls.md`, `verification.md` round 12)
 * shows two independent bars:
 * - `nav_top_bar` carries listen/cast/overflow. Those actions stay VISIBLE even
 *   when the page collapses into the pink "continue play" bar, so the native
 *   toolbar alone cannot decide visibility.
 * - `video_area` -> `control_container` carries the half-screen player widgets
 *   (`gemini_halfscreen_play`, `gemini_halfscreen_seekbar`, ...), which are
 *   INVISIBLE/zero-sized until the expanded player controls are summoned.
 *
 * The module entry is shown only when the native toolbar anchor is on screen and
 * the expanded player widget is on screen with non-zero area below that toolbar,
 * in the same window. A missing player widget yields GONE (no injection).
 * No comment tab, playback state, hardcoded coordinates or colour sampling is used.
 */
internal object ExportEntryControl {
    internal const val MIN_VISIBLE_ALPHA = 0.01f

    /** Index immediately before overflow among host-only children, or null if absent. */
    fun targetIndex(overflowIndex: Int, childCount: Int): Int? =
        overflowIndex.takeIf { it in 0..childCount }

    /** Whether the entry must be (re)attached immediately before the native overflow. */
    fun needsPlacement(targetIndex: Int?, entryAttached: Boolean, entryIndex: Int): Boolean =
        targetIndex != null && (!entryAttached || entryIndex != targetIndex)

    /** Native `nav_top_bar` right action group state, evaluated independently. */
    fun toolbarReady(
        anchorVisible: Boolean,
        anchorOnScreen: Boolean,
        alpha: Float,
    ): Boolean = anchorVisible && anchorOnScreen && alpha > MIN_VISIBLE_ALPHA

    /** Expanded `control_container` player-widget state, evaluated independently. */
    fun playerReady(
        widgetVisible: Boolean,
        widgetOnScreen: Boolean,
        alpha: Float,
        belowToolbar: Boolean,
    ): Boolean = widgetVisible && widgetOnScreen && alpha > MIN_VISIBLE_ALPHA && belowToolbar

    /** Combined visibility decision from the two independent native states. */
    fun shouldShow(
        toolbarAnchorVisible: Boolean,
        toolbarAnchorOnScreen: Boolean,
        toolbarAlpha: Float,
        playerWidgetVisible: Boolean,
        playerWidgetOnScreen: Boolean,
        playerAlpha: Float,
        playerBelowToolbar: Boolean,
    ): Boolean = toolbarReady(toolbarAnchorVisible, toolbarAnchorOnScreen, toolbarAlpha) &&
        playerReady(playerWidgetVisible, playerWidgetOnScreen, playerAlpha, playerBelowToolbar)
}
