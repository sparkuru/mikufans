package im.majo.mikufans.feats

import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody

internal object HistoricalSponsorRegressionCases {
    fun cases(): List<Pair<String, () -> Unit>> = listOf(
        "history single-part metadata and record filtering" to ::validRecords,
        "history rejects multipart and CID mismatch before page request" to ::ineligibleVideo,
        "history rejects malformed metadata and wrong identity" to ::invalidMetadata,
        "history validates complete multi-page results" to ::pagination,
        "history rejects incomplete or repeated pages" to ::invalidPagination,
        "history rejects malformed and oversized pages" to ::invalidPages,
        "history fallback preserves authoritative API results" to ::fallbackOrder,
        "history stops before page request when playback changes" to ::cancelledRequest,
    )

    private fun validRecords() {
        val rows = listOf(
            row(1, start = "00:02.500", end = "00:05.125", votes = "2🔒👑"),
            row(2, start = "01:02:03.000", end = "01:02:04.000", category = "过场/开场动画"),
            row(3, hidden = "是"),
            row(4, shadowHidden = "是"),
            row(5, votes = "-1"),
            row(6, category = "未知"),
            row(7, action = "🔇"),
            row(8, start = "00:05.000", end = "00:05.000"),
            row(9, start = "00:60.000"),
            row(10, votes = "1invalid"),
            row(11, action = "⏭️invalid"),
        )
        val fixture = Fixture(VIDEO, metadata(VIDEO), mapOf(1 to page(VIDEO, rows, rows.size)))
        val result = fixture.history()
        check(result.status == BilibiliSponsorBlock.FetchStatus.SUCCESS)
        check(result.segments.map { it.category } == listOf("sponsor", "intro"))
        check(result.segments.first().segment.contentEquals(floatArrayOf(2.5f, 5.125f)))
        check(result.segments.last().segment[0] == 3723f)
        check(result.segments.all { it.cid.isEmpty() && it.source == BilibiliSponsorBlock.SegmentSource.HISTORICAL_UNVERIFIED })
        check(fixture.pageRequests == 1)
    }

    private fun ineligibleVideo() {
        val multipart = Fixture(VIDEO, metadata(VIDEO, parts = 2), emptyMap())
        check(multipart.history().status == BilibiliSponsorBlock.FetchStatus.EMPTY)
        check(multipart.pageRequests == 0)
        val mismatch = Fixture(VIDEO, metadata(VIDEO, cid = 222), emptyMap())
        check(mismatch.history().status == BilibiliSponsorBlock.FetchStatus.EMPTY)
        check(mismatch.pageRequests == 0)
    }

    private fun invalidMetadata() {
        listOf("not-json", metadata("BV0000000009"), """{"code":0,"data":{"bvid":"$VIDEO"}}""")
            .forEach { response ->
                val fixture = Fixture(VIDEO, response, emptyMap())
                check(fixture.history().status == BilibiliSponsorBlock.FetchStatus.FAILED)
                check(fixture.pageRequests == 0)
            }
    }

    private fun pagination() {
        val first = (1..25).map { row(it) }
        val fixture = Fixture(VIDEO, metadata(VIDEO), mapOf(
            1 to page(VIDEO, first, 26),
            2 to page(VIDEO, listOf(row(26)), 26),
        ))
        val result = fixture.history()
        check(result.status == BilibiliSponsorBlock.FetchStatus.SUCCESS)
        check(result.segments.size == 26)
        check(result.segments.map { it.uuid }.toSet().size == 26)
        check(fixture.pageRequests == 2)
        val none = Fixture(VIDEO, metadata(VIDEO), mapOf(1 to page(VIDEO, emptyList(), 0)))
        check(none.history().status == BilibiliSponsorBlock.FetchStatus.EMPTY)
    }

    private fun invalidPagination() {
        val first = (1..25).map { row(it) }
        val variants = listOf(
            mapOf(1 to page(VIDEO, first.dropLast(1), 26)),
            mapOf(1 to page(VIDEO, first, 26), 2 to page(VIDEO, listOf(row(1)), 26)),
            mapOf(1 to page(VIDEO, first, 26), 2 to page(VIDEO, listOf(row(26)), 27)),
            mapOf(1 to page(VIDEO, emptyList(), 201)),
        )
        variants.forEach { pages ->
            check(Fixture(VIDEO, metadata(VIDEO), pages).history().status == BilibiliSponsorBlock.FetchStatus.FAILED)
        }
    }

    private fun invalidPages() {
        val good = page(VIDEO, listOf(row(1)), 1)
        val variants = listOf(
            good.replace("<title>$VIDEO", "<title>BV0000000009"),
            good.replace("<span>$VIDEO</span>", "<span>BV0000000009</span>"),
            good.replace("<span>$VIDEO</span>", "<span>bv0000000001</span>"),
            good.replace("<th>开始</th>", "<th>未知</th>"),
            good.replace("Query results: 1", "Query results: 1 Query results: 1"),
            good.replace(uuid(1), "bad-uuid"),
            "x".repeat(513 * 1024),
        )
        variants.forEach { html ->
            check(Fixture(VIDEO, metadata(VIDEO), mapOf(1 to html)).history().status == BilibiliSponsorBlock.FetchStatus.FAILED)
        }
    }

