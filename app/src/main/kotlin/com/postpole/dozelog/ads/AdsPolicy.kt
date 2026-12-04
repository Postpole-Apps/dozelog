package com.postpole.dozelog.ads

import com.postpole.dozelog.billing.Entitlements
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/** The only screens that may show a banner. There is no value for any other screen. */
enum class BannerScreen { HISTORY, TRENDS, GROWTH }

/** One Export visit: whether the export succeeded and whether an interstitial was already shown for it. */
class ExportVisit {
    @Volatile var succeeded: Boolean = false

    @Volatile var interstitialShown: Boolean = false
}

/** Everything the policy needs, assembled by [AdsController]. */
data class AdsState(
    val config: AdsConfig = AdsConfig.DEFAULTS,
    val entitlements: Entitlements = Entitlements(),
    val consentResolved: Boolean = false,
    val canRequestAds: Boolean = false,
    val sessionNumber: Int = 0,
    val installDay: Int = 0,
    val interstitialShownThisSession: Boolean = false,
    val proPromptShownThisSession: Boolean = false,
    /** True when any baby has a running or paused timer. */
    val anyTimerRunning: Boolean = false,
    /** When interstitials were shown, most recent last or in any order. */
    val interstitialHistory: List<Instant> = emptyList(),
    val inForeground: Boolean = true,
    val exportVisit: ExportVisit? = null,
) {
    val adsHidden: Boolean get() = entitlements.adsHidden
}

/**
 * The single place the ad rules live. Pure Kotlin with an injected [Clock] and zone, so quiet
 * hours follow the zone the device has at evaluation time.
 */
class AdsPolicy(
    private val clock: Clock,
    private val zoneProvider: () -> ZoneId = { ZoneId.systemDefault() },
) {
    fun now(): ZonedDateTime = ZonedDateTime.now(clock.withZone(zoneProvider()))

    /** 21:00 to 07:00, start inclusive and end exclusive. A hard-coded floor with no Remote Config key. */
    fun isQuietHours(now: ZonedDateTime): Boolean =
        now.toLocalTime().let { it >= QUIET_START || it < QUIET_END }

    fun isQuietNow(): Boolean = isQuietHours(now())

    /**
     * Banners sit on browse screens only. A running timer doesn't block them.
     * [quiet] defaults to the current time; the banner slot passes a value it latched at screen
     * entry or resume so a banner is never removed mid-scroll.
     */
    fun bannerAllowed(
        screen: BannerScreen,
        hasContent: Boolean,
        state: AdsState,
        quiet: Boolean = isQuietNow(),
    ): Boolean {
        // Every banner screen follows the same rules; the enum exists so no other screen can ask.
        return state.config.adsEnabled &&
            state.config.bannerEnabled &&
            !state.adsHidden &&
            state.consentResolved &&
            state.canRequestAds &&
            hasContent &&
            !quiet
    }

    /** The single AFTER_EXPORT placement. */
    fun interstitialAllowed(state: AdsState): Boolean {
        val visit = state.exportVisit ?: return false
        return interstitialAllowedExceptExport(state) && visit.succeeded && !visit.interstitialShown
    }

    /** Everything but the export condition: when this is true it is worth preloading an interstitial. */
    fun interstitialPreloadAllowed(state: AdsState): Boolean = interstitialAllowedExceptExport(state)

    private fun interstitialAllowedExceptExport(state: AdsState): Boolean {
        val config = state.config
        val now = now()
        val zone = now.zone
        val today = now.toLocalDate()
        val last = state.interstitialHistory.maxOrNull()
        val shownToday = state.interstitialHistory.count { it.atZone(zone).toLocalDate() == today }
        return config.adsEnabled &&
            config.interstitialEnabled &&
            !state.adsHidden &&
            state.consentResolved &&
            state.canRequestAds &&
            (!config.interstitialBlockFirstSession || state.sessionNumber > 1) &&
            state.installDay >= config.interstitialMinInstallDays &&
            (last == null || Duration.between(last, now.toInstant()).seconds >= config.interstitialMinIntervalSec) &&
            (if (state.interstitialShownThisSession) 1 else 0) < config.interstitialMaxPerSession &&
            shownToday < config.interstitialMaxPerDay &&
            !state.anyTimerRunning &&
            !isQuietHours(now) &&
            !state.proPromptShownThisSession &&
            state.inForeground
    }

    private companion object {
        val QUIET_START: LocalTime = LocalTime.of(21, 0)
        val QUIET_END: LocalTime = LocalTime.of(7, 0)
    }
}
