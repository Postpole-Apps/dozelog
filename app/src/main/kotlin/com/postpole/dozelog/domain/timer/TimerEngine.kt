package com.postpole.dozelog.domain.timer

import com.postpole.dozelog.data.db.BreastSegment
import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.data.db.LogEntry
import com.postpole.dozelog.data.db.Side

enum class TimerKind(val entryType: EntryType) {
    BREAST(EntryType.BREAST),
    PUMP(EntryType.PUMP),
    SLEEP(EntryType.SLEEP),
    ;

    /** Breastfeed and pump share one slot per baby; sleep has its own. */
    val isFeedOrPump: Boolean get() = this != SLEEP

    companion object {
        fun of(type: EntryType): TimerKind? = entries.firstOrNull { it.entryType == type }
        fun fromWire(value: String?): TimerKind? = entries.firstOrNull { it.name.equals(value, ignoreCase = true) }
    }
}

/**
 * A running (or paused) timer as stored: the entry (`endAt == null`), its live segments (breastfeed only) and,
 * for a paused pump, the epoch-ms `pump_paused_at:<entryId>` value from the settings DataStore.
 */
data class TimerSnapshot(
    val entry: LogEntry,
    val segments: List<BreastSegment> = emptyList(),
    val pausedAt: Long? = null,
) {
    val id: String get() = entry.id
    val babyId: String get() = entry.babyId
    val kind: TimerKind get() = requireNotNull(TimerKind.of(entry.type)) { "Not a timer entry" }
}

/** What Stop & save does next. */
enum class StopStep { SAVE_NOW, END_TIME_SHEET, PUMP_VOLUME_SHEET }

/** The decision when a timer is asked to start. */
sealed interface StartDecision {
    data object Start : StartDecision

    /** A feed or pump timer already runs for this baby: ask to stop and save it first. */
    data class AskReplace(val running: TimerSnapshot) : StartDecision

    /** A sleep timer already runs for this baby: nothing to start. */
    data class AlreadyRunning(val running: TimerSnapshot) : StartDecision
}

/** Pure timer maths. Elapsed time is always computed from `now`; nothing here ticks or stores. */
object TimerEngine {
    const val FEED_HINT_MS = 4 * 60 * 60 * 1000L
    const val SLEEP_HINT_MS = 14 * 60 * 60 * 1000L

    private fun span(startAt: Long, endAt: Long): Long = (endAt - startAt).coerceAtLeast(0)

    /** The segment that is still open, or null when paused (breastfeed). */
    fun openSegment(s: TimerSnapshot): BreastSegment? = s.segments.lastOrNull { it.endAt == null }

    /** Paused: a breastfeed with no open segment, or a pump with a `pausedAt`. Sleep never pauses. */
    fun isPaused(s: TimerSnapshot): Boolean = when (s.kind) {
        TimerKind.BREAST -> openSegment(s) == null
        TimerKind.PUMP -> s.pausedAt != null
        TimerKind.SLEEP -> false
    }

    /** The side that is running now, or null while paused. */
    fun runningSide(s: TimerSnapshot): Side? = openSegment(s)?.side

    /** The side of the most recent segment, open or closed. */
    fun lastSide(s: TimerSnapshot): Side? = s.segments.maxWithOrNull(compareBy({ it.startAt }, { it.id }))?.side

    /** Time spent on [side]: closed segments plus the open one, up to [now]. */
    fun sideMs(s: TimerSnapshot, side: Side, now: Long): Long =
        s.segments.filter { it.side == side }.sumOf { span(it.startAt, it.endAt ?: now) }

    fun elapsedMs(s: TimerSnapshot, now: Long): Long = when (s.kind) {
        TimerKind.BREAST -> s.segments.sumOf { span(it.startAt, it.endAt ?: now) }
        TimerKind.PUMP -> {
            val pausedNow = s.pausedAt?.let { span(it, now) } ?: 0L
            (now - s.entry.startAt - s.entry.pausedMs - pausedNow).coerceAtLeast(0)
        }
        TimerKind.SLEEP -> span(s.entry.startAt, now)
    }

    /** Wall time since the timer started. Negative when the user moved the clock back. */
    private fun wallMs(s: TimerSnapshot, now: Long): Long = now - s.entry.startAt

    /** The "Still running?" hint: feed or pump at 4 h, sleep at 14 h, or a clock moved back past the start. */
    fun isForgotten(s: TimerSnapshot, now: Long): Boolean = isForgotten(s.kind, s.entry.startAt, now)

    fun isForgotten(kind: TimerKind, startAt: Long, now: Long): Boolean {
        val wall = now - startAt
        return wall < 0 || wall >= if (kind == TimerKind.SLEEP) SLEEP_HINT_MS else FEED_HINT_MS
    }

    fun stopStep(s: TimerSnapshot, now: Long): StopStep = when {
        s.kind == TimerKind.PUMP -> StopStep.PUMP_VOLUME_SHEET
        isForgotten(s, now) && wallMs(s, now) >= 0 -> StopStep.END_TIME_SHEET
        else -> StopStep.SAVE_NOW
    }

    /** Only one feed-or-pump timer and one sleep timer may run per baby. */
    fun startDecision(kind: TimerKind, runningForBaby: List<TimerSnapshot>): StartDecision {
        val clash = runningForBaby.firstOrNull { it.kind.isFeedOrPump == kind.isFeedOrPump }
        return when {
            clash == null -> StartDecision.Start
            kind.isFeedOrPump -> StartDecision.AskReplace(clash)
            else -> StartDecision.AlreadyRunning(clash)
        }
    }

    /** The latest moment at or before [nowMs] whose local clock time is [picked]: today, or yesterday if later than now. */
    fun resolveEndAt(picked: java.time.LocalTime, nowMs: Long, zone: java.time.ZoneId): Long {
        val now = java.time.Instant.ofEpochMilli(nowMs).atZone(zone)
        val today = now.toLocalDate().atTime(picked).atZone(zone)
        return (if (today.toInstant().toEpochMilli() > nowMs) today.minusDays(1) else today).toInstant().toEpochMilli()
    }

    /** An end time is valid when `start <= end <= now`. */
    fun isValidEnd(startAt: Long, endAt: Long, now: Long): Boolean = endAt in startAt..now
}
