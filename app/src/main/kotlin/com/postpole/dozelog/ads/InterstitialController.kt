package com.postpole.dozelog.ads

import android.app.Activity
import android.content.Context
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.interstitial.InterstitialAd
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback
import com.postpole.dozelog.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import java.time.Clock
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The single AFTER_EXPORT interstitial. Nothing calls it yet: the Export screen will call [preload]
 * when it opens and [onLeavingExport] when the user leaves it.
 *
 * The AdMob unit must be set to Display (image) only with video off; that is a console setting.
 */
class InterstitialController(
    private val context: Context,
    private val ads: AdsController,
    private val clock: Clock,
    private val scope: CoroutineScope,
) {
    private class Loaded(val ad: InterstitialAd, val loadedAtMs: Long)

    @Volatile
    private var loaded: Loaded? = null

    @Volatile
    private var loading = false

    init {
        // Remove ads (or Pro) bought mid-session: throw away anything already preloaded.
        scope.launch {
            ads.state.map { it.adsHidden }.distinctUntilChanged().collect { hidden ->
                if (hidden) loaded = null
            }
        }
    }

    /** Loads an ad ahead of time, but only when everything except the export itself would allow one. */
    fun preload() {
        if (loading || freshAd() != null) return
        if (!ads.policy.preloadAllowed(ads.snapshot())) return
        loading = true
        InterstitialAd.load(
            context,
            BuildConfig.AD_UNIT_INTERSTITIAL_EXPORT,
            AdRequestFactory.build(),
            object : InterstitialAdLoadCallback() {
                override fun onAdLoaded(ad: InterstitialAd) {
                    loaded = Loaded(ad, clock.millis())
                    loading = false
                }

                override fun onAdFailedToLoad(error: LoadAdError) {
                    loaded = null
                    loading = false
                }
            },
        )
    }

    /**
     * Shows the ad if every rule allows it, then calls [then] once the user is back (dismissed or
     * failed to show). Otherwise calls [then] straight away.
     */
    fun onLeavingExport(activity: Activity, visit: ExportVisit, then: () -> Unit) {
        val ad = freshAd()?.takeIf { ads.policy.interstitialAllowed(ads.snapshot(visit)) }
        if (ad == null) {
            then()
            return
        }
        visit.interstitialShown = true
        loaded = null
        val done = AtomicBoolean(false)
        val finish = { if (done.compareAndSet(false, true)) then() }
        ad.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdShowedFullScreenContent() {
                scope.launch { ads.recordInterstitialShown() }
            }

            override fun onAdDismissedFullScreenContent() = finish()

            override fun onAdFailedToShowFullScreenContent(error: AdError) = finish()
        }
        ad.show(activity)
    }

    /** An interstitial expires after an hour, so an older one is dropped. */
    private fun freshAd(): InterstitialAd? {
        val current = loaded ?: return null
        if (clock.millis() - current.loadedAtMs >= EXPIRY_MS) {
            loaded = null
            return null
        }
        return current.ad
    }

    private companion object {
        const val EXPIRY_MS = 60 * 60 * 1000L
    }
}
