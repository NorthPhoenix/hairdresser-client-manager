package com.northphoenix.hairdresserclientmanager

import com.northphoenix.hairdresserclientmanager.core.AppConfig
import com.northphoenix.hairdresserclientmanager.data.Appointment
import com.northphoenix.hairdresserclientmanager.data.AppointmentStatus
import com.northphoenix.hairdresserclientmanager.data.ClientProfile
import com.northphoenix.hairdresserclientmanager.data.ClientSaveSource
import com.northphoenix.hairdresserclientmanager.data.DeviceContacts
import com.northphoenix.hairdresserclientmanager.data.Language
import com.northphoenix.hairdresserclientmanager.data.LocationType
import com.northphoenix.hairdresserclientmanager.domain.Amount
import com.northphoenix.hairdresserclientmanager.domain.ChangedElsewhere
import com.northphoenix.hairdresserclientmanager.domain.ClientReminder
import com.northphoenix.hairdresserclientmanager.domain.ClientRules
import com.northphoenix.hairdresserclientmanager.domain.ContactField
import com.northphoenix.hairdresserclientmanager.domain.ContactFields
import com.northphoenix.hairdresserclientmanager.domain.ContactImport
import com.northphoenix.hairdresserclientmanager.domain.ContactOrigin
import com.northphoenix.hairdresserclientmanager.domain.DeviceContact
import com.northphoenix.hairdresserclientmanager.domain.ImportedContact
import com.northphoenix.hairdresserclientmanager.domain.Money
import com.northphoenix.hairdresserclientmanager.domain.OneLine
import com.northphoenix.hairdresserclientmanager.domain.PhoneFormat
import com.northphoenix.hairdresserclientmanager.domain.TextLimits
import com.northphoenix.hairdresserclientmanager.domain.TimeFormat
import com.northphoenix.hairdresserclientmanager.domain.weeksOf
import com.northphoenix.hairdresserclientmanager.domain.zoneOrNull
import com.northphoenix.hairdresserclientmanager.domain.zoneOrSystem
import com.northphoenix.hairdresserclientmanager.i18n.normalizeLanguage
import com.northphoenix.hairdresserclientmanager.i18n.stringsLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.util.Locale

class DomainTest {
    private fun client(id: String, name: String, phone: String = "") =
        ClientProfile(id = id, name = name, language = Language.RU, phone = phone)

    private fun found(clients: List<ClientProfile>, search: String) = ClientRules.filter(clients, search).map { it.id }

    private fun assertAmount(cents: Long, text: String) = assertEquals(text, Amount.Valid(cents), Money.parse(text))

    private fun assertRefused(reason: Amount, vararg texts: String) = texts.forEach { assertEquals(it, reason, Money.parse(it)) }

    @Test
    fun `an amount is read with a decimal point or a decimal comma and at most two decimals`() {
        assertAmount(8500, "85")
        assertAmount(8550, " 85,5 ")
        assertAmount(22050, "220.50")
        assertAmount(22050, "220,50")
        assertAmount(0, "0")
        assertAmount(0, "0.00")
        assertAmount(8500, "085")
        // A separator with digits on one side only is still one amount.
        assertAmount(50, ".5")
        assertAmount(50, ",50")
        assertAmount(8500, "85.")
        assertAmount(120000, "1200")
    }

    @Test
    fun `a separator followed by exactly three digits separates thousands`() {
        // M21: this was saved as 1.20.
        assertAmount(120000, "1,200")
        assertAmount(120000, "1.200")
        assertAmount(120000, "1 200")
        assertAmount(120000, "1\u00A0200")
        assertAmount(123456, "1,234.56")
        assertAmount(123450, "1,234.50")
        assertAmount(120050, "1.200,50")
        assertAmount(150050, "1 500,50")
        assertAmount(150050, "1 500.50")
        assertAmount(150000, "1 500")
        assertAmount(123456789, "1,234,567.89")
        assertAmount(100000000, "1.000.000")
        // Three digits cannot be cents, so this is not 12.35 rounded.
        assertAmount(1234500, "12.345")
        assertAmount(9999900, "99.999")
    }

    @Test
    fun `text that is not one amount is refused, never read as zero`() {
        assertRefused(Amount.Empty, "", "   ")
        assertRefused(Amount.Unreadable, "abc", "12abc", "1e3", "$85", "+5", "12.50.5", ".", ",", "8 5", "85 .50")
        // More decimals than cents have, in a shape that cannot be thousands either.
        assertRefused(Amount.Unreadable, "1,2345", "0.125", "0,500", "1234,567", "12,34,567")
        // Two separators, each followed by three digits: either could be the decimal one.
        assertRefused(Amount.Unreadable, "1,000.000", "1.234.56", "1,234,56", "1 234,567", "1,200,")
        assertRefused(Amount.Negative, "-20", "-4", "-0.5", "\u22125", "-1,200", "-99999999999")
        assertRefused(Amount.Unreadable, "-", "-abc", "--5")
    }

    @Test
    fun `only an amount is saved, and an empty field only where none is required`() {
        val notAmounts = listOf(Amount.Unreadable, Amount.Negative, Amount.TooLarge)

        assertFalse(Amount.Valid(0).isRefused())
        assertFalse(Amount.Valid(8500).isRefused(required = false))
        // A Service Menu Item and an ad hoc Service state their price. A Service from the menu may leave it to the menu.
        assertTrue(Amount.Empty.isRefused())
        assertFalse(Amount.Empty.isRefused(required = false))
        assertTrue(notAmounts.all { it.isRefused() })
        assertTrue(notAmounts.all { it.isRefused(required = false) })
    }

    @Test
    fun `an amount above the maximum is refused, never capped`() {
        assertAmount(Money.MAX_CENTS, "9999999.99")
        assertAmount(Money.MAX_CENTS, "9,999,999.99")
        // H7: these were saved as 21474836.47, the most an Int holds.
        assertRefused(Amount.TooLarge, "10000000", "10000000.00", "99999999999", "89161234567", "21474836.47", "10,000,000", "9".repeat(40))
        assertAmount(999999900, "0009999999")
    }

    @Test
    fun `amounts are written out exactly, also above what an Int holds`() {
        assertEquals("85.00", Money.centsToPrice(8500))
        assertEquals("0.05", Money.centsToPrice(5))
        assertEquals("$220.50", Money.format(22050))
        // The Services total of an Appointment saved before amounts had a maximum.
        assertEquals("$42949672.94", Money.format(4294967294))
        assertEquals("$9999999.99", Money.format(Money.MAX_CENTS))
    }

    @Test
    fun `what the app writes into an amount field is read back as the same amount`() {
        listOf(0L, 5L, 50L, 8500L, 22050L, 120000L, Money.MAX_CENTS).forEach { cents ->
            assertEquals(Amount.Valid(cents), Money.parse(Money.centsToPrice(cents)))
        }
    }

    @Test
    fun `client search matches name, phone digits and phone as typed`() {
        val clients = listOf(client("1", "Анна Петрова", "+1 (512) 555-0100"), client("2", "Emily Carter", "+1 512 555 0102"))

        assertEquals(listOf("1"), ClientRules.filter(clients, "анна").map { it.id })
        assertEquals(listOf("2"), ClientRules.filter(clients, "5550102").map { it.id })
        assertEquals(listOf("1"), ClientRules.filter(clients, "(512) 555-0100").map { it.id })
        assertEquals(2, ClientRules.filter(clients, "  ").size)
        assertTrue(ClientRules.filter(clients, "nobody").isEmpty())
    }

    @Test
    fun `duplicate phone ignores formatting and the client being edited`() {
        val clients = listOf(client("1", "Anna", "+1 512 555 0100"))

        assertTrue(ClientRules.isDuplicatePhone(clients, editingClientId = null, phone = "+1 (512) 555-0100"))
        assertFalse(ClientRules.isDuplicatePhone(clients, editingClientId = "1", phone = "+1 512 555 0100"))
        assertFalse(ClientRules.isDuplicatePhone(clients, editingClientId = null, phone = "  "))
    }

