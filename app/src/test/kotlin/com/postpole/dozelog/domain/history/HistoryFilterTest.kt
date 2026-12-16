package com.postpole.dozelog.domain.history

import com.postpole.dozelog.data.DAY
import com.postpole.dozelog.data.T0
import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.data.growth
import com.postpole.dozelog.data.logEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryFilterTest {
    private val all = EntryType.entries.map { logEntry(it.name.lowercase(), type = it, startAt = T0).copy(note = "Fever at night") }

    private fun ids(
        filter: HistoryFilter = HistoryFilter.ALL,
        query: String = "",
        pro: Boolean = true,
        entries: List<com.postpole.dozelog.data.db.LogEntry> = all,
    ) = filterHistory(entries, emptyList(), filter, query, pro, T0).entries.map { it.id }.toSet()

    @Test
    fun eachFilterShowsOnlyItsTypes() {
        assertEquals(EntryType.entries.map { it.name.lowercase() }.toSet(), ids(HistoryFilter.ALL))
        assertEquals(setOf("breast", "bottle"), ids(HistoryFilter.FEEDS))
        assertEquals(setOf("sleep"), ids(HistoryFilter.SLEEP))
        assertEquals(setOf("diaper"), ids(HistoryFilter.DIAPERS))
        assertEquals(setOf("solids"), ids(HistoryFilter.SOLIDS))
        assertEquals(setOf("pump"), ids(HistoryFilter.PUMPING))
        assertEquals(setOf("note"), ids(HistoryFilter.NOTES))
    }

    @Test
    fun emptyAndWhitespaceQueriesAreNoSearch() {
        val noNotes = all.map { it.copy(note = null) }
        assertEquals(7, ids(query = "", entries = noNotes).size)
        assertEquals(7, ids(query = "   \n", entries = noNotes).size)
    }

    @Test
    fun searchMatchesNotesIgnoringCaseAndSurroundingWhitespace() {
        assertEquals(7, ids(query = "fever").size)
        assertEquals(7, ids(query = "FEVER").size)
        assertEquals(7, ids(query = "  Night ").size)
        assertTrue(ids(query = "cough").isEmpty())
    }

    @Test
    fun searchIgnoresAccents() {
        val e = listOf(logEntry("a", type = EntryType.NOTE).copy(note = "Café au lait"))
        assertEquals(setOf("a"), ids(query = "cafe", entries = e))
        assertEquals(setOf("a"), ids(query = "CAFÉ", entries = e))
    }

    @Test
    fun searchMatchesNotesOnlyNotOtherFields() {
        val e = listOf(logEntry("s", type = EntryType.SOLIDS).copy(solidsText = "Banana", note = null))
        assertTrue(ids(query = "banana", entries = e).isEmpty())
    }

    @Test
    fun searchRespectsTheSelectedFilter() {
        assertEquals(setOf("diaper"), ids(HistoryFilter.DIAPERS, "fever"))
    }

    @Test
    fun softDeletedRowsNeverMatch() {
        val e = all.map { it.copy(deleted = true) }
        assertTrue(ids(entries = e).isEmpty())
        assertTrue(ids(query = "fever", entries = e).isEmpty())
        val g = listOf(growth("g", deleted = true).copy(note = "fever"))
        assertTrue(filterHistory(emptyList(), g, HistoryFilter.ALL, "fever", true, T0).growth.isEmpty())
        assertTrue(filterHistory(emptyList(), g, HistoryFilter.ALL, "", true, T0).growth.isEmpty())
    }

    @Test
    fun growthShowsUnderAllOnlyAndSearchesItsNote() {
        val g = listOf(growth("g").copy(note = "Fever check"))
        assertEquals(1, filterHistory(emptyList(), g, HistoryFilter.ALL, "", true, T0).growth.size)
        assertEquals(1, filterHistory(emptyList(), g, HistoryFilter.ALL, "fever", true, T0).growth.size)
        assertTrue(filterHistory(emptyList(), g, HistoryFilter.NOTES, "", true, T0).growth.isEmpty())
    }

    @Test
    fun freeSearchStopsAtThirtyDaysInclusiveAndProSearchesAllTime() {
        val edge = logEntry("edge", type = EntryType.NOTE, startAt = T0 - 30 * DAY).copy(note = "fever")
        val older = logEntry("older", type = EntryType.NOTE, startAt = T0 - 30 * DAY - 1).copy(note = "fever")
        val entries = listOf(edge, older)

        val free = filterHistory(entries, emptyList(), HistoryFilter.ALL, "fever", isPro = false, nowMs = T0)
        assertEquals(listOf("edge"), free.entries.map { it.id })
        assertTrue(free.olderMatchesHidden)

        val pro = filterHistory(entries, emptyList(), HistoryFilter.ALL, "fever", isPro = true, nowMs = T0)
        assertEquals(setOf("edge", "older"), pro.entries.map { it.id }.toSet())
        assertFalse(pro.olderMatchesHidden)
    }

    @Test
    fun freeUsersFilterOldEntriesWithoutASearch() {
        val older = logEntry("older", type = EntryType.NOTE, startAt = T0 - 90 * DAY)
        val shown = filterHistory(listOf(older), emptyList(), HistoryFilter.NOTES, "", isPro = false, nowMs = T0)
        assertEquals(1, shown.entries.size)
        assertFalse(shown.olderMatchesHidden)
    }

    @Test
    fun noHiddenFlagWhenOlderEntriesDoNotMatch() {
        val older = logEntry("older", type = EntryType.NOTE, startAt = T0 - 90 * DAY).copy(note = "cough")
        assertFalse(filterHistory(listOf(older), emptyList(), HistoryFilter.ALL, "fever", false, T0).olderMatchesHidden)
    }
}
