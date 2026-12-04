package com.postpole.dozelog.ads

import com.postpole.dozelog.telemetry.SurfaceParam
import com.postpole.dozelog.telemetry.TriggerParam
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

/** The main screens an automatic prompt may appear on. */
enum class PromptScreen { TODAY, TRENDS, GROWTH }

/** What the user owns, reduced to what the prompts care about. Pro wins over Remove ads. */
enum class ProAccess { FREE, REMOVE_ADS, PRO }

enum class PromptSurface(val param: SurfaceParam) {
    SHEET(SurfaceParam.SHEET),
    CARD(SurfaceParam.CARD),
}

/** The only four automatic triggers. [param] is the event value, [autoParam] the funnel value. */
enum class ProTrigger(
    val key: String,
    val surface: PromptSurface,
    val param: TriggerParam,
    val autoParam: TriggerParam,
) {
    ENTRIES_MILESTONE(
        "entries_milestone", PromptSurface.SHEET, TriggerParam.ENTRIES_MILESTONE, TriggerParam.AUTO_ENTRIES_MILESTONE,
    ),
    TRENDS_WEEK_FULL(
        "trends_week_full", PromptSurface.CARD, TriggerParam.TRENDS_WEEK_FULL, TriggerParam.AUTO_TRENDS_WEEK_FULL,
    ),
    GROWTH_LOGGED(
        "growth_logged", PromptSurface.CARD, TriggerParam.GROWTH_LOGGED, TriggerParam.AUTO_GROWTH_LOGGED,
    ),
    SECOND_BABY_ADDED(
        "second_baby_added", PromptSurface.CARD, TriggerParam.SECOND_BABY_ADDED, TriggerParam.AUTO_SECOND_BABY_ADDED,
    ),
}

/** A trigger that fired and is waiting for an allowed rest point on [screen]. App state, not baby data. */
data class PendingPrompt(
    val trigger: ProTrigger,
    val firedAt: Instant,
    val firedInSession: Int,
    val screen: PromptScreen,
)

/** Everything the policy remembers between sessions. */
data class ProPromptState(
    val lastSheetShown: Instant? = null,
    val lastCardShown: Instant? = null,
    val sheetDismissals: Int = 0,
    val cardDismissals: Map<ProTrigger, Int> = emptyMap(),
    /** When a card trigger was last dismissed or its CTA tapped; starts the 14-day re-show window. */
    val cardLastDismissal: Map<ProTrigger, Instant> = emptyMap(),
    val lastHardGate: Instant? = null,
    val entriesMilestoneDone: Boolean = false,
    val pending: List<PendingPrompt> = emptyList(),
)

/** The live facts about the moment a rest point is evaluated. */
data class PromptContext(
    val access: ProAccess = ProAccess.FREE,
    val sessionNumber: Int = 0,
    val installDay: Int = 0,
    val anyTimerRunning: Boolean = false,
    val keyboardOpen: Boolean = false,
    val undoSnackbarVisible: Boolean = false,
    val interstitialShownThisSession: Boolean = false,
    val proPromptShownThisSession: Boolean = false,
    val hardGateLockedCardVisible: Boolean = false,
)

enum class PromptDecision { SHOW, DEFER, NONE, DROP }

data class ProPromptOutcome(
    val decision: PromptDecision,
    val trigger: ProTrigger? = null,
    val surface: PromptSurface? = null,
) {
    companion object {
        val NONE = ProPromptOutcome(PromptDecision.NONE)
    }
}

/**
 * The single place the automatic Pro prompt rules live. Pure Kotlin: time comes from the `now`
 * argument and the zone only decides quiet hours (via [AdsPolicy], so the 21:00 to 07:00 rule has
 * one implementation).
 *
 * [PromptDecision.SHOW] means a prompt may be shown now. [PromptDecision.DEFER] means a transient
 * condition blocks it (quiet hours, a timer, a guard); [PromptDecision.NONE] means a cap, a limit
 * or the kill switch blocks it. Both leave the prompt pending. [PromptDecision.DROP] means the
 * pending prompt is older than 7 days and must be discarded.
 */
