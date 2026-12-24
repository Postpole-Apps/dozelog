package com.postpole.dozelog.store

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** Keeps docs/store/data-safety.md in step with the manifest. Update both in the same PR. */
class ManifestDataSafetyTest {
    private val androidNs = "http://schemas.android.com/apk/res/android"
    private val toolsNs = "http://schemas.android.com/tools"

    data class Component(val tag: String, val name: String, val exported: Boolean, val permission: String, val actions: Set<String>)

    private fun root(xml: String): Element = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        .newDocumentBuilder().parse(xml.byteInputStream()).documentElement

    private fun Element.attr(name: String) = getAttributeNS(androidNs, name)

    private fun Element.all(tag: String): List<Element> =
        (0 until getElementsByTagName(tag).length).map { getElementsByTagName(tag).item(it) as Element }

    private fun permissions(xml: String): List<Element> = root(xml).all("uses-permission")

    fun manifestPermissions(xml: String): Set<String> = permissions(xml).map { it.attr("name") }.toSet()

    /** Permissions listed as "- `NAME`: reason" with a non-blank reason. Returns name to reason. */
    fun docPermissions(md: String): Map<String, String> {
        val line = Regex("""^- `([A-Za-z0-9_.]+)`:\s*(.*)$""")
        val section = md.lines().dropWhile { !it.startsWith("## Permissions declared in the manifest") }
            .drop(1).takeWhile { !it.startsWith("## ") }
        return section.mapNotNull { line.matchEntire(it.trim()) }.associate { it.groupValues[1] to it.groupValues[2].trim() }
    }

    /** Lines that claim something about working without internet, apart from the rule that forbids it. */
    fun internetClaims(md: String): List<String> {
        val claim = Regex("""without (an )?(internet|connection|network)|\boffline\b|no internet""", RegexOption.IGNORE_CASE)
        return md.lines().filter { claim.containsMatchIn(it) && !it.contains("never say", ignoreCase = true) }
    }

    fun exportedComponents(xml: String): List<Component> = root(xml).let { r ->
        listOf("activity", "service", "receiver", "provider").flatMap { tag ->
            r.all(tag).map { e ->
                Component(
                    tag, e.attr("name"), e.attr("exported") == "true", e.attr("permission"),
                    e.all("action").map { it.attr("name") }.toSet(),
                )
            }
        }.filter { it.exported }
    }

    fun unexpectedExports(xml: String): List<String> = exportedComponents(xml).filterNot {
        when (it.name) {
            ".MainActivity" -> true
            ".widget.DozelogWidgetProvider" -> true
            ".tiles.SleepTileService", ".tiles.FeedTileService" ->
                it.permission == "android.permission.BIND_QUICK_SETTINGS_TILE"
            else -> (it.tag == "receiver") && "android.intent.action.BOOT_COMPLETED" in it.actions &&
                (it.name.startsWith(".timers.") || it.name.startsWith(".reminders."))
        }
    }.map { it.name }

    private val manifestText = File("src/main/AndroidManifest.xml").readText()
    private val docText = File("../docs/store/data-safety.md").readText()

    @Test fun everyManifestPermissionIsInDocWithReason() {
        val doc = docPermissions(docText)
        for (p in manifestPermissions(manifestText)) {
            assertTrue("Permission $p is not listed in docs/store/data-safety.md", p in doc)
            assertTrue("Permission $p has no reason in the doc", doc.getValue(p).isNotBlank())
        }
    }

    @Test fun docListsNoPermissionTheManifestLacks() {
        val extra = docPermissions(docText).keys - manifestPermissions(manifestText)
        assertTrue("Doc lists permissions the manifest does not declare: $extra", extra.isEmpty())
    }

    @Test fun docMakesNoInternetIndependentClaim() {
        assertEquals(emptyList<String>(), internetClaims(docText))
    }

    @Test fun adIdPresentAndNotRemoved() {
        val adId = permissions(manifestText).filter { it.attr("name") == "com.google.android.gms.permission.AD_ID" }
        assertEquals(1, adId.size)
        assertFalse(adId.single().hasAttributeNS(toolsNs, "node"))
    }

    @Test fun backupIsNotAllowed() {
        val app = root(manifestText).all("application").single()
        assertFalse(app.attr("allowBackup") == "true")
    }

    @Test fun exportedComponentsAreLimited() {
        assertEquals(emptyList<String>(), unexpectedExports(manifestText))
        val names = exportedComponents(manifestText).map { it.name }.toSet()
        assertTrue(".MainActivity" in names)
    }

    // Parser tests with small fixtures.

    private val fixtureManifest = """
        <manifest xmlns:android="$androidNs">
          <uses-permission android:name="a.B"/>
          <uses-permission android:name="a.NEW"/>
          <application android:allowBackup="true">
            <service android:name=".tiles.SleepTileService" android:exported="true"/>
            <receiver android:name=".evil.Rx" android:exported="true"/>
            <receiver android:name=".timers.Boot" android:exported="true">
              <intent-filter><action android:name="android.intent.action.BOOT_COMPLETED"/></intent-filter>
            </receiver>
          </application>
        </manifest>
    """.trimIndent()

    @Test fun parserFindsMissingDocLineAndMissingReason() {
        val doc = docPermissions(
            "- `Other`: before\n## Permissions declared in the manifest\n- `a.B`: because\n- `a.C`:\n- not a permission line\n## Next\n- `X`: after",
        )
        assertEquals(setOf("a.B", "a.NEW"), manifestPermissions(fixtureManifest))
        assertTrue("a.NEW" !in doc)
        assertEquals("", doc.getValue("a.C"))
        assertEquals(setOf("a.C"), doc.keys - manifestPermissions(fixtureManifest))
    }

    @Test fun parserFlagsInternetClaimsButNotTheRule() {
        val md = "Never say the app works without internet.\nWorks offline everywhere.\nData stays on your device."
        assertEquals(listOf("Works offline everywhere."), internetClaims(md))
    }

    @Test fun parserFlagsBadExports() {
        assertEquals(listOf(".tiles.SleepTileService", ".evil.Rx"), unexpectedExports(fixtureManifest))
    }
}
