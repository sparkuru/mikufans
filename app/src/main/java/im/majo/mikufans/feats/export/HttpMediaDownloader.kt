package im.majo.mikufans.feats.export

import okhttp3.OkHttpClient
import okhttp3.Call
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

internal sealed class DownloadOutcome {
    data object Ok : DownloadOutcome()

    data class Failed(val code: ExportErrorCode) : DownloadOutcome()
}

/**
 * Signals a local file open/write/close failure so neither backup addresses nor later
 * media sources are tried: retrying another address cannot fix a broken destination.
 */
internal class LocalMediaWriteException : IOException("local media write failed")

/**
 * Fetches one media representation into a private file.
 *
 * Implementations must throw [MediaCancelledException] when [checkCancelled] turns true,
 * write only to the given [File], and never log or persist an address. A local write
 * failure throws [LocalMediaWriteException] instead of a retryable [DownloadOutcome].
 */
internal interface MediaDownloader {
    /** Abort any in-flight requests belonging to the current pair of tracks. */
    fun cancelActive() {}

    fun download(
        candidate: MediaCandidate,
        target: File,
        checkCancelled: () -> Boolean,
        onBytes: (downloaded: Long, expected: Long) -> Unit,
    ): DownloadOutcome
}

/**
 * OkHttp downloader for one DASH track.
 *
 * Addresses were already normalised by [MediaAddressPolicy]. Redirects are not followed
 * by the client: each hop is validated again, so a CDN redirect cannot move the request
 * to an unrelated host or back to plaintext. Backup addresses are tried in order and each
 * attempt starts from an empty file; a local file failure aborts that loop immediately.
 *
 * The per-file cap equals the muxer's total cap; exceeding it is reported as
 * [ExportErrorCode.DOWNLOAD_TOO_LARGE] instead of downloading unbounded data.
 */
