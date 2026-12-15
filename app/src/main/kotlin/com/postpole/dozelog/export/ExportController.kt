package com.postpole.dozelog.export

import com.postpole.dozelog.domain.export.ExportRange
import com.postpole.dozelog.telemetry.AllowedEvent
import com.postpole.dozelog.telemetry.AllowedParam
import com.postpole.dozelog.telemetry.ExportRangeParam
import com.postpole.dozelog.telemetry.Telemetry
import java.io.File

/** Writes the CSV for one baby. Returns null, and creates no file, when the range has no entries. */
interface CsvExporter {
    suspend fun export(babyId: String, range: ExportRange): File?

    /** Deletes the file of an earlier export. */
    suspend fun cleanup()
}

/** What an export attempt produced. */
sealed interface ExportOutcome {
    /** Not Pro: nothing was read or written. */
    data object Locked : ExportOutcome

    /** Nothing logged in the range: no file was created. */
    data object Empty : ExportOutcome

    data class Ready(val file: File, val range: ExportRange) : ExportOutcome
}

/** The Pro rule for export, kept free of Android so a unit test can prove a free user never reaches the writer. */
class ExportController(
    private val isPro: () -> Boolean,
    private val exporter: CsvExporter,
    private val telemetry: Telemetry,
) {
    suspend fun export(babyId: String, range: ExportRange): ExportOutcome {
        if (!isPro()) return ExportOutcome.Locked
        val file = exporter.export(babyId, range) ?: return ExportOutcome.Empty
        return ExportOutcome.Ready(file, range)
    }

    /** Called once the share sheet has opened. The event carries the range only, never baby data. */
    fun onShared(range: ExportRange) {
        if (!isPro()) return
        telemetry.log(AllowedEvent.EXPORT_SHARED, mapOf(AllowedParam.RANGE to range.toParam()))
    }

    suspend fun cleanup() = exporter.cleanup()
}

internal fun ExportRange.toParam(): ExportRangeParam = when (this) {
    ExportRange.D7 -> ExportRangeParam.DAYS_7
    ExportRange.D30 -> ExportRangeParam.DAYS_30
    ExportRange.ALL -> ExportRangeParam.ALL
}
