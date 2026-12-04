package com.postpole.dozelog.ads

import com.postpole.dozelog.telemetry.SurfaceParam
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

enum class AccessLevel { FREE, REMOVE_ADS, PRO }

/** What the screen and session look like at the moment of a rest point. */
data class PromptContext(
    val access: AccessLevel = AccessLevel.FREE,
    val sessionNumber: Int = 0,
    val installDay: Int = 0,
    val anyTimerRunning: Boolean = false,
    val keyboardOpen: Boolean = false,
    val undoSnackbarVisible: Boolean = false,
    val interstitialShownThisSession: Boolean = false,
    val proPromptShownThisSession: Boolean = false,
    val hardGateLockedCardVisible: Boolean = false,
)

enum class PromptDecision {
    /** Show [ProPromptOutcome.trigger] now. */
    SHOW,

    /** Something temporary blocks it; keep it pending and ask again at the next rest point. */
    DEFER,

    /** Nothing to show: not eligible, or a cap is holding. Pending items are untouched. */
    NONE,

    /** The pending item is older than 7 days; remove it without any event. */
    DROP,
}

data class ProPromptOutcome(
    val decision: PromptDecision,
    val trigger: ProTrigger? = null,
    val surface: SurfaceParam? = null,
)

/**
 * The single place the automatic Pro prompt rules live. Pure Kotlin: time comes from the injected
 * [Clock] and zone (for quiet hours) and from the `now` argument.
 */
class ProPromptPolicy(
    clock: Clock,
    private val zoneProvider: () -> ZoneId = { ZoneId.systemDefault() },
) {
    private val ads = AdsPolicy(clock, zoneProvider)

    fun isExpired(pending: PendingPrompt, now: Instant): Boolean =
        now.isAfter(pending.firedAt.plus(PENDING_LIFETIME))

    fun evaluate(
        screen: PromptScreen,
        ctx: PromptContext,
        state: ProPromptState,
        config: ProPromptConfig,
        now: Instant,
    ): ProPromptOutcome {
        if (!config.enabled || ctx.access != AccessLevel.FREE) return NONE

        val candidates = state.pending.filter { it.screen == screen }
        if (candidates.isEmpty()) return NONE
        candidates.firstOrNull { isExpired(it, now) }?.let {
            return ProPromptOutcome(PromptDecision.DROP, it.trigger, it.trigger.surface)
        }

        // Caps that hold for everything.
        if (ctx.sessionNumber <= 1) return NONE
        if (ctx.proPromptShownThisSession) return NONE

        // Waits that clear on their own.
        val globalWait = ctx.interstitialShownThisSession ||
            state.lastHardGate?.let { now < it.plus(HARD_GATE_QUIET) } == true ||
            ctx.anyTimerRunning ||
            ads.isQuietHours(now.atZone(zoneProvider())) ||
            ctx.keyboardOpen ||
            ctx.undoSnackbarVisible
        if (globalWait) return ProPromptOutcome(PromptDecision.DEFER)

        // A sheet beats a card; among cards the oldest pending wins.
        val ordered = candidates.sortedWith(
            compareBy<PendingPrompt> { if (it.trigger.surface == SurfaceParam.SHEET) 0 else 1 }.thenBy { it.firedAt },
        )
        var deferred = false
        for (item in ordered) {
            when (check(item, ctx, state, config, now)) {
                Check.OK -> return ProPromptOutcome(PromptDecision.SHOW, item.trigger, item.trigger.surface)
                Check.WAIT -> deferred = true
                Check.CAPPED -> Unit
            }
        }
        return if (deferred) ProPromptOutcome(PromptDecision.DEFER) else NONE
    }

    private enum class Check { OK, WAIT, CAPPED }

    private fun check(
        item: PendingPrompt,
        ctx: PromptContext,
        state: ProPromptState,
        config: ProPromptConfig,
        now: Instant,
    ): Check {
        // A prompt never shows in the session it fired in (a second baby is added in a form).
        if (item.trigger == ProTrigger.SECOND_BABY_ADDED && ctx.sessionNumber <= item.firedInSession) return Check.WAIT
        return if (item.trigger.surface == SurfaceParam.SHEET) {
            when {
                ctx.sessionNumber < config.sheetMinSession -> Check.WAIT
                ctx.installDay < 1 -> Check.WAIT
                state.sheetDismissals >= MAX_SHEET_DISMISSALS -> Check.CAPPED
                state.lastSheetShown?.let { now < it.plus(SHEET_INTERVAL) } == true -> Check.CAPPED
                else -> Check.OK
            }
        } else {
            val lastDismissed = state.cardLastDismissed[item.trigger]
            when {
                item.trigger == ProTrigger.TRENDS_WEEK_FULL && ctx.hardGateLockedCardVisible -> Check.CAPPED
                (state.cardDismissals[item.trigger] ?: 0) >= MAX_CARD_DISMISSALS -> Check.CAPPED
                state.lastCardShown?.let { now < it.plus(CARD_INTERVAL) } == true -> Check.CAPPED
                lastDismissed != null && now < lastDismissed.plus(CARD_TRIGGER_COOLDOWN) -> Check.CAPPED
                else -> Check.OK
            }
        }
    }

    companion object {
        val PENDING_LIFETIME: Duration = Duration.ofDays(7)
        val HARD_GATE_QUIET: Duration = Duration.ofHours(48)
        val SHEET_INTERVAL: Duration = Duration.ofDays(7)
        val CARD_INTERVAL: Duration = Duration.ofDays(3)
        val CARD_TRIGGER_COOLDOWN: Duration = Duration.ofDays(14)
        const val MAX_SHEET_DISMISSALS = 3
        const val MAX_CARD_DISMISSALS = 3

        private val NONE = ProPromptOutcome(PromptDecision.NONE)
    }
}
