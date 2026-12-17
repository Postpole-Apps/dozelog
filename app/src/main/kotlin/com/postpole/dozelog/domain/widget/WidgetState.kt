package com.postpole.dozelog.domain.widget

import com.postpole.dozelog.data.db.Baby
import com.postpole.dozelog.data.db.BreastSegment
import com.postpole.dozelog.data.db.LogEntry
import com.postpole.dozelog.domain.timer.TimerSnapshot
import com.postpole.dozelog.domain.totals.TotalsEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

/** What the home-screen widget shows. Pure data: no Android types, and none of it goes to analytics. */
sealed interface WidgetState {
    /** Free users: a "Pro" tile that opens the Pro screen. */
    data object Locked : WidgetState

    /** Pro, but there is no active baby yet. */
    data object NoBaby : WidgetState

    data class Data(
        val babyName: String,
        /** Time since the last feed, or null when none is logged. */
        val sinceLastFeed: Duration?,
        val feedsToday: Int,
        val sleepTodayMs: Long,
        val timerRunning: Boolean,
    ) : WidgetState
}

/**
 * A failed read (Room, a missing or archived baby, anything) becomes the empty widget state instead of a crash:
 * the failure goes to [onError] once and the flow ends. Cancellation is never swallowed.
 */
fun Flow<WidgetState>.orEmptyOnFailure(onError: (Throwable) -> Unit): Flow<WidgetState> = catch { e ->
    if (e is CancellationException) throw e
    onError(e)
    emit(WidgetState.NoBaby)
}

/** Builds the widget state from one baby's recent entries. Pure: no clock of its own. */
fun buildWidgetState(
    isPro: Boolean,
    baby: Baby?,
    entries: List<LogEntry>,
    segments: List<BreastSegment>,
    timers: List<TimerSnapshot>,
    now: Instant,
    zone: ZoneId,
): WidgetState {
    if (!isPro) return WidgetState.Locked
    if (baby == null) return WidgetState.NoBaby
    val totals = TotalsEngine.dayTotals(entries, segments, now.atZone(zone).toLocalDate(), zone)
    return WidgetState.Data(
        babyName = baby.name,
        sinceLastFeed = TotalsEngine.sinceLastFeed(entries, now),
        feedsToday = totals.feeds,
        sleepTodayMs = totals.sleepMs,
        timerRunning = timers.any { it.babyId == baby.id },
    )
}
