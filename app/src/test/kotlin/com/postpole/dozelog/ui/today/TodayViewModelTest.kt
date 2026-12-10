package com.postpole.dozelog.ui.today

import com.postpole.dozelog.ads.until
import com.postpole.dozelog.data.DAY
import com.postpole.dozelog.data.HOUR
import com.postpole.dozelog.data.MIN
import com.postpole.dozelog.data.T0
import com.postpole.dozelog.data.logEntry
import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.domain.totals.TotalsEngine
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.ZoneOffset

/** T0 is 2027-01-15 08:00 UTC; the fixed zone is UTC. */
@RunWith(RobolectricTestRunner::class)
class TodayViewModelTest {
    @get:Rule val tmp = TemporaryFolder()

    private var harness: TodayHarness? = null

    private fun harness(is24Hour: Boolean = true) = TodayHarness(tmp.newFolder(), is24Hour = is24Hour).also {
        harness = it
        it.addBaby()
    }

    @After fun tearDown() = harness?.close() ?: Unit

    @Test
    fun sinceLastFeedIs2h48mForABottle168MinutesAgo() {
        val h = harness()
        h.feed("f1", minutesAgo = 168)
        runBlocking { until { h.vm.state.value.chips.feedText == "2h 48m" } }
        assertFalse(h.vm.state.value.chips.feedPrevious)
    }

    @Test
    fun noFeedMeansNoData() {
        val h = harness()
        // Wait for the state built for the baby, not the empty one the view model emits before it exists.
        runBlocking { until { h.vm.state.value.loaded && h.vm.state.value.baby != null } }
        assertNull(h.vm.state.value.chips.feedText)
        assertNull(h.vm.state.value.chips.diaperText)
        assertNull(h.vm.state.value.chips.sleepText)
        assertTrue(h.vm.state.value.firstRun)
    }

    @Test
    fun runningFeedShowsPreviousFeedClockTimeIn24And12Hour() {
        val h = harness()
        // 23:52 the evening before; a breastfeed is running since 07:55.
        h.add(logEntry("prev", startAt = T0 - 8 * HOUR - 8 * MIN, endAt = T0 - 8 * HOUR - 8 * MIN))
        h.add(logEntry("run", type = EntryType.BREAST, startAt = T0 - 5 * MIN, endAt = null))
        runBlocking { until { h.vm.state.value.chips.feedText == "23:52" } }
        assertTrue(h.vm.state.value.chips.feedPrevious)
        assertFalse("the timeline is hidden while a feed timer runs", h.vm.state.value.showTimeline)

        h.is24Hour = false
        h.advance(MIN)
        runBlocking { until { h.vm.state.value.chips.feedText == "11:52 PM" } }
    }

    @Test
    fun awakeForVersusAsleepFor() {
        val h = harness()
        h.add(logEntry("s1", type = EntryType.SLEEP, startAt = T0 - 3 * HOUR, endAt = T0 - 90 * MIN))
        runBlocking { until { h.vm.state.value.chips.sleepText == "1h 30m" } }
        assertFalse(h.vm.state.value.chips.asleep)

        h.add(logEntry("s2", type = EntryType.SLEEP, startAt = T0 - 20 * MIN, endAt = null))
        runBlocking { until { h.vm.state.value.chips.asleep } }
        assertEquals("20m", h.vm.state.value.chips.sleepText)
    }

    @Test
    fun lastDiaperChip() {
        val h = harness()
        h.diaper("d1", minutesAgo = 40)
        runBlocking { until { h.vm.state.value.chips.diaperText == "40m" } }
    }

    @Test
    fun totalsEqualTotalsEngine() {
        val h = harness()
        h.feed("f1", minutesAgo = 60)
        h.feed("f2", minutesAgo = 120)
        h.diaper("d1", minutesAgo = 30)
        h.add(logEntry("s1", type = EntryType.SLEEP, startAt = T0 - 5 * HOUR, endAt = T0 - 3 * HOUR))
        // All four rows are written; wait for the state that has seen every one of them, not an earlier emission.
        val expected = TotalsEngine.dayTotals(h.allEntries(), emptyList(), h.vm.today(), ZoneOffset.UTC)
        runBlocking { until { h.vm.state.value.totals == expected } }
        assertEquals(expected, h.vm.state.value.totals)
        assertEquals(100.0 + 100.0, h.vm.state.value.totals.bottleMl, 0.0)
        assertEquals(2 * HOUR, h.vm.state.value.totals.sleepMs)
    }

    @Test
    fun theMinuteTickerUpdatesTheValues() {
        val h = harness()
        h.feed("f1", minutesAgo = 168)
        runBlocking { until { h.vm.state.value.chips.feedText == "2h 48m" } }
        h.advance(MIN)
        runBlocking { until { h.vm.state.value.chips.feedText == "2h 49m" } }
    }

    @Test
    fun midnightSwitchesToTheNewDayOnTheNextTick() {
        val h = harness()
        h.feed("f1", minutesAgo = 60)
        runBlocking { until { h.vm.state.value.totals.feeds == 1 } }
        h.advance(DAY)
        runBlocking { until { h.vm.state.value.totals.feeds == 0 } }
        assertEquals(h.vm.today(), h.vm.state.value.day)
    }

    @Test
    fun switchingBabiesSwapsAllTheData() {
        val h = harness()
        h.addBaby("baby-2", "Second")
        h.feed("a1", minutesAgo = 168, babyId = "baby-1")
        h.add(logEntry("b1", babyId = "baby-2", type = EntryType.BOTTLE, startAt = T0 - 30 * MIN, amountMl = 50.0))
        h.add(logEntry("b2", babyId = "baby-2", type = EntryType.BOTTLE, startAt = T0 - 40 * MIN, amountMl = 50.0))
        runBlocking { until { h.vm.state.value.chips.feedText == "2h 48m" } }
        assertEquals("baby-1", h.vm.state.value.baby?.id)
        assertEquals(1, h.vm.state.value.totals.feeds)

        h.vm.selectBaby("baby-2")
        runBlocking { until { h.vm.state.value.baby?.id == "baby-2" && h.vm.state.value.chips.feedText == "30m" } }
        assertEquals(2, h.vm.state.value.totals.feeds)
        assertEquals(100.0, h.vm.state.value.totals.bottleMl, 0.0)
    }

    @Test
    fun anArchivedCurrentBabyFallsBackToTheFirstActiveBaby() {
        val h = harness()
        h.addBaby("baby-2", "Second")
        h.vm.selectBaby("baby-2")
        runBlocking { until { h.vm.state.value.baby?.id == "baby-2" } }
        runBlocking { h.env.babies.archive("baby-2") }
        runBlocking { until { h.vm.state.value.baby?.id == "baby-1" } }
    }
}
