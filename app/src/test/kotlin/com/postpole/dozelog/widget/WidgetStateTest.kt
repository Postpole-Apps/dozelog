package com.postpole.dozelog.widget

import com.postpole.dozelog.data.DAY
import com.postpole.dozelog.data.HOUR
import com.postpole.dozelog.data.MIN
import com.postpole.dozelog.data.T0
import com.postpole.dozelog.data.baby
import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.data.logEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

class WidgetStateTest {
    private val zone = ZoneOffset.UTC
    private val now = Instant.ofEpochMilli(T0)
    private val dayStart = T0 - T0 % DAY

    private fun build(
        isPro: Boolean = true,
        entries: List<com.postpole.dozelog.data.db.LogEntry> = emptyList(),
        timerRunning: Boolean = false,
        hasBaby: Boolean = true,
    ) = buildWidgetState(isPro, if (hasBaby) baby() else null, entries, emptyList(), timerRunning, now, zone)

    @Test
    fun freeUserGetsLockedStateWhateverTheData() {
        val feed = logEntry("f", type = EntryType.BOTTLE, startAt = T0 - HOUR, amountMl = 90.0)
        assertEquals(WidgetState.Locked, build(isPro = false, entries = listOf(feed), timerRunning = true))
        assertEquals(WidgetState.Locked, build(isPro = false, hasBaby = false))
    }

    @Test
    fun proWithoutBabyShowsNoBaby() {
        assertEquals(WidgetState.NoBaby, build(hasBaby = false))
    }

    @Test
    fun noEntriesShowsEmptyContent() {
        val state = build() as WidgetState.Content
        assertEquals("Test", state.babyName)
        assertEquals(null, state.sinceLastFeed)
        assertEquals(0, state.feedsToday)
        assertEquals(0L, state.sleepTodayMs)
        assertFalse(state.timerRunning)
    }

    @Test
    fun showsTimeSinceLastFeedFeedCountAndSleep() {
        val entries = listOf(
            logEntry("f1", type = EntryType.BOTTLE, startAt = T0 - 3 * HOUR, amountMl = 90.0),
            logEntry("f2", type = EntryType.BOTTLE, startAt = T0 - 30 * MIN, amountMl = 60.0),
            logEntry("s1", type = EntryType.SLEEP, startAt = T0 - 2 * HOUR, endAt = T0 - HOUR),
        )
        val state = build(entries = entries) as WidgetState.Content
        assertEquals(Duration.ofMinutes(30), state.sinceLastFeed)
        assertEquals(2, state.feedsToday)
        assertEquals(HOUR, state.sleepTodayMs)
    }

    @Test
    fun yesterdaysFeedsAreNotCountedButStillGiveTheTimeSince() {
        val entries = listOf(logEntry("f", type = EntryType.BOTTLE, startAt = dayStart - HOUR, amountMl = 90.0))
        val state = build(entries = entries) as WidgetState.Content
        assertEquals(0, state.feedsToday)
        assertTrue(state.sinceLastFeed!! > Duration.ofHours(1))
    }

    @Test
    fun runningTimerIsReportedAndExcludedFromTotals() {
        val running = logEntry("s", type = EntryType.SLEEP, startAt = T0 - HOUR, endAt = null)
        val state = build(entries = listOf(running), timerRunning = true) as WidgetState.Content
        assertTrue(state.timerRunning)
        assertEquals(0L, state.sleepTodayMs)
    }
}
