package im.majo.mikufans.feats.export

import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import okio.BufferedSource
import okio.Source
import okio.Timeout
import okio.buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Exercises the download boundary that the resolver relies on: address policy on every
 * hop, size caps, truncation and cancellation. Every response is produced by an
 * interceptor, so no network or CDN behaviour is assumed.
 */
class HttpMediaDownloaderTest {
    @get:Rule
    val temporary = TemporaryFolder()

    @Test
    fun `an address outside the policy is never requested`() {
        val server = FakeServer { url -> ok(url) }
        val outcome = downloader(server).fetch(
            candidate("https://evil.example/v.m4s"),
            target(),
        )

        assertEquals(DownloadOutcome.Failed(ExportErrorCode.DOWNLOAD_FAILED), outcome)
        assertTrue(server.requested.isEmpty())
    }

    @Test
    fun `a redirect outside the policy is refused after the first hop`() {
        val server = FakeServer { url ->
            redirect(url, "https://evil.example/v.m4s")
        }

        val outcome = downloader(server).fetch(candidate(VIDEO), target())

        assertEquals(DownloadOutcome.Failed(ExportErrorCode.DOWNLOAD_FAILED), outcome)
        assertEquals(listOf(VIDEO), server.requested)
        assertFalse(target().exists())
    }

    @Test
    fun `a whitelisted redirect is followed and its body is written`() {
        val server = FakeServer { url ->
            if (url == VIDEO) {
                redirect(url, "https://b.bilivideo.com/moved.m4s")
            } else {
                ok(url, ByteArray(600) { 1 })
            }
        }

        val outcome = downloader(server).fetch(candidate(VIDEO), target())

        assertEquals(DownloadOutcome.Ok, outcome)
        assertEquals(listOf(VIDEO, "https://b.bilivideo.com/moved.m4s"), server.requested)
        assertEquals(600L, target().length())
    }

    @Test
    fun `a declared length above the cap is refused before writing`() {
        val server = FakeServer { url -> ok(url, fakeBody(declared = 5_000L, data = ByteArray(10))) }

        val outcome = downloader(server, maxBytes = 1_024L).fetch(candidate(VIDEO), target())

        assertEquals(DownloadOutcome.Failed(ExportErrorCode.DOWNLOAD_TOO_LARGE), outcome)
        assertFalse(target().exists())
    }

    @Test
    fun `an undeclared body larger than the cap stops at the cap`() {
        val server = FakeServer { url -> ok(url, fakeBody(declared = -1L, data = ByteArray(4_000) { 7 })) }

        val outcome = downloader(server, maxBytes = 1_024L).fetch(candidate(VIDEO), target())

        assertEquals(DownloadOutcome.Failed(ExportErrorCode.DOWNLOAD_TOO_LARGE), outcome)
        assertFalse(target().exists())
    }

    @Test
    fun `a body shorter than its declared length is not reported as success`() {
        val server = FakeServer { url -> ok(url, fakeBody(declared = 1_000L, data = ByteArray(100) { 3 })) }

        val outcome = downloader(server).fetch(candidate(VIDEO), target())

        assertEquals(DownloadOutcome.Failed(ExportErrorCode.DOWNLOAD_FAILED), outcome)
        assertFalse(target().exists())
    }

    @Test
    fun `a backup address is used after the primary fails`() {
        val backup = "https://b.bilivideo.com/v-backup.m4s"
        val server = FakeServer { url ->
            if (url == VIDEO) status(url, 503) else ok(url, ByteArray(256) { 5 })
        }

        val outcome = downloader(server).fetch(candidate(VIDEO, backup), target())

        assertEquals(DownloadOutcome.Ok, outcome)
        assertEquals(listOf(VIDEO, backup), server.requested)
        assertEquals(256L, target().length())
    }

    @Test
    fun `cancellation during the read stops the download`() {
        val server = FakeServer { url -> ok(url, fakeBody(declared = -1L, data = ByteArray(400_000) { 9 })) }
        val data = target()
        var cancel = false

        val thrown = runCatching {
            downloader(server).fetch(candidate(VIDEO), data, { cancel }) { written, _ ->
                if (written > 0L) cancel = true
            }
        }.exceptionOrNull()

        assertTrue("expected a cancel, got $thrown", thrown is MediaCancelledException)
    }

