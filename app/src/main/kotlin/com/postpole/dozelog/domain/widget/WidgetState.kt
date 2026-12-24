package com.postpole.dozelog.domain.widget

import com.postpole.dozelog.data.db.Baby
import com.postpole.dozelog.data.db.BreastSegment
import com.postpole.dozelog.data.db.LogEntry
import com.postpole.dozelog.domain.timer.TimerSnapshot
import com.postpole.dozelog.domain.totals.TotalsEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.retryWhen
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

/** What the home-screen widget shows. Pure data: no Android types, and none of it goes to analytics. */
sealed interface WidgetState {
    /** Free users: a "Pro" tile that opens the Pro screen. */
    data object Locked : WidgetState

    /** App lock is on: no baby data. Tapping opens the app, which shows its lock screen. */
    data object AppLocked : WidgetState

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

/**
 * Like [orEmptyOnFailure], but the flow keeps going: after a failure it emits the empty state, waits (1 s, doubling,
 * at most [maxBackoffMs]) and collects the source again, so live updates resume once the data is readable. Only the
 * first failure of a streak goes to [onError]. Cancellation is never swallowed.
 */
fun Flow<WidgetState>.retryingOnFailure(
    maxBackoffMs: Long = 60_000L,
    onError: (Throwable) -> Unit,
): Flow<WidgetState> = retryWhen { e, attempt ->
    if (e is CancellationException) return@retryWhen false
    if (attempt == 0L) onError(e)
    emit(WidgetState.NoBaby)
    delay(minOf(maxBackoffMs, 1_000L shl minOf(attempt, 16L).toInt()))
    true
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
    appLockOn: Boolean = false,
): WidgetState {
    if (appLockOn) return WidgetState.AppLocked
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
