package im.majo.mikufans.feats.export

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CachePartListTest {
    @Test
    fun `completed parts are listed in page order`() {
        val rows = listOf(
            row(entryJson(page = 3, cid = 333L, part = "第三话")),
            row(entryJson(page = 1, cid = 111L, part = "开场")),
            row(entryJson(page = 2, cid = 222L, part = "第二话")),
        )

        val parts = parseCachedParts(rows, BVID)

        assertEquals(listOf(1, 2, 3), parts.map { it.page })
        assertEquals(listOf(111L, 222L, 333L), parts.map { it.cid })
        assertEquals("开场", parts.first().partTitle)
    }

    @Test
    fun `a missing part title falls back to the page label`() {
        val parts = parseCachedParts(listOf(row(entryJson(page = 4, cid = 444L, part = null))), BVID)

        assertEquals(1, parts.size)
        assertEquals("第4话", parts.single().partTitle)
    }

    @Test
    fun `blank part titles also fall back`() {
        val parts = parseCachedParts(listOf(row(entryJson(page = 2, cid = 2L, part = "   \n "))), BVID)

        assertEquals("第2话", parts.single().partTitle)
    }

    @Test
    fun `control characters are removed from part titles`() {
        val parts = parseCachedParts(
            listOf(row(entryJson(page = 1, cid = 1L, part = "a\u0000b\tc\n"))),
            BVID,
        )

        assertEquals("ab c", parts.single().partTitle)
    }

    @Test
    fun `rows for another video, unfinished rows and malformed rows are skipped`() {
        val rows = listOf(
            row(entryJson(page = 1, cid = 1L, part = "ok")),
            row(entryJson(page = 2, cid = 2L, part = "other", bvid = "BV1xx411c7mD")),
            row(entryJson(page = 3, cid = 3L, part = "unfinished", completed = false)),
            row("not json"),
            row(entryJson(page = 0, cid = 4L, part = "bad page")),
            row(entryJson(page = 5, cid = 0L, part = "bad cid")),
        )

        val parts = parseCachedParts(rows, BVID)

        assertEquals(listOf(1), parts.map { it.page })
    }

    @Test
    fun `duplicate rows for the same page and cid collapse into one part`() {
        val rows = listOf(
            row(entryJson(page = 1, cid = 11L, part = "P1")),
            row(entryJson(page = 1, cid = 11L, part = "P1")),
        )

        val parts = parseCachedParts(rows, BVID)

        assertEquals(1, parts.size)
        assertEquals(11L, parts.single().cid)
    }

    @Test
    fun `a page with conflicting cids or aids is dropped entirely`() {
        val conflictingCid = listOf(
            row(entryJson(page = 1, cid = 11L, part = "P1")),
            row(entryJson(page = 1, cid = 12L, part = "P1")),
        )
        val conflictingAid = listOf(
            row(entryJson(page = 2, cid = 21L, part = "P2", aid = 100L)),
            row(entryJson(page = 2, cid = 21L, part = "P2", aid = 101L)),
        )

        assertTrue(parseCachedParts(conflictingCid, BVID).isEmpty())
        assertTrue(parseCachedParts(conflictingAid, BVID).isEmpty())
    }

    @Test
    fun `an empty bvid never matches`() {
        val rows = listOf(row(entryJson(page = 1, cid = 1L, part = "P1")))

        assertTrue(parseCachedParts(rows, "").isEmpty())
    }

    private fun row(serialized: String) = CacheEntryRow(serialized, "file:///ignored")

    private fun entryJson(
        aid: Long = 18_994_029L,
        bvid: String = BVID,
        cid: Long = 30_988_039L,
        page: Int = 1,
        completed: Boolean = true,
        part: String? = null,
    ): String {
        val partField = part?.let { "\"part\":${quote(it)}," } ?: ""
        val inner = """{"avid":$aid,"bvid":"$bvid","is_completed":$completed,""" +
            """"page_data":{$partField"cid":$cid,"page":$page}}"""
        return """{"json_str":${quote(inner)}}"""
    }

    private fun quote(value: String): String =
        "\"" + value
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\u0000", "\\u0000")
            .replace("\t", "\\t")
            .replace("\n", "\\n") + "\""

    private companion object {
        const val BVID = "BV1MW411H79p"
    }
}
