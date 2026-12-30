package im.majo.mikufans.feats.export

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

class DirectMediaResolverTest {
    @get:Rule
    val temporary = TemporaryFolder()

    @Test
    fun `a reply without usable tracks is deferred to later sources without logging an address`() {
        val logs = mutableListOf<String>()
        val resolver = DirectMediaResolver(
            replies = PlaybackReplySource { _, _ ->
                reply().copy(
                    videos = listOf(
                        DashMedia(
                            id = 120,
                            codecid = 12,
                            bandwidth = 9_000_000L,
                            baseUrl = "https://a.bilivideo.com/v120.m4s?e=secret",
                            backupUrls = emptyList(),
                        ),
                    ),
                )
            },
            downloader = FakeDownloader(),
            tempRoot = File(temporary.root, "mikufans-export"),
            logger = { message, _ -> logs += message },
        )

        assertEquals(
            DirectMediaResolver.Preparation.Ready(null, ExportErrorCode.TRACK_UNSUPPORTED),
            resolver.prepare(task()),
        )
        assertTrue(logs.none { it.contains("http") || it.contains("bilivideo") || it.contains("secret") })
    }

    @Test
    fun `a part without a captured reply is not rejected before the picker`() {
        val resolver = resolver(replies = PlaybackReplySource { _, _ -> null })

        assertEquals(
            DirectMediaResolver.Preparation.Ready(null, ExportErrorCode.DIRECT_REPLY_UNAVAILABLE),
            resolver.prepare(task()),
        )
    }

    @Test
    fun `a reply for another part is rejected and never used for this task`() {
        val downloader = FakeDownloader()
        val fallback = FakeSource(selection(qualityId = 16))
        val resolver = resolver(
            replies = PlaybackReplySource { _, _ -> reply(cid = 1L) },
            downloader = downloader,
            fallback = fallback,
        )

        // A mismatched reply is not a missing one: it must neither supply its tracks nor
        // be treated as a missing reply that lets the public source take over.
        assertEquals(
            DirectMediaResolver.Preparation.Rejected(ExportErrorCode.DIRECT_REPLY_MISMATCH),
            resolver.prepare(task()),
        )
        assertEquals(
            MediaResolution.Failure(ExportErrorCode.DIRECT_REPLY_MISMATCH),
            resolver.resolve(task()),
        )
        assertEquals(0, fallback.obtained)
        assertTrue(downloader.kinds.isEmpty())
    }

    @Test
    fun `a part without a reply is downloaded from the public source`() {
        val downloader = FakeDownloader()
        val fallback = FakeSource(selection(qualityId = 16))
        val resolver = resolver(
            replies = PlaybackReplySource { _, _ -> null },
            downloader = downloader,
            fallback = fallback,
        )

        val resolution = resolver.resolve(task())

        assertTrue(resolution is MediaResolution.Success)
        assertEquals(16, (resolution as MediaResolution.Success).qualityId)
        assertEquals(MediaOrigin.PUBLIC, resolution.origin)
        assertEquals(1, fallback.obtained)
        // No host attempt: the public video and audio are the only requests.
        assertEquals(listOf("audio", "video"), downloader.kinds.sorted())
        resolver.release()
    }

    @Test
    fun `a part without a reply and without a public source stays unavailable`() {
        val resolver = resolver(replies = PlaybackReplySource { _, _ -> null })

        assertEquals(
            MediaResolution.Failure(ExportErrorCode.DIRECT_REPLY_UNAVAILABLE),
            resolver.resolve(task()),
        )
        assertTrue(resolver.release())
    }

    @Test
    fun `cancellation before the public source never starts a download`() {
        val downloader = FakeDownloader()
        val fallback = FakeSource(selection())
        val resolver = resolver(
            replies = PlaybackReplySource { _, _ -> null },
            downloader = downloader,
            fallback = fallback,
        )

        var cancelled = false
        try {
            resolver.resolve(task(), checkCancelled = { true })
        } catch (expected: MediaCancelledException) {
            cancelled = true
        }

        assertTrue(cancelled)
        assertEquals(0, fallback.obtained)
        assertTrue(downloader.kinds.isEmpty())
        assertTrue(resolver.release())
    }

    @Test
    fun `non video content is rejected`() {
        val resolver = resolver(
            replies = PlaybackReplySource { _, _ ->
                reply(videoType = "BIZ_TYPE_PGC")
            },
        )

        assertEquals(
            DirectMediaResolver.Preparation.Rejected(ExportErrorCode.DIRECT_CONTENT_UNSUPPORTED),
            resolver.prepare(task()),
        )
    }

