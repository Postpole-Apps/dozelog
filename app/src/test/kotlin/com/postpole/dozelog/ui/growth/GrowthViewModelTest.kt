package com.postpole.dozelog.ui.growth

import com.postpole.dozelog.ads.until
import com.postpole.dozelog.data.CurrentBabySource
import com.postpole.dozelog.data.DAY
import com.postpole.dozelog.data.DbEnv
import com.postpole.dozelog.data.SettingsRepository
import com.postpole.dozelog.data.T0
import com.postpole.dozelog.data.baby
import com.postpole.dozelog.data.growth
import com.postpole.dozelog.domain.units.LengthUnit
import com.postpole.dozelog.domain.units.WeightUnit
import com.postpole.dozelog.domain.units.formatLengthDelta
import com.postpole.dozelog.domain.units.formatWeightDelta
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
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale
import kotlin.random.Random

/** T0 is 2027-01-15 08:00 UTC. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class GrowthViewModelTest {
    @get:Rule val tmp = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var env: DbEnv? = null
    private val jan15 = LocalDate.of(2027, 1, 15)

    @Before fun setUp() = Dispatchers.setMain(Dispatchers.Unconfined)

    @After
    fun tearDown() {
        scope.cancel()
        env?.close()
        Dispatchers.resetMain()
    }

    private fun vm(): GrowthViewModel {
        val e = DbEnv(tmp.newFolder()).also { env = it }
        runBlocking { e.babies.add(baby("baby-1")) }
        val settings = SettingsRepository(e.settingsStore)
        return GrowthViewModel(
            currentBaby = CurrentBabySource(e.babies, settings),
            growth = e.growthRepo,
            settings = settings,
            telemetry = GuardedTelemetry(RecordingSink(), debug = true),
            clock = e.clock,
            zone = ZoneOffset.UTC,
            timeFormat = TimeFormatProvider { true },
            random = Random(1),
        ).also { scope.launch { it.state.collect {} } }
    }

    private fun GrowthViewModel.waitFor(condition: (GrowthState) -> Boolean) =
        runBlocking { until { state.value.baby != null && condition(state.value) } }

    private fun entry(id: String, at: Long, w: Double? = null, l: Double? = null, h: Double? = null) =
        growth(id).copy(measuredAt = at, weightG = w, lengthMm = l, headMm = h)

    @Test
    fun rowsAreNewestFirst() {
        val rows = buildGrowthRows(listOf(entry("a", T0 - 2 * DAY, 3000.0), entry("c", T0, 3500.0), entry("b", T0 - DAY, 3200.0)))
        assertEquals(listOf("c", "b", "a"), rows.map { it.entry.id })
    }

    @Test
    fun deltaIsTheChangeSincePreviousMeasurementAndNullWhenEitherSideIsMissing() {
        val rows = buildGrowthRows(
            listOf(
                entry("a", T0 - 2 * DAY, w = 3000.0, l = 500.0),
                entry("b", T0 - DAY, w = 3250.0),
                entry("c", T0, w = 3200.0, l = 520.0, h = 350.0),
            ),
        )
        val (c, b, a) = rows
        assertNull(a.weightDeltaG)
        assertEquals(250.0, b.weightDeltaG!!, 0.0)
        assertNull(b.lengthDeltaMm)
        assertEquals(-50.0, c.weightDeltaG!!, 0.0)
        // Length compares with the nearest earlier entry that has a length.
        assertEquals(20.0, c.lengthDeltaMm!!, 0.0)
        assertNull(c.headDeltaMm)
    }

    @Test
    fun deltasAreShownInThePreferredUnits() {
        assertEquals("+250 g", formatWeightDelta(250.0, WeightUnit.G, Locale.US))
        assertEquals("+0.25 kg", formatWeightDelta(250.0, WeightUnit.KG, Locale.US))
        assertEquals("−0.05 kg", formatWeightDelta(-50.0, WeightUnit.KG, Locale.US))
        assertEquals("+0 lb 9 oz", formatWeightDelta(250.0, WeightUnit.LB_OZ, Locale.US))
        assertEquals("+2.0 cm", formatLengthDelta(20.0, LengthUnit.CM, Locale.US))
        assertEquals("−0.8 in", formatLengthDelta(-20.0, LengthUnit.IN, Locale.US))
    }

    @Test
    fun theStateListsTheCurrentBabysEntriesNewestFirstAndSkipsDeleted() {
        val v = vm()
        runBlocking {
            env!!.growthRepo.insert(entry("old", T0 - DAY, 3000.0))
            env!!.growthRepo.insert(entry("new", T0, 3300.0))
            env!!.growthRepo.insert(growth("gone", deleted = true))
        }
        v.waitFor { it.rows.size == 2 }
        assertEquals(listOf("new", "old"), v.state.value.rows.map { it.entry.id })
        assertEquals(300.0, v.state.value.rows[0].weightDeltaG!!, 0.0)
    }

    @Test
    fun addInsertsAnEntryForTheCurrentBaby() {
        val v = vm()
        v.waitFor { true }
        v.add(jan15.minusDays(3), 4000.0, null, null, "  checkup ")
        v.waitFor { it.rows.size == 1 }
        val stored = v.state.value.rows.single().entry
        assertEquals("baby-1", stored.babyId)
        assertEquals(4000.0, stored.weightG!!, 0.0)
        assertEquals("checkup", stored.note)
    }

    @Test
    fun editUpdatesTheEntryAndKeepsTheTimeOfAnUnchangedDay() {
        val v = vm()
        runBlocking { env!!.growthRepo.insert(entry("g1", T0 - DAY, 3000.0)) }
        v.waitFor { it.rows.isNotEmpty() }
        val row = v.state.value.rows.single()

        v.edit(row.entry, jan15.minusDays(1), 3100.0, null, null, null)
        v.waitFor { it.rows.single().entry.weightG == 3100.0 }
        assertEquals(T0 - DAY, v.state.value.rows.single().entry.measuredAt)
    }

    @Test
    fun deleteHidesTheRowAndUndoBringsItBack() {
        val v = vm()
        runBlocking { env!!.growthRepo.insert(entry("g", T0, 3000.0)) }
        v.waitFor { it.rows.size == 1 }

        v.delete(v.state.value.rows.single())
        val event = runBlocking { v.events.first() }
        assertEquals(GrowthEvent.Deleted("g"), event)
        v.waitFor { it.rows.isEmpty() }

        v.undo(event as GrowthEvent.Deleted)
        v.waitFor { it.rows.map { r -> r.entry.id } == listOf("g") }
    }
}
