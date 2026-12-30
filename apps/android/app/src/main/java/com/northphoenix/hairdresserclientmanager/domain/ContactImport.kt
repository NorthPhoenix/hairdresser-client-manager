package com.northphoenix.hairdresserclientmanager.domain

import com.northphoenix.hairdresserclientmanager.data.ClientSaveSource

/**
 * Raw details read from one device contact. [fullName] is the name the contact is saved under;
 * a contact saved without one has none, whatever Android lists it under.
 */
data class DeviceContact(
    val fullName: String? = null,
    val givenName: String? = null,
    val familyName: String? = null,
    val phones: List<String?> = emptyList(),
    val emails: List<String?> = emptyList(),
    val addresses: List<PostalAddress> = emptyList(),
    /** The contact's note, when it has one and Android lets the app read it. */
    val note: String? = null,
    /** The contact's id on the device: only the list of all contacts has it. */
    val id: Long? = null,
) {
    data class PostalAddress(
        val street: String? = null,
        val city: String? = null,
        val region: String? = null,
        val postcode: String? = null,
        val country: String? = null,
    )
}

data class ImportedContact(
    val name: String? = null,
    val phone: String? = null,
    val email: String? = null,
    val address: String? = null,
) {
    val hasFields: Boolean get() = name != null || phone != null || email != null || address != null
}

/** The fields of the Client Profile form that a contact is copied into. */
data class ContactFields(val name: String = "", val phone: String = "", val email: String = "", val address: String = "")

/**
 * A Contact Import that was made: the fields as they would be [before] without any contact copied
 * into them, and [after], as the import left them.
 */
data class CopiedContact(val before: ContactFields, val after: ContactFields)

/** Where a contact copied into the Client form came from. */
enum class ContactOrigin {
    /** Shared to the app from another one. */
    SHARED,

    /** Picked from the phone's contacts («Импорт из контактов»). */
    PICKED,
}

/** A field of [ContactFields], by the name a save's event knows it by. */
enum class ContactField(val wire: String) {
    NAME("name"),
    PHONE("phone"),
    EMAIL("email"),
    ADDRESS("address"),
    ;

    fun of(fields: ContactFields): String =
        when (this) {
            NAME -> fields.name
            PHONE -> fields.phone
            EMAIL -> fields.email
            ADDRESS -> fields.address
        }

    /**
     * Whether [a] and [b] are saved as the same: one line each, trimmed, a US phone number in the one form a save stores
     * ([PhoneFormat.saved]). Not whether two numbers are one number (Phone Number Display, [ClientRules.comparablePhone]):
     * a number the Stylist wrote another way after an import that a save keeps as written, "8 916…" for "+7 916…", is
     * her own change, as any other. A US number written another way is saved as the same text, so it is not.
     */
    fun same(a: String, b: String): Boolean =
        when (this) {
            PHONE -> PhoneFormat.saved(a) == PhoneFormat.saved(b)
            NAME -> OneLine.clean(a) == OneLine.clean(b)
            EMAIL, ADDRESS -> a.trim() == b.trim()
        }
}

object ContactImport {
    private fun clean(value: String?): String? = value?.trim()?.takeIf { it.isNotEmpty() }

    /** A name and a phone number are one line each, as they are in a Client Profile. */
    private fun oneLine(value: String?): String? = value?.let(OneLine::clean)?.takeIf { it.isNotEmpty() }

    /** The first usable value of each kind. */
    fun normalize(contact: DeviceContact): ImportedContact {
        val name = oneLine(contact.fullName)
            ?: oneLine(listOf(contact.givenName, contact.familyName).mapNotNull(::oneLine).joinToString(" "))
        val address = contact.addresses.firstNotNullOfOrNull { postal ->
            clean(
                listOf(postal.street, postal.city, postal.region, postal.postcode, postal.country)
                    .mapNotNull(::clean)
                    .joinToString(", "),
            )
        }

        return ImportedContact(
            name = name,
            phone = contact.phones.firstNotNullOfOrNull(::oneLine),
            email = contact.emails.firstNotNullOfOrNull(::clean),
            address = address,
        )
    }

    /**
     * Copies [imported] into the fields of the form. Only what the contact has is copied: every
     * other field stays as it is, and so does all that is not a field here, the Client Note first.
     *
     * [last] is the Contact Import made before this one, as long as no save has made it the
     * Client's own. A field that still holds what it put there goes back to what it held before,
     * so a second contact takes the place of the first one and a form never mixes the details of
     * two people. What the Stylist changed after that import stays. A field holds what the import
     * put there also when it is written another way that a save stores the same ([ContactField.same]).
     * The contact's number is copied as a save stores it ([PhoneFormat.saved]): a US number as it is shown
     * everywhere, "(512) 917-4528", however the contact has it.
     */
    fun copy(form: ContactFields, imported: ImportedContact, last: CopiedContact? = null): CopiedContact {
        fun withoutLast(field: ContactField): String {
            val held = field.of(form)
            val previous = last ?: return held
            // Still what that import changed the field to, also as a save stores it: back to what the field held before.
            val stillImported = field.same(held, field.of(previous.after)) && !field.same(held, field.of(previous.before))

            return if (stillImported) field.of(previous.before) else held
        }

        val before = ContactFields(
            name = withoutLast(ContactField.NAME),
            phone = withoutLast(ContactField.PHONE),
            email = withoutLast(ContactField.EMAIL),
            address = withoutLast(ContactField.ADDRESS),
        )

        return CopiedContact(
            before = before,
            after = ContactFields(
                name = imported.name ?: before.name,
                phone = imported.phone?.let(PhoneFormat::saved) ?: before.phone,
                email = imported.email ?: before.email,
                address = imported.address ?: before.address,
            ),
        )
    }

    /**
     * Where a save of the Client form comes from: [last] is the Contact Import made since the form was opened or last
     * saved, if any, and [origin] where its contact came from.
     */
    fun saveSource(last: CopiedContact?, origin: ContactOrigin?): ClientSaveSource =
        when (origin.takeIf { last != null }) {
            ContactOrigin.SHARED -> ClientSaveSource.FORM_SHARED
            ContactOrigin.PICKED -> ClientSaveSource.FORM_PICKED
            null -> ClientSaveSource.FORM
        }

    /**
     * The fields of [form] that hold what [last] put there: the import changed them, and they are saved as it left them.
     * Null when no Contact Import was made since the form was opened or last saved. For the save's event only, which
     * tells whether the details of a new or fixed Client came from a contact or were typed.
     */
    fun keptFields(form: ContactFields, last: CopiedContact?): List<ContactField>? =
        last?.let { copied ->
            ContactField.entries.filter { field ->
                !field.same(field.of(copied.after), field.of(copied.before)) && field.same(field.of(form), field.of(copied.after))
            }
        }

    /**
     * Whether the Stylist is asked before the contact is copied into the Client Profile form.
     * A Client who already exists is always asked about. A new one is when [copy] would replace
     * or take out something that is in the form already; a field it leaves as a save stores it
     * ([ContactField.same]), such as a US number written another way, is not at stake.
     */
    fun asksFirst(form: ContactFields, imported: ImportedContact, existingClient: Boolean, last: CopiedContact? = null): Boolean {
        val after = copy(form, imported, last).after

        return existingClient || ContactField.entries.any { field ->
            val held = field.of(form)

            held.isNotBlank() && !field.same(held, field.of(after))
        }
    }
}
