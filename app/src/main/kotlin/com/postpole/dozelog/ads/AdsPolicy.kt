package com.postpole.dozelog.ads

import com.postpole.dozelog.billing.Entitlements
import com.postpole.dozelog.ui.theme.QuietHours
import java.time.Clock
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/** The only screens that may show a banner. There is no value for any other screen. */
enum class BannerScreen { HISTORY, TRENDS, GROWTH }

/** One visit to the Export screen. The Export screen sets [succeeded]; the controller sets [interstitialShown]. */
class ExportVisit {
    @Volatile
    var succeeded: Boolean = false

    @Volatile
    var interstitialShown: Boolean = false
        internal set
}

/** Everything [AdsPolicy] needs, assembled by [AdsController]. */
data class AdsState(
    val config: AdsConfig = AdsConfig(),
    val entitlements: Entitlements = Entitlements.NONE,
    val consentResolved: Boolean = false,
    val canRequestAds: Boolean = false,
    val sessionNumber: Int = 1,
    val installDay: Int = 0,
    val interstitialShownThisSession: Boolean = false,
    val proPromptShownThisSession: Boolean = false,
    /** Epoch millis of past interstitials, oldest first. */
    val interstitialHistoryMs: List<Long> = emptyList(),
    /** Any baby's timer running or paused. */
    val anyTimerRunning: Boolean = false,
    val inForeground: Boolean = false,
    val exportVisit: ExportVisit? = null,
) {
    val adsHidden: Boolean get() = entitlements.adsHidden
}

/**
 * Every ad rule, in one pure place. Time comes from the injected [clock]; the zone is read at
 * evaluation time so travelling across zones is picked up.
 */
class AdsPolicy(
    private val clock: Clock,
    private val zone: () -> ZoneId = { ZoneId.systemDefault() },
) {
    fun now(): ZonedDateTime = clock.instant().atZone(zone())

    /** 21:00 (inclusive) to 07:00 (exclusive). A hard-coded floor with no Remote Config key. */
    fun isQuietHours(now: ZonedDateTime): Boolean = now.toLocalTime().let { it >= QUIET_START || it < QUIET_END }

    /** [now] lets a banner keep the quiet-hours reading it was shown with until the next entry or resume. */
    fun bannerAllowed(
        screen: BannerScreen,
        hasContent: Boolean,
        state: AdsState,
        now: ZonedDateTime = now(),
    ): Boolean {
        // All three banner screens follow the same rules; [screen] exists so that a banner can only be
        // requested for a browse screen (there is no BannerScreen for any other).
        return state.config.adsEnabled &&
            state.config.bannerEnabled &&
            !state.adsHidden &&
            state.consentResolved &&
            state.canRequestAds &&
            hasContent &&
            !isQuietHours(now)
    }

    /** The single AFTER_EXPORT placement. */
    fun interstitialAllowed(state: AdsState): Boolean {
        val visit = state.exportVisit ?: return false
        return preloadAllowed(state) && visit.succeeded && !visit.interstitialShown
    }

    /** Every condition except the export itself: when it holds, loading an interstitial ahead is fine. */
    fun preloadAllowed(state: AdsState): Boolean {
        val config = state.config
        val nowMs = clock.millis()
        val today = now().toLocalDate()
        val zoneNow = zone()
        val shownToday = state.interstitialHistoryMs.count {
            java.time.Instant.ofEpochMilli(it).atZone(zoneNow).toLocalDate() == today
        }
        val lastMs = state.interstitialHistoryMs.maxOrNull()
        return config.adsEnabled &&
            config.interstitialEnabled &&
            !state.adsHidden &&
            state.consentResolved &&
            state.canRequestAds &&
            !(config.blockFirstSession && state.sessionNumber <= 1) &&
            state.installDay >= config.minInstallDays &&
            (lastMs == null || nowMs - lastMs >= config.minIntervalSec * 1000L) &&
            (if (state.interstitialShownThisSession) 1 else 0) < config.maxPerSession &&
            shownToday < config.maxPerDay &&
            !state.anyTimerRunning &&
            !isQuietHours(now()) &&
            !state.proPromptShownThisSession &&
            state.inForeground
    }

    private companion object {
        val QUIET_START: LocalTime = LocalTime.of(QuietHours.START_HOUR, 0)
        val QUIET_END: LocalTime = LocalTime.of(QuietHours.END_HOUR, 0)
    }
}
