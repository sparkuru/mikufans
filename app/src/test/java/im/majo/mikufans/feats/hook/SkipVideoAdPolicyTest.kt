package im.majo.mikufans.feats.hook

import im.majo.mikufans.SkipVideoAdMode
import im.majo.mikufans.feats.BilibiliSponsorBlock
import im.majo.mikufans.feats.BilibiliSponsorBlock.SegmentSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SkipVideoAdPolicyTest {
    @Test
    fun historicalAutomaticModeRequiresManualAction() {
        assertEquals(SkipVideoAdMode.MANUAL_SKIP, effectiveSkipMode(SegmentSource.HISTORICAL_UNVERIFIED, SkipVideoAdMode.AUTO_SKIP))
        assertEquals(SkipVideoAdMode.MANUAL_SKIP, effectiveSkipMode(SegmentSource.HISTORICAL_UNVERIFIED, SkipVideoAdMode.MANUAL_SKIP))
        assertEquals(SkipVideoAdMode.SHOW_IN_BAR, effectiveSkipMode(SegmentSource.HISTORICAL_UNVERIFIED, SkipVideoAdMode.SHOW_IN_BAR))
        assertEquals(SkipVideoAdMode.IGNORE, effectiveSkipMode(SegmentSource.HISTORICAL_UNVERIFIED, SkipVideoAdMode.IGNORE))
    }

    @Test
    fun verifiedApiModesRemainUnchanged() {
        SkipVideoAdMode.entries.forEach { mode ->
            assertEquals(mode, effectiveSkipMode(SegmentSource.API_VERIFIED, mode))
        }
    }

    @Test
    fun apiNotFoundDoesNotEraseConcurrentHistoricalResults() {
        val key = "test-video:42"
        val history = BilibiliSponsorBlock.Segment(
            floatArrayOf(1f, 2f), "", "history", "sponsor", "skip", 0, 0, 0,
            SegmentSource.HISTORICAL_UNVERIFIED,
        )
        SkipVideoAdState.updateDuration(key, 30_000)
        SkipVideoAdState.updateSegments(key, listOf(history))
        val kept = SkipVideoAdState.updateSegments(key, emptyList(), preserveHistory = true)
        assertEquals(listOf(history), kept.segments)
        assertEquals(30_000L, kept.durationMs)
        val authoritativeEmpty = SkipVideoAdState.updateSegments(key, emptyList())
        assertEquals(emptyList<BilibiliSponsorBlock.Segment>(), authoritativeEmpty.segments)
    }

    @Test
    fun inactiveVideoStatesAreBounded() {
        val keys = (1..80).map { "bounded-video-$it:1" }
        keys.forEach { SkipVideoAdState.updateSegments(it, emptyList()) }
        assertTrue(keys.count { SkipVideoAdState.stateForKey(it) != null } <= 64)
        assertTrue(SkipVideoAdState.stateForKey(keys.last()) != null)
    }
}
