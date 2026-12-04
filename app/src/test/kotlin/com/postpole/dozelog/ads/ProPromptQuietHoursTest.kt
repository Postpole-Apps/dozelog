package com.postpole.dozelog.ads

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Duration

class ProPromptQuietHoursTest {
    private fun decisionAt(hour: Int, minute: Int, trigger: ProTrigger = ProTrigger.GROWTH_LOGGED): PromptDecision {
        val now = promptAt(hour, minute)
        val state = stateOf(pendingOf(trigger, firedAt = now.minus(Duration.ofHours(1))))
        return promptPolicyAt(now).evaluateAt(trigger, state = state, now = now).decision
    }

    @Test fun restPointAt2059_shows() = assertEquals(PromptDecision.SHOW, decisionAt(20, 59))

    @Test fun restPointAt2100_defers() = assertEquals(PromptDecision.DEFER, decisionAt(21, 0))

    @Test fun restPointAt0659_defers() = assertEquals(PromptDecision.DEFER, decisionAt(6, 59))

    @Test fun restPointAt0700_shows() = assertEquals(PromptDecision.SHOW, decisionAt(7, 0))

    @Test fun sheetsFollowTheSameWindow() {
        assertEquals(PromptDecision.SHOW, decisionAt(20, 59, ProTrigger.ENTRIES_MILESTONE))
        assertEquals(PromptDecision.DEFER, decisionAt(21, 0, ProTrigger.ENTRIES_MILESTONE))
        assertEquals(PromptDecision.DEFER, decisionAt(6, 59, ProTrigger.ENTRIES_MILESTONE))
        assertEquals(PromptDecision.SHOW, decisionAt(7, 0, ProTrigger.ENTRIES_MILESTONE))
    }
}
