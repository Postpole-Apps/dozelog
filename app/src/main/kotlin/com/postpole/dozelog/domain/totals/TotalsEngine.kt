package com.postpole.dozelog.domain.totals

import com.postpole.dozelog.data.db.BreastSegment
import com.postpole.dozelog.data.db.DiaperKind
import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.data.db.LogEntry
import com.postpole.dozelog.data.db.Side
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Half-open time range `[start, end)`. */
data class TimeRange(val start: Instant, val end: Instant)

enum class FeedMeasure { FROM_START, FROM_END }

data class DayTotals(
    val feeds: Int,
    val breastLeftMs: Long,
    val breastRightMs: Long,
    val bottleMl: Double,
    val pumpMl: Double,
    val pumpMs: Long,
    val sleepMs: Long,
    val longestSleepMs: Long,
    val diapersByKind: Map<DiaperKind, Int>,
)

data class BreastDuration(val totalMs: Long, val leftMs: Long, val rightMs: Long, val wallClockMs: Long)

/**
 * The maths behind every number the app shows. Pure Kotlin: no Android types, no clock of its own.
 *
 * Rules: the local day is the given zone's calendar day (so a day is 23 or 25 h across DST); running
 * timers (`endAt == null`) are excluded from every total; entries are attributed to the day their
 * `startAt` falls on, except sleep, which is split at midnight.
 */
object TotalsEngine {
    private val FEED_TYPES = setOf(EntryType.BREAST, EntryType.BOTTLE)

    /** `[00:00, 24:00)` of [day] in [zone]. */
    fun dayRange(day: LocalDate, zone: ZoneId): TimeRange =
        TimeRange(day.atStartOfDay(zone).toInstant(), day.plusDays(1).atStartOfDay(zone).toInstant())

    fun dayTotals(
        entries: List<LogEntry>,
        segments: List<BreastSegment>,
        day: LocalDate,
        zone: ZoneId,
    ): DayTotals {
        val range = dayRange(day, zone)
        val from = range.start.toEpochMilli()
        val to = range.end.toEpochMilli()
        val completed = entries.filter { it.endAt != null }
        val started = completed.filter { it.startAt in from until to }
        val segmentsByEntry = segments.groupBy { it.entryId }

        val breast = started.filter { it.type == EntryType.BREAST }
            .map { breastDuration(it, segmentsByEntry[it.id].orEmpty()) }
        val pumps = started.filter { it.type == EntryType.PUMP }
        val sleeps = completed.filter { it.type == EntryType.SLEEP && overlapMs(it, from, to) > 0 }

        return DayTotals(
            feeds = started.count { it.type in FEED_TYPES },
            breastLeftMs = breast.sumOf { it.leftMs },
            breastRightMs = breast.sumOf { it.rightMs },
            bottleMl = started.filter { it.type == EntryType.BOTTLE }.sumOf { safeMl(it.amountMl) },
            pumpMl = pumps.sumOf(::pumpVolumeMl),
            pumpMs = pumps.sumOf(::pumpDurationMs),
            sleepMs = sleeps.sumOf { overlapMs(it, from, to) },
            longestSleepMs = sleeps.maxOfOrNull { (it.endAt!! - it.startAt).coerceAtLeast(0L) } ?: 0L,
            diapersByKind = started.filter { it.type == EntryType.DIAPER }
                .mapNotNull { it.diaperKind }
                .groupingBy { it }
                .eachCount(),
        )
    }

    /**
     * Breastfeed duration = Σ segment durations − `pausedMs`; per side = Σ that side's segments.
     * A pause that sits between two segments is already a gap, so it needs no `pausedMs`. Running
     * segments are skipped. [BreastDuration.wallClockMs] is first start to last end.
     */
    fun breastDuration(entry: LogEntry, segments: List<BreastSegment>): BreastDuration {
        val done = segments.filter { it.endAt != null }
        // A segment that ends before it starts counts as zero length.
        fun sum(side: Side?) =
            done.filter { side == null || it.side == side }.sumOf { (it.endAt!! - it.startAt).coerceAtLeast(0L) }
        val wall = if (done.isEmpty()) 0L else (done.maxOf { it.endAt!! } - done.minOf { it.startAt }).coerceAtLeast(0L)
        return BreastDuration(
            totalMs = (sum(null) - entry.pausedMs).coerceAtLeast(0L),
            leftMs = sum(Side.LEFT),
            rightMs = sum(Side.RIGHT),
            wallClockMs = wall,
        )
    }

    /** end − start − paused. A BOTH session is one span, so it counts once. */
    fun pumpDurationMs(entry: LogEntry): Long {
        val end = entry.endAt ?: return 0L
        return (end - entry.startAt - entry.pausedMs).coerceAtLeast(0L)
    }

    /** left + right, or `amountMl` when it was entered as a total. */
    fun pumpVolumeMl(entry: LogEntry): Double =
        if (entry.pumpLeftMl != null || entry.pumpRightMl != null) {
            safeMl(entry.pumpLeftMl) + safeMl(entry.pumpRightMl)
        } else {
            safeMl(entry.amountMl)
        }

    /** Null, NaN, infinite and negative amounts count as zero, so no bad number reaches a formatter. */
    private fun safeMl(ml: Double?): Double = if (ml == null || !ml.isFinite() || ml < 0.0) 0.0 else ml

    /** The most recent completed BREAST or BOTTLE entry (pump and solids are not feeds). */
    fun lastCompletedFeed(entries: List<LogEntry>): LogEntry? =
        entries.filter { it.type in FEED_TYPES && it.endAt != null }.maxWithOrNull(compareBy({ it.startAt }, { it.id }))

    /** Now minus the last completed feed's start (or end, per [measure]). Null without a feed. */
    fun sinceLastFeed(entries: List<LogEntry>, now: Instant, measure: FeedMeasure = FeedMeasure.FROM_START): Duration? {
        val feed = lastCompletedFeed(entries) ?: return null
        val from = if (measure == FeedMeasure.FROM_END) feed.endAt!! else feed.startAt
        val d = Duration.between(Instant.ofEpochMilli(from), now)
        return if (d.isNegative) Duration.ZERO else d
    }

    /** Start of the last completed feed, ignoring a feed that is still running. */
    fun previousFeedAt(entries: List<LogEntry>): Instant? =
        lastCompletedFeed(entries)?.let { Instant.ofEpochMilli(it.startAt) }

    /** Start-to-start minutes between consecutive completed feeds, oldest first. Absolute time, so DST-safe. */
    fun feedIntervalsMinutes(entries: List<LogEntry>): List<Long> =
        entries.filter { it.type in FEED_TYPES && it.endAt != null }
            .sortedWith(compareBy({ it.startAt }, { it.id }))
            .zipWithNext { a, b -> Duration.ofMillis(b.startAt - a.startAt).toMinutes() }

    private fun overlapMs(entry: LogEntry, from: Long, to: Long): Long {
        val end = entry.endAt ?: return 0L
        return (minOf(end, to) - maxOf(entry.startAt, from)).coerceAtLeast(0L)
    }
}
