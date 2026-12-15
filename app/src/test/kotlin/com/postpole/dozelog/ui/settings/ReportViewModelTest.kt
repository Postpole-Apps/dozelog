package com.postpole.dozelog.ui.settings

import com.postpole.dozelog.data.CurrentBabySource
import com.postpole.dozelog.data.DbEnv
import com.postpole.dozelog.data.SettingsRepository
import com.postpole.dozelog.data.baby
import com.postpole.dozelog.domain.report.ReportAccess
import com.postpole.dozelog.domain.report.ReportRange
import com.postpole.dozelog.report.ReportGenerator
import com.postpole.dozelog.report.ReportOutcome
import com.postpole.dozelog.telemetry.GuardedTelemetry
import com.postpole.dozelog.telemetry.RecordingSink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class ReportViewModelTest {
    @get:Rule val tmp = TemporaryFolder()

    private var env: DbEnv? = null
    private val sink = RecordingSink()

    @Before fun setUp() = Dispatchers.setMain(Dispatchers.Unconfined)

    @After fun tearDown() {
        env?.close()
        Dispatchers.resetMain()
    }

    private class FakeGenerator(private val outcome: ReportOutcome) : ReportGenerator {
        var calls = 0
        override suspend fun generate(babyId: String, range: ReportRange): ReportOutcome {
            calls++
            return outcome
        }
    }

    private fun vm(pro: Boolean, generator: ReportGenerator): ReportViewModel {
        val e = DbEnv(tmp.newFolder()).also { env = it }
        runBlocking { e.babies.add(baby("baby-1")) }
        return ReportViewModel(
            isPro = { pro },
            service = generator,
            telemetry = GuardedTelemetry(sink, debug = true),
            currentBaby = CurrentBabySource(e.babies, SettingsRepository(e.settingsStore)),
            babies = e.babies,
        )
    }

    @Test fun freeUserGetsNoFileAndAProPromptEvent() {
        val generator = FakeGenerator(ReportOutcome.Ready(File("unused.pdf")))
        val vm = vm(pro = false, generator = generator)
        assertEquals(ReportAccess.OPEN_PRO, vm.onShareReportTapped())
        vm.generate("baby-1", ReportRange.D7)
        assertEquals(0, generator.calls)
        assertEquals(ReportUiState.Idle, vm.state.value)
        assertEquals(listOf("free_limit_hit" to mapOf<String, Any>("limit" to "pdf")), sink.events.toList())
    }

    @Test fun proUserOpensTheOptionsWithoutAPromptEvent() {
        val vm = vm(pro = true, generator = FakeGenerator(ReportOutcome.Empty))
        assertEquals(ReportAccess.OPEN_OPTIONS, vm.onShareReportTapped())
        assertTrue(sink.events.isEmpty())
    }

    @Test fun proUserWithNothingInTheRangeSeesEmptyAndNoFile() {
        val generator = FakeGenerator(ReportOutcome.Empty)
        val vm = vm(pro = true, generator = generator)
        vm.generate("baby-1", ReportRange.D30)
        assertEquals(1, generator.calls)
        assertEquals(ReportUiState.Empty, vm.state.value)
        assertTrue(sink.events.isEmpty())
    }

    @Test fun proUserGetsTheFileAndOneNameFreeEvent() {
        val file = File("report.pdf")
        val vm = vm(pro = true, generator = FakeGenerator(ReportOutcome.Ready(file)))
        vm.generate("baby-1", ReportRange.D7)
        assertEquals(ReportUiState.Ready(file), vm.state.value)
        assertEquals(listOf("export_completed" to mapOf<String, Any>("format" to "pdf")), sink.events.toList())
    }
}
