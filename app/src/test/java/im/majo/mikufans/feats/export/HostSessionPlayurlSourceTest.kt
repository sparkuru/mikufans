package im.majo.mikufans.feats.export

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HostSessionPlayurlSourceTest {
    @Test
    fun `discovery and exact download query the locked part and requested tier`() {
        val transports = mutableListOf<FakeTransport>()
        val source = HostSessionPlayurlSource {
            FakeTransport(
                nav = """{"origin_ok":true,"http":200,"code":0,"login":true}""",
                playurl = PLAYURL_JSON,
            ).also { transports += it }
        }
        assertEquals(QualityOptions.Available(listOf(80, 32)), source.qualities(task()) { false })
        assertTrue(transports[0].scripts.last().contains("avid=${task().aid}&cid=${task().cid}&qn=127"))
        assertEquals(80, (source.obtainExact(task(), 80) { false } as MediaSelection.Selected).qualityId)
        assertTrue(transports[1].scripts.last().contains("avid=${task().aid}&cid=${task().cid}&qn=80"))
        assertEquals(1, transports[0].closes)
        assertEquals(1, transports[1].closes)
    }

    @Test
    fun `an authorized session selects the highest H264 representation for this task`() {
        val transport = FakeTransport(
            nav = """{"origin_ok":true,"http":200,"code":0,"login":true}""",
            playurl = PLAYURL_JSON,
        )
        val source = HostSessionPlayurlSource { transport }
        val selection = source.obtain(task()) { false }

        assertTrue(selection is MediaSelection.Selected)
        assertEquals(80, (selection as MediaSelection.Selected).qualityId)
        assertEquals(2, transport.evaluations)
        assertEquals(1, transport.closes)
        assertTrue(transport.scripts.all { it.startsWith("(async function(){try{") })
    }

    @Test
    fun `an anonymous session stops before requesting playurl and stays recoverable`() {
        val transport = FakeTransport(nav = """{"origin_ok":true,"http":200,"code":0,"login":false}""", playurl = PLAYURL_JSON)
        val selection = HostSessionPlayurlSource { transport }.obtain(task()) { false }

        assertEquals(MediaSelection.Rejected(ExportErrorCode.DIRECT_REPLY_UNAVAILABLE), selection)
        assertEquals(1, transport.evaluations)
        assertEquals(1, transport.closes)
    }

    @Test
    fun `a non-boolean login string is not treated as an authorized session`() {
        val transport = FakeTransport(nav = """{"origin_ok":true,"http":200,"code":0,"login":"true"}""", playurl = PLAYURL_JSON)

        assertEquals(
            MediaSelection.Rejected(ExportErrorCode.DIRECT_REPLY_UNAVAILABLE),
            HostSessionPlayurlSource { transport }.obtain(task()) { false },
        )
        assertEquals(1, transport.evaluations)
        assertEquals(1, transport.closes)
    }

    @Test
    fun `an unavailable page or timed-out script is a recoverable unavailability`() {
        val unopened = FakeTransport(open = false)
        assertEquals(
            MediaSelection.Rejected(ExportErrorCode.DIRECT_REPLY_UNAVAILABLE),
            HostSessionPlayurlSource { unopened }.obtain(task()) { false },
        )
        assertEquals(0, unopened.evaluations)
        assertEquals(1, unopened.closes)

        val timedOut = FakeTransport(nav = null, playurl = PLAYURL_JSON)
        assertEquals(
            MediaSelection.Rejected(ExportErrorCode.DIRECT_REPLY_UNAVAILABLE),
            HostSessionPlayurlSource { timedOut }.obtain(task()) { false },
        )
        assertEquals(1, timedOut.closes)
    }

    @Test
    fun `a nonzero nav code is a recoverable unavailability`() {
        val transport = FakeTransport(
            nav = """{"origin_ok":true,"http":200,"code":-101,"login":true}""",
            playurl = PLAYURL_JSON,
        )

        assertEquals(
            MediaSelection.Rejected(ExportErrorCode.DIRECT_REPLY_UNAVAILABLE),
            HostSessionPlayurlSource { transport }.obtain(task()) { false },
        )
        assertEquals(1, transport.evaluations)
        assertEquals(1, transport.closes)
    }

    @Test
    fun `preview and DRM answers are hard rejections`() {
        val preview = FakeTransport(
            nav = """{"origin_ok":true,"http":200,"code":0,"login":true}""",
            playurl = """{"origin_ok":true,"http":200,"code":0,"is_preview":true,"dash":"missing"}""",
        )
        assertEquals(
            MediaSelection.Rejected(ExportErrorCode.DIRECT_RESTRICTED),
            HostSessionPlayurlSource { preview }.obtain(task()) { false },
        )
        assertEquals(1, preview.closes)

        val drm = FakeTransport(
            nav = """{"origin_ok":true,"http":200,"code":0,"login":true}""",
            playurl = """{"origin_ok":true,"http":200,"code":0,"is_preview":false,"drm_tech_type":3}""",
        )
        assertEquals(
            MediaSelection.Rejected(ExportErrorCode.DIRECT_RESTRICTED),
            HostSessionPlayurlSource { drm }.obtain(task()) { false },
        )
        assertEquals(1, drm.closes)

        val flagAnomaly = FakeTransport(
            nav = """{"origin_ok":true,"http":200,"code":0,"login":true}""",
            playurl = """{"origin_ok":true,"http":200,"code":0,"is_preview":null,"dash":"missing"}""",
        )
        assertEquals(
            MediaSelection.Rejected(ExportErrorCode.DIRECT_RESTRICTED),
            HostSessionPlayurlSource { flagAnomaly }.obtain(task()) { false },
        )
        assertEquals(1, flagAnomaly.closes)
    }

    @Test
    fun `cancellation propagates and still closes the transport`() {
        val transport = FakeTransport(nav = """{"origin_ok":true,"http":200,"code":0,"login":true}""", cancelInEvaluate = true)

        var cancelled = false
        try {
            HostSessionPlayurlSource { transport }.obtain(task()) { false }
        } catch (expected: MediaCancelledException) {
            cancelled = true
        }

        assertTrue(cancelled)
        assertEquals(1, transport.closes)
    }

    @Test
    fun `every obtain uses its own transport and invalid tasks never create one`() {
        var created = 0
        val source = HostSessionPlayurlSource {
            created++
            FakeTransport(nav = """{"origin_ok":true,"http":200,"code":0,"login":true}""", playurl = PLAYURL_JSON)
        }

        assertEquals(
            MediaSelection.Rejected(ExportErrorCode.TASK_INVALID),
            source.obtain(task().copy(aid = 0L)) { false },
        )
        assertEquals(
            MediaSelection.Rejected(ExportErrorCode.SOURCE_UNSUPPORTED),
            source.obtain(task().copy(source = ExportSource.CACHE, page = 1)) { false },
        )
        assertEquals(0, created)

        assertTrue(source.obtain(task()) { false } is MediaSelection.Selected)
        assertTrue(source.obtain(task()) { false } is MediaSelection.Selected)
        assertEquals(2, created)
    }

    @Test
    fun `a playurl answer without a usable H264 track stays recoverable`() {
        val transport = FakeTransport(
            nav = """{"origin_ok":true,"http":200,"code":0,"login":true}""",
            playurl = """{"origin_ok":true,"http":200,"code":0,"dash":{"video":[{"id":120,"codecid":12,
                "bandwidth":9000000,"baseUrl":"https://a.bilivideo.com/v120.m4s"}],"audio":[]}}""",
        )
        assertEquals(
            MediaSelection.Rejected(ExportErrorCode.TRACK_UNSUPPORTED),
            HostSessionPlayurlSource { transport }.obtain(task()) { false },
        )
        assertEquals(1, transport.closes)
    }

    @Test
    fun `a late result arriving after close cannot leak into the next task`() {
        val latePayloads = mutableListOf<String>()
        var created = 0
        val source = HostSessionPlayurlSource {
            created++
            if (created == 1) {
                object : HostSessionTransport {
                    var closed = false

                    override fun open(checkCancelled: () -> Boolean): Boolean = false

                    override fun evaluate(script: String, checkCancelled: () -> Boolean): String? = null

                    override fun close() {
                        closed = true
                        // Simulate a WebView callback arriving after teardown.
                        latePayloads += PLAYURL_JSON
                    }
                }
            } else {
                FakeTransport(
                    nav = """{"origin_ok":true,"http":200,"code":0,"login":true}""",
                    playurl = PLAYURL_JSON,
                )
            }
        }

        assertEquals(
            MediaSelection.Rejected(ExportErrorCode.DIRECT_REPLY_UNAVAILABLE),
            source.obtain(task()) { false },
        )
        val second = source.obtain(task()) { false }

        assertTrue(second is MediaSelection.Selected)
        assertEquals(80, (second as MediaSelection.Selected).qualityId)
        assertEquals(listOf(PLAYURL_JSON), latePayloads)
        assertEquals(2, created)
    }

    private fun task() = ExportTask(
        source = ExportSource.DIRECT,
        bvid = "BV1g1Ufz4EYQ",
        aid = 117_823_468_733_905L,
        cid = 44_639_127_918L,
        page = 0,
        partTitle = "标题",
        createdAt = 1_000L,
    )

    private class FakeTransport(
        private val open: Boolean = true,
        private val nav: String? = null,
        private val playurl: String? = null,
        private val cancelInEvaluate: Boolean = false,
    ) : HostSessionTransport {
        val scripts = mutableListOf<String>()
        var evaluations = 0
        var closes = 0

        override fun open(checkCancelled: () -> Boolean): Boolean {
            if (checkCancelled()) throw MediaCancelledException()
            return open
        }

        override fun evaluate(script: String, checkCancelled: () -> Boolean): String? {
            if (checkCancelled()) throw MediaCancelledException()
            scripts += script
            evaluations++
            if (cancelInEvaluate) throw MediaCancelledException()
            return if (nav != null && script.contains("/x/web-interface/nav")) nav else playurl
        }

        override fun close() {
            closes++
        }
    }

    private companion object {
        const val PLAYURL_JSON = """
            {"origin_ok":true,"http":200,"code":0,"is_preview":false,"drm_tech_type":0,"dash":{
              "video":[
                {"id":32,"codecid":7,"bandwidth":900000,"baseUrl":"https://a.bilivideo.com/v32.m4s"},
                {"id":80,"codecid":7,"bandwidth":3000000,"baseUrl":"https://a.bilivideo.com/v80.m4s"}
              ],
              "audio":[
                {"id":30280,"codecid":0,"bandwidth":192000,"baseUrl":"https://a.bilivideo.com/a192.m4s"}
              ]}}
        """
    }
}
