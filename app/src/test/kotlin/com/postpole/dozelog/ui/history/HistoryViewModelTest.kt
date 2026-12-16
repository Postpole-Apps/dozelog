package com.postpole.dozelog.ui.history

import com.postpole.dozelog.ads.until
import com.postpole.dozelog.data.CurrentBabySource
import com.postpole.dozelog.data.DAY
import com.postpole.dozelog.data.DbEnv
import com.postpole.dozelog.data.HOUR
import com.postpole.dozelog.data.MIN
import com.postpole.dozelog.data.SettingsRepository
import com.postpole.dozelog.data.T0
import com.postpole.dozelog.data.baby
import com.postpole.dozelog.data.db.BottleContent
import com.postpole.dozelog.data.db.DiaperKind
import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.data.growth
import com.postpole.dozelog.data.logEntry
import com.postpole.dozelog.domain.quicklog.StartTime
import com.postpole.dozelog.telemetry.GuardedTelemetry
import com.postpole.dozelog.telemetry.RecordingSink
import com.postpole.dozelog.ui.today.TimeFormatProvider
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
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset

/** T0 is 2027-01-15 08:00 UTC. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class HistoryViewModelTest {
    @get:Rule val tmp = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var env: DbEnv? = null

    @Before fun setUp() = Dispatchers.setMain(Dispatchers.Unconfined)

    @After
    fun tearDown() {
        scope.cancel()
        env?.close()
        Dispatchers.resetMain()
    }

    private val jan15 = LocalDate.of(2027, 1, 15)

    private fun vm(zone: ZoneId = ZoneOffset.UTC, pro: Boolean = false): HistoryViewModel {
        val e = DbEnv(tmp.newFolder()).also { env = it }
        runBlocking { e.babies.add(baby("baby-1")) }
        val settings = SettingsRepository(e.settingsStore)
        return HistoryViewModel(
            currentBaby = CurrentBabySource(e.babies, settings),
            entries = e.entries,
            growth = e.growthRepo,
            settings = settings,
            telemetry = GuardedTelemetry(RecordingSink(), debug = true),
            clock = e.clock,
            zone = zone,
            timeFormat = TimeFormatProvider { true },
            random = kotlin.random.Random(1),
            isPro = kotlinx.coroutines.flow.flowOf(pro),
        ).also { scope.launch { it.state.collect {} } }
    }

    private fun HistoryViewModel.waitFor(condition: (HistoryState) -> Boolean) =
        runBlocking { until { state.value.baby != null && condition(state.value) } }

    private fun HistoryState.ids() = days.flatMap { d -> d.items.map { it.id } }

    @Test
    fun groupsByDayNewestDayFirstAndNewestEntryFirstWithinADay() {
        val v = vm()
        val e = env!!
        runBlocking {
            e.entries.insert(logEntry("a", startAt = T0 - 2 * HOUR))
            e.entries.insert(logEntry("b", startAt = T0))
            e.entries.insert(logEntry("c", startAt = T0 - DAY))
            e.growthRepo.insert(growth("g").copy(measuredAt = T0 - HOUR))
        }
        v.waitFor { it.days.sumOf { d -> d.items.size } == 4 }
        assertEquals(listOf(jan15, jan15.minusDays(1)), v.state.value.days.map { it.day })
        assertEquals(listOf("b", "g", "a"), v.state.value.days[0].items.map { it.id })
        assertEquals(listOf("c"), v.state.value.days[1].items.map { it.id })
    }

    private fun seedNotes(v: HistoryViewModel) {
        runBlocking {
            env!!.entries.insert(logEntry("recent", type = EntryType.NOTE, startAt = T0 - 2 * DAY).copy(note = "Fever night"))
            env!!.entries.insert(logEntry("old", type = EntryType.NOTE, startAt = T0 - 40 * DAY).copy(note = "Old fever"))
            env!!.entries.insert(logEntry("diaper", type = EntryType.DIAPER, startAt = T0).copy(diaperKind = DiaperKind.WET))
        }
        v.waitFor { it.hasAnyItems && it.ids().size == 3 }
    }

    @Test
    fun freeSearchStopsAtThirtyDaysAndOffersPro() {
        val v = vm(pro = false)
        seedNotes(v)
        v.setQuery("fever")
        v.waitFor { it.query == "fever" }
        assertEquals(listOf("recent"), v.state.value.ids())
        assertTrue(v.state.value.olderMatchesHidden)
    }

    @Test
    fun proSearchCoversAllTime() {
        val v = vm(pro = true)
        seedNotes(v)
        v.setQuery("fever")
        v.waitFor { it.query == "fever" }
        assertEquals(setOf("recent", "old"), v.state.value.ids().toSet())
        assertFalse(v.state.value.olderMatchesHidden)
    }

    @Test
    fun filterKeepsDayTotalsAndNoMatchShowsEmptyListUntilCleared() {
        val v = vm(pro = true)
        seedNotes(v)
        v.setFilter(com.postpole.dozelog.domain.history.HistoryFilter.DIAPERS)
        v.waitFor { it.filter == com.postpole.dozelog.domain.history.HistoryFilter.DIAPERS }
        assertEquals(listOf("diaper"), v.state.value.ids())

        v.setQuery("zzz")
        v.waitFor { it.query == "zzz" }
        assertTrue(v.state.value.days.isEmpty())
        assertTrue(v.state.value.narrowed)
        assertTrue(v.state.value.hasAnyItems)

        v.clearFilters()
        v.waitFor { !it.narrowed }
        assertEquals(3, v.state.value.ids().size)
    }

    @Test
    fun dayHeaderTotalsComeFromTheTotalsEngine() {
        val v = vm()
        runBlocking {
            env!!.entries.insert(logEntry("f1", startAt = T0, amountMl = 100.0))
            env!!.entries.insert(logEntry("s", type = EntryType.SLEEP, startAt = T0 - 6 * HOUR, endAt = T0 - 4 * HOUR))
        }
        v.waitFor { it.days.sumOf { d -> d.items.size } == 2 }
        val totals = v.state.value.days.single().totals
        assertEquals(1, totals.feeds)
        assertEquals(2 * HOUR, totals.sleepMs)
    }

    @Test
    fun aSleepAcrossMidnightIsShownOnTheDayItStarts() {
        val sleep = logEntry("night", type = EntryType.SLEEP, startAt = T0 - 9 * HOUR, endAt = T0 - 6 * HOUR) // 23:00 to 02:00
        val days = buildHistoryDays(listOf(sleep), emptyList(), emptyList(), ZoneOffset.UTC)
        assertEquals(listOf(jan15.minusDays(1)), days.map { it.day })
        assertEquals(listOf("night"), days.single().items.map { it.id })
    }

    @Test
    fun theLocalDayDependsOnTheZone() {
        // 2027-01-15 23:30 UTC is already the 16th in Brisbane (+10) and still the 15th in New York (-5).
        val late = logEntry("late", startAt = T0 + 15 * HOUR + 30 * MIN)
        assertEquals(jan15, buildHistoryDays(listOf(late), emptyList(), emptyList(), ZoneOffset.UTC).single().day)
        assertEquals(jan15.plusDays(1), buildHistoryDays(listOf(late), emptyList(), emptyList(), ZoneId.of("Australia/Brisbane")).single().day)
        assertEquals(jan15, buildHistoryDays(listOf(late), emptyList(), emptyList(), ZoneId.of("America/New_York")).single().day)
    }

    @Test
    fun editingABottleUpdatesTheStoredEntryAndKeepsTheStartWhenTheTimeIsUntouched() {
        val v = vm()
        val e = env!!
        val original = logEntry("b1", startAt = T0 + 17_000L, amountMl = 100.0).copy(bottleContent = BottleContent.FORMULA)
        runBlocking { e.entries.insert(original) }
        v.waitFor { it.days.isNotEmpty() }
        val entry = (v.state.value.days.single().items.single() as HistoryItem.Log).entry
        val unchangedStart = StartTime.OnDay(jan15, LocalTime.of(8, 0))

        v.editBottle(entry, BottleContent.EXPRESSED, 150.0, unchangedStart, "  big feed ")
        v.waitFor { (it.days.single().items.single() as HistoryItem.Log).entry.amountMl == 150.0 }

        val stored = (v.state.value.days.single().items.single() as HistoryItem.Log).entry
        assertEquals(BottleContent.EXPRESSED, stored.bottleContent)
        assertEquals("big feed", stored.note)
        assertEquals(original.startAt, stored.startAt)
        assertEquals(original.createdAt, stored.createdAt)
    }

    @Test
    fun editingTheTimeMovesTheEntryAndAnEndKeepsItsLength() {
        val v = vm()
        runBlocking { env!!.entries.insert(logEntry("d1", type = EntryType.DIAPER, startAt = T0).copy(diaperKind = DiaperKind.WET)) }
        v.waitFor { it.days.isNotEmpty() }
        val entry = (v.state.value.days.single().items.single() as HistoryItem.Log).entry

        v.editDiaper(entry, DiaperKind.DIRTY, StartTime.OnDay(jan15, LocalTime.of(6, 30)), null)
        v.waitFor { (it.days.single().items.single() as HistoryItem.Log).entry.diaperKind == DiaperKind.DIRTY }

        val stored = (v.state.value.days.single().items.single() as HistoryItem.Log).entry
        assertEquals(T0 - 90 * MIN, stored.startAt)
        assertEquals(stored.startAt, stored.endAt)
    }

    @Test
    fun editingAGrowthEntryUpdatesIt() {
        val v = vm()
        runBlocking { env!!.growthRepo.insert(growth("g1").copy(measuredAt = T0 - DAY)) }
        v.waitFor { it.days.isNotEmpty() }
        val entry = (v.state.value.days.single().items.single() as HistoryItem.Growth).entry

        v.editGrowth(entry, jan15.minusDays(1), 4200.0, null, null, "checkup")
        v.waitFor { (it.days.single().items.single() as HistoryItem.Growth).entry.weightG == 4200.0 }

        val stored = (v.state.value.days.single().items.single() as HistoryItem.Growth).entry
        assertEquals(entry.measuredAt, stored.measuredAt)
        assertEquals("checkup", stored.note)
    }

    @Test
    fun deleteHidesTheEntryAndUndoBringsItBack() {
        val v = vm()
        runBlocking { env!!.entries.insert(logEntry("x", startAt = T0)) }
        v.waitFor { it.ids().contains("x") }
        val item = v.state.value.days.single().items.single()

        v.delete(item)
        val event = runBlocking { v.events.first() }
        assertEquals(HistoryEvent.Deleted("x", growth = false), event)
        v.waitFor { it.days.isEmpty() }

        v.undo(event as HistoryEvent.Deleted)
        v.waitFor { it.ids() == listOf("x") }
    }

    @Test
    fun deleteAndUndoWorkForGrowthEntries() {
        val v = vm()
        runBlocking { env!!.growthRepo.insert(growth("g")) }
        v.waitFor { it.ids().contains("g") }

        v.delete(v.state.value.days.single().items.single())
        val event = runBlocking { v.events.first() } as HistoryEvent.Deleted
        assertTrue(event.growth)
        v.waitFor { it.days.isEmpty() }

        v.undo(event)
        v.waitFor { it.ids() == listOf("g") }
    }

    @Test
    fun logAgainAddsOneCopyStartedNowAndUndoRemovesIt() {
        val v = vm()
        val original = logEntry("b1", startAt = T0 - 3 * HOUR, amountMl = 120.0).copy(bottleContent = BottleContent.FORMULA, note = "slow")
        runBlocking { env!!.entries.insert(original) }
        v.waitFor { it.ids() == listOf("b1") }

        v.logAgain(v.state.value.days.single().items.single())
        val event = runBlocking { v.events.first() } as HistoryEvent.LoggedAgain
        assertEquals(EntryType.BOTTLE, event.type)
        v.waitFor { it.ids().size == 2 }

        val copy = v.state.value.days.single().items.map { (it as HistoryItem.Log).entry }.single { it.id == event.id }
        assertEquals(T0, copy.startAt)
        assertEquals(T0, copy.endAt)
        assertEquals(120.0, copy.amountMl)
        assertEquals(BottleContent.FORMULA, copy.bottleContent)
        assertEquals("slow", copy.note)
        assertEquals(original.babyId, copy.babyId)

        v.undo(event)
        v.waitFor { it.ids() == listOf("b1") }
    }

    @Test
    fun logAgainIgnoresTimerTypesRunningRowsAndGrowth() {
        val v = vm()
        runBlocking {
            env!!.entries.insert(logEntry("feed", type = EntryType.BREAST, startAt = T0 - HOUR, endAt = T0 - 40 * MIN))
            env!!.entries.insert(logEntry("run", type = EntryType.SLEEP, startAt = T0 - 5 * MIN, endAt = null))
            env!!.growthRepo.insert(growth("g").copy(measuredAt = T0 - 2 * HOUR))
        }
        v.waitFor { it.ids().size == 3 }
        v.state.value.days.single().items.forEach { v.logAgain(it) }
        assertEquals(3, v.state.value.ids().size)
    }

    @Test
    fun aRunningTimerIsNotDeletedFromHistory() {
        val v = vm()
        runBlocking { env!!.entries.insert(logEntry("run", type = EntryType.BREAST, startAt = T0 - 5 * MIN, endAt = null)) }
        v.waitFor { it.ids().contains("run") }
        val item = v.state.value.days.single().items.single()
        assertTrue(!item.editable())

        v.delete(item)
        assertEquals(listOf("run"), v.state.value.ids())
        assertEquals(Instant.ofEpochMilli(T0), env!!.clock.instant())
    }
}
