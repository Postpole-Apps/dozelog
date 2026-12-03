package com.postpole.dozelog.domain.totals

import com.postpole.dozelog.data.db.BreastSegment
import com.postpole.dozelog.data.db.DiaperKind
import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.data.db.LogEntry
import com.postpole.dozelog.data.db.Side
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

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
) {
    val breastMs: Long get() = breastLeftMs + breastRightMs
}

/**
 * Pure maths over log rows. All day boundaries use absolute epoch time in [zone] (the device's
 * current zone), so midnight and DST days are correct. `zoneOffsetMin` on rows is display-only.
 * Timers with no end ([isRunning]) are excluded from every figure. Soft-deleted rows are ignored.
 */
class TotalsEngine(
    entries: List<LogEntry>,
    segments: List<BreastSegment>,
    private val zone: ZoneId,
    private val now: Instant,
) {
    private val entries = entries.filter { !it.deleted }
    private val segmentsByEntry = segments.filter { !it.deleted }.groupBy { it.entryId }

    /** Completed breast and bottle entries, oldest start first. Pump and solids are not feeds. */
    private val completedFeeds: List<LogEntry> = this.entries
        .filter { it.type.isFeed() && !it.isRunning() }
        .sortedBy { it.startAt }

    fun dayTotals(day: LocalDate): DayTotals {
        val dayStart = day.atStartOfDay(zone).toInstant().toEpochMilli()
        val dayEnd = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val done = entries.filter { !it.isRunning() }
        val startingToday = done.filter { it.startAt in dayStart until dayEnd }

        var left = 0L
        var right = 0L
        startingToday.filter { it.type == EntryType.BREAST }.forEach { entry ->
            val own = segmentsByEntry[entry.id].orEmpty().filter { it.endAt != null }
            left += own.filter { it.side == Side.LEFT }.sumOf { it.durationMs() }
            right += own.filter { it.side == Side.RIGHT }.sumOf { it.durationMs() }
        }

        val pumps = startingToday.filter { it.type == EntryType.PUMP }
        val sleeps = done.filter { it.type == EntryType.SLEEP }
        val sleepOverlaps = sleeps.map { overlapMs(it.startAt, it.endAt!!, dayStart, dayEnd) }

        return DayTotals(
            feeds = startingToday.count { it.type.isFeed() },
            breastLeftMs = left,
            breastRightMs = right,
            bottleMl = startingToday.filter { it.type == EntryType.BOTTLE }.sumOf { it.amountMl ?: 0.0 },
            pumpMl = pumps.sumOf { pumpVolumeMl(it) },
            // A BOTH session is one span of time, counted once.
            pumpMs = pumps.sumOf { (it.endAt!! - it.startAt - it.pausedMs).coerceAtLeast(0) },
            sleepMs = sleepOverlaps.sum(),
            longestSleepMs = sleeps.filterIndexed { i, _ -> sleepOverlaps[i] > 0 }
                .maxOfOrNull { it.endAt!! - it.startAt } ?: 0L,
            diapersByKind = DiaperKind.entries.associateWith { kind ->
                startingToday.count { it.type == EntryType.DIAPER && it.diaperKind == kind }
            },
        )
    }

    /** The most recent completed feed. A running feed timer is never it. */
    fun lastCompletedFeed(): LogEntry? = completedFeeds.lastOrNull()

    /** now − start of the last completed feed (or its end if [fromEnd]). Null with no feed yet. */
    fun sinceLastFeedMs(fromEnd: Boolean = false): Long? {
        val feed = lastCompletedFeed() ?: return null
        val from = if (fromEnd) feed.endAt ?: feed.startAt else feed.startAt
        return (now.toEpochMilli() - from).coerceAtLeast(0)
    }

    /** Clock time of the last completed feed, shown while a feed timer is running. */
    fun previousFeedClockTime(): LocalTime? =
        lastCompletedFeed()?.let { Instant.ofEpochMilli(it.startAt).atZone(zone).toLocalTime() }

    /** Start-to-start minutes between consecutive completed feeds, oldest first. */
    fun feedIntervalsMinutes(): List<Long> =
        completedFeeds.zipWithNext { a, b -> (b.startAt - a.startAt) / MS_PER_MINUTE }

    /** Wall-clock span of a breastfeed (first segment start to last segment end), reported apart from duration. */
    fun breastWallClockSpanMs(entry: LogEntry): Long {
        val own = segmentsByEntry[entry.id].orEmpty().filter { it.endAt != null }
        if (own.isEmpty()) return 0L
        return own.maxOf { it.endAt!! } - own.minOf { it.startAt }
    }

    /**
     * Total breastfeed time: the sum of the segments, whose gaps are the pauses. A pause therefore
     * never counts and the sides add up to the total (L5 + pause 2 + R7 + L3 = 15, L8, R7).
     */
    fun breastDurationMs(entry: LogEntry): Long =
        segmentsByEntry[entry.id].orEmpty().filter { it.endAt != null }.sumOf { it.durationMs() }

    fun breastDurationMs(entry: LogEntry, side: Side): Long =
        segmentsByEntry[entry.id].orEmpty().filter { it.endAt != null && it.side == side }.sumOf { it.durationMs() }

    private fun pumpVolumeMl(entry: LogEntry): Double =
        entry.amountMl ?: ((entry.pumpLeftMl ?: 0.0) + (entry.pumpRightMl ?: 0.0))

    private fun BreastSegment.durationMs(): Long = (endAt!! - startAt).coerceAtLeast(0)

    private fun overlapMs(start: Long, end: Long, from: Long, to: Long): Long =
        (minOf(end, to) - maxOf(start, from)).coerceAtLeast(0)

    private fun EntryType.isFeed() = this == EntryType.BREAST || this == EntryType.BOTTLE

    private companion object {
        const val MS_PER_MINUTE = 60_000L
    }
}

/** A timer type (breast, pump, sleep) with no end yet. Bottle, diaper, solids and note are instant. */
fun LogEntry.isRunning(): Boolean = endAt == null && type in TIMED_TYPES

private val TIMED_TYPES = setOf(EntryType.BREAST, EntryType.PUMP, EntryType.SLEEP)
