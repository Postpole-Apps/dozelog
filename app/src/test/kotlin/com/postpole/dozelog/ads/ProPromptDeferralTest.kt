package com.postpole.dozelog.ads

import com.postpole.dozelog.data.DAY
import com.postpole.dozelog.data.HOUR
import com.postpole.dozelog.data.MIN
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.Duration

class ProPromptDeferralTest {
    @get:Rule val tmp = TemporaryFolder()

    private val fired = PROMPT_NOW

    private fun decisionAt(trigger: ProTrigger, delay: Duration): PromptDecision {
        val now = fired.plus(delay)
        val state = stateOf(pendingOf(trigger, firedAt = fired))
        return promptPolicyAt(now).evaluateAt(trigger, state = state, now = now).decision
    }

    @Test fun shownAt6Days23Hours() {
        assertEquals(PromptDecision.SHOW, decisionAt(ProTrigger.ENTRIES_MILESTONE, Duration.ofDays(6).plusHours(23)))
        assertEquals(PromptDecision.SHOW, decisionAt(ProTrigger.GROWTH_LOGGED, Duration.ofDays(6).plusHours(23)))
    }

    @Test fun stillShownAtExactlySevenDays() {
        assertEquals(PromptDecision.SHOW, decisionAt(ProTrigger.GROWTH_LOGGED, Duration.ofDays(7)))
    }

    @Test fun droppedAtSevenDaysAndOneMinute() {
        assertEquals(PromptDecision.DROP, decisionAt(ProTrigger.ENTRIES_MILESTONE, Duration.ofDays(7).plusMinutes(1)))
        assertEquals(PromptDecision.DROP, decisionAt(ProTrigger.GROWTH_LOGGED, Duration.ofDays(7).plusMinutes(1)))
    }

    @Test fun droppedEvenWhileQuietOrBlocked() {
        val now = fired.plus(Duration.ofDays(7).plusMinutes(1))
        val state = stateOf(pendingOf(ProTrigger.GROWTH_LOGGED, firedAt = fired))
        val outcome = promptPolicyAt(now).evaluateAt(
            ProTrigger.GROWTH_LOGGED, openCtx(anyTimerRunning = true), state, now = now,
        )
        assertEquals(PromptDecision.DROP, outcome.decision)
    }

    @Test fun coordinator_dropsAnExpiredPromptWithoutAnyEvent() = runBlocking {
        val h = PromptHarness(tmp.root)
        try {
            h.reachSheetEligibility()
            h.stats.entryCount = 50
            h.coordinator.onEntrySaved()
            assertEquals(1, h.pending().size)
            h.clock.nowMs += 7 * DAY + MIN
            assertNull(h.coordinator.currentPrompt(PromptScreen.TODAY))
            until { h.pending().isEmpty() }
            assertTrue(h.sink.events.isEmpty())
        } finally {
            h.close()
        }
    }

    @Test fun coordinator_stillShowsJustBeforeTheLimit() = runBlocking {
        val h = PromptHarness(tmp.root)
        try {
            h.reachSheetEligibility()
            h.stats.entryCount = 50
            h.coordinator.onEntrySaved()
            h.clock.nowMs += 6 * DAY + 23 * HOUR
            assertNotNull(h.coordinator.currentPrompt(PromptScreen.TODAY))
        } finally {
            h.close()
        }
    }
}
