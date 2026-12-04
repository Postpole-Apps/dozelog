package com.postpole.dozelog.billing

import com.postpole.dozelog.telemetry.EntitlementParam
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EntitlementTest {
    @Test fun none() {
        val e = Entitlements.from(emptySet())
        assertFalse(e.isPro)
        assertFalse(e.adsHidden)
        assertEquals(EntitlementParam.FREE, e.toParam())
    }

    @Test fun removeAdsOnly() {
        val e = Entitlements.from(setOf(ProductIds.REMOVE_ADS))
        assertFalse(e.isPro)
        assertTrue(e.adsHidden)
        assertEquals(EntitlementParam.REMOVE_ADS, e.toParam())
    }

    @Test fun proOnly_alsoHidesAds() {
        val e = Entitlements.from(setOf(ProductIds.PRO))
        assertTrue(e.isPro)
        assertTrue(e.adsHidden)
        assertEquals(EntitlementParam.PRO, e.toParam())
    }

    @Test fun both_proWinsTheUserProperty() {
        val e = Entitlements.from(ProductIds.ALL.toSet())
        assertTrue(e.isPro)
        assertTrue(e.adsHidden)
        assertEquals(EntitlementParam.PRO, e.toParam())
    }

    @Test fun refundOfEither_leavesTheOther() {
        val proRefunded = Entitlements.from(setOf(ProductIds.REMOVE_ADS))
        assertFalse(proRefunded.isPro)
        assertTrue("Remove ads still hides ads", proRefunded.adsHidden)
        val removeAdsRefunded = Entitlements.from(setOf(ProductIds.PRO))
        assertTrue(removeAdsRefunded.isPro)
        assertTrue("Pro still hides ads", removeAdsRefunded.adsHidden)
        val bothRefunded = Entitlements.from(emptySet())
        assertFalse(bothRefunded.adsHidden)
    }

    @Test fun unknownProductsAreIgnored() {
        assertEquals(Entitlements.NONE, Entitlements.from(setOf("something_else")))
    }

    @Test fun productIds_areDistinctAndListedTogether() {
        assertNotEquals(ProductIds.PRO, ProductIds.REMOVE_ADS)
        assertEquals(listOf(ProductIds.PRO, ProductIds.REMOVE_ADS), ProductIds.ALL)
        assertEquals("remove_ads", ProductIds.REMOVE_ADS)
    }

    @Test fun telemetryProduct_mapsEachId() {
        assertEquals("pro", ProductIds.param(ProductIds.PRO).wire)
        assertEquals("remove_ads", ProductIds.param(ProductIds.REMOVE_ADS).wire)
    }
}
