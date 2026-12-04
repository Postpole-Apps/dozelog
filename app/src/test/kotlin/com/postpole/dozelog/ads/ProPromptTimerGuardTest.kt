package com.postpole.dozelog.ads

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * `anyTimerRunning` is true for a running and for a paused timer alike: both have no end time
 * (see `AnyRunningTest`), so the policy only has to honour that one Boolean.
 */
class ProPromptTimerGuardTest {
    private val policy = proPolicy()

    @Test fun runningTimer_defers() {
        ProTrigger.entries.forEach {
            assertEquals(it.key, PromptDecision.DEFER, policy.decide(it, openContext().copy(anyTimerRunning = true)))
        }
    }

    @Test fun pausedTimer_defers() {
        // A paused timer still has anyTimerRunning = true, so it blocks exactly like a running one.
        val paused = openContext().copy(anyTimerRunning = true)
        assertEquals(PromptDecision.DEFER, policy.decide(ProTrigger.ENTRIES_MILESTONE, paused))
    }

    @Test fun noTimer_shows() {
        ProTrigger.entries.forEach {
            assertEquals(it.key, PromptDecision.SHOW, policy.decide(it, openContext().copy(anyTimerRunning = false)))
        }
    }

    @Test fun aTimerDefersButDoesNotDrop_theItemStaysPending() {
        val state = stateWith(pendingOf(ProTrigger.GROWTH_LOGGED))
        val blocked = policy.evaluate(
            PromptScreen.GROWTH, openContext().copy(anyTimerRunning = true), state, ProPromptConfig.DEFAULTS, NOON,
        )
        assertEquals(PromptDecision.DEFER, blocked.decision)
        val later = policy.evaluate(PromptScreen.GROWTH, openContext(), state, ProPromptConfig.DEFAULTS, NOON)
        assertEquals(PromptDecision.SHOW, later.decision)
    }
}