    @Test
    fun `client search reads ё as е and ignores case`() {
        val clients = listOf(client("1", "Семён Смирнов"), client("2", "Мария Ёлкина"), client("3", "Елена Белова"))

        assertEquals(listOf("1"), found(clients, "Семен"))
        assertEquals(listOf("1"), found(clients, "СЕМЁН"))
        assertEquals(listOf("2"), found(clients, "елк"))
        assertEquals(listOf("2"), found(clients, "Ёлк"))
        assertEquals(listOf("3"), found(clients, "ёлена"))
        assertEquals(listOf("2", "3"), found(clients, "ел"))
        // "ё" saved as "е" and a combining diaeresis (a contact imported from another system) is the same letter.
        assertEquals(listOf("9"), found(listOf(client("9", "Семён")), "семен"))
        assertEquals(listOf("9"), found(listOf(client("9", "Семён")), "семён"))
    }

    @Test
    fun `a client search with letters is not matched through its digits`() {
        val clients = listOf(
            client("1", "Offline Oscar"),
            client("2", "Boris Plus", "+7 903 000-11-22"),
            client("3", "Anna 2", "555 0134"),
            client("4", "Ivy Moore", "(555) 0234 ext 7"),
        )

        assertTrue(found(clients, "oscar 7").isEmpty())
        assertTrue(found(clients, "zzz 7").isEmpty())
        assertTrue(found(clients, "Moore 0134").isEmpty())
        assertEquals(listOf("3"), found(clients, "anna 2"))
        // The phone as typed is still found, letters and all.
        assertEquals(listOf("4"), found(clients, "ext 7"))
        // A search that is only a number is a name or a phone.
        assertEquals(listOf("2", "4"), found(clients, "7"))
        assertEquals(listOf("2", "3", "4"), found(clients, "2"))
        assertEquals(listOf("3"), found(clients, "(555) 01"))
        assertEquals(listOf("2"), found(clients, "903 000–11–22"))
    }

    @Test
    fun `a Russian mobile is found by its number after 7 and after 8`() {
        val clients = listOf(
            client("1", "Seven", "+7 916 555-01-01"),
            client("2", "Eight", "8 916 555-01-01"),
            client("3", "Bare", "916 555 01 02"),
            client("4", "Emily", "+1 512 555 0102"),
        )

        assertEquals(listOf("1", "2", "3"), found(clients, "7916"))
        assertEquals(listOf("1", "2", "3"), found(clients, "8916"))
        assertEquals(listOf("1", "2", "3"), found(clients, "916555"))
        assertEquals(listOf("1", "2"), found(clients, "8 (916) 555-01-01"))
        assertEquals(listOf("3"), found(clients, "+7 916 555 01 02"))
        // Any other number is not found after 7 or 8.
        assertEquals(listOf("4"), found(clients, "1512"))
        assertTrue(found(clients, "8512").isEmpty())
        assertTrue(found(clients, "7512").isEmpty())
    }

    @Test
    fun `a number saved without the US country code is found by a search that has it`() {
        val clients = listOf(
            client("1", "Form", "(512) 555-0141"),
            client("2", "Bare", "5125550142"),
            client("3", "Full", "+1 512 555 0143"),
            client("4", "Moscow", "+7 916 555-01-01"),
        )

        // Pasted from a message or the call log.
        assertEquals(listOf("1"), found(clients, "+15125550141"))
        assertEquals(listOf("2"), found(clients, "1-512-555-0142"))
        assertEquals(listOf("1", "2", "3"), found(clients, "+1 512 555"))
        assertEquals(listOf("1", "2", "3"), found(clients, "1 (512) 555-01"))
        // Without it, as before; saved with the code or without, a number is found alike.
        assertEquals(listOf("1", "2", "3"), found(clients, "512 555"))
        assertEquals(listOf("1", "2", "3"), found(clients, "1512"))
        // A ten-digit number is not taken for a Russian one.
        assertTrue(found(clients, "7512555").isEmpty())
        assertTrue(found(clients, "8512555").isEmpty())
        // More than ten digits is no US number without its code, as for a possible duplicate.
        assertTrue(found(listOf(client("5", "Ext", "(512) 555-0144 ext 12")), "+1 512 555").isEmpty())
        assertEquals(listOf("5"), found(listOf(client("5", "Ext", "(512) 555-0144 ext 12")), "512 555"))
    }

    @Test
    fun `every control and format character is unseen, and no letter, digit, space or mark is`() {
        val unseen = (0..0xFFFF).map(Int::toChar).filter(ClientRules::isUnseen)

        assertEquals((0..0xFFFF).map(Int::toChar).filter { it.isISOControl() || it.category == CharCategory.FORMAT }, unseen)
        assertTrue('\u00AD' in unseen && '\u200B' in unseen && '\u202A' in unseen && '\uFEFF' in unseen)
        assertTrue("Ольга Ёлкина Olga Müller 512 é\u0301".none(ClientRules::isUnseen))
    }

    @Test
    fun `a number copied with the invisible direction marks around it is searched as a number`() {
        val clients = listOf(client("1", "Form", "(512) 555-0141"), client("2", "Moscow", "+7 916 555-01-01"))

        assertEquals(listOf("1"), found(clients, "\u202A+1 512-555-0141\u202C"))
        assertEquals(listOf("2"), found(clients, "\u200E8 916 555-01-01\u200E"))
        assertEquals(listOf("1"), found(clients, "\u2066(512) 555-0141\u2069"))
        // Around a name too, and next to a space.
        assertEquals(listOf("1"), found(clients, " \u202A form\u202C "))
        assertEquals(2, found(clients, "\u200E").size)
    }

    @Test
    fun `a name is found as it reads, whatever invisible characters it or the search holds`() {
        val clients = listOf(client("1", "Olga Smith"), client("2", "Ol\u00ADga Brown"), client("3", "Анна\u200B Петрова"))

        assertEquals(listOf("1", "2"), found(clients, "olga"))
        assertEquals(listOf("1", "2"), found(clients, "Ольга"))
        assertEquals(listOf("1", "2"), found(clients, "\u202AОльга\u202C"))
        assertEquals(listOf("3"), found(clients, "анна петрова"))
        assertEquals(listOf("3"), found(clients, "Anna Petrova"))
    }

    @Test
    fun `a phone without a digit is never a duplicate`() {
        val clients = listOf(client("1", "Nick Nophone"), client("2", "Dana Dash", "-"), client("3", "Eve Ext", "ext"))

        listOf("-", "ext", "—", "n/a", "").forEach { phone ->
            assertFalse(phone, ClientRules.isDuplicatePhone(clients, editingClientId = null, phone = phone))
        }
    }

    @Test
    fun `a Russian mobile written with 8, with +7 or with neither is one number`() {
        val rita = listOf(client("1", "Rita", "+7 916 123-45-67"))

        listOf("8 916 123 45 67", "8(916)123-45-67", "916 123 45 67", "+7(916)1234567", "79161234567").forEach { phone ->
            assertTrue(phone, ClientRules.isDuplicatePhone(rita, editingClientId = null, phone = phone))
        }
        assertTrue(ClientRules.isDuplicatePhone(listOf(client("1", "Olga", "8 916 123 45 67")), null, "+7 916 123-45-67"))
        assertTrue(ClientRules.isDuplicatePhone(listOf(client("1", "Olga", "916 123 45 67")), null, "8 916 123-45-67"))
        assertTrue(ClientRules.isDuplicatePhone(listOf(client("1", "Boris", "8 903 000 11 22")), null, "+7 903 000-11-22"))

        assertFalse(ClientRules.isDuplicatePhone(rita, editingClientId = null, phone = "8 916 123 45 68"))
        assertFalse(ClientRules.isDuplicatePhone(rita, editingClientId = "1", phone = "8 916 123 45 67"))
    }

    @Test
    fun `no number but a Russian mobile is rewritten for the duplicate check`() {
        // Eleven digits that start with 8: Japan's +81, not a Russian number written with 8.
        assertFalse(ClientRules.isDuplicatePhone(listOf(client("1", "Yuki", "+81 3 1234 5678")), null, "+7 131 234 56 78"))
        // Ten digits without a country code are a number of the US or a Russian mobile, the same with its code.
        assertTrue(ClientRules.isDuplicatePhone(listOf(client("1", "Anna", "+1 512 555 0100")), null, "512 555 0100"))
        assertFalse(ClientRules.isDuplicatePhone(listOf(client("1", "Ann", "+44 512 555 0100")), null, "512 555 0100"))
        assertEquals("5125550100", ClientRules.comparablePhone("+1 (512) 555-0100"))
        assertEquals("9161234567", ClientRules.comparablePhone("8 (916) 123-45-67"))
        assertEquals("", ClientRules.comparablePhone("ext"))
    }

