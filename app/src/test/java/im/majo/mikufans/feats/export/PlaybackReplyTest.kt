package im.majo.mikufans.feats.export

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackReplyTest {
    @Test
    fun `capture keeps only the whitelisted reply fields`() {
        val reply = DirectPlaybackReply.capture(
            FakeReply(
                arc = FakeArc(aid = 18_994_029L, cid = 30_988_039L, type = FakeBizType.BIZ_TYPE_UGC),
                vod = FakeVod(
                    quality = 32,
                    streams = listOf(
                        FakeStream(FakeDash(codecid = 7, bandwidth = 900_000L, name = "v-32"), quality = 32),
                        FakeStream(null, quality = 0),
                    ),
                    audios = listOf(FakeDashItem(id = 30280, codecid = 0, bandwidth = 192_000L)),
                ),
            ),
            now = 5_000L,
        )

        assertNotNull(reply)
        val captured = reply!!
        assertEquals(18_994_029L, captured.aid)
        assertEquals(30_988_039L, captured.cid)
        assertEquals(DirectPlaybackReply.BIZ_TYPE_UGC, captured.videoType)
        assertEquals(32, captured.quality)
        assertEquals(1, captured.videos.size)
        assertEquals(32, captured.videos.single().id)
        assertEquals("https://a.bilivideo.com/v-32.m4s", captured.videos.single().baseUrl)
        assertEquals(1, captured.audios.size)
        assertEquals(30280, captured.audios.single().id)
        assertEquals(5_000L, captured.capturedAt)
        assertTrue(captured.isOrdinaryUgc)
    }

    @Test
    fun `a video quality id comes from the wrapping stream info`() {
        // The observed host type: `DashVideo` has no id, `Stream.stream_info.quality` does.
        val captured = DirectPlaybackReply.capture(
            FakeReply(
                arc = FakeArc(aid = 18_994_029L, cid = 30_988_039L, type = FakeBizType.BIZ_TYPE_UGC),
                vod = FakeVod(
                    quality = 80,
                    streams = listOf(
                        FakeStream(FakeDash(codecid = 7, bandwidth = 2_000_000L, name = "v-80"), quality = 80),
                        FakeStream(FakeDash(codecid = 12, bandwidth = 9_000_000L, name = "v-120"), quality = 120),
                    ),
                    audios = listOf(FakeDashItem(id = 30280, codecid = 0, bandwidth = 192_000L)),
                ),
            ),
            now = 1_000L,
        )

        assertNotNull(captured)
        assertEquals(listOf(80, 120), captured!!.videos.map { it.id })
        assertEquals(listOf(7, 12), captured.videos.map { it.codecid })
    }

    @Test
    fun `a raw dash item without a stream wrapper keeps its own id`() {
        val captured = DirectPlaybackReply.capture(
            FakeReply(
                arc = FakeArc(aid = 18_994_029L, cid = 30_988_039L, type = FakeBizType.BIZ_TYPE_UGC),
                vod = FakeVod(
                    quality = 32,
                    streams = listOf(FakeDashItem(id = 32, codecid = 7, bandwidth = 900_000L)),
                    audios = listOf(FakeDashItem(id = 30280, codecid = 0, bandwidth = 192_000L)),
                ),
            ),
            now = 1_000L,
        )

        assertNotNull(captured)
        assertEquals(listOf(32), captured!!.videos.map { it.id })
        assertEquals(listOf(30280), captured.audios.map { it.id })
    }

    @Test
    fun `capture rejects an incomplete or unusable reply`() {
        assertNull(DirectPlaybackReply.capture(null, 1_000L))
        assertNull(
            DirectPlaybackReply.capture(
                FakeReply(arc = null, vod = FakeVod(32, emptyList(), emptyList())),
                1_000L,
            ),
        )
        assertNull(
            DirectPlaybackReply.capture(
                FakeReply(
                    arc = FakeArc(aid = 0L, cid = 30_988_039L, type = FakeBizType.BIZ_TYPE_UGC),
                    vod = FakeVod(32, emptyList(), emptyList()),
                ),
                1_000L,
            ),
        )
        assertNull(
            DirectPlaybackReply.capture(
                FakeReply(
                    arc = FakeArc(aid = 18_994_029L, cid = 30_988_039L, type = FakeBizType.BIZ_TYPE_UGC),
                    vod = null,
                ),
                1_000L,
            ),
        )
    }

    @Test
    fun `an oversized address is dropped instead of being cached`() {
        val captured = DirectPlaybackReply.capture(
            FakeReply(
                arc = FakeArc(aid = 18_994_029L, cid = 30_988_039L, type = FakeBizType.BIZ_TYPE_UGC),
                vod = FakeVod(
                    quality = 32,
                    streams = listOf(
                        FakeStream(
                            FakeDash(codecid = 7, bandwidth = 9_000_000L, baseUrl = "h".repeat(5_000)),
                            quality = 64,
                        ),
                        FakeStream(FakeDash(codecid = 7, bandwidth = 900_000L, name = "v-32"), quality = 32),
                    ),
                    audios = listOf(FakeDashItem(id = 30280, codecid = 0, bandwidth = 192_000L)),
                ),
            ),
            now = 1_000L,
        )

        assertNotNull(captured)
        assertEquals(listOf(32), captured!!.videos.map { it.id })
        assertEquals(
            listOf("//b.bilivideo.com/v-32.m4s"),
            captured.videos.single().backupUrls,
        )
    }

    @Test
    fun `a representation without a positive quality id is dropped`() {
        val captured = DirectPlaybackReply.capture(
            FakeReply(
                arc = FakeArc(aid = 18_994_029L, cid = 30_988_039L, type = FakeBizType.BIZ_TYPE_UGC),
                vod = FakeVod(
                    quality = 32,
                    streams = listOf(
                        FakeStream(FakeDash(codecid = 7, bandwidth = 9_000_000L, name = "v-0"), quality = 0),
                    ),
                    audios = listOf(FakeDashItem(id = 30280, codecid = 0, bandwidth = 192_000L)),
                ),
            ),
            now = 1_000L,
        )

        assertNotNull(captured)
        assertTrue(captured!!.videos.isEmpty())
    }

    @Test
    fun `the reply cache matches the part and refuses a different cid`() {
        val cache = PlaybackReplyCache(clock = { 1_000L })
        cache.put(reply(cid = 30_988_039L, capturedAt = 1_000L))

        assertNotNull(cache.find(18_994_029L, 30_988_039L))
        assertNull(cache.find(18_994_029L, 30_988_040L))
        assertNull(cache.find(0L, 0L))
    }

    @Test
    fun `an expired reply is not used for a new download`() {
        var now = 1_000L
        val cache = PlaybackReplyCache(maxAgeMs = 10_000L, clock = { now })
        cache.put(reply(capturedAt = now))

        now = 10_000L
        assertNotNull(cache.find(18_994_029L, 30_988_039L))

        now = 11_001L
        assertNull(cache.find(18_994_029L, 30_988_039L))
        // The expired entry was dropped rather than kept forever.
        now = 10_500L
        assertNull(cache.find(18_994_029L, 30_988_039L))
    }

    @Test
    fun `the cache is bounded and evicts the least recently used part`() {
        val cache = PlaybackReplyCache(maxReplies = 2, clock = { 1_000L })
        cache.put(reply(cid = 1L))
        cache.put(reply(cid = 2L))
        assertNotNull(cache.find(18_994_029L, 1L))
        cache.put(reply(cid = 3L))

        assertNull(cache.find(18_994_029L, 2L))
        assertNotNull(cache.find(18_994_029L, 1L))
        assertNotNull(cache.find(18_994_029L, 3L))
    }

    private fun reply(cid: Long = 30_988_039L, capturedAt: Long = 1_000L) = DirectPlaybackReply(
        aid = 18_994_029L,
        cid = cid,
        videoType = DirectPlaybackReply.BIZ_TYPE_UGC,
        drmTechType = 0,
        preview = false,
        quality = 32,
        videos = emptyList(),
        audios = emptyList(),
        capturedAt = capturedAt,
    )

    private enum class FakeBizType { BIZ_TYPE_UGC }

    private class FakeReply(private val arc: Any?, private val vod: Any?) {
        fun getPlayArc(): Any? = arc

        fun getVodInfo(): Any? = vod
    }

    private class FakeArc(
        private val aid: Long,
        private val cid: Long,
        private val type: Any,
        private val drm: Int = 0,
        private val preview: Boolean = false,
    ) {
        fun getAid(): Long = aid

        fun getCid(): Long = cid

        fun getVideoType(): Any = type

        fun getDrmTechTypeValue(): Int = drm

        fun getIsPreview(): Boolean = preview
    }

    private class FakeVod(
        private val quality: Int,
        private val streams: List<Any>,
        private val audios: List<Any>,
    ) {
        fun getQuality(): Int = quality

        fun getStreamListList(): List<Any> = streams

        fun getDashAudioList(): List<Any> = audios
    }

    /** Observed `Stream`: it wraps the DASH video and carries the quality id. */
    private class FakeStream(private val dash: Any?, private val quality: Int) {
        fun getDashVideo(): Any? = dash

        fun getStreamInfo(): Any = FakeStreamInfo(quality)
    }

    private class FakeStreamInfo(private val quality: Int) {
        fun getQuality(): Int = quality
    }

    /** Observed `DashVideo`: no id, only codec/bandwidth/address fields. */
    private class FakeDash(
        private val codecid: Int,
        private val bandwidth: Long,
        private val name: String = "v",
        private val baseUrl: String = "https://a.bilivideo.com/$name.m4s",
    ) {
        fun getCodecid(): Int = codecid

        fun getBandwidth(): Long = bandwidth

        fun getBaseUrl(): String = baseUrl

        fun getBackupUrlList(): List<String> = listOf("//b.bilivideo.com/$name.m4s", "x".repeat(5_000))
    }

    /** Observed `DashItem` (audio): it does have its own id. */
    private class FakeDashItem(
        private val id: Int,
        private val codecid: Int,
        private val bandwidth: Long,
    ) {
        fun getId(): Int = id

        fun getCodecid(): Int = codecid

        fun getBandwidth(): Long = bandwidth

        fun getBaseUrl(): String = "https://a.bilivideo.com/a-$id.m4s"

        fun getBackupUrlList(): List<String> = listOf("//b.bilivideo.com/a-$id.m4s")
    }
}
