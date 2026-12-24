package com.postpole.dozelog.ui.today

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.postpole.dozelog.billing.BillingRepository
import com.postpole.dozelog.data.EntryRepository
import com.postpole.dozelog.data.SettingsRepository
import com.postpole.dozelog.data.TimerRepository
import com.postpole.dozelog.domain.onboarding.Checklist
import com.postpole.dozelog.domain.onboarding.ChecklistInputs
import com.postpole.dozelog.domain.onboarding.ChecklistStep
import com.postpole.dozelog.domain.onboarding.GettingStarted
import com.postpole.dozelog.telemetry.AllowedEvent
import com.postpole.dozelog.telemetry.AllowedParam
import com.postpole.dozelog.telemetry.StepsDoneParam
import com.postpole.dozelog.telemetry.Telemetry
import com.postpole.dozelog.widget.WidgetPlacement
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Clock
import javax.inject.Inject

/**
 * The "Getting started" card on Today. What shows is [GettingStarted]'s decision; this class feeds it the entries,
 * the reminder setting, Pro, running timers, the widget and the stored flags. Ticked steps are written back to the
 * settings DataStore, so they stay ticked. Nothing here touches the Room schema.
 */
@HiltViewModel
class GettingStartedViewModel @Inject constructor(
    private val settings: SettingsRepository,
    entries: EntryRepository,
    timers: TimerRepository,
    private val billing: BillingRepository,
    private val widget: WidgetPlacement,
    private val telemetry: Telemetry,
    private val clock: Clock,
) : ViewModel() {
    // The widget cannot be observed; the screen asks again whenever it comes back to the foreground.
    private val widgetPlaced = MutableStateFlow(widget.isPlaced())

    private val inputs: Flow<ChecklistInputs> = combine(
        combine(settings.checklistStartedAt, settings.checklistHidden, settings.checklistDone) { s, h, d -> Triple(s, h, d) },
        combine(entries.observeAnyFeed(), entries.observeAnySleep(), settings.feedReminderEnabled) { f, s, r -> Triple(f, s, r) },
        combine(timers.observeRunning().map { it.isNotEmpty() }, billing.isPro, widgetPlaced) { t, p, w -> Triple(t, p, w) },
    ) { (startedAt, hidden, stored), (feed, sleep, reminder), (timerRunning, pro, placed) ->
        ChecklistInputs(
            startedAtMs = startedAt,
            nowMs = clock.millis(),
            hidden = hidden,
            timerRunning = timerRunning,
            feedLogged = feed,
            sleepLogged = sleep,
            reminderOn = reminder,
            widgetPlaced = placed,
            isPro = pro,
            storedDone = stored.mapNotNullTo(HashSet()) { name -> ChecklistStep.entries.firstOrNull { it.name == name } },
        )
    }

    /** The card to show, or null for no card. */
    val checklist: StateFlow<Checklist?> = flow {
        // Start the window the first time Today is open after Setup (or after an upgrade).
        if (settings.setupComplete.first()) settings.startChecklistIfNeeded(clock.millis())
        emitAll(inputs)
    }
        .onEach { persistTicks(it) }
        .map { GettingStarted.evaluate(it) }
        .distinctUntilChanged()
        .catch { e ->
            report(e)
            emit(null)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    /** Free users get the Pro card from the widget step. */
    val isPro: Boolean get() = billing.isPro.value

    /** Keeps ticked steps ticked: writes the newly done ones to the settings DataStore. */
    private suspend fun persistTicks(i: ChecklistInputs) {
        val done = GettingStarted.doneSteps(i)
        if (done.any { it !in i.storedDone }) settings.markChecklistDone(done.mapTo(HashSet()) { it.name })
    }

    /** Call when the screen resumes: the widget may have been added or removed meanwhile. */
    fun refreshWidget() {
        widgetPlaced.value = widget.isPlaced()
    }

    /** "Hide": removes the card for good and sends the one event, with only the number of done steps. */
    fun hide() {
        val done = checklist.value?.doneCount ?: 0
        viewModelScope.launch {
            try {
                telemetry.log(
                    AllowedEvent.ONBOARDING_CHECKLIST_HIDDEN,
                    mapOf(AllowedParam.STEPS_DONE to StepsDoneParam.of(done)),
                )
                settings.hideChecklist()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                report(e)
            }
        }
    }

    private fun report(t: Throwable) {
        try {
            telemetry.recordNonFatal(t)
        } catch (_: Exception) {
            // Reporting must never be the thing that crashes.
        }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
