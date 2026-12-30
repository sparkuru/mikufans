package im.majo.mikufans.feats.export.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QualityQueryTest {
    @Test
    fun `retry and dismissal cancel requests and reject late results`() {
        val query = QualityQuery()
        val first = query.begin()
        assertTrue(query.accepts(first))
        val second = query.begin()
        assertTrue(first.get())
        assertFalse(query.accepts(first))
        assertTrue(query.accepts(second))
        query.cancel()
        assertTrue(second.get())
        assertFalse(query.accepts(second))
    }
}
