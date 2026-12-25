package im.majo.mikufans.feats.export.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure placement and visibility rules for the two 3.20.4 native control bars. */
class ExportEntryControlTest {
    private fun show(
        toolbarAnchorVisible: Boolean = true,
        toolbarAnchorOnScreen: Boolean = true,
        toolbarAlpha: Float = 1f,
        playerWidgetVisible: Boolean = true,
        playerWidgetOnScreen: Boolean = true,
        playerAlpha: Float = 1f,
        playerBelowToolbar: Boolean = true,
    ) = ExportEntryControl.shouldShow(
        toolbarAnchorVisible,
        toolbarAnchorOnScreen,
        toolbarAlpha,
        playerWidgetVisible,
        playerWidgetOnScreen,
        playerAlpha,
        playerBelowToolbar,
    )

    @Test
    fun entrySitsBetweenCastAndMoreWhenPlayerControlsShown() {
        // nav_top_bar order: [listen, cast, module entry, overflow].
        assertEquals(2, ExportEntryControl.targetIndex(overflowIndex = 2, childCount = 3))
        assertFalse(ExportEntryControl.needsPlacement(2, entryAttached = true, entryIndex = 2))
        assertTrue(show())
    }

    @Test
    fun missingAnchorNeverInjects() {
        val target = ExportEntryControl.targetIndex(overflowIndex = -1, childCount = 0)
        assertNull(target)
        assertFalse(ExportEntryControl.needsPlacement(target, entryAttached = false, entryIndex = -1))
        assertFalse(show(toolbarAnchorVisible = false, toolbarAnchorOnScreen = false))
    }

    @Test
    fun missingPlayerWidgetNeverInjectsOrShows() {
        assertFalse(show(playerWidgetVisible = false, playerWidgetOnScreen = false))
        assertFalse(show(playerWidgetOnScreen = false))
        assertFalse(show(playerWidgetVisible = false))
        assertFalse(show(playerAlpha = 0f))
        assertFalse(ExportEntryControl.playerReady(true, true, 1f, belowToolbar = false))
    }

    @Test
    fun hostReorderReattachesImmediatelyBeforeOverflow() {
        // Host inserted cast after the module entry: [listen, entry, cast, overflow].
        assertTrue(ExportEntryControl.needsPlacement(2, entryAttached = true, entryIndex = 1))
    }

    @Test
    fun toolbarRebuildDetachesEntryAndRequiresReattach() {
        assertTrue(ExportEntryControl.needsPlacement(2, entryAttached = false, entryIndex = -1))
    }

    @Test
    fun entryMovedPastOverflowIsMovedBack() {
        assertTrue(ExportEntryControl.needsPlacement(2, entryAttached = true, entryIndex = 3))
    }

    @Test
    fun overflowVisibleButPlayerControlsCollapsedMustHide() {
        // Pink "continue play" / auto-hidden controls: overflow stays V,
        // gemini_halfscreen_play is I with zero area.
        assertFalse(show(playerWidgetVisible = false, playerWidgetOnScreen = false))
        assertFalse(show(playerBelowToolbar = false))
        assertFalse(ExportEntryControl.needsPlacement(2, entryAttached = true, entryIndex = 2))
    }

    @Test
    fun playerControlsVisibleButToolbarHiddenMustHide() {
        assertFalse(show(toolbarAnchorVisible = false))
        assertFalse(show(toolbarAnchorOnScreen = false))
        assertFalse(show(toolbarAlpha = 0f))
        assertFalse(show(toolbarAlpha = 0.005f))
    }

    @Test
    fun faintNonZeroAlphaStillMirrorsNativeBars() {
        assertTrue(ExportEntryControl.toolbarReady(true, true, 0.05f))
        assertTrue(ExportEntryControl.playerReady(true, true, 0.05f, belowToolbar = true))
        assertTrue(show(toolbarAlpha = 0.05f, playerAlpha = 0.05f))
    }
}