    @Test
    fun `a Client's row names their language only when it is not the one the app is in`() {
        val russian = client("1", "Наташа от Лены")
        val english = russian.copy(id = "2", name = "Jessica", language = Language.EN)

        assertNull(ClientRules.rowLanguage(russian, shown = Language.RU))
        assertEquals(Language.EN, ClientRules.rowLanguage(english, shown = Language.RU))
        // The app in English: now the Russian-speaking Clients are the ones it names.
        assertEquals(Language.RU, ClientRules.rowLanguage(russian, shown = Language.EN))
        assertNull(ClientRules.rowLanguage(english, shown = Language.EN))
    }

    @Test
    fun `avatar initials are the first letters of the first two words`() {
        assertEquals("АП", ClientRules.initials("анна петрова"))
        assertEquals("АП", ClientRules.initials("  Анна   Петрова Сергеевна "))
        assertEquals("Ё", ClientRules.initials("ёлкина"))
        assertEquals("E", ClientRules.initials("emily@example.com"))
        assertEquals("·", ClientRules.initials("   "))
    }

    @Test
    fun `an avatar initial is a whole character, never half of an emoji`() {
        val haircut = "💇" // 💇, two UTF-16 units
        val nails = "💅" // 💅
        val mediumSkin = "🏽" // skin tone modifier
        val family = "👩‍👩‍👧" // three people joined into one emoji
        val flag = "🇷🇺" // 🇷🇺, two regional indicators
        val heart = "❤️" // ❤️, a symbol and its emoji variation selector

        val initials = mapOf(
            "$haircut Мария" to "${haircut}М",
            "$haircut Зоя" to "${haircut}З",
            "Rita $nails" to "R$nails",
            "$haircut$nails" to haircut,
            "$haircut$mediumSkin Мария" to "$haircut${mediumSkin}М",
            "$family Ivanovs" to "${family}I",
            "$flag Rita" to "${flag}R",
            "$heart anna" to "${heart}A",
            "élodie" to "É",
        )

        initials.forEach { (name, expected) ->
            val actual = ClientRules.initials(name)

            assertEquals(name, expected, actual)
            assertTrue(name, actual.codePoints().noneMatch { it in 0xD800..0xDFFF })
        }
    }

    @Test
    fun `contact import takes the first non-blank value of each kind`() {
        val imported = ContactImport.normalize(
            DeviceContact(
                fullName = "  ",
                givenName = "Anna",
                familyName = "Petrova",
                phones = listOf(null, " ", "+1 555 0100", "+1 555 0199"),
                emails = listOf("", "anna@example.com"),
                addresses = listOf(
                    DeviceContact.PostalAddress(),
                    DeviceContact.PostalAddress(street = "1 Main St", city = "Austin", region = "TX", postcode = " ", country = "USA"),
                ),
            ),
        )

        assertEquals("Anna Petrova", imported.name)
        assertEquals("+1 555 0100", imported.phone)
        assertEquals("anna@example.com", imported.email)
        assertEquals("1 Main St, Austin, TX, USA", imported.address)
        assertTrue(imported.hasFields)
    }

    @Test
    fun `contact with nothing usable has no fields`() {
        val imported = ContactImport.normalize(DeviceContact(fullName = " ", phones = listOf("")))

        assertNull(imported.name)
        assertFalse(imported.hasFields)
    }

    @Test
    fun `a contact's name and phone are imported as one line without control characters`() {
        val imported = ContactImport.normalize(
            DeviceContact(fullName = "Kim\u000BVert Importa", phones = listOf("+1 555\n0100"), emails = listOf(" kim@example.com\n")),
        )

        assertEquals("Kim Vert Importa", imported.name)
        assertEquals("+1 555 0100", imported.phone)
        assertEquals("kim@example.com", imported.email)
        assertEquals("Zoe Ctrl", ContactImport.normalize(DeviceContact(givenName = "Zoe\u0001", familyName = "\tCtrl")).name)
        // A name of nothing but a control character is no name: the given and family names are used.
        assertEquals("Anna", ContactImport.normalize(DeviceContact(fullName = "\u0001", givenName = "Anna")).name)
    }

    @Test
    fun `a contact saved without a name gives no Client name`() {
        // Android lists such a contact under its phone number (source 20) or its email address (source 10).
        assertNull(DeviceContacts.savedName("+1 650 555 0144", source = 20))
        assertNull(DeviceContacts.savedName("nameless@example.com", source = 10))
        assertNull(DeviceContacts.savedName(null, source = 0))
        // A structured name (40), a nickname (35) and an organization (30) are what the contact is called.
        assertEquals("Anna Petrova", DeviceContacts.savedName("Anna Petrova", source = 40))
        assertEquals("Anya", DeviceContacts.savedName("Anya", source = 35))
        assertEquals("Salon Supplies", DeviceContacts.savedName("Salon Supplies", source = 30))

        val imported = ContactImport.normalize(DeviceContact(fullName = null, phones = listOf("+1 650 555 0144")))

        assertNull(imported.name)
        assertEquals("+1 650 555 0144", imported.phone)
        assertTrue(imported.hasFields)
    }

    @Test
    fun `contact import asks before it replaces what is in the form`() {
        val nameAndPhone = ImportedContact(name = "Paula Phoneonly", phone = "+1 415 555 0123")

        fun asks(existingClient: Boolean = false, name: String = "", phone: String = "", email: String = "", address: String = "") =
            ContactImport.asksFirst(ContactFields(name, phone, email, address), nameAndPhone, existingClient)

        // An existing Client is always asked about, whatever the form holds and whether its Client is loaded yet.
        assertTrue(asks(existingClient = true))
        assertTrue(asks(existingClient = true, name = "Vera Full", phone = "+7 916 123-45-67"))

        // A new Client: only when something that was entered would be replaced.
        assertFalse(asks())
        assertFalse(asks(name = "  ", phone = " "))
        assertTrue(asks(name = "Typed Name"))
        assertTrue(asks(phone = "+1 415 555 0199"))
        assertTrue(asks(name = "Paula Phoneonly", phone = "+1 415 555 0199"))
        // The contact has no email and no address, so what was typed there stays and is not asked about.
        assertFalse(asks(email = "typed@example.com", address = "77 Typed Ave"))
        // The same value again replaces nothing.
        assertFalse(asks(name = " Paula Phoneonly ", phone = "+1 415 555 0123"))
        // Text with a space at its end that the contact leaves alone is not replaced either.
        assertFalse(asks(email = " typed@example.com ", address = "77 Typed Ave\n"))
    }

    @Test
    fun `contact import copies only what the contact has`() {
        val form = ContactFields(name = "Typed Name", phone = "+1 415 555 0199", email = "typed@example.com", address = "77 Typed Ave")

        assertEquals(
            form.copy(name = "Paula Phoneonly", phone = "(415) 555-0123"),
            ContactImport.copy(form, ImportedContact(name = "Paula Phoneonly", phone = "+1 415 555 0123")).after,
        )
        assertEquals(form.copy(email = "paula@example.com"), ContactImport.copy(form, ImportedContact(email = "paula@example.com")).after)
        assertEquals(form, ContactImport.copy(form, ImportedContact()).after)
    }

    @Test
    fun `a contact's number is copied into the form as a save stores it`() {
        fun copied(phone: String) = ContactImport.copy(ContactFields(), ImportedContact(phone = phone)).after.phone

        // A US number as it is shown everywhere, however the contact has it.
        assertEquals("(512) 917-4528", copied("+1 512-917-4528"))
        assertEquals("(512) 917-4528", copied("5129174528"))
        assertEquals("(512) 917-4528", copied("+1 (512) 917 4528"))
        // Any other as the contact has it.
        assertEquals("+7 916 123-45-67", copied("+7 916 123-45-67"))
        assertEquals("+44 20 7946 0958", copied("+44 20 7946 0958"))
        assertEquals("512-917-4528 ext. 12", copied("512-917-4528 ext. 12"))
        // A number the form held and the contact does not have is left as the field holds it.
        assertEquals("5125550100", ContactImport.copy(ContactFields(phone = "5125550100"), ImportedContact(name = "Name Only")).after.phone)
    }

