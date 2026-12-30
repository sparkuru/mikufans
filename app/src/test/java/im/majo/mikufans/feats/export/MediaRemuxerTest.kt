package im.majo.mikufans.feats.export

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileDescriptor
import java.io.FileOutputStream

class MediaRemuxerTest {
    @get:Rule
    val temporary = TemporaryFolder()

    @Test
    fun `a missing or invalid descriptor is rejected before any media work`() {
        val fixture = fixture()
        val backend = FakeBackend()

        assertEquals(
            ExportErrorCode.TARGET_UNAVAILABLE,
            failure(remuxer(backend, fixture).remux(fixture.request, null, { false })),
        )
        assertEquals(
            ExportErrorCode.TARGET_UNAVAILABLE,
            failure(remuxer(backend, fixture).remux(fixture.request, FileDescriptor(), { false })),
        )
        assertEquals(0, backend.remuxCalls)
    }

    @Test
    fun `missing source files are rejected`() {
        val fixture = fixture()
        val request = RemuxRequest(File(fixture.directory, "missing.m4s"), fixture.audio)

        val result = withOpenOutput(fixture.directory) { output ->
            remuxer(FakeBackend(), fixture).remux(request, output, { false })
        }

        assertEquals(ExportErrorCode.SOURCE_UNREADABLE, failure(result))
    }

    @Test
    fun `the hard size limit is enforced before muxing`() {
        val fixture = fixture()
        val backend = FakeBackend()
        val remuxer = MediaRemuxer(backend, fixture.tempDir, maxOutputBytes = 10L)

        val result = withOpenOutput(fixture.directory) { output ->
            remuxer.remux(fixture.request, output, { false })
        }

        assertEquals(ExportErrorCode.OUTPUT_TOO_LARGE, failure(result))
        assertEquals(0, backend.remuxCalls)
    }

    @Test
    fun `direct muxing reports progress and never uses a temp file`() {
        val fixture = fixture()
        val backend = FakeBackend()
        val progress = mutableListOf<RemuxProgress>()

        val result = withOpenOutput(fixture.directory) { output ->
            remuxer(backend, fixture).remux(fixture.request, output, { false }) { progress += it }
        }

        assertTrue(result is RemuxResult.Success)
        val success = result as RemuxResult.Success
        assertEquals(123L, success.bytesWritten)
        assertFalse(success.usedTempFile)
        assertFalse(success.tempFileLeftover)
        assertEquals(listOf(TransferPhase.MERGING, TransferPhase.MERGING, TransferPhase.SAVING),
            progress.map { it.phase })
        assertEquals(12L, progress[1].totalBytes)
    }

    @Test
    fun `a rejected descriptor falls back to a private file and cleans it up`() {
        val fixture = fixture()
        val backend = FakeBackend().apply { rejectFirstMuxer = true }
        val progress = mutableListOf<RemuxProgress>()

        val result = withOpenOutput(fixture.directory) { output ->
            remuxer(backend, fixture).remux(fixture.request, output, { false }) { progress += it }
        }

        assertTrue(result is RemuxResult.Success)
        val success = result as RemuxResult.Success
        assertTrue(success.usedTempFile)
        assertFalse(success.tempFileLeftover)
        assertEquals(1, backend.copyCalls)
        assertTrue(progress.any { it.phase == TransferPhase.RETRYING_OUTPUT })
        assertEquals(TransferPhase.SAVING, progress.last().phase)
        assertTrue(fixture.tempDir.listFiles().isNullOrEmpty())
    }

    @Test
    fun `a temp file that cannot be deleted is reported`() {
        val fixture = fixture()
        val backend = FakeBackend().apply { rejectFirstMuxer = true }
        val remuxer = MediaRemuxer(
            backend = backend,
            tempDir = fixture.tempDir,
            deleteTempFile = { false },
        )

        val result = withOpenOutput(fixture.directory) { output ->
            remuxer.remux(fixture.request, output, { false })
        }

        assertTrue(result is RemuxResult.Success)
        assertTrue((result as RemuxResult.Success).tempFileLeftover)
        assertTrue(File(fixture.tempDir, "export-temp.mp4").exists())
        File(fixture.tempDir, "export-temp.mp4").delete()
    }

    @Test
    fun `insufficient temp space prevents the fallback write`() {
        val fixture = fixture()
        val backend = FakeBackend().apply { rejectFirstMuxer = true }
        val remuxer = MediaRemuxer(
            backend = backend,
            tempDir = fixture.tempDir,
            availableBytes = { 0L },
            tempMarginBytes = 1_024L,
        )

        val result = withOpenOutput(fixture.directory) { output ->
            remuxer.remux(fixture.request, output, { false })
        }

        assertEquals(ExportErrorCode.OUTPUT_SPACE_INSUFFICIENT, failure(result))
        assertEquals(1, backend.remuxCalls)
        assertEquals(0, backend.copyCalls)
    }

