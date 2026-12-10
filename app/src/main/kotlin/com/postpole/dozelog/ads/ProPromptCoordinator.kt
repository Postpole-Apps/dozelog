package com.postpole.dozelog.ads

import com.postpole.dozelog.billing.Entitlements
import com.postpole.dozelog.telemetry.AllowedEvent
import com.postpole.dozelog.telemetry.AllowedParam
import com.postpole.dozelog.telemetry.MethodParam
import com.postpole.dozelog.telemetry.SurfaceParam
import com.postpole.dozelog.telemetry.Telemetry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Clock

/**
 * Two counts from Room, computed on the device and never logged. A seam so `ads/` never imports
 * `data/`: baby data must not reach ads or analytics.
 */
interface PromptStats {
    /** Entries with `deleted = 0`, any baby. */
    suspend fun activeEntryCount(): Int

    /** Distinct local days with at least one entry, any baby, `deleted = 0`. */
    suspend fun daysWithEntries(): Int
}

/** What the Babies screen tells the coordinator. A seam so tests can count the calls. */
interface BabyPromptHooks {
    /** The active baby count changed. */
    suspend fun onBabyCountChanged(old: Int, new: Int)

    /** The free-limit sheet was shown. */
    suspend fun onHardGateShown()
}

/** The prompt a screen should show now. */
data class ActivePrompt(val trigger: ProTrigger, val screen: PromptScreen) {
    val surface: SurfaceParam get() = trigger.surface
}

/** How the user dismissed a prompt. Maps one to one onto the `method` event param. */
enum class DismissMethod(val param: MethodParam) {
    CLOSE(MethodParam.CLOSE),
    NOT_NOW(MethodParam.NOT_NOW),
    SWIPE(MethodParam.SWIPE),
}

/** What only the screen knows. Everything else the policy needs the coordinator reads itself. */
data class ScreenSignals(
    val keyboardOpen: Boolean = false,
    val undoSnackbarVisible: Boolean = false,
    val hardGateLockedCardVisible: Boolean = false,
)

