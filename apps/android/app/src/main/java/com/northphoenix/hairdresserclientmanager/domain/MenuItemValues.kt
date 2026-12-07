package com.northphoenix.hairdresserclientmanager.domain

import com.northphoenix.hairdresserclientmanager.data.ServiceMenuItem

/**
 * What a save of the Service Menu Item editor sends: the whole editor at once. [name] and [group]
 * are one line each, and an empty [group] is no group. [travelFee] makes the item the Travel Fee,
 * and any other item of the Stylist stops being it.
 */
data class MenuItemValues(val name: String, val defaultPriceCents: Long, val group: String, val travelFee: Boolean = false) {
    companion object {
        /** The editor's fields as they are saved, or null while the name has nothing to show. The price is read by the editor. */
        fun of(name: String, defaultPriceCents: Long, group: String, travelFee: Boolean = false): MenuItemValues? =
            if (OneLine.hasVisibleCharacter(name)) MenuItemValues(OneLine.clean(name), defaultPriceCents, OneLine.clean(group), travelFee) else null

        /**
         * The editor's Travel Fee switch: as the Stylist [flipped] it, and until then as the menu
         * on screen has the [item]. The mark is the only thing a save of another item changes on
         * this one, and an editor can stay open while that save is answered: the switch then shows
         * that the item is no longer the Travel Fee. Without the item, as before the menu has loaded
         * again after Android ended the app, it is the mark the item had when the editor opened
         * ([whenOpened], saved with the editor; false for a new item).
         */
        fun travelFee(flipped: Boolean?, item: ServiceMenuItem?, whenOpened: Boolean): Boolean = flipped ?: item?.travelFee ?: whenOpened
    }
}
