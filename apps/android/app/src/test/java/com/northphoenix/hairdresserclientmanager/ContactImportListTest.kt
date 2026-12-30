package com.northphoenix.hairdresserclientmanager

import com.northphoenix.hairdresserclientmanager.domain.ContactImportList
import com.northphoenix.hairdresserclientmanager.domain.DeviceContact
import com.northphoenix.hairdresserclientmanager.domain.ImportCandidate
import com.northphoenix.hairdresserclientmanager.domain.ImportItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Import of several contacts: which contacts are listed, in which order, which are Clients already, and what a search finds. */
class ContactImportListTest {
    private fun contact(id: Long, name: String?, vararg phones: String, address: DeviceContact.PostalAddress? = null, note: String? = null) =
        DeviceContact(
            id = id,
            fullName = name,
            phones = phones.toList(),
            addresses = listOfNotNull(address),
            note = note,
        )

    private fun candidate(id: Long, name: String, vararg phones: String) =
        ImportCandidate(id, name, phones.first(), phones.toList())

    // --- which contacts are listed ---

    @Test
    fun `only contacts with a phone number are listed`() {
        val list = ContactImportList.candidates(
            listOf(
                contact(1, "Анна", "(512) 111-2222"),
                contact(2, "Без номера"),
                contact(3, "Пустой", " ", "n/a"),
            ),
        )

        assertEquals(listOf(1L), list.map { it.id })
    }

    @Test
    fun `a contact becomes a Client with its name, first number, address and note`() {
        val list = ContactImportList.candidates(
            listOf(
                contact(
                    1, "Анна Иванова", "(512) 111-2222", "(512) 333-4444",
                    address = DeviceContact.PostalAddress(street = "12 Oak St", city = "Austin", region = "TX", postcode = "78701"),
                    note = "  Любит мягкие слои  ",
                ),
            ),
        )

        val anna = list.single()

        assertEquals("Анна Иванова", anna.name)
        assertEquals("(512) 111-2222", anna.phone)
        assertEquals(listOf("(512) 111-2222", "(512) 333-4444"), anna.phones)
        assertEquals("12 Oak St, Austin, TX, 78701", anna.address)
        assertEquals("Любит мягкие слои", anna.note)
        assertFalse(anna.nameless)
    }

    @Test
    fun `a contact without a name is listed under its number`() {
        val nameless = ContactImportList.candidates(listOf(contact(1, null, "(512) 111-2222"))).single()

        assertEquals("(512) 111-2222", nameless.name)
        assertTrue(nameless.nameless)
    }

    @Test
    fun `a US number is listed and saved as the Client form saves it, however the contact has it`() {
        val list = ContactImportList.candidates(
            listOf(
                contact(1, "Анна", "+1 512-111-2222", "512.333.4444"),
                contact(2, "Борис", "5121112223"),
                contact(3, "Вера", " +1 (512) 111 2224 "),
                contact(4, "Галина", "15121112225"),
            ),
        )

        assertEquals(listOf("(512) 111-2222", "(512) 111-2223", "(512) 111-2224", "(512) 111-2225"), list.map { it.phone })
        // All the numbers stay as the contact has them: they are what the list finds and compares by.
        assertEquals(listOf("+1 512-111-2222", "512.333.4444"), list.first().phones)
    }

    @Test
    fun `a number of another country, or one with more than digits, is listed and saved as the contact has it`() {
        val list = ContactImportList.candidates(
            listOf(
                contact(1, "Анна", "+7 916 123-45-67"),
                contact(2, "Борис", "+44 20 7946 0958"),
                contact(3, "Вера", "512-111-2222 ext 5"),
            ),
        )

        assertEquals(listOf("+7 916 123-45-67", "+44 20 7946 0958", "512-111-2222 ext 5"), list.map { it.phone })
    }

