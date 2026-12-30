package im.majo.mikufans.feats.export

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

/** Covers the host-session source's priority, cleanup and hard-rejection boundaries. */
class DirectMediaResolverSessionTest {
    @get:Rule
    val temporary = TemporaryFolder()

    @Test
    fun `preparation never asks the host session before the user confirms`() {
        val authorized = FakeSource(selection(qualityId = 80))
        val resolver = resolver(authorized = authorized)

        val preparation = resolver.prepare(task())

        assertTrue(preparation is DirectMediaResolver.Preparation.Ready)
        assertEquals(0, authorized.obtained)
    }

    @Test
    fun `the authorized host session wins and reports its actual quality and origin`() {
        val authorized = FakeSource(selection(qualityId = 80))
        val fallback = FakeSource(selection(qualityId = 16))
        val downloader = RecordingDownloader()
        val resolver = resolver(
            replies = PlaybackReplySource { _, _ -> null },
            downloader = downloader,
            fallback = fallback,
            authorized = authorized,
        )

        val resolution = resolver.resolve(task())

        assertTrue(resolution is MediaResolution.Success)
        val success = resolution as MediaResolution.Success
        assertEquals(80, success.qualityId)
        assertEquals(DashSelection.H264_CODEC_ID, success.codecId)
        assertEquals(MediaOrigin.SESSION, success.origin)
        assertEquals(1, authorized.obtained)
        assertEquals(0, fallback.obtained)
        assertEquals(listOf("audio", "video"), downloader.requests.map { it.first }.sorted())
        assertEquals(
            "导出完成：1080P（H.264，宿主会话）。",
            im.majo.mikufans.feats.export.ui.ExportMessages.resultMessage(
                ExportResult.Success(
                    ExportStateWrite.PERSISTED,
                    qualityId = success.qualityId,
                    codecId = success.codecId,
                    origin = success.origin,
                ),
            ),
        )
        assertTrue(resolver.release())
    }

    @Test
    fun `an unavailable session uses the original player reply, public and cache order`() {
        val authorized = FakeSource(MediaSelection.Rejected(ExportErrorCode.DIRECT_REPLY_UNAVAILABLE))
        val fallback = FakeSource(selection(qualityId = 16))
        val downloader = RecordingDownloader()
        val resolver = resolver(
            downloader = downloader,
            fallback = fallback,
            authorized = authorized,
        )

        val resolution = resolver.resolve(task())

        assertTrue(resolution is MediaResolution.Success)
        val success = resolution as MediaResolution.Success
        assertEquals(32, success.qualityId)
        assertEquals(MediaOrigin.HOST, success.origin)
        assertEquals(0, fallback.obtained)
        assertEquals(listOf("audio", "video"), downloader.requests.map { it.first }.sorted())
        assertEquals("https://a.bilivideo.com/video.m4s", downloader.requests.single { it.first == "video" }.second)
        resolver.release()
    }

    @Test
    fun `a failed session download cleans its tracks before the public fallback`() {
        val authorized = FakeSource(
            selection(qualityId = 80, address = "https://a.bilivideo.com/session-video.m4s"),
        )
        val downloader = RecordingDownloader(failOnVideoAddress = "https://a.bilivideo.com/session-video.m4s")
        val fallback = FakeSource(selection(qualityId = 16))
        val resolver = resolver(
            replies = PlaybackReplySource { _, _ -> null },
            downloader = downloader,
            fallback = fallback,
            authorized = authorized,
        )

        val resolution = resolver.resolve(task())

        assertTrue(resolution is MediaResolution.Success)
        val success = resolution as MediaResolution.Success
        assertEquals(16, success.qualityId)
        assertEquals(MediaOrigin.PUBLIC, success.origin)
        assertEquals(1, fallback.obtained)
        assertTrue(downloader.requests.contains("video" to "https://a.bilivideo.com/session-video.m4s"))
        assertTrue(downloader.requests.contains("video" to "https://a.bilivideo.com/public-video.m4s"))
        assertTrue(downloader.requests.contains("audio" to "https://a.bilivideo.com/public-audio.m4s"))
        resolver.release()
    }