    @Test
    fun `a new Client's form is not asked about a number the contact has written another way`() {
        val contact = ImportedContact(name = "Paula Phoneonly", phone = "+1 415 555 0123")

        // The form shows the number as a save stores it: the contact's is the same number, so nothing is at stake.
        assertFalse(ContactImport.asksFirst(ContactFields(phone = "(415) 555-0123"), contact, existingClient = false))
        assertFalse(ContactImport.asksFirst(ContactFields(name = "Paula Phoneonly", phone = "415-555-0123"), contact, existingClient = false))
        // Another number, or the same digits that a save keeps as written, are asked about.
        assertTrue(ContactImport.asksFirst(ContactFields(phone = "(415) 555-0199"), contact, existingClient = false))
        assertTrue(ContactImport.asksFirst(ContactFields(phone = "+7 916 123-45-67"), ImportedContact(phone = "8 916 123-45-67"), existingClient = false))
        // An existing Client is asked about all the same.
        assertTrue(ContactImport.asksFirst(ContactFields(phone = "(415) 555-0123"), contact, existingClient = true))
    }

    @Test
    fun `a save says whether a contact filled the form, and which of its details are saved as it left them`() {
        val shared = ContactImport.copy(ContactFields(), ImportedContact(name = "Paula Phoneonly", phone = "+1 415 555 0123", address = "1 Main St"))

        // Nothing copied since the form was opened or last saved: typed, and no list of details at all.
        assertEquals(ClientSaveSource.FORM, ContactImport.saveSource(null, null))
        assertEquals(ClientSaveSource.FORM, ContactImport.saveSource(null, ContactOrigin.PICKED))
        assertEquals(null, ContactImport.keptFields(shared.after, null))
        assertEquals(ClientSaveSource.FORM_SHARED, ContactImport.saveSource(shared, ContactOrigin.SHARED))
        assertEquals(ClientSaveSource.FORM_PICKED, ContactImport.saveSource(shared, ContactOrigin.PICKED))

        // As the contact left them.
        assertEquals(listOf(ContactField.NAME, ContactField.PHONE, ContactField.ADDRESS), ContactImport.keptFields(shared.after, shared))
        // The address typed over, the name with a space after it, the number as a save stores it ("(415) 555-0123"):
        // only the address was changed.
        assertEquals(
            listOf(ContactField.NAME, ContactField.PHONE),
            ContactImport.keptFields(shared.after.copy(name = "Paula Phoneonly ", phone = "(415) 555-0123", address = "2 Other St"), shared),
        )
        assertEquals(listOf(ContactField.NAME), ContactImport.keptFields(shared.after.copy(phone = "+1 415 555 0199", address = ""), shared))
        // Everything changed after the import: an empty list, not none.
        assertEquals(emptyList<ContactField>(), ContactImport.keptFields(ContactFields("Typed", "", "", ""), shared))

        // A detail the contact had the same as the form held is not one it put there.
        val typed = ContactFields(name = "Vera Full", phone = "(415) 555-0123")
        val picked = ContactImport.copy(typed, ImportedContact(name = "Vera Full", phone = "+1 415 555 0123", email = "vera@example.com"))
        assertEquals(listOf(ContactField.EMAIL), ContactImport.keptFields(picked.after, picked))
    }

    @Test
    fun `a second contact import takes the place of the first one`() {
        val wrong = ImportedContact(name = "Anna Wrong", phone = "+1 415 555 0100", email = "wrong@example.com", address = "1 Wrong St")
        val right = ImportedContact(name = "Anna Right", phone = "+1 415 555 0123")

        // A new Client: the email and the address of the wrong contact do not stay with the right one.
        val first = ContactImport.copy(ContactFields(), wrong)
        assertEquals(ContactFields("Anna Wrong", "(415) 555-0100", "wrong@example.com", "1 Wrong St"), first.after)
        assertTrue(ContactImport.asksFirst(first.after, right, existingClient = false, last = first))
        val second = ContactImport.copy(first.after, right, first)
        assertEquals(ContactFields(name = "Anna Right", phone = "(415) 555-0123"), second.after)

        // The question is also asked when the contact only takes details out: this one has no name and no phone.
        val emailOnly = ImportedContact(email = "wrong@example.com")
        assertTrue(ContactImport.asksFirst(first.after, emailOnly, existingClient = false, last = first))
        assertEquals(ContactFields(email = "wrong@example.com"), ContactImport.copy(first.after, emailOnly, first).after)
        // The same contact again changes nothing and asks nothing.
        assertFalse(ContactImport.asksFirst(first.after, wrong, existingClient = false, last = first))
        assertEquals(first, ContactImport.copy(first.after, wrong, first))

        // A third import takes back the second, not the first again.
        val third = ContactImport.copy(second.after, ImportedContact(address = "3 Third Rd"), second)
        assertEquals(ContactFields(address = "3 Third Rd"), third.after)

        // What the Stylist typed is kept: text from before the first import comes back, text changed after it stays.
        val typedFirst = ContactImport.copy(ContactFields(email = "typed@example.com"), wrong)
        assertEquals("wrong@example.com", typedFirst.after.email)
        val edited = typedFirst.after.copy(address = "77 Typed Ave")
        assertEquals(
            ContactFields("Anna Right", "(415) 555-0123", "typed@example.com", "77 Typed Ave"),
            ContactImport.copy(edited, right, typedFirst).after,
        )
        // A field the Stylist emptied after the import stays empty.
        assertEquals("", ContactImport.copy(typedFirst.after.copy(email = ""), right, typedFirst).after.email)

        // An existing Client gets the saved email and address back, not those of the wrong contact.
        val saved = ContactFields("Vera Full", "+7 916 123-45-67", "vera@example.com", "ул. Садовая, 12")
        val overSaved = ContactImport.copy(saved, wrong)
        assertEquals(
            ContactFields("Anna Right", "(415) 555-0123", "vera@example.com", "ул. Садовая, 12"),
            ContactImport.copy(overSaved.after, right, overSaved).after,
        )

        // After a save there is no import to take back: what the first contact gave is the Client's own.
        assertEquals(
            ContactFields("Anna Right", "(415) 555-0123", "wrong@example.com", "1 Wrong St"),
            ContactImport.copy(first.after, right).after,
        )
    }

    @Test
    fun `a second contact import after a failed save takes the first one's details back`() {
        val wrong = ImportedContact(name = "Anna Wrong", phone = "+1 415 555 0100", address = "1 Wrong St")
        val first = ContactImport.copy(ContactFields(), wrong)

        // A save shows the number as it is stored before it is sent, and the import stays when the save fails.
        val afterFailedSave = first.after.copy(phone = PhoneFormat.saved(first.after.phone))
        assertEquals("(415) 555-0100", afterFailedSave.phone)

        // The right contact has no number: the wrong one's number goes with the rest of it, and the Stylist is asked first.
        val nameOnly = ImportedContact(name = "Anna Right")
        assertTrue(ContactImport.asksFirst(afterFailedSave, nameOnly, existingClient = false, last = first))
        val second = ContactImport.copy(afterFailedSave, nameOnly, first)
        assertEquals(ContactFields(name = "Anna Right"), second.after)
        // The save's event: only the name came from the contact now.
        assertEquals(listOf(ContactField.NAME), ContactImport.keptFields(second.after, second))
        // A third import, after another failed save, takes back the second one and nothing of the first comes back.
        val withNumber = ContactImport.copy(afterFailedSave, ImportedContact(name = "Anna Right", phone = "+1 415 555 0123"), first)
        val withNumberAfterFailedSave = withNumber.after.copy(phone = PhoneFormat.saved(withNumber.after.phone))
        assertEquals("(415) 555-0123", withNumberAfterFailedSave.phone)
        val third = ContactImport.copy(withNumberAfterFailedSave, ImportedContact(email = "third@example.com"), withNumber)
        assertEquals(ContactFields(email = "third@example.com"), third.after)

        // A contact under the same name with no number: asked, as the number would go.
        val sameNameNoNumber = ImportedContact(name = "Anna Wrong")
        assertTrue(ContactImport.asksFirst(afterFailedSave, sameNameNoNumber, existingClient = false, last = first))
        assertEquals(ContactFields(name = "Anna Wrong"), ContactImport.copy(afterFailedSave, sameNameNoNumber, first).after)

        // The same for a name and an address the Stylist only gave a space more.
        val spaced = afterFailedSave.copy(name = "Anna Wrong ", address = " 1 Wrong St")
        assertEquals(ContactFields(phone = "(415) 555-0123"), ContactImport.copy(spaced, ImportedContact(phone = "+1 415 555 0123"), first).after)

        // Another number typed over it is the Stylist's own and stays.
        val retyped = afterFailedSave.copy(phone = "(415) 555-0199")
        assertEquals("(415) 555-0199", ContactImport.copy(retyped, nameOnly, first).after.phone)
        // An existing Client gets the saved number back.
        val saved = ContactFields(name = "Vera Full", phone = "(415) 555-0177")
        val overSaved = ContactImport.copy(saved, wrong)
        val overSavedAfterFailedSave = overSaved.after.copy(phone = PhoneFormat.saved(overSaved.after.phone))
        assertEquals(
            ContactFields(name = "Anna Right", phone = "(415) 555-0177"),
            ContactImport.copy(overSavedAfterFailedSave, nameOnly, overSaved).after,
        )

        // A number the import did not change stays as the field shows it.
        val typedFirst = ContactImport.copy(ContactFields(phone = "4155550111"), ImportedContact(name = "Anna Wrong"))
        assertEquals("(415) 555-0111", ContactImport.copy(typedFirst.after.copy(phone = "(415) 555-0111"), nameOnly, typedFirst).after.phone)
    }

