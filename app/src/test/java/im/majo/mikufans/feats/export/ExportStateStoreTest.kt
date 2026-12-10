package im.majo.mikufans.feats.export

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExportStateStoreTest {
    private val storage = FakeStorage()
    private val store = ExportStateStore(storage)

    @Test
    fun `begin persists the in-progress task`() {
        val task = task()

        assertEquals(ExportBeginResult.STARTED, store.begin(task))
        assertEquals(task, store.loadInProgress())
        assertNull(store.loadLastResult())
    }

    @Test
    fun `a second begin is refused while a job is in progress`() {
        assertEquals(ExportBeginResult.STARTED, store.begin(task()))

        assertEquals(ExportBeginResult.ALREADY_IN_PROGRESS, store.begin(task(page = 2)))
        assertEquals(1, store.loadInProgress()!!.page)
    }

    @Test
    fun `begin refuses a task that is not freshly prepared`() {
        assertEquals(
            ExportBeginResult.INVALID,
            store.begin(task().copy(status = ExportStatus.RUNNING, updatedAt = 2_000L)),
        )
        assertNull(store.loadInProgress())
    }

    @Test
    fun `an interrupted record frees the slot once it is closed`() {
        assertEquals(ExportBeginResult.STARTED, store.begin(task()))
        assertTrue(store.update(ExportStatus.RUNNING, null, 2_000))

        assertTrue(store.finish(ExportStatus.INTERRUPTED, null, 3_000))

        assertNull(store.loadInProgress())
        assertEquals(ExportStatus.INTERRUPTED, store.loadLastResult()!!.status)
        assertEquals(ExportBeginResult.STARTED, store.begin(task(page = 2)))
    }

    @Test
    fun `failed storage write refuses begin`() {
        storage.failWrites = true

        assertEquals(ExportBeginResult.WRITE_FAILED, store.begin(task()))
        assertNull(store.loadInProgress())
    }

    @Test
    fun `corrupted in-progress data is reported as null and still blocks begin`() {
        storage.values[ExportStateStore.KEY_IN_PROGRESS] = "broken"

        assertNull(store.loadInProgress())
        assertEquals(ExportBeginResult.ALREADY_IN_PROGRESS, store.begin(task()))
    }

    @Test
    fun `update follows the state machine`() {
        assertEquals(ExportBeginResult.STARTED, store.begin(task()))

        assertTrue(store.update(ExportStatus.WAITING_TARGET, null, 2_000))
        assertEquals(ExportStatus.WAITING_TARGET, store.loadInProgress()!!.status)
        assertFalse(store.update(ExportStatus.DONE, null, 3_000))
        assertEquals(ExportStatus.WAITING_TARGET, store.loadInProgress()!!.status)
    }

    @Test
    fun `failed update write reports failure and leaves the previous state`() {
        assertEquals(ExportBeginResult.STARTED, store.begin(task()))
        storage.failWrites = true

        assertFalse(store.update(ExportStatus.RUNNING, null, 2_000))
        assertEquals(ExportStatus.PREPARING, store.loadInProgress()!!.status)
    }

    @Test
    fun `finish records the terminal result and clears the in-progress job`() {
        assertEquals(ExportBeginResult.STARTED, store.begin(task()))
        assertTrue(store.update(ExportStatus.RUNNING, null, 2_000))

        assertTrue(store.finish(ExportStatus.DONE, null, 3_000))

        assertNull(store.loadInProgress())
        val result = store.loadLastResult()
        assertNotNull(result)
        assertEquals(ExportStatus.DONE, result!!.status)
        assertEquals(3_000L, result.updatedAt)
    }

    @Test
    fun `finish with a failed write keeps the in-progress job and no result`() {
        assertEquals(ExportBeginResult.STARTED, store.begin(task()))
        assertTrue(store.update(ExportStatus.RUNNING, null, 2_000))
        storage.failWrites = true

        assertFalse(store.finish(ExportStatus.FAILED, ExportErrorCode.REMUX_FAILED, 3_000))

        assertEquals(ExportStatus.RUNNING, store.loadInProgress()!!.status)
        assertNull(store.loadLastResult())
    }

    @Test
    fun `finish refuses non-terminal statuses`() {
        assertEquals(ExportBeginResult.STARTED, store.begin(task()))

        assertFalse(store.finish(ExportStatus.RUNNING, null, 2_000))
    }

    @Test
    fun `clear removes both records`() {
        assertEquals(ExportBeginResult.STARTED, store.begin(task()))
        assertTrue(store.update(ExportStatus.RUNNING, null, 2_000))
        assertTrue(store.finish(ExportStatus.DONE, null, 3_000))

        assertTrue(store.clear())

        assertNull(store.loadInProgress())
        assertNull(store.loadLastResult())
    }

    @Test
    fun `markInterrupted does nothing when no record exists`() {
        assertEquals(ExportInterruptResult.NOTHING, store.markInterrupted(2_000))
        assertNull(store.loadLastResult())
    }

    @Test
    fun `markInterrupted closes a stale running record and frees the slot`() {
        assertEquals(ExportBeginResult.STARTED, store.begin(task()))
        assertTrue(store.update(ExportStatus.RUNNING, null, 2_000))

        assertEquals(ExportInterruptResult.MARKED, store.markInterrupted(3_000))

        assertNull(store.loadInProgress())
        assertEquals(ExportStatus.INTERRUPTED, store.loadLastResult()!!.status)
        assertEquals(ExportBeginResult.STARTED, store.begin(task(page = 2)))
    }

    @Test
    fun `markInterrupted discards an undecodable record`() {
        storage.values[ExportStateStore.KEY_IN_PROGRESS] = "broken"

        assertEquals(ExportInterruptResult.CLEARED, store.markInterrupted(2_000))
        assertNull(store.loadInProgress())
        assertNull(store.loadLastResult())
        assertEquals(ExportBeginResult.STARTED, store.begin(task()))
    }

    @Test
    fun `markInterrupted reports an unconfirmed write and keeps the record`() {
        assertEquals(ExportBeginResult.STARTED, store.begin(task()))
        assertTrue(store.update(ExportStatus.RUNNING, null, 2_000))
        storage.failWrites = true

        assertEquals(ExportInterruptResult.FAILED, store.markInterrupted(3_000))
        assertEquals(ExportStatus.RUNNING, store.loadInProgress()!!.status)
        assertNull(store.loadLastResult())
    }

    @Test
    fun `markInterrupted marks a record that never left the preparing state`() {
        assertEquals(ExportBeginResult.STARTED, store.begin(task()))

        assertEquals(ExportInterruptResult.MARKED, store.markInterrupted(2_000))
        assertEquals(ExportStatus.INTERRUPTED, store.loadLastResult()!!.status)
    }

    @Test
    fun `a storage that throws fails closed instead of escaping`() {
        val throwing = object : ExportStateStorage {
            override fun get(key: String): String? = error("read failure")

            override fun put(values: Map<String, String?>): Boolean = error("write failure")
        }
        val store = ExportStateStore(throwing)

        assertNull(store.loadInProgress())
        assertEquals(ExportBeginResult.WRITE_FAILED, store.begin(task()))
        assertFalse(store.clear())
    }

    private fun task(page: Int = 1) = ExportTask(
        source = ExportSource.CACHE,
        bvid = "BV1MW411H79p",
        aid = 18_994_029L,
        cid = 30_988_039L,
        page = page,
        partTitle = "P1 标题",
        createdAt = 1_000L,
    )

    private class FakeStorage : ExportStateStorage {
        val values = mutableMapOf<String, String>()
        var failWrites = false

        override fun get(key: String): String? = values[key]

        override fun put(values: Map<String, String?>): Boolean {
            if (failWrites) return false
            values.forEach { (key, value) ->
                if (value == null) this.values.remove(key) else this.values[key] = value
            }
            return true
        }
    }
}
