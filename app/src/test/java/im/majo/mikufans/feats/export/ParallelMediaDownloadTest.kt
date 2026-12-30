package im.majo.mikufans.feats.export

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

class ParallelMediaDownloadTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test(timeout = 5000)
    fun `both tracks enter before either finishes and progress is combined`() {
        val entered = CountDownLatch(2)
        val reports = CopyOnWriteArrayList<RemuxProgress>()
        val downloader = object : MediaDownloader {
            override fun download(candidate: MediaCandidate, target: File, checkCancelled: () -> Boolean,
                                  onBytes: (Long, Long) -> Unit): DownloadOutcome {
                entered.countDown()
                check(entered.await(2, TimeUnit.SECONDS)) { "tracks did not overlap" }
                onBytes(0, 100)
                target.writeBytes(ByteArray(50))
                onBytes(50, 100)
                target.appendBytes(ByteArray(50))
                onBytes(100, 100)
                return DownloadOutcome.Ok
            }
        }

        val error = ParallelMediaDownload(downloader).download(
            selection("host"), File(temporary.root, "video"), File(temporary.root, "audio"), { false }, { reports.add(it) },
        )

        assertEquals(null, error)
        assertEquals(0L, entered.count)
        assertEquals(200L, reports.last().bytes)
        assertEquals(200L, reports.last().totalBytes)
        assertTrue(reports.zipWithNext().all { (a, b) -> a.bytes <= b.bytes })
        assertTrue(reports.any { it.totalBytes == 0L })
    }

    @Test(timeout = 5000)
    fun `unknown length stays indeterminate even when the other track is known`() {
        val reports = CopyOnWriteArrayList<RemuxProgress>()
        val downloader = object : MediaDownloader {
            override fun download(candidate: MediaCandidate, target: File, checkCancelled: () -> Boolean,
                                  onBytes: (Long, Long) -> Unit): DownloadOutcome {
                target.writeText("data")
                onBytes(4, if (candidate.id == 30280) 0 else 4)
                return DownloadOutcome.Ok
            }
        }
        assertEquals(null, ParallelMediaDownload(downloader).download(
            selection("host"), File(temporary.root, "video"), File(temporary.root, "audio"), { false }, { reports.add(it) },
        ))
        assertTrue(reports.all { it.totalBytes == 0L })
        assertEquals(8L, reports.last().bytes)
    }

    @Test(timeout = 5000)
    fun `failure stops the other track before fallback and ignores the old callback`() {
        val audioStarted = CountDownLatch(1)
        val audioExited = AtomicBoolean(false)
        val aborts = AtomicInteger()
        val oldCallback = AtomicReference<(Long, Long) -> Unit>()
        val reports = CopyOnWriteArrayList<RemuxProgress>()
        val downloader = object : MediaDownloader {
            override fun cancelActive() { aborts.incrementAndGet() }

            override fun download(candidate: MediaCandidate, target: File, checkCancelled: () -> Boolean,
                                  onBytes: (Long, Long) -> Unit): DownloadOutcome {
                val host = candidate.addresses.first().contains("host")
                if (host && candidate.id == 30280) {
                    target.writeText("old audio")
                    oldCallback.set(onBytes)
                    onBytes(9, 100)
                    audioStarted.countDown()
                    val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2)
                    while (!checkCancelled() && System.nanoTime() < deadline) Thread.yield()
                    check(checkCancelled()) { "sibling was not stopped" }
                    audioExited.set(true)
                    throw MediaCancelledException()
                }
                if (host) {
                    check(audioStarted.await(2, TimeUnit.SECONDS))
                    target.writeText("old video")
                    return DownloadOutcome.Failed(ExportErrorCode.DOWNLOAD_FAILED)
                }
                check(audioExited.get()) { "fallback started before the old worker exited" }
                check(!target.exists()) { "fallback reused an old track" }
                oldCallback.get()?.invoke(99_999, 100_000)
                target.writeText("new ${candidate.id}")
                onBytes(4, 4)
                return DownloadOutcome.Ok
            }
        }
        val resolver = DirectMediaResolver(
            primary = DirectMediaSource { _, _ -> selection("host") },
            downloader = downloader,
            tempRoot = temporary.root,
            fallback = DirectMediaSource { _, _ -> selection("public") },
        )

        val result = resolver.resolve(task(), { reports.add(it) }) as MediaResolution.Success

        assertEquals(MediaOrigin.PUBLIC, result.origin)
        assertEquals("new 32", result.video.readText())
        assertEquals("new 30280", result.audio.readText())
        assertTrue(aborts.get() > 0)
        assertTrue(reports.any { it.phase == TransferPhase.RETRYING })
        assertTrue(reports.none { it.bytes >= 99_999 })
        assertTrue(resolver.release())
    }

    @Test(timeout = 5000)
    fun `a concurrent local write failure prevents fallback after a network failure`() {
        val audioStarted = CountDownLatch(1)
        val aborted = CountDownLatch(1)
        val fallbackCalls = AtomicInteger()
        val downloader = object : MediaDownloader {
            override fun cancelActive() { aborted.countDown() }
            override fun download(candidate: MediaCandidate, target: File, checkCancelled: () -> Boolean,
                                  onBytes: (Long, Long) -> Unit): DownloadOutcome {
                if (candidate.id == 30280) {
                    audioStarted.countDown()
                    check(aborted.await(2, TimeUnit.SECONDS))
                    throw LocalMediaWriteException()
                }
                check(audioStarted.await(2, TimeUnit.SECONDS))
                return DownloadOutcome.Failed(ExportErrorCode.DOWNLOAD_FAILED)
            }
        }
        val resolver = DirectMediaResolver(
            primary = DirectMediaSource { _, _ -> selection("host") },
            downloader = downloader,
            tempRoot = temporary.root,
            fallback = DirectMediaSource { _, _ -> fallbackCalls.incrementAndGet(); selection("public") },
        )

        assertEquals(MediaResolution.Failure(ExportErrorCode.OUTPUT_WRITE_FAILED), resolver.resolve(task()))
        assertEquals(0, fallbackCalls.get())
        assertTrue(resolver.release())
    }

    @Test(timeout = 5000)
    fun `a backup address resets progress through an explicit retry phase`() {
        val reports = CopyOnWriteArrayList<RemuxProgress>()
        val downloader = object : MediaDownloader {
            override fun download(candidate: MediaCandidate, target: File, checkCancelled: () -> Boolean,
                                  onBytes: (Long, Long) -> Unit): DownloadOutcome {
                if (candidate.id == 32) {
                    onBytes(50, 100)
                    onBytes(0, 100)
                }
                target.writeBytes(ByteArray(100))
                onBytes(100, 100)
                return DownloadOutcome.Ok
            }
        }
        assertEquals(null, ParallelMediaDownload(downloader).download(
            selection("host"), File(temporary.root, "video"), File(temporary.root, "audio"), { false }, { reports.add(it) },
        ))
        assertTrue(reports.any { it.phase == TransferPhase.RETRYING })
        assertEquals(200L, reports.last().bytes)
        assertEquals(200L, reports.last().totalBytes)
    }

    @Test(timeout = 5000)
    fun `user cancellation stops both workers without trying another source`() {
        val entered = CountDownLatch(2)
        val cancelled = AtomicBoolean(false)
        val fallbackCalls = AtomicInteger()
        val exits = AtomicInteger()
        val outcome = AtomicReference<Throwable?>()
        val downloader = object : MediaDownloader {
            override fun download(candidate: MediaCandidate, target: File, checkCancelled: () -> Boolean,
                                  onBytes: (Long, Long) -> Unit): DownloadOutcome {
                target.writeText("partial")
                entered.countDown()
                val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2)
                while (!checkCancelled() && System.nanoTime() < deadline) Thread.yield()
                check(checkCancelled()) { "cancel did not reach worker" }
                exits.incrementAndGet()
                throw MediaCancelledException()
            }
        }
        val resolver = DirectMediaResolver(
            primary = DirectMediaSource { _, _ -> selection("host") },
            downloader = downloader,
            tempRoot = temporary.root,
            fallback = DirectMediaSource { _, _ -> fallbackCalls.incrementAndGet(); selection("public") },
        )
        val thread = Thread {
            try { resolver.resolve(task(), checkCancelled = cancelled::get) }
            catch (error: Throwable) { outcome.set(error) }
        }
        thread.start()
        assertTrue(entered.await(2, TimeUnit.SECONDS))
        cancelled.set(true)
        thread.join(2000)

        assertFalse(thread.isAlive)
        assertTrue(outcome.get() is MediaCancelledException)
        assertEquals(2, exits.get())
        assertEquals(0, fallbackCalls.get())
        val directory = File(temporary.root, task().tempKey() + "-media")
        assertFalse(File(directory, "video.m4s").exists())
        assertFalse(File(directory, "audio.m4s").exists())
        assertTrue(resolver.release())
    }

    private fun selection(source: String) = MediaSelection.Selected(
        MediaCandidate(32, 7, 100, listOf("https://a.bilivideo.com/$source-video")),
        MediaCandidate(30280, 0, 100, listOf("https://a.bilivideo.com/$source-audio")),
        32,
    )

    private fun task() = ExportTask(ExportSource.DIRECT, "BV1MW411H79p", 18_994_029, 30_988_039, 0, "标题", 1000)
}
