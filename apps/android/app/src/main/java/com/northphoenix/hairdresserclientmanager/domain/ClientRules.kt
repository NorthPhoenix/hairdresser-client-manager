package com.northphoenix.hairdresserclientmanager.domain

import com.northphoenix.hairdresserclientmanager.data.ClientProfile
import com.northphoenix.hairdresserclientmanager.data.Language
import java.text.BreakIterator
import java.text.Normalizer

object ClientRules {
    fun searchablePhone(phone: String): String = phone.filter(Char::isDigit)

    /**
     * The number a phone is compared by: its ten digits for a number written with or without its country code,
     * a US one ("+1 512 ...", "(512) ...") or a Russian mobile ("+7 916 ...", "8 916 ..." or "916 ..."), and
     * all its digits for any other number, which is not rewritten. Eleven digits that start with 8 and another
     * digit than 9 are a full number of some other country, not a Russian one written with 8.
     */
    fun comparablePhone(phone: String): String {
        val digits = searchablePhone(phone)

        return when {
            digits.length == 11 && digits[0] == '1' -> digits.drop(1)
            else -> russianMobile(digits) ?: digits
        }
    }

    /**
     * The other Clients who may be the same person as [client]: their phone numbers are one number by
     * [comparablePhone]. A Client the Stylist has said is someone else ([ClientProfile.distinctFromIds], on
     * either side) is not one, and neither is anyone for a Client without a number. In the order of [clients].
     */
    fun possibleDuplicates(client: ClientProfile, clients: List<ClientProfile>): List<ClientProfile> =
        possibleDuplicates(client.id, client.distinctFromIds, client.phone, clients)

    /** As above, for the Client [clientId] (null for one not saved yet) with the number [phone]. */
    private fun possibleDuplicates(clientId: String?, distinctFromIds: List<String>?, phone: String, clients: List<ClientProfile>): List<ClientProfile> {
        val number = comparablePhone(phone)

        if (number.isEmpty()) {
            return emptyList()
        }

        return clients.filter { other ->
            other.id != clientId &&
                comparablePhone(other.phone) == number &&
                other.id !in distinctFromIds.orEmpty() &&
                (clientId == null || clientId !in other.distinctFromIds.orEmpty())
        }
    }

    /** The ids of the Clients in [clients] who have a possible duplicate among them (see [possibleDuplicates]). */
    fun withPossibleDuplicates(clients: List<ClientProfile>): Set<String> =
        clients
            .groupBy { comparablePhone(it.phone) }
            .filterKeys { it.isNotEmpty() }
            .values
            .filter { it.size > 1 }
            .flatMap { group -> group.filter { possibleDuplicates(it, group).isNotEmpty() } }
            .map { it.id }
            .toSet()

    /**
     * Matches by name or by phone. Upper and lower case are the same, and so are "ё" and "е".
     * A name in the other alphabet is also found by its spelling ([NameSpelling.Search]): «Ольга»
     * finds "Olga Smith", and "Olga" finds «Ольга Иванова».
     * Only a search that is itself a phone number is matched through its digits, with or without the
     * number's country code ([phoneForms]); any other search has to be found as typed in the phone.
     */
    fun filter(clients: List<ClientProfile>, search: String): List<ClientProfile> {
        val query = searchFold(search).trim()

        if (query.isEmpty()) {
            return clients
        }

        val phoneQuery = if (isPhoneLike(query)) searchablePhone(query) else ""
        val otherAlphabet = NameSpelling.Search(query)

        return clients.filter { client ->
            searchFold(client.name).contains(query) ||
                otherAlphabet.finds(client.name) ||
                (phoneQuery.isNotEmpty() && phoneForms(client.phone).any { it.contains(phoneQuery) }) ||
                searchFold(client.phone).contains(query)
        }
    }

    /**
     * True when saving [phone] for the Client [editingClientId] (null for a new one) would make them a
     * possible duplicate of another Client, by the rule of [possibleDuplicates]: another Client uses this
     * number, and the Stylist has not said that Client is someone else. Saving is still allowed after a
     * warning. A phone without a digit is no number and never a duplicate.
     */
    fun isDuplicatePhone(clients: List<ClientProfile>, editingClientId: String?, phone: String): Boolean {
        val editing = editingClientId?.let { id -> clients.firstOrNull { it.id == id } }

        return possibleDuplicates(editingClientId, editing?.distinctFromIds, phone, clients).isNotEmpty()
    }

