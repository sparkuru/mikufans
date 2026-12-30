package im.majo.mikufans.feats.export

import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.IOException

/** One anonymous playurl fetch: either a bounded JSON body or a fixed failure code. */
internal sealed class PublicPlayurlResponse {
    data class Body(val json: String) : PublicPlayurlResponse()

    data class Failed(val code: ExportErrorCode) : PublicPlayurlResponse()
}

/**
 * Fetches `x/player/playurl` without cookies or account credentials.
 *
 * The client never follows a redirect: a moved request would leave the documented API
 * endpoint and could answer from an unrelated host. Callers only see a fixed failure code;
 * the request URL, response body and any media address stay out of logs and state.
 */
internal fun interface PublicPlayurlFetcher {
    fun fetch(aid: Long, cid: Long, checkCancelled: () -> Boolean): PublicPlayurlResponse

    fun fetchExact(aid: Long, cid: Long, qualityId: Int, checkCancelled: () -> Boolean): PublicPlayurlResponse =
        fetch(aid, cid, checkCancelled)
}

internal class OkHttpPublicPlayurlFetcher(
    client: OkHttpClient,
    private val maxResponseBytes: Int = MAX_RESPONSE_BYTES,
) : PublicPlayurlFetcher {
    private val client = client.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    override fun fetch(aid: Long, cid: Long, checkCancelled: () -> Boolean): PublicPlayurlResponse =
        fetchWithQuality(aid, cid, QUALITY, checkCancelled)

    override fun fetchExact(aid: Long, cid: Long, qualityId: Int, checkCancelled: () -> Boolean): PublicPlayurlResponse =
        fetchWithQuality(aid, cid, qualityId.toString(), checkCancelled)

    private fun fetchWithQuality(aid: Long, cid: Long, quality: String, checkCancelled: () -> Boolean): PublicPlayurlResponse {
        if (aid <= 0L || cid <= 0L) return PublicPlayurlResponse.Failed(ExportErrorCode.TASK_INVALID)
        if (checkCancelled()) throw MediaCancelledException()

        val url = HttpUrl.Builder()
            .scheme("https")
            .host(API_HOST)
            .addPathSegment("x")
            .addPathSegment("player")
            .addPathSegment("playurl")
            .addQueryParameter("avid", aid.toString())
            .addQueryParameter("cid", cid.toString())
            .addQueryParameter("qn", quality)
            .addQueryParameter("fnval", DASH_FLAG)
            .addQueryParameter("fourk", FOUR_K)
            .build()
        val request = Request.Builder()
            .url(url)
            .header("Referer", REFERER)
            .header("User-Agent", USER_AGENT)
            .build()

        val response = try {
            client.newCall(request).execute()
        } catch (ignored: IOException) {
            return PublicPlayurlResponse.Failed(ExportErrorCode.PUBLIC_SOURCE_UNAVAILABLE)
        }
        return response.use { current ->
            if (!current.isSuccessful) {
                return@use PublicPlayurlResponse.Failed(ExportErrorCode.PUBLIC_SOURCE_UNAVAILABLE)
            }
            val body = current.body
            val declared = body.contentLength()
            if (declared > maxResponseBytes) {
                return@use PublicPlayurlResponse.Failed(ExportErrorCode.PUBLIC_SOURCE_UNAVAILABLE)
            }
            val json = try {
                readBounded(body.byteStream(), checkCancelled)
            } catch (cancelled: MediaCancelledException) {
                throw cancelled
            } catch (ignored: IOException) {
                null
            } ?: return@use PublicPlayurlResponse.Failed(ExportErrorCode.PUBLIC_SOURCE_UNAVAILABLE)
            PublicPlayurlResponse.Body(json)
        }
    }

    private fun readBounded(
        input: java.io.InputStream,
        checkCancelled: () -> Boolean,
    ): String? {
        input.use { stream ->
            val output = ByteArrayOutputStream(minOf(maxResponseBytes, 64 * 1024))
            val buffer = ByteArray(BUFFER_BYTES)
            var total = 0
            while (true) {
                if (checkCancelled()) throw MediaCancelledException()
                val read = stream.read(buffer)
                if (read < 0) break
                if (read == 0) continue
                total += read
                if (total > maxResponseBytes) return null
                output.write(buffer, 0, read)
            }
            return String(output.toByteArray(), Charsets.UTF_8)
        }
    }

    private companion object {
        const val API_HOST = "api.bilibili.com"
        const val QUALITY = "64"
        const val DASH_FLAG = "16"
        const val FOUR_K = "1"
        const val MAX_RESPONSE_BYTES = 1_048_576
        const val BUFFER_BYTES = 16 * 1024
        const val REFERER = "https://www.bilibili.com/"
        const val USER_AGENT =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
    }
}

/** Public playurl fallback for a direct download; used only after a host download fails. */
internal class PublicPlayurlMediaSource(
    private val fetcher: PublicPlayurlFetcher,
) : DirectMediaSource {
    override fun obtain(task: ExportTask, checkCancelled: () -> Boolean): MediaSelection {
        if (checkCancelled()) throw MediaCancelledException()
        if (task.aid <= 0L || task.cid <= 0L) {
            return MediaSelection.Rejected(ExportErrorCode.TASK_INVALID)
        }
        return when (val response = fetcher.fetch(task.aid, task.cid, checkCancelled)) {
            is PublicPlayurlResponse.Body -> PublicPlayurl.select(response.json)
            is PublicPlayurlResponse.Failed -> MediaSelection.Rejected(response.code)
        }
    }

    override fun obtainExact(task: ExportTask, qualityId: Int, checkCancelled: () -> Boolean): MediaSelection {
        if (checkCancelled()) throw MediaCancelledException()
        if (task.aid <= 0L || task.cid <= 0L || qualityId <= 0) {
            return MediaSelection.Rejected(ExportErrorCode.TASK_INVALID)
        }
        return when (val response = fetcher.fetchExact(task.aid, task.cid, qualityId, checkCancelled)) {
            is PublicPlayurlResponse.Body -> PublicPlayurl.select(response.json, qualityId)
            is PublicPlayurlResponse.Failed -> MediaSelection.Rejected(response.code)
        }
    }
}
