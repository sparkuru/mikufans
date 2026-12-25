package im.majo.mikufans.feats.export.ui

import im.majo.mikufans.feats.export.ExportErrorCode
import im.majo.mikufans.feats.export.ExportResult
import im.majo.mikufans.feats.export.ExportStateWrite
import im.majo.mikufans.feats.export.MediaOrigin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExportMessagesTest {
    @Test
    fun `every error code has a fixed non-empty message`() {
        val messages = ExportErrorCode.entries.map(ExportMessages::errorMessage)

        assertTrue(messages.all { it.isNotBlank() })
        assertTrue(messages.all { it.startsWith("导出失败") })
        assertEquals(ExportErrorCode.entries.size, messages.toSet().size)
    }

    @Test
    fun `an error message never contains diagnostics-like text`() {
        val message = ExportMessages.errorMessage(ExportErrorCode.CACHE_ACCESS_FAILED)

        assertFalse(message.contains("/"))
        assertFalse(message.contains("http"))
        assertFalse(message.contains("Exception"))
    }

    @Test
    fun `success reports cleanup and state-write problems`() {
        assertEquals("导出完成。", ExportMessages.resultMessage(ExportResult.Success(ExportStateWrite.PERSISTED)))
        assertTrue(
            ExportMessages.resultMessage(
                ExportResult.Success(ExportStateWrite.PERSISTED, tempFileLeftover = true),
            ).contains("临时文件"),
        )
        assertTrue(
            ExportMessages.resultMessage(ExportResult.Success(ExportStateWrite.FAILED)).contains("任务状态未保存"),
        )
    }

    @Test
    fun `cancellation distinguishes a possibly partial output`() {
        assertEquals(
            "已取消。",
            ExportMessages.resultMessage(ExportResult.Cancelled(ExportStateWrite.PERSISTED, false, false)),
        )
        val partial = ExportMessages.resultMessage(
            ExportResult.Cancelled(ExportStateWrite.PERSISTED, true, false),
        )
        assertTrue(partial.contains("不完整"))
    }

    @Test
    fun `failure includes the mapped code and partial-output warning`() {
        val message = ExportMessages.resultMessage(
            ExportResult.Failure(
                ExportErrorCode.OUTPUT_WRITE_FAILED,
                ExportStateWrite.PERSISTED,
                outputMayBePartial = true,
            ),
        )

        assertTrue(message.startsWith("导出失败：写入文件时出错。"))
        assertTrue(message.contains("不完整"))
    }

    @Test
    fun `busy result reuses the busy sentence`() {
        assertEquals(ExportMessages.BUSY, ExportMessages.resultMessage(ExportResult.Busy))
    }

    @Test
    fun `progress text clamps the percentage`() {
        assertEquals("正在导出… 0%", ExportMessages.progressText(-5))
        assertEquals("正在导出… 42%", ExportMessages.progressText(42))
        assertEquals("正在导出… 100%", ExportMessages.progressText(150))
    }

    @Test
    fun `a direct confirmation never promises a quality tier`() {
        val message = ExportMessages.directConfirmMessage()

        assertEquals("将下载当前分 P 的 H.264 视频，实际可用画质以来源为准。", message)
        assertTrue(message.contains("H.264"))
        assertFalse(message.contains("480P"))
        assertFalse(message.contains("360P"))
        assertFalse(Regex("\\d+P").containsMatchIn(message))
    }

    @Test
    fun `direct rejection messages explain the cause`() {
        assertTrue(
            ExportMessages.errorMessage(ExportErrorCode.DIRECT_REPLY_UNAVAILABLE).contains("播放"),
        )
        assertTrue(
            ExportMessages.errorMessage(ExportErrorCode.DIRECT_REPLY_MISMATCH).contains("不一致"),
        )
        assertTrue(
            ExportMessages.errorMessage(ExportErrorCode.DIRECT_RESTRICTED).contains("DRM"),
        )
    }

    @Test
    fun `a direct success reports the quality that was actually downloaded`() {
        assertEquals(
            "导出完成：360P（H.264）。",
            ExportMessages.resultMessage(
                ExportResult.Success(ExportStateWrite.PERSISTED, qualityId = 16, codecId = 7),
            ),
        )
        assertEquals(
            "导出完成：480P（H.264）。",
            ExportMessages.resultMessage(
                ExportResult.Success(ExportStateWrite.PERSISTED, qualityId = 32, codecId = 7),
            ),
        )
        assertTrue(
            ExportMessages.resultMessage(
                ExportResult.Success(ExportStateWrite.PERSISTED, qualityId = 99, codecId = 7),
            ).contains("画质99（H.264）"),
        )
    }

    @Test
    fun `a success without quality metadata makes no quality claim`() {
        val message = ExportMessages.resultMessage(ExportResult.Success(ExportStateWrite.PERSISTED))

        assertEquals("导出完成。", message)
        assertFalse(message.contains("P（"))
    }

    @Test
    fun `a cache success says the media came from the cache`() {
        val message = ExportMessages.resultMessage(
            ExportResult.Success(ExportStateWrite.PERSISTED, origin = MediaOrigin.CACHE),
        )

        assertEquals("导出完成：已从缓存导出。", message)
        assertFalse(message.contains("P（"))
    }

    @Test
    fun `a public fallback is labelled next to the quality it actually fetched`() {
        assertEquals(
            "导出完成：360P（H.264，公开来源）。",
            ExportMessages.resultMessage(
                ExportResult.Success(
                    ExportStateWrite.PERSISTED,
                    qualityId = 16,
                    codecId = 7,
                    origin = MediaOrigin.PUBLIC,
                ),
            ),
        )
        assertEquals(
            "导出完成：480P（H.264）。",
            ExportMessages.resultMessage(
                ExportResult.Success(
                    ExportStateWrite.PERSISTED,
                    qualityId = 32,
                    codecId = 7,
                    origin = MediaOrigin.HOST,
                ),
            ),
        )
    }

    @Test
    fun `an authorized host session is labelled distinctly from a public fallback`() {
        assertEquals(
            "导出完成：1080P（H.264，宿主会话）。",
            ExportMessages.resultMessage(
                ExportResult.Success(
                    ExportStateWrite.PERSISTED,
                    qualityId = 80,
                    codecId = 7,
                    origin = MediaOrigin.SESSION,
                ),
            ),
        )
        assertEquals(
            "导出完成：480P（H.264，公开来源）。",
            ExportMessages.resultMessage(
                ExportResult.Success(
                    ExportStateWrite.PERSISTED,
                    qualityId = 32,
                    codecId = 7,
                    origin = MediaOrigin.PUBLIC,
                ),
            ),
        )
    }

    @Test
    fun `the exhausted-sources message asks the user to cache the part first`() {
        val message = ExportMessages.errorMessage(ExportErrorCode.ALL_SOURCES_UNAVAILABLE)

        assertTrue(message.contains("缓存"))
        assertTrue(message.contains("分 P"))
    }

    @Test
    fun `a part label without a page keeps only the title`() {
        assertEquals("P2 · 标题", ExportMessages.partLabel(2, "标题"))
        assertEquals("标题", ExportMessages.partLabel(0, "标题"))
    }

    @Test
    fun `suggested name prefers the part title`() {
        assertEquals("P2 标题.mp4", ExportMessages.suggestedFileName("视频标题", "P2 标题", 2))
    }

    @Test
    fun `suggested name falls back to the video title then the page`() {
        assertEquals("视频标题.mp4", ExportMessages.suggestedFileName("视频标题", null, 1))
        assertEquals("视频标题.mp4", ExportMessages.suggestedFileName("视频标题", "   ", 1))
        assertEquals("P3.mp4", ExportMessages.suggestedFileName("", partTitle = null, page = 3))
    }

    @Test
    fun `suggested name replaces characters that providers reject`() {
        val name = ExportMessages.suggestedFileName("a/b\\c:d*e?f\"g<h>i|j", null, 1)

        assertEquals("a_b_c_d_e_f_g_h_i_j.mp4", name)
    }

    @Test
    fun `suggested name is bounded and keeps the mp4 suffix`() {
        val name = ExportMessages.suggestedFileName("长".repeat(500), null, 1)

        assertTrue(name.length <= 84)
        assertTrue(name.endsWith(".mp4"))
    }

    @Test
    fun `suggested name removes trailing dots and whitespace`() {
        assertEquals("标题.mp4", ExportMessages.suggestedFileName("标题...  ", null, 1))
    }

    @Test
    fun `suggested name prefixes the verified owner nickname`() {
        assertEquals(
            "【UP主】P2 标题.mp4",
            ExportMessages.suggestedFileName("视频标题", "P2 标题", 2, "UP主"),
        )
    }

    @Test
    fun `a blank owner nickname keeps the previous naming`() {
        assertEquals("视频标题.mp4", ExportMessages.suggestedFileName("视频标题", null, 1, ""))
        assertEquals("视频标题.mp4", ExportMessages.suggestedFileName("视频标题", null, 1, "   "))
        assertEquals("视频标题.mp4", ExportMessages.suggestedFileName("视频标题", null, 1, "..."))
    }

    @Test
    fun `a nickname cut in the middle of a surrogate pair drops the dangling half`() {
        val name = ExportMessages.suggestedFileName("视频标题", null, 1, "a" + "😀".repeat(20))
        val owner = name.substringAfter("【").substringBefore("】")

        // 24 code units keep "a" plus eleven whole pairs; the twelfth half is dropped.
        assertEquals("a" + "😀".repeat(11), owner)
        assertTrue(name.endsWith("】视频标题.mp4"))
    }

    @Test
    fun `the owner prefix is cleaned like the body`() {
        val name = ExportMessages.suggestedFileName("视频标题", null, 1, "a/b:c")

        assertEquals("【a_b_c】视频标题.mp4", name)
    }

    @Test
    fun `an oversized owner nickname is bounded and keeps the mp4 suffix`() {
        val name = ExportMessages.suggestedFileName("视频标题", null, 1, "昵称".repeat(100))

        assertTrue(name.startsWith("【"))
        assertTrue(name.endsWith("】视频标题.mp4"))
        // 24-character nickname cap plus the brackets and the unchanged body.
        assertTrue(name.length <= 1 + 24 + 1 + 4 + 4)
    }

    @Test
    fun `a long body with an owner prefix still ends with mp4`() {
        val name = ExportMessages.suggestedFileName("长".repeat(500), null, 1, "UP主")

        assertTrue(name.startsWith("【UP主】"))
        assertTrue(name.endsWith(".mp4"))
        assertTrue(name.length <= 1 + 24 + 1 + 80 + 4)
    }
}
