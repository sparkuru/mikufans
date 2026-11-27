package im.majo.mikufans.feats.hook

import org.junit.Assert.assertEquals
import org.junit.Test

class ShareBrandingTest {
    @Test
    fun `adds the current signature to watched content only once`() {
        val content = "已观看视频\nhttps://example.com"
        val branded = "已观看视频\nhttps://example.com\n由 mikufans 分享"

        assertEquals(branded, ShareBranding.brandWatchedContent(content))
        assertEquals(branded, ShareBranding.brandWatchedContent(branded))
    }

    @Test
    fun `upgrades the legacy signature without adding another attribution`() {
        val content = "已观看视频\n由 BBZQ 分享"
        val branded = "已观看视频\n由 mikufans 分享"

        assertEquals(branded, ShareBranding.brandWatchedContent(content))
        assertEquals(branded, ShareBranding.brandWatchedContent(branded))
    }

    @Test
    fun `leaves other share content unchanged`() {
        val content = "视频分享\nhttps://example.com"

        assertEquals(content, ShareBranding.brandWatchedContent(content))
    }

    @Test
    fun `keeps attribution-like text inside a watched title`() {
        val legacyTitle = "已观看《由 BBZQ 分享的作品》"
        val currentTitle = "已观看《由 mikufans 分享的作品》"

        assertEquals("$legacyTitle\n由 mikufans 分享", ShareBranding.brandWatchedContent(legacyTitle))
        assertEquals("$currentTitle\n由 mikufans 分享", ShareBranding.brandWatchedContent(currentTitle))
    }
}
