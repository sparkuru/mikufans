package im.majo.mikufans.feats.export

import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Crosses the real fetcher and downloader boundaries with a fake HTTP layer: the host
 * media request answers 403 and the public playurl request answers a valid DASH body.
 * This is the observed device failure shape, not a claim about the live CDN.
 */
class DirectDownloadFallbackTest {
    @get:Rule
    val temporary = TemporaryFolder()

    @Test
    fun `a host 403 falls back to the public source and completes`() {
        val mediaCalls = CopyOnWriteArrayList<String>()
        val server = Interceptor { chain ->
            val request = chain.request()
            if (request.url.host == "api.bilibili.com") {
                response(request, 200, PLAYURL_JSON.toResponseBody(JSON_TYPE))
            } else {
                mediaCalls += request.url.encodedPath
                if (request.url.encodedPath == "/video.m4s") {
                    response(request, 403, ByteArray(0).toResponseBody(MEDIA_TYPE))
                } else {
                    response(request, 200, ByteArray(512) { 7 }.toResponseBody(MEDIA_TYPE))
                }
            }
        }
        val client = OkHttpClient.Builder().addInterceptor(server).build()
        val resolver = DirectMediaResolver(
            replies = PlaybackReplySource { _, _ -> reply() },
            downloader = HttpMediaDownloader(client, availableBytes = { Long.MAX_VALUE }),
            tempRoot = File(temporary.root, "mikufans-export"),
            fallback = PublicPlayurlMediaSource(OkHttpPublicPlayurlFetcher(client)),
        )

        val resolution = resolver.resolve(task())

        assertTrue("expected success, got $resolution", resolution is MediaResolution.Success)
        val success = resolution as MediaResolution.Success
        assertTrue(success.video.isFile)
        assertTrue(success.audio.isFile)
        // The host reply offered 32; the bytes actually fetched came from the public
        // source's 16 representation, so that is what the result must report.
        assertEquals(16, success.qualityId)
        assertEquals(DashSelection.H264_CODEC_ID, success.codecId)
        assertTrue(mediaCalls.contains("/video.m4s"))
        assertTrue(mediaCalls.contains("/public-video.m4s"))
        assertTrue(mediaCalls.contains("/public-audio.m4s"))
        resolver.release()
    }

    private fun response(request: Request, code: Int, body: okhttp3.ResponseBody): Response =
        Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message("stub")
            .body(body)
            .build()

    private fun task() = ExportTask(
        source = ExportSource.DIRECT,
        bvid = "BV1MW411H79p",
        aid = 18_994_029L,
        cid = 30_988_039L,
        page = 0,
        partTitle = "标题",
        createdAt = 1_000L,
    )

    private fun reply() = DirectPlaybackReply(
        aid = 18_994_029L,
        cid = 30_988_039L,
        videoType = DirectPlaybackReply.BIZ_TYPE_UGC,
        drmTechType = 0,
        preview = false,
        quality = 32,
        videos = listOf(
            DashMedia(
                id = 32,
                codecid = 7,
                bandwidth = 900_000L,
                baseUrl = "https://a.bilivideo.com/video.m4s",
                backupUrls = emptyList(),
            ),
        ),
        audios = listOf(
            DashMedia(
                id = 30280,
                codecid = 0,
                bandwidth = 192_000L,
                baseUrl = "https://a.bilivideo.com/audio.m4s",
                backupUrls = emptyList(),
            ),
        ),
        capturedAt = 1_000L,
    )

    private companion object {
        val JSON_TYPE = "application/json".toMediaType()
        val MEDIA_TYPE = "video/mp4".toMediaType()

        const val PLAYURL_JSON = """
            {"code":0,"data":{"dash":{
              "video":[{"id":16,"baseUrl":"https://c.bilivideo.com/public-video.m4s",
                        "bandwidth":300000,"codecid":7}],
              "audio":[{"id":30280,"baseUrl":"https://c.bilivideo.com/public-audio.m4s",
                        "bandwidth":192000,"codecid":0}]
            }}}
        """
    }
}