    @Test
    fun `one-line text is cleaned the way the server cleans it`() {
        assertEquals("Paste Test second line", OneLine.clean("Paste Test\nsecond line"))
        assertEquals("ZoeCtrl", OneLine.clean("Zoe\u0001Ctrl"))
        assertEquals("Kim Vert", OneLine.clean("Kim\u000BVert"))
        assertEquals("a b", OneLine.clean("a \n \r\n b"))
        assertEquals("a b c", OneLine.clean("\ta b\u0085 c\r\n"))
        assertEquals("Anna Petrova", OneLine.clean("  Anna Petrova ﻿"))
        assertEquals("Anna  Petrova", OneLine.clean("Anna  Petrova"))
        assertEquals("", OneLine.clean("\u0001"))
        assertEquals("", OneLine.clean(" \n\t "))
        assertEquals("", OneLine.clean(""))
        // A zero-width joiner inside a name is kept: emoji and some scripts need it.
        assertEquals("a‍b", OneLine.clean("a‍b"))
    }

    @Test
    fun `an address typed on several lines is shown on one`() {
        assertEquals("742 Evergreen Terrace, Austin, TX", OneLine.address("742 Evergreen Terrace, Austin, TX"))
        assertEquals("742 Evergreen Terrace, Apt 5", OneLine.address("742 Evergreen Terrace\nApt 5"))
        // Blank lines and spaces at the ends of lines go, so a card's second line is never empty.
        assertEquals("742 Evergreen Terrace, Apt 5", OneLine.address(" 742 Evergreen Terrace \r\n\n  \nApt 5\n"))
        // A line that ends with a comma gets no second one.
        assertEquals("ул. Ленина, д. 5, кв. 12", OneLine.address("ул. Ленина, д. 5,\nкв. 12"))
        assertEquals("", OneLine.address(" \n "))
        assertEquals("", OneLine.address(""))
    }

    @Test
    fun `a one-line field keeps what is typed and takes pasted text as one line`() {
        // Typing: nothing is touched, so a space can be typed before the next word.
        listOf("", "Anna", "Anna ", "  Anna  Petrova ", "Жан-Поль д’Арк", "👩🏽‍🦰 Zoë").forEach { assertEquals(it, it, OneLine.typed(it)) }

        assertEquals("Paste Test second line", OneLine.typed("Paste Test\nsecond line"))
        assertEquals("Paste Test second line", OneLine.typed("Paste Test \r\n\n  second line"))
        assertEquals("ZoeCtrl", OneLine.typed("Zoe\u0001Ctrl"))
        assertEquals("Anna Petrova ", OneLine.typed("Anna\tPetrova "))
        assertEquals("Anna", OneLine.typed("Anna\n"))
        assertEquals("", OneLine.typed("\n"))

        // What the field holds is saved as the server would save the pasted text.
        listOf("Paste Test\nsecond line", " a \u0001\n b ", "\u0001\nb", "a\n \u0001 \nb", "x\u007F\u009Fy ").forEach {
            assertEquals(OneLine.clean(it), OneLine.typed(it).trim())
        }
    }

    @Test
    fun `a field takes no more text than the server does`() {
        // L82: typed at the end of a full field, nothing more is taken.
        assertEquals("abcde", TextLimits.typed("abcdef", 5, before = "abcde"))
        assertEquals("abcd", TextLimits.typed("abcd", 5, before = "abc"))
        assertEquals("abcde", TextLimits.typed("abcde", 5, before = "abcd"))
        // A paste is taken as far as there is room, and what was in the field around it stays whole.
        assertEquals("abXYc", TextLimits.typed("abXYZWc", 5, before = "abc"))
        assertEquals("XYabc", TextLimits.typed("XYZabc", 5, before = "abc"))
        assertEquals("abcXY", TextLimits.typed("abcXYZ", 5, before = "abc"))
        assertEquals("12345", TextLimits.typed("1234567890", 5, before = ""))
        // Pasted over a selection: the selection is gone, and what replaces it fits.
        assertEquals("aXYZe", TextLimits.typed("aXYZWVe", 5, before = "abcde"))
        // A megabyte pasted into a name is a name of a hundred characters.
        assertEquals(TextLimits.NAME, TextLimits.typed("x".repeat(1_000_000), TextLimits.NAME, before = "").length)
        // An emoji is two code units: it is taken whole or not at all.
        assertEquals("abcd", TextLimits.typed("abcd😀", 5, before = "abcd"))
        assertEquals("abc😀", TextLimits.typed("abc😀😀", 5, before = "abc"))
        assertEquals("a😀bc", TextLimits.typed("a😀😀bc", 5, before = "a😀bc"))
    }

    @Test
    fun `text that is longer than the limit already can be shortened and never grows`() {
        // Saved before there was a limit, or copied from a contact: the field did not take it, so it does not cut it.
        val long = "abcdefghij"

        assertEquals("abcdefghi", TextLimits.typed("abcdefghi", 5, before = long))
        assertEquals("bcdefghij", TextLimits.typed("bcdefghij", 5, before = long))
        assertEquals("abcghij", TextLimits.typed("abcghij", 5, before = long))
        assertEquals(long, TextLimits.typed(long, 5, before = long))
        // Nothing is added to it, wherever it is typed, and none of it is lost for the try.
        assertEquals(long, TextLimits.typed(long + "k", 5, before = long))
        assertEquals(long, TextLimits.typed("abcXdefghij", 5, before = long))
        assertEquals(long, TextLimits.typed("X$long", 5, before = long))
    }

    @Test
    fun `the limits are the server's`() {
        // packages/api/src/input.ts, textLimits. The server refuses a longer text, it never cuts one.
        assertEquals(
            listOf(100, 40, 254, 300, 5000, 2000, 200),
            listOf(TextLimits.NAME, TextLimits.PHONE, TextLimits.EMAIL, TextLimits.ADDRESS, TextLimits.NOTE, TextLimits.FORMULA, TextLimits.PLACEMENT),
        )
    }

    @Test
    fun `a timezone the device does not know is none, and times are then in the device's own`() {
        // L65: a Stylist saved before the server checked timezones can hold any text.
        assertNull(zoneOrNull("Mars/Phobos"))
        assertNull(zoneOrNull(""))
        assertNull(zoneOrNull("  "))
        assertNull(zoneOrNull(null))
        assertEquals(ZoneId.of("Europe/Moscow"), zoneOrNull("Europe/Moscow"))
        assertEquals(ZoneId.of("Europe/Moscow"), zoneOrNull(" Europe/Moscow "))
        assertEquals(ZoneId.of("UTC"), zoneOrNull("UTC"))

        assertEquals(ZoneId.systemDefault(), zoneOrSystem("Mars/Phobos"))
        assertEquals(ZoneId.systemDefault(), zoneOrSystem(null))
        assertEquals(ZoneId.of("Asia/Tokyo"), zoneOrSystem("Asia/Tokyo"))
    }

