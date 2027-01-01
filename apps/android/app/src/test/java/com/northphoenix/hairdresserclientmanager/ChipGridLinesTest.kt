package com.northphoenix.hairdresserclientmanager

import com.northphoenix.hairdresserclientmanager.ui.components.ChipGridLines
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** How many equal columns the chips of one choice take, such as the Tip's six amounts. */
class ChipGridLinesTest {
    private val gap = 8

    /** Six chips as wide as the Tip's on the Stylist's phone, in dp: «Нет», «$5», «$10», «$15», «$20», «Другая…». */
    private val tipChips = listOf(48, 48, 48, 48, 48, 76)

    @Test
    fun `six chips go three and three where all six do not fit on one line`() {
        // The card on a 360 dp phone has 284 dp inside it: three columns of 89, each wider than «Другая…».
        assertEquals(3, ChipGridLines.columns(tipChips, available = 284, gap = gap))
        assertEquals(89, ChipGridLines.width(available = 284, columns = 3, gap = gap))
        // Four or five would leave a short last line, so a width between three and six still takes three.
        assertEquals(3, ChipGridLines.columns(tipChips, available = 490, gap = gap))
    }

    @Test
    fun `all of them on one line where each column has the widest chip's width`() {
        val oneLine = ChipGridLines.oneLine(tipChips, gap)

        assertEquals(76 * 6 + 8 * 5, oneLine)
        assertEquals(6, ChipGridLines.columns(tipChips, available = oneLine, gap = gap))
        assertEquals(3, ChipGridLines.columns(tipChips, available = oneLine - 1, gap = gap))
    }

    @Test
    fun `two columns at a text size where three do not fit, and none where not even two do`() {
        // At twice the text size «Другая…» asks for 132: not in a third of 284 (89), in a half (138).
        val twice = listOf(63, 48, 62, 61, 65, 132)

        assertEquals(2, ChipGridLines.columns(twice, available = 284, gap = gap))
        assertEquals(138, ChipGridLines.width(available = 284, columns = 2, gap = gap))
        // Wider than half of the room: they flow.
        assertNull(ChipGridLines.columns(twice.map { it + 10 }, available = 284, gap = gap))
    }

    @Test
    fun `a count that no column number below it divides has no even lines but one`() {
        // Five chips: five on a line, or not a grid at all (they flow).
        assertEquals(5, ChipGridLines.columns(List(5) { 50 }, available = 300, gap = gap))
        assertNull(ChipGridLines.columns(List(5) { 50 }, available = 200, gap = gap))
        assertNull(ChipGridLines.columns(listOf(50), available = 300, gap = gap))
        assertNull(ChipGridLines.columns(emptyList(), available = 300, gap = gap))
    }
}
