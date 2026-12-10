package com.postpole.dozelog.ads

import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.ZoneOffset

class ProPromptInterstitialTest {
    @get:Rule val tmp = TemporaryFolder()

    private lateinit var h: PromptHarness

    @Before fun setUp() {
        h = PromptHarness(tmp.root)
    }

    @After fun tearDown() = h.close()

    private fun adsState() = openState().copy(
        interstitialShownThisSession = h.session.interstitialShownThisSession,
        proPromptShownThisSession = h.session.proPromptShownThisSession,
    )

    @Test fun aShownPrompt_marksTheSession_andBlocksTheInterstitial() = runBlocking {
        h.reachSheetEligibility()
        h.stats.entryCount = 50
        h.coordinator.onEntrySaved()
        val ads = policyAt(ZoneOffset.UTC, 12, 0)
        assertFalse(h.session.proPromptShownThisSession)
        assertTrue(ads.interstitialAllowed(adsState()))

        h.coordinator.onShown(h.coordinator.currentPrompt(PromptScreen.TODAY)!!)

        assertTrue(h.session.proPromptShownThisSession)
        assertFalse(ads.interstitialAllowed(adsState()))
    }

    @Test fun theNextSessionClearsTheFlag() = runBlocking {
        h.reachSheetEligibility()
        h.stats.entryCount = 50
        h.coordinator.onEntrySaved()
        h.coordinator.onShown(h.coordinator.currentPrompt(PromptScreen.TODAY)!!)
        h.newSession(24 * 60 * 60 * 1000L)
        assertFalse(h.session.proPromptShownThisSession)
    }

    @Test fun anInterstitialShownFirst_defersThePromptToTheNextSession() = runBlocking {
        h.reachSheetEligibility()
        h.session.markInterstitialShown()
        h.stats.entryCount = 50
        h.coordinator.onEntrySaved()

        assertNull(h.coordinator.currentPrompt(PromptScreen.TODAY))
        assertEquals(1, h.pending().size)
        assertFalse(h.session.proPromptShownThisSession)

        h.newSession(60 * 60 * 1000L)
        h.coordinator.onEntrySaved()
        assertNotNull(h.coordinator.currentPrompt(PromptScreen.TODAY))
    }

    @Test fun policyDefersWhenAnInterstitialShowedThisSession() {
        val outcome = promptPolicyAt().evaluateAt(
            ProTrigger.GROWTH_LOGGED,
            openCtx(interstitialShownThisSession = true),
        )
        assertEquals(PromptDecision.DEFER, outcome.decision)
    }
}
