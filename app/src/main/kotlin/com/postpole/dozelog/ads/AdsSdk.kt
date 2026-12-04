package com.postpole.dozelog.ads

import android.content.Context
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.RequestConfiguration

/** Seam over the Mobile Ads SDK so initialisation order can be unit tested. */
interface AdsSdk {
    /** Applies the request configuration and starts the SDK. Called only after `canRequestAds()` is true. */
    fun initialize(maxContentRating: AdContentRating)

    /** Re-applies the content rating, for when Remote Config arrives after init. */
    fun setMaxContentRating(rating: AdContentRating)
}

class GoogleAdsSdk(context: Context) : AdsSdk {
    private val appContext = context.applicationContext

    override fun initialize(maxContentRating: AdContentRating) {
        setMaxContentRating(maxContentRating)
        MobileAds.setAppMuted(true)
        MobileAds.setAppVolume(0f)
        MobileAds.initialize(appContext)
    }

    /**
     * Only the max content rating is set. The child-directed and under-age-of-consent tags stay
     * unspecified because the audience is 18+.
     */
    override fun setMaxContentRating(rating: AdContentRating) {
        val value = when (rating) {
            AdContentRating.G -> RequestConfiguration.MAX_AD_CONTENT_RATING_G
            AdContentRating.PG -> RequestConfiguration.MAX_AD_CONTENT_RATING_PG
        }
        MobileAds.setRequestConfiguration(RequestConfiguration.Builder().setMaxAdContentRating(value).build())
    }
}
