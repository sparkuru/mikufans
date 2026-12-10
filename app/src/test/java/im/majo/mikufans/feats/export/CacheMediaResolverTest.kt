package im.majo.mikufans.feats.export

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeNoException
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files

class CacheMediaResolverTest {
    @get:Rule
    val temporary = TemporaryFolder()

    @Test
    fun `resolves one completed entry with exactly one video and one audio track`() {
        val fixture = fixture()

        val resolution = resolver(fixture.root, source = { _, _ -> fixture.rows }).resolve(task())

        assertTrue(resolution is CacheResolution.Success)
        val success = resolution as CacheResolution.Success
        assertEquals("video.m4s", success.video.name)
        assertEquals("audio.m4s", success.audio.name)
    }

    @Test
    fun `the cache is queried with the task page and bvid`() {
        val fixture = fixture()
        var queriedPage = -1
        var queriedBvid = ""

        val resolution = resolver(
            fixture.root,
            source = { page, bvid ->
                queriedPage = page
                queriedBvid = bvid
                fixture.rows
            },
        ).resolve(task())

        assertTrue(resolution is CacheResolution.Success)
        assertEquals(1, queriedPage)
        assertEquals("BV1MW411H79p", queriedBvid)
    }

    @Test
    fun `a missing database is reported separately from a missing entry`() {
        val fixture = fixture()

        assertEquals(
            ExportErrorCode.CACHE_DATABASE_MISSING,
            failure(resolver(fixture.root, source = { _, _ -> null }).resolve(task())),
        )
        assertEquals(
            ExportErrorCode.CACHE_DATABASE_MISSING,
            failure(resolver(fixture.root, source = { _, _ -> error("unreadable") }).resolve(task())),
        )
    }

    @Test
    fun `zero or multiple entries are rejected`() {
        val fixture = fixture()

        assertEquals(
            ExportErrorCode.CACHE_ENTRY_NOT_UNIQUE,
            failure(resolver(fixture.root, source = { _, _ -> emptyList() }).resolve(task())),
        )
        val duplicate = fixture.rows + fixture.rows
        assertEquals(
            ExportErrorCode.CACHE_ENTRY_NOT_UNIQUE,
            failure(resolver(fixture.root, source = { _, _ -> duplicate }).resolve(task())),
        )
    }

    @Test
    fun `identity must match the task exactly`() {
        val fixture = fixture()

        assertFailure(fixture, entryJson(aid = 1L), ExportErrorCode.CACHE_IDENTITY_MISMATCH)
        assertFailure(fixture, entryJson(bvid = "BV1xx411c7mD"), ExportErrorCode.CACHE_IDENTITY_MISMATCH)
        assertFailure(fixture, entryJson(cid = 2L), ExportErrorCode.CACHE_IDENTITY_MISMATCH)
        assertFailure(fixture, entryJson(page = 2), ExportErrorCode.CACHE_IDENTITY_MISMATCH)
        assertFailure(fixture, entryJson(includeCompleted = false), ExportErrorCode.CACHE_IDENTITY_MISMATCH)
        assertFailure(fixture, "not json", ExportErrorCode.CACHE_IDENTITY_MISMATCH)
        assertFailure(fixture, """{"json_str":"{}"}""", ExportErrorCode.CACHE_IDENTITY_MISMATCH)
    }

    @Test
    fun `an unfinished entry is rejected`() {
        val fixture = fixture()

        assertFailure(fixture, entryJson(completed = false), ExportErrorCode.CACHE_NOT_COMPLETED)
    }

    @Test
    fun `entry paths outside the download root are rejected`() {
        val fixture = fixture()
        val outside = temporary.newFolder("outside")

        val resolution = resolver(
            fixture.root,
            source = { _, _ -> listOf(CacheEntryRow(entryJson(), "file://" + outside.absolutePath)) },
        ).resolve(task())

        assertEquals(ExportErrorCode.CACHE_PATH_REJECTED, failure(resolution))
    }

    @Test
    fun `the download root itself and non-file schemes are rejected`() {
        val fixture = fixture()

        assertEquals(
            ExportErrorCode.CACHE_PATH_REJECTED,
            failure(
                resolver(
                    fixture.root,
                    source = { _, _ -> listOf(CacheEntryRow(entryJson(), "file://" + fixture.root.absolutePath)) },
                ).resolve(task()),
            ),
        )
        assertEquals(
            ExportErrorCode.CACHE_PATH_REJECTED,
            failure(
                resolver(
                    fixture.root,
                    source = { _, _ -> listOf(CacheEntryRow(entryJson(), "content://media/download/1")) },
                ).resolve(task()),
            ),
        )
    }

