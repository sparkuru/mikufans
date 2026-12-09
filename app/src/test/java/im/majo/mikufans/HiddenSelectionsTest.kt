package im.majo.mikufans

import org.junit.Assert.assertEquals
import org.junit.Test

class HiddenSelectionsTest {
    @Test
    fun `editing a discovered item preserves imported hidden items that are not yet discovered`() {
        val imported = setOf("A", "B")
        val afterUnhidingA = updateHiddenSelections(imported, mapOf("A" to true))
        assertEquals(setOf("B"), afterUnhidingA)

        val afterHidingA = updateHiddenSelections(afterUnhidingA, mapOf("A" to false))
        assertEquals(setOf("A", "B"), afterHidingA)
        assertEquals(setOf("A", "B"), imported)
    }

    @Test
    fun `newly discovered item can be hidden and unhidden without changing other hidden items`() {
        val initial = setOf("A", "B")
        val afterHidingC = updateHiddenSelections(initial, mapOf("C" to false))
        assertEquals(setOf("A", "B", "C"), afterHidingC)
        assertEquals(setOf("A", "B"), updateHiddenSelections(afterHidingC, mapOf("C" to true)))
        assertEquals(initial, updateHiddenSelections(initial, emptyMap()))
    }
}
