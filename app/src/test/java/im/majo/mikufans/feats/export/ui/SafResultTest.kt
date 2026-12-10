package im.majo.mikufans.feats.export.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class SafResultTest {
    @Test
    fun `a new content document with write access is accepted`() {
        assertEquals(
            SafOutcome.ACCEPTED,
            SafResultClassifier.classify(
                SafResultClassifier.RESULT_OK,
                "content",
                SafResultClassifier.FLAG_GRANT_WRITE_URI_PERMISSION or 0x00000001,
            ),
        )
    }

    @Test
    fun `a provider that reports no flags is still accepted`() {
        assertEquals(
            SafOutcome.ACCEPTED,
            SafResultClassifier.classify(SafResultClassifier.RESULT_OK, "content", 0),
        )
        assertEquals(
            SafOutcome.ACCEPTED,
            SafResultClassifier.classify(SafResultClassifier.RESULT_OK, "content", null),
        )
    }

    @Test
    fun `a cancelled picker is reported as cancelled`() {
        assertEquals(
            SafOutcome.CANCELLED,
            SafResultClassifier.classify(SafResultClassifier.RESULT_CANCELED, null, null),
        )
    }

    @Test
    fun `a non-ok result is invalid`() {
        assertEquals(SafOutcome.INVALID, SafResultClassifier.classify(2, "content", 0x00000003))
    }

    @Test
    fun `a missing or non-content uri is invalid`() {
        assertEquals(SafOutcome.INVALID, SafResultClassifier.classify(SafResultClassifier.RESULT_OK, null, 0))
        assertEquals(SafOutcome.INVALID, SafResultClassifier.classify(SafResultClassifier.RESULT_OK, "file", 0x3))
        assertEquals(SafOutcome.INVALID, SafResultClassifier.classify(SafResultClassifier.RESULT_OK, "http", 0x3))
    }

    @Test
    fun `a read-only grant is rejected`() {
        assertEquals(
            SafOutcome.INVALID,
            SafResultClassifier.classify(SafResultClassifier.RESULT_OK, "content", 0x00000001),
        )
    }
}
