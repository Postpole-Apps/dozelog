package com.postpole.dozelog.ads

import com.postpole.dozelog.billing.Entitlements
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** One test per rule, for both placements where the rule applies. Time is noon in Berlin unless stated. */
class AdsPolicyTest {
    private val policy = policyAt(BERLIN, 12, 0)
    private val nowMs = clockAt(BERLIN, 12, 0).millis()

    private fun banner(state: AdsState, hasContent: Boolean = true) =
        policy.bannerAllowed(BannerScreen.HISTORY, hasContent, state)

    private fun interstitial(state: AdsState) = policy.interstitialAllowed(state)

    @Test fun everythingSatisfied_allowsBoth() {
        assertTrue(banner(allowedState()))
        assertTrue(interstitial(allowedState()))
    }

    @Test fun everyBannerScreen_followsTheSameRules() {
        for (screen in BannerScreen.entries) {
            assertTrue(policy.bannerAllowed(screen, true, allowedState()))
            assertFalse(policy.bannerAllowed(screen, false, allowedState()))
        }
    }

    // --- Interstitial-only rules -------------------------------------------------------------

    @Test fun firstSession_blocksInterstitial() {
        assertFalse(interstitial(allowedState().copy(sessionNumber = 1)))
        assertTrue(interstitial(allowedState().copy(sessionNumber = 2)))
        assertTrue(interstitial(allowedState().copy(sessionNumber = 3)))
    }

    @Test fun firstSession_doesNotBlockBanner() {
        assertTrue(banner(allowedState().copy(sessionNumber = 1)))
    }

    @Test fun installDay_boundary() {
        assertFalse(interstitial(allowedState().copy(installDay = 2)))
        assertTrue(interstitial(allowedState().copy(installDay = 3)))
        assertTrue(interstitial(allowedState().copy(installDay = 4)))
    }

    @Test fun interval_boundary() {
        fun withLast(secondsAgo: Long) = allowedState().copy(interstitialHistoryMs = listOf(nowMs - secondsAgo * 1000))
        assertFalse(interstitial(withLast(479)))
        assertTrue(interstitial(withLast(480)))
        assertTrue(interstitial(withLast(481)))
    }

    @Test fun secondInTheSameSession_isBlocked() {
        assertFalse(interstitial(allowedState().copy(interstitialShownThisSession = true)))
    }

    @Test fun perDayCap_boundary() {
        fun history(count: Int) = allowedState().copy(
            interstitialHistoryMs = (1..count).map { nowMs - it * 3_600_000L }, // 11:00, 10:00, 09:00 today
        )
        assertTrue(interstitial(history(2)))
        assertFalse("3 already shown today blocks the 4th", interstitial(history(3)))
    }

    @Test fun perDayCap_countsOnlyTheLocalDay() {
        val yesterday = (1..3).map { nowMs - 24 * 3_600_000L - it * 3_600_000L }
        assertTrue(interstitial(allowedState().copy(interstitialHistoryMs = yesterday)))
    }

    @Test fun runningTimer_blocksInterstitial() {
        // A paused timer has no end time yet, so it is "running" here too (see AnyRunningTest).
        assertFalse(interstitial(allowedState().copy(anyTimerRunning = true)))
    }

    @Test fun runningTimer_doesNotBlockBanner() {
        assertTrue(banner(allowedState().copy(anyTimerRunning = true)))
    }

    @Test fun proPromptShownThisSession_blocksInterstitial() {
        assertFalse(interstitial(allowedState().copy(proPromptShownThisSession = true)))
    }

    @Test fun backgroundApp_blocksInterstitial() {
        assertFalse(interstitial(allowedState().copy(inForeground = false)))
    }

    @Test fun failedExport_blocksInterstitial() {
        assertFalse(interstitial(allowedState(visit = ExportVisit())))
        assertFalse(interstitial(allowedState(visit = null)))
    }

    @Test fun secondShowInTheSameExportVisit_isBlocked() {
        val visit = succeededVisit()
        assertTrue(interstitial(allowedState(visit)))
        visit.interstitialShown = true
        assertFalse(interstitial(allowedState(visit)))
    }

    @Test fun preload_ignoresTheExportCondition() {
        assertTrue(policy.preloadAllowed(allowedState(visit = null)))
        assertFalse(policy.preloadAllowed(allowedState(visit = null).copy(anyTimerRunning = true)))
        assertFalse(policy.preloadAllowed(allowedState(visit = null).copy(sessionNumber = 1)))
    }

    // --- Rules for both placements ------------------------------------------------------------

    @Test fun adsHidden_blocksBoth_forEachProduct() {
        for (owned in listOf(Entitlements(ownsRemoveAds = true), Entitlements(ownsPro = true), Entitlements(true, true))) {
            val state = allowedState().copy(entitlements = owned)
            assertFalse("$owned banner", banner(state))
            assertFalse("$owned interstitial", interstitial(state))
        }
    }

    @Test fun consentUnresolved_blocksBoth() {
        val state = allowedState().copy(consentResolved = false)
        assertFalse(banner(state))
        assertFalse(interstitial(state))
    }

    @Test fun cannotRequestAds_blocksBoth() {
        val state = allowedState().copy(canRequestAds = false)
        assertFalse(banner(state))
        assertFalse(interstitial(state))
    }

    @Test fun noContent_hidesTheBanner() {
        assertFalse(banner(allowedState(), hasContent = false))
    }

    @Test fun remoteConfigSwitches() {
        val off = AdsConfig(adsEnabled = false)
        assertFalse(banner(allowedState().copy(config = off)))
        assertFalse(interstitial(allowedState().copy(config = off)))

        val bannerOff = AdsConfig(bannerEnabled = false)
        assertFalse(banner(allowedState().copy(config = bannerOff)))
        assertTrue(interstitial(allowedState().copy(config = bannerOff)))

        val interstitialOff = AdsConfig(interstitialEnabled = false)
        assertTrue(banner(allowedState().copy(config = interstitialOff)))
        assertFalse(interstitial(allowedState().copy(config = interstitialOff)))
    }

    @Test fun stricterRemoteConfigCaps_apply() {
        val strict = AdsConfig(maxPerSession = 0)
        assertFalse(interstitial(allowedState().copy(config = strict)))
        val twoPerDay = AdsConfig(maxPerDay = 2)
        val history = listOf(nowMs - 2 * 3_600_000L, nowMs - 3_600_000L)
        assertFalse(interstitial(allowedState().copy(config = twoPerDay, interstitialHistoryMs = history)))
    }

    @Test fun bannerKeepsTheQuietHoursReadingItWasShownWith() {
        val at2059 = policyAt(BERLIN, 20, 59)
        val shownAt = at2059.now()
        val later = AdsPolicy(clockAt(BERLIN, 21, 30)) { BERLIN }
        // Re-evaluated at entry/resume with the new time: blocked. Mid-scroll with the old reading: still allowed.
        assertFalse(later.bannerAllowed(BannerScreen.TRENDS, true, allowedState()))
        assertTrue(later.bannerAllowed(BannerScreen.TRENDS, true, allowedState(), now = shownAt))
        assertEquals(20, shownAt.hour)
    }
}
