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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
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
import java.time.ZoneOffset
import kotlin.random.Random

/** A failing flow shows the screen's empty state and records one sanitised non-fatal; the app never closes. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class ScreenFlowFailureTest {
    @get:Rule val tmp = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var env: DbEnv? = null

    @Before fun setUp() = Dispatchers.setMain(Dispatchers.Unconfined)

    @After fun tearDown() {
        scope.cancel()
        env?.close()
        Dispatchers.resetMain()
    }

    private val secret = "note: Zoe cried 120 ml"

    @Test fun recoverTo_emitsFallbackAndRecordsOneSanitisedNonFatal() = runBlocking {
        val sink = RecordingSink()
        val out = flow<Int> { emit(1); throw IllegalStateException(secret) }
            .recoverTo(GuardedTelemetry(sink, debug = true)) { -1 }
            .toList()
        assertEquals(listOf(1, -1), out)
        assertEquals(1, sink.nonFatals.size)
        val t = sink.nonFatals.single()
        assertTrue(t is SanitizedThrowable)
        assertEquals("java.lang.IllegalStateException", t.message)
        assertFalse(t.message!!.contains("Zoe"))
        assertTrue(sink.events.isEmpty())
    }

    @Test fun recoverTo_passesThroughAHealthyFlowAndRecordsNothing() = runBlocking {
        val sink = RecordingSink()
        assertEquals(listOf(1, 2), flowOf(1, 2).recoverTo(GuardedTelemetry(sink, debug = true)) { -1 }.toList())
        assertTrue(sink.nonFatals.isEmpty())
    }

    @Test fun recoverTo_survivesATelemetryFailure() = runBlocking {
        val bad = object : com.postpole.dozelog.telemetry.Telemetry by com.postpole.dozelog.telemetry.NoOpTelemetry {
            override fun recordNonFatal(t: Throwable) = throw IllegalStateException("boom")
        }
        assertEquals(listOf(-1), flow<Int> { throw RuntimeException() }.recoverTo(bad) { -1 }.toList())
    }

    /** The growth table is gone: every query on it throws, like a corrupt database would. */
    private fun brokenGrowthTable(): Triple<DbEnv, SettingsRepository, RecordingSink> {
        val e = DbEnv(tmp.newFolder()).also { env = it }
        runBlocking { e.babies.add(baby("baby-1")) }
        e.db.openHelper.writableDatabase.execSQL("DROP TABLE growth_entry")
        return Triple(e, SettingsRepository(e.settingsStore), RecordingSink())
    }

    @Test fun growthViewModel_throwingFlowYieldsEmptyStateNotACrash() {
        val (e, settings, sink) = brokenGrowthTable()
        val vm = GrowthViewModel(
            CurrentBabySource(e.babies, settings), e.growthRepo, settings, GuardedTelemetry(sink, debug = true),
            e.clock, ZoneOffset.UTC, TimeFormatProvider { true }, Random(1),
        )
        scope.launch { vm.state.collect {} }
        runBlocking { until { vm.state.value.loaded && vm.state.value.baby != null } }
        assertTrue(vm.state.value.rows.isEmpty())
        assertEquals(1, sink.nonFatals.size)
        assertTrue(sink.nonFatals.single() is SanitizedThrowable)
    }

    @Test fun historyViewModel_throwingFlowYieldsEmptyStateNotACrash() {
        val (e, settings, sink) = brokenGrowthTable()
        val vm = HistoryViewModel(
            CurrentBabySource(e.babies, settings), e.entries, e.growthRepo, settings, GuardedTelemetry(sink, debug = true),
            e.clock, ZoneOffset.UTC, TimeFormatProvider { true },
        )
        scope.launch { vm.state.collect {} }
        runBlocking { until { vm.state.value.loaded && vm.state.value.baby != null } }
        assertTrue(vm.state.value.days.isEmpty())
        assertEquals(1, sink.nonFatals.size)
        runBlocking { assertTrue(vm.state.first().loaded) }
    }
}
