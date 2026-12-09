package im.majo.mikufans

import org.junit.Assert.assertEquals
import org.junit.Test

class CheckedSelectionsTest {
    @Test
    fun `editing a visible tag preserves imported tags that this version does not show`() {
        val imported = setOf("ad", "legacy-tag")
        val afterUncheckingAd = updateCheckedSelections(imported, mapOf("ad" to false))
        assertEquals(setOf("legacy-tag"), afterUncheckingAd)

        val afterCheckingAd = updateCheckedSelections(afterUncheckingAd, mapOf("ad" to true))
        assertEquals(imported, afterCheckingAd)
        assertEquals(setOf("ad", "legacy-tag"), imported)
    }

    @Test
    fun `visible tags can be selected without changing an unseen selection`() {
        val imported = setOf("unseen")
        assertEquals(setOf("unseen", "shopping"), updateCheckedSelections(imported, mapOf("shopping" to true)))
        assertEquals(imported, updateCheckedSelections(imported, emptyMap()))
    }
}
