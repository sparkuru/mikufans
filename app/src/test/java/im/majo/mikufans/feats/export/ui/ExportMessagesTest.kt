package im.majo.mikufans.feats.export.ui

import im.majo.mikufans.feats.export.ExportErrorCode
import im.majo.mikufans.feats.export.ExportResult
import im.majo.mikufans.feats.export.ExportStateWrite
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
}