    private fun fallbackOrder() {
        val video = "BV0000000002"
        val matched = """[{"videoID":"$video","segments":[{"segment":[1,2],"cid":"999","UUID":"other-part","category":"sponsor","actionType":"skip"}]}]"""
        var lookups = 0
        val api = apiClient(200, matched)
        val result = BilibiliSponsorBlock(video, "111", setOf("sponsor"), api, listOf(API_URL), allowHistorical = true) { _, _ ->
            lookups++
            error("matched video must not fall back")
        }.getSegments()
        check(result.status == BilibiliSponsorBlock.FetchStatus.EMPTY && lookups == 0)

        val missingVideo = "BV0000000003"
        val fallback = BilibiliSponsorBlock(missingVideo, "111", setOf("sponsor"), apiClient(200, "[]"), listOf(API_URL), allowHistorical = true) { _, _ ->
            lookups++
            BilibiliSponsorBlock.FetchResult(BilibiliSponsorBlock.FetchStatus.EMPTY, emptyList())
        }.getSegments()
        check(fallback.status == BilibiliSponsorBlock.FetchStatus.EMPTY && lookups == 1)

        val legacy = BilibiliSponsorBlock("BV0000000004", "111", setOf("sponsor"), apiClient(404, ""), listOf(API_URL)) { _, _ ->
            lookups++
            error("non-player callers must not query history")
        }.getSegments()
        check(legacy.status == BilibiliSponsorBlock.FetchStatus.NOT_FOUND && lookups == 1)
    }

    private fun cancelledRequest() {
        val fixture = Fixture(VIDEO, metadata(VIDEO), mapOf(1 to page(VIDEO, listOf(row(1)), 1)))
        var checks = 0
        val result = fixture.history { checks++ == 0 }
        check(result.status == BilibiliSponsorBlock.FetchStatus.FAILED)
        check(fixture.pageRequests == 0)
    }

    private class Fixture(
        private val video: String,
        private val metadata: String,
        private val pages: Map<Int, String>,
    ) {
        var pageRequests = 0
            private set
        private val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val body = when (request.url.encodedPath) {
                "/metadata" -> metadata
                "/video/$video/" -> {
                    pageRequests++
                    pages[request.url.queryParameter("page")?.toIntOrNull()] ?: error("unexpected page")
                }
                else -> error("unexpected request")
            }
            response(request, 200, body)
        }.build()

        fun history(requestAllowed: () -> Boolean = { true }): BilibiliSponsorBlock.FetchResult = HistoricalSponsorSegments(
            client,
            metadataUrl = "https://example.test/metadata",
            browserUrl = "https://example.test/video/",
            requestAllowed = requestAllowed,
        ).fetch(video, "111")
    }

    private fun apiClient(code: Int, body: String) = OkHttpClient.Builder().addInterceptor { chain ->
        response(chain.request(), code, body)
    }.build()

    private fun response(request: okhttp3.Request, code: Int, body: String): Response = Response.Builder()
        .request(request)
        .protocol(Protocol.HTTP_1_1)
        .code(code)
        .message("fixture")
        .body(body.toResponseBody())
        .build()

    private fun metadata(bvid: String, cid: Int = 111, parts: Int = 1): String {
        val pages = (1..parts).joinToString(",") { """{"page":$it,"cid":${cid + it - 1}}""" }
        return """{"code":0,"data":{"bvid":"$bvid","videos":$parts,"cid":$cid,"pages":[$pages]}}"""
    }

    private fun page(bvid: String, rows: List<String>, count: Int): String = """
        <html><head><title>$bvid | BSB Browser</title></head><body>
        <h1 class="hero-title"><span>$bvid</span></h1><div>Query results: $count</div>
        <table><tr>${HEADERS.joinToString("") { "<th>$it</th>" }}</tr>${rows.joinToString("")}</table>
        </body></html>
    """.trimIndent()

    private fun row(
        id: Int,
        start: String = "00:01.000",
        end: String = "00:03.000",
        votes: String = "1",
        category: String = "赞助/恰饭",
        shadowHidden: String = "—",
        action: String = "⏭️",
        hidden: String = "—",
    ): String = listOf(
        "2026-01-01", start, end, "00:02.000", votes, "0", category, shadowHidden,
        "<textarea>${uuid(id)}</textarea><div>✂🔗</div>", "tester", action, hidden, "tester-id",
    ).joinToString("", "<tr>", "</tr>") { "<td>$it</td>" }

    private fun uuid(id: Int) = (if (id % 2 == 0) "%064x" else "%065x").format(id)
    private const val VIDEO = "BV0000000001"
    private const val API_URL = "https://example.test/api/"
    private val HEADERS = listOf("提交时间", "开始", "结束", "时长", "投票", "观看", "类型", "伪隐藏", "UUID", "用户名", "操作", "隐藏", "用户公开ID")
}
