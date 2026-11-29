package com.northphoenix.hairdresserclientmanager.domain

import com.northphoenix.hairdresserclientmanager.data.ServiceMenuItem

/**
 * What the add-service sheet has picked from the Service Menu, per person: the ids of the items
 * ticked for each Client, by their id, in the order they were tapped. One item can be ticked more
 * than once for the same person, such as two children's haircuts under one Client: each time is
 * one more Service of it.
 *
 * Each person keeps their own ticks: the chip under "For whom" only decides whose ticks are shown
 * and changed, so switching it never moves or loses any. The sheet adds the ticks of everyone at
 * once ([toAdd]).
 */
object ServicePicks {
    /**
     * The most Services one add takes, for everyone together: the server refuses more ("Too many
     * Services at once").
     */
    const val LIMIT = 100

    /**
     * [picks] after a tap on the chip of [itemId] for [clientId]: ticked when it was not, ticked
     * once less when it was (see [MenuPicker.toggle]); the ticks of the others stay. An item that
     * left [menu] is not picked any more.
     */
    fun toggle(picks: Map<String, List<String>>, menu: List<ServiceMenuItem>, clientId: String, itemId: String): Map<String, List<String>> =
        change(picks, menu, clientId) { MenuPicker.toggle(it, itemId) }

    /**
     * [picks] after a tap on the chip of [itemId] for [clientId], as [toggle], except that an item
     * not ticked yet is not ticked while the picks of the people of [clientOrder] have no [hasRoom]
     * for one more Service.
     */
    fun tap(picks: Map<String, List<String>>, menu: List<ServiceMenuItem>, clientId: String, itemId: String, clientOrder: List<String>): Map<String, List<String>> =
        if (itemId in picks[clientId].orEmpty() || hasRoom(toAdd(picks, menu, clientOrder))) toggle(picks, menu, clientId, itemId) else picks

    /** [picks] with [itemId] ticked once more for [clientId], beside the times it is ticked already (see [MenuPicker.oneMore]). */
    fun oneMore(picks: Map<String, List<String>>, menu: List<ServiceMenuItem>, clientId: String, itemId: String): Map<String, List<String>> =
        change(picks, menu, clientId) { MenuPicker.oneMore(it, itemId) }

    /** How many times [itemId] is ticked in [pickedIds]. */
    fun timesOf(pickedIds: List<String>, itemId: String): Int = pickedIds.count { it == itemId }

    /** Whether one more tick still fits in one add: the Services of [toAdd] are fewer than [LIMIT]. */
    fun hasRoom(toAdd: List<ForClient>): Boolean = toAdd.sumOf { it.items.size } < LIMIT

    /** The items ticked for [clientId], in the order they were tapped, each as many times as it is ticked, of those still in [menu]. */
    fun of(picks: Map<String, List<String>>, menu: List<ServiceMenuItem>, clientId: String): List<ServiceMenuItem> =
        MenuPicker.picked(menu, picks[clientId].orEmpty())

    /**
     * What to add: the people of [clientOrder] (the order of their chips) who have ticks, each with
     * their items in the order they were tapped. Ticks of someone who is no longer listed, and
     * items no longer in [menu], are left out.
     */
    fun toAdd(picks: Map<String, List<String>>, menu: List<ServiceMenuItem>, clientOrder: List<String>): List<ForClient> =
        clientOrder.distinct().mapNotNull { clientId -> of(picks, menu, clientId).takeIf { it.isNotEmpty() }?.let { ForClient(clientId, it) } }

    /** The Services to add for one Client. */
    data class ForClient(val clientId: String, val items: List<ServiceMenuItem>)

    private fun change(picks: Map<String, List<String>>, menu: List<ServiceMenuItem>, clientId: String, how: (List<String>) -> List<String>): Map<String, List<String>> {
        val ticked = how(picks[clientId].orEmpty().filter { picked -> menu.any { it.id == picked } })

        return if (ticked.isEmpty()) picks - clientId else picks + (clientId to ticked)
    }
}
