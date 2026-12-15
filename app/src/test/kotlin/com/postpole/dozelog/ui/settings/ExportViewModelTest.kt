package com.postpole.dozelog.ui.settings

import com.postpole.dozelog.data.CurrentBabySource
import com.postpole.dozelog.data.DbEnv
import com.postpole.dozelog.data.SettingsRepository
import com.postpole.dozelog.data.baby
import com.postpole.dozelog.domain.export.ExportRange
import com.postpole.dozelog.export.CsvExporter
import com.postpole.dozelog.export.ExportOutcome
import com.postpole.dozelog.telemetry.GuardedTelemetry
import com.postpole.dozelog.telemetry.RecordingSink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class ExportViewModelTest {
    @get:Rule val tmp = TemporaryFolder()

    private var env: DbEnv? = null

    @Before fun setUp() = Dispatchers.setMain(Dispatchers.Unconfined)

    @After fun tearDown() {
        env?.close()
        Dispatchers.resetMain()
    }

    private class FakeExporter(private val outcome: ExportOutcome = ExportOutcome.Empty) : CsvExporter {
        var exports = 0
        var clears = 0
        override suspend fun export(babyId: String, range: ExportRange): ExportOutcome {
            exports++
            return outcome
        }
        override fun clearOldExports() {
            clears++
        }
    }

    private val sink = RecordingSink()

    private fun vm(pro: Boolean, exporter: CsvExporter): ExportViewModel {
        val e = DbEnv(tmp.newFolder()).also { env = it }
        runBlocking { e.babies.add(baby("baby-1")) }
        return ExportViewModel(
            isPro = { pro },
            exporter = exporter,
            telemetry = GuardedTelemetry(sink, debug = true),
            currentBaby = CurrentBabySource(e.babies, SettingsRepository(e.settingsStore)),
            babies = e.babies,
        )
    }

    @Test fun freeUserNeverReachesTheWriter() {
        val exporter = FakeExporter()
        val vm = vm(pro = false, exporter = exporter)
        vm.export("baby-1", ExportRange.D7)
        assertEquals(0, exporter.exports)
        assertEquals(0, exporter.clears)
        assertEquals(ExportUiState.Idle, vm.state.value)
    }

    @Test fun proUserWithNothingInTheRangeSeesEmptyAndNoFile() {
        val exporter = FakeExporter(ExportOutcome.Empty)
        val vm = vm(pro = true, exporter = exporter)
        vm.export("baby-1", ExportRange.ALL)
        assertEquals(1, exporter.exports)
        assertEquals(ExportUiState.Empty, vm.state.value)
    }

    @Test fun openingExportClearsTheLastFile() {
        val exporter = FakeExporter()
        vm(pro = true, exporter = exporter)
        assertEquals(1, exporter.clears)
    }

    @Test fun sharingLogsOneEventWithOnlyTheRange() {
        val vm = vm(pro = true, exporter = FakeExporter())
        vm.onShared(ExportRange.D30)
        val event = sink.events.single()
        assertEquals("export_shared", event.first)
        assertEquals(mapOf<String, Any>("range" to "last_30_days"), event.second)
    }
}
