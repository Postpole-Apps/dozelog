package com.postpole.dozelog.billing

import com.postpole.dozelog.BuildConfig
import com.postpole.dozelog.telemetry.EntitlementParam
import com.postpole.dozelog.telemetry.ProductParam

/** The two one-time products. */
object ProductIds {
    val PRO: String = BuildConfig.PRO_PRODUCT_ID
    val REMOVE_ADS: String = BuildConfig.REMOVE_ADS_PRODUCT_ID
    val ALL: List<String> = listOf(PRO, REMOVE_ADS)

    /** The telemetry value for [productId]; anything that isn't Pro is Remove ads. */
    fun param(productId: String): ProductParam = if (productId == PRO) ProductParam.PRO else ProductParam.REMOVE_ADS
}

/** What the user owns. Only fully purchased products count; pending ones are not owned. */
data class Entitlements(val ownsPro: Boolean = false, val ownsRemoveAds: Boolean = false) {
    val isPro: Boolean get() = ownsPro

    /** Pro also removes ads. */
    val adsHidden: Boolean get() = ownsRemoveAds || ownsPro

    /** `pro` wins over `remove_ads`. */
    fun toParam(): EntitlementParam = when {
        ownsPro -> EntitlementParam.PRO
        ownsRemoveAds -> EntitlementParam.REMOVE_ADS
        else -> EntitlementParam.FREE
    }

    companion object {
        val NONE = Entitlements()

        fun from(owned: Set<String>) = Entitlements(
            ownsPro = ProductIds.PRO in owned,
            ownsRemoveAds = ProductIds.REMOVE_ADS in owned,
        )
    }
}
