package im.majo.mikufans.feats.hook

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FreeCopyShareTextTest {
    @Test
    fun `recognizes titled shares from both short-link hosts`() {
        listOf(
            "【公开视频】 https://b23.tv/example",
            "【公开视频】 https://bili2233.cn/example?p=2&t=37",
            "【公开视频】 http://b23.tv/example",
            "【公开视频】 https://BILI2233.CN/example",
            "【公开视频】 https://b23.tv/example\n",
        ).forEach { text ->
            assertTrue(text, isTitledBilibiliShare(text))
        }
    }

    @Test
    fun `recognizes Bilibili root and subdomain video links`() {
        listOf(
            "bilibili.com",
            "www.bilibili.com",
            "m.bilibili.com",
            "space.bilibili.com",
        ).forEach { host ->
            val text = "【公开视频】 https://$host/video/BV1GJ411x7h7?p=2&t=37"
            assertTrue(text, isTitledBilibiliShare(text))
        }
    }

    @Test
    fun `recognizes the nested brackets used in actual video titles`() {
        val text = "【【官方 MV】Never Gonna Give You Up - Rick Astley-哔哩哔哩】 https://b23.tv/example"

        assertTrue(isTitledBilibiliShare(text))
    }

    @Test
    fun `does not exempt ordinary text or bare links as titled shares`() {
        listOf(
            "",
            "普通评论提到了 bilibili.com 和 b23.tv",
            "https://b23.tv/example",
            "公开视频 https://bili2233.cn/example",
            "这是一条评论：【公开视频】 https://b23.tv/example",
            "[公开视频] https://b23.tv/example",
            "【公开视频】https://b23.tv/example",
            "【公开视频 https://b23.tv/example",
            "【第一行\n第二行】 https://b23.tv/example",
            "【普通评论】 https://b23.tv/example 这是我自己的说明",
            "【普通评论】 https://b23.tv/example\n附加说明",
        ).forEach { text ->
            assertFalse(text, isTitledBilibiliShare(text))
        }
    }

    @Test
    fun `rejects third-party and lookalike hosts despite a share title`() {
        listOf(
            "https://example.com/video",
            "https://b23.tv.example.com/video",
            "https://bili2233.cn.example.com/video",
            "https://bilibili.com.example.com/video",
            "https://notbilibili.com/video",
            "https://wwwbilibili.com/video",
            "https://example.com/b23.tv/video",
            "https://example.com/video?next=https://bilibili.com",
            "https://b23.tv@example.com/video",
        ).forEach { url ->
            val text = "【公开视频】 $url"
            assertFalse(text, isTitledBilibiliShare(text))
        }
    }

    @Test
    fun `rejects malformed and non-HTTP links in titled text`() {
        listOf(
            "【公开视频】 https://",
            "【公开视频】 https://b23.tv/%ZZ",
            "【公开视频】 https://b23.tv:invalid/example",
            "【公开视频】 bilibili://video/80433022",
            "【公开视频】 ftp://bilibili.com/video/80433022",
        ).forEach { text ->
            assertFalse(text, isTitledBilibiliShare(text))
        }
    }
}
