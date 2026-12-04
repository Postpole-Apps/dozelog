package com.postpole.dozelog.billing

import com.postpole.dozelog.BuildConfig
import com.postpole.dozelog.telemetry.EntitlementParam
import com.postpole.dozelog.telemetry.ProductParam

/** Play product ids for the two one-time products. */
object ProductIds {
    val PRO: String = BuildConfig.PRO_PRODUCT_ID
    val REMOVE_ADS: String = BuildConfig.REMOVE_ADS_PRODUCT_ID
    val ALL: List<String> = listOf(PRO, REMOVE_ADS)

    /** Analytics value for [productId], or null for an unknown id. */
    fun param(productId: String): ProductParam? = when (productId) {
        PRO -> ProductParam.PRO
        REMOVE_ADS -> ProductParam.REMOVE_ADS
        else -> null
    }
}

/** What the user owns. Pending purchases are not owned. */
data class Entitlements(
    val ownsPro: Boolean = false,
    val ownsRemoveAds: Boolean = false,
) {
    val isPro: Boolean get() = ownsPro

    /** Pro also removes ads. */
    val adsHidden: Boolean get() = ownsRemoveAds || ownsPro

    /** Pro wins over Remove ads. */
    fun toParam(): EntitlementParam = when {
        ownsPro -> EntitlementParam.PRO
        ownsRemoveAds -> EntitlementParam.REMOVE_ADS
        else -> EntitlementParam.FREE
    }

    companion object {
        fun from(owned: Set<String>) = Entitlements(
            ownsPro = ProductIds.PRO in owned,
            ownsRemoveAds = ProductIds.REMOVE_ADS in owned,
        )
    }
}
