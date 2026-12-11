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
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class HistoryViewModelTest {
    @get:Rule val tmp = TemporaryFolder()

    private lateinit var env: DbEnv
    private lateinit var vm: HistoryViewModel
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Before fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        env = DbEnv(tmp.newFolder())
        val settings = SettingsRepository(env.settingsStore)
        vm = HistoryViewModel(
            currentBaby = CurrentBabySource(env.babies, settings),
            entries = env.entries,
            growth = env.growthRepo,
            settings = settings,
            telemetry = GuardedTelemetry(RecordingSink(), debug = true),
            clock = env.clock,
            zone = ZoneOffset.UTC,
            timeFormat = TimeFormatProvider { true },
        )
        scope.launch { vm.state.collect {} }
        runBlocking { env.babies.add(baby()) }
    }

    @After fun tearDown() {
        scope.cancel()
        env.close()
        Dispatchers.resetMain()
    }

    private fun items(): List<HistoryItem> = vm.state.value.days.flatMap { it.items }

    private fun waitFor(condition: () -> Boolean) = runBlocking { until { condition() } }

    @Test
    fun groupsByDayNewestFirstAndKeepsAMidnightSleepOnItsStartDay() {
        runBlocking {
            // T0 is 2027-01-15 08:00 UTC. The sleep starts the evening before and ends after midnight.
            env.entries.insert(logEntry("sleep", type = EntryType.SLEEP, startAt = T0 - 9 * HOUR + 30 * MIN, endAt = T0 - 7 * HOUR))
            env.entries.insert(logEntry("morning", startAt = T0, amountMl = 100.0))
            env.entries.insert(logEntry("earlier", startAt = T0 - HOUR, amountMl = 90.0))
            env.entries.insert(logEntry("older", startAt = T0 - 2 * DAY, amountMl = 80.0))
            env.growthRepo.insert(growth("g").copy(measuredAt = T0 + MIN))
        }
        waitFor { items().size == 5 }

        val days = vm.state.value.days
        assertEquals(listOf(LocalDate.of(2027, 1, 15), LocalDate.of(2027, 1, 14), LocalDate.of(2027, 1, 13)), days.map { it.day })
        assertEquals(listOf("g", "morning", "earlier"), days[0].items.map { it.id })
        assertEquals(listOf("sleep"), days[1].items.map { it.id })
        assertEquals(2, days[0].totals.feeds)
    }

    @Test
    fun editingABottleChangesTheStoredEntry() {
        runBlocking { env.entries.insert(logEntry("b", startAt = T0, amountMl = 100.0)) }
        waitFor { items().size == 1 }
        val entry = (items().single() as HistoryItem.Log).entry

        vm.editBottle(entry, com.postpole.dozelog.data.db.BottleContent.EXPRESSED, 150.0, StartTime.MinutesAgo(10), "  slow  ")

        waitFor { runBlocking { env.db.logEntryDao().getById("b")!!.amountMl } == 150.0 }
        val stored = runBlocking { env.db.logEntryDao().getById("b")!! }
        assertEquals(com.postpole.dozelog.data.db.BottleContent.EXPRESSED, stored.bottleContent)
        assertEquals(T0 - 10 * MIN, stored.startAt)
        assertEquals(T0 - 10 * MIN, stored.endAt)
        assertEquals("slow", stored.note)
        assertEquals(1, items().size)
    }

    @Test
    fun editingADiaperKeepsItsDayWhenOnlyTheTimeChanges() {
        runBlocking { env.entries.insert(logEntry("d", startAt = T0 - DAY).copy(type = EntryType.DIAPER, diaperKind = DiaperKind.WET)) }
        waitFor { items().size == 1 }
        val entry = (items().single() as HistoryItem.Log).entry

        vm.editDiaper(entry, DiaperKind.DIRTY, StartTime.OnDate(LocalDate.of(2027, 1, 14), LocalTime.of(3, 15)), null)

        waitFor { runBlocking { env.db.logEntryDao().getById("d")!!.diaperKind } == DiaperKind.DIRTY }
        val stored = runBlocking { env.db.logEntryDao().getById("d")!! }
        assertEquals(Instant.parse("2027-01-14T03:15:00Z").toEpochMilli(), stored.startAt)
        assertEquals(LocalDate.of(2027, 1, 14), vm.state.value.days.single().day)
    }

    @Test
    fun editingGrowthUpdatesTheMeasurement() {
        runBlocking { env.growthRepo.insert(growth("g")) }
        waitFor { items().size == 1 }
        val entry = (items().single() as HistoryItem.Growth).entry

        vm.editGrowth(entry, LocalDate.of(2027, 1, 15), 4000.0, null, null, "checkup")

        waitFor { runBlocking { env.db.growthDao().getById("g")!!.weightG } == 4000.0 }
        val stored = runBlocking { env.db.growthDao().getById("g")!! }
        assertEquals(null, stored.lengthMm)
        assertEquals("checkup", stored.note)
        assertEquals(entry.measuredAt, stored.measuredAt)
    }

    @Test
    fun deleteHidesTheRowAndUndoRestoresIt() {
        runBlocking {
            env.entries.insert(logEntry("e", startAt = T0, amountMl = 100.0))
            env.growthRepo.insert(growth("g"))
        }
        waitFor { items().size == 2 }

        items().forEach(vm::delete)
        waitFor { items().isEmpty() }
        assertTrue(runBlocking { env.db.logEntryDao().getById("e")!!.deleted })
        assertTrue(runBlocking { env.db.growthDao().getById("g")!!.deleted })

        val removed = listOf(HistoryItem.Log(logEntry("e")), HistoryItem.Growth(growth("g")))
        removed.forEach(vm::undoDelete)
        waitFor { items().size == 2 }
        assertNotNull(runBlocking { env.db.logEntryDao().getById("e") })
    }

    @Test
    fun aRunningTimerIsNeitherEditedNorDeleted() {
        runBlocking { env.entries.insert(logEntry("t", type = EntryType.SLEEP, startAt = T0, endAt = null)) }
        waitFor { items().size == 1 }
        val item = items().single() as HistoryItem.Log

        vm.delete(item)
        vm.editNote(item.entry, "x", StartTime.Now)

        runBlocking { kotlinx.coroutines.delay(200) }
        assertEquals(1, items().size)
    }

    @Test
    fun groupsByTheLocalDayInTheGivenTimeZone() {
        val la = ZoneId.of("America/Los_Angeles")
        // 06:30 UTC on the 15th is 22:30 on the 14th in Los Angeles; 08:30 UTC is 00:30 on the 15th there.
        val late = logEntry("late", startAt = Instant.parse("2027-01-15T06:30:00Z").toEpochMilli(), amountMl = 1.0)
        val after = logEntry("after", startAt = Instant.parse("2027-01-15T08:30:00Z").toEpochMilli(), amountMl = 1.0)

        val days = buildHistory(listOf(late, after), emptyList(), emptyList(), la)
        assertEquals(listOf(LocalDate.of(2027, 1, 15), LocalDate.of(2027, 1, 14)), days.map { it.day })
        assertEquals(listOf("after"), days[0].items.map { it.id })
        assertEquals(listOf("late"), days[1].items.map { it.id })

        val utc = buildHistory(listOf(late, after), emptyList(), emptyList(), ZoneOffset.UTC)
        assertEquals(listOf(LocalDate.of(2027, 1, 15)), utc.map { it.day })
    }
}
