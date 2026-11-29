package com.northphoenix.hairdresserclientmanager

import com.northphoenix.hairdresserclientmanager.ui.components.ChipFlowLines
import com.northphoenix.hairdresserclientmanager.ui.components.countChipPlusWidth
import com.northphoenix.hairdresserclientmanager.ui.components.countChipQuickSecondTap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Add Services chips: picking one, or tapping its "+", never moves a chip. */
class ChipFlowLinesTest {
    private val gap = 8

    @Test
    fun `chips fill a line and go on to the next one, as a flow row lays them out`() {
        assertEquals(listOf(listOf(0, 1, 2), listOf(3)), ChipFlowLines.lay(listOf(100, 100, 100, 100), maxWidth = 320, gap = gap))
        // A chip wider than the line has a line of its own.
        assertEquals(listOf(listOf(0), listOf(1), listOf(2)), ChipFlowLines.lay(listOf(50, 400, 50), maxWidth = 320, gap = gap))
        assertEquals(emptyList<List<Int>>(), ChipFlowLines.lay(emptyList(), maxWidth = 320, gap = gap))
    }

    @Test
    fun `the plus takes the room of the price, so a picked chip is as wide as it was`() {
        // Unpicked: 14 + label 60 + " · $25" 31 + 14 = 119. Picked: 14 + label 60 + 8 + line 1 + plus.
        val plus = countChipPlusWidth(unpickedWidth = 119, labelWidth = 60, besideLabel = 14 + 8 + 1, min = 32)

        assertEquals(36, plus)
        assertEquals(119, 14 + 60 + 8 + 1 + plus)
        // A long price leaves a wide plus; a price too short leaves too little, and the plus keeps its least.
        assertEquals(65, countChipPlusWidth(unpickedWidth = 148, labelWidth = 60, besideLabel = 23, min = 28))
        assertEquals(28, countChipPlusWidth(unpickedWidth = 105, labelWidth = 60, besideLabel = 23, min = 28))
    }

    @Test
    fun `the lines are made from the unpicked widths, so they are the same whatever is picked`() {
        val unpicked = listOf(90, 120, 70, 150, 60, 110)

        // However wide the picked ones are now, the layout only ever sees the unpicked widths.
        assertEquals(listOf(listOf(0, 1, 2), listOf(3, 4), listOf(5)), ChipFlowLines.lay(unpicked, maxWidth = 300, gap = gap))
    }

    @Test
    fun `a tap on the plus right after a tap picked the chip takes the pick back, as a second tap always has`() {
        // As quick as a double tap (300 ms on Android) takes it back; a tap at a brisk pace after that adds.
        assertTrue(countChipQuickSecondTap(now = 10_250, pickedByTapAt = 10_000, within = 300))
        assertFalse(countChipQuickSecondTap(now = 10_350, pickedByTapAt = 10_000, within = 300))
        // Picked some other way (restored, or another person's picks shown): the plus adds at once.
        assertFalse(countChipQuickSecondTap(now = 10_000, pickedByTapAt = Long.MIN_VALUE, within = 300))
    }
}
