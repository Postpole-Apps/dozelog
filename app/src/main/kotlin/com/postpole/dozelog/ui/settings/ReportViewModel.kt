package com.postpole.dozelog.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.postpole.dozelog.billing.BillingRepository
import com.postpole.dozelog.data.BabyRepository
import com.postpole.dozelog.data.CurrentBabySource
import com.postpole.dozelog.data.db.Baby
import com.postpole.dozelog.domain.report.ReportAccess
import com.postpole.dozelog.domain.report.ReportRange
import com.postpole.dozelog.report.ReportGenerator
import com.postpole.dozelog.report.ReportOutcome
import com.postpole.dozelog.telemetry.AllowedEvent
import com.postpole.dozelog.telemetry.AllowedParam
import com.postpole.dozelog.telemetry.ExportFormat
import com.postpole.dozelog.telemetry.LimitParam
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

    /** Nothing was logged in the range, so no file was made. */
    data object Empty : ReportUiState
    data object Failed : ReportUiState
}

@HiltViewModel
class ReportViewModel(
    private val isPro: () -> Boolean,
    private val service: ReportGenerator,
    private val telemetry: Telemetry,
    private val currentBaby: CurrentBabySource,
    babies: BabyRepository,
) : ViewModel() {
    @Inject constructor(
        billing: BillingRepository,
        service: ReportGenerator,
        telemetry: Telemetry,
        currentBaby: CurrentBabySource,
        babies: BabyRepository,
    ) : this({ billing.isPro.value }, service, telemetry, currentBaby, babies)

    val activeBabies: StateFlow<List<Baby>> = babies.observeActive()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyList())

    private val _state = MutableStateFlow<ReportUiState>(ReportUiState.Idle)
    val state: StateFlow<ReportUiState> = _state

    /**
     * A "Share report" tap in History or Growth. A free user is counted (no baby data) and sent to the Pro
     * prompt; the caller opens the options dialog only for [ReportAccess.OPEN_OPTIONS].
     */
    fun onShareReportTapped(): ReportAccess {
        val access = ReportAccess.forEntitlement(isPro())
        if (access == ReportAccess.OPEN_PRO) {
            telemetry.log(AllowedEvent.FREE_LIMIT_HIT, mapOf(AllowedParam.LIMIT to LimitParam.PDF))
        }
        return access
    }

    /** The baby shown on Today, so the sheet opens on the one the user is looking at. */
    suspend fun defaultBabyId(): String? = currentBaby.selection.map { it.current?.id }.first()

    /** Pro only: a free user never reaches the PDF writer, whatever the UI did. */
    fun generate(babyId: String, range: ReportRange) {
        if (!isPro() || _state.value == ReportUiState.Working) return
        _state.value = ReportUiState.Working
        viewModelScope.launch {
            _state.value = try {
                when (val outcome = service.generate(babyId, range)) {
                    ReportOutcome.Empty -> ReportUiState.Empty
                    is ReportOutcome.Ready -> {
                        telemetry.log(AllowedEvent.EXPORT_COMPLETED, mapOf(AllowedParam.FORMAT to ExportFormat.PDF))
                        ReportUiState.Ready(outcome.file)
                    }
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
    private fun failed(t: Throwable): ReportUiState {
        runCatching { telemetry.recordNonFatal(t) }
        return ReportUiState.Failed
    }

    fun consumed() {
        _state.value = ReportUiState.Idle
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
