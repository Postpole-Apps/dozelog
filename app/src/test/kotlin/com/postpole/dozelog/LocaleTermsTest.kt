package com.postpole.dozelog

import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** The nappy spellings are English variants of the default strings, not translations. */
class LocaleTermsTest {
    private val nappyFolders = listOf("values-en-rGB", "values-en-rAU", "values-en-rNZ", "values-en-rIE")
    private val resDir = File("src/main/res")

    /** name -> text for every string and plurals item in [folder]; null if the folder has no strings.xml. */
    private fun read(folder: String): Map<String, String>? {
        val file = File(resDir, "$folder/strings.xml")
        if (!file.exists()) return null
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val out = linkedMapOf<String, String>()
        val strings = doc.getElementsByTagName("string")
        for (i in 0 until strings.length) {
            val e = strings.item(i) as Element
            out[e.getAttribute("name")] = e.textContent
        }
        val items = doc.getElementsByTagName("item")
        for (i in 0 until items.length) {
            val e = items.item(i) as Element
            out[(e.parentNode as Element).getAttribute("name") + "/" + e.getAttribute("quantity")] = e.textContent
        }
        return out
    }

    @Test
    fun allFourNappyFoldersExist() {
        val missing = nappyFolders.filter { read(it) == null }
        assertTrue("Missing strings.xml in: $missing", missing.isEmpty())
    }

    @Test
    fun nappyFoldersNeverSayDiaper() {
        val hits = nappyFolders.flatMap { folder ->
            read(folder).orEmpty().filterValues { it.contains("diaper", ignoreCase = true) }.keys.map { "$folder/$it" }
        }
        assertTrue("diaper in a nappy folder: $hits", hits.isEmpty())
    }

    @Test
    fun defaultStringsNeverSayNappy() {
        val hits = read("values").orEmpty().filterValues { it.contains("napp", ignoreCase = true) }.keys
        assertTrue("napp in values/: $hits", hits.isEmpty())
    }

    @Test
    fun everyDiaperKeyInDefaultStringsExistsInEveryNappyFolder() {
        val diaperKeys = read("values").orEmpty().filterValues { it.contains("diaper", ignoreCase = true) }.keys
        val missing = nappyFolders.flatMap { folder ->
            val keys = read(folder).orEmpty().keys
            diaperKeys.filter { it !in keys }.map { "$folder/$it" }
        }
        assertTrue("Missing nappy variants: $missing", missing.isEmpty())
    }

    @Test
    fun nappyFoldersOnlyContainKeysThatMentionNappies() {
        val defaults = read("values").orEmpty()
        val extra = nappyFolders.flatMap { folder ->
            read(folder).orEmpty().filter { (key, value) ->
                key !in SPELLING_VARIANTS &&
                    (value.contains("nappy", ignoreCase = true).not() && value.contains("nappies", ignoreCase = true).not() ||
                        key !in defaults)
            }.keys.map { "$folder/$it" }
        }
        assertTrue("Keys that don't belong in a nappy folder: $extra", extra.isEmpty())
    }

    /** The other English spelling variants these folders carry: a sleep place is a cot or a pram, not a crib or stroller. */
    @Test
    fun sleepPlaceSpellingVariantsAreCotAndPram() {
        nappyFolders.forEach { folder ->
            val strings = read(folder).orEmpty()
            assertTrue("$folder cot", strings["sleep_place_crib"] == "Cot")
            assertTrue("$folder pram", strings["sleep_place_pram"] == "Pram")
        }
        val defaults = read("values").orEmpty()
        assertTrue(defaults["sleep_place_crib"] == "Crib" && defaults["sleep_place_pram"] == "Stroller")
    }

    private companion object {
        val SPELLING_VARIANTS = setOf("sleep_place_crib", "sleep_place_pram")
    }
}
