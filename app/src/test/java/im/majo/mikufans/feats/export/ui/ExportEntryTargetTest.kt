package im.majo.mikufans.feats.export.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class ExportEntryTargetTest {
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
