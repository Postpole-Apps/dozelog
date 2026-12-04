package com.postpole.dozelog.ads

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Duration
import java.time.Instant

class ProPromptDeferralTest {
    private val policy = proPolicy()

    /** Fired at noon, so every probe below lands in daytime. */
    private val firedAt: Instant = NOON

    private fun outcomeAt(trigger: ProTrigger, after: Duration): ProPromptOutcome {
        val state = stateWith(pendingOf(trigger, firedAt = firedAt))
        return policy.evaluate(hostScreen(trigger), openContext(), state, ProPromptConfig.DEFAULTS, firedAt + after)
    }

    @Test fun shownAt6d23h_atAValidRestPoint() {
        ProTrigger.entries.forEach {
            assertEquals(it.key, PromptDecision.SHOW, outcomeAt(it, Duration.ofDays(6).plusHours(23)).decision)
        }
    }

    @Test fun shownAtTheLastMinuteInsideSevenDays() {
        assertEquals(PromptDecision.SHOW, outcomeAt(ProTrigger.GROWTH_LOGGED, Duration.ofDays(7)).decision)
    }

    @Test fun droppedAt7dPlus1Min() {
        ProTrigger.entries.forEach {
            val outcome = outcomeAt(it, Duration.ofDays(7).plusMinutes(1))
            assertEquals(it.key, PromptDecision.DROP, outcome.decision)
            assertEquals(it, outcome.trigger)
        }
    }

    @Test fun anEarlyPrompt_isNotDropped() {
        assertEquals(PromptDecision.SHOW, outcomeAt(ProTrigger.GROWTH_LOGGED, Duration.ZERO).decision)
    }

    @Test fun aPromptDeferredAllWeek_isStillShownJustInsideTheWindow_andDroppedJustAfter() {
        // Blocked all week by a running timer, then the timer stops.
        val state = stateWith(pendingOf(ProTrigger.ENTRIES_MILESTONE, firedAt = firedAt))
        val blocked = openContext().copy(anyTimerRunning = true)
        val day3 = firedAt + Duration.ofDays(3)
        assertEquals(
            PromptDecision.DEFER,
            policy.evaluate(PromptScreen.TODAY, blocked, state, ProPromptConfig.DEFAULTS, day3).decision,
        )
        val late = firedAt + Duration.ofDays(6).plusHours(23)
        assertEquals(
            PromptDecision.SHOW,
            policy.evaluate(PromptScreen.TODAY, openContext(), state, ProPromptConfig.DEFAULTS, late).decision,
        )
        val tooLate = firedAt + Duration.ofDays(7).plusMinutes(1)
        assertEquals(
            PromptDecision.DROP,
            policy.evaluate(PromptScreen.TODAY, openContext(), state, ProPromptConfig.DEFAULTS, tooLate).decision,
        )
    }

    @Test fun aPendingPrompt_usesNoCapUntilItIsShown() {
        // Deferred for days with nothing recorded as shown: the caps start from "never shown".
        val state = stateWith(pendingOf(ProTrigger.ENTRIES_MILESTONE, firedAt = firedAt))
        assertEquals(null, state.lastSheetShown)
        assertEquals(0, state.sheetDismissals)
        assertEquals(
            PromptDecision.SHOW,
            policy.evaluate(
                PromptScreen.TODAY, openContext(), state, ProPromptConfig.DEFAULTS, firedAt + Duration.ofDays(5),
            ).decision,
        )
    }
}
