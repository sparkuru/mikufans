package im.majo.mikufans.feats.hook

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VerticalVideoTest {
    @Test
    fun acceptsOnlySinglePositiveVideoIds() {
        assertTrue(isVerticalVideoPath("/123456789012345"))
        for (path in listOf(null, "", "/", "123", "/0", "/-1", "/+1", "/feed", "/1/2", "/%31", "/99999999999999999999")) {
            assertFalse(path, isVerticalVideoPath(path))
        }
    }
}
