package com.postpole.dozelog.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.postpole.dozelog.billing.BillingRepository
import com.postpole.dozelog.data.BabyRepository
import com.postpole.dozelog.data.CurrentBabySource
import com.postpole.dozelog.data.db.Baby
import com.postpole.dozelog.domain.export.ExportRange
import com.postpole.dozelog.export.CsvExporter
import com.postpole.dozelog.export.ExportOutcome
import com.postpole.dozelog.telemetry.AllowedEvent
import com.postpole.dozelog.telemetry.AllowedParam
import com.postpole.dozelog.telemetry.ExportRangeParam
import com.postpole.dozelog.telemetry.Telemetry
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

/** What the export sheet shows. */
sealed interface ExportUiState {
    data object Idle : ExportUiState
    data object Working : ExportUiState

    /** The CSV is written; the screen hands [file] to the share sheet. */
    data class Ready(val file: File, val range: ExportRange) : ExportUiState

    /** Nothing in the range, so no file was made. */
    data object Empty : ExportUiState
    data object Failed : ExportUiState
}

@HiltViewModel
class ExportViewModel(
    private val isPro: () -> Boolean,
    private val exporter: CsvExporter,
    private val telemetry: Telemetry,
    private val currentBaby: CurrentBabySource,
    babies: BabyRepository,
) : ViewModel() {
    @Inject constructor(
        billing: BillingRepository,
        exporter: CsvExporter,
        telemetry: Telemetry,
        currentBaby: CurrentBabySource,
        babies: BabyRepository,
    ) : this({ billing.isPro.value }, exporter, telemetry, currentBaby, babies)

    val activeBabies: StateFlow<List<Baby>> = babies.observeActive()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyList())

    private val _state = MutableStateFlow<ExportUiState>(ExportUiState.Idle)
    val state: StateFlow<ExportUiState> = _state

    init {
        // The previous export is deleted the next time Export opens.
        if (isPro()) viewModelScope.launch { runCatching { exporter.clearOldExports() } }
    }

    /** The baby shown on Today, so the sheet opens on the one the user is looking at. */
    suspend fun defaultBabyId(): String? = currentBaby.selection.map { it.current?.id }.first()

    /** Pro only: a free user never reaches the CSV writer, whatever the UI did. */
    fun export(babyId: String, range: ExportRange) {
        if (!isPro() || _state.value == ExportUiState.Working) return
        _state.value = ExportUiState.Working
        viewModelScope.launch {
            _state.value = try {
                when (val outcome = exporter.export(babyId, range)) {
                    ExportOutcome.Empty -> ExportUiState.Empty
                    is ExportOutcome.Ready -> ExportUiState.Ready(outcome.file, outcome.range)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed(e)
            } catch (e: OutOfMemoryError) {
                failed(e)
            }
        }
    }

    /** Reports a sanitized non-fatal (class name and stack only) and shows the error message. */
    private fun failed(t: Throwable): ExportUiState {
        runCatching { telemetry.recordNonFatal(t) }
        return ExportUiState.Failed
    }

    /** The share sheet opened. Only the range goes into the event, never baby data. */
    fun onShared(range: ExportRange) {
        telemetry.log(AllowedEvent.EXPORT_SHARED, mapOf(AllowedParam.RANGE to range.param()))
    }

    fun consumed() {
        _state.value = ExportUiState.Idle
    }

    private fun ExportRange.param() = when (this) {
        ExportRange.D7 -> ExportRangeParam.LAST_7_DAYS
        ExportRange.D30 -> ExportRangeParam.LAST_30_DAYS
        ExportRange.ALL -> ExportRangeParam.ALL
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
