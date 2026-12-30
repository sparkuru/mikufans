package im.majo.mikufans.feats.export.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExportEntryTargetTest {
    @Test
    fun `only a current player identity for the same video can authorize direct download`() {
        val archive = ExportIdentity("BV1xx411c7mD", 42, 7, "标题")
        assertFalse(archive.withCurrentPart(null).currentPartVerified)
        assertFalse(archive.withCurrentPart(99L to 8L).currentPartVerified)
        assertFalse(archive.withCurrentPart(42L to 0L).currentPartVerified)
        val part = archive.withCurrentPart(42L to 8L)
        assertTrue(part.currentPartVerified)
        assertEquals(8L, part.cid)
        assertEquals(7L, archive.cid)
    }

    private class RepositoryWithoutReply {
        fun a(): Long = 42L

        fun c(): String = "BV1xx411c7mD"

        fun d(): Long = 7L

        fun f(): String = " 标题 "
    }

    private class RepositoryWithForeignReply {
        @JvmField
        var b: Any = "not a ViewReply"

        fun a(): Long = 42L

        fun c(): String = "BV1xx411c7mD"

        fun d(): Long = 7L

        fun f(): String = "标题"
    }

    private class FakeMenuService {
        @JvmField
        var d: Any = Any()
    }

    @Test
    fun `a missing reply field keeps the identity and an empty owner`() {
        val reader = ArchiveIdentity.resolve(RepositoryWithoutReply::class.java)
        assertNotNull(reader)

        val identity = reader!!.read(FakeMenuService().apply { d = RepositoryWithoutReply() })

        assertEquals("BV1xx411c7mD", identity?.bvid)
        assertEquals("标题", identity?.title)
        assertEquals("", identity?.ownerName)
    }

    @Test
    fun `a foreign reply object is rejected instead of read`() {
        val reader = ArchiveIdentity.resolve(RepositoryWithForeignReply::class.java)
        assertNotNull(reader)

        val identity = reader!!.read(FakeMenuService().apply { d = RepositoryWithForeignReply() })

        assertEquals("BV1xx411c7mD", identity?.bvid)
        assertEquals("", identity?.ownerName)
    }
}