    /**
     * Whether a save takes this email: none, or one address with a domain, such as name@example.com.
     * The server's own rule (`emailText` in packages/api/src/input.ts).
     */
    fun isEmail(email: String): Boolean {
        val address = email.trim()
        val at = address.indexOf('@')

        if (address.isEmpty()) {
            return true
        }

        if (at < 1 || at != address.lastIndexOf('@') || address.any(Char::isWhitespace)) {
            return false
        }

        val domain = address.substring(at + 1).split('.')

        return domain.size > 1 && domain.none(String::isEmpty)
    }

    /**
     * The language a Client's row names, when it names one: the Client's language when it is not
     * [shown], the one the app is in, which follows the Stylist's. Every Client starts in the
     * Stylist's language, so on most rows it would tell the Stylist nothing; it is named on the
     * rows of the Clients whose Client Reminders go out in the other one.
     */
    fun rowLanguage(client: ClientProfile, shown: Language): Language? = client.language.takeIf { it != shown }

    /**
     * The initials of an avatar: the first character of each of the first two words, in upper case.
     * A character is all of what is drawn as one (an emoji with its modifiers, a letter with its accent), never a part of it.
     */
    fun initials(name: String): String {
        val characters = BreakIterator.getCharacterInstance()

        return name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.take(2).joinToString("") { word ->
            characters.setText(word)
            word.substring(0, characters.next()).uppercase()
        }.ifEmpty { "·" }
    }

    /**
     * Text as a search compares it: one spelling of every character, lower case, and "ё" (U+0451) as "е" (U+0435).
     * Characters nobody sees are left out, so text is found as it reads: control characters, which a name saved long
     * ago may hold, and format characters such as the direction marks around a number copied from the phone's
     * contacts or call log ("\u202A+1 512-555-0100\u202C"), which would keep the paste from being taken for a number.
     */
    private fun searchFold(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFC).lowercase().replace('ё', 'е').filterNot(::isUnseen)

    /**
     * A control or format character: nothing on the screen shows it. Below U+0600 the only format character is the
     * soft hyphen, so the Latin and Cyrillic letters of a long list of names are told apart without looking up their
     * category, which Android asks of ICU one character at a time.
     */
    internal fun isUnseen(char: Char): Boolean =
        char.isISOControl() || (char == '\u00AD' || char.code >= 0x0600) && char.category == CharCategory.FORMAT

    /** A search that can only be a phone number: it has a digit, and nothing but digits, spaces and phone punctuation. */
    private fun isPhoneLike(query: String): Boolean =
        query.any(Char::isDigit) &&
            query.all { it.isDigit() || it.isWhitespace() || it in "+()./" || it.category == CharCategory.DASH_PUNCTUATION }

    /**
     * The digits a search by number may give for this phone: as saved, and with a country code before it when it is
     * saved without one, the codes [comparablePhone] compares numbers without: 1 before ten digits (a US number:
     * "(512) 917-4528" is found by "+1 512 917"), and 7 or 8 before a Russian mobile. A search finds the phone when it
     * is a part of one of them.
     */
    fun phoneForms(phone: String): List<String> {
        val digits = searchablePhone(phone)
        val mobile = russianMobile(digits)

        return listOfNotNull(
            digits,
            "1$digits".takeIf { digits.length == 10 },
            mobile?.let { "7$it" },
            mobile?.let { "8$it" },
        ).distinct()
    }

    /**
     * The ten digits of a Russian mobile number written as "+7 9..", "8 9.." or with neither; null for any other number.
     * Only mobiles, on purpose: eleven digits that start with 8 and another digit are a full number of some other country.
     */
    private fun russianMobile(digits: String): String? = when {
        digits.length == 11 && (digits[0] == '7' || digits[0] == '8') && digits[1] == '9' -> digits.drop(1)
        digits.length == 10 && digits[0] == '9' -> digits
        else -> null
    }
}