    @Test
    fun `an over-long entry path is rejected before it is decoded`() {
        val fixture = fixture()

        val resolution = resolver(
            fixture.root,
            source = { _, _ ->
                listOf(CacheEntryRow(entryJson(), "file:///data/" + "a".repeat(8_193)))
            },
        ).resolve(task())

        assertEquals(ExportErrorCode.CACHE_PATH_REJECTED, failure(resolution))
    }

    @Test
    fun `a symbolic link in the entry path chain is rejected`() {
        val fixture = fixture()
        val outside = temporary.newFolder("linked-target")
        writeTracks(outside)
        val link = File(fixture.root, "linked-entry")
        try {
            Files.createSymbolicLink(link.toPath(), outside.toPath())
        } catch (failure: Exception) {
            assumeNoException(failure)
        }

        val resolution = resolver(
            fixture.root,
            source = { _, _ -> listOf(CacheEntryRow(entryJson(), "file://" + link.absolutePath)) },
        ).resolve(task())

        assertEquals(ExportErrorCode.CACHE_PATH_REJECTED, failure(resolution))
    }

    @Test
    fun `missing tracks or ambiguous track roles are rejected`() {
        val fixture = fixture()
        File(fixture.entryDir, "audio.m4s").delete()

        assertEquals(ExportErrorCode.CACHE_TRACKS_MISSING, failure(fixture.resolve()))

        val ambiguous = fixture(media = TrackMedia(videoMime = "video/avc", audioMime = "video/avc"))
        assertEquals(ExportErrorCode.CACHE_TRACKS_MISSING, failure(ambiguous.resolve()))
    }

    @Test
    fun `an unreadable track is reported as an access failure`() {
        val fixture = fixture(media = TrackMedia(videoMime = null, audioMime = "audio/mp4"))

        assertEquals(ExportErrorCode.CACHE_ACCESS_FAILED, failure(fixture.resolve()))
    }

    private fun assertFailure(fixture: Fixture, entry: String, code: ExportErrorCode) {
        val resolution = resolver(
            fixture.root,
            source = { _, _ -> listOf(CacheEntryRow(entry, "file://" + fixture.entryDir.absolutePath)) },
        ).resolve(task())
        assertEquals(code, failure(resolution))
    }

    private fun failure(resolution: CacheResolution): ExportErrorCode =
        (resolution as CacheResolution.Failure).code

    private fun resolver(
        root: File,
        source: CacheEntrySource,
        media: TrackMedia = TrackMedia(),
    ): CacheMediaResolver = CacheMediaResolver(
        source = source,
        downloadRoot = root,
        classifier = TrackClassifier { file ->
            when (file.name) {
                "video.m4s" -> media.videoMime
                "audio.m4s" -> media.audioMime
                else -> null
            }
        },
    )

    private fun fixture(media: TrackMedia = TrackMedia()): Fixture {
        val appRoot = temporary.newFolder()
        val root = File(appRoot, "download").apply { mkdirs() }
        val entryDir = File(root, "entry").apply { mkdirs() }
        writeTracks(entryDir)
        val rows = listOf(CacheEntryRow(entryJson(), "file://" + entryDir.absolutePath))
        return Fixture(root, entryDir, rows, media)
    }

    private fun writeTracks(directory: File) {
        File(directory, "video.m4s").writeBytes(byteArrayOf(1, 2, 3))
        File(directory, "audio.m4s").writeBytes(byteArrayOf(4, 5, 6))
        File(directory, "entry.json").writeText("{}")
    }

    private fun entryJson(
        aid: Long = 18_994_029L,
        bvid: String = "BV1MW411H79p",
        cid: Long = 30_988_039L,
        page: Int = 1,
        completed: Boolean = true,
        includeCompleted: Boolean = true,
    ): String {
        val completedField = if (includeCompleted) "\"is_completed\":$completed," else ""
        val inner = """{"avid":$aid,"bvid":"$bvid",$completedField"page_data":{"cid":$cid,"page":$page}}"""
        return """{"json_str":${quote(inner)}}"""
    }

    private fun quote(value: String): String =
        "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

    private fun task() = ExportTask(
        source = ExportSource.CACHE,
        bvid = "BV1MW411H79p",
        aid = 18_994_029L,
        cid = 30_988_039L,
        page = 1,
        partTitle = "P1 标题",
        createdAt = 1_000L,
    )

    private data class TrackMedia(
        val videoMime: String? = "video/avc",
        val audioMime: String? = "audio/mp4",
    )

    private inner class Fixture(
        val root: File,
        val entryDir: File,
        val rows: List<CacheEntryRow>,
        private val media: TrackMedia,
    ) {
        fun resolve(): CacheResolution = resolver(
            root,
            source = { _, _ -> rows },
            media = media,
        ).resolve(task())
    }
}
