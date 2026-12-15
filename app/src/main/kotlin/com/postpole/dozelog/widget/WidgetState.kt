package com.postpole.dozelog.widget

import com.postpole.dozelog.data.db.Baby
import com.postpole.dozelog.data.db.BreastSegment
import com.postpole.dozelog.data.db.LogEntry
import com.postpole.dozelog.domain.totals.TotalsEngine
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

/** What the home-screen widget shows. Pure data: the provider turns it into views. */
sealed interface WidgetState {
    /** Free users: the widget is a Pro feature and a tap opens the Pro screen. */
    data object Locked : WidgetState

    /** Pro, but there is no active baby yet. */
    data object NoBaby : WidgetState

    data class Content(
        val babyName: String,
        /** Time since the last completed feed, or null when none is logged. */
        val sinceLastFeed: Duration?,
        val feedsToday: Int,
        val sleepTodayMs: Long,
        val timerRunning: Boolean,
    ) : WidgetState
}

/**
 * The widget state for the current baby. Pure: no clock of its own. Pro is checked first, so a free user's
 * data never reaches the widget.
 */
fun buildWidgetState(
    isPro: Boolean,
    baby: Baby?,
    entries: List<LogEntry>,
    segments: List<BreastSegment>,
    timerRunning: Boolean,
    now: Instant,
    zone: ZoneId,
): WidgetState {
    if (!isPro) return WidgetState.Locked
    if (baby == null) return WidgetState.NoBaby
    val totals = TotalsEngine.dayTotals(entries, segments, now.atZone(zone).toLocalDate(), zone)
    return WidgetState.Content(
        babyName = baby.name,
        sinceLastFeed = TotalsEngine.sinceLastFeed(entries, now),
        feedsToday = totals.feeds,
        sleepTodayMs = totals.sleepMs,
        timerRunning = timerRunning,
    )
}
