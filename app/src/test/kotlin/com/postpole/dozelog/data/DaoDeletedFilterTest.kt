package com.postpole.dozelog.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Every DAO SELECT must filter `deleted = 0` unless the function carries `@IncludesDeleted`.
 *
 * Room's `@Query`/`@Dao` and the source-retention marker are not visible to runtime reflection, so
 * this reads the annotations from the DAO source file instead.
 */
class DaoDeletedFilterTest {
    /** The DAO source without comment lines, so prose that mentions an annotation doesn't count. */
    private val source = File("src/main/kotlin/com/postpole/dozelog/data/db/Daos.kt").readLines()
        .filterNot { it.trim().let { l -> l.startsWith("//") || l.startsWith("/**") || l.startsWith("*") } }
        .joinToString("\n")

    private class Dao(val function: String, val queries: List<String>, val includesDeleted: Boolean)

    private fun parse(): List<Dao> {
        val fun_ = Regex("""\bfun\s+(\w+)""")
        val query = Regex("""@Query\("((?:[^"\\]|\\.)*)"\)""")
        var from = 0
        return fun_.findAll(source).map { m ->
            val block = source.substring(from, m.range.first)
            from = source.indexOf('\n', m.range.last).let { if (it < 0) source.length else it }
            Dao(m.groupValues[1], query.findAll(block).map { it.groupValues[1] }.toList(), "@IncludesDeleted" in block)
        }.toList()
    }

    @Test
    fun everySelectFiltersDeletedOrIsMarked() {
        val daos = parse()
        val queries = daos.flatMap { d -> d.queries.map { d to it } }
        assertTrue("found ${queries.size} queries", queries.size >= 25) // guards against a parser that matches nothing

        val offenders = queries
            .filter { (_, q) -> Regex("""\bSELECT\b""", RegexOption.IGNORE_CASE).containsMatchIn(q) }
            .filter { (d, q) -> !d.includesDeleted && "deleted = 0" !in q }
            .map { (d, q) -> "${d.function}: $q" }
        assertEquals("SELECTs without deleted = 0 or @IncludesDeleted", emptyList<String>(), offenders)
    }

    @Test
    fun theMarkerIsOnlyOnFunctionsThatReadDeletedRows() {
        val marked = parse().filter { it.includesDeleted }
        assertTrue(marked.isNotEmpty())
        marked.forEach { d ->
            assertTrue("${d.function} is marked but has no query", d.queries.isNotEmpty())
        }
    }

    @Test
    fun countActiveIsExactlyTheSpecifiedQuery() {
        val q = parse().single { it.function == "countActive" }.queries.single()
        assertEquals("SELECT COUNT(*) FROM baby WHERE archived = 0 AND deleted = 0", q)
    }
}
