package com.postpole.dozelog.ui

import com.postpole.dozelog.ads.until
import com.postpole.dozelog.data.CurrentBabySource
import com.postpole.dozelog.data.DbEnv
import com.postpole.dozelog.data.SettingsRepository
import com.postpole.dozelog.data.baby
import com.postpole.dozelog.telemetry.GuardedTelemetry
import com.postpole.dozelog.telemetry.RecordingSink
import com.postpole.dozelog.telemetry.SanitizedThrowable
import com.postpole.dozelog.ui.growth.GrowthViewModel
import com.postpole.dozelog.ui.history.HistoryViewModel
import com.postpole.dozelog.ui.today.TimeFormatProvider
import com.postpole.dozelog.ui.trends.TrendsViewModel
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.ZoneOffset
import kotlin.random.Random

/**
 * When the database fails under a screen's flow (here: it is closed before the first read), the screen
 * gets its empty state, one sanitised non-fatal is recorded, and nothing is thrown.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class ScreenFlowFailureTest {
    @get:Rule val tmp = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val sink = RecordingSink()
    private var env: DbEnv? = null

    @Before fun setUp() = Dispatchers.setMain(Dispatchers.Unconfined)

    @After
    fun tearDown() {
        scope.cancel()
        env?.close()
        Dispatchers.resetMain()
    }

    private fun brokenEnv(): Pair<DbEnv, SettingsRepository> {
        val e = DbEnv(tmp.newFolder()).also { env = it }
        runBlocking { e.babies.add(baby("baby-1")) }
        val settings = SettingsRepository(e.settingsStore)
        e.db.close()
        return e to settings
    }

    private fun assertRecordedOneSanitisedNonFatal() {
        assertEquals(1, sink.nonFatals.size)
        assertTrue(sink.nonFatals.single() is SanitizedThrowable)
    }

    @Test
    fun historyShowsTheEmptyStateAndRecordsOneNonFatal() {
        val (e, settings) = brokenEnv()
        val vm = HistoryViewModel(
            currentBaby = CurrentBabySource(e.babies, settings),
            entries = e.entries,
            growth = e.growthRepo,
            settings = settings,
            telemetry = GuardedTelemetry(sink, debug = true),
            clock = e.clock,
            zone = ZoneOffset.UTC,
            timeFormat = TimeFormatProvider { true },
            random = kotlin.random.Random(1),
        )
        scope.launch { vm.state.collect {} }
        runBlocking { until { vm.state.value.loaded } }
        assertTrue(vm.state.value.days.isEmpty())
        assertRecordedOneSanitisedNonFatal()
    }

    @Test
    fun trendsShowsTheEmptyStateAndRecordsOneNonFatal() {
        val (e, settings) = brokenEnv()
        val vm = TrendsViewModel(
            currentBaby = CurrentBabySource(e.babies, settings),
            entries = e.entries,
            settings = settings,
            telemetry = GuardedTelemetry(sink, debug = true),
            clock = e.clock,
            zone = ZoneOffset.UTC,
            isPro = { false },
            onHardGate = {},
        )
        scope.launch { vm.state.collect {} }
        runBlocking { until { vm.state.value.loaded } }
        assertEquals(null, vm.state.value.series)
        assertRecordedOneSanitisedNonFatal()
    }

    @Test
    fun growthShowsTheEmptyStateAndRecordsOneNonFatal() {
        val (e, settings) = brokenEnv()
        val vm = GrowthViewModel(
            currentBaby = CurrentBabySource(e.babies, settings),
            growth = e.growthRepo,
            settings = settings,
            telemetry = GuardedTelemetry(sink, debug = true),
            clock = e.clock,
            zone = ZoneOffset.UTC,
            timeFormat = TimeFormatProvider { true },
            random = Random(1),
        )
        scope.launch { vm.state.collect {} }
        runBlocking { until { vm.state.value.loaded } }
        assertTrue(vm.state.value.rows.isEmpty())
        assertRecordedOneSanitisedNonFatal()
    }
}