    @Test(timeout = 5000)
    fun `cancellation aborts a blocked connection`() {
        val entered = CountDownLatch(1)
        val server = Interceptor { chain ->
            entered.countDown()
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2)
            while (!chain.call().isCanceled() && System.nanoTime() < deadline) Thread.yield()
            if (!chain.call().isCanceled()) throw AssertionError("connection was not cancelled")
            throw IOException("cancelled")
        }
        assertAbortsBlockedCall(server, entered)
    }

    @Test(timeout = 5000)
    fun `cancellation aborts a blocked body read`() {
        val entered = CountDownLatch(1)
        val server = Interceptor { chain ->
            val body = object : ResponseBody() {
                private val stream = object : Source {
                    override fun read(sink: Buffer, byteCount: Long): Long {
                        entered.countDown()
                        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2)
                        while (!chain.call().isCanceled() && System.nanoTime() < deadline) Thread.yield()
                        if (!chain.call().isCanceled()) throw AssertionError("read was not cancelled")
                        throw IOException("cancelled")
                    }
                    override fun timeout() = Timeout.NONE
                    override fun close() = Unit
                }.buffer()
                override fun contentType() = MEDIA_TYPE
                override fun contentLength() = -1L
                override fun source(): BufferedSource = stream
            }
            build(chain.request().url.toString(), 200, body)
        }
        assertAbortsBlockedCall(server, entered)
    }

    private fun assertAbortsBlockedCall(server: Interceptor, entered: CountDownLatch) {
        val cancelled = AtomicBoolean(false)
        val outcome = AtomicReference<Throwable?>()
        val downloader = downloader(server)
        val thread = Thread {
            try { downloader.fetch(candidate(VIDEO), target(), cancelled::get) }
            catch (error: Throwable) { outcome.set(error) }
        }
        thread.start()
        assertTrue(entered.await(2, TimeUnit.SECONDS))
        cancelled.set(true)
        downloader.cancelActive()
        thread.join(2000)
        assertFalse(thread.isAlive)
        assertTrue("expected cancellation, got ${outcome.get()}", outcome.get() is MediaCancelledException)
    }

    @Test
    fun `a local write failure aborts the address list instead of trying a backup`() {
        val backup = "https://b.bilivideo.com/v-backup.m4s"
        val server = FakeServer { url -> ok(url, ByteArray(600) { 1 }) }
        val downloader = downloader(
            server,
            openOutput = { file ->
                object : FileOutputStream(file) {
                    override fun write(buffer: ByteArray, offset: Int, length: Int) {
                        throw IOException("disk full")
                    }
                }
            },
        )

        try {
            downloader.fetch(candidate(VIDEO, backup), target())
            fail("expected a local write failure")
        } catch (expected: LocalMediaWriteException) {
            assertEquals(listOf(VIDEO), server.requested)
        }
    }

    @Test
    fun `a local file open failure aborts the address list`() {
        val backup = "https://b.bilivideo.com/v-backup.m4s"
        val server = FakeServer { url -> ok(url) }
        val downloader = downloader(server, openOutput = { throw IOException("unwritable") })

        try {
            downloader.fetch(candidate(VIDEO, backup), target())
            fail("expected a local write failure")
        } catch (expected: LocalMediaWriteException) {
            assertEquals(listOf(VIDEO), server.requested)
        }
    }

    @Test
    fun `cancellation wins over a local close failure`() {
        val server = FakeServer { url -> ok(url, fakeBody(declared = -1L, data = ByteArray(400_000) { 9 })) }
        val downloader = downloader(
            server,
            openOutput = { file ->
                object : FileOutputStream(file) {
                    override fun close() {
                        throw IOException("close failed")
                    }
                }
            },
        )
        var cancel = false

        try {
            downloader.fetch(candidate(VIDEO), target(), { cancel }) { written, _ ->
                if (written > 0L) cancel = true
            }
            fail("expected cancellation")
        } catch (expected: MediaCancelledException) {
            assertTrue(cancel)
        }
    }

    private fun HttpMediaDownloader.fetch(
        candidate: MediaCandidate,
        target: File,
        checkCancelled: () -> Boolean = { false },
        onBytes: (Long, Long) -> Unit = { _, _ -> },
    ): DownloadOutcome = download(candidate, target, checkCancelled, onBytes)

    private fun downloader(
        server: Interceptor,
        maxBytes: Long = 1L shl 20,
        openOutput: (File) -> FileOutputStream = ::FileOutputStream,
    ): HttpMediaDownloader {
        val client = OkHttpClient.Builder().addInterceptor(server).build()
        return HttpMediaDownloader(
            client,
            availableBytes = { Long.MAX_VALUE },
            maxBytes = maxBytes,
            openOutput = openOutput,
        )
    }

    private fun candidate(vararg addresses: String) = MediaCandidate(
        id = 32,
        codecid = DashSelection.H264_CODEC_ID,
        bandwidth = 900_000L,
        addresses = addresses.toList(),
    )

    private fun target() = File(temporary.root, "track.m4s")

    private fun ok(url: String, data: ByteArray = ByteArray(512) { 4 }): Response =
        build(url, 200, data.toResponseBody(MEDIA_TYPE))

    private fun ok(url: String, body: ResponseBody): Response = build(url, 200, body)

    private fun redirect(url: String, location: String): Response =
        build(url, 302, ByteArray(0).toResponseBody(MEDIA_TYPE), mapOf("Location" to location))

    private fun status(url: String, code: Int): Response =
        build(url, code, ByteArray(0).toResponseBody(MEDIA_TYPE))

    private fun build(
        url: String,
        code: Int,
        body: ResponseBody,
        headers: Map<String, String> = emptyMap(),
    ): Response = Response.Builder()
        .request(Request.Builder().url(url).build())
        .protocol(Protocol.HTTP_1_1)
        .code(code)
        .message("stub")
        .apply { headers.forEach { (name, value) -> header(name, value) } }
        .body(body)
        .build()

    /** Body whose declared length can disagree with the bytes it actually serves. */
    private fun fakeBody(declared: Long, data: ByteArray): ResponseBody = object : ResponseBody() {
        override fun contentType() = MEDIA_TYPE

        override fun contentLength(): Long = declared

        override fun source(): BufferedSource = Buffer().write(data)
    }

    private class FakeServer(private val handler: (String) -> Response) : Interceptor {
        val requested = mutableListOf<String>()

        override fun intercept(chain: Interceptor.Chain): Response {
            val url = chain.request().url.toString()
            requested += url
            return handler(url).newBuilder().request(chain.request()).build()
        }
    }

    private companion object {
        const val VIDEO = "https://a.bilivideo.com/v.m4s"
        val MEDIA_TYPE = "video/mp4".toMediaType()
    }
}