    @Test
    fun `cancellation before muxing returns a non-partial cancellation`() {
        val fixture = fixture()
        val backend = FakeBackend()

        val result = withOpenOutput(fixture.directory) { output ->
            remuxer(backend, fixture).remux(fixture.request, output, { true })
        }

        assertTrue(result is RemuxResult.Cancelled)
        assertFalse((result as RemuxResult.Cancelled).outputMayBePartial)
        assertEquals(0, backend.remuxCalls)
    }

    @Test
    fun `cancellation during muxing is recognised and marks a partial output`() {
        val fixture = fixture()
        val backend = FakeBackend().apply { cancelDuringRemux = true }

        val result = withOpenOutput(fixture.directory) { output ->
            remuxer(backend, fixture).remux(fixture.request, output, { false })
        }

        assertTrue(result is RemuxResult.Cancelled)
        val cancelled = result as RemuxResult.Cancelled
        assertTrue(cancelled.outputMayBePartial)
        assertFalse(cancelled.usedTempFile)
    }

    @Test
    fun `cancellation during the temp copy marks a partial output`() {
        val fixture = fixture()
        val backend = FakeBackend().apply {
            rejectFirstMuxer = true
            cancelDuringCopy = true
        }

        val result = withOpenOutput(fixture.directory) { output ->
            remuxer(backend, fixture).remux(fixture.request, output, { false })
        }

        assertTrue(result is RemuxResult.Cancelled)
        val cancelled = result as RemuxResult.Cancelled
        assertTrue(cancelled.usedTempFile)
        assertTrue(cancelled.outputMayBePartial)
        assertFalse(cancelled.tempFileLeftover)
        assertTrue(fixture.tempDir.listFiles().isNullOrEmpty())
    }

    @Test
    fun `backend failures keep their fixed error code`() {
        val fixture = fixture()
        val backend = FakeBackend().apply { failure = ExportErrorCode.OUTPUT_WRITE_FAILED }

        val direct = withOpenOutput(fixture.directory) { output ->
            remuxer(backend, fixture).remux(fixture.request, output, { false })
        }

        assertEquals(ExportErrorCode.OUTPUT_WRITE_FAILED, failure(direct))
        assertTrue((direct as RemuxResult.Failure).outputMayBePartial)

        val fallback = FakeBackend().apply {
            rejectFirstMuxer = true
            copyFailure = ExportErrorCode.OUTPUT_SPACE_INSUFFICIENT
        }
        val temp = withOpenOutput(fixture.directory) { output ->
            remuxer(fallback, fixture).remux(fixture.request, output, { false })
        }

        assertEquals(ExportErrorCode.OUTPUT_SPACE_INSUFFICIENT, failure(temp))
        assertTrue((temp as RemuxResult.Failure).outputMayBePartial)
    }

    private fun failure(result: RemuxResult): ExportErrorCode =
        (result as RemuxResult.Failure).code

    private fun remuxer(backend: RemuxBackend, fixture: Fixture): MediaRemuxer =
        MediaRemuxer(backend, fixture.tempDir)

    private fun fixture(): Fixture {
        val directory = temporary.newFolder("source")
        val video = File(directory, "video.m4s").apply { writeBytes(byteArrayOf(1, 2, 3, 4, 5, 6)) }
        val audio = File(directory, "audio.m4s").apply { writeBytes(byteArrayOf(7, 8, 9, 10, 11, 12)) }
        return Fixture(directory, video, audio, File(directory, "task-temp"))
    }

    private fun <T> withOpenOutput(directory: File, block: (FileDescriptor) -> T): T {
        val outputFile = File(directory, "output.mp4")
        FileOutputStream(outputFile).use { stream ->
            return block(stream.fd)
        }
    }

    private data class Fixture(
        val directory: File,
        val video: File,
        val audio: File,
        val tempDir: File,
    ) {
        val request: RemuxRequest get() = RemuxRequest(video, audio)
    }

    private class FakeBackend : RemuxBackend {
        var rejectFirstMuxer = false
        var cancelDuringRemux = false
        var cancelDuringCopy = false
        var failure: ExportErrorCode? = null
        var copyFailure: ExportErrorCode? = null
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
            if (checkCancelled()) throw RemuxCancelledException()
            if (rejectFirstMuxer && remuxCalls == 1) throw MuxerRejectedException()
            if (cancelDuringRemux) throw RemuxCancelledException()
            onProgress(RemuxProgress(1L, totalBytes, totalBytes, 1_000L))
            failure?.let { throw RemuxFailureException(it) }
            return 123L
        }

        override fun copy(
            source: File,
            output: FileDescriptor,
            maxOutputBytes: Long,
            checkCancelled: () -> Boolean,
            onProgress: (Long) -> Unit,
        ): Long {
            copyCalls++
            if (checkCancelled() || cancelDuringCopy) throw RemuxCancelledException()
            copyFailure?.let { throw RemuxFailureException(it) }
            onProgress(456L)
            return 456L
        }
    }
}