/**
 * The façade the screens call. Triggers add pending items; [promptFor] evaluates the single
 * [ProPromptPolicy] and only after a rest point in the current session (a completed save or
 * finish, or opening Trends), so nothing shows at launch or on resume.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ProPromptCoordinator(
    private val store: ProPromptStore,
    private val policy: ProPromptPolicy,
    private val configSource: ProPromptConfigSource,
    private val session: SessionTracker,
    private val entitlements: StateFlow<Entitlements>,
    private val timers: RunningTimerSource,
    private val stats: PromptStats,
    private val telemetry: Telemetry,
    private val clock: Clock,
    private val scope: CoroutineScope,
) : BabyPromptHooks {
    /** Session number in which the last rest point happened; 0 for none. */
    private val restPointSession = MutableStateFlow(0)
    private val active = MutableStateFlow<ActivePrompt?>(null)
    private val cardSlots = MutableStateFlow<Set<PromptScreen>>(emptySet())

    private var started = false

    /** Call once at app start. Clears everything when an entitlement is bought. */
    fun start() {
        if (started) return
        started = true
        configSource.start()
        scope.launch {
            entitlements.map { access(it) }.distinctUntilChanged().collect { access ->
                if (access != AccessLevel.FREE) onEntitlementBought()
            }
        }
    }

    private fun access(e: Entitlements) = when {
        e.ownsPro -> AccessLevel.PRO
        e.ownsRemoveAds -> AccessLevel.REMOVE_ADS
        else -> AccessLevel.FREE
    }

    private suspend fun onEntitlementBought() {
        store.update { it.copy(pending = emptyList()) }
        val shown = active.value ?: return
        active.value = null
        telemetry.log(
            AllowedEvent.PRO_PROMPT_DISMISSED,
            mapOf(
                AllowedParam.TRIGGER to shown.trigger.param,
                AllowedParam.SURFACE to shown.surface,
                AllowedParam.METHOD to MethodParam.CLOSE,
            ),
        )
    }

    /** A card slot is on screen. Without one, a card prompt for that screen stays pending. */
    fun registerCardSlot(screen: PromptScreen) {
        cardSlots.value = cardSlots.value + screen
    }

    fun unregisterCardSlot(screen: PromptScreen) {
        cardSlots.value = cardSlots.value - screen
    }

    // Triggers

    /** After an entry is saved or a timer finished and the user is back on a main screen. */
    suspend fun onEntrySaved() {
        markRestPoint()
        if (!isFree()) return
        val count = stats.activeEntryCount()
        val threshold = configSource.config.value.entriesThreshold
        if (count >= threshold) fire(ProTrigger.ENTRIES_MILESTONE, PromptScreen.TODAY)
    }

    /** After a growth entry is saved; [returnScreen] is the main screen the save returns to. */
    suspend fun onGrowthSaved(returnScreen: PromptScreen) {
        markRestPoint()
        if (!isFree()) return
        if (stats.daysWithEntries() >= configSource.config.value.growthMinDays) {
            fire(ProTrigger.GROWTH_LOGGED, returnScreen)
        }
    }

    /** The active baby count changed. Only 1 to 2 fires; the card waits for the next session. */
    override suspend fun onBabyCountChanged(old: Int, new: Int) {
        if (!isFree()) return
        if (old == 1 && new == 2) fire(ProTrigger.SECOND_BABY_ADDED, PromptScreen.TODAY)
    }

    /** Trends was opened: the one approved rest point that isn't a save. */
    suspend fun onTrendsOpened() {
        markRestPoint()
        if (!isFree()) return
        if (stats.daysWithEntries() >= ProPromptConfig.TRENDS_WEEK_DAYS) fire(ProTrigger.TRENDS_WEEK_FULL, PromptScreen.TRENDS)
    }

    /** Called by every hard gate: no automatic prompt for the next 48 h. */
    override suspend fun onHardGateShown() {
        val now = clock.instant()
        store.update { it.copy(lastHardGate = now) }
    }

    private fun markRestPoint() {
        restPointSession.value = session.sessionNumber.value
    }

    private fun isFree() = access(entitlements.value) == AccessLevel.FREE

    private suspend fun fire(trigger: ProTrigger, screen: PromptScreen) {
        val now = clock.instant()
        val sessionNumber = session.sessionNumber.value
        store.update { s ->
            val alreadyDone = trigger == ProTrigger.ENTRIES_MILESTONE && s.entriesMilestoneDone
            val kept = s.pending.filterNot { policy.isExpired(it, now) }
            if (alreadyDone || kept.any { it.trigger == trigger }) {
                s.copy(pending = kept)
            } else {
                s.copy(pending = kept + PendingPrompt(trigger, now, sessionNumber, screen))
            }
        }
    }

    // Evaluation

    /**
     * The prompt [screen] should show, or null. Collect it from the screen; it re-evaluates when
     * anything the policy depends on changes. Once a prompt has been shown it stays here until the
     * user dismisses it, taps the CTA, or buys something.
     */
    fun promptFor(screen: PromptScreen, signals: Flow<ScreenSignals> = flowOf(ScreenSignals())): StateFlow<ActivePrompt?> =
        combine(
            combine(store.state, configSource.config, entitlements, session.sessionNumber, timers.observeAnyRunning()) {
                    state, config, owned, sessionNumber, running ->
                Snapshot(state, config, access(owned), sessionNumber, running)
            },
            signals,
            combine(restPointSession, active, cardSlots) { rest, shown, slots -> Triple(rest, shown, slots) },
        ) { snapshot, screenSignals, (rest, shown, slots) ->
            Resolve(snapshot, screenSignals, rest, shown, slots)
        }
            .mapLatest { resolve(screen, it) }
            .stateIn(scope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    /** The same evaluation as [promptFor], once, from the current values. */
    suspend fun currentPrompt(screen: PromptScreen, signals: ScreenSignals = ScreenSignals()): ActivePrompt? =
        resolve(
            screen,
            Resolve(
                Snapshot(
                    store.state.first(),
                    configSource.config.value,
                    access(entitlements.value),
                    session.sessionNumber.value,
                    timers.observeAnyRunning().first(),
                ),
                signals,
                restPointSession.value,
                active.value,
                cardSlots.value,
            ),
        )

    private class Snapshot(
        val state: ProPromptState,
        val config: ProPromptConfig,
        val access: AccessLevel,
        val sessionNumber: Int,
        val timerRunning: Boolean,
    )

    private class Resolve(
        val snapshot: Snapshot,
        val signals: ScreenSignals,
        val restPointSession: Int,
        val shown: ActivePrompt?,
        val cardSlots: Set<PromptScreen>,
    )

    private suspend fun resolve(screen: PromptScreen, r: Resolve): ActivePrompt? {
        r.shown?.let { return it.takeIf { prompt -> prompt.screen == screen } }
        val snap = r.snapshot
        if (!snap.config.enabled || snap.access != AccessLevel.FREE) return null
        if (r.restPointSession == 0 || r.restPointSession != snap.sessionNumber) return null

        val now = clock.instant()
        var pending = snap.state.pending.filter { it.trigger.surface == SurfaceParam.SHEET || screen in r.cardSlots }

        // The milestone is checked again at show time: an undone entry cancels it.
        if (pending.any { it.trigger == ProTrigger.ENTRIES_MILESTONE && it.screen == screen } &&
            stats.activeEntryCount() < snap.config.entriesThreshold
        ) {
            store.update { s -> s.copy(pending = s.pending.filterNot { it.trigger == ProTrigger.ENTRIES_MILESTONE }) }
            pending = pending.filterNot { it.trigger == ProTrigger.ENTRIES_MILESTONE }
        }

        val ctx = PromptContext(
            access = snap.access,
            sessionNumber = snap.sessionNumber,
            installDay = session.installDay,
            anyTimerRunning = snap.timerRunning,
            keyboardOpen = r.signals.keyboardOpen,
            undoSnackbarVisible = r.signals.undoSnackbarVisible,
            interstitialShownThisSession = session.interstitialShownThisSession,
            proPromptShownThisSession = session.proPromptShownThisSession,
            hardGateLockedCardVisible = r.signals.hardGateLockedCardVisible,
        )
        val outcome = policy.evaluate(screen, ctx, snap.state.copy(pending = pending), snap.config, now)
        return when (outcome.decision) {
            PromptDecision.SHOW -> outcome.trigger?.let { ActivePrompt(it, screen) }
            PromptDecision.DROP -> {
                store.update { s -> s.copy(pending = s.pending.filterNot { it.trigger == outcome.trigger }) }
                null
            }
            PromptDecision.DEFER, PromptDecision.NONE -> null
        }
    }

    // Outcomes

    /** The prompt is on screen. Uses up the caps and removes it from the pending list. */
    suspend fun onShown(prompt: ActivePrompt) {
        if (active.value == prompt) return
        active.value = prompt
        session.markProPromptShown()
        val now = clock.instant()
        store.update { s ->
            val rest = s.copy(pending = s.pending.filterNot { it.trigger == prompt.trigger })
            when (prompt.surface) {
                SurfaceParam.SHEET -> rest.copy(
                    lastSheetShown = now,
                    entriesMilestoneDone = rest.entriesMilestoneDone || prompt.trigger == ProTrigger.ENTRIES_MILESTONE,
                )
                SurfaceParam.CARD -> rest.copy(lastCardShown = now)
            }
        }
        telemetry.log(
            AllowedEvent.PRO_PROMPT_SHOWN,
            mapOf(AllowedParam.TRIGGER to prompt.trigger.param, AllowedParam.SURFACE to prompt.surface),
        )
    }

    suspend fun onDismissed(prompt: ActivePrompt, method: DismissMethod) {
        active.compareAndSet(prompt, null)
        val now = clock.instant()
        store.update { s ->
            when (prompt.surface) {
                SurfaceParam.SHEET -> s.copy(sheetDismissals = s.sheetDismissals + 1)
                SurfaceParam.CARD -> s.copy(
                    cardDismissals = s.cardDismissals + (prompt.trigger to ((s.cardDismissals[prompt.trigger] ?: 0) + 1)),
                    cardLastDismissed = s.cardLastDismissed + (prompt.trigger to now),
                )
            }
        }
        telemetry.log(
            AllowedEvent.PRO_PROMPT_DISMISSED,
            mapOf(
                AllowedParam.TRIGGER to prompt.trigger.param,
                AllowedParam.SURFACE to prompt.surface,
                AllowedParam.METHOD to method.param,
            ),
        )
    }

    /** CTA tap: starts the 14-day re-show window like a dismissal, without counting one. */
    suspend fun onCta(prompt: ActivePrompt) {
        active.compareAndSet(prompt, null)
        val now = clock.instant()
        if (prompt.surface == SurfaceParam.CARD) {
            store.update { s -> s.copy(cardLastDismissed = s.cardLastDismissed + (prompt.trigger to now)) }
        }
        telemetry.log(
            AllowedEvent.PRO_PROMPT_CTA_TAP,
            mapOf(AllowedParam.TRIGGER to prompt.trigger.param, AllowedParam.SURFACE to prompt.surface),
        )
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