    @Test
    fun `a local space failure in the session stops without switching source`() {
        val authorized = FakeSource(
            selection(qualityId = 80, address = "https://a.bilivideo.com/session-video.m4s"),
        )
        val downloader = RecordingDownloader(
            failOnVideoAddress = "https://a.bilivideo.com/session-video.m4s",
            failure = ExportErrorCode.OUTPUT_SPACE_INSUFFICIENT,
        )
        val fallback = FakeSource(selection(qualityId = 16))
        val resolver = resolver(
            replies = PlaybackReplySource { _, _ -> null },
            downloader = downloader,
            fallback = fallback,
            authorized = authorized,
        )

        assertEquals(
            MediaResolution.Failure(ExportErrorCode.OUTPUT_SPACE_INSUFFICIENT),
            resolver.resolve(task()),
        )
        assertEquals(0, fallback.obtained)
        assertTrue(downloader.requests.any { it.first == "video" })
        assertTrue(downloader.requests.size in 1..2)
        assertTrue(resolver.release())
    }

    @Test
    fun `a local write failure in the host or anonymous source stops all later sources`() {
        val failingDownloader = object : MediaDownloader {
            override fun download(
                candidate: MediaCandidate,
                target: File,
                checkCancelled: () -> Boolean,
                onBytes: (downloaded: Long, expected: Long) -> Unit,
            ): DownloadOutcome = throw LocalMediaWriteException()
        }
        var cacheCalls = 0
        val fallback = FakeSource(selection(qualityId = 16))
        val resolver = resolver(
            downloader = failingDownloader,
            fallback = fallback,
            cacheSource = { listOf(cacheRow()) },
            cacheResolverFactory = {
                cacheCalls++
                error("local write failure must not reach the cache")
            },
        )

        assertEquals(
            MediaResolution.Failure(ExportErrorCode.OUTPUT_WRITE_FAILED),
            resolver.resolve(task()),
        )
        assertEquals(0, fallback.obtained)
        assertEquals(0, cacheCalls)
        assertTrue(resolver.release())

        val anonymousEnd = resolver(
            replies = PlaybackReplySource { _, _ -> null },
            downloader = failingDownloader,
            fallback = fallback,
            cacheSource = { listOf(cacheRow()) },
            cacheResolverFactory = {
                cacheCalls++
                error("local write failure must not reach the cache")
            },
        )
        assertEquals(
            MediaResolution.Failure(ExportErrorCode.OUTPUT_WRITE_FAILED),
            anonymousEnd.resolve(task()),
        )
        assertEquals(1, fallback.obtained)
        assertEquals(0, cacheCalls)
        assertTrue(anonymousEnd.release())
    }

    @Test
    fun `a hard session rejection stops before every later source`() {
        val authorized = FakeSource(MediaSelection.Rejected(ExportErrorCode.DIRECT_RESTRICTED))
        val fallback = FakeSource(selection(qualityId = 16))
        val downloader = RecordingDownloader()
        val resolver = resolver(
            downloader = downloader,
            fallback = fallback,
            authorized = authorized,
        )

        assertEquals(
            MediaResolution.Failure(ExportErrorCode.DIRECT_RESTRICTED),
            resolver.resolve(task()),
        )
        assertEquals(0, fallback.obtained)
        assertTrue(downloader.requests.isEmpty())
        assertTrue(resolver.release())
    }

    @Test
    fun `cancellation in the session never falls back`() {
        val authorized = DirectMediaSource { _, _ -> throw MediaCancelledException() }
        val fallback = FakeSource(selection(qualityId = 16))
        val resolver = resolver(
            replies = PlaybackReplySource { _, _ -> null },
            fallback = fallback,
            authorized = authorized,
        )

        var cancelled = false
        try {
            resolver.resolve(task())
        } catch (expected: MediaCancelledException) {
            cancelled = true
        }

        assertTrue(cancelled)
        assertEquals(0, fallback.obtained)
        assertTrue(resolver.release())
    }

    @Test
    fun `session failure falls through to an already completed cache part`() {
        val cachedVideo = temporary.newFile("cached-video.m4s")
        val cachedAudio = temporary.newFile("cached-audio.m4s")
        val resolver = resolver(
            replies = PlaybackReplySource { _, _ -> null },
            fallback = FakeSource(MediaSelection.Rejected(ExportErrorCode.PUBLIC_SOURCE_UNAVAILABLE)),
            cacheSource = { listOf(cacheRow()) },
            cacheResolverFactory = {
                object : ExportMediaResolver {
                    override val unexpectedFailureCode = ExportErrorCode.CACHE_ACCESS_FAILED

                    override fun resolve(
                        task: ExportTask,
                        onProgress: (RemuxProgress) -> Unit,
                        checkCancelled: () -> Boolean,
                    ): MediaResolution =
                        MediaResolution.Success(cachedVideo, cachedAudio, origin = MediaOrigin.CACHE)
                }
            },
            authorized = FakeSource(MediaSelection.Rejected(ExportErrorCode.DIRECT_REPLY_UNAVAILABLE)),
        )

        val resolution = resolver.resolve(task()) as MediaResolution.Success

        assertEquals(MediaOrigin.CACHE, resolution.origin)
        resolver.release()
    }

