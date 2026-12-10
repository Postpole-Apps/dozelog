package com.postpole.dozelog.ui.today

import com.postpole.dozelog.data.HOUR
import com.postpole.dozelog.data.MIN
import com.postpole.dozelog.data.T0
import com.postpole.dozelog.data.baby
import com.postpole.dozelog.data.db.DiaperKind
import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.data.db.LogEntry
import com.postpole.dozelog.data.logEntry as rawLogEntry
import com.postpole.dozelog.domain.format.formatClockTime
import com.postpole.dozelog.domain.format.formatDuration
import com.postpole.dozelog.domain.format.formatDurationMs
import com.postpole.dozelog.domain.totals.TotalsEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Duration
import java.time.Instant
import java.util.Locale

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class TodayViewModelTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var env: TodayTestEnv
    private lateinit var vm: TodayViewModel

    @Before fun setUp() {
        Dispatchers.setMain(Dispatchers.Default)
        env = TodayTestEnv(tmp.root)
        runBlocking { env.seedBaby("a") }
        vm = env.viewModel()
    }

    @After fun tearDown() {
        env.close()
        Dispatchers.resetMain()
    }

    /** The shared entry builder, for baby "a" unless a test says otherwise. */
    private fun logEntry(
        id: String,
        babyId: String = "a",
        type: EntryType = EntryType.BOTTLE,
        startAt: Long = T0,
        endAt: Long? = startAt,
        amountMl: Double? = null,
    ): LogEntry = rawLogEntry(id, babyId, type, startAt, endAt, amountMl)

    private suspend fun state(condition: (TodayUiState) -> Boolean = { true }) =
        vm.state.firstMatching { !it.loading && it.baby != null && condition(it) }

    @Test
    fun sinceLastFeedReadsTwoHoursFortyEightForABottle168MinutesAgo() = runBlocking {
        env.db.entries.insert(logEntry("f", type = EntryType.BOTTLE, startAt = T0 - 168 * MIN, endAt = T0 - 168 * MIN, amountMl = 90.0))

        val s = state { it.sinceFeed != null }

        assertEquals("2h 48m", formatDuration(s.sinceFeed!!))
        assertEquals(false, s.feedTimerRunning)
    }

    @Test
    fun noFeedMeansNoValue() = runBlocking {
        val s = state()
        assertNull(s.sinceFeed)
        assertNull(s.lastDiaperAgo)
        assertNull(s.awakeFor)
        assertTrue(s.firstRun)
    }

    @Test
    fun aRunningFeedSwitchesChipOneToThePreviousFeedClockTime() = runBlocking {
        // The last completed feed started yesterday at 23:52 (08:00 minus 8 h 8 min).
        env.db.entries.insert(logEntry("done", type = EntryType.BOTTLE, startAt = T0 - 8 * HOUR - 8 * MIN, endAt = T0 - 8 * HOUR - 8 * MIN, amountMl = 100.0))
        env.db.entries.insert(logEntry("live", type = EntryType.BREAST, startAt = T0 - 5 * MIN, endAt = null))

        val s = state { it.feedTimerRunning }

        val at = s.previousFeedAt!!
        assertEquals("23:52", formatClockTime(at, env.zone, is24Hour = true, locale = Locale.US))
        assertEquals("11:52 PM", formatClockTime(at, env.zone, is24Hour = false, locale = Locale.US))
        // The running feed never counts as a completed one.
        assertEquals(Instant.ofEpochMilli(T0 - 8 * HOUR - 8 * MIN), at)
    }

    @Test
    fun awakeForCountsFromTheLastWakeAndAsleepForFromTheRunningSleep() = runBlocking {
        env.db.entries.insert(logEntry("nap", type = EntryType.SLEEP, startAt = T0 - 3 * HOUR, endAt = T0 - 45 * MIN))

        val awake = state { it.awakeFor != null }
        assertEquals("45m", formatDuration(awake.awakeFor!!))
        assertEquals(false, awake.sleepTimerRunning)

        env.db.entries.insert(logEntry("night", type = EntryType.SLEEP, startAt = T0 - 20 * MIN, endAt = null))

        val asleep = state { it.sleepTimerRunning }
        assertEquals("20m", formatDuration(asleep.asleepFor!!))
    }

    @Test
    fun lastDiaperIsShownAsAnAge() = runBlocking {
        env.db.entries.insert(logEntry("d", type = EntryType.DIAPER, startAt = T0 - 40 * MIN, endAt = T0 - 40 * MIN).copy(diaperKind = DiaperKind.WET))

        val s = state { it.lastDiaperAgo != null }

        assertEquals("40m", formatDuration(s.lastDiaperAgo!!))
    }

    @Test
    fun totalsEqualTotalsEngine() = runBlocking {
        env.db.entries.insert(logEntry("b1", type = EntryType.BOTTLE, startAt = T0 - 4 * HOUR, endAt = T0 - 4 * HOUR, amountMl = 90.0))
        env.db.entries.insert(logEntry("b2", type = EntryType.BOTTLE, startAt = T0 - HOUR, endAt = T0 - HOUR, amountMl = 120.0))
        env.db.entries.insert(logEntry("s", type = EntryType.SLEEP, startAt = T0 - 7 * HOUR, endAt = T0 - 5 * HOUR - 50 * MIN))
        env.db.entries.insert(logEntry("d1", type = EntryType.DIAPER, startAt = T0 - 2 * HOUR, endAt = T0 - 2 * HOUR).copy(diaperKind = DiaperKind.WET))
        env.db.entries.insert(logEntry("d2", type = EntryType.DIAPER, startAt = T0 - 30 * MIN, endAt = T0 - 30 * MIN).copy(diaperKind = DiaperKind.DIRTY))

        val s = state { it.totals.feeds == 2 && it.diapers == 2 }

        val slice = env.db.entries.observeDay("a", s.today, env.zone).first()
        val expected = TotalsEngine.dayTotals(slice.entries, slice.segments, s.today, env.zone)
        assertEquals(expected, s.totals)
        assertEquals(210.0, s.totals.bottleMl, 0.0001)
        assertEquals("1h 10m", formatDurationMs(s.totals.sleepMs))
        assertEquals(1, s.timeline.sleeps.size)
        assertEquals(2, s.timeline.feeds.size)
        assertEquals(2, s.timeline.diapers.size)
    }

    @Test
    fun theMinuteTickerUpdatesTheValues() = runBlocking {
        env.db.entries.insert(logEntry("f", type = EntryType.BOTTLE, startAt = T0 - 168 * MIN, endAt = T0 - 168 * MIN, amountMl = 90.0))
        assertEquals("2h 48m", formatDuration(state { it.sinceFeed != null }.sinceFeed!!))

        env.ticker.now.value = Instant.ofEpochMilli(T0 + 5 * MIN)

        val s = state { it.sinceFeed == Duration.ofMinutes(173) }
        assertEquals("2h 53m", formatDuration(s.sinceFeed!!))
    }

    @Test
    fun midnightMovesTotalsToTheNewDay() = runBlocking {
        env.db.entries.insert(logEntry("b", type = EntryType.BOTTLE, startAt = T0 - HOUR, endAt = T0 - HOUR, amountMl = 80.0))
        assertEquals(1, state { it.totals.feeds == 1 }.totals.feeds)

        env.ticker.now.value = Instant.ofEpochMilli(T0 + 17 * HOUR) // 01:00 the next day

        val s = state { it.totals.feeds == 0 }
        assertEquals(s.today, env.ticker.now.value.atZone(env.zone).toLocalDate())
    }

    @Test
    fun switchingBabiesSwapsAllTheData() = runBlocking {
        env.db.babies.add(baby("b"))
        env.db.entries.insert(logEntry("a-feed", babyId = "a", type = EntryType.BOTTLE, startAt = T0 - 60 * MIN, endAt = T0 - 60 * MIN, amountMl = 100.0))
        env.db.entries.insert(logEntry("b-feed", babyId = "b", type = EntryType.BOTTLE, startAt = T0 - 10 * MIN, endAt = T0 - 10 * MIN, amountMl = 30.0))

        val first = state { it.baby?.id == "a" && it.sinceFeed != null }
        assertEquals("1h 0m", formatDuration(first.sinceFeed!!))
        assertEquals(100.0, first.totals.bottleMl, 0.0001)

        vm.selectBaby("b")

        val second = state { it.baby?.id == "b" && it.sinceFeed != null }
        assertEquals("10m", formatDuration(second.sinceFeed!!))
        assertEquals(30.0, second.totals.bottleMl, 0.0001)
        assertEquals(2, second.babies.size)
        assertNull(second.lastDiaperAgo)
    }

    @Test
    fun anArchivedCurrentBabyFallsBackToTheFirstActiveBaby() = runBlocking {
        env.db.babies.add(baby("b"))
        env.settings.setCurrentBabyId("b")
        assertEquals("b", state { it.baby?.id == "b" }.baby?.id)

        env.db.babies.archive("b")

        assertEquals("a", state { it.baby?.id == "a" }.baby?.id)
    }

    @Test
    fun theLastBottleAmountIsOfferedAsTheDefault() = runBlocking {
        env.db.entries.insert(logEntry("old", type = EntryType.BOTTLE, startAt = T0 - 5 * HOUR, endAt = T0 - 5 * HOUR, amountMl = 60.0))
        env.db.entries.insert(logEntry("new", type = EntryType.BOTTLE, startAt = T0 - HOUR, endAt = T0 - HOUR, amountMl = 150.0))

        val s = state { it.lastBottleMl != null }

        assertNotNull(s.lastBottleMl)
        assertEquals(150.0, s.lastBottleMl!!, 0.0001)
        assertEquals(false, s.firstRun)
    }
}