    @Test
    fun `a contact without a name is listed and saved under its number as the Client form saves it`() {
        val nameless = ContactImportList.candidates(listOf(contact(1, null, "+1 512 111 2222"))).single()

        assertEquals("(512) 111-2222", nameless.name)
        assertEquals("(512) 111-2222", nameless.phone)
        assertTrue(nameless.nameless)
    }

    @Test
    fun `a contact is found by its number as the list shows it and as the contact has it`() {
        val rows = ContactImportList.rows(
            ContactImportList.candidates(listOf(contact(1, "Анна", "+1 512-111-2222"), contact(2, "Борис", "+7 916 123-45-67"))),
            clientPhones = emptyList(),
            cyrillicFirst = true,
        )

        assertEquals(listOf(1L), ContactImportList.filter(rows, "(512) 111-2").map { it.candidate.id })
        assertEquals(listOf(1L), ContactImportList.filter(rows, "+1 512-111").map { it.candidate.id })
        assertEquals(listOf(1L), ContactImportList.filter(rows, "5121112222").map { it.candidate.id })
        assertEquals(listOf(2L), ContactImportList.filter(rows, "8 916 123").map { it.candidate.id })
    }

    @Test
    fun `the same number twice in a contact is listed once`() {
        val anna = ContactImportList.candidates(listOf(contact(1, "Анна", "(512) 111-2222", "+1 512 111 2222"))).single()

        assertEquals(1, anna.phones.size)
    }

    @Test
    fun `texts are cut to what the server takes`() {
        val long = ContactImportList.candidates(listOf(contact(1, "a".repeat(150), "5121112222", note = "n".repeat(6000)))).single()

        assertEquals(100, long.name.length)
        assertEquals(5000, long.note.length)
    }

    // --- order and letters ---

    @Test
    fun `contacts are sorted by name with Cyrillic first for a Russian Stylist and the names without a letter last`() {
        val candidates = listOf(
            candidate(1, "Bob", "5120000001"),
            candidate(2, "Ёлка", "5120000002"),
            candidate(3, "123 Salon", "5120000003"),
            candidate(4, "Анна", "5120000004"),
            candidate(5, "Елена", "5120000005"),
        )

        assertEquals(listOf(4L, 5L, 2L, 1L, 3L), ContactImportList.rows(candidates, emptyList(), cyrillicFirst = true).map { it.candidate.id })
        assertEquals(listOf(1L, 4L, 5L, 2L, 3L), ContactImportList.rows(candidates, emptyList(), cyrillicFirst = false).map { it.candidate.id })
    }

    @Test
    fun `a letter heads each run of names, and ё is listed under е`() {
        val rows = ContactImportList.rows(
            listOf(candidate(1, "Анна", "5120000001"), candidate(2, "Елена", "5120000002"), candidate(3, "Ёлка", "5120000003"), candidate(4, "42", "5120000004")),
            emptyList(),
            cyrillicFirst = true,
        )

        val items = ContactImportList.items(rows)

        assertEquals(
            listOf("А", "Е", "#"),
            items.filterIsInstance<ImportItem.Header>().map { it.letter },
        )
        assertEquals(7, items.size)
    }

    @Test
    fun `a name that starts with an invisible character is listed under its first letter`() {
        val rows = ContactImportList.rows(
            listOf(candidate(1, "\u200EOlga", "5120000001"), candidate(2, "Bob", "5120000002"), candidate(3, "42", "5120000003")),
            emptyList(),
            cyrillicFirst = true,
        )

        assertEquals(listOf(2L, 1L, 3L), rows.map { it.candidate.id })
        assertEquals(listOf("B", "O", "#"), ContactImportList.items(rows).filterIsInstance<ImportItem.Header>().map { it.letter })
    }

    // --- Clients already ---

    @Test
    fun `a contact whose number a Client has is already a Client, however the number is written`() {
        val rows = ContactImportList.rows(
            listOf(candidate(1, "Анна", "+1 512-111-2222"), candidate(2, "Борис", "5123334444"), candidate(3, "Вера", "5125550000", "5125551111")),
            clientPhones = listOf("(512) 111-2222", "", "512 555 1111"),
            cyrillicFirst = true,
        )

        assertEquals(listOf(true, false, true), rows.map { it.alreadyClient })
        assertEquals(setOf(2L), ContactImportList.selectable(rows))
    }

