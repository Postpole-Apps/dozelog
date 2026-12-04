package com.postpole.dozelog.ads

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProPromptConfigClampTest {
    private fun config(
        enabled: Boolean = true,
        minSession: Long = 3,
        threshold: Long = 50,
        growthDays: Long = 14,
    ) = ProPromptConfig.from(remoteValues(enabled, minSession, threshold, growthDays))

    @Test fun defaults_matchTheXmlAndTheSpec() {
        val c = ProPromptConfig.DEFAULTS
        assertTrue(c.enabled)
        assertEquals(3, c.minSession)
        assertEquals(50, c.entriesThreshold)
        assertEquals(14, c.growthMinDays)
        assertEquals(c, ProPromptConfig.from(null))
        assertEquals(c, config())
    }

    @Test fun entriesThreshold_clampsTo30To100() {
        assertEquals(30, config(threshold = 29).entriesThreshold)
        assertEquals(30, config(threshold = 30).entriesThreshold)
        assertEquals(31, config(threshold = 31).entriesThreshold)
        assertEquals(99, config(threshold = 99).entriesThreshold)
        assertEquals(100, config(threshold = 100).entriesThreshold)
        assertEquals(100, config(threshold = 101).entriesThreshold)
        assertEquals(30, config(threshold = Long.MIN_VALUE).entriesThreshold)
        assertEquals(100, config(threshold = Long.MAX_VALUE).entriesThreshold)
    }

    @Test fun growthMinDays_clampsTo7To30() {
        assertEquals(7, config(growthDays = 6).growthMinDays)
        assertEquals(7, config(growthDays = 7).growthMinDays)
        assertEquals(8, config(growthDays = 8).growthMinDays)
        assertEquals(29, config(growthDays = 29).growthMinDays)
        assertEquals(30, config(growthDays = 30).growthMinDays)
        assertEquals(30, config(growthDays = 31).growthMinDays)
    }

    @Test fun minSession_clampsTo2To10() {
        assertEquals(2, config(minSession = 1).minSession)
        assertEquals(2, config(minSession = 0).minSession)
        assertEquals(2, config(minSession = 2).minSession)
        assertEquals(10, config(minSession = 10).minSession)
        assertEquals(10, config(minSession = 11).minSession)
    }

    @Test fun sheetMinSession_isNeverBelow3() {
        assertEquals(3, config(minSession = 1).sheetMinSession)
        assertEquals(3, config(minSession = 2).sheetMinSession)
        assertEquals(3, config(minSession = 3).sheetMinSession)
        assertEquals(4, config(minSession = 4).sheetMinSession)
        assertEquals(10, config(minSession = 50).sheetMinSession)
    }

    @Test fun aSheetStillNeverShowsBeforeSession3_evenWhenRcAsksForSession1() {
        val sheet = ProTrigger.ENTRIES_MILESTONE
        val greedy = config(minSession = 1)
        val policy = proPolicy()
        assertEquals(PromptDecision.NONE, policy.decide(sheet, openContext(sessionNumber = 1), config = greedy))
        assertEquals(PromptDecision.DEFER, policy.decide(sheet, openContext(sessionNumber = 2), config = greedy))
        assertEquals(PromptDecision.SHOW, policy.decide(sheet, openContext(sessionNumber = 3), config = greedy))
    }

    @Test fun rcCanOnlyMakeSheetsLater() {
        val sheet = ProTrigger.ENTRIES_MILESTONE
        val later = config(minSession = 6)
        val policy = proPolicy()
        assertEquals(PromptDecision.DEFER, policy.decide(sheet, openContext(sessionNumber = 5), config = later))
        assertEquals(PromptDecision.SHOW, policy.decide(sheet, openContext(sessionNumber = 6), config = later))
    }

    @Test fun minSession_doesNotDelayCards() {
        val card = ProTrigger.GROWTH_LOGGED
        assertEquals(
            PromptDecision.SHOW,
            proPolicy().decide(card, openContext(sessionNumber = 2), config = config(minSession = 10)),
        )
    }

    @Test fun killSwitch_isRead() {
        assertFalse(config(enabled = false).enabled)
        assertTrue(config(enabled = true).enabled)
    }

    @Test fun remoteConfigDefaultsXml_hasTheFourKeysWithTheirDefaults() {
        val xml = java.io.File("src/main/res/xml/remote_config_defaults.xml").readText()
        fun value(key: String) = Regex("<key>$key</key><value>([^<]*)</value>").find(xml)?.groupValues?.get(1)
        assertEquals("true", value(ProPromptConfigKeys.ENABLED))
        assertEquals("3", value(ProPromptConfigKeys.MIN_SESSION))
        assertEquals("50", value(ProPromptConfigKeys.ENTRIES_THRESHOLD))
        assertEquals("14", value(ProPromptConfigKeys.GROWTH_MIN_DAYS))
    }
}
