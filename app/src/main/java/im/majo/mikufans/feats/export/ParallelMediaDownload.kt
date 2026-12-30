package im.majo.mikufans.feats.export

import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/** Local capacity and write failures are never fixed by changing the media source. */
internal val LOCAL_DOWNLOAD_FAILURES = setOf(
    ExportErrorCode.STORAGE_UNAVAILABLE,
    ExportErrorCode.TARGET_UNAVAILABLE,
    ExportErrorCode.OUTPUT_SPACE_INSUFFICIENT,
    ExportErrorCode.OUTPUT_WRITE_FAILED,
    ExportErrorCode.DOWNLOAD_TOO_LARGE,
)

/** One source attempt owns both workers and waits for them before its files are reused. */
internal class ParallelMediaDownload(private val downloader: MediaDownloader) {
    fun download(
        selection: MediaSelection.Selected,
        video: File,
        audio: File,
        checkCancelled: () -> Boolean,
        onProgress: (RemuxProgress) -> Unit,
    ): ExportErrorCode? {
        if (checkCancelled()) throw MediaCancelledException()
        val stopped = AtomicBoolean(false)
        val cancelled = AtomicBoolean(false)
        val failure = AtomicReference<Failure?>()
        val progress = TrackProgress(onProgress)
        val start = CountDownLatch(1)

        fun stop() {
            if (stopped.compareAndSet(false, true)) {
                progress.close()
                downloader.cancelActive()
            }
        }

        fun fail(value: Failure) {
            while (true) {
                val previous = failure.get()
                // A concurrent local failure must never be hidden by a retryable
                // network failure; switching sources cannot repair local storage.
                if (previous != null && (value.code !in LOCAL_DOWNLOAD_FAILURES || previous.code in LOCAL_DOWNLOAD_FAILURES)) return
                if (failure.compareAndSet(previous, value)) {
                    stop()
                    return
                }
            }
        }

        fun worker(candidate: MediaCandidate, file: File, index: Int) = Thread({
            try {
                start.await()
                val isCancelled = { stopped.get() || checkCancelled() }
                if (isCancelled()) throw MediaCancelledException()
                when (val result = downloader.download(candidate, file, isCancelled) { done, total ->
                    progress.update(index, done, total)
                }) {
                    DownloadOutcome.Ok -> if (!file.isFile || file.length() <= 0L) {
                        fail(Failure(ExportErrorCode.SOURCE_UNREADABLE))
                    }
                    is DownloadOutcome.Failed -> fail(Failure(result.code))
                }
            } catch (ignored: MediaCancelledException) {
                if (!stopped.get()) {
                    cancelled.set(true)
                    stop()
                }
            } catch (ignored: LocalMediaWriteException) {
                fail(Failure(ExportErrorCode.OUTPUT_WRITE_FAILED))
            } catch (error: Exception) {
                fail(Failure(error = error))
            }
        }, if (index == 0) "mikufans-video" else "mikufans-audio")

        progress.begin()
        val threads = listOf(worker(selection.video, video, 0), worker(selection.audio, audio, 1))
        var started = 0
        var interrupted = false
        try {
            threads.forEach { it.start(); started++ }
        } catch (error: Exception) {
            fail(Failure(error = error))
        } finally {
            start.countDown()
        }

        for (thread in threads.take(started)) {
            while (thread.isAlive) {
                if (checkCancelled()) {
                    cancelled.set(true)
                    stop()
                }
                try {
                    thread.join(50L)
                } catch (ignored: InterruptedException) {
                    interrupted = true
                    cancelled.set(true)
                    stop()
                }
            }
        }
        progress.close()
        if (interrupted) Thread.currentThread().interrupt()
        if (cancelled.get() || checkCancelled()) throw MediaCancelledException()
        failure.get()?.let { failed ->
            failed.error?.let { throw it }
            return failed.code
        }
        return null
    }

    private data class Failure(val code: ExportErrorCode? = null, val error: Exception? = null)

    /** Callbacks are serialized, and callbacks retained by an old attempt are ignored. */
    private class TrackProgress(private val report: (RemuxProgress) -> Unit) {
        private val bytes = LongArray(2)
        private val totals = LongArray(2)
        private var open = true

        @Synchronized
        fun begin() = report(RemuxProgress(0, 0, 0, 0, TransferPhase.DOWNLOAD))

        @Synchronized
        fun update(index: Int, done: Long, total: Long) {
            if (!open) return
            val nextBytes = done.coerceAtLeast(0L)
            val nextTotal = total.coerceAtLeast(0L)
            if (nextBytes < bytes[index] || (totals[index] > 0L && nextTotal != totals[index])) {
                report(RemuxProgress(0, 0, 0, 0, TransferPhase.RETRYING))
            }
            bytes[index] = nextBytes
            totals[index] = nextTotal
            val combined = safeAdd(bytes[0], bytes[1])
            val expected = if (totals.all { it > 0L }) safeAdd(totals[0], totals[1]) else 0L
            report(RemuxProgress(0, combined, expected, 0, TransferPhase.DOWNLOAD))
        }

        @Synchronized
        fun close() { open = false }

        private fun safeAdd(a: Long, b: Long): Long = if (a > Long.MAX_VALUE - b) Long.MAX_VALUE else a + b
    }
}
