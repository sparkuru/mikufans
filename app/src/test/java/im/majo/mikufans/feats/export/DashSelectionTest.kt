package im.majo.mikufans.feats.export

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DashSelectionTest {
    @Test
    fun `manual tiers are deduplicated and require usable AVC and AAC addresses`() {
        val videos = listOf(
            video(80, 7, 3_000_000), video(80, 7, 4_000_000),
            video(64, 12, 5_000_000), video(32, 7, 900_000),
            video(16, 7, 100_000, base = "https://example.org/not-allowed"),
        )
        val audio = listOf(media(30280, 0, 192_000), media(30216, 0, 64_000))
        assertEquals(listOf(80, 32), DashSelection.qualityIds(videos, audio))
        val exact = DashSelection.selectExact(videos, audio, 80) as MediaSelection.Selected
        assertEquals(4_000_000L, exact.video.bandwidth)
        assertEquals(30280, exact.audio.id)
        assertEquals(MediaSelection.Rejected(ExportErrorCode.QUALITY_UNAVAILABLE), DashSelection.selectExact(videos, audio, 64))
        assertEquals(emptyList<Int>(), DashSelection.qualityIds(videos, listOf(media(30280, 0, 192_000).copy(codecs = "ec-3"))))
        assertEquals(emptyList<Int>(), DashSelection.qualityIds(videos, listOf(media(999, 0, 192_000))))
    }

    @Test
    fun `the quality reported by the host wins when it is available as H264`() {
        val reply = reply(
            quality = 32,
            videos = listOf(
                video(id = 16, codecid = 7, bandwidth = 500_000),
                video(id = 32, codecid = 7, bandwidth = 900_000),
                video(id = 64, codecid = 7, bandwidth = 2_000_000),
            ),
        )

        val selected = select(reply)

        assertEquals(32, selected.video.id)
        assertEquals(32, selected.qualityId)
    }

    @Test
    fun `a missing quality falls back to the highest bandwidth representation`() {
        val reply = reply(
            quality = 80,
            videos = listOf(
                video(id = 16, codecid = 7, bandwidth = 500_000),
                video(id = 32, codecid = 7, bandwidth = 900_000),
            ),
        )

        assertEquals(32, select(reply).qualityId)
    }

    @Test
    fun `non H264 video representations are never selected`() {
        val hevcOnly = reply(
            quality = 120,
            videos = listOf(
                video(id = 120, codecid = 12, bandwidth = 9_000_000),
                video(id = 80, codecid = 13, bandwidth = 4_000_000),
            ),
        )
        assertEquals(
            MediaSelection.Rejected(ExportErrorCode.TRACK_UNSUPPORTED),
            DashSelection.select(hevcOnly),
        )

        val mixed = reply(
            quality = 120,
            videos = listOf(
                video(id = 120, codecid = 12, bandwidth = 9_000_000),
                video(id = 32, codecid = 7, bandwidth = 900_000),
            ),
        )
        assertEquals(32, select(mixed).qualityId)
    }

    @Test
    fun `the highest bandwidth audio representation is selected`() {
        val reply = reply(
            audios = listOf(
                media(id = 30216, codecid = 0, bandwidth = 64_000),
                media(id = 30280, codecid = 0, bandwidth = 192_000),
                media(id = 30232, codecid = 0, bandwidth = 128_000),
            ),
        )

        assertEquals(30280, select(reply).audio.id)
    }

    @Test
    fun `a representation without an allowed address is skipped and reported`() {
        val unusableOnly = reply(
            videos = listOf(
                video(id = 32, codecid = 7, bandwidth = 900_000, base = "https://example.org/v.m4s"),
            ),
        )
        assertEquals(
            MediaSelection.Rejected(ExportErrorCode.DIRECT_ADDRESS_UNAVAILABLE),
            DashSelection.select(unusableOnly),
        )

        val withBackup = reply(
            videos = listOf(
                video(
                    id = 32,
                    codecid = 7,
                    bandwidth = 900_000,
                    base = "http://a.bilivideo.com/v.m4s",
                    backups = listOf("//b.bilivideo.com/v.m4s"),
                ),
            ),
        )
        val selected = select(withBackup)
        assertEquals(
            listOf("https://a.bilivideo.com/v.m4s", "https://b.bilivideo.com/v.m4s"),
            selected.video.addresses,
        )
    }

    @Test
    fun `an empty representation list is unsupported`() {
        assertEquals(
            MediaSelection.Rejected(ExportErrorCode.TRACK_UNSUPPORTED),
            DashSelection.select(reply(videos = emptyList())),
        )
        assertEquals(
            MediaSelection.Rejected(ExportErrorCode.TRACK_UNSUPPORTED),
            DashSelection.select(reply(audios = emptyList())),
        )
    }

    @Test
    fun `quality labels are fixed and never upgraded`() {
        assertEquals("360P", DashSelection.qualityLabel(16))
        assertEquals("1080P", DashSelection.qualityLabel(80))
        assertEquals("画质99", DashSelection.qualityLabel(99))
    }

    private fun select(reply: DirectPlaybackReply): MediaSelection.Selected {
        val selection = DashSelection.select(reply)
        assertTrue("expected a selection, got $selection", selection is MediaSelection.Selected)
        return selection as MediaSelection.Selected
    }

    private fun reply(
        quality: Int = 32,
        videos: List<DashMedia> = listOf(video(id = 32, codecid = 7, bandwidth = 900_000)),
        audios: List<DashMedia> = listOf(media(id = 30280, codecid = 0, bandwidth = 192_000)),
    ) = DirectPlaybackReply(
        aid = 18_994_029L,
        cid = 30_988_039L,
        videoType = DirectPlaybackReply.BIZ_TYPE_UGC,
        drmTechType = 0,
        preview = false,
        quality = quality,
        videos = videos,
        audios = audios,
        capturedAt = 1_000L,
    )

    private fun video(
        id: Int,
        codecid: Int,
        bandwidth: Long,
        base: String = "https://a.bilivideo.com/v-$id.m4s",
        backups: List<String> = emptyList(),
    ) = DashMedia(id = id, codecid = codecid, bandwidth = bandwidth, baseUrl = base, backupUrls = backups)

    private fun media(
        id: Int,
        codecid: Int,
        bandwidth: Long,
        base: String = "https://a.bilivideo.com/a-$id.m4s",
    ) = DashMedia(id = id, codecid = codecid, bandwidth = bandwidth, baseUrl = base, backupUrls = emptyList())
}