internal class HttpMediaDownloader(
    client: OkHttpClient,
    private val availableBytes: () -> Long,
    private val maxBytes: Long = MAX_MEDIA_BYTES,
    private val openOutput: (File) -> FileOutputStream = ::FileOutputStream,
) : MediaDownloader {
    private val client = client.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .build()
    private val activeCalls = mutableSetOf<Call>()

    override fun cancelActive() {
        val calls = synchronized(activeCalls) { activeCalls.toList() }
        calls.forEach { it.cancel() }
    }

    override fun download(
        candidate: MediaCandidate,
        target: File,
        checkCancelled: () -> Boolean,
        onBytes: (downloaded: Long, expected: Long) -> Unit,
    ): DownloadOutcome {
        var lastCode = ExportErrorCode.DOWNLOAD_FAILED
        for (address in candidate.addresses) {
            if (checkCancelled()) throw MediaCancelledException()
            when (val outcome = attempt(address, target, checkCancelled, onBytes)) {
                DownloadOutcome.Ok -> return outcome
                is DownloadOutcome.Failed -> {
                    if (checkCancelled()) throw MediaCancelledException()
                    lastCode = outcome.code
                    target.delete()
                }
            }
        }
        return DownloadOutcome.Failed(lastCode)
    }

    private fun attempt(
        address: String,
        target: File,
        checkCancelled: () -> Boolean,
        onBytes: (downloaded: Long, expected: Long) -> Unit,
    ): DownloadOutcome {
        val (response, call) = open(address, checkCancelled)
            ?: return DownloadOutcome.Failed(ExportErrorCode.DOWNLOAD_FAILED)
        try {
            // A cancel during the blocking connect or redirect chain must still stop the
            // job before anything is written.
            if (checkCancelled()) throw MediaCancelledException()
            if (!response.isSuccessful) {
                return DownloadOutcome.Failed(ExportErrorCode.DOWNLOAD_FAILED)
            }
            val body = response.body
            val expected = body.contentLength()
            if (expected > maxBytes) return DownloadOutcome.Failed(ExportErrorCode.DOWNLOAD_TOO_LARGE)
            val available = runCatching { availableBytes() }.getOrDefault(-1L)
            if (expected > 0L && available >= 0L && available < expected + FREE_SPACE_MARGIN) {
                return DownloadOutcome.Failed(ExportErrorCode.OUTPUT_SPACE_INSUFFICIENT)
            }

            onBytes(0L, if (expected > 0L) expected else 0L)

            var written = 0L
            val output = try {
                openOutput(target)
            } catch (ignored: IOException) {
                throw LocalMediaWriteException()
            }
            try {
                body.byteStream().use { input ->
                    val buffer = ByteArray(BUFFER_BYTES)
                    while (true) {
                        if (checkCancelled()) throw MediaCancelledException()
                        val read = try {
                            input.read(buffer)
                        } catch (ignored: IOException) {
                            return DownloadOutcome.Failed(ExportErrorCode.DOWNLOAD_FAILED)
                        }
                        if (read < 0) break
                        if (read == 0) continue
                        if (checkCancelled()) throw MediaCancelledException()
                        written += read
                        if (written > maxBytes) {
                            return DownloadOutcome.Failed(ExportErrorCode.DOWNLOAD_TOO_LARGE)
                        }
                        try {
                            output.write(buffer, 0, read)
                        } catch (ignored: IOException) {
                            throw LocalMediaWriteException()
                        }
                        onBytes(written, if (expected > 0L) expected else 0L)
                    }
                }
                try {
                    output.flush()
                } catch (ignored: IOException) {
                    throw LocalMediaWriteException()
                }
            } finally {
                try {
                    output.close()
                } catch (ignored: IOException) {
                    // Cancellation takes priority over a close error during teardown.
                    if (!checkCancelled()) throw LocalMediaWriteException()
                }
            }
            // A short body (the server closed early) would otherwise be muxed as if the
            // track were complete.
            if (expected > 0L && written != expected) {
                return DownloadOutcome.Failed(ExportErrorCode.DOWNLOAD_FAILED)
            }
            return if (written > 0L) DownloadOutcome.Ok else DownloadOutcome.Failed(ExportErrorCode.DOWNLOAD_FAILED)
        } catch (cancelled: MediaCancelledException) {
            throw cancelled
        } catch (local: LocalMediaWriteException) {
            throw local
        } catch (ignored: IOException) {
            return DownloadOutcome.Failed(ExportErrorCode.DOWNLOAD_FAILED)
        } finally {
            runCatching { response.close() }
            synchronized(activeCalls) { activeCalls.remove(call) }
        }
    }

    /** Follows at most [MAX_REDIRECTS] hops, each re-validated by the address policy. */
    private fun open(address: String, checkCancelled: () -> Boolean): Pair<Response, Call>? {
        var current = MediaAddressPolicy.normalize(address) ?: return null
        repeat(MAX_REDIRECTS + 1) {
            if (checkCancelled()) throw MediaCancelledException()
            val request = Request.Builder()
                .url(current)
                .header("Referer", REFERER)
                .header("User-Agent", USER_AGENT)
                .build()
            val call = client.newCall(request)
            synchronized(activeCalls) { activeCalls.add(call) }
            val response = try {
                // A sibling may have failed just before this call was registered.
                if (checkCancelled()) throw MediaCancelledException()
                call.execute()
            } catch (cancelled: MediaCancelledException) {
                synchronized(activeCalls) { activeCalls.remove(call) }
                call.cancel()
                throw cancelled
            } catch (ignored: IOException) {
                synchronized(activeCalls) { activeCalls.remove(call) }
                if (checkCancelled()) throw MediaCancelledException()
                return null
            }
            if (response.code !in REDIRECT_CODES) return response to call
            val location = response.header("Location")
            response.close()
            synchronized(activeCalls) { activeCalls.remove(call) }
            current = MediaAddressPolicy.normalizeRedirect(current, location) ?: return null
        }
        return null
    }

    private companion object {
        /** Matches [MediaRemuxer]'s total cap; the muxer still rejects a larger sum. */
        const val MAX_MEDIA_BYTES = 4L * 1024L * 1024L * 1024L
        const val FREE_SPACE_MARGIN = 16L * 1024L * 1024L
        const val BUFFER_BYTES = 64 * 1024
        const val MAX_REDIRECTS = 3

        /**
         * The CDN answers 403 (and bounces to an anti-leech host) for the app user agent,
         * but serves the same signed address to a desktop browser agent with a normal
         * bilibili referer. Neither header is a credential.
         */
        const val REFERER = "https://www.bilibili.com/"
        const val USER_AGENT = "Mozilla/5.0 BiliDroid/3.20.4 (bbcallen@gmail.com)"

        val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
    }
}