    @Test
    fun `drm protected and preview only replies are rejected`() {
        assertEquals(
            DirectMediaResolver.Preparation.Rejected(ExportErrorCode.DIRECT_RESTRICTED),
            resolver(replies = PlaybackReplySource { _, _ -> reply(drmTechType = 3) }).prepare(task()),
        )
        assertEquals(
            DirectMediaResolver.Preparation.Rejected(ExportErrorCode.DIRECT_RESTRICTED),
            resolver(replies = PlaybackReplySource { _, _ -> reply(preview = true) }).prepare(task()),
        )
    }

    @Test
    fun `an ordinary part reports the selected quality`() {
        val preparation = resolver(replies = PlaybackReplySource { _, _ -> reply() }).prepare(task())

        assertTrue(preparation is DirectMediaResolver.Preparation.Ready)
        assertEquals(32, (preparation as DirectMediaResolver.Preparation.Ready).selection?.qualityId)
    }

    @Test
    fun `both tracks are downloaded into the task directory and released afterwards`() {
        val downloader = FakeDownloader()
        val resolver = resolver(replies = PlaybackReplySource { _, _ -> reply() }, downloader = downloader)

        val resolution = resolver.resolve(task())

        assertTrue(resolution is MediaResolution.Success)
        val success = resolution as MediaResolution.Success
        assertEquals("video.m4s", success.video.name)
        assertEquals("audio.m4s", success.audio.name)
        assertTrue(success.video.isFile)
        assertTrue(success.audio.isFile)
        assertEquals(32, success.qualityId)
        assertEquals(DashSelection.H264_CODEC_ID, success.codecId)
        assertEquals(MediaOrigin.HOST, success.origin)
        assertEquals(listOf("audio", "video"), downloader.kinds.sorted())

        assertTrue(resolver.release())
        assertFalse(success.video.exists())
        assertFalse(success.audio.exists())
        assertFalse(success.video.parentFile!!.exists())
    }

    @Test
    fun `a failed track download is reported with its code and can be cleaned up`() {
        val downloader = FakeDownloader(failOn = "audio", failure = ExportErrorCode.DOWNLOAD_FAILED)
        val resolver = resolver(replies = PlaybackReplySource { _, _ -> reply() }, downloader = downloader)

        val resolution = resolver.resolve(task())

        assertEquals(MediaResolution.Failure(ExportErrorCode.DOWNLOAD_FAILED), resolution)
        val directory = File(temporary.root, "mikufans-export/${task().tempKey()}-media")
        assertFalse(File(directory, "video.m4s").exists())
        assertFalse(File(directory, "audio.m4s").exists())
        assertTrue(resolver.release())
        assertFalse(directory.exists())
    }

    @Test
    fun `cancellation surfaces as a cancel exception and leaves a clean state`() {
        val downloader = FakeDownloader(cancelled = true)
        val resolver = resolver(replies = PlaybackReplySource { _, _ -> reply() }, downloader = downloader)

        var cancelled = false
        try {
            resolver.resolve(task())
        } catch (expected: MediaCancelledException) {
            cancelled = true
        }

        assertTrue(cancelled)
        assertTrue(resolver.release())
    }

    @Test
    fun `a failed host download falls back to the public source`() {
        val downloader = FakeDownloader(failFirstRequests = 1)
        val fallback = FakeSource(selection())
        val resolver = resolver(
            replies = PlaybackReplySource { _, _ -> reply() },
            downloader = downloader,
            fallback = fallback,
        )

        val resolution = resolver.resolve(task())

        assertTrue(resolution is MediaResolution.Success)
        assertEquals(1, fallback.obtained)
        assertEquals(32, (resolution as MediaResolution.Success).qualityId)
        assertEquals(MediaOrigin.PUBLIC, resolution.origin)
        // The failed host attempt may already have started its audio worker.
        assertEquals(2, downloader.kinds.count { it == "video" })
        assertTrue(downloader.kinds.count { it == "audio" } in 1..2)
        resolver.release()
    }

    @Test
    fun `the successful quality is the fallback representation, not the host offer`() {
        val downloader = FakeDownloader(failFirstRequests = 1)
        val fallback = FakeSource(selection(qualityId = 16))
        val resolver = resolver(
            replies = PlaybackReplySource { _, _ -> reply() },
            downloader = downloader,
            fallback = fallback,
        )

        val resolution = resolver.resolve(task())

        assertTrue(resolution is MediaResolution.Success)
        val success = resolution as MediaResolution.Success
        assertEquals(16, success.qualityId)
        assertEquals(
            "导出完成：360P（H.264）。",
            im.majo.mikufans.feats.export.ui.ExportMessages.resultMessage(
                ExportResult.Success(
                    ExportStateWrite.PERSISTED,
                    qualityId = success.qualityId,
                    codecId = success.codecId,
                ),
            ),
        )
        resolver.release()
    }

