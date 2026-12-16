package com.postpole.dozelog.domain.history

import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.data.db.GrowthEntry
import com.postpole.dozelog.data.db.LogEntry
import java.text.Normalizer
import java.time.Duration
import java.util.Locale

/** The History filter row. One is selected at a time; [ALL] shows everything, growth measurements included. */
enum class HistoryFilter(val types: Set<EntryType>?) {
    ALL(null),
    FEEDS(setOf(EntryType.BREAST, EntryType.BOTTLE)),
    SLEEP(setOf(EntryType.SLEEP)),
    DIAPERS(setOf(EntryType.DIAPER)),
    SOLIDS(setOf(EntryType.SOLIDS)),
    PUMPING(setOf(EntryType.PUMP)),
    NOTES(setOf(EntryType.NOTE)),
}

/** Free users search the last 30 days; Pro searches all time. */
const val FREE_SEARCH_DAYS = 30L

/** What History shows after the filter and the search. */
data class HistoryFiltered(
    val entries: List<LogEntry>,
    val growth: List<GrowthEntry>,
    /** True when a free user's search hides matches older than 30 days, so the UI can offer Pro. */
    val olderMatchesHidden: Boolean,
)

/** True when [query] has something to search for. Whitespace alone is no search. */
fun isSearching(query: String): Boolean = query.isNotBlank()

/**
 * Applies [filter] and the note search [query] in memory. Pure: [nowMs] is passed in.
 *
 * - Soft-deleted rows never match.
 * - The search matches note text only, ignoring case, accents and surrounding whitespace. A blank query is no search.
 * - Without a search the filter alone applies, over any age.
 * - With a search, a free user ([isPro] false) only matches entries that start within the last
 *   [FREE_SEARCH_DAYS] days (inclusive); [HistoryFiltered.olderMatchesHidden] says whether older ones matched.
 * - Growth measurements show under [HistoryFilter.ALL] only.
 */
fun filterHistory(
    entries: List<LogEntry>,
    growth: List<GrowthEntry>,
    filter: HistoryFilter,
    query: String,
    isPro: Boolean,
    nowMs: Long,
): HistoryFiltered {
    val needle = normalizeForSearch(query)
    val searching = needle.isNotEmpty()
    val cutoff = nowMs - Duration.ofDays(FREE_SEARCH_DAYS).toMillis()
    var hidden = false

    fun admit(at: Long, note: String?): Boolean {
        if (!searching) return true
        if (note == null || !normalizeForSearch(note).contains(needle)) return false
        if (!isPro && at < cutoff) {
            hidden = true
            return false
        }
        return true
    }

    val keptEntries = entries.filter { e ->
        !e.deleted && (filter.types == null || e.type in filter.types) && admit(e.startAt, e.note)
    }
    val keptGrowth = if (filter == HistoryFilter.ALL) {
        growth.filter { g -> !g.deleted && admit(g.measuredAt, g.note) }
    } else {
        emptyList()
    }
    return HistoryFiltered(keptEntries, keptGrowth, olderMatchesHidden = hidden)
}

private fun normalizeForSearch(text: String): String =
    Normalizer.normalize(text.trim(), Normalizer.Form.NFD)
        .replace(COMBINING_MARKS, "")
        .lowercase(Locale.ROOT)

private val COMBINING_MARKS = Regex("\\p{M}+")
