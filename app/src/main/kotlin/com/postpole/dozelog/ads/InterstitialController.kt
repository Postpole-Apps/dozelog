package com.postpole.dozelog.ads

import android.app.Activity
import android.content.Context
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.interstitial.InterstitialAd
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback
import com.postpole.dozelog.BuildConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The single post-export interstitial. Not wired to a screen yet: the Export screen calls
 * [preload] on entry and [onLeavingExport] when the user leaves it.
 *
 * The AdMob unit must be Display (image) only with video off; that is a console setting.
 */
@Singleton
class InterstitialController @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val ads: AdsController,
    private val session: SessionTracker,
    private val history: InterstitialHistory,
    private val clock: Clock,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    @Volatile private var preloaded: InterstitialAd? = null

    @Volatile private var loading = false

    /** Call once at app start: a preloaded interstitial is thrown away as soon as ads become hidden (Remove ads or Pro bought). */
    fun start() {
        scope.launch {
            ads.state.map { it.adsHidden }.collect { hidden -> if (hidden) discard() }
        }
    }

    /** Loads an interstitial when everything except the export condition would allow showing one. */
    fun preload() {
        if (preloaded != null || loading) return
        if (!ads.policy.interstitialPreloadAllowed(ads.snapshot())) return
        loading = true
        InterstitialAd.load(
            context,
            BuildConfig.AD_UNIT_INTERSTITIAL_EXPORT,
            AdRequestFactory.build(),
            object : InterstitialAdLoadCallback() {
                override fun onAdLoaded(ad: InterstitialAd) {
                    loading = false
                    // Bought Remove ads while loading: don't keep it.
                    if (ads.snapshot().adsHidden) return
                    preloaded = ad
                }

                override fun onAdFailedToLoad(error: LoadAdError) {
                    loading = false
                }
            },
        )
    }

    /**
     * Shows the interstitial if the policy allows it, then calls [then] when it is dismissed or
     * fails to show. Otherwise calls [then] immediately. [then] runs exactly once.
     */
    fun onLeavingExport(activity: Activity, visit: ExportVisit, then: () -> Unit) {
        val ad = preloaded
        if (ad == null || !ads.policy.interstitialAllowed(ads.snapshot(visit))) {
            then()
            return
        }
        preloaded = null
        visit.interstitialShown = true
        session.markInterstitialShown()
        val shownAt = clock.instant()
        scope.launch(Dispatchers.IO) { history.record(shownAt) }
        var done = false
        val finish = {
            if (!done) {
                done = true
                then()
            }
        }
        ad.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdDismissedFullScreenContent() = finish()

            override fun onAdFailedToShowFullScreenContent(error: AdError) = finish()
        }
        ad.show(activity)
    }

    private fun discard() {
        preloaded = null
    }
}
