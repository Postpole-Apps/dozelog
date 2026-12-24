package com.postpole.dozelog.ui.trends

import com.postpole.dozelog.ads.until
import com.postpole.dozelog.data.CurrentBabySource
import com.postpole.dozelog.data.DAY
import com.postpole.dozelog.data.DbEnv
import com.postpole.dozelog.data.HOUR
import com.postpole.dozelog.data.SettingsRepository
import com.postpole.dozelog.data.T0
import com.postpole.dozelog.data.baby
import com.postpole.dozelog.data.db.DiaperKind
import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.data.logEntry
import com.postpole.dozelog.telemetry.GuardedTelemetry
import com.postpole.dozelog.telemetry.RecordingSink
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.concurrent.atomic.AtomicInteger

/** T0 is 2027-01-15 08:00 UTC. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class TrendsViewModelTest {
    @get:Rule val tmp = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var env: DbEnv? = null
    private val sink = RecordingSink()
    private val hardGates = AtomicInteger()

    @Before fun setUp() = Dispatchers.setMain(Dispatchers.Unconfined)

    @After
    fun tearDown() {
        scope.cancel()
        env?.close()
        Dispatchers.resetMain()
    }

    private val jan15 = LocalDate.of(2027, 1, 15)

    private fun vm(pro: Boolean): TrendsViewModel {
        val e = DbEnv(tmp.newFolder()).also { env = it }
        runBlocking { e.babies.add(baby("baby-1")) }
        val settings = SettingsRepository(e.settingsStore)
        return TrendsViewModel(
            currentBaby = CurrentBabySource(e.babies, settings),
            entries = e.entries,
            settings = settings,
            telemetry = GuardedTelemetry(sink, debug = true),
            clock = e.clock,
            zone = ZoneOffset.UTC,
            isPro = { pro },
            onHardGate = { hardGates.incrementAndGet() },
        ).also { scope.launch { it.state.collect {} } }
    }

    private fun TrendsViewModel.waitFor(condition: (TrendsState) -> Boolean) =
        runBlocking { until { state.value.baby != null && condition(state.value) } }

    @Test
    fun startsOnSevenDaysEndingToday() {
        val v = vm(pro = false)
        v.waitFor { it.series != null }
        val series = v.state.value.series!!
        assertEquals(TrendsRange.D7, v.state.value.range)
        assertEquals(7, series.dayCount)
        assertEquals(jan15, series.days.last())
        assertEquals(jan15.minusDays(6), series.days.first())
    }

    @Test
    fun freeUserTappingALongerRangeStaysOnSevenDaysAndGetsTheProPrompt() {
        val v = vm(pro = false)
        v.waitFor { it.series != null }
        for (range in listOf(TrendsRange.D30, TrendsRange.D90, TrendsRange.ALL)) {
            v.selectRange(range)
            assertEquals(TrendsEvent.ShowPro, runBlocking { withTimeout(5_000) { v.events.first() } })
            assertEquals(TrendsRange.D7, v.state.value.range)
        }
        assertEquals(3, hardGates.get())
        assertEquals(3, sink.events.count { it.first == "free_limit_hit" })
    }

    @Test
    fun freeUserCanReselectSevenDays() {
        val v = vm(pro = false)
        v.waitFor { it.series != null }
        v.selectRange(TrendsRange.D7)
        assertEquals(0, hardGates.get())
        assertTrue(sink.events.none { it.first == "free_limit_hit" })
    }

    @Test
    fun proUserSwitchesRanges() {
        val v = vm(pro = true)
        runBlocking {
            env!!.entries.insert(logEntry("old", type = EntryType.BOTTLE, startAt = T0 - 40 * DAY, amountMl = 100.0))
        }
        v.waitFor { it.series != null }
        v.selectRange(TrendsRange.D30)
        v.waitFor { it.range == TrendsRange.D30 && it.series?.dayCount == 30 }
        v.selectRange(TrendsRange.D90)
        v.waitFor { it.range == TrendsRange.D90 && it.series?.dayCount == 90 }
        v.selectRange(TrendsRange.ALL)
        v.waitFor { it.range == TrendsRange.ALL && it.series?.dayCount == 41 }
        assertEquals(jan15.minusDays(40), v.state.value.series!!.days.first())
        assertEquals(0, hardGates.get())
    }

    @Test
    fun emptyUntilAnEntryExistsOnAnEarlierDay() {
        val v = vm(pro = true)
        runBlocking { env!!.entries.insert(logEntry("today", startAt = T0, amountMl = 90.0)) }
        v.waitFor { it.series != null }
        assertFalse(v.state.value.hasFullDay)
        runBlocking { env!!.entries.insert(logEntry("yesterday", startAt = T0 - DAY, amountMl = 90.0)) }
        v.waitFor { it.hasFullDay }
    }

    @Test
    fun barsMatchTheTotalsEngineAcrossMidnight() {
        val v = vm(pro = false)
        runBlocking {
            // 22:00 on Jan 14 to 04:00 on Jan 15: two hours on the 14th, four on the 15th.
            val start = T0 - 10 * HOUR
            env!!.entries.insert(logEntry("night", type = EntryType.SLEEP, startAt = start, endAt = start + 6 * HOUR))
            env!!.entries.insert(logEntry("b", type = EntryType.BOTTLE, startAt = T0, amountMl = 120.0))
            env!!.entries.insert(logEntry("d", type = EntryType.DIAPER, startAt = T0 - DAY).copy(diaperKind = DiaperKind.WET))
        }
        // All three inserts must have reached the state before the bars are compared.
        v.waitFor { s -> s.series?.let { it.sleepMs.sum() == 6 * HOUR && it.feeds[6] == 1 && it.diapers[5] == 1 } == true }
        val series = v.state.value.series!!
        assertEquals(2 * HOUR, series.sleepMs[5])
        assertEquals(4 * HOUR, series.sleepMs[6])
        assertEquals(120.0, series.bottleMl[6], 0.0)
        assertEquals(1, series.feeds[6])
        assertEquals(1, series.diapers[5])
    }

    @Test
    fun aSleepIsSplitByLocalDayAcrossDst() {
        val zone = ZoneId.of("America/New_York")
        // US spring forward: 2027-03-14 has 23 hours. Sleep 22:00 on the 13th to 08:00 on the 14th (local).
        val start = LocalDate.of(2027, 3, 13).atTime(22, 0).atZone(zone).toInstant().toEpochMilli()
        val end = LocalDate.of(2027, 3, 14).atTime(8, 0).atZone(zone).toInstant().toEpochMilli()
        val sleep = logEntry("dst", type = EntryType.SLEEP, startAt = start, endAt = end)
        val today = LocalDate.of(2027, 3, 14)
        val series = buildTrends(listOf(sleep), emptyList(), TrendsRange.D7, today, zone)
        assertEquals(7, series.dayCount)
        assertEquals(2 * HOUR, series.sleepMs[5])
        // 00:00 to 08:00 local on the 14th is 7 real hours: the 02:00 hour does not exist.
        assertEquals(7 * HOUR, series.sleepMs[6])
        assertEquals(9 * HOUR, series.sleepMs.sum())
    }

    private fun seedFeedDays(days: Int) = runBlocking {
        (1..days).forEach { d -> env!!.entries.insert(logEntry("f$d", startAt = T0 - d * DAY, amountMl = 90.0)) }
    }

    @Test
    fun freeUserGetsTheTeaserNeverTheNumbers() {
        val v = vm(pro = false)
        seedFeedDays(3)
        v.waitFor { it.patterns == PatternsUi.Teaser }
        assertEquals(PatternsUi.Teaser, v.state.value.patterns)
    }

    @Test
    fun proUserGetsThePatternNumbers() {
        val v = vm(pro = true)
        seedFeedDays(3)
        v.waitFor { it.patterns is PatternsUi.Ready }
        val ready = v.state.value.patterns as PatternsUi.Ready
        // T0 is 08:00 UTC, so the first feed of every day is at minute 480.
        assertEquals(8 * 60, ready.patterns.typicalFirstFeedMinute)
    }

    @Test
    fun underThreeDaysShowsNoPatternsForAFreeUser() = assertNotEnough(pro = false)

    @Test
    fun underThreeDaysShowsNoPatternsForAProUser() = assertNotEnough(pro = true)

    private fun assertNotEnough(pro: Boolean) {
        val v = vm(pro = pro)
        seedFeedDays(2)
        v.waitFor { it.hasFullDay }
        assertEquals(PatternsUi.NotEnough, v.state.value.patterns)
    }

    @Test
    fun tappingTheTeaserOpensProThroughTheHardGate() {
        val v = vm(pro = false)
        v.waitFor { it.series != null }
        v.onPatternTeaserTap()
        assertEquals(TrendsEvent.ShowPro, runBlocking { withTimeout(5_000) { v.events.first() } })
        assertEquals(1, hardGates.get())
    }

    /** Three logged days in each of the two 7-day periods (days 1-3 and 8-10 before today). */
    private fun seedComparisonDays() = runBlocking {
        (listOf(1, 2, 3) + listOf(8, 9, 10)).forEach { d ->
            env!!.entries.insert(logEntry("c$d", startAt = T0 - d * DAY, amountMl = 90.0))
        }
    }

    @Test
    fun freeUserGetsTheComparisonTeaserNeverTheNumbers() {
        val v = vm(pro = false)
        seedComparisonDays()
        v.waitFor { it.comparison == ComparisonUi.Teaser }
        assertEquals(ComparisonUi.Teaser, v.state.value.comparison)
    }

    @Test
    fun proUserGetsTheComparisonCard() {
        val v = vm(pro = true)
        seedComparisonDays()
        v.waitFor { it.comparison is ComparisonUi.Ready }
        val ready = v.state.value.comparison as ComparisonUi.Ready
        assertEquals(7, ready.comparison.periodDays)
        assertTrue(ready.comparison.rows.all { it.isNoChange })
    }

    @Test
    fun comparisonSaysNotEnoughWhenAPeriodHasFewerThanThreeDays() {
        val v = vm(pro = true)
        seedFeedDays(2)
        v.waitFor { it.hasFullDay }
        assertEquals(ComparisonUi.NotEnough, v.state.value.comparison)
    }

    @Test
    fun comparisonIsHiddenForAllTime() {
        val v = vm(pro = true)
        seedComparisonDays()
        v.waitFor { it.comparison is ComparisonUi.Ready }
        v.selectRange(TrendsRange.ALL)
        v.waitFor { it.range == TrendsRange.ALL && it.comparison == ComparisonUi.Hidden }
    }

    @Test
    fun allTimeStartsOnTheFirstEntryDay() {
        val entry = logEntry("x", startAt = Instant.parse("2027-01-01T10:00:00Z").toEpochMilli(), amountMl = 50.0)
        val series = buildTrends(listOf(entry), emptyList(), TrendsRange.ALL, jan15, ZoneOffset.UTC)
        assertEquals(LocalDate.of(2027, 1, 1), series.days.first())
        assertEquals(15, series.dayCount)
        assertEquals(1, series.feeds.first())
    }
}
