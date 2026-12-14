package com.postpole.dozelog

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
    fun proFeatureStringsAreRealCopy() {
        val strings = proFeatureStrings()
        assertTrue("Expected pro_feature_* strings", strings.isNotEmpty())
        val hits = strings.filter { (_, _, v) -> banned.any { v.contains(it, ignoreCase = true) } }
        assertTrue("Placeholder-like Pro copy: $hits", hits.isEmpty())
    }
}
