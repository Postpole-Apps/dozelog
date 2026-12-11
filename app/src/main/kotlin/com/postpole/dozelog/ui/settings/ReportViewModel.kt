package com.postpole.dozelog.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.postpole.dozelog.billing.BillingRepository
import com.postpole.dozelog.data.BabyRepository
import com.postpole.dozelog.data.CurrentBabySource
import com.postpole.dozelog.data.db.Baby
import com.postpole.dozelog.domain.report.ReportRange
import com.postpole.dozelog.report.ReportService
import com.postpole.dozelog.telemetry.AllowedEvent
import com.postpole.dozelog.telemetry.AllowedParam
import com.postpole.dozelog.telemetry.ExportFormat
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

/** What the report options sheet shows. */
sealed interface ReportUiState {
    data object Idle : ReportUiState
    data object Working : ReportUiState

    /** The PDF is written; the screen hands [file] to the share sheet. */
    data class Ready(val file: File) : ReportUiState
    data object Failed : ReportUiState
}

@HiltViewModel
class ReportViewModel @Inject constructor(
    private val billing: BillingRepository,
    private val service: ReportService,
    private val telemetry: Telemetry,
    private val currentBaby: CurrentBabySource,
    babies: BabyRepository,
) : ViewModel() {
    val activeBabies: StateFlow<List<Baby>> = babies.observeActive()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyList())

    private val _state = MutableStateFlow<ReportUiState>(ReportUiState.Idle)
    val state: StateFlow<ReportUiState> = _state

    /** The baby shown on Today, so the sheet opens on the one the user is looking at. */
    suspend fun defaultBabyId(): String? = currentBaby.selection.map { it.current?.id }.first()

    /** Pro only: a free user never reaches the PDF writer, whatever the UI did. */
    fun generate(babyId: String, range: ReportRange) {
        if (!billing.isPro.value || _state.value == ReportUiState.Working) return
        _state.value = ReportUiState.Working
        viewModelScope.launch {
            _state.value = try {
                val file = service.generate(babyId, range)
                telemetry.log(AllowedEvent.EXPORT_COMPLETED, mapOf(AllowedParam.FORMAT to ExportFormat.PDF))
                ReportUiState.Ready(file)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                ReportUiState.Failed
            }
        }
    }

    fun consumed() {
        _state.value = ReportUiState.Idle
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
