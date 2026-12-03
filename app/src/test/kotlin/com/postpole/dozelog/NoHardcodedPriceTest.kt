package com.postpole.dozelog

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class NoHardcodedPriceTest {
    private val patterns = listOf(
        Regex("""[$€£¥₹]\s?\d"""),
        Regex("""\d[\d.,]*\s?(USD|EUR|GBP|INR|JPY)\b"""),
        Regex("""\b(USD|EUR|GBP|INR|JPY)\s?\d"""),
    )

    @Test
    fun noPriceOrCurrencyLiterals() {
        val main = File("src/main")
        val files = main.walkTopDown().filter { f ->
            f.isFile && (f.extension == "kt" || (f.name == "strings.xml" && f.path.contains("res")))
        }.toList()
        assertTrue("No sources found under ${main.absolutePath}", files.isNotEmpty())
        val hits = mutableListOf<String>()
        for (file in files) {
            file.readLines().forEachIndexed { index, line ->
                // "%1$s" placeholders are allowed: they are never followed by a digit.
                for (re in patterns) {
                    if (re.containsMatchIn(line)) hits += "${file.path}:${index + 1}: ${line.trim()}"
                }
            }
        }
        assertTrue("Hardcoded price or currency found:\n" + hits.joinToString("\n"), hits.isEmpty())
    }
}
