package com.northphoenix.hairdresserclientmanager

import androidx.compose.runtime.mutableStateOf
import com.northphoenix.hairdresserclientmanager.ui.components.OpenSheet
import com.northphoenix.hairdresserclientmanager.ui.screens.DetailSheet
import com.northphoenix.hairdresserclientmanager.ui.screens.MenuEditor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * A save made in a sheet closes that sheet once it is answered, and never a sheet the Stylist has
 * opened since she swiped the first one away (a slow connection leaves time for that).
 */
class SheetAfterSaveTest {
    private fun <T : Any> sheets(initial: T? = null) = OpenSheet(mutableStateOf(initial))

    /** [first] is opened and saved; [then] happens while the save is on its way; the answer comes. */
    private fun <T : Any> answered(first: T, sameAgainToo: Boolean, then: OpenSheet<T>.() -> Unit = {}): T? {
        val sheets = sheets<T>()

        sheets.value = first
        val close = sheets.closerAfterSave(sameAgainToo)
        sheets.then()
        close()

        return sheets.value
    }

    private fun detail(first: DetailSheet, sameAgainToo: Boolean, then: OpenSheet<DetailSheet>.() -> Unit = {}) = answered(first, sameAgainToo, then)

    private fun menu(first: MenuEditor, sameAgainToo: Boolean, then: OpenSheet<MenuEditor>.() -> Unit = {}) = answered(first, sameAgainToo, then)

    @Test
    fun `the sheet a save was made in closes when the save is answered`() {
        assertNull(detail(DetailSheet.Service("service-1"), sameAgainToo = true))
        assertNull(detail(DetailSheet.Formula("service-1"), sameAgainToo = false))
        assertNull(detail(DetailSheet.AddService(), sameAgainToo = false))
        assertNull(detail(DetailSheet.Edit, sameAgainToo = true))
        assertNull(menu(MenuEditor.New, sameAgainToo = false))
        assertNull(menu(MenuEditor.Edit("item-1"), sameAgainToo = true))
    }

    @Test
    fun `the sheet a screen opens with closes on its own save too`() {
        val sheets = sheets<DetailSheet>(DetailSheet.AddService())

        sheets.closerAfterSave(sameAgainToo = false)()

        assertNull(sheets.value)
    }

    @Test
    fun `another sheet opened after the saved one was swiped away stays open with what is typed into it`() {
        // A Service's price saved, then a Color Formula started on that Service and on another one.
        assertEquals(DetailSheet.Formula("service-1"), detail(DetailSheet.Service("service-1"), sameAgainToo = true) { value = null; value = DetailSheet.Formula("service-1") })
        assertEquals(DetailSheet.Formula("service-2"), detail(DetailSheet.Service("service-1"), sameAgainToo = true) { value = null; value = DetailSheet.Formula("service-2") })
        // Another Service's edit, and the Appointment's day and place after Services were added.
        assertEquals(DetailSheet.Service("service-2"), detail(DetailSheet.Service("service-1"), sameAgainToo = true) { value = null; value = DetailSheet.Service("service-2") })
        assertEquals(DetailSheet.Edit, detail(DetailSheet.AddService(), sameAgainToo = false) { value = null; value = DetailSheet.Edit })
        // One of the Service's Color Formulas edited after another was added, and the other way round.
        assertEquals(DetailSheet.Formula("service-1", "formula-1"), detail(DetailSheet.Formula("service-1"), sameAgainToo = false) { value = null; value = DetailSheet.Formula("service-1", "formula-1") })
        assertEquals(DetailSheet.Formula("service-1"), detail(DetailSheet.Formula("service-1", "formula-1"), sameAgainToo = true) { value = null; value = DetailSheet.Formula("service-1") })
        // In the Service Menu: another item, and a new one after an edit.
        assertEquals(MenuEditor.Edit("item-2"), menu(MenuEditor.Edit("item-1"), sameAgainToo = true) { value = null; value = MenuEditor.Edit("item-2") })
        assertEquals(MenuEditor.New, menu(MenuEditor.Edit("item-1"), sameAgainToo = true) { value = null; value = MenuEditor.New })
    }

    @Test
    fun `a sheet that starts empty opened again stays open with what is typed into it`() {
        assertEquals(DetailSheet.AddService(), detail(DetailSheet.AddService(), sameAgainToo = false) { value = null; value = DetailSheet.AddService() })
        assertEquals(DetailSheet.Formula("service-1"), detail(DetailSheet.Formula("service-1"), sameAgainToo = false) { value = null; value = DetailSheet.Formula("service-1") })
        assertEquals(MenuEditor.New, menu(MenuEditor.New, sameAgainToo = false) { value = null; value = MenuEditor.New })
    }

    @Test
    fun `an editor opened again before the answer closes, since it was filled in before the save`() {
        assertNull(detail(DetailSheet.Service("service-1"), sameAgainToo = true) { value = null; value = DetailSheet.Service("service-1") })
        assertNull(detail(DetailSheet.Edit, sameAgainToo = true) { value = null; value = DetailSheet.Edit })
        assertNull(detail(DetailSheet.CopyServices, sameAgainToo = true) { value = null; value = DetailSheet.CopyServices })
        assertNull(menu(MenuEditor.Edit("item-1"), sameAgainToo = true) { value = null; value = MenuEditor.Edit("item-1") })
    }

    @Test
    fun `a sheet swiped away with nothing opened since stays closed`() {
        assertNull(detail(DetailSheet.Service("service-1"), sameAgainToo = true) { value = null })
        assertNull(menu(MenuEditor.New, sameAgainToo = false) { value = null })
        // And with the same editor opened and swiped away again, and another opened then.
        assertEquals(
            DetailSheet.Service("service-2"),
            detail(DetailSheet.Service("service-1"), sameAgainToo = true) {
                value = null
                value = DetailSheet.Service("service-1")
                value = null
                value = DetailSheet.Service("service-2")
            },
        )
    }
}
