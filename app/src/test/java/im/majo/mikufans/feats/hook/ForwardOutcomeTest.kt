package im.majo.mikufans.feats.hook

import org.junit.Assert.assertEquals
import org.junit.Test

class ForwardOutcomeTest {
    @Test
    fun backWithOrWithoutExtrasRestoresDraft() {
        assertEquals(ForwardOutcome.CANCELLED, ForwardOutcome.from(0, null))
        assertEquals(ForwardOutcome.CANCELLED, ForwardOutcome.from(0, 0))
    }

    @Test
    fun onlyMatchingPositiveResultsConfirmTheWholeMessage() {
        assertEquals(ForwardOutcome.SENT, ForwardOutcome.from(1, 1))
        for ((code, reply) in listOf(1 to null, 0 to 1, 1 to 0, 2 to 2, -1 to 1, null to null)) {
            assertEquals(ForwardOutcome.UNCONFIRMED, ForwardOutcome.from(code, reply))
        }
    }
}
