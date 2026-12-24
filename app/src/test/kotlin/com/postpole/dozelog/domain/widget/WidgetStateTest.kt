package com.postpole.dozelog.domain.widget

import com.postpole.dozelog.data.HOUR
import com.postpole.dozelog.data.MIN
import com.postpole.dozelog.data.T0
import com.postpole.dozelog.data.baby
import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.data.logEntry
import com.postpole.dozelog.domain.timer.TimerSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

/** T0 is 08:00 UTC on a Friday; "now" is 10:00 UTC, so the day started 10 h ago. */
class WidgetStateTest {
    private val now = Instant.ofEpochMilli(T0 + 2 * HOUR)
    private val zone = ZoneOffset.UTC
    private val baby = baby()

    private fun build(
        isPro: Boolean = true,
        entries: List<com.postpole.dozelog.data.db.LogEntry> = emptyList(),
        timers: List<TimerSnapshot> = emptyList(),
        hasBaby: Boolean = true,
        appLockOn: Boolean = false,
    ) = buildWidgetState(isPro, if (hasBaby) baby else null, entries, emptyList(), timers, now, zone, appLockOn)

    @Test
    fun appLockOnGivesTheLockedStateWithNoBabyData() {
        val feed = logEntry("f1", type = EntryType.BOTTLE, startAt = T0)
        assertEquals(WidgetState.AppLocked, build(entries = listOf(feed), appLockOn = true))
        assertEquals(WidgetState.AppLocked, build(hasBaby = false, appLockOn = true))
    }

    @Test
    fun appLockOffLeavesTheStatesUnchanged() {
        assertTrue(build(appLockOn = false) is WidgetState.Data)
        assertEquals(WidgetState.NoBaby, build(hasBaby = false, appLockOn = false))
        assertEquals(WidgetState.Locked, build(isPro = false, appLockOn = false))
    }

    @Test
    fun freeUsersGetTheLockedStateEvenWithData() {
        val feed = logEntry("f1", type = EntryType.BOTTLE, startAt = T0)
        assertEquals(WidgetState.Locked, build(isPro = false, entries = listOf(feed)))
        assertEquals(WidgetState.Locked, build(isPro = false, hasBaby = false))
    }

    @Test
    fun proWithoutABabyShowsTheEmptyState() {
        assertEquals(WidgetState.NoBaby, build(hasBaby = false))
    }

    @Test
    fun noEntriesGivesZeroTotalsAndNoLastFeed() {
        val state = build() as WidgetState.Data
        assertEquals("Test", state.babyName)
        assertNull(state.sinceLastFeed)
        assertEquals(0, state.feedsToday)
        assertEquals(0L, state.sleepTodayMs)
        assertFalse(state.timerRunning)
    }

    @Test
    fun showsTimeSinceLastFeedTodaysFeedsAndSleep() {
        val entries = listOf(
            logEntry("f1", type = EntryType.BOTTLE, startAt = T0 - 3 * HOUR),
            logEntry("f2", type = EntryType.BOTTLE, startAt = T0 + 30 * MIN),
            logEntry("s1", type = EntryType.SLEEP, startAt = T0 - 6 * HOUR, endAt = T0 - 4 * HOUR),
            logEntry("d1", type = EntryType.DIAPER, startAt = T0 + 90 * MIN),
        )
        val state = build(entries = entries) as WidgetState.Data
        assertEquals(Duration.ofMinutes(90), state.sinceLastFeed)
        assertEquals(2, state.feedsToday)
        assertEquals(2 * HOUR, state.sleepTodayMs)
    }

    @Test
    fun aRunningTimerForThisBabyIsReported() {
        val running = logEntry("t1", type = EntryType.SLEEP, startAt = T0 + HOUR, endAt = null)
        val state = build(entries = listOf(running), timers = listOf(TimerSnapshot(running))) as WidgetState.Data
        assertTrue(state.timerRunning)
        // A running timer is not a completed feed or sleep.
        assertEquals(0L, state.sleepTodayMs)
    }

    @Test
    fun anotherBabysTimerIsIgnored() {
        val other = logEntry("t2", babyId = "baby-2", type = EntryType.SLEEP, startAt = T0, endAt = null)
        assertFalse((build(timers = listOf(TimerSnapshot(other))) as WidgetState.Data).timerRunning)
    }
}
