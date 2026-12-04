package com.postpole.dozelog.ads

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ProPromptTimerGuardTest {
    @get:Rule val tmp = TemporaryFolder()

    private val policy = promptPolicyAt()

    @Test fun runningTimer_defers() {
        val outcome = policy.evaluateAt(ProTrigger.GROWTH_LOGGED, openCtx(anyTimerRunning = true))
        assertEquals(PromptDecision.DEFER, outcome.decision)
    }

    // A paused timer is still a row with endAt == null, so it reaches the policy as "running".
    @Test fun pausedTimer_defers() {
        val outcome = policy.evaluateAt(ProTrigger.ENTRIES_MILESTONE, openCtx(anyTimerRunning = true))
        assertEquals(PromptDecision.DEFER, outcome.decision)
    }

    @Test fun noTimer_shows() {
        val outcome = policy.evaluateAt(ProTrigger.GROWTH_LOGGED, openCtx(anyTimerRunning = false))
        assertEquals(PromptDecision.SHOW, outcome.decision)
    }

    @Test fun coordinator_waitsForTheTimerToStop_thenShows() = runBlocking {
        val h = PromptHarness(tmp.root)
        try {
            h.reachSheetEligibility()
            h.stats.entryCount = 50
            h.timerRunning.value = true
            h.coordinator.onEntrySaved()
            assertNull(h.coordinator.currentPrompt(PromptScreen.TODAY))
            assertEquals(1, h.pending().size)
            h.timerRunning.value = false
            assertNotNull(h.coordinator.currentPrompt(PromptScreen.TODAY))
        } finally {
            h.close()
        }
    }
}
