package im.majo.mikufans.feats.hook

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BodyCopySupportTest {
    @Test
    fun `bypasses empty bodies and single links`() {
        listOf(
            "",
            "   ",
            "BV1GJ411x7h7",
            "https://b23.tv/example",
            "https://www.bilibili.com/video/BV1GJ411x7h7",
            "bilibili://video/123",
            "【公开视频】 https://b23.tv/example",
        ).forEach { text ->
            assertTrue(text, shouldBypassBodyCopy(text))
        }
    }

    @Test
    fun `keeps prose and mixed content for the dialog`() {
        listOf(
            "这是一条普通评论",
            "第一行\n第二行",
            "看这个 https://example.com/video 很有意思",
            "看 BV1GJ411x7h7 这个视频",
            "【公开视频】 https://b23.tv/example 附加说明",
        ).forEach { text ->
            assertFalse(text, shouldBypassBodyCopy(text))
        }
    }

    @Test
    fun `returns only a complete selection`() {
        val text = "abcdef"
        assertEquals("bcd", selectedText(text, 1, 4))
        assertEquals("bcd", selectedText(text, 4, 1))
        assertNull(selectedText(text, -1, 2))
        assertNull(selectedText(text, 2, 2))
        assertNull(selectedText(text, 2, 7))
    }
}
