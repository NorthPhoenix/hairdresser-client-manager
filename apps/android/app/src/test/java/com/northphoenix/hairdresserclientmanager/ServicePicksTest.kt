package com.northphoenix.hairdresserclientmanager

import com.northphoenix.hairdresserclientmanager.data.ServiceMenuItem
import com.northphoenix.hairdresserclientmanager.domain.ServicePicks
import org.junit.Assert.assertEquals
import org.junit.Test

/** The add-service sheet's picks from the Service Menu, kept per person and added for everyone at once. */
class ServicePicksTest {
    private val cut = ServiceMenuItem(id = "cut", name = "Стрижка женская", defaultPriceCents = 6_000)
    private val kids = ServiceMenuItem(id = "kids", name = "Стрижка детская", defaultPriceCents = 3_000)
    private val color = ServiceMenuItem(id = "color", name = "Покраска", defaultPriceCents = 12_000)
    private val menu = listOf(cut, kids, color)

    private fun Map<String, List<String>>.tap(clientId: String, itemId: String) = ServicePicks.toggle(this, menu, clientId, itemId)

    @Test
    fun `each person keeps their own picks, in the order they were tapped`() {
        val picks = emptyMap<String, List<String>>()
            .tap("mom", "color")
            .tap("son", "kids")
            .tap("mom", "cut")

        assertEquals(listOf(color, cut), ServicePicks.of(picks, menu, "mom"))
        assertEquals(listOf(kids), ServicePicks.of(picks, menu, "son"))
        assertEquals(emptyList<ServiceMenuItem>(), ServicePicks.of(picks, menu, "dad"))

        // A second tap unpicks it for that person only.
        val unpicked = picks.tap("mom", "color").tap("son", "kids")

        assertEquals(mapOf("mom" to listOf("cut")), unpicked)
    }

    @Test
    fun `everything is added per person in the order of the chips, without people who have no picks`() {
        val picks = emptyMap<String, List<String>>()
            .tap("son", "kids")
            .tap("mom", "color")
            .tap("mom", "cut")

        assertEquals(
            listOf(ServicePicks.ForClient("mom", listOf(color, cut)), ServicePicks.ForClient("son", listOf(kids))),
            ServicePicks.toAdd(picks, menu, listOf("mom", "dad", "son")),
        )
    }

    @Test
    fun `picks of someone no longer listed and items no longer on the menu are not added`() {
        val picks = mapOf("mom" to listOf("gone", "cut"), "left" to listOf("kids"))

        assertEquals(listOf(ServicePicks.ForClient("mom", listOf(cut))), ServicePicks.toAdd(picks, menu, listOf("mom")))
        // A tap drops the items that left the menu.
        assertEquals(mapOf("mom" to listOf("cut", "color"), "left" to listOf("kids")), picks.tap("mom", "color"))
    }

    @Test
    fun `one item picked more than once is added that many times, beside each other, for that person only`() {
        val picks = emptyMap<String, List<String>>()
            .tap("mom", "kids")
            .tap("mom", "color")
            .let { ServicePicks.oneMore(it, menu, "mom", "kids") }
            .let { ServicePicks.oneMore(it, menu, "mom", "kids") }
            .tap("son", "kids")

        assertEquals(listOf("kids", "kids", "kids", "color"), picks["mom"])
        assertEquals(3, ServicePicks.timesOf(picks.getValue("mom"), "kids"))
        assertEquals(1, ServicePicks.timesOf(picks.getValue("son"), "kids"))
        assertEquals(
            listOf(ServicePicks.ForClient("mom", listOf(kids, kids, kids, color)), ServicePicks.ForClient("son", listOf(kids))),
            ServicePicks.toAdd(picks, menu, listOf("mom", "son")),
        )

        // A tap on the chip takes one back; at the last one, the person has no picks of it left.
        val fewer = picks.tap("mom", "kids").tap("mom", "kids")

        assertEquals(listOf("kids", "color"), fewer["mom"])
        assertEquals(mapOf("son" to listOf("kids")), fewer.tap("mom", "kids").tap("mom", "color"))
    }

    @Test
    fun `there is room for one more only below what one add takes`() {
        val full = mapOf("mom" to List(ServicePicks.LIMIT - 1) { "kids" }, "son" to listOf("cut"))
        val almost = mapOf("mom" to List(ServicePicks.LIMIT - 1) { "kids" })

        assertEquals(false, ServicePicks.hasRoom(ServicePicks.toAdd(full, menu, listOf("mom", "son"))))
        assertEquals(true, ServicePicks.hasRoom(ServicePicks.toAdd(almost, menu, listOf("mom", "son"))))
        // Picks of someone no longer listed, and items no longer on the menu, take no room.
        assertEquals(true, ServicePicks.hasRoom(ServicePicks.toAdd(full, menu, listOf("mom"))))
        assertEquals(true, ServicePicks.hasRoom(ServicePicks.toAdd(full + ("son" to listOf("gone")), menu, listOf("mom", "son"))))
    }

    @Test
    fun `a tap picks no new item once one add is full, but still takes one back`() {
        val full = mapOf("mom" to List(ServicePicks.LIMIT) { "kids" })
        val people = listOf("mom", "son")

        assertEquals(full, ServicePicks.tap(full, menu, "son", "cut", people))
        assertEquals(full, ServicePicks.tap(full, menu, "mom", "cut", people))
        assertEquals(ServicePicks.LIMIT - 1, ServicePicks.tap(full, menu, "mom", "kids", people).getValue("mom").size)
        // With room, a tap picks as before.
        assertEquals(mapOf("son" to listOf("cut")), ServicePicks.tap(emptyMap(), menu, "son", "cut", people))
    }
}
