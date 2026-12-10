package com.postpole.dozelog.domain.timer

import com.postpole.dozelog.data.db.BreastSegment
import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.data.db.LogEntry
import com.postpole.dozelog.data.db.Side

/** A running (or paused) timer with everything its elapsed time is computed from. */
data class RunningTimer(
    val entry: LogEntry,
    val segments: List<BreastSegment> = emptyList(),
    /** Pump only: when the pause began (epoch ms), from `pump_paused_at:<entryId>`. Null while running. */
    val pausedAt: Long? = null,
)

/** What a timer shows at one moment. Computed, never stored. */
data class TimerSnapshot(
    val elapsedMs: Long,
    val leftMs: Long,
    val rightMs: Long,
    /** The side that is running right now (breastfeed only). */
    val openSide: Side?,
    /** The side of the most recent segment (breastfeed only). */
    val lastSide: Side?,
    val paused: Boolean,
    /** The "Still running?" hint, also set when the wall clock went backwards. */
    val hint: Boolean,
)

/**
 * Elapsed time for running timers. Pure: the caller passes `now`, taken from an injected clock.
 * Only `startAt` and the segment / pause boundaries are stored; nothing here is ever ticked into storage.
 */
object TimerEngine {
    const val FEED_HINT_MS = 4 * 60 * 60 * 1000L
    const val SLEEP_HINT_MS = 14 * 60 * 60 * 1000L

    /** One feed-or-pump timer and one sleep timer may run at once for a baby. */
    enum class Family { FEED, SLEEP }

    fun familyOf(type: EntryType): Family? = when (type) {
        EntryType.BREAST, EntryType.PUMP -> Family.FEED
        EntryType.SLEEP -> Family.SLEEP
        else -> null
    }

    fun hintThresholdMs(type: EntryType): Long = if (type == EntryType.SLEEP) SLEEP_HINT_MS else FEED_HINT_MS

    /** True from exactly the threshold: 3 h 59 m is no hint, 4 h 0 m is. A clock set back also shows it. */
    fun hint(type: EntryType, startAt: Long, now: Long): Boolean =
        now < startAt || now - startAt >= hintThresholdMs(type)

    fun snapshot(timer: RunningTimer, now: Long): TimerSnapshot = when (timer.entry.type) {
        EntryType.BREAST -> breast(timer, now)
        EntryType.PUMP -> pump(timer, now)
        else -> simple(timer, now)
    }

    private fun simple(timer: RunningTimer, now: Long): TimerSnapshot = TimerSnapshot(
        elapsedMs = (now - timer.entry.startAt).coerceAtLeast(0L),
        leftMs = 0, rightMs = 0, openSide = null, lastSide = null, paused = false,
        hint = hint(timer.entry.type, timer.entry.startAt, now),
    )

    private fun pump(timer: RunningTimer, now: Long): TimerSnapshot {
        val entry = timer.entry
        val pausedFor = timer.pausedAt?.let { now - it } ?: 0L
        val elapsed = now - entry.startAt - entry.pausedMs - pausedFor
        return TimerSnapshot(
            elapsedMs = elapsed.coerceAtLeast(0L),
            leftMs = 0, rightMs = 0, openSide = null, lastSide = null,
            paused = timer.pausedAt != null,
            hint = hint(entry.type, entry.startAt, now),
        )
    }

    private fun breast(timer: RunningTimer, now: Long): TimerSnapshot {
        var left = 0L
        var right = 0L
        var open: Side? = null
        var backwards = now < timer.entry.startAt
        for (segment in timer.segments) {
            val end = segment.endAt ?: now
            if (end < segment.startAt) backwards = true
            val length = (end - segment.startAt).coerceAtLeast(0L)
            if (segment.side == Side.LEFT) left += length else right += length
            if (segment.endAt == null) open = segment.side
        }
        val last = timer.segments.maxWithOrNull(compareBy({ it.startAt }, { it.id }))?.side
        return TimerSnapshot(
            elapsedMs = left + right,
            leftMs = left,
            rightMs = right,
            openSide = open,
            lastSide = last,
            paused = open == null,
            hint = backwards || hint(timer.entry.type, timer.entry.startAt, now),
        )
    }
}
