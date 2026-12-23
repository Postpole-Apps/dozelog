package com.postpole.dozelog.release

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Release-readiness checks that run on the JVM, because CI builds debug only and R8 problems otherwise
 * show up first in the store build.
 */
class ProguardRulesTest {
    private val androidNs = "http://schemas.android.com/apk/res/android"
    private val toolsNs = "http://schemas.android.com/tools"
    private val pkg = "com.postpole.dozelog"

    private val manifest = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        .newDocumentBuilder().parse(File("src/main/AndroidManifest.xml")).documentElement

    private val rules = File("proguard-rules.pro").readLines()
        .map { it.trim() }
        .filter { it.isNotEmpty() && !it.startsWith("#") }

    private fun elements(tag: String): List<Element> {
        val nodes = manifest.getElementsByTagName(tag)
        return (0 until nodes.length).map { nodes.item(it) as Element }
    }

    private fun Element.attr(name: String) = getAttributeNS(androidNs, name)

    private fun fullName(name: String) = if (name.startsWith(".")) pkg + name else name

    /** Classes the system instantiates by name: application, activity, service, receiver and provider. */
    private fun manifestComponents(): List<String> =
        listOf("application", "activity", "service", "receiver", "provider").flatMap { elements(it) }
            .filter { it.getAttributeNS(toolsNs, "node") != "remove" }
            .map { fullName(it.attr("name")) }
            .filter { it.isNotEmpty() }

    private fun sourceOf(className: String): String? {
        val simple = className.substringAfterLast('.')
        val declaration = Regex("""\bclass\s+$simple\b""")
        return File("src/main/kotlin").walkTopDown()
            .filter { it.isFile && it.name.endsWith(".kt") }
            .map { it.readText() }
            .firstOrNull { declaration.containsMatchIn(it) }
    }

    /** Annotation-based or generated: Hilt generates the base class and a keep rule for these, so renaming is safe. */
    private fun isSafeToRename(className: String): Boolean {
        val src = sourceOf(className) ?: return false
        val before = src.substringBefore("class ${className.substringAfterLast('.')}")
        val annotationLine = before.trimEnd().lines().takeLastWhile { it.startsWith("@") }.joinToString(" ")
        return "@HiltAndroidApp" in annotationLine || "@AndroidEntryPoint" in annotationLine
    }

    private fun isKeptByRule(className: String): Boolean = rules.any { rule ->
        rule.startsWith("-keep") && Regex("""(^|\s)${Regex.escape(className)}(\s|$)""").containsMatchIn(rule)
    }

    @Test fun manifestListsComponents() {
        // Guards the test itself: if parsing breaks, the check below would pass with nothing to check.
        val components = manifestComponents()
        assertTrue(components.toString(), "$pkg.MainActivity" in components)
        assertTrue(components.toString(), "$pkg.widget.DozelogWidgetProvider" in components)
        assertTrue(components.toString(), "$pkg.tiles.SleepTileService" in components)
    }

    @Test fun everyManifestComponentIsKeptOrSafeToRename() {
        // AAPT2 also generates keep rules for manifest components. This test makes the intent explicit: a
        // component that is not annotation-based must be kept by a rule in proguard-rules.pro.
        // Library components (FileProvider, ...) are kept by their own AAR rules, so only ours are checked.
        val unsafe = manifestComponents()
            .filter { it.startsWith("$pkg.") }
            .filterNot { isKeptByRule(it) || isSafeToRename(it) }
        assertEquals("Manifest components neither kept nor safe to rename: $unsafe", emptyList<String>(), unsafe)
    }

    @Test fun rulesDoNotDisableObfuscationOrKeepEverything() {
        assertFalse(rules.any { it.startsWith("-dontobfuscate") })
        assertFalse(rules.any { it.startsWith("-dontshrink") })
        assertFalse(rules.any { it.startsWith("-dontoptimize") })
        assertFalse(rules.any { it.startsWith("-keep") && it.contains("class **") })
    }

    @Test fun adIdPermissionIsNeverRemoved() {
        val perms = elements("uses-permission")
        val adId = perms.filter { it.attr("name") == "com.google.android.gms.permission.AD_ID" }
        assertEquals(1, adId.size)
        assertFalse(adId.single().hasAttributeNS(toolsNs, "node"))
        assertFalse(perms.any { it.attr("name").contains("AD_ID") && it.getAttributeNS(toolsNs, "node") == "remove" })
    }
}
