package com.postpole.dozelog.ads

import com.postpole.dozelog.billing.Entitlements
import com.postpole.dozelog.telemetry.AllowedEvent
import com.postpole.dozelog.telemetry.AllowedParam
import com.postpole.dozelog.telemetry.MethodParam
import com.postpole.dozelog.telemetry.Telemetry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.Duration
import java.time.Instant

/**
 * Baby-data facts the triggers need. A seam so `ads/` never imports `data/`: only counts cross
 * it, they are computed on the device and are never logged.
 */
interface ProPromptFacts {
    /** Entries with `deleted = 0`, all babies. */
    val entryCount: Flow<Int>

    /** Distinct local days with at least one entry of any baby. */
    suspend fun distinctEntryDays(): Int
}

/** A prompt a screen should render now. */
data class ActivePrompt(val trigger: ProTrigger, val screen: PromptScreen) {
    val surface: PromptSurface get() = trigger.surface
}

/** What only the screen knows. Everything else in [PromptContext] is filled in by the coordinator. */
data class ScreenSignals(
    val keyboardOpen: Boolean = false,
    val undoSnackbarVisible: Boolean = false,
    val hardGateLockedCardVisible: Boolean = false,
)

/**
 * The façade the screens call. A prompt is only ever offered at a rest point: the screen calls
 * [onEntrySaved], [onGrowthSaved], [onBabyCountChanged] or (for the one approved exception)
 * [onTrendsOpened] when a save or finish has completed, which adds any trigger that fired to the
 * pending list and opens a short rest-point window. Opening a screen, cold start and resume never
 * open one. [promptFor] then offers the prompt once [ProPromptPolicy] says SHOW.
 *
 * The rest-point window lives in memory only, so a process restart never shows a prompt.
 */