class ProPromptPolicy(
    clock: Clock,
    private val zoneProvider: () -> ZoneId = { ZoneId.systemDefault() },
) {
    private val ads = AdsPolicy(clock, zoneProvider)

    fun evaluate(
        screen: PromptScreen,
        ctx: PromptContext,
        state: ProPromptState,
        config: ProPromptConfig,
        now: Instant,
    ): ProPromptOutcome {
        if (ctx.access != ProAccess.FREE) return ProPromptOutcome.NONE
        if (!config.enabled) return ProPromptOutcome.NONE
        val candidates = state.pending.filter { it.screen == screen }
        if (candidates.isEmpty()) return ProPromptOutcome.NONE

        candidates.firstOrNull { Duration.between(it.firedAt, now) > MAX_PENDING }?.let {
            return ProPromptOutcome(PromptDecision.DROP, it.trigger, it.trigger.surface)
        }

        // A sheet beats a card; among cards the oldest pending wins.
        val ordered = candidates.sortedWith(
            compareBy<PendingPrompt> { it.trigger.surface != PromptSurface.SHEET }.thenBy { it.firedAt },
        )
        var deferred: PendingPrompt? = null
        for (candidate in ordered) {
            when (verdict(candidate, ctx, state, config, now)) {
                Verdict.SHOW -> return ProPromptOutcome(PromptDecision.SHOW, candidate.trigger, candidate.trigger.surface)
                Verdict.DEFER -> if (deferred == null) deferred = candidate
                Verdict.NONE -> Unit
            }
        }
        return deferred?.let { ProPromptOutcome(PromptDecision.DEFER, it.trigger, it.trigger.surface) }
            ?: ProPromptOutcome.NONE
    }

    private enum class Verdict { SHOW, DEFER, NONE }

    private fun verdict(
        pending: PendingPrompt,
        ctx: PromptContext,
        state: ProPromptState,
        config: ProPromptConfig,
        now: Instant,
    ): Verdict {
        val trigger = pending.trigger
        // Hard caps: these end the question for now.
        if (ctx.sessionNumber < ProPromptConfig.CARD_SESSION_FLOOR) return Verdict.NONE
        if (ctx.proPromptShownThisSession) return Verdict.NONE
        when (trigger.surface) {
            PromptSurface.SHEET -> {
                if (state.sheetDismissals >= MAX_DISMISSALS) return Verdict.NONE
                if (within(state.lastSheetShown, SHEET_INTERVAL, now)) return Verdict.NONE
            }
            PromptSurface.CARD -> {
                if ((state.cardDismissals[trigger] ?: 0) >= MAX_DISMISSALS) return Verdict.NONE
                if (within(state.lastCardShown, CARD_INTERVAL, now)) return Verdict.NONE
                if (within(state.cardLastDismissal[trigger], CARD_TRIGGER_COOLDOWN, now)) return Verdict.NONE
            }
        }
        // Transient conditions: the prompt waits for a later rest point.
        if (trigger.surface == PromptSurface.SHEET &&
            (ctx.sessionNumber < config.sheetMinSession || ctx.installDay < 1)
        ) {
            return Verdict.DEFER
        }
        if (trigger == ProTrigger.SECOND_BABY_ADDED && ctx.sessionNumber <= pending.firedInSession) return Verdict.DEFER
        if (ctx.interstitialShownThisSession) return Verdict.DEFER
        if (within(state.lastHardGate, HARD_GATE_QUIET, now)) return Verdict.DEFER
        if (ads.isQuietHours(now.atZone(zoneProvider()))) return Verdict.DEFER
        if (ctx.anyTimerRunning || ctx.keyboardOpen || ctx.undoSnackbarVisible) return Verdict.DEFER
        if (trigger == ProTrigger.TRENDS_WEEK_FULL && ctx.hardGateLockedCardVisible) return Verdict.DEFER
        return Verdict.SHOW
    }

    private fun within(last: Instant?, window: Duration, now: Instant): Boolean =
        last != null && Duration.between(last, now) < window

    companion object {
        val MAX_PENDING: Duration = Duration.ofDays(7)
        val SHEET_INTERVAL: Duration = Duration.ofDays(7)
        val CARD_INTERVAL: Duration = Duration.ofDays(3)
        val CARD_TRIGGER_COOLDOWN: Duration = Duration.ofDays(14)
        val HARD_GATE_QUIET: Duration = Duration.ofHours(48)
        const val MAX_DISMISSALS = 3
    }
}
