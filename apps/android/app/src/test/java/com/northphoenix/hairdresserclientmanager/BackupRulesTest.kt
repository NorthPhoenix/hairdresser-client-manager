package com.northphoenix.hairdresserclientmanager

import org.junit.Assert.assertEquals
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Guards what leaves the phone (see res/xml/data_extraction_rules.xml): nothing in a cloud backup, and in a
 * transfer to a new phone only the records that are as true there. Every other record the app's own code keeps is
 * named here as one that stays behind, so a new one cannot stay behind without anyone deciding so. Records a library
 * keeps (the sign-in store) stay behind unnamed.
 */
class BackupRulesTest {
    private val android = "http://schemas.android.com/apk/res/android"

    // Every domain a rule can name (developer.android.com, "Back up user data with Auto Backup").
    private val domains = setOf(
        "root", "file", "database", "sharedpref", "external",
        "device_root", "device_file", "device_database", "device_sharedpref",
    )

    /** What a transfer to a new phone leaves behind: each is wrong on another phone, or not missed there. */
    private val staysBehind = setOf(
        // This phone's calendar and the ids of the events written in it (ADR 0003).
        "sharedpref" to "calendar_integration.xml",
        // Who was signed in here, and the sign-outs asked for here: the new phone signs in again.
        "sharedpref" to "kept_stylist.xml",
        "sharedpref" to "sign_outs.xml",
        // This phone's own language choice; the Stylist's language is saved on the server.
        "sharedpref" to "app_language.xml",
        // The update notices this phone has shown, and what went wrong on it.
        "sharedpref" to "app_updates.xml",
        "sharedpref" to "crash_reports.xml",
        // The debug build's sign-in.
        "sharedpref" to "hcm-dev-auth.xml",
    )

    private fun parse(path: String): Element =
        DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder().parse(File(path)).documentElement

    private fun Element.children(): List<Element> =
        (0 until childNodes.length).map(childNodes::item).filterIsInstance<Element>()

    private val rules by lazy { parse("src/main/res/xml/data_extraction_rules.xml") }

    private fun section(name: String): List<Element> = rules.children().single { it.tagName == name }.children()

    private fun Element.rule(): Pair<String, String> = getAttribute("domain") to getAttribute("path")

    // The app's own code in every build, not its tests.
    private val sources by lazy {
        val src = File("src")
        src.walk()
            .filter { it.extension in setOf("kt", "java") && it.relativeTo(src).path.substringBefore(File.separatorChar) !in setOf("test", "androidTest") }
            .joinToString("\n") { it.readText() }
    }

    @Test
    fun theApplicationAllowsNoBackupAndNamesTheRules() {
        val application = parse("src/main/AndroidManifest.xml").children().single { it.tagName == "application" }

        // Android 11 and earlier: no backup of any kind.
        assertEquals("false", application.getAttributeNS(android, "allowBackup"))
        assertEquals("false", application.getAttributeNS(android, "fullBackupContent"))
        // Android 12 and later, where allowBackup no longer stops a transfer to a new phone.
        assertEquals("@xml/data_extraction_rules", application.getAttributeNS(android, "dataExtractionRules"))
    }

    @Test
    fun bothModesHaveRulesOfTheirOwn() {
        assertEquals("data-extraction-rules", rules.tagName)
        // Without a section of its own, a transfer to a new phone, which allowBackup no longer stops, would take everything.
        assertEquals(listOf("cloud-backup", "device-transfer"), rules.children().map { it.tagName })
    }

    @Test
    fun theCloudBackupTakesNothing() {
        val cloud = section("cloud-backup")

        assertEquals(setOf("exclude"), cloud.map { it.tagName }.toSet())
        assertEquals(setOf("."), cloud.map { it.getAttribute("path") }.toSet())
        assertEquals(domains, cloud.map { it.getAttribute("domain") }.toSet())
    }

    @Test
    fun aTransferToANewPhoneTakesOnlyWhatIsTrueThere() {
        val transfer = section("device-transfer")

        // Only includes: a section without one copies everything it does not exclude.
        assertEquals(setOf("include"), transfer.map { it.tagName }.toSet())
        assertEquals(
            setOf(
                "file" to "photo-uploads/",
                "sharedpref" to "client_reminders_sent.xml",
                "sharedpref" to "tip_suggestions_refused.xml",
                "sharedpref" to "travel_fee_suggestions_refused.xml",
                "sharedpref" to "referral_suggestions_refused.xml",
                "sharedpref" to "night_starts_kept.xml",
            ),
            transfer.map { it.rule() }.toSet(),
        )
    }

    @Test
    fun everyRecordTheAppKeepsGoesOrStaysOnPurpose() {
        // Ways of keeping a record that the names below would miss, or would put in the wrong domain.
        val unnamed = listOf(
            "getDefaultSharedPreferences", "getFilesDir", "openFileOutput", "getDir(", "dataDir", "getDatabasePath", "openOrCreateDatabase",
            "SQLiteOpenHelper", "databaseBuilder", "preferencesDataStore", "dataStoreFile", "createDeviceProtectedStorageContext",
        ).filter { it in sources }
        assertEquals("Records this test cannot name: add them to it", emptyList<String>(), unnamed)

        val preferences = Regex("""getSharedPreferences\(\s*"([^"]+)"""").findAll(sources).map { "sharedpref" to "${it.groupValues[1]}.xml" }.toList()
        val files = Regex("""\bfilesDir,\s*"([^"]+)"""").findAll(sources).map { "file" to "${it.groupValues[1]}/" }.toList()
        assertEquals("A preferences file whose name is not written out", Regex("""getSharedPreferences\(""").findAll(sources).count(), preferences.size)
        assertEquals("A file in filesDir whose name is not written out", Regex("""\bfilesDir\b""").findAll(sources).count(), files.size)

        val kept = (preferences + files).toSet()
        val transferred = section("device-transfer").map { it.rule() }.toSet()
        assertEquals("Records both taken to a new phone and left behind", emptySet<Pair<String, String>>(), transferred intersect staysBehind)
        assertEquals("Records neither taken to a new phone nor named as left behind", emptySet<Pair<String, String>>(), kept - transferred - staysBehind)
        // A file renamed in the code would otherwise stay behind without a word.
        assertEquals("Records named here that the app does not keep", emptySet<Pair<String, String>>(), transferred + staysBehind - kept)
    }
}
