package im.majo.mikufans.feats

import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody

internal object SponsorBlockRegressionCases {
    fun cases(): List<Pair<String, () -> Unit>> = listOf(
        "hash lookup, cache and part filtering" to ::hashLookupAndCache,
        "malformed time ranges and actions" to ::rejectMalformedSegments,
        "fallback succeeds after an unavailable source" to ::fallbackSucceeds,
        "failed sources are each attempted once" to ::failedSources,
        "invalid JSON leaves playback without segments" to ::invalidJson,
    )

    private fun hashLookupAndCache() {
        val video = "BV14741127BN"
        val fixture = fixture(
            200 to """[{"videoID":"other","segments":[]},{"videoID":"$video","segments":[
                {"segment":[1,5],"cid":"111","UUID":"first","category":"sponsor","actionType":"skip"},
                {"segment":[8,12],"cid":"222","UUID":"second","category":"intro","actionType":"skip"},
                {"segment":[15,18],"cid":"","UUID":"unknown","category":"sponsor","actionType":"skip"}
            ]}]""",
        )
        val first = fixture.fetch(video, "111", setOf("sponsor", "intro"))
        check(first.status == BilibiliSponsorBlock.FetchStatus.SUCCESS)
        check(first.segments.map { it.uuid } == listOf("first"))
        check(fixture.paths == listOf("/api/skipSegments/5759"))
        val second = fixture.fetch(video, "222", setOf("intro"))
        check(second.segments.map { it.uuid } == listOf("second"))
        check(fixture.fetch(video, "", setOf("sponsor")).segments.isEmpty())
        check(fixture.paths.size == 1)
    }

    private fun rejectMalformedSegments() {
        val video = "BVfixtureInvalid"
        val fixture = fixture(200 to """[{"videoID":"$video","segments":[
            {"segment":[-1,4],"cid":"1","UUID":"negative","category":"sponsor","actionType":"skip"},
            {"segment":[1e39,2e39],"cid":"1","UUID":"overflow","category":"sponsor","actionType":"skip"},
            {"segment":[16777216,16777217],"cid":"1","UUID":"collapsed","category":"sponsor","actionType":"skip"},
            {"segment":[4,4],"cid":"1","UUID":"empty","category":"sponsor","actionType":"skip"},
            {"segment":[4,6],"cid":"1","UUID":"mute","category":"sponsor","actionType":"mute"},
            {"segment":[5,7],"cid":"1","UUID":"valid","category":"sponsor","actionType":"skip"}
        ]}]""")
        check(fixture.fetch(video, "1", setOf("sponsor")).segments.map { it.uuid } == listOf("valid"))
    }

    private fun fallbackSucceeds() {
        val video = "BVfixtureFallback"
        val fixture = fixture(
            404 to "",
            200 to """[{"videoID":"$video","segments":[{"segment":[2,3],"cid":"1","UUID":"ok","category":"sponsor","actionType":"skip"}]}]""",
            503 to "",
        )
        check(fixture.fetch(video, "1", setOf("sponsor")).segments.single().uuid == "ok")
        check(fixture.paths.size == 2)
    }

    private fun failedSources() {
        val fixture = fixture(503 to "", 404 to "", 502 to "")
        val result = fixture.fetch("BVfixtureFail", "1", setOf("sponsor"))
        check(result.status == BilibiliSponsorBlock.FetchStatus.FAILED)
        check(result.httpStatusCode == 502)
        check(fixture.paths.size == 3)
    }

    private fun invalidJson() {
        val fixture = fixture(200 to "not-json", 503 to "", 503 to "")
        val result = fixture.fetch("BVfixtureJson", "1", setOf("sponsor"))
        check(result.status == BilibiliSponsorBlock.FetchStatus.FAILED)
        check(result.segments.isEmpty())
    }

    private fun fixture(vararg responses: Pair<Int, String>): Fixture = Fixture(responses.toList())

    private class Fixture(private val responses: List<Pair<Int, String>>) {
        val paths = mutableListOf<String>()
        private val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            paths += request.url.encodedPath
            val (status, body) = responses.getOrElse(paths.lastIndex) { error("unexpected extra request") }
            Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(status)
                .message("fixture")
                .body(body.toResponseBody())
                .build()
        }.build()

        fun fetch(bvid: String, cid: String, categories: Set<String>): BilibiliSponsorBlock.FetchResult =
            BilibiliSponsorBlock(bvid, cid, categories, client, BASE_URLS).getSegments()
    }

    private val BASE_URLS = listOf(
        "https://first.example/api/skipSegments/",
        "https://second.example/api/skipSegments/",
        "https://third.example/api/skipSegments/",
    )
}
