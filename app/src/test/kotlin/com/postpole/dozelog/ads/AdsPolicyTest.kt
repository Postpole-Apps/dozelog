package com.postpole.dozelog.ads

import com.postpole.dozelog.billing.Entitlements
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

/** One test per rule, for both placements. Every test starts from [openState] and changes one thing. */
class AdsPolicyTest {
    private val zone = ZoneId.of("Europe/Berlin")
    private val policy = policyAt(zone, 12, 0)
    private val now: Instant = clockAt(zone, 12, 0).instant()

    private fun banner(state: AdsState, hasContent: Boolean = true) =
        policy.bannerAllowed(BannerScreen.HISTORY, hasContent, state)

    private fun interstitial(state: AdsState) = policy.interstitialAllowed(state)

    @Test fun baseline_allowsBoth() {
        assertTrue(banner(openState()))
        assertTrue(interstitial(openState()))
    }

    @Test fun everyBannerScreenFollowsTheRules() {
        BannerScreen.entries.forEach {
            assertTrue(policy.bannerAllowed(it, true, openState()))
            assertFalse(policy.bannerAllowed(it, false, openState()))
        }
    }

    // ---- Shared rules -----------------------------------------------------------------------

    @Test fun adsDisabledByConfig_blocksBoth() {
        val state = openState().copy(config = AdsConfig(adsEnabled = false))
        assertFalse(banner(state))
        assertFalse(interstitial(state))
    }

    @Test fun placementSwitches_blockOnlyTheirPlacement() {
        val noBanner = openState().copy(config = AdsConfig(bannerEnabled = false))
        assertFalse(banner(noBanner))
        assertTrue(interstitial(noBanner))
        val noInterstitial = openState().copy(config = AdsConfig(interstitialEnabled = false))
        assertTrue(banner(noInterstitial))
        assertFalse(interstitial(noInterstitial))
    }

    @Test fun adsHidden_blocksBoth_forEachProduct() {
        listOf(
            Entitlements(ownsPro = false, ownsRemoveAds = true),
            Entitlements(ownsPro = true, ownsRemoveAds = false),
            Entitlements(ownsPro = true, ownsRemoveAds = true),
        ).forEach {
            val state = openState().copy(entitlements = it)
            assertFalse("$it banner", banner(state))
            assertFalse("$it interstitial", interstitial(state))
        }
    }

    @Test fun consentUnresolved_blocksBoth() {
        val state = openState().copy(consentResolved = false, canRequestAds = false)
        assertFalse(banner(state))
        assertFalse(interstitial(state))
    }

    @Test fun consentResolvedButCannotRequestAds_blocksBoth() {
        val state = openState().copy(consentResolved = true, canRequestAds = false)
        assertFalse(banner(state))
        assertFalse(interstitial(state))
    }

    // ---- Banner only ------------------------------------------------------------------------

    @Test fun noContent_hidesTheBanner() {
        assertFalse(banner(openState(), hasContent = false))
    }

    @Test fun runningTimer_doesNotBlockBanners() {
        assertTrue(banner(openState().copy(anyTimerRunning = true)))
    }

    @Test fun banner_doesNotNeedAnExportVisitOrASecondSession() {
        assertTrue(banner(openState(visit = null).copy(sessionNumber = 1, installDay = 0)))
    }

    @Test fun banner_usesTheLatchedQuietValueWhenGiven() {
        // At 12:00 it is not quiet, but a slot that latched "quiet" at entry stays hidden.
        assertFalse(policy.bannerAllowed(BannerScreen.TRENDS, true, openState(), quiet = true))
        assertTrue(policy.bannerAllowed(BannerScreen.TRENDS, true, openState(), quiet = false))
    }

    // ---- Interstitial only ------------------------------------------------------------------

    @Test fun firstSession_blocked() {
        assertFalse(interstitial(openState().copy(sessionNumber = 1)))
        assertTrue(interstitial(openState().copy(sessionNumber = 2)))
        assertTrue(interstitial(openState().copy(sessionNumber = 3)))
    }

    @Test fun installDay_2Blocked_3Allowed() {
        assertFalse(interstitial(openState().copy(installDay = 2)))
        assertTrue(interstitial(openState().copy(installDay = 3)))
        assertTrue(interstitial(openState().copy(installDay = 4)))
    }

    @Test fun interval_479Blocked_480Allowed() {
        assertFalse(interstitial(openState(history = listOf(now.minusSeconds(479)))))
        assertTrue(interstitial(openState(history = listOf(now.minusSeconds(480)))))
        assertTrue(interstitial(openState(history = listOf(now.minusSeconds(481)))))
    }

    @Test fun secondInterstitialInTheSameSession_blocked() {
        assertFalse(interstitial(openState().copy(interstitialShownThisSession = true)))
    }

    @Test fun fourthInADay_blocked_thirdAllowed() {
        val hour = Duration.ofHours(1)
        val two = listOf(now.minus(hour.multipliedBy(4)), now.minus(hour.multipliedBy(3)))
        assertTrue(interstitial(openState(history = two)))
        val three = two + now.minus(hour.multipliedBy(2))
        assertFalse(interstitial(openState(history = three)))
    }

    @Test fun yesterdaysInterstitials_doNotCountToday() {
        val yesterday = (1..3).map { now.minus(Duration.ofHours(20L + it)) }
        assertTrue(interstitial(openState(history = yesterday)))
    }

    @Test fun runningTimer_blocked() {
        assertFalse(interstitial(openState().copy(anyTimerRunning = true)))
    }

    @Test fun pausedTimer_blocked() {
        // A paused timer still has no end time, so the repository reports it as running.
        assertFalse(interstitial(openState().copy(anyTimerRunning = true)))
    }

    @Test fun proPromptShownThisSession_blocked() {
        assertFalse(interstitial(openState().copy(proPromptShownThisSession = true)))
    }

    @Test fun failedExport_blocked() {
        assertFalse(interstitial(openState(visit = ExportVisit())))
    }

    @Test fun noExportVisit_blocked() {
        assertFalse(interstitial(openState(visit = null)))
    }

    @Test fun secondShowInTheSameExportVisit_blocked() {
        val visit = succeededVisit()
        assertTrue(interstitial(openState(visit = visit)))
        visit.interstitialShown = true
        assertFalse(interstitial(openState(visit = visit)))
    }

    @Test fun background_blocked() {
        assertFalse(interstitial(openState().copy(inForeground = false)))
    }

    @Test fun preload_ignoresOnlyTheExportCondition() {
        assertTrue(policy.interstitialPreloadAllowed(openState(visit = null)))
        assertTrue(policy.interstitialPreloadAllowed(openState(visit = ExportVisit())))
        assertFalse(policy.interstitialPreloadAllowed(openState(visit = null).copy(anyTimerRunning = true)))
        assertFalse(policy.interstitialPreloadAllowed(openState(visit = null).copy(sessionNumber = 1)))
    }
}