    @Test
    fun `logs contain only fixed codes and no addresses or response text`() {
        val logs = mutableListOf<String>()
        val resolver = resolver(
            replies = PlaybackReplySource { _, _ -> null },
            fallback = FakeSource(MediaSelection.Rejected(ExportErrorCode.PUBLIC_SOURCE_UNAVAILABLE)),
            authorized = FakeSource(MediaSelection.Rejected(ExportErrorCode.DIRECT_REPLY_UNAVAILABLE)),
            logger = { message, _ -> logs += message },
        )

        assertEquals(
            MediaResolution.Failure(ExportErrorCode.PUBLIC_SOURCE_UNAVAILABLE),
            resolver.resolve(task()),
        )
        assertTrue(logs.isNotEmpty())
        assertTrue(logs.none { it.contains("http") || it.contains("bilivideo") || it.contains("{") })
        assertTrue(resolver.release())
    }

    private fun resolver(
        replies: PlaybackReplySource = PlaybackReplySource { _, _ -> reply() },
        downloader: MediaDownloader = RecordingDownloader(),
        fallback: DirectMediaSource? = null,
        cacheSource: CachePartSource? = null,
        cacheResolverFactory: ((ExportTask) -> ExportMediaResolver)? = null,
        logger: (String, Throwable?) -> Unit = { _, _ -> },
        authorized: DirectMediaSource? = null,
    ): DirectMediaResolver = DirectMediaResolver(
        replies = replies,
        downloader = downloader,
        tempRoot = File(temporary.root, "mikufans-export"),
        fallback = fallback,
        cacheSource = cacheSource,
        cacheResolverFactory = cacheResolverFactory,
        logger = logger,
        authorized = authorized,
    )

    private fun task() = ExportTask(
        source = ExportSource.DIRECT,
        bvid = "BV1MW411H79p",
        aid = 18_994_029L,
        cid = 30_988_039L,
        page = 0,
        partTitle = "标题",
        createdAt = 1_000L,
    )

    private fun selection(qualityId: Int, address: String = "https://a.bilivideo.com/public-video.m4s") =
        MediaSelection.Selected(
            video = MediaCandidate(
                id = qualityId,
                codecid = DashSelection.H264_CODEC_ID,
                bandwidth = 900_000L,
                addresses = listOf(address),
            ),
            audio = MediaCandidate(
                id = 30280,
                codecid = 0,
                bandwidth = 192_000L,
                addresses = listOf("https://a.bilivideo.com/public-audio.m4s"),
            ),
            qualityId = qualityId,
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

    private fun cacheRow(): CacheEntryRow {
        val inner = """{"avid":18994029,"bvid":"BV1MW411H79p","is_completed":true,""" +
            """"page_data":{"cid":30988039,"page":1}}"""
        return CacheEntryRow("""{"json_str":"${inner.replace("\"", "\\\"")}"}""", "file:///ignored")
    }

    private class FakeSource(private val selection: MediaSelection) : DirectMediaSource {
        var obtained = 0

        override fun obtain(task: ExportTask, checkCancelled: () -> Boolean): MediaSelection {
            obtained++
            return selection
        }
    }

    private class RecordingDownloader(
        private val failOnVideoAddress: String? = null,
        private val failure: ExportErrorCode = ExportErrorCode.DOWNLOAD_FAILED,
    ) : MediaDownloader {
        val requests = CopyOnWriteArrayList<Pair<String, String>>()

        override fun download(
            candidate: MediaCandidate,
            target: File,
            checkCancelled: () -> Boolean,
            onBytes: (downloaded: Long, expected: Long) -> Unit,
        ): DownloadOutcome {
            val address = candidate.addresses.first()
            val kind = if (target.name.startsWith("video")) "video" else "audio"
            requests += kind to address
            if (address == failOnVideoAddress) return DownloadOutcome.Failed(failure)
            target.writeBytes(ByteArray(128) { 7 })
            onBytes(128, 128)
            return DownloadOutcome.Ok
        }
    }
}
