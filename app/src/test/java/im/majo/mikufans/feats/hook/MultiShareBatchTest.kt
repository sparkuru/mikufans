package im.majo.mikufans.feats.hook

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MultiShareBatchTest {
    private fun target(id: Long, name: String = "u$id"): ShareTarget =
        ShareTarget.of(ShareTarget.PRIVATE_CHAT, id, name)!!

    @Test
    fun nextKeepsExactlyOneAttemptInFlight() {
        val batch = MultiShareBatch(listOf(target(1), target(2)))
        val first = batch.next()!!
        assertEquals(1, first.attempt)
        assertTrue(batch.inFlight)
        // A second dispatch while the first receipt is pending is refused.
        assertNull(batch.next())
        assertTrue(batch.finish(first.target, first.attempt, ShareOutcome.SENT))
        val second = batch.next()!!
        assertEquals(2L, second.target.id)
        assertEquals(1, second.attempt)
        assertNull(batch.next())
    }

    @Test
    fun receiptMustMatchTheDispatchedAttempt() {
        val batch = MultiShareBatch(listOf(target(1)))
        val attempt = batch.next()!!
        assertFalse(batch.finish(attempt.target, attempt.attempt + 1, ShareOutcome.SENT))
        assertFalse(batch.finish(attempt.target, 0, ShareOutcome.SENT))
        assertTrue(batch.finish(attempt.target, attempt.attempt, ShareOutcome.SENT))
        // Duplicate confirmation for an already finished attempt is ignored.
        assertFalse(batch.finish(attempt.target, attempt.attempt, ShareOutcome.SENT))
        assertFalse(batch.finish(attempt.target, attempt.attempt, ShareOutcome.FAILED))
        assertEquals(ShareOutcome.SENT, batch.attemptOf(attempt.target)?.outcome)
    }

    @Test
    fun retryRejectsCallbacksFromTheFailedAttempt() {
        val batch = MultiShareBatch(listOf(target(1)))
        val first = batch.next()!!
        assertTrue(batch.finish(first.target, first.attempt, ShareOutcome.FAILED, "boom"))
        assertEquals(listOf(target(1)), batch.retryFailed())

        // A duplicate callback from the failed attempt arrives before redispatch.
        assertFalse(batch.finish(first.target, first.attempt, ShareOutcome.SENT))

        val retry = batch.next()!!
        assertTrue(retry.attempt > first.attempt)
        // ... and after redispatch it is still rejected.
        assertFalse(batch.finish(first.target, first.attempt, ShareOutcome.SENT))
        assertTrue(batch.finish(retry.target, retry.attempt, ShareOutcome.SENT))
    }

    @Test
    fun retryIsRefusedWhileAnAttemptIsInFlight() {
        val batch = MultiShareBatch(listOf(target(1)))
        batch.next()!!
        assertTrue(batch.retryFailed().isEmpty())
    }

    @Test
    fun timeoutUnknownIsFinalAndMovesOn() {
        val batch = MultiShareBatch(listOf(target(1), target(2)))
        val first = batch.next()!!
        assertTrue(batch.finish(first.target, first.attempt, ShareOutcome.UNKNOWN, "timeout"))
        // A late success must not rewrite the unknown result.
        assertFalse(batch.finish(first.target, first.attempt, ShareOutcome.SENT))
        assertEquals(ShareOutcome.UNKNOWN, batch.attemptOf(first.target)?.outcome)
        assertEquals(2L, batch.next()!!.target.id)
    }

    @Test
    fun retryReopensOnlyExplicitFailures() {
        val batch = MultiShareBatch(listOf(target(1), target(2), target(3)))
        val failed = batch.next()!!
        batch.finish(failed.target, failed.attempt, ShareOutcome.FAILED)
        val sent = batch.next()!!
        batch.finish(sent.target, sent.attempt, ShareOutcome.SENT)
        val unknown = batch.next()!!
        batch.finish(unknown.target, unknown.attempt, ShareOutcome.UNKNOWN)

        assertEquals(listOf(target(1)), batch.retryFailed())
        val summary = batch.summary()
        assertEquals(1, summary.sent)
        assertEquals(0, summary.failed)
        assertEquals(1, summary.unknown)
        assertEquals(1, summary.pending)
        assertTrue(summary.hasRetryable.not())
    }

    @Test
    fun duplicateTargetsAreSentOnce() {
        val batch = MultiShareBatch(listOf(target(1), target(1), target(2)))
        assertEquals(2, batch.size)
        assertEquals(listOf(target(1), target(2)), batch.targets())
    }

    @Test
    fun onlyPrivateChatsAreAccepted() {
        assertNull(ShareTarget.of(3, 1, "more"))
        assertNull(ShareTarget.of(1, 0, "zero"))
        val batch = MultiShareBatch()
        assertFalse(batch.add(ShareTarget(2, 9, "group")))
        assertTrue(batch.add(target(1)))
        assertEquals(1, batch.size)
    }

    @Test
    fun retryCanReachAllConfirmed() {
        val batch = MultiShareBatch(listOf(target(1), target(2)))
        val first = batch.next()!!
        batch.finish(first.target, first.attempt, ShareOutcome.FAILED)
        val second = batch.next()!!
        batch.finish(second.target, second.attempt, ShareOutcome.SENT)
        assertEquals(BatchExit.KEEP_RESULTS, MultiShareRules.exitFor(batch.summary()))
        assertEquals(listOf(target(1)), batch.retryFailed())
        val retry = batch.next()!!
        batch.finish(retry.target, retry.attempt, ShareOutcome.SENT)
        assertEquals(BatchExit.SHARE_SUCCESS, MultiShareRules.exitFor(batch.summary()))
    }

    @Test
    fun summaryAndLinesReportEveryOutcome() {
        val batch = MultiShareBatch(listOf(target(1, "A"), target(2, "B"), target(3, "C")))
        val a = batch.next()!!
        batch.finish(a.target, a.attempt, ShareOutcome.SENT)
        val b = batch.next()!!
        batch.finish(b.target, b.attempt, ShareOutcome.FAILED, "网络错误")
        val c = batch.next()!!
        batch.finish(c.target, c.attempt, ShareOutcome.UNKNOWN)
        val summary = batch.summary()
        assertEquals(3, summary.total)
        assertEquals(1, summary.sent)
        assertEquals(1, summary.failed)
        assertEquals(1, summary.unknown)
        assertEquals(
            listOf("已发送 · A", "失败 · B：网络错误", "未确认 · C"),
            batch.lines(),
        )
    }
}
