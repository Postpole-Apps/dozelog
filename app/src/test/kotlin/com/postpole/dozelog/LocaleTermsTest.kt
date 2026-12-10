package com.postpole.dozelog

import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class LocaleTermsTest {
    private val nappyFolders = listOf("values-en-rGB", "values-en-rAU", "values-en-rNZ", "values-en-rIE")

    private fun load(folder: String): Map<String, String> {
        val file = File("src/main/res/$folder/strings.xml")
        assertTrue("Missing ${file.path}", file.exists())
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val out = LinkedHashMap<String, String>()
        val strings = doc.getElementsByTagName("string")
        for (i in 0 until strings.length) {
            val e = strings.item(i) as Element
            out[e.getAttribute("name")] = e.textContent
        }
        val items = doc.getElementsByTagName("item")
        for (i in 0 until items.length) {
            val e = items.item(i) as Element
            out["${(e.parentNode as Element).getAttribute("name")}/${e.getAttribute("quantity")}"] = e.textContent
        }
        return out
    }

    @Test fun allFourFoldersExist() {
        val missing = nappyFolders.filterNot { File("src/main/res/$it/strings.xml").exists() }
        assertTrue("Missing folders: $missing", missing.isEmpty())
    }

    @Test fun nappyFoldersNeverSayDiaper() {
        val hits = nappyFolders.flatMap { folder ->
            load(folder).filter { it.value.contains("diaper", ignoreCase = true) }.map { "$folder/${it.key}" }
        }
        assertTrue("diaper in nappy folders: $hits", hits.isEmpty())
    }

    @Test fun defaultFolderNeverSaysNappy() {
        val hits = load("values").filter { it.value.contains("napp", ignoreCase = true) }.keys
        assertTrue("napp in values/: $hits", hits.isEmpty())
    }

    @Test fun everyDiaperStringHasANappyVersionInEveryFolder() {
        val diaperKeys = load("values").filter { it.value.contains("diaper", ignoreCase = true) }.keys
        val missing = nappyFolders.flatMap { folder ->
            val keys = load(folder).keys
            diaperKeys.filterNot { it in keys }.map { "$folder/$it" }
        }
        assertTrue("Missing nappy strings: $missing", missing.isEmpty())
    }
}