    @Test
    fun `a name needs a character that can be seen`() {
        listOf("", " ", "\u0001", "​", "  ", "﻿", "󠀁").forEach { assertFalse(OneLine.hasVisibleCharacter(it)) }
        listOf("A", " я ", "😀", "​x", "-").forEach { assertTrue(it, OneLine.hasVisibleCharacter(it)) }
    }

    @Test
    fun `an email is empty or one address with a domain`() {
        listOf("", "  ", "name@example.com", " name@example.com ", "first.last+tag@mail.example.co.uk", "анна@почта.рф", "a@b.c").forEach {
            assertTrue(it, ClientRules.isEmail(it))
        }
        listOf(
            "not an email@@", "plainaddress", "name@", "@example.com", "name@example", "name@.com", "name@example.",
            "name@example..com", "na me@example.com", "name@exa mple.com", "a@b@example.com", "name@example.com, other@example.com",
        ).forEach {
            assertFalse(it, ClientRules.isEmail(it))
        }
    }

    @Test
    fun `a Client whose saved name holds a control character is found by the name as it reads`() {
        val clients = listOf(client("1", "Zoe\u0001Ctrl"), client("2", "Vera\tTab"), client("3", "Anna Petrova"))

        assertEquals(listOf("1"), found(clients, "zoectrl"))
        assertEquals(listOf("2"), found(clients, "veratab"))
        assertEquals(listOf("1"), found(clients, "zoe"))
        assertEquals(listOf("3"), found(clients, "anna p"))
    }

    @Test
    fun `reminder recipient keeps only digits and the plus sign`() {
        assertEquals("+15125550100", ClientReminder.recipient(" +1 (512) 555-0100 "))
        assertEquals("5550100", ClientReminder.recipient("555-0100 (mobile)"))
    }

    @Test
    fun `a phone with no digit to dial is no phone for a reminder`() {
        // Each of these used to open the SMS app with an empty recipient.
        for (phone in listOf("", "   ", "-", "n/a", "abc-CALL-me", "+", "+ ()")) {
            assertNull(phone, ClientReminder.recipient(phone))
        }
    }

    @Test
    fun `a reminder is offered only for a scheduled Appointment`() {
        fun offered(status: AppointmentStatus) = ClientReminder.isOffered(
            Appointment(id = "a", primaryClientId = "c", primaryClientName = "Rita", startsAt = "2026-10-09T09:00:00.000Z", status = status, locationType = LocationType.IN_SALON),
            now = Instant.parse("2026-10-08T12:00:00Z"),
        )

        // Its text says "your appointment is scheduled for", which no other status makes true.
        assertEquals(listOf(AppointmentStatus.SCHEDULED), AppointmentStatus.entries.filter(::offered))
    }

    @Test
    fun `a reminder is offered only until the Appointment starts`() {
        val appointment = Appointment(
            id = "a",
            primaryClientId = "c",
            primaryClientName = "Rita",
            startsAt = "2026-10-09T09:00:00.000Z",
            status = AppointmentStatus.SCHEDULED,
            locationType = LocationType.IN_SALON,
        )
        val start = Instant.parse(appointment.startsAt)

        assertTrue(ClientReminder.isOffered(appointment, start.minusSeconds(60)))
        assertFalse(ClientReminder.isOffered(appointment, start))
        // Started a minute ago, and still Scheduled until the Stylist marks an outcome: too late to remind.
        assertFalse(ClientReminder.isOffered(appointment, start.plusSeconds(60)))
    }

    @Test
    fun `anything that is not English falls back to Russian`() {
        assertEquals(Language.EN, normalizeLanguage("en-US"))
        assertEquals(Language.RU, normalizeLanguage("ru-RU"))
        assertEquals(Language.RU, normalizeLanguage("de-DE"))
        assertEquals(Language.RU, normalizeLanguage(null))
    }

    @Test
    fun `only a Russian locale is shown in Russian, whatever the fallback would choose`() {
        assertEquals(Language.RU, stringsLanguage("ru"))
        assertEquals(Language.RU, stringsLanguage("ru-KZ"))
        assertEquals(Language.EN, stringsLanguage("en-GB"))
        // No German strings: Android shows the default set, which is English.
        assertEquals(Language.EN, stringsLanguage("de-DE"))
        assertEquals(Language.EN, stringsLanguage(null))
    }

    @Test
    fun `base url accepts the web origin or the full tRPC url`() {
        assertEquals("http://10.0.2.2:3000", AppConfig.normalizeBaseUrl("http://10.0.2.2:3000/api/trpc/"))
        assertEquals("https://hcm.example.com", AppConfig.normalizeBaseUrl(" https://hcm.example.com/ "))
    }

    @Test
    fun `times are shown and built in the stylist timezone`() {
        val format = TimeFormat(Locale.US, ZoneId.of("America/Chicago"))
        val appointment = Appointment(
            id = "a",
            primaryClientId = "c",
            primaryClientName = "Anna",
            startsAt = "2026-06-13T19:00:00.000Z",
            endsAt = "2026-06-13T20:30:00.000Z",
            status = AppointmentStatus.SCHEDULED,
            locationType = LocationType.IN_SALON,
        )

        assertEquals(LocalDate.of(2026, 6, 13), format.zoned(appointment.startsAt).toLocalDate())
        assertEquals(14, format.zoned(appointment.startsAt).hour)
        assertEquals(Instant.parse("2026-06-13T19:00:00Z"), format.toInstant(LocalDate.of(2026, 6, 13), LocalTime.of(14, 0)))

        val (start, end) = format.dayRange(LocalDate.of(2026, 6, 13))
        assertEquals(Instant.parse("2026-06-13T05:00:00Z"), start)
        assertEquals(Instant.parse("2026-06-14T05:00:00Z"), end)
    }

    @Test
    fun `a month runs from the start of its 1st to the end of its last day in the Stylist's timezone`() {
        val format = TimeFormat(Locale.US, ZoneId.of("America/Chicago"))

        // October ends at midnight of 1 November, still daylight time there (the clocks go back at 2:00).
        val (octoberStart, octoberEnd) = format.monthRange(YearMonth.of(2026, 10))
        assertEquals(Instant.parse("2026-10-01T05:00:00Z"), octoberStart)
        assertEquals(Instant.parse("2026-11-01T05:00:00Z"), octoberEnd)
        // 10 p.m. on 31 October in Austin is 1 November in UTC, and it is in October's range.
        assertTrue(Instant.parse("2026-11-01T03:00:00Z").let { it >= octoberStart && it < octoberEnd })

        val (novemberStart, novemberEnd) = format.monthRange(YearMonth.of(2026, 11))
        assertEquals(octoberEnd, novemberStart)
        assertEquals(Instant.parse("2026-12-01T06:00:00Z"), novemberEnd)
    }

    @Test
    fun `dates and clock follow the app language`() {
        val day = LocalDate.of(2026, 10, 8)
        val english = TimeFormat(Locale.US, ZoneId.of("UTC"))
        val russian = TimeFormat(Locale.forLanguageTag("ru-RU"), ZoneId.of("UTC"))

        assertEquals("Thursday, October 8", english.longDay(day))
        assertEquals("Четверг, 8 октября", russian.longDay(day))
        assertTrue(english.uses12HourClock)
        assertFalse(russian.uses12HourClock)
        assertEquals("14:00", russian.time(LocalTime.of(14, 0)))
    }

    @Test
    fun `an overlapping Appointment is named by its times, with its date when it starts on another day`() {
        val format = TimeFormat(Locale.US, ZoneId.of("UTC"), thisYear = 2026, uses24HourClock = true)
        fun appointment(startsAt: String, endsAt: String?) = Appointment(
            id = "a",
            primaryClientId = "c",
            primaryClientName = "Carol Other",
            startsAt = startsAt,
            endsAt = endsAt,
            status = AppointmentStatus.SCHEDULED,
            locationType = LocationType.IN_SALON,
        )
        val day = LocalDate.of(2026, 10, 9)

        assertEquals("09:00 – 10:00", format.timeRangeSeenFrom(day, appointment("2026-10-09T09:00:00.000Z", "2026-10-09T10:00:00.000Z")))
        assertEquals("09:00", format.timeRangeSeenFrom(day, appointment("2026-10-09T09:00:00.000Z", endsAt = null)))
        // Started the evening before and still running after midnight: without its date it would read as an Appointment of this day.
        assertEquals("Oct 8, 23:30 – 00:30", format.timeRangeSeenFrom(day, appointment("2026-10-08T23:30:00.000Z", "2026-10-09T00:30:00.000Z")))
    }

