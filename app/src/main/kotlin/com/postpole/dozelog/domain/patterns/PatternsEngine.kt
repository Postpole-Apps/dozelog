package com.postpole.dozelog.domain.patterns

import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.data.db.LogEntry
import com.postpole.dozelog.domain.totals.TotalsEngine
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * What the Patterns card shows. Every value is null when the window holds nothing to measure it from,
 * and no value is ever NaN, infinite or negative.
 */
data class Patterns(
    /** Mean of the longest uninterrupted sleep of each night. */
    val avgLongestSleepMs: Long?,
    /** Mean start-to-start time between consecutive feeds. */
    val avgFeedIntervalMs: Long?,
    /** Median local minute of the day (0..1439) of the first feed of each day. */
    val typicalFirstFeedMinute: Int?,
    /** Median local minute of the day (0..1439) at which the night sleep started. */
    val typicalBedtimeMinute: Int?,
)

/**
 * Pure maths for the Patterns card. Like `TotalsEngine` it has no clock and no Android types: the
 * local day is the given zone's calendar day, and gaps are measured in absolute time, so a DST day
 * needs no special case.
 *
 * The window is the [WINDOW_DAYS] complete local days before `today`. Rules:
 * - Running entries (`endAt == null`) are ignored.
 * - A sleep that is zero or negative in length is ignored. A feed that ends before it starts is
 *   ignored; a bottle is saved as an instant (start == end), so that stays valid.
 * - Overlapping or touching sleeps are merged first, so the same hour is never counted twice.
 * - A night is the evening (from [NIGHT_START_HOUR]) of one day to the morning (before [NIGHT_END_HOUR])
 *   of the next. A sleep that crosses midnight belongs to the night it started in, at its full length.
 * - A gap between feeds longer than [MAX_FEED_GAP_MS] is treated as a logging break, not a feed interval.
 * - Fewer than [MIN_DAYS] days with data in the window gives null: not enough to call it a pattern.
 */
object PatternsEngine {
    const val WINDOW_DAYS = 14
    const val MIN_DAYS = 3
    const val NIGHT_START_HOUR = 18
    const val NIGHT_END_HOUR = 6
    const val MAX_FEED_GAP_MS = 12L * 60 * 60 * 1000

    private const val MINUTES_PER_DAY = 24 * 60
    private val FEED_TYPES = setOf(EntryType.BREAST, EntryType.BOTTLE)

    private data class Span(val start: Long, val end: Long)

    /** Null while fewer than [MIN_DAYS] days in the window have a valid sleep or feed. */
    fun compute(entries: List<LogEntry>, today: LocalDate, now: Instant, zone: ZoneId): Patterns? {
        val first = today.minusDays(WINDOW_DAYS.toLong())
        val from = TotalsEngine.dayRange(first, zone).start.toEpochMilli()
        val to = TotalsEngine.dayRange(today, zone).start.toEpochMilli()

        val sleeps = mergeSpans(
            entries.filter { it.type == EntryType.SLEEP }
                .mapNotNull { e -> e.endAt?.takeIf { it > e.startAt }?.let { Span(e.startAt, it) } },
        ).filter { it.start in from until to } // after merging, so last night keeps its morning part
        val feeds = entries.filter { it.type in FEED_TYPES && (it.endAt ?: Long.MIN_VALUE) >= it.startAt && it.startAt in from until to }
            .map { it.startAt }
            .sorted()

        val daysWithData = (sleeps.map { it.start } + feeds).map { localDate(it, zone) }.toSet()
        if (daysWithData.size < MIN_DAYS) return null

        val nowMs = now.toEpochMilli()
        val nights = (0 until WINDOW_DAYS).mapNotNull { offset ->
            val day = first.plusDays(offset.toLong())
            val nightStart = day.atTime(NIGHT_START_HOUR, 0).atZone(zone).toInstant().toEpochMilli()
            val nightEnd = day.plusDays(1).atTime(NIGHT_END_HOUR, 0).atZone(zone).toInstant().toEpochMilli()
            if (nightEnd > nowMs) return@mapNotNull null
            sleeps.filter { it.start in nightStart until nightEnd }.maxByOrNull { it.end - it.start }
        }

        val intervals = feeds.zipWithNext { a, b -> b - a }.filter { it in 1..MAX_FEED_GAP_MS }
        val firstFeeds = feeds.groupBy { localDate(it, zone) }.values.map { minuteOfDay(it.first(), zone) }

        return Patterns(
            avgLongestSleepMs = nights.takeIf { it.isNotEmpty() }?.let { n -> n.sumOf { it.end - it.start } / n.size },
            avgFeedIntervalMs = intervals.takeIf { it.isNotEmpty() }?.let { it.sum() / it.size },
            typicalFirstFeedMinute = median(firstFeeds),
            typicalBedtimeMinute = median(nights.map { minuteOfDay(it.start, zone) }),
        )
    }

    /** Sorted spans with every overlapping or touching pair joined into one. */
    private fun mergeSpans(spans: List<Span>): List<Span> {
        val merged = ArrayList<Span>()
        for (s in spans.sortedBy { it.start }) {
            val last = merged.lastOrNull()
            if (last != null && s.start <= last.end) merged[merged.lastIndex] = Span(last.start, maxOf(last.end, s.end)) else merged += s
        }
        return merged
    }

    /** Middle value, or the mean of the two middle ones (rounded down). Null for an empty list. */
    private fun median(values: List<Int>): Int? {
        if (values.isEmpty()) return null
        val sorted = values.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) / 2
    }

    private fun localDate(ms: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()

    private fun minuteOfDay(ms: Long, zone: ZoneId): Int {
        val t = Instant.ofEpochMilli(ms).atZone(zone).toLocalTime()
        return (t.hour * 60 + t.minute).coerceIn(0, MINUTES_PER_DAY - 1)
    }
}
