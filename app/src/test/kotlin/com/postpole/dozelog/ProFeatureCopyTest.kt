package com.postpole.dozelog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class ProFeatureCopyTest {
    private val banned = listOf("placeholder", "todo", "internet")

    private fun proFeatureStrings(): List<Triple<String, String, String>> {
        val files = File("src/main/res").listFiles { f -> f.isDirectory && f.name.startsWith("values") }.orEmpty()
            .map { File(it, "strings.xml") }
            .filter { it.exists() }
        assertTrue("No strings.xml found", files.isNotEmpty())
        val out = mutableListOf<Triple<String, String, String>>()
        for (file in files) {
            val strings = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
                .getElementsByTagName("string")
            for (i in 0 until strings.length) {
                val e = strings.item(i) as Element
                if (e.getAttribute("name").startsWith("pro_feature_")) {
                    out += Triple(file.parentFile!!.name, e.getAttribute("name"), e.textContent)
                }
            }
        }
        return out
    }

    @Test
    fun everyShownFeatureLineIsDefinedAndClean() {
        val defined = proFeatureStrings().filter { it.first == "values" }.associate { it.second to it.third }
        val shown = listOf(
            "pro_feature_pdf", "pro_feature_csv", "pro_feature_trends", "pro_feature_widgets", "pro_feature_babies",
            "pro_feature_share_search", "pro_feature_reminders", "pro_feature_ads", "pro_feature_data",
        )
        assertEquals("Every pro_feature_* string is shown once", shown.toSet(), defined.keys)
        shown.forEach { id ->
            val text = defined.getValue(id)
            assertTrue("$id is blank", text.isNotBlank())
            banned.forEach { assertTrue("$id contains \"$it\"", !text.contains(it, ignoreCase = true)) }
        }
    }

    @Test
    fun proFeatureStringsAreRealCopy() {
        val strings = proFeatureStrings()
        assertTrue("Expected pro_feature_* strings", strings.isNotEmpty())
        val hits = strings.filter { (_, _, v) -> banned.any { v.contains(it, ignoreCase = true) } }
        assertTrue("Placeholder-like Pro copy: $hits", hits.isEmpty())
    }
}