class ProPromptCoordinator(
    private val store: ProPromptStore,
    private val policy: ProPromptPolicy,
    private val configs: StateFlow<ProPromptConfig>,
    private val entitlements: StateFlow<Entitlements>,
    private val session: SessionTracker,
    private val timers: RunningTimerSource,
    private val facts: ProPromptFacts,
    private val telemetry: Telemetry,
    private val clock: Clock,
    private val scope: CoroutineScope,
) {
    private val restPointAt = MutableStateFlow<Instant?>(null)
    private val latched = MutableStateFlow<ActivePrompt?>(null)

    init {
        // Buying anything that hides Pro prompts clears every pending one and closes an open one.
        scope.launch {
            entitlements.map(::accessOf).distinctUntilChanged().collect { access ->
                if (access != ProAccess.FREE) {
                    store.update { it.copy(pending = emptyList()) }
                    latched.value?.let { open ->
                        latched.value = null
                        logDismissed(open, MethodParam.CLOSE)
                    }
                }
            }
        }
    }

    // region triggers

    /** Call after an entry was saved or a timer finished and the user is back on a main screen. */
    suspend fun onEntrySaved() {
        val threshold = configs.value.entriesThreshold
        val count = facts.entryCount.first()
        val done = store.state.first().entriesMilestoneDone
        if (!done && count >= threshold) fire(ProTrigger.ENTRIES_MILESTONE, PromptScreen.TODAY)
        openRestPoint()
    }

    /** Call after a growth entry was saved; [returnScreen] is the main screen the save returned to. */
    suspend fun onGrowthSaved(returnScreen: PromptScreen) {
        if (facts.distinctEntryDays() >= configs.value.growthMinDays) fire(ProTrigger.GROWTH_LOGGED, returnScreen)
        openRestPoint()
    }

    suspend fun onBabyCountChanged(old: Int, new: Int) {
        if (old == 1 && new == 2) fire(ProTrigger.SECOND_BABY_ADDED, PromptScreen.TODAY)
        openRestPoint()
    }

    /** The one approved exception: Trends open is itself a rest point for the inline week-full card. */
    suspend fun onTrendsOpened() {
        if (facts.distinctEntryDays() >= TRENDS_WEEK_DAYS) fire(ProTrigger.TRENDS_WEEK_FULL, PromptScreen.TRENDS)
        openRestPoint()
    }

    /** Every hard gate calls this when it shows its paywall; automatic prompts then wait 48 h. */
    suspend fun onHardGateShown() {
        val now = clock.instant()
        store.update { it.copy(lastHardGate = now) }
    }

    private suspend fun fire(trigger: ProTrigger, screen: PromptScreen) {
        if (accessOf(entitlements.value) != ProAccess.FREE) return
        val pending = PendingPrompt(trigger, clock.instant(), session.sessionNumber.value, screen)
        store.update { s -> if (s.pending.any { it.trigger == trigger }) s else s.copy(pending = s.pending + pending) }
    }

    private fun openRestPoint() {
        restPointAt.value = clock.instant()
    }

    // endregion

    /**
     * The prompt [screen] should render now, or null. [ctx] carries the screen's own signals
     * (keyboard, Undo snackbar, locked card); the rest is read here. A prompt that has been shown
     * stays active until it is dismissed or answered, whatever the caps say afterwards.
     */
    fun promptFor(screen: PromptScreen, ctx: Flow<ScreenSignals>): StateFlow<ActivePrompt?> {
        val inputs = combine(store.state, configs, entitlements, session.sessionNumber) { state, config, owned, number ->
            Inputs(state, config, accessOf(owned), number)
        }
        val evaluated = combine(inputs, timers.observeAnyRunning(), facts.entryCount, ctx, restPointAt) {
                i, running, count, signals, restAt ->
            resolve(screen, i, running, count, signals, restAt)
        }
        return combine(evaluated, latched) { next, open -> open?.takeIf { it.screen == screen } ?: next }
            .stateIn(scope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)
    }

    private class Inputs(val state: ProPromptState, val config: ProPromptConfig, val access: ProAccess, val session: Int)

    private suspend fun resolve(
        screen: PromptScreen,
        inputs: Inputs,
        anyTimerRunning: Boolean,
        entryCount: Int,
        signals: ScreenSignals,
        restAt: Instant?,
    ): ActivePrompt? {
        if (inputs.access != ProAccess.FREE) return null
        val now = clock.instant()
        var state = inputs.state

        // The milestone is re-checked at show time: an undo that drops the count cancels it.
        if (state.pending.any { it.trigger == ProTrigger.ENTRIES_MILESTONE } &&
            entryCount < inputs.config.entriesThreshold
        ) {
            state = removePending(state, ProTrigger.ENTRIES_MILESTONE)
        }

        val ctx = PromptContext(
            access = inputs.access,
            sessionNumber = inputs.session,
            installDay = session.installDay,
            anyTimerRunning = anyTimerRunning,
            keyboardOpen = signals.keyboardOpen,
            undoSnackbarVisible = signals.undoSnackbarVisible,
            interstitialShownThisSession = session.interstitialShownThisSession,
            proPromptShownThisSession = session.proPromptShownThisSession,
            hardGateLockedCardVisible = signals.hardGateLockedCardVisible,
        )
        // Each DROP removes one pending item, so this ends.
        repeat(state.pending.size + 1) {
            val outcome = policy.evaluate(screen, ctx, state, inputs.config, now)
            when (outcome.decision) {
                PromptDecision.DROP -> state = removePending(state, outcome.trigger ?: return null)
                PromptDecision.SHOW -> return outcome.trigger
                    ?.takeIf { isRestPoint(restAt, now) }
                    ?.let { ActivePrompt(it, screen) }
                PromptDecision.DEFER, PromptDecision.NONE -> return null
            }
        }
        return null
    }

    private suspend fun removePending(state: ProPromptState, trigger: ProTrigger): ProPromptState {
        store.update { s -> s.copy(pending = s.pending.filterNot { it.trigger == trigger }) }
        return state.copy(pending = state.pending.filterNot { it.trigger == trigger })
    }

    private fun isRestPoint(restAt: Instant?, now: Instant): Boolean =
        restAt != null && Duration.between(restAt, now) <= REST_POINT_WINDOW

    // region events

    /** The UI calls this once the prompt is actually on screen: this is when the caps start counting. */
    suspend fun onShown(prompt: ActivePrompt) {
        if (latched.value == prompt) return
        latched.value = prompt
        restPointAt.value = null
        session.markProPromptShown()
        val now = clock.instant()
        store.update { s ->
            s.copy(
                lastSheetShown = if (prompt.surface == PromptSurface.SHEET) now else s.lastSheetShown,
                lastCardShown = if (prompt.surface == PromptSurface.CARD) now else s.lastCardShown,
                entriesMilestoneDone = s.entriesMilestoneDone || prompt.trigger == ProTrigger.ENTRIES_MILESTONE,
                pending = s.pending.filterNot { it.trigger == prompt.trigger },
            )
        }
        telemetry.log(
            AllowedEvent.PRO_PROMPT_SHOWN,
            mapOf(AllowedParam.TRIGGER to prompt.trigger.param, AllowedParam.SURFACE to prompt.surface.param),
        )
    }

    suspend fun onDismissed(prompt: ActivePrompt, method: MethodParam) {
        val now = clock.instant()
        store.update { s ->
            when (prompt.surface) {
                PromptSurface.SHEET -> s.copy(sheetDismissals = s.sheetDismissals + 1)
                PromptSurface.CARD -> s.copy(
                    cardDismissals = s.cardDismissals + (prompt.trigger to ((s.cardDismissals[prompt.trigger] ?: 0) + 1)),
                    cardLastDismissal = s.cardLastDismissal + (prompt.trigger to now),
                )
            }
        }
        clearLatched(prompt)
        logDismissed(prompt, method)
    }

    /**
     * A CTA tap counts as shown and starts the 14-day re-show window like a dismissal does, without
     * adding a dismissal. The caller navigates to the Pro screen with `auto_<trigger>`.
     */
    suspend fun onCta(prompt: ActivePrompt) {
        val now = clock.instant()
        store.update { s ->
            if (prompt.surface == PromptSurface.CARD) {
                s.copy(cardLastDismissal = s.cardLastDismissal + (prompt.trigger to now))
            } else {
                s
            }
        }
        clearLatched(prompt)
        telemetry.log(
            AllowedEvent.PRO_PROMPT_CTA_TAP,
            mapOf(AllowedParam.TRIGGER to prompt.trigger.param, AllowedParam.SURFACE to prompt.surface.param),
        )
    }

    private fun clearLatched(prompt: ActivePrompt) {
        if (latched.value == prompt) latched.value = null
    }

    private fun logDismissed(prompt: ActivePrompt, method: MethodParam) {
        telemetry.log(
            AllowedEvent.PRO_PROMPT_DISMISSED,
            mapOf(
                AllowedParam.TRIGGER to prompt.trigger.param,
                AllowedParam.SURFACE to prompt.surface.param,
                AllowedParam.METHOD to method,
            ),
        )
    }

    // endregion

    companion object {
        /** How long after a save or finish the rest point stays open. */
        val REST_POINT_WINDOW: Duration = Duration.ofMinutes(5)
        const val TRENDS_WEEK_DAYS = 7
        private const val STOP_TIMEOUT_MS = 5_000L

        fun accessOf(owned: Entitlements): ProAccess = when {
            owned.ownsPro -> ProAccess.PRO
            owned.ownsRemoveAds -> ProAccess.REMOVE_ADS
            else -> ProAccess.FREE
        }
    }
}
