package com.postpole.dozelog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class CopyRulesTest {
    // Escaped (\x6f, \x6c) so this source file doesn't trip its own scan.
    private val bannedIgnoreCase = listOf(
        """off\x6cine""",
        """n\x6f\s+(internet|wi-?fi|connection)\s+(needed|required)""",
        """n\x6f\s+cloud""",
        """works\s+without\s+(internet|a\s+connection)""",
        """n\x6f\s+ads""",
        """ad[-\s]?free""",
        """without\s+ads""",
        """n\x6f\s+data\s+collected""",
        """(100\s*%|completely)\s+private""",
        """n\x6f\s+tracking""",
        """\b(sync|cloud\s+backup|family\s+sharing|multi-?device)\b""",
        """\b(normal\s+range|recommended|should\s+(feed|sleep)|predict\w*|smart\s+schedule|percentile)\b""",
        """limited\s+time""",
        """%\s*off""",
        """coming\s+soon""",
        """future\s+pro""",
        """nighp""",
        """amila""",
        """huckleberry""",
        """daybook""",
        """wachanga""",
        """simple\.babytracker""",
    ).map { Regex(it, RegexOption.IGNORE_CASE) }

    private val bannedCaseSensitive = listOf(Regex("""\bAI\b"""))

    // name -> text for every string and every plurals item in each values folder's strings.xml.
    private fun allStrings(): List<Triple<String, String, String>> {
        val resDir = File("src/main/res")
        val files = resDir.listFiles { f -> f.isDirectory && f.name.startsWith("values") }.orEmpty()
            .map { File(it, "strings.xml") }
            .filter { it.exists() }
        assertTrue("No strings.xml found under ${resDir.absolutePath}", files.isNotEmpty())
        val out = mutableListOf<Triple<String, String, String>>()
        for (file in files) {
            val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
            val strings = doc.getElementsByTagName("string")
            for (i in 0 until strings.length) {
                val e = strings.item(i) as Element
                out += Triple(file.parentFile!!.name, e.getAttribute("name"), e.textContent)
            }
            val items = doc.getElementsByTagName("item")
            for (i in 0 until items.length) {
                val e = items.item(i) as Element
                val name = (e.parentNode as Element).getAttribute("name")
                out += Triple(file.parentFile!!.name, "$name/${e.getAttribute("quantity")}", e.textContent)
            }
        }
        return out
    }

    @Test
    fun noBannedWording() {
        val hits = mutableListOf<String>()
        for ((folder, name, value) in allStrings()) {
            for (re in bannedIgnoreCase + bannedCaseSensitive) {
                if (re.containsMatchIn(value)) hits += "$folder/$name matches ${re.pattern}: \"$value\""
            }
        }
        assertTrue("Banned wording found:\n" + hits.joinToString("\n"), hits.isEmpty())
    }

    @Test
    fun privacyLineIsExact() {
        val value = allStrings().first { it.second == "privacy_line" }.third
        assertEquals("Your data is stored on your device.", value)
    }

    @Test
    fun disclaimerIsFormattedWithAppName() {
        val value = allStrings().first { it.second == "disclaimer" }.third
        assertTrue(value.contains("%1\$s"))
        assertTrue(value.contains("not a medical device"))
    }

    @Test
    fun firstRunAndPermissionStringsExistAndFollowTheRules() {
        val firstRun = listOf(
            "notif_off_title", "notif_off_reminder_body", "notif_rationale", "notif_rationale_continue",
            "notif_rationale_not_now", "notif_open_settings", "empty_action_log_diaper", "empty_action_add_measurement",
            "setup_name_label",
        )
        val byName = allStrings().filter { it.first == "values" }.associate { it.second to it.third }
        for (name in firstRun) {
            val value = byName[name]
            assertTrue("Missing string $name", !value.isNullOrBlank())
            for (re in bannedIgnoreCase + bannedCaseSensitive) {
                assertTrue("$name matches ${re.pattern}", !re.containsMatchIn(value!!))
            }
        }
        assertEquals("Notifications are off", byName["notif_off_title"])
        assertEquals("Open settings", byName["notif_open_settings"])
        assertTrue(byName.getValue("setup_name_label").contains("optional"))
    }

    @Test
    fun placeholderNameLivesOnlyInAppName() {
        val offenders = allStrings().filter { it.second != "app_name" && it.third.contains("Dozelog") }
        assertTrue("Literal name found in: $offenders", offenders.isEmpty())
        assertEquals("Dozelog", allStrings().first { it.second == "app_name" }.third)
    }
}
