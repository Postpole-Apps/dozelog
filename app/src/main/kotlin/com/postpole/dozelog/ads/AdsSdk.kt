package com.postpole.dozelog.ads

import android.content.Context
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.RequestConfiguration

/** Seam over `MobileAds` so the consent gate can be unit tested. */
interface AdsSdk {
    /** Starts the Mobile Ads SDK. Must only be called after UMP says `canRequestAds()`. */
    fun initialize(maxContentRating: AdContentRating)
}

class GoogleAdsSdk(private val context: Context) : AdsSdk {
    override fun initialize(maxContentRating: AdContentRating) {
        // Ads are always silent, whatever the user's media volume.
        MobileAds.setAppMuted(true)
        MobileAds.setAppVolume(0f)
        // The audience is adults (18+), so the child-directed and under-age tags stay unspecified.
        MobileAds.setRequestConfiguration(
            RequestConfiguration.Builder()
                .setMaxAdContentRating(
                    when (maxContentRating) {
                        AdContentRating.G -> RequestConfiguration.MAX_AD_CONTENT_RATING_G
                        AdContentRating.PG -> RequestConfiguration.MAX_AD_CONTENT_RATING_PG
                    },
                )
                .build(),
        )
        MobileAds.initialize(context.applicationContext)
    }
}