    @Test
    fun `times follow the device's 12 or 24-hour setting, whatever the app language`() {
        val utc = ZoneId.of("UTC")
        val afternoon = LocalTime.of(14, 0)
        val appointment = Appointment(
            id = "a",
            primaryClientId = "c",
            primaryClientName = "Anna",
            startsAt = "2026-06-13T14:00:00.000Z",
            endsAt = "2026-06-13T15:30:00.000Z",
            status = AppointmentStatus.SCHEDULED,
            locationType = LocationType.IN_SALON,
        )
        // Which space stands before AM/PM depends on the platform's locale data.
        fun TimeFormat.plain(time: LocalTime) = time(time).replace(Regex("\\p{Zs}"), " ")

        // English on a device set to 24 hours: no AM/PM anywhere, and the time picker has none either.
        val english24 = TimeFormat(Locale.US, utc, uses24HourClock = true)
        assertFalse(english24.uses12HourClock)
        assertEquals("14:00", english24.time(afternoon))
        assertEquals("09:05", english24.time(LocalTime.of(9, 5)))
        assertEquals("14:00", english24.time(appointment.startsAt))
        assertEquals("14:00 – 15:30", english24.timeRange(appointment))

        // Russian on a device set to 12 hours.
        val russian12 = TimeFormat(Locale.forLanguageTag("ru-RU"), utc, uses24HourClock = false)
        assertTrue(russian12.uses12HourClock)
        assertEquals("2:00 PM", russian12.plain(afternoon))
        assertEquals("9:05 AM", russian12.plain(LocalTime.of(9, 5)))

        // The setting that agrees with the language changes nothing.
        val english12 = TimeFormat(Locale.US, utc, uses24HourClock = false)
        assertTrue(english12.uses12HourClock)
        assertEquals("2:00 PM", english12.plain(afternoon))
        assertEquals(TimeFormat(Locale.US, utc).time(afternoon), english12.time(afternoon))
        assertEquals("14:00", TimeFormat(Locale.forLanguageTag("ru-RU"), utc, uses24HourClock = true).time(afternoon))
    }

    @Test
    fun `a day of another year is shown with its year`() {
        val utc = ZoneId.of("UTC")
        val english = TimeFormat(Locale.US, utc, thisYear = 2026)
        val russian = TimeFormat(Locale.forLanguageTag("ru-RU"), utc, thisYear = 2026)
        val thisYear = LocalDate.of(2026, 10, 8)
        val lastYear = LocalDate.of(2025, 1, 10)
        val nextYear = LocalDate.of(2027, 10, 9)
        fun String.plain() = replace(Regex("\\p{Zs}"), " ")

        // The New Appointment date field and the Calendar's day label.
        assertEquals("Thursday, October 8", english.longDay(thisYear))
        assertEquals("Friday, January 10, 2025", english.longDay(lastYear))
        // The same day and month as today, in the wrong year: only the year tells.
        assertEquals("Saturday, October 9, 2027", english.longDay(nextYear))
        assertEquals("Четверг, 8 октября", russian.longDay(thisYear))
        assertEquals("Пятница, 10 января 2025 г.", russian.longDay(lastYear).plain())

        // The date over an Appointment card that needs an outcome.
        assertEquals("Oct 8", english.shortDate(thisYear))
        assertEquals("Jan 10, 2025", english.shortDate(lastYear))
        assertEquals("Oct 9, 2027", english.shortDate(nextYear))
        assertFalse(russian.shortDate(thisYear).contains("2026"))
        assertTrue(russian.shortDate(lastYear), russian.shortDate(lastYear).matches(Regex("10 янв\\.? 2025")))

        // A format that was not told the year shows none.
        assertEquals("Friday, January 10", TimeFormat(Locale.US, utc).longDay(lastYear))
        assertEquals("Friday, January 10", TimeFormat(Locale.US, utc).dayTitle(lastYear))
        assertEquals("Jan 10", TimeFormat(Locale.US, utc).shortDate(lastYear))
    }

    @Test
    fun `a moment with its date names the date also on today's, and the year only in another year`() {
        val chicago = ZoneId.of("America/Chicago")
        val english = TimeFormat(Locale.US, chicago, thisYear = 2026, uses24HourClock = false)
        val russian = TimeFormat(Locale.forLanguageTag("ru"), chicago, thisYear = 2026, uses24HourClock = true)
        fun String.plain() = replace(Regex("\\p{Zs}"), " ")

        // 15:00 in Chicago on December 12, 2026, whatever the day today is.
        assertEquals("Dec 12, 3:00 PM", english.dateAndTime("2026-12-12T21:00:00.000Z").plain())
        assertTrue(russian.dateAndTime("2026-12-12T21:00:00.000Z"), russian.dateAndTime("2026-12-12T21:00:00.000Z").plain().matches(Regex("12 дек\\.?, 15:00")))
        assertEquals("Jan 16, 2027, 3:00 PM", english.dateAndTime("2027-01-16T21:00:00.000Z").plain())
        assertTrue(russian.dateAndTime("2027-01-16T21:00:00.000Z"), russian.dateAndTime("2027-01-16T21:00:00.000Z").plain().matches(Regex("16 янв\\.? 2027, 15:00")))
        // The date and the year are the Stylist's: 9:00 PM on December 31 in Chicago is already January 1, 2027 in UTC.
        assertEquals("Dec 31, 9:00 PM", english.dateAndTime("2027-01-01T03:00:00.000Z").plain())
    }

    @Test
    fun `the Appointment title of a day of another year keeps its year on one line`() {
        val utc = ZoneId.of("UTC")
        val english = TimeFormat(Locale.US, utc, thisYear = 2026)
        val russian = TimeFormat(Locale.forLanguageTag("ru-RU"), utc, thisYear = 2026)

        // A day of this year is titled as before.
        assertEquals("Thursday, October 8", english.dayTitle(LocalDate.of(2026, 10, 8)))
        assertEquals("Четверг, 8 октября", russian.dayTitle(LocalDate.of(2026, 10, 8)))

        assertEquals("Fri, Jan 10, 2025", english.dayTitle(LocalDate.of(2025, 1, 10)))
        assertEquals("Sat, Oct 9, 2027", english.dayTitle(LocalDate.of(2027, 10, 9)))
        // In full these are longer than the line and their year was cut: "Tuesday, September 30, 2025", "Понедельник, 22 декабря 2025 г.".
        assertEquals("Tue, Sep 30, 2025", english.dayTitle(LocalDate.of(2025, 9, 30)))
        assertTrue(russian.dayTitle(LocalDate.of(2025, 12, 22)), russian.dayTitle(LocalDate.of(2025, 12, 22)).matches(Regex("Пн, 22 дек\\.? 2025")))
        assertTrue(russian.dayTitle(LocalDate.of(2025, 9, 28)), russian.dayTitle(LocalDate.of(2025, 9, 28)).matches(Regex("Вс, 28 сент\\.? 2025")))

        // Whatever the day, the title of another year ends with the year and is shorter than every title of this year that fills the line.
        for (format in listOf(english, russian)) {
            for (year in listOf(2025, 2027)) {
                for (date in (0L until 365).map { LocalDate.of(year, 1, 1).plusDays(it) }) {
                    val title = format.dayTitle(date)

                    assertTrue(title, title.endsWith(" $year"))
                    // "Wed, Sep 30, 2025" and "Ср, 30 сент. 2025"; the longest of this year, "Понедельник, 30 сентября", has 24.
                    assertTrue(title, title.length <= 17)
                }
            }
        }
    }

