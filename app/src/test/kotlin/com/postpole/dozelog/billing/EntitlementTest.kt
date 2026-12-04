package com.postpole.dozelog.billing

import com.postpole.dozelog.telemetry.EntitlementParam
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EntitlementTest {
    private fun owned(vararg ids: String) = Entitlements.from(ids.toSet())

    @Test fun none() {
        val e = owned()
        assertFalse(e.isPro)
        assertFalse(e.adsHidden)
        assertEquals(EntitlementParam.FREE, e.toParam())
    }

    @Test fun removeAdsOnly() {
        val e = owned(ProductIds.REMOVE_ADS)
        assertFalse(e.isPro)
        assertTrue(e.adsHidden)
        assertEquals(EntitlementParam.REMOVE_ADS, e.toParam())
    }

    @Test fun proOnly_alsoHidesAds() {
        val e = owned(ProductIds.PRO)
        assertTrue(e.isPro)
        assertTrue(e.adsHidden)
        assertEquals(EntitlementParam.PRO, e.toParam())
    }

    @Test fun both_proWinsTheUserProperty() {
        val e = owned(ProductIds.PRO, ProductIds.REMOVE_ADS)
        assertTrue(e.isPro)
        assertTrue(e.adsHidden)
        assertEquals(EntitlementParam.PRO, e.toParam())
    }

    @Test fun refundOfEither_leavesTheOther() {
        val both = setOf(ProductIds.PRO, ProductIds.REMOVE_ADS)
        val proRefunded = Entitlements.from(both - ProductIds.PRO)
        assertFalse(proRefunded.isPro)
        assertTrue(proRefunded.adsHidden)
        val removeAdsRefunded = Entitlements.from(both - ProductIds.REMOVE_ADS)
        assertTrue(removeAdsRefunded.isPro)
        assertTrue(removeAdsRefunded.adsHidden)
        assertFalse(Entitlements.from(emptySet()).adsHidden)
    }

    @Test fun unknownIds_areIgnored() {
        assertEquals(Entitlements(), owned("something_else"))
    }

    @Test fun pending_isNotOwned() {
        // Only PURCHASED purchases reach Entitlements.from; BillingRepositoryTest covers the repository side.
        val pendingOnly = listOf(OwnedPurchase("t", PurchaseStatus.PENDING, false, listOf(ProductIds.REMOVE_ADS)))
        val owned = pendingOnly.filter { it.status == PurchaseStatus.PURCHASED }.flatMap { it.productIds }.toSet()
        assertFalse(Entitlements.from(owned).adsHidden)
    }

    @Test fun productIds_areDistinctAndCoverBoth() {
        assertEquals(listOf(ProductIds.PRO, ProductIds.REMOVE_ADS), ProductIds.ALL)
        assertTrue(ProductIds.PRO != ProductIds.REMOVE_ADS)
    }
}
