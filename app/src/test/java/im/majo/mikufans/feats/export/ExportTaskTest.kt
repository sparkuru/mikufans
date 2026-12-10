package im.majo.mikufans.feats.export

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExportTaskTest {
    @Test
    fun `identity with special title characters survives a round trip`() {
        val task = task(partTitle = "P1 = a\\b\nc\r中文")

        val decoded = ExportTask.decode(task.encode())

        assertEquals(task, decoded)
    }

    @Test
    fun `task status and fixed error code survive a round trip`() {
        val failed = task(status = ExportStatus.FAILED, error = ExportErrorCode.CACHE_NOT_COMPLETED)

        val decoded = ExportTask.decode(failed.encode())

        assertEquals(failed, decoded)
        assertNotNull(decoded)
        assertEquals(ExportErrorCode.CACHE_NOT_COMPLETED, decoded!!.errorCode)
    }

    @Test
    fun `unknown or corrupted persisted data decodes to null`() {
        val valid = task().encode()

        assertNull(ExportTask.decode(null))
        assertNull(ExportTask.decode(""))
        assertNull(ExportTask.decode("garbage"))
        assertNull(ExportTask.decode(valid.replace("status=PREPARING", "status=SLEEPING")))
        assertNull(ExportTask.decode(valid.replace("format=mikufans-export-task", "format=other")))
        assertNull(ExportTask.decode(valid.replace("version=1", "version=2")))
        assertNull(ExportTask.decode(valid.replace("aid=18994029", "aid=-1")))
        assertNull(ExportTask.decode(valid.replace("page=1", "page=0")))
        assertNull(ExportTask.decode(valid.replace("bvid=BV1MW411H79p", "bvid=BVbad")))
        assertNull(ExportTask.decode(valid.replace("title=P1 标题", "title=bad\\q")))
        assertNull(ExportTask.decode(valid + "\nstatus=RUNNING"))
        assertNull(ExportTask.decode(valid + "\ntrailing="))
        assertNull(ExportTask.decode(valid + "\n"))
        assertNull(ExportTask.decode(valid.replace("\ncreated=1000", "")))
    }

    @Test
    fun `inconsistent error code is rejected`() {
        assertNull(ExportTask.decode(task(status = ExportStatus.RUNNING, error = null).let {
            it.encode().replace("error=", "error=REMUX_FAILED")
        }))
        assertNull(
            ExportTask.decode(
                task(status = ExportStatus.FAILED, error = ExportErrorCode.REMUX_FAILED)
                    .encode()
                    .replace("error=REMUX_FAILED", "error="),
            ),
        )
    }

    @Test
    fun `identity validation rejects unusable values`() {
        assertTrue(task().isValid())
        assertFalse(task().copy(bvid = "BV1").isValid())
        assertFalse(task().copy(aid = 0).isValid())
        assertFalse(task().copy(cid = -1).isValid())
        assertFalse(task().copy(page = 0).isValid())
        assertFalse(task().copy(createdAt = 0).isValid())
        assertFalse(task().copy(updatedAt = 999).isValid())
        assertFalse(task().copy(partTitle = "x".repeat(513)).isValid())
        assertFalse(task().copy(partTitle = "bad\u0000title").isValid())
    }

    @Test
    fun `a direct task may not know the part index`() {
        val direct = task().copy(source = ExportSource.DIRECT, page = 0, partTitle = "视频标题")

        assertTrue(direct.isValid())
        assertEquals(direct, ExportTask.decode(direct.encode()))
        assertFalse(task().copy(source = ExportSource.CACHE, page = 0).isValid())
        assertNull(ExportTask.decode(direct.encode().replace("page=0", "page=100001")))
    }

    @Test
    fun `state machine allows only forward transitions`() {
        val preparing = task()
        assertTrue(preparing.canTransitionTo(ExportStatus.WAITING_TARGET))
        assertTrue(preparing.canTransitionTo(ExportStatus.RUNNING))
        assertNotTransition(preparing, ExportStatus.DONE)
        assertNotTransition(preparing, ExportStatus.PREPARING)

        val waiting = preparing.transition(ExportStatus.WAITING_TARGET, 2_000)!!
        assertEquals(ExportStatus.WAITING_TARGET, waiting.status)
        assertTrue(waiting.canTransitionTo(ExportStatus.RUNNING))
        assertNotTransition(waiting, ExportStatus.DONE)

        val running = waiting.transition(ExportStatus.RUNNING, 3_000)!!
        assertEquals(ExportStatus.RUNNING, running.status)
        assertNotNull(running.transition(ExportStatus.DONE, 4_000))
        assertNotNull(running.transition(ExportStatus.CANCELLED, 4_000))
        assertNotNull(running.transition(ExportStatus.INTERRUPTED, 4_000))

        val done = running.transition(ExportStatus.DONE, 4_000)!!
        assertFalse(done.canTransitionTo(ExportStatus.RUNNING))
        assertNull(done.transition(ExportStatus.RUNNING, 5_000))
    }

    @Test
    fun `transition requires an error code for failure and none otherwise`() {
        val running = task().transition(ExportStatus.RUNNING, 2_000)!!
        assertNull(running.transition(ExportStatus.FAILED, 3_000))
        assertNull(running.transition(ExportStatus.DONE, 3_000, ExportErrorCode.REMUX_FAILED))
        assertNotNull(running.transition(ExportStatus.FAILED, 3_000, ExportErrorCode.REMUX_FAILED))
    }

    @Test
    fun `transition rejects a timestamp older than the current one`() {
        val running = task().transition(ExportStatus.RUNNING, 2_000)!!
        assertNull(running.transition(ExportStatus.DONE, 1_999))
    }

    private fun assertNotTransition(task: ExportTask, status: ExportStatus) {
        assertFalse(task.canTransitionTo(status))
        assertNull(task.transition(status, task.updatedAt + 1_000))
    }

    private fun task(
        partTitle: String = "P1 标题",
        status: ExportStatus = ExportStatus.PREPARING,
        error: ExportErrorCode? = null,
    ) = ExportTask(
        source = ExportSource.CACHE,
        bvid = "BV1MW411H79p",
        aid = 18_994_029L,
        cid = 30_988_039L,
        page = 1,
        partTitle = partTitle,
        createdAt = 1_000L,
        status = status,
        errorCode = error,
        updatedAt = if (status == ExportStatus.PREPARING) 1_000L else 1_500L,
    )
}
