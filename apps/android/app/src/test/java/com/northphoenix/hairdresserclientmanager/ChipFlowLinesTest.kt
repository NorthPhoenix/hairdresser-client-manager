package com.northphoenix.hairdresserclientmanager

import com.northphoenix.hairdresserclientmanager.ui.components.ChipFlowLines
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The lines of the Add Services chips: picking a chip never moves a chip to another line. */
class ChipFlowLinesTest {
    private val gap = 8

    // Chips whose words are all short: any of them can take its text onto more lines.
    private fun narrow(chips: Int) = List(chips) { 40 }

    @Test
    fun `chips fill a line and go on to the next one, as a flow row lays them out`() {
        val widths = listOf(100, 100, 100, 100)

        assertEquals(
            listOf(listOf(0 to 100, 1 to 100, 2 to 100), listOf(3 to 100)),
            ChipFlowLines.lay(widths, unpicked = widths, narrowest = narrow(4), maxWidth = 320, gap = gap),
        )
        // A chip wider than the line has a line of its own, as wide as the line.
        assertEquals(
            listOf(listOf(0 to 50), listOf(1 to 320), listOf(2 to 50)),
            ChipFlowLines.lay(listOf(50, 400, 50), unpicked = listOf(50, 400, 50), narrowest = narrow(3), maxWidth = 320, gap = gap),
        )
    }

    @Test
    fun `a chip picked at the end of a full line stays on it and takes its text onto more lines`() {
        // 100 + 8 + 100 + 8 + 100 = 316 fits 320; picked twice ("Детская ×2"), the last chip is 130 wide.
        val lines = ChipFlowLines.lay(listOf(100, 100, 130, 100), unpicked = listOf(100, 100, 100, 100), narrowest = narrow(4), maxWidth = 320, gap = gap)

        assertEquals(listOf(listOf(0 to 100, 1 to 100, 2 to 104), listOf(3 to 100)), lines)
    }

    @Test
    fun `a line with room keeps the picked chip whole, and on a full line the last picked chips give back first`() {
        assertEquals(
            listOf(listOf(0 to 130, 1 to 100)),
            ChipFlowLines.lay(listOf(130, 100), unpicked = listOf(100, 100), narrowest = narrow(2), maxWidth = 320, gap = gap),
        )
        // Two chips 30 wider than unpicked on a line 36 too wide: the later one gives all of its 30, the earlier one 6.
        assertEquals(
            listOf(listOf(0 to 124, 1 to 100, 2 to 100)),
            ChipFlowLines.lay(listOf(130, 100, 130), unpicked = listOf(100, 100, 100), narrowest = narrow(3), maxWidth = 340, gap = gap),
        )
        // A picked chip narrower than unpicked keeps its width, and the line its chips.
        assertEquals(
            listOf(listOf(0 to 90, 1 to 100, 2 to 100)),
            ChipFlowLines.lay(listOf(90, 100, 100), unpicked = listOf(100, 100, 100), narrowest = narrow(3), maxWidth = 316, gap = gap),
        )
    }

    @Test
    fun `the lines are the same whatever is picked`() {
        val unpicked = listOf(90, 120, 70, 150, 60, 110)
        val before = ChipFlowLines.lay(unpicked, unpicked, narrow(6), maxWidth = 300, gap = gap)
        val now = listOf(90, 160, 70, 190, 40, 110)
        val after = ChipFlowLines.lay(now, unpicked, narrow(6), maxWidth = 300, gap = gap)

        assertEquals(before.map { line -> line.map { it.first } }, after.map { line -> line.map { it.first } })
        // No line is wider than the room, and no chip narrower than unpicked unless it is so now.
        after.forEach { line -> assertTrue(line.sumOf { it.second } + gap * (line.size - 1) <= 300) }
        after.flatten().forEach { (index, width) -> assertTrue(width >= minOf(unpicked[index], now[index])) }
    }

    @Test
    fun `a picked chip never gets so narrow that a word of it breaks, and the line keeps what it cannot give`() {
        // Picked once, a chip of a price under $10 is 6 wider than unpicked, and its one word cannot wrap.
        val lines = ChipFlowLines.lay(listOf(100, 100, 106), unpicked = listOf(100, 100, 100), narrowest = listOf(40, 40, 106), maxWidth = 316, gap = gap)

        assertEquals(listOf(listOf(0 to 100, 1 to 100, 2 to 106)), lines)
        // With a count after its name ("Детская ×2"), it gives back down to where the count goes onto a line of its own.
        assertEquals(
            listOf(listOf(0 to 100, 1 to 100, 2 to 106)),
            ChipFlowLines.lay(listOf(100, 100, 130), unpicked = listOf(100, 100, 100), narrowest = listOf(40, 40, 106), maxWidth = 316, gap = gap),
        )
    }
}
