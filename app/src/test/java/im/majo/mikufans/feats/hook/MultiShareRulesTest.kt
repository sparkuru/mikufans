package im.majo.mikufans.feats.hook

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MultiShareRulesTest {
    private val target = ShareTarget.of(ShareTarget.PRIVATE_CHAT, 42L, "好友")!!

    @Test
    fun conversationMustBeThePrivateTarget() {
        assertTrue(MultiShareRules.conversationMatches(1, 42L, target))
        assertFalse(MultiShareRules.conversationMatches(2, 42L, target))
        assertFalse(MultiShareRules.conversationMatches(1, 43L, target))
        assertFalse(MultiShareRules.conversationMatches(null, 42L, target))
        assertFalse(MultiShareRules.conversationMatches(1, null, target))
    }

    @Test
    fun receiptRequiresSuccessCodeAndTheSameTarget() {
        assertTrue(MultiShareRules.receiptConfirms(1, 1, 42L, target))
        assertFalse(MultiShareRules.receiptConfirms(2, 1, 42L, target))
        assertFalse(MultiShareRules.receiptConfirms(1, 2, 42L, target))
        assertFalse(MultiShareRules.receiptConfirms(1, 1, 43L, target))
        assertFalse(MultiShareRules.receiptConfirms(1, 1, null, target))
        assertFalse(MultiShareRules.receiptConfirms(null, null, null, target))
    }

    @Test
    fun allConfirmedUsesTheNativeShareSuccess() {
        assertEquals(BatchExit.SHARE_SUCCESS, MultiShareRules.exitFor(summary(sent = 2)))
    }

    @Test
    fun partialUnknownOrPendingKeepsResults() {
        assertEquals(BatchExit.KEEP_RESULTS, MultiShareRules.exitFor(summary(sent = 1, failed = 1)))
        assertEquals(BatchExit.KEEP_RESULTS, MultiShareRules.exitFor(summary(sent = 1, unknown = 1)))
        assertEquals(BatchExit.KEEP_RESULTS, MultiShareRules.exitFor(summary(sent = 1, pending = 1)))
        assertEquals(BatchExit.KEEP_RESULTS, MultiShareRules.exitFor(summary()))
    }

    private fun summary(
        sent: Int = 0,
        failed: Int = 0,
        unknown: Int = 0,
        pending: Int = 0,
    ) = MultiShareSummary(sent, failed, unknown, pending)
}
