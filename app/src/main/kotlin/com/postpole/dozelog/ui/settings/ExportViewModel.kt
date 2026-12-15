package com.postpole.dozelog.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.postpole.dozelog.billing.BillingRepository
import com.postpole.dozelog.data.BabyRepository
import com.postpole.dozelog.data.CurrentBabySource
import com.postpole.dozelog.data.db.Baby
import com.postpole.dozelog.domain.export.ExportRange
import com.postpole.dozelog.export.CsvExporter
import com.postpole.dozelog.export.ExportController
import com.postpole.dozelog.export.ExportOutcome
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
import javax.inject.Inject

/** What the export sheet shows. */
sealed interface ExportUiState {
    data object Idle : ExportUiState
    data object Working : ExportUiState

    /** The range has no entries: no file was made. */
    data object Empty : ExportUiState

    /** The CSV is written; the screen hands it to the share sheet. */
    data class Ready(val outcome: ExportOutcome.Ready) : ExportUiState
    data object Failed : ExportUiState
}

@HiltViewModel
class ExportViewModel @Inject constructor(
    billing: BillingRepository,
    exporter: CsvExporter,
    telemetry: Telemetry,
    private val currentBaby: CurrentBabySource,
    babies: BabyRepository,
) : ViewModel() {
    private val controller = ExportController({ billing.isPro.value }, exporter, telemetry)

    val activeBabies: StateFlow<List<Baby>> = babies.observeActive()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyList())

    private val _state = MutableStateFlow<ExportUiState>(ExportUiState.Idle)
    val state: StateFlow<ExportUiState> = _state

    init {
        // The file of the last export is removed the next time Export opens.
        viewModelScope.launch { runCatching { controller.cleanup() } }
    }

    /** The baby shown on Today, so the sheet opens on the one the user is looking at. */
    suspend fun defaultBabyId(): String? = currentBaby.selection.map { it.current?.id }.first()

    fun export(babyId: String, range: ExportRange) {
        if (_state.value == ExportUiState.Working) return
        _state.value = ExportUiState.Working
        viewModelScope.launch {
            _state.value = try {
                when (val outcome = controller.export(babyId, range)) {
                    ExportOutcome.Locked -> ExportUiState.Idle
                    ExportOutcome.Empty -> ExportUiState.Empty
                    is ExportOutcome.Ready -> ExportUiState.Ready(outcome)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                ExportUiState.Failed
            }
        }
    }

    /** The share sheet opened for [range]. */
    fun onShared(range: ExportRange) = controller.onShared(range)

    fun consumed() {
        _state.value = ExportUiState.Idle
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