    @Test
    fun `a successful host download never asks the public source`() {
        val fallback = FakeSource(selection())
        val resolver = resolver(replies = PlaybackReplySource { _, _ -> reply() }, fallback = fallback)

        val resolution = resolver.resolve(task())

        assertTrue(resolution is MediaResolution.Success)
        assertEquals(0, fallback.obtained)
        resolver.release()
    }

    @Test
    fun `cancellation during the host download does not fall back`() {
        val fallback = FakeSource(selection())
        val resolver = resolver(
            replies = PlaybackReplySource { _, _ -> reply() },
            downloader = FakeDownloader(cancelled = true),
            fallback = fallback,
        )

        runCatching { resolver.resolve(task()) }

        assertEquals(0, fallback.obtained)
        resolver.release()
    }

    @Test
    fun `cancellation during the fallback surfaces as a cancel and still releases media`() {
        val resolver = resolver(
            replies = PlaybackReplySource { _, _ -> reply() },
            downloader = FakeDownloader(failFirstRequests = 1),
            fallback = DirectMediaSource { _, _ -> throw MediaCancelledException() },
        )

        var cancelled = false
        try {
            resolver.resolve(task())
        } catch (expected: MediaCancelledException) {
            cancelled = true
        }

        assertTrue(cancelled)
        assertTrue(resolver.release())
    }

    @Test
    fun `a rejected public source is reported with its fixed code`() {
        val fallback = FakeSource(MediaSelection.Rejected(ExportErrorCode.PUBLIC_SOURCE_REJECTED))
        val resolver = resolver(
            replies = PlaybackReplySource { _, _ -> reply() },
            downloader = FakeDownloader(failFirstRequests = 1),
            fallback = fallback,
        )

        assertEquals(
            MediaResolution.Failure(ExportErrorCode.PUBLIC_SOURCE_REJECTED),
            resolver.resolve(task()),
        )
        assertEquals(1, fallback.obtained)
        resolver.release()
    }

    @Test
    fun `a failed fallback download is not reported as success`() {
        val fallback = FakeSource(selection())
        val resolver = resolver(
            replies = PlaybackReplySource { _, _ -> reply() },
            downloader = FakeDownloader(failFirstRequests = 2),
            fallback = fallback,
        )

        assertEquals(MediaResolution.Failure(ExportErrorCode.DOWNLOAD_FAILED), resolver.resolve(task()))
        assertEquals(1, fallback.obtained)
        resolver.release()
    }

    @Test
    fun `a deletion that cannot be confirmed is reported as a leftover`() {
        val resolver = resolver(replies = PlaybackReplySource { _, _ -> reply() })
        val resolution = resolver.resolve(task()) as MediaResolution.Success
        // Replace the downloaded file with a non-empty directory so delete() fails.
        assertTrue(resolution.video.delete())
        assertTrue(resolution.video.mkdirs())
        assertTrue(File(resolution.video, "blocker").createNewFile())

        assertFalse(resolver.release())
    }

    @Test
    fun `progress combines both tracks without moving backwards`() {
        val downloader = FakeDownloader(size = 1_000L)
        val resolver = resolver(replies = PlaybackReplySource { _, _ -> reply() }, downloader = downloader)
        val reports = mutableListOf<RemuxProgress>()

        resolver.resolve(task(), onProgress = { reports += it })

        assertTrue(reports.size >= 4)
        assertTrue(reports.all { it.phase == TransferPhase.DOWNLOAD })
        assertTrue(reports.zipWithNext().all { (a, b) -> a.bytes <= b.bytes })
        assertEquals(2_000L, reports.last().bytes)
        assertEquals(2_000L, reports.last().totalBytes)
        resolver.release()
    }

    @Test
    fun `a reply without usable tracks falls through to the public source`() {
        val fallback = FakeSource(selection(qualityId = 16))
        val resolver = resolver(
            replies = PlaybackReplySource { _, _ ->
                reply().copy(
                    videos = listOf(
                        DashMedia(
                            id = 120,
                            codecid = 12,
                            bandwidth = 9_000_000L,
                            baseUrl = "https://a.bilivideo.com/v120.m4s",
                            backupUrls = emptyList(),
                        ),
                    ),
                )
            },
            fallback = fallback,
        )

        val resolution = resolver.resolve(task())

        assertTrue(resolution is MediaResolution.Success)
        assertEquals(16, (resolution as MediaResolution.Success).qualityId)
        assertEquals(MediaOrigin.PUBLIC, resolution.origin)
        assertEquals(1, fallback.obtained)
        resolver.release()
    }

