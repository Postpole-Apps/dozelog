package com.postpole.dozelog.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Room's @Dao and @Query have CLASS retention and @IncludesDeleted has SOURCE retention, so neither
 * can be read by runtime reflection. This reads the annotations from the DAO source file instead.
 */
class DaoDeletedFilterTest {
    private data class Query(val method: String, val sql: String, val includesDeleted: Boolean)

    private val daoSource = File("src/main/kotlin/com/postpole/dozelog/data/db/Daos.kt")

    private fun parse(source: String): List<Query> {
        val funs = Regex("""\bfun\s+(\w+)""").findAll(source).toList()
        val queries = Regex("""@Query\(\s*(?:\"\"\"(.*?)\"\"\"|\"((?:[^\"\\]|\\.)*)\")\s*,?\s*\)""", RegexOption.DOT_MATCHES_ALL).findAll(source)
        return queries.map { q ->
            val sql = (q.groups[1]?.value ?: q.groups[2]!!.value).trim().replace(Regex("\\s+"), " ")
            val next = funs.first { it.range.first > q.range.last }
            val previous = funs.lastOrNull { it.range.first < q.range.first }
            val from = previous?.let { source.indexOf('\n', it.range.last) } ?: 0
            // Annotations of this method sit between the previous method's line and its own `fun`.
            val annotations = source.substring(from, next.range.first)
            Query(next.groupValues[1], sql, "@IncludesDeleted" in annotations)
        }.toList()
    }

    @Test
    fun everySelectFiltersDeletedOrIsMarked() {
        val queries = parse(daoSource.readText())
        assertTrue("expected to find the DAO queries, found ${queries.size}", queries.size >= 30)
        val selects = queries.filter { it.sql.startsWith("SELECT", ignoreCase = true) }
        assertTrue(selects.size >= 15)
        val offenders = selects.filter { !it.includesDeleted && !it.sql.contains("deleted = 0") }
        assertEquals("SELECTs missing `deleted = 0`: ${offenders.map { it.method }}", emptyList<Query>(), offenders)
    }

    @Test
    fun theCheckItselfCatchesAMissingFilterAndHonoursTheMarker() {
        val sample = """
            interface X {
                @Query("SELECT * FROM baby")
                fun bad(): Int

                @IncludesDeleted
                @Query("SELECT * FROM baby")
                fun marked(): Int

                @Query(${"\"\"\""}
                    SELECT * FROM baby WHERE deleted = 0
                ${"\"\"\""})
                fun good(): Int
            }
        """.trimIndent()
        val byName = parse(sample).associateBy { it.method }
        assertFalse(byName.getValue("bad").includesDeleted || byName.getValue("bad").sql.contains("deleted = 0"))
        assertTrue(byName.getValue("marked").includesDeleted)
        assertTrue(byName.getValue("good").sql.contains("deleted = 0"))
        assertFalse(byName.getValue("good").includesDeleted)
    }
}
