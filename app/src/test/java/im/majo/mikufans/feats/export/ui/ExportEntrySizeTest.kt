package im.majo.mikufans.feats.export.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class ExportEntrySizeTest {
    @Test
    fun `the entry follows a measured neighbour`() {
        assertEquals(96, exportEntrySize(neighborWidth = 96, neighborHeight = 112, fallback = 64))
    }

    @Test
    fun `an unmeasured neighbour uses the fallback`() {
        assertEquals(64, exportEntrySize(neighborWidth = 0, neighborHeight = 0, fallback = 64))
        assertEquals(64, exportEntrySize(neighborWidth = -1, neighborHeight = 0, fallback = 64))
    }

    @Test
    fun `the smaller positive neighbour dimension keeps the entry square and not larger`() {
        assertEquals(80, exportEntrySize(neighborWidth = 80, neighborHeight = 120, fallback = 64))
        assertEquals(80, exportEntrySize(neighborWidth = 120, neighborHeight = 80, fallback = 64))
    }

    @Test
    fun `the icon is centred inside the entry`() {
        assertEquals(4, exportEntryIconPadding(sizePx = 32, iconSizePx = 24))
        assertEquals(12, exportEntryIconPadding(sizePx = 48, iconSizePx = 24))
    }

    @Test
    fun `an entry smaller than the icon keeps zero padding`() {
        assertEquals(0, exportEntryIconPadding(sizePx = 20, iconSizePx = 24))
    }
}