    @Test
    fun `a time the clocks skip when they go forward is no instant`() {
        val berlin = TimeFormat(Locale.US, ZoneId.of("Europe/Berlin"))
        val springForward = LocalDate.of(2027, 3, 28)

        // 2:00 to 2:59 does not exist that night; it used to be moved an hour later without a word.
        assertNull(berlin.toInstant(springForward, LocalTime.of(2, 0)))
        assertNull(berlin.toInstant(springForward, LocalTime.of(2, 30)))
        assertNull(berlin.toInstant(springForward, LocalTime.of(2, 59)))
        assertEquals(Instant.parse("2027-03-28T00:59:00Z"), berlin.toInstant(springForward, LocalTime.of(1, 59)))
        assertEquals(Instant.parse("2027-03-28T01:00:00Z"), berlin.toInstant(springForward, LocalTime.of(3, 0)))
        assertNull(TimeFormat(Locale.US, ZoneId.of("America/New_York")).toInstant(LocalDate.of(2027, 3, 14), LocalTime.of(2, 30)))

        // The same time on any other day, and the hour that comes twice when the clocks go back, are times like any other.
        assertEquals(Instant.parse("2027-03-27T01:30:00Z"), berlin.toInstant(springForward.minusDays(1), LocalTime.of(2, 30)))
        assertEquals(Instant.parse("2027-10-31T00:30:00Z"), berlin.toInstant(LocalDate.of(2027, 10, 31), LocalTime.of(2, 30)))
        // A timezone without daylight saving skips nothing.
        assertEquals(Instant.parse("2027-03-28T02:30:00Z"), TimeFormat(Locale.US, ZoneId.of("UTC")).toInstant(springForward, LocalTime.of(2, 30)))
    }

    // --- date picker ---

    @Test
    fun `a day in the date picker is named in full, in the app language`() {
        val day = LocalDate.of(2026, 10, 8)

        assertEquals("Thursday, October 8, 2026", TimeFormat(Locale.US, ZoneId.of("UTC")).fullDate(day))
        // Which no-break space keeps the year and its "г." together depends on the platform's locale data.
        assertEquals(
            "Четверг, 8 октября 2026 г.",
            TimeFormat(Locale.forLanguageTag("ru-RU"), ZoneId.of("UTC")).fullDate(day).replace(Regex("\\p{Zs}"), " "),
        )
    }

    @Test
    fun `the week starts on Sunday in US English and on Monday in Russian`() {
        assertEquals(DayOfWeek.SUNDAY, TimeFormat(Locale.US, ZoneId.of("UTC")).firstDayOfWeek)
        assertEquals(DayOfWeek.MONDAY, TimeFormat(Locale.forLanguageTag("ru-RU"), ZoneId.of("UTC")).firstDayOfWeek)
    }

    @Test
    fun `a month is laid out in whole weeks from the first day of the week`() {
        // 1 October 2026 is a Thursday.
        val sundayFirst = weeksOf(YearMonth.of(2026, 10), DayOfWeek.SUNDAY)
        val mondayFirst = weeksOf(YearMonth.of(2026, 10), DayOfWeek.MONDAY)

        assertEquals(listOf(null, null, null, null, 1, 2, 3), sundayFirst.first().map { it?.dayOfMonth })
        assertEquals(listOf(25, 26, 27, 28, 29, 30, 31), sundayFirst.last().map { it?.dayOfMonth })
        assertEquals(listOf(null, null, null, 1, 2, 3, 4), mondayFirst.first().map { it?.dayOfMonth })
        assertEquals(listOf(26, 27, 28, 29, 30, 31, null), mondayFirst.last().map { it?.dayOfMonth })
        assertEquals(5, mondayFirst.size)
        assertEquals((1..31).map { LocalDate.of(2026, 10, it) }, mondayFirst.flatten().filterNotNull())
    }

    @Test
    fun `a month takes between four and six weeks`() {
        // February 2026 starts on a Sunday, August 2026 on a Saturday.
        val shortest = weeksOf(YearMonth.of(2026, 2), DayOfWeek.SUNDAY)
        val longest = weeksOf(YearMonth.of(2026, 8), DayOfWeek.MONDAY)

        assertEquals(4, shortest.size)
        assertTrue(shortest.flatten().none { it == null })
        assertEquals(6, longest.size)
        assertEquals(listOf(null, null, null, null, null, 1, 2), longest.first().map { it?.dayOfMonth })
        assertEquals(listOf(31, null, null, null, null, null, null), longest.last().map { it?.dayOfMonth })
        assertTrue(longest.all { it.size == 7 })
    }

    @Test
    fun `a form takes in a record that was saved elsewhere without losing what was changed in it`() {
        // A15: the form was filled with phone 5550141 and 'old note'. The Stylist added to the note,
        // and another device saved a new phone. The phone was not touched here: it is the saved one now.
        assertEquals("5550999", ChangedElsewhere.field(loaded = "5550141", typed = "5550141", now = "5550999"))
        // The note was changed here: it stays as typed, whatever was saved since.
        assertEquals("old note app-note", ChangedElsewhere.field(loaded = "old note", typed = "old note app-note", now = "old note"))
        assertEquals("old note app-note", ChangedElsewhere.field(loaded = "old note", typed = "old note app-note", now = "their note"))
        // Emptied here is changed here.
        assertEquals("", ChangedElsewhere.field(loaded = "old note", typed = "", now = "their note"))
        // Spaces around a text are not a change: a save does not send them.
        assertEquals("9 Other Road", ChangedElsewhere.field(loaded = "12 Salon Street", typed = " 12 Salon Street ", now = "9 Other Road"))
        // After the Stylist's own save the record is what was typed, and the field is not touched.
        assertEquals("12 Salon StreetX ", ChangedElsewhere.field(loaded = "12 Salon Street", typed = "12 Salon StreetX ", now = "12 Salon StreetX"))
        assertEquals("9 Other Road", ChangedElsewhere.field(loaded = "12 Salon StreetX", typed = "12 Salon StreetX ", now = "9 Other Road"))
        // Nothing saved elsewhere: nothing moves.
        assertEquals("UTC", ChangedElsewhere.field(loaded = "UTC", typed = "UTC", now = "UTC"))
        assertEquals("Asia/Tokyo", ChangedElsewhere.field(loaded = "UTC", typed = "Asia/Tokyo", now = "UTC"))
    }

    @Test
    fun `a field changed both in the form and elsewhere is one the Stylist is told about`() {
        // A15: the Stylist typed a new phone, and another device saved a different one. The form keeps
        // what was typed, and the next save replaces a number the Stylist never saw.
        assertEquals("5550222", ChangedElsewhere.field(loaded = "5550141", typed = "5550222", now = "5550999"))
        assertTrue(ChangedElsewhere.collides(loaded = "5550141", typed = "5550222", now = "5550999"))
        // Emptied here and changed there.
        assertTrue(ChangedElsewhere.collides(loaded = "old note", typed = "", now = "their note"))
        // L67: the same for a setting.
        assertTrue(ChangedElsewhere.collides(loaded = "UTC", typed = "Asia/Tokyo", now = "Europe/Moscow"))

        // Changed on one side only: the form shows the one value there is to show.
        assertFalse(ChangedElsewhere.collides(loaded = "5550141", typed = "5550141", now = "5550999"))
        assertFalse(ChangedElsewhere.collides(loaded = "old note", typed = "old note app-note", now = "old note"))
        // Both changed it to the same.
        assertFalse(ChangedElsewhere.collides(loaded = "5550141", typed = "5550999", now = "5550999"))
        // Spaces around a text are not a change, on either side.
        assertFalse(ChangedElsewhere.collides(loaded = "12 Salon Street", typed = " 12 Salon Street ", now = "9 Other Road"))
        assertFalse(ChangedElsewhere.collides(loaded = "12 Salon Street", typed = "9 Other Road ", now = "9 Other Road"))
        assertFalse(ChangedElsewhere.collides(loaded = "UTC", typed = "UTC", now = "UTC"))
    }

    @Test
    fun `what the form itself saved does not count as changed elsewhere`() {
        // The form sent 'Salon St 1' and the Stylist typed on before the reply came, or the reply never came
        // and the record was loaded again: what is saved now is this form's own.
        assertFalse(ChangedElsewhere.collides(loaded = "Salon St", typed = "Salon St 12", now = "Salon St 1", sent = "Salon St 1 "))
        // Something else was saved after all: another device's.
        assertTrue(ChangedElsewhere.collides(loaded = "Salon St", typed = "Salon St 12", now = "9 Other Road", sent = "Salon St 1"))
        // Nothing was sent yet.
        assertTrue(ChangedElsewhere.collides(loaded = "Salon St", typed = "Salon St 12", now = "Salon St 1", sent = null))
    }
}