    @Test
    fun `a Russian mobile is the same with or without its country code, a number of another country is not`() {
        val rows = ContactImportList.rows(
            listOf(candidate(1, "Ольга", "8 916 123 45 67"), candidate(2, "Юки", "+81 3 1234 5678")),
            clientPhones = listOf("+7 916 123-45-67", "+7 131 234 56 78"),
            cyrillicFirst = true,
        )

        assertEquals(listOf(true, false), rows.map { it.alreadyClient })
    }

    @Test
    fun `a contact's second number that a Client has makes it already a Client, and a number without digits is no number`() {
        val rows = ContactImportList.rows(
            listOf(candidate(1, "Анна", "5125550000", "+1 (512) 917-4528"), candidate(2, "Борис", "n/a")),
            clientPhones = listOf("(512) 917-4528", "-"),
            cyrillicFirst = true,
        )

        assertEquals(listOf(true, false), rows.map { it.alreadyClient })
    }

    // --- search ---

    private val rows = ContactImportList.rows(
        listOf(candidate(1, "Ёлка Петрова", "(512) 111-2222"), candidate(2, "Bob", "+1 512 333 4444", "737-555-0100")),
        emptyList(),
        cyrillicFirst = true,
    )

    @Test
    fun `a search finds a name whatever the case, and ё is е`() {
        assertEquals(listOf(1L), ContactImportList.filter(rows, "елка").map { it.candidate.id })
        assertEquals(listOf(1L), ContactImportList.filter(rows, "ПЕТР").map { it.candidate.id })
        assertEquals(listOf(2L), ContactImportList.filter(rows, "bo").map { it.candidate.id })
        assertTrue(ContactImportList.filter(rows, "zzz").isEmpty())
        assertEquals(2, ContactImportList.filter(rows, "  ").size)
    }

    @Test
    fun `a search finds a name in the other alphabet too`() {
        assertEquals(listOf(1L), ContactImportList.filter(rows, "Petrova").map { it.candidate.id })
        assertEquals(listOf(1L), ContactImportList.filter(rows, "Elka").map { it.candidate.id })
        assertEquals(listOf(1L), ContactImportList.filter(rows, "Yolka").map { it.candidate.id })
        assertEquals(listOf(2L), ContactImportList.filter(rows, "Боб").map { it.candidate.id })
    }

    @Test
    fun `a search that is a number matches the digits of any number of the contact`() {
        assertEquals(listOf(2L), ContactImportList.filter(rows, "333-44").map { it.candidate.id })
        assertEquals(listOf(2L), ContactImportList.filter(rows, "7375550100").map { it.candidate.id })
        assertEquals(listOf(1L), ContactImportList.filter(rows, "(512) 111").map { it.candidate.id })
        assertEquals(2, ContactImportList.filter(rows, "512").size)
    }

    @Test
    fun `a search that is a number finds it with or without its country code, as the Clients View does`() {
        val numbers = ContactImportList.rows(
            listOf(candidate(1, "Form", "(512) 111-2222"), candidate(2, "Moscow", "+7 916 555-01-01"), candidate(3, "Full", "+1 737 555 0100")),
            emptyList(),
            cyrillicFirst = true,
        )
        fun found(search: String) = ContactImportList.filter(numbers, search).map { it.candidate.id }

        assertEquals(listOf(1L), found("+1 512 111"))
        assertEquals(listOf(1L), found("+15121112222"))
        assertEquals(listOf(2L), found("8 916 555"))
        assertEquals(listOf(2L), found("916 555"))
        assertEquals(listOf(3L), found("737 555"))
        assertEquals(listOf(3L), found("+1 737"))
        // Copied with the invisible direction marks around it.
        assertEquals(listOf(1L), found("\u202A+1 512-111-2222\u202C"))
    }
}
