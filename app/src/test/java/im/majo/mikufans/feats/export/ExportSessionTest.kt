package im.majo.mikufans.feats.export

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileDescriptor
import java.io.FileOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class ExportSessionTest {
    @get:Rule
    val temporary = TemporaryFolder()

    @Test
    fun `a successful export persists DONE and clears the in-progress job`() {
        val environment = environment()

        val result = withOutput(environment) { output ->
            environment.session.run(task(), output)
        }

        assertTrue(result is ExportResult.Success)
        val success = result as ExportResult.Success
        assertEquals(ExportStateWrite.PERSISTED, success.stateWrite)
        assertNull(success.qualityId)
        assertNull(success.codecId)
        val last = environment.store.loadLastResult()
        assertNotNull(last)
        assertEquals(ExportStatus.DONE, last!!.status)
        assertNull(environment.store.loadInProgress())
        assertEquals(1, environment.backend.remuxCalls)
    }

    @Test
    fun `a cache resolution failure is persisted with its fixed code`() {
        val environment = environment(source = FakeSource(emptyList()))

        val result = withOutput(environment) { output ->
            environment.session.run(task(), output)
        }

        assertTrue(result is ExportResult.Failure)
        val failure = result as ExportResult.Failure
        assertEquals(ExportErrorCode.CACHE_ENTRY_NOT_UNIQUE, failure.code)
        assertEquals(ExportStateWrite.PERSISTED, failure.stateWrite)
        assertEquals(0, environment.backend.remuxCalls)
        assertEquals(ExportErrorCode.CACHE_ENTRY_NOT_UNIQUE, environment.store.loadLastResult()!!.errorCode)
    }

    @Test
    fun `a failed begin write refuses to start the export`() {
        val source = FakeSource(emptyList())
        val environment = environment(source = source)
        environment.storage.failWrites = true

        val result = withOutput(environment) { output ->
            environment.session.run(task(), output)
        }

        assertTrue(result is ExportResult.Failure)
        val failure = result as ExportResult.Failure
        assertEquals(ExportErrorCode.STORAGE_UNAVAILABLE, failure.code)
        assertEquals(ExportStateWrite.FAILED, failure.stateWrite)
        assertEquals(0, source.queries)
        assertEquals(0, environment.backend.remuxCalls)
    }

    @Test
    fun `a record left by a killed process is reported as in progress not as storage failure`() {
        val source = FakeSource(emptyList())
        val environment = environment(source = source)
        environment.storage.values[ExportStateStore.KEY_IN_PROGRESS] = task()
            .copy(status = ExportStatus.RUNNING, updatedAt = 5_000L)
            .encode()

        val result = withOutput(environment) { output ->
            environment.session.run(task(), output)
        }

        assertTrue(result is ExportResult.Failure)
        val failure = result as ExportResult.Failure
        assertEquals(ExportErrorCode.TASK_ALREADY_IN_PROGRESS, failure.code)
        assertEquals(ExportStateWrite.NOT_ATTEMPTED, failure.stateWrite)
        assertEquals(0, source.queries)
        assertEquals(0, environment.backend.remuxCalls)
        assertEquals(ExportStatus.RUNNING, environment.store.loadInProgress()!!.status)
    }

    @Test
    fun `a temp file that cannot be removed is reported with the success`() {
        val environment = environment(deleteTempFile = { false })
        environment.backend.rejectFirstMuxer = true

        val result = withOutput(environment) { output ->
            environment.session.run(task(), output)
        }

        assertTrue(result is ExportResult.Success)
        assertTrue((result as ExportResult.Success).tempFileLeftover)
        assertEquals(1, environment.backend.copyCalls)
    }

    @Test
    fun `a null target descriptor fails after persistence without writing media`() {
        val environment = environment()

        val result = environment.session.run(task(), null)

        assertTrue(result is ExportResult.Failure)
        val failure = result as ExportResult.Failure
        assertEquals(ExportErrorCode.TARGET_UNAVAILABLE, failure.code)
        assertEquals(ExportStateWrite.PERSISTED, failure.stateWrite)
        assertEquals(0, environment.backend.remuxCalls)
        assertEquals(ExportErrorCode.TARGET_UNAVAILABLE, environment.store.loadLastResult()!!.errorCode)
    }

    @Test
    fun `refused destination supersedes previous success without fetching direct media`() {
        val resolver = FakeResolver(MediaResolution.Failure(ExportErrorCode.DIRECT_REPLY_UNAVAILABLE))
        val environment = environment(resolverOverride = resolver)
        val previous = task()
        val store = environment.store
        assertEquals(ExportBeginResult.STARTED, store.begin(previous))
        assertTrue(store.update(ExportStatus.WAITING_TARGET, null, 2_000L))
        assertTrue(store.update(ExportStatus.RUNNING, null, 3_000L))
        assertTrue(store.finish(ExportStatus.DONE, null, 4_000L))

        // Simulate a clock rollback to the fixture clock (10_000) after creating the new task.
        val direct = previous.copy(source = ExportSource.DIRECT, page = 0, createdAt = 14_000L, updatedAt = 14_000L)
        environment.session.run(direct, null)

        assertEquals(0, resolver.resolved)
        assertNull(store.loadInProgress())
        val result = store.loadLastResult()!!
        assertEquals(ExportSource.DIRECT, result.source)
        assertEquals(ExportStatus.FAILED, result.status)
        assertEquals(ExportErrorCode.TARGET_UNAVAILABLE, result.errorCode)
    }

    @Test
    fun `an invalid task is refused before persistence`() {
        val environment = environment()

        val invalid = withOutput(environment) { output ->
            environment.session.run(task().copy(bvid = "BVbad"), output)
        }
        assertEquals(
            ExportErrorCode.TASK_INVALID,
            (invalid as ExportResult.Failure).code,
        )
        assertEquals(ExportStateWrite.NOT_ATTEMPTED, invalid.stateWrite)
        assertNull(environment.store.loadInProgress())
        assertNull(environment.store.loadLastResult())
    }

    @Test
    fun `a direct task uses its own resolver and persists its fixed failure code`() {
        val resolver = FakeResolver(MediaResolution.Failure(ExportErrorCode.DIRECT_REPLY_UNAVAILABLE))
        val environment = environment(resolverOverride = resolver)

        val result = withOutput(environment) { output ->
            environment.session.run(
                task().copy(source = ExportSource.DIRECT, page = 0),
                output,
            )
        }

        assertTrue(result is ExportResult.Failure)
        val failure = result as ExportResult.Failure
        assertEquals(ExportErrorCode.DIRECT_REPLY_UNAVAILABLE, failure.code)
        assertEquals(ExportStateWrite.PERSISTED, failure.stateWrite)
        assertEquals(1, resolver.resolved)
        assertEquals(1, resolver.released)
        assertEquals(0, environment.backend.remuxCalls)
    }

    @Test
    fun `a resolver that cannot delete its media marks the result with a leftover`() {
        val appRoot = temporary.newFolder()
        val video = File(appRoot, "downloaded-video.m4s").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val audio = File(appRoot, "downloaded-audio.m4s").apply { writeBytes(byteArrayOf(4, 5, 6)) }
        val resolver = FakeResolver(MediaResolution.Success(video, audio), releaseSucceeds = false)
        val environment = environment(resolverOverride = resolver)

        val result = withOutput(environment) { output ->
            environment.session.run(task().copy(source = ExportSource.DIRECT, page = 0), output)
        }

        assertTrue(result is ExportResult.Success)
        assertTrue((result as ExportResult.Success).tempFileLeftover)
        assertEquals(1, environment.backend.remuxCalls)
        assertEquals(1, resolver.released)
    }

    @Test
    fun `the resolver's real quality is carried into a successful result`() {
        val appRoot = temporary.newFolder()
        val video = File(appRoot, "downloaded-video.m4s").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val audio = File(appRoot, "downloaded-audio.m4s").apply { writeBytes(byteArrayOf(4, 5, 6)) }
        val resolver = FakeResolver(
            MediaResolution.Success(video, audio, qualityId = 16, codecId = DashSelection.H264_CODEC_ID),
        )
        val environment = environment(resolverOverride = resolver)

        val result = withOutput(environment) { output ->
            environment.session.run(task().copy(source = ExportSource.DIRECT, page = 0), output)
        }

        assertTrue(result is ExportResult.Success)
        val success = result as ExportResult.Success
        assertEquals(16, success.qualityId)
        assertEquals(DashSelection.H264_CODEC_ID, success.codecId)
        assertEquals(ExportStateWrite.PERSISTED, success.stateWrite)
    }

    @Test
    fun `the resolver's media origin is carried into a successful result`() {
        val appRoot = temporary.newFolder()
        val video = File(appRoot, "cached-video.m4s").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val audio = File(appRoot, "cached-audio.m4s").apply { writeBytes(byteArrayOf(4, 5, 6)) }
        val resolver = FakeResolver(
            MediaResolution.Success(video, audio, origin = MediaOrigin.CACHE),
        )
        val environment = environment(resolverOverride = resolver)

        val result = withOutput(environment) { output ->
            environment.session.run(task().copy(source = ExportSource.DIRECT, page = 0), output)
        }

        assertTrue(result is ExportResult.Success)
        assertEquals(MediaOrigin.CACHE, (result as ExportResult.Success).origin)
    }

    @Test
    fun `cancellation while resolving media persists CANCELLED without a partial output`() {
        val resolver = FakeResolver(cancelled = true)
        val environment = environment(resolverOverride = resolver)

        val result = withOutput(environment) { output ->
            environment.session.run(task().copy(source = ExportSource.DIRECT, page = 0), output)
        }

        assertTrue(result is ExportResult.Cancelled)
        val cancelled = result as ExportResult.Cancelled
        assertFalse(cancelled.outputMayBePartial)
        assertEquals(ExportStateWrite.PERSISTED, cancelled.stateWrite)
        assertEquals(ExportStatus.CANCELLED, environment.store.loadLastResult()!!.status)
        assertEquals(0, environment.backend.remuxCalls)
        assertEquals(1, resolver.released)
    }

    @Test
    fun `a resolver that throws is reported with its fixed code and still released`() {
        val resolver = FakeResolver(throwing = true)
        val environment = environment(resolverOverride = resolver)

        val result = withOutput(environment) { output ->
            environment.session.run(task().copy(source = ExportSource.DIRECT, page = 0), output)
        }

        assertTrue(result is ExportResult.Failure)
        val failure = result as ExportResult.Failure
        assertEquals(ExportErrorCode.DOWNLOAD_FAILED, failure.code)
        assertEquals(ExportStateWrite.PERSISTED, failure.stateWrite)
        assertFalse(failure.outputMayBePartial)
        assertEquals(1, resolver.released)
        assertEquals(0, environment.backend.remuxCalls)
    }

    @Test
    fun `a remux failure is reported with its code and partial-output warning`() {
        val environment = environment()
        environment.backend.failure = ExportErrorCode.OUTPUT_WRITE_FAILED

        val result = withOutput(environment) { output ->
            environment.session.run(task(), output)
        }

        assertTrue(result is ExportResult.Failure)
        val failure = result as ExportResult.Failure
        assertEquals(ExportErrorCode.OUTPUT_WRITE_FAILED, failure.code)
        assertEquals(ExportStateWrite.PERSISTED, failure.stateWrite)
        assertTrue(failure.outputMayBePartial)
        assertEquals(ExportStatus.FAILED, environment.store.loadLastResult()!!.status)
    }

    @Test
    fun `cancellation during remux persists CANCELLED`() {
        val environment = environment()
        environment.backend.onRemux = { environment.session.cancel() }

        val result = withOutput(environment) { output ->
            environment.session.run(task(), output)
        }

        assertTrue(result is ExportResult.Cancelled)
        assertEquals(ExportStateWrite.PERSISTED, (result as ExportResult.Cancelled).stateWrite)
        assertEquals(ExportStatus.CANCELLED, environment.store.loadLastResult()!!.status)
        assertNull(environment.store.loadLastResult()!!.errorCode)
    }

    @Test
    fun `cancellation requested before the job starts is honoured`() {
        val environment = environment()
        environment.session.cancel()

        val result = withOutput(environment) { output ->
            environment.session.run(task(), output)
        }

        assertTrue(result is ExportResult.Cancelled)
        assertFalse((result as ExportResult.Cancelled).outputMayBePartial)
        assertEquals(ExportStatus.CANCELLED, environment.store.loadLastResult()!!.status)
        assertEquals(0, environment.backend.remuxCalls)
    }

    @Test
    fun `a failed result write is not presented as a clean success`() {
        val environment = environment()
        environment.backend.onRemux = { environment.storage.failWrites = true }

        val result = withOutput(environment) { output ->
            environment.session.run(task(), output)
        }

        assertTrue(result is ExportResult.Success)
        assertEquals(ExportStateWrite.FAILED, (result as ExportResult.Success).stateWrite)
        assertEquals(ExportStatus.RUNNING, environment.store.loadInProgress()!!.status)
    }

    @Test
    fun `a second start while a job is running returns busy`() {
        val environment = environment(sourceFactory = { directory -> BlockingSource(validRows(directory)) })
        val blocking = environment.source as BlockingSource
        val results = arrayOfNulls<ExportResult>(1)

        val worker = Thread {
            results[0] = withOutput(environment) { output ->
                environment.session.run(task(), output)
            }
        }
        worker.start()
        assertTrue(blocking.entered.await(5, TimeUnit.SECONDS))

        val second = withOutput(environment) { output ->
            environment.session.run(task(), output)
        }
        assertEquals(ExportResult.Busy, second)

        blocking.release.countDown()
        worker.join(5_000)
        assertFalse(worker.isAlive)
        assertTrue(results[0] is ExportResult.Success)
    }

    private fun environment(
        source: CacheEntrySource? = null,
        sourceFactory: ((File) -> CacheEntrySource)? = null,
        deleteTempFile: (File) -> Boolean = { it.delete() },
        resolverOverride: ExportMediaResolver? = null,
    ): Environment {
        val appRoot = temporary.newFolder()
        val root = File(appRoot, "download").apply { mkdirs() }
        val entryDir = File(root, "entry").apply { mkdirs() }
        File(entryDir, "video.m4s").writeBytes(byteArrayOf(1, 2, 3))
        File(entryDir, "audio.m4s").writeBytes(byteArrayOf(4, 5, 6))

        val storage = FakeStorage()
        val store = ExportStateStore(storage)
        val backend = FakeBackend()
        val entrySource = sourceFactory?.invoke(entryDir) ?: source ?: FakeSource(validRows(entryDir))
        val resolver = CacheMediaResolver(
            source = entrySource,
            downloadRoot = root,
            classifier = TrackClassifier { file ->
                when (file.name) {
                    "video.m4s" -> "video/avc"
                    "audio.m4s" -> "audio/mp4"
                    else -> null
                }
            },
        )
        val session = ExportSession(
            resolverFactory = { resolverOverride ?: resolver },
            store = store,
            remuxerFactory = { task ->
                MediaRemuxer(backend, File(appRoot, task.tempKey()), deleteTempFile = deleteTempFile)
            },
            mutex = ExportMutex(),
            clock = { 10_000L },
        )
        return Environment(appRoot, entryDir, entrySource, store, storage, backend, session)
    }

    private fun validRows(entryDir: File): List<CacheEntryRow> {
        val inner = """{"avid":18994029,"bvid":"BV1MW411H79p","is_completed":true,"page_data":{"cid":30988039,"page":1}}"""
        val entry = """{"json_str":"${inner.replace("\\", "\\\\").replace("\"", "\\\"")}"}"""
        return listOf(CacheEntryRow(entry, "file://" + entryDir.absolutePath))
    }

    private fun <T> withOutput(environment: Environment, block: (FileDescriptor) -> T): T {
        val outputFile = File(environment.appRoot, "output.mp4")
        FileOutputStream(outputFile).use { stream ->
            return block(stream.fd)
        }
    }

    private fun task() = ExportTask(
        source = ExportSource.CACHE,
        bvid = "BV1MW411H79p",
        aid = 18_994_029L,
        cid = 30_988_039L,
        page = 1,
        partTitle = "P1 标题",
        createdAt = 1_000L,
    )

    private data class Environment(
        val appRoot: File,
        val entryDir: File,
        val source: CacheEntrySource,
        val store: ExportStateStore,
        val storage: FakeStorage,
        val backend: FakeBackend,
        val session: ExportSession,
    )

    private class FakeSource(private val rows: List<CacheEntryRow>?) : CacheEntrySource {
        var queries = 0

        override fun query(page: Int, bvid: String): List<CacheEntryRow>? {
            queries++
            return rows
        }
    }

    private class BlockingSource(private val rows: List<CacheEntryRow>) : CacheEntrySource {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)

        override fun query(page: Int, bvid: String): List<CacheEntryRow>? {
            entered.countDown()
            release.await(5, TimeUnit.SECONDS)
            return rows
        }
    }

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

    private class FakeBackend : RemuxBackend {
        var failure: ExportErrorCode? = null
        var onRemux: (() -> Unit)? = null
        var rejectFirstMuxer = false
        var remuxCalls = 0
        var copyCalls = 0

        override fun remux(
            request: RemuxRequest,
            output: FileDescriptor,
            totalBytes: Long,
            maxOutputBytes: Long,
            checkCancelled: () -> Boolean,
            onProgress: (RemuxProgress) -> Unit,
        ): Long {
            remuxCalls++
            onRemux?.invoke()
            if (checkCancelled()) throw RemuxCancelledException()
            if (rejectFirstMuxer && remuxCalls == 1) throw MuxerRejectedException()
            failure?.let { throw RemuxFailureException(it) }
            return 321L
        }

        override fun copy(
            source: File,
            output: FileDescriptor,
            maxOutputBytes: Long,
            checkCancelled: () -> Boolean,
            onProgress: (Long) -> Unit,
        ): Long {
            copyCalls++
            if (checkCancelled()) throw RemuxCancelledException()
            return 321L
        }
    }

    /** Stand-in for a direct-download or cache resolver with a scripted outcome. */
    private class FakeResolver(
        private val outcome: MediaResolution = MediaResolution.Failure(ExportErrorCode.DOWNLOAD_FAILED),
        private val cancelled: Boolean = false,
        private val throwing: Boolean = false,
        private val releaseSucceeds: Boolean = true,
    ) : ExportMediaResolver {
        override val unexpectedFailureCode = ExportErrorCode.DOWNLOAD_FAILED
        var resolved = 0
        var released = 0

        override fun resolve(
            task: ExportTask,
            onProgress: (RemuxProgress) -> Unit,
            checkCancelled: () -> Boolean,
        ): MediaResolution {
            resolved++
            if (cancelled) throw MediaCancelledException()
            if (throwing) throw IllegalStateException("scripted resolver failure")
            return outcome
        }

        override fun release(): Boolean {
            released++
            return releaseSucceeds
        }
    }
}
