package im.majo.mikufans.feats.export

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ManualQualityResolverTest {
    @get:Rule val temp = TemporaryFolder()

    @Test
    fun `lost 1080 never downloads 480 or uses cache and returns reselect error`() {
        val downloader = Downloader()
        var cacheCalls = 0
        val resolver = resolver(
            authorized = DirectMediaSource { _, _ -> selected(80) },
            primary = DirectMediaSource { _, _ -> selected(32) },
            fallback = DirectMediaSource { _, _ -> selected(32) },
            downloader = downloader,
            cache = { cacheCalls++; emptyList() },
        )
        downloader.failFirst = true
        assertEquals(MediaResolution.Failure(ExportErrorCode.QUALITY_UNAVAILABLE), resolver.resolve(task()))
        assertEquals(listOf(80), downloader.videoIds)
        assertEquals(0, cacheCalls)
        assertTrue(resolver.release())
    }

    @Test
    fun `failed session uses the same tier from the public source`() {
        val downloader = Downloader().apply { failFirst = true }
        val resolver = resolver(
            authorized = DirectMediaSource { _, _ -> selected(80) },
            primary = DirectMediaSource { _, _ -> selected(32) },
            fallback = DirectMediaSource { _, _ -> selected(80) },
            downloader = downloader,
        )
        val result = resolver.resolve(task()) as MediaResolution.Success
        assertEquals(80, result.qualityId)
        assertEquals(MediaOrigin.PUBLIC, result.origin)
        assertEquals(listOf(80, 80), downloader.videoIds)
        assertTrue(resolver.release())
    }

    @Test
    fun `query and transfer reject a changed part before contacting other sources`() {
        var remoteCalls = 0
        val reply = DirectPlaybackReply(1, 2, DirectPlaybackReply.BIZ_TYPE_UGC, 0, false, 32,
            listOf(DashMedia(32, 7, 1, "https://a.bilivideo.com/v", emptyList())),
            listOf(DashMedia(30280, 0, 1, "https://a.bilivideo.com/a", emptyList())), 1)
        val resolver = DirectMediaResolver(
            replies = PlaybackReplySource { _, _ -> reply },
            downloader = Downloader(), tempRoot = temp.root,
            authorized = DirectMediaSource { _, _ -> remoteCalls++; selected(80) },
            requestedQualityId = 80,
        )
        assertEquals(QualityOptions.Rejected(ExportErrorCode.DIRECT_REPLY_MISMATCH), resolver.qualities(task()) { false })
        assertEquals(MediaResolution.Failure(ExportErrorCode.DIRECT_REPLY_MISMATCH), resolver.resolve(task()))
        assertEquals(0, remoteCalls)
    }

    @Test
    fun `restriction and local write failure never become reselect or a fallback`() {
        var fallbackCalls = 0
        val fallback = DirectMediaSource { _, _ -> fallbackCalls++; selected(80) }
        val restricted = resolver(
            authorized = DirectMediaSource { _, _ -> MediaSelection.Rejected(ExportErrorCode.DIRECT_RESTRICTED) },
            primary = DirectMediaSource { _, _ -> selected(32) }, fallback = fallback,
        )
        assertEquals(MediaResolution.Failure(ExportErrorCode.DIRECT_RESTRICTED), restricted.resolve(task()))
        assertEquals(0, fallbackCalls)
        restricted.release()
        val writeFailure = resolver(
            authorized = DirectMediaSource { _, _ -> selected(80) },
            primary = DirectMediaSource { _, _ -> selected(32) }, fallback = fallback,
            downloader = Downloader().apply { localFailure = true },
        )
        assertEquals(MediaResolution.Failure(ExportErrorCode.OUTPUT_WRITE_FAILED), writeFailure.resolve(task()))
        assertEquals(0, fallbackCalls)
        writeFailure.release()
    }

    @Test
    fun `cancelled manual download does not try a different source`() {
        var fallbackCalls = 0
        val resolver = resolver(
            authorized = DirectMediaSource { _, _ -> throw MediaCancelledException() },
            primary = DirectMediaSource { _, _ -> selected(32) },
            fallback = DirectMediaSource { _, _ -> fallbackCalls++; selected(80) },
        )
        var cancelled = false
        try {
            resolver.resolve(task())
        } catch (expected: MediaCancelledException) {
            cancelled = true
        }
        assertTrue(cancelled)
        assertEquals(0, fallbackCalls)
        assertTrue(resolver.release())
    }

    private fun resolver(
        authorized: DirectMediaSource,
        primary: DirectMediaSource,
        fallback: DirectMediaSource,
        downloader: Downloader = Downloader(),
        cache: CachePartSource? = null,
    ) = DirectMediaResolver(primary, downloader, temp.root, fallback, cache,
        cacheResolverFactory = { error("manual selection cannot inspect unknown-quality cache") },
        authorized = authorized, requestedQualityId = 80)

    private fun selected(id: Int) = MediaSelection.Selected(
        MediaCandidate(id, 7, 100, listOf("https://a.bilivideo.com/v")),
        MediaCandidate(30280, 0, 100, listOf("https://a.bilivideo.com/a")), id,
    )

    private fun task() = ExportTask(ExportSource.DIRECT, "BV1MW411H79p", 18_994_029, 30_988_039, 0, "标题", 1000)

    private class Downloader : MediaDownloader {
        var failFirst = false
        var localFailure = false
        val videoIds = mutableListOf<Int>()
        override fun download(candidate: MediaCandidate, target: File, checkCancelled: () -> Boolean,
                              onBytes: (Long, Long) -> Unit): DownloadOutcome {
            if (checkCancelled()) throw MediaCancelledException()
            if (target.name.startsWith("video")) videoIds += candidate.id
            if (localFailure) throw LocalMediaWriteException()
            if (target.name.startsWith("video") && failFirst) {
                failFirst = false
                return DownloadOutcome.Failed(ExportErrorCode.DOWNLOAD_FAILED)
            }
            target.writeText("track")
            return DownloadOutcome.Ok
        }
    }
}