    @Test
    fun `a reply without a usable address falls through to the public source`() {
        val fallback = FakeSource(selection(qualityId = 16))
        val resolver = resolver(
            replies = PlaybackReplySource { _, _ ->
                reply().copy(
                    videos = listOf(
                        DashMedia(
                            id = 32,
                            codecid = DashSelection.H264_CODEC_ID,
                            bandwidth = 900_000L,
                            baseUrl = "https://evil.example.org/video.m4s",
                            backupUrls = emptyList(),
                        ),
                    ),
                )
            },
            fallback = fallback,
        )

        assertEquals(
            DirectMediaResolver.Preparation.Ready(null, ExportErrorCode.DIRECT_ADDRESS_UNAVAILABLE),
            resolver.prepare(task()),
        )
        assertTrue(resolver.resolve(task()) is MediaResolution.Success)
        assertEquals(1, fallback.obtained)
        resolver.release()
    }

    @Test
    fun `a failed public source falls back to the matching cached part`() {
        val cachedVideo = temporary.newFile("cached-video.m4s")
        val cachedAudio = temporary.newFile("cached-audio.m4s")
        val fallback = FakeSource(MediaSelection.Rejected(ExportErrorCode.PUBLIC_SOURCE_UNAVAILABLE))
        var cacheTask: ExportTask? = null
        var cacheReleased = 0
        val resolver = resolver(
            replies = PlaybackReplySource { _, _ -> null },
            fallback = fallback,
            cacheSource = { bvid ->
                assertEquals("BV1MW411H79p", bvid)
                listOf(
                    cacheRow(page = 1, cid = 111L),
                    cacheRow(page = 2, cid = 30_988_039L, aid = 777L, part = "缓存标题"),
                )
            },
            cacheResolverFactory = { task ->
                cacheTask = task
                object : ExportMediaResolver {
                    override val unexpectedFailureCode = ExportErrorCode.CACHE_ACCESS_FAILED

                    override fun resolve(
                        task: ExportTask,
                        onProgress: (RemuxProgress) -> Unit,
                        checkCancelled: () -> Boolean,
                    ): MediaResolution =
                        MediaResolution.Success(cachedVideo, cachedAudio, origin = MediaOrigin.CACHE)

                    override fun release(): Boolean {
                        cacheReleased++
                        return true
                    }
                }
            },
        )

        val resolution = resolver.resolve(task())

        assertTrue(resolution is MediaResolution.Success)
        assertEquals(MediaOrigin.CACHE, (resolution as MediaResolution.Success).origin)
        val used = cacheTask!!
        assertEquals(ExportSource.CACHE, used.source)
        assertEquals(777L, used.aid)
        assertEquals(2, used.page)
        assertEquals("缓存标题", used.partTitle)
        assertEquals(30_988_039L, used.cid)
        assertEquals("BV1MW411H79p", used.bvid)
        assertEquals(1, cacheReleased)
        resolver.release()
    }

    @Test
    fun `a cached part with another cid is never used`() {
        var factoryCalls = 0
        val resolver = resolver(
            replies = PlaybackReplySource { _, _ -> null },
            fallback = FakeSource(MediaSelection.Rejected(ExportErrorCode.PUBLIC_SOURCE_UNAVAILABLE)),
            cacheSource = { listOf(cacheRow(page = 1, cid = 111L)) },
            cacheResolverFactory = {
                factoryCalls++
                error("a part with another cid must not reach the cache resolver")
            },
        )

        assertEquals(
            MediaResolution.Failure(ExportErrorCode.ALL_SOURCES_UNAVAILABLE),
            resolver.resolve(task()),
        )
        assertEquals(0, factoryCalls)
        resolver.release()
    }

    @Test
    fun `restricted content is rejected before the fallback chain`() {
        val fallback = FakeSource(selection())
        var factoryCalls = 0
        val resolver = resolver(
            replies = PlaybackReplySource { _, _ -> reply(drmTechType = 3) },
            fallback = fallback,
            cacheSource = { listOf(cacheRow()) },
            cacheResolverFactory = {
                factoryCalls++
                error("restricted content must not reach the cache resolver")
            },
        )

        assertEquals(
            DirectMediaResolver.Preparation.Rejected(ExportErrorCode.DIRECT_RESTRICTED),
            resolver.prepare(task()),
        )
        assertEquals(
            MediaResolution.Failure(ExportErrorCode.DIRECT_RESTRICTED),
            resolver.resolve(task()),
        )
        assertEquals(0, fallback.obtained)
        assertEquals(0, factoryCalls)
    }

