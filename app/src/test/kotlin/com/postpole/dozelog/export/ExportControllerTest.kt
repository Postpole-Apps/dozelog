package com.postpole.dozelog.export

import com.postpole.dozelog.domain.export.ExportRange
import com.postpole.dozelog.telemetry.GuardedTelemetry
import com.postpole.dozelog.telemetry.RecordingSink
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ExportControllerTest {
    private class FakeExporter(private val result: File?) : CsvExporter {
        var exportCalls = 0
        var cleanups = 0
        override suspend fun export(babyId: String, range: ExportRange): File? {
            exportCalls++
            return result
        }

        override suspend fun cleanup() {
            cleanups++
        }
    }

    private val sink = RecordingSink()
    private val telemetry = GuardedTelemetry(sink, debug = true)

    @Test
    fun freeUserNeverReachesTheWriter() = runBlocking {
        val exporter = FakeExporter(File("x.csv"))
        val controller = ExportController({ false }, exporter, telemetry)
        ExportRange.entries.forEach { assertEquals(ExportOutcome.Locked, controller.export("baby", it)) }
        controller.onShared(ExportRange.ALL)
        assertEquals(0, exporter.exportCalls)
        assertTrue(sink.events.isEmpty())
    }

    @Test
    fun proUserGetsTheFile() = runBlocking {
        val file = File("x.csv")
        val exporter = FakeExporter(file)
        val outcome = ExportController({ true }, exporter, telemetry).export("baby", ExportRange.D7)
        assertEquals(ExportOutcome.Ready(file, ExportRange.D7), outcome)
        assertEquals(1, exporter.exportCalls)
    }

    @Test
    fun emptyRangeGivesNoFile() = runBlocking {
        val outcome = ExportController({ true }, FakeExporter(null), telemetry).export("baby", ExportRange.D30)
        assertEquals(ExportOutcome.Empty, outcome)
    }

    @Test
    fun sharedEventCarriesTheRangeOnly() {
        val controller = ExportController({ true }, FakeExporter(null), telemetry)
        controller.onShared(ExportRange.D30)
        controller.onShared(ExportRange.ALL)
        assertEquals(
            listOf("export_shared" to mapOf<String, Any>("range" to "days_30"), "export_shared" to mapOf<String, Any>("range" to "all")),
            sink.events.toList(),
        )
    }

    @Test
    fun cleanupDeletesThroughTheExporter() = runBlocking {
        val exporter = FakeExporter(null)
        ExportController({ false }, exporter, telemetry).cleanup()
        assertEquals(1, exporter.cleanups)
    }
}
