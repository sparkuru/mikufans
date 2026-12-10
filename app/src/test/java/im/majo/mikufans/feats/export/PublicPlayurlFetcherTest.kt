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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Exercises the anonymous playurl boundary: fixed status mapping, bounded reads, no
 * cookies and no redirect following. Every response comes from an interceptor, so no
 * network or real API behaviour is assumed.
 */
class PublicPlayurlFetcherTest {
    @Test
    fun `the request targets the documented endpoint without cookies`() {
        val server = FakeServer { ok(it, """{"code":0}""") }

        val response = fetcher(server).fetch(18_994_029L, 30_988_039L) { false }

        assertEquals(PublicPlayurlResponse.Body("""{"code":0}"""), response)
        val request = server.lastRequest!!
        assertEquals("https", request.url.scheme)
        assertEquals("api.bilibili.com", request.url.host)
        assertEquals("/x/player/playurl", request.url.encodedPath)
        assertEquals("18994029", request.url.queryParameter("avid"))
        assertEquals("30988039", request.url.queryParameter("cid"))
        assertEquals("64", request.url.queryParameter("qn"))
        assertEquals("16", request.url.queryParameter("fnval"))
        assertEquals("1", request.url.queryParameter("fourk"))
        assertEquals("https://www.bilibili.com/", request.header("Referer"))
        assertTrue(request.header("User-Agent")!!.contains("Mozilla"))
        assertNull(request.header("Cookie"))
    }

    @Test
    fun `a 403 is reported as an unavailable public source`() {
        val server = FakeServer { status(it, 403) }

        assertEquals(
            PublicPlayurlResponse.Failed(ExportErrorCode.PUBLIC_SOURCE_UNAVAILABLE),
            fetcher(server).fetch(1L, 2L) { false },
        )
    }

    @Test
    fun `a redirect is not followed`() {
        val server = FakeServer { url ->
            build(url, 302, emptyBody(), mapOf("Location" to "https://evil.example/playurl"))
        }

        val response = fetcher(server).fetch(1L, 2L) { false }

        assertEquals(PublicPlayurlResponse.Failed(ExportErrorCode.PUBLIC_SOURCE_UNAVAILABLE), response)
        assertEquals(1, server.calls)
    }

    @Test
    fun `a declared body above the cap is refused before reading`() {
        val server = FakeServer { url -> ok(url, fakeBody(declared = 1_000L, data = ByteArray(10))) }

        assertEquals(
            PublicPlayurlResponse.Failed(ExportErrorCode.PUBLIC_SOURCE_UNAVAILABLE),
            fetcher(server, maxBytes = 100).fetch(1L, 2L) { false },
        )
    }

    @Test
    fun `an undeclared body above the cap is refused`() {
        val server = FakeServer { url -> ok(url, fakeBody(declared = -1L, data = ByteArray(400) { 1 })) }

        assertEquals(
            PublicPlayurlResponse.Failed(ExportErrorCode.PUBLIC_SOURCE_UNAVAILABLE),
            fetcher(server, maxBytes = 100).fetch(1L, 2L) { false },
        )
    }

    @Test
    fun `a pre-request cancellation stops the fetch`() {
        val server = FakeServer { ok(it, """{"code":0}""") }

        val thrown = runCatching { fetcher(server).fetch(1L, 2L) { true } }.exceptionOrNull()

        assertTrue("expected a cancel, got $thrown", thrown is MediaCancelledException)
        assertEquals(0, server.calls)
    }

    @Test
    fun `an invalid identity is rejected without a request`() {
        val server = FakeServer { ok(it, "{}") }

        assertEquals(
            PublicPlayurlResponse.Failed(ExportErrorCode.TASK_INVALID),
            fetcher(server).fetch(0L, 2L) { false },
        )
        assertEquals(0, server.calls)
    }

    private fun fetcher(server: Interceptor, maxBytes: Int = 1_048_576): OkHttpPublicPlayurlFetcher {
        val client = OkHttpClient.Builder().addInterceptor(server).build()
        return OkHttpPublicPlayurlFetcher(client, maxResponseBytes = maxBytes)
    }

    private fun ok(url: String, json: String): Response =
        build(url, 200, json.toResponseBody(MEDIA_TYPE))

    private fun ok(url: String, body: ResponseBody): Response = build(url, 200, body)

    private fun status(url: String, code: Int): Response = build(url, code, emptyBody())

    private fun emptyBody(): ResponseBody = ByteArray(0).toResponseBody(MEDIA_TYPE)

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

    private fun fakeBody(declared: Long, data: ByteArray): ResponseBody = object : ResponseBody() {
        override fun contentType() = MEDIA_TYPE

        override fun contentLength(): Long = declared

        override fun source(): BufferedSource = Buffer().write(data)
    }

    private class FakeServer(private val handler: (String) -> Response) : Interceptor {
        var lastRequest: Request? = null
        var calls = 0

        override fun intercept(chain: Interceptor.Chain): Response {
            calls++
            lastRequest = chain.request()
            val url = chain.request().url.toString()
            return handler(url).newBuilder().request(chain.request()).build()
        }
    }

    private companion object {
        val MEDIA_TYPE = "application/json".toMediaType()
    }
}