    @Test
    fun `exhausting every source reports the cache first retry code`() {
        val resolver = resolver(
            replies = PlaybackReplySource { _, _ -> null },
            fallback = FakeSource(MediaSelection.Rejected(ExportErrorCode.PUBLIC_SOURCE_UNAVAILABLE)),
            cacheSource = { emptyList() },
            cacheResolverFactory = { error("no matching cache entry exists") },
        )

        assertEquals(
            MediaResolution.Failure(ExportErrorCode.ALL_SOURCES_UNAVAILABLE),
            resolver.resolve(task()),
        )
        resolver.release()
    }

    private fun resolver(
        replies: PlaybackReplySource,
        downloader: MediaDownloader = FakeDownloader(),
        fallback: DirectMediaSource? = null,
        cacheSource: CachePartSource? = null,
        cacheResolverFactory: ((ExportTask) -> ExportMediaResolver)? = null,
    ): DirectMediaResolver = DirectMediaResolver(
        replies = replies,
        downloader = downloader,
        tempRoot = File(temporary.root, "mikufans-export"),
        fallback = fallback,
        cacheSource = cacheSource,
        cacheResolverFactory = cacheResolverFactory,
    )

    private fun cacheRow(
        cid: Long = 30_988_039L,
        aid: Long = 18_994_029L,
        page: Int = 1,
        part: String? = null,
    ): CacheEntryRow {
        val partField = part?.let { "\"part\":${quote(it)}," } ?: ""
        val inner = """{"avid":$aid,"bvid":"BV1MW411H79p","is_completed":true,""" +
            """"page_data":{$partField"cid":$cid,"page":$page}}"""
        return CacheEntryRow("""{"json_str":${quote(inner)}}""", "file:///ignored")
    }

    private fun quote(value: String): String =
        "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

    private fun task() = ExportTask(
        source = ExportSource.DIRECT,
        bvid = "BV1MW411H79p",
        aid = 18_994_029L,
        cid = 30_988_039L,
        page = 0,
        partTitle = "标题",
        createdAt = 1_000L,
    )

    private fun selection(qualityId: Int = 32) = MediaSelection.Selected(
        video = MediaCandidate(
            id = qualityId,
            codecid = DashSelection.H264_CODEC_ID,
            bandwidth = 900_000L,
            addresses = listOf("https://a.bilivideo.com/public-video.m4s"),
        ),
        audio = MediaCandidate(
            id = 30280,
            codecid = 0,
            bandwidth = 192_000L,
            addresses = listOf("https://a.bilivideo.com/public-audio.m4s"),
        ),
        qualityId = qualityId,
    )

    private fun reply(
        cid: Long = 30_988_039L,
        videoType: String = DirectPlaybackReply.BIZ_TYPE_UGC,
        drmTechType: Int = 0,
        preview: Boolean = false,
    ) = DirectPlaybackReply(
        aid = 18_994_029L,
        cid = cid,
        videoType = videoType,
        drmTechType = drmTechType,
        preview = preview,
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

    private class FakeSource(private val selection: MediaSelection) : DirectMediaSource {
        var obtained = 0

        override fun obtain(task: ExportTask, checkCancelled: () -> Boolean): MediaSelection {
            obtained++
            return selection
        }
    }

    private class FakeDownloader(
        private val failOn: String? = null,
        private val failure: ExportErrorCode = ExportErrorCode.DOWNLOAD_FAILED,
        private val cancelled: Boolean = false,
        private val size: Long = 512L,
        private val failFirstRequests: Int = 0,
    ) : MediaDownloader {
        val kinds = CopyOnWriteArrayList<String>()
        private var requests = 0

        override fun download(
            candidate: MediaCandidate,
            target: File,
            checkCancelled: () -> Boolean,
            onBytes: (downloaded: Long, expected: Long) -> Unit,
        ): DownloadOutcome {
            val kind = if (target.name.startsWith("video")) "video" else "audio"
            kinds += kind
            if (cancelled) throw MediaCancelledException()
            if (kind == "video" && ++requests <= failFirstRequests) return DownloadOutcome.Failed(failure)
            if (kind == failOn) return DownloadOutcome.Failed(failure)
            // Two chunks so progress is observable before the file is complete.
            val chunk = size / 2
            target.writeBytes(ByteArray(chunk.toInt()) { 1 })
            onBytes(chunk, size)
            target.appendBytes(ByteArray((size - chunk).toInt()) { 2 })
            onBytes(size, size)
            return DownloadOutcome.Ok
        }
    }
}
