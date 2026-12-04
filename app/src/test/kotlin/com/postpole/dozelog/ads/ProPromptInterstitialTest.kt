package com.postpole.dozelog.ads

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ProPromptInterstitialTest {
    private val milestone = ActivePrompt(ProTrigger.ENTRIES_MILESTONE, PromptScreen.TODAY)

    /** The ads state a screen would build, with the session flags read from the live tracker. */
    private fun adsState(h: ProPromptHarness) = openState().copy(
        proPromptShownThisSession = h.session.proPromptShownThisSession,
        interstitialShownThisSession = h.session.interstitialShownThisSession,
    )

    @Test fun aShownPrompt_setsTheFlag_andTheInterstitialIsBlockedAfterwards() = runTest {
        val h = ProPromptHarness(this)
        h.start()
        h.reachEligibility()
        val ads = policyAt(UTC, 12, 0)
        // Control: before any prompt, the same state allows the interstitial.
        assertFalse(h.session.proPromptShownThisSession)
        assertTrue(ads.interstitialAllowed(adsState(h)))

        val today = h.watch(PromptScreen.TODAY)
        h.facts.count.value = 50
        h.coordinator.onEntrySaved()
        h.settle()
        assertEquals(milestone, today.value)
        h.coordinator.onShown(milestone)
        h.settle()

        assertTrue(h.session.proPromptShownThisSession)
        assertFalse(ads.interstitialAllowed(adsState(h)))
        assertFalse(ads.interstitialPreloadAllowed(adsState(h)))
    }

    @Test fun theFlagResetsInTheNextSession_soInterstitialsCanReturn() = runTest {
        val h = ProPromptHarness(this)
        h.start()
        h.reachEligibility()
        h.coordinator.onShown(milestone)
        h.settle()
        assertTrue(h.session.proPromptShownThisSession)
        h.nextSession()
        assertFalse(h.session.proPromptShownThisSession)
        assertTrue(policyAt(UTC, 12, 0).interstitialAllowed(adsState(h)))
    }

    @Test fun anInterstitialShownFirst_defersThePromptToTheNextSession() = runTest {
        val h = ProPromptHarness(this)
        h.start()
        h.reachEligibility()
        val today = h.watch(PromptScreen.TODAY)
        h.session.markInterstitialShown()

        h.facts.count.value = 50
        h.coordinator.onEntrySaved()
        h.settle()
        assertNull(today.value)
        assertEquals(1, h.state().pending.size)
        assertFalse(h.session.proPromptShownThisSession)

        h.nextSession()
        h.coordinator.onEntrySaved()
        h.settle()
        assertEquals(milestone, today.value)
    }

    @Test fun aPromptShownFirst_doesNotMarkAnInterstitial() = runTest {
        val h = ProPromptHarness(this)
        h.start()
        h.reachEligibility()
        h.coordinator.onShown(milestone)
        h.settle()
        assertFalse(h.session.interstitialShownThisSession)
    }
}
