package com.postpole.dozelog.ads

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProPromptConfigClampTest {
    private class Values(private val longs: Map<String, Long> = emptyMap(), private val enabled: Boolean = true) :
        RemoteValues {
        override fun bool(key: String) = enabled
        override fun long(key: String) = longs[key] ?: when (key) {
            ProPromptConfigKeys.MIN_SESSION -> 3L
            ProPromptConfigKeys.ENTRIES_THRESHOLD -> 50L
            ProPromptConfigKeys.GROWTH_MIN_DAYS -> 14L
            else -> 0L
        }
        override fun string(key: String) = ""
    }

    private fun entries(v: Long) =
        ProPromptConfig.from(Values(mapOf(ProPromptConfigKeys.ENTRIES_THRESHOLD to v))).entriesThreshold

    private fun growth(v: Long) =
        ProPromptConfig.from(Values(mapOf(ProPromptConfigKeys.GROWTH_MIN_DAYS to v))).growthMinDays

    private fun minSession(v: Long) =
        ProPromptConfig.from(Values(mapOf(ProPromptConfigKeys.MIN_SESSION to v)))

    @Test fun defaults() {
        val config = ProPromptConfig.from(Values())
        assertEquals(ProPromptConfig.DEFAULTS, config)
        assertTrue(config.enabled)
        assertEquals(3, config.minSession)
        assertEquals(50, config.entriesThreshold)
        assertEquals(14, config.growthMinDays)
    }

    @Test fun noFetch_givesDefaults() = assertEquals(ProPromptConfig.DEFAULTS, ProPromptConfig.from(null))

    @Test fun entriesThreshold_clampsTo30To100() {
        assertEquals(30, entries(29))
        assertEquals(30, entries(30))
        assertEquals(31, entries(31))
        assertEquals(99, entries(99))
        assertEquals(100, entries(100))
        assertEquals(100, entries(101))
        assertEquals(30, entries(-5))
    }

    @Test fun growthMinDays_clampsTo7To30() {
        assertEquals(7, growth(6))
        assertEquals(7, growth(7))
        assertEquals(8, growth(8))
        assertEquals(29, growth(29))
        assertEquals(30, growth(30))
        assertEquals(30, growth(31))
    }

    @Test fun minSession_clampsTo2To10() {
        assertEquals(2, minSession(1).minSession)
        assertEquals(2, minSession(2).minSession)
        assertEquals(10, minSession(10).minSession)
        assertEquals(10, minSession(11).minSession)
    }

    @Test fun sheetsNeverShowBeforeSessionThree() {
        val config = minSession(1)
        assertEquals(2, config.minSession)
        assertEquals(3, config.sheetMinSession)
        assertEquals(3, minSession(2).sheetMinSession)
        assertEquals(3, minSession(3).sheetMinSession)
        assertEquals(7, minSession(7).sheetMinSession)

        val policy = promptPolicyAt()
        val sheet = ProTrigger.ENTRIES_MILESTONE
        assertEquals(
            PromptDecision.DEFER,
            policy.evaluateAt(sheet, openCtx(sessionNumber = 2, installDay = 3), config = config).decision,
        )
        assertEquals(
            PromptDecision.SHOW,
            policy.evaluateAt(sheet, openCtx(sessionNumber = 3, installDay = 3), config = config).decision,
        )
    }

    @Test fun cardsFollowSessionTwoWhateverTheConfig() {
        val policy = promptPolicyAt()
        assertEquals(
            PromptDecision.SHOW,
            policy.evaluateAt(ProTrigger.GROWTH_LOGGED, openCtx(sessionNumber = 2), config = minSession(1)).decision,
        )
    }

    @Test fun killSwitch() {
        assertFalse(ProPromptConfig.from(Values(enabled = false)).enabled)
    }
}
