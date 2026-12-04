package com.postpole.dozelog.ui.pro

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.postpole.dozelog.ads.ActivePrompt
import com.postpole.dozelog.ads.ProPromptCoordinator
import com.postpole.dozelog.ads.PromptScreen
import com.postpole.dozelog.ads.ScreenSignals
import com.postpole.dozelog.billing.BillingRepository
import com.postpole.dozelog.billing.ProductIds
import com.postpole.dozelog.data.EntryRepository
import com.postpole.dozelog.telemetry.MethodParam
import com.postpole.dozelog.ui.common.dailyCounts
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.ZoneId
import javax.inject.Inject

/** Feeds the shared Pro sheet and card: the prompt to show, the price and the user's own 30-day preview. */
@HiltViewModel
class ProPromptViewModel @Inject constructor(
    private val coordinator: ProPromptCoordinator,
    billing: BillingRepository,
    entries: EntryRepository,
    clock: Clock,
) : ViewModel() {
    /** Play's formatted price, or null while it isn't loaded: never a hardcoded value. */
    val price: StateFlow<String?> = billing.price(ProductIds.PRO)

    /** The user's own feeds per local day for the last 30 days (all babies), oldest first. */
    val previewCounts: StateFlow<List<Int>> = run {
        val zone = ZoneId.systemDefault()
        val today = clock.instant().atZone(zone).toLocalDate()
        entries.observeFeedStarts(today.minusDays(PREVIEW_DAYS - 1L).atStartOfDay(zone).toInstant())
            .map { dailyCounts(it, today, zone, PREVIEW_DAYS) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), List(PREVIEW_DAYS) { 0 })
    }

    fun promptFor(screen: PromptScreen, signals: Flow<ScreenSignals>): StateFlow<ActivePrompt?> =
        coordinator.promptFor(screen, signals)

    fun onShown(prompt: ActivePrompt) {
        viewModelScope.launch { coordinator.onShown(prompt) }
    }

    fun onDismissed(prompt: ActivePrompt, method: MethodParam) {
        viewModelScope.launch { coordinator.onDismissed(prompt, method) }
    }

    fun onCta(prompt: ActivePrompt) {
        viewModelScope.launch { coordinator.onCta(prompt) }
    }

    private companion object {
        const val PREVIEW_DAYS = 30
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
