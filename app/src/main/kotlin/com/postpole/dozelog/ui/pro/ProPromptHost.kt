package com.postpole.dozelog.ui.pro

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.postpole.dozelog.ads.ActivePrompt
import com.postpole.dozelog.ads.DismissMethod
import com.postpole.dozelog.ads.ProPromptCoordinator
import com.postpole.dozelog.ads.PromptScreen
import com.postpole.dozelog.ads.ScreenSignals
import com.postpole.dozelog.billing.BillingRepository
import com.postpole.dozelog.billing.ProductIds
import com.postpole.dozelog.data.EntryRepository
import com.postpole.dozelog.telemetry.SurfaceParam
import com.postpole.dozelog.telemetry.TriggerParam
import com.postpole.dozelog.ui.theme.Sizes
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject

@HiltViewModel
class ProPromptViewModel @Inject constructor(
    private val coordinator: ProPromptCoordinator,
    billing: BillingRepository,
    entries: EntryRepository,
    clock: Clock,
) : ViewModel() {
    val price: StateFlow<String?> = billing.price(ProductIds.PRO)

    /** The user's own feed counts for the last 30 local days, oldest first. */
    val feedCounts: StateFlow<List<Int>> = run {
        val zone = ZoneId.systemDefault()
        entries.observeDailyFeedCounts(LocalDate.now(clock.withZone(zone)), PREVIEW_DAYS, zone)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), List(PREVIEW_DAYS) { 0 })

    fun promptFor(screen: PromptScreen, signals: StateFlow<ScreenSignals>) = coordinator.promptFor(screen, signals)

    fun registerCardSlot(screen: PromptScreen) = coordinator.registerCardSlot(screen)

    fun unregisterCardSlot(screen: PromptScreen) = coordinator.unregisterCardSlot(screen)

    fun onShown(prompt: ActivePrompt) {
        viewModelScope.launch { coordinator.onShown(prompt) }
    }

    fun onDismissed(prompt: ActivePrompt, method: DismissMethod) {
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

/**
 * Hosts the Pro sheet for [screen] (Today). [signals] says whether the keyboard or the Undo
 * snackbar is up; the sheet only appears at a rest point. A CTA tap calls [onOpenPro] with the
 * `auto_<trigger>` value for the Pro route.
 */
@Composable
fun ProPromptSheetHost(
    screen: PromptScreen,
    onOpenPro: (TriggerParam) -> Unit,
    modifier: Modifier = Modifier,
    signals: ScreenSignals = ScreenSignals(),
    viewModel: ProPromptViewModel = hiltViewModel(),
) {
    val prompt by rememberPrompt(viewModel, screen, signals)
    val sheet = prompt?.takeIf { it.surface == SurfaceParam.SHEET } ?: return
    LaunchedEffect(sheet) { viewModel.onShown(sheet) }
    val price by viewModel.price.collectAsStateWithLifecycle()
    val counts by viewModel.feedCounts.collectAsStateWithLifecycle()
    ProPromptSheet(
        price = price,
        dailyFeedCounts = counts,
        onCta = {
            viewModel.onCta(sheet)
            onOpenPro(sheet.trigger.autoParam)
        },
        onDismiss = { viewModel.onDismissed(sheet, it) },
    )
}

/**
 * The card slot a screen places in its content flow. Declaring the slot is what lets card
 * prompts for [screen] show; a screen without one keeps them pending. [trendsPreview] is for Trends.
 */
@Composable
fun ProPromptCardSlot(
    screen: PromptScreen,
    onOpenPro: (TriggerParam) -> Unit,
    modifier: Modifier = Modifier,
    signals: ScreenSignals = ScreenSignals(),
    trendsPreview: Boolean = false,
    viewModel: ProPromptViewModel = hiltViewModel(),
) {
    DisposableEffect(screen) {
        viewModel.registerCardSlot(screen)
        onDispose { viewModel.unregisterCardSlot(screen) }
    }
    val prompt by rememberPrompt(viewModel, screen, signals)
    val card = prompt?.takeIf { it.surface == SurfaceParam.CARD } ?: return
    LaunchedEffect(card) { viewModel.onShown(card) }
    val price by viewModel.price.collectAsStateWithLifecycle()
    val counts by viewModel.feedCounts.collectAsStateWithLifecycle()
    ProPromptCard(
        trigger = card.trigger,
        price = price,
        trendsPreview = counts.takeIf { trendsPreview },
        onCta = {
            viewModel.onCta(card)
            onOpenPro(card.trigger.autoParam)
        },
        onDismiss = { viewModel.onDismissed(card, it) },
        modifier = modifier.padding(horizontal = Sizes.screenMargin),
    )
}

@Composable
private fun rememberPrompt(
    viewModel: ProPromptViewModel,
    screen: PromptScreen,
    signals: ScreenSignals,
): androidx.compose.runtime.State<ActivePrompt?> {
    val signalFlow = remember { MutableStateFlow(signals) }
    LaunchedEffect(signals) { signalFlow.value = signals }
    val flow = remember(screen) { viewModel.promptFor(screen, signalFlow) }
    return flow.collectAsStateWithLifecycle()
}
