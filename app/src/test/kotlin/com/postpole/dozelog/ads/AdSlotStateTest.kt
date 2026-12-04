package com.postpole.dozelog.ads

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdSlotStateTest {
    @Test fun notAllowed_isHidden_zeroDp_noRequest() {
        val slot = AdSlotMachine()
        slot.setAllowed(false)
        assertEquals(AdSlotState.HIDDEN, slot.state.value)
        assertEquals(0, slot.state.value.heightDp)
        assertEquals(0, slot.requestCount)
        assertFalse(slot.state.value.reservesSpace)
    }

    @Test fun allowed_reserves51dpWhileLoading_thenShowsTheAd() {
        val slot = AdSlotMachine()
        slot.setAllowed(true)
        assertEquals(AdSlotState.LOADING, slot.state.value)
        assertEquals(51, slot.state.value.heightDp)
        assertEquals(1, slot.requestCount)
        assertTrue(slot.state.value.reservesSpace)

        slot.onAdLoaded()
        assertEquals(AdSlotState.LOADED, slot.state.value)
        assertEquals(51, slot.state.value.heightDp)
    }

    @Test fun failure_collapsesToZeroDp() {
        val slot = AdSlotMachine()
        slot.setAllowed(true)
        slot.onAdFailed()
        assertEquals(AdSlotState.COLLAPSED, slot.state.value)
        assertEquals(0, slot.state.value.heightDp)
        assertFalse(slot.state.value.reservesSpace)
    }

    @Test fun becomingHiddenMidLoad_isHidden_andALateResultIsIgnored() {
        val slot = AdSlotMachine()
        slot.setAllowed(true)
        slot.setAllowed(false)
        assertEquals(AdSlotState.HIDDEN, slot.state.value)
        assertEquals(0, slot.state.value.heightDp)
        slot.onAdLoaded()
        assertEquals(AdSlotState.HIDDEN, slot.state.value)
        slot.onAdFailed()
        assertEquals(AdSlotState.HIDDEN, slot.state.value)
    }

    @Test fun becomingHiddenWhenLoaded_isHidden() {
        val slot = AdSlotMachine()
        slot.setAllowed(true)
        slot.onAdLoaded()
        slot.setAllowed(false)
        assertEquals(AdSlotState.HIDDEN, slot.state.value)
    }

    @Test fun staysAllowed_doesNotRequestAgain() {
        val slot = AdSlotMachine()
        slot.setAllowed(true)
        slot.setAllowed(true)
        slot.onAdLoaded()
        slot.setAllowed(true)
        assertEquals(1, slot.requestCount)
        assertEquals(AdSlotState.LOADED, slot.state.value)
    }

    @Test fun collapsedStaysCollapsedWhileAllowed() {
        val slot = AdSlotMachine()
        slot.setAllowed(true)
        slot.onAdFailed()
        slot.setAllowed(true)
        assertEquals(AdSlotState.COLLAPSED, slot.state.value)
        assertEquals(1, slot.requestCount)
    }

    @Test fun heightIsTheFiftyDpAdPlusOneDpHairline() {
        assertEquals(51, SLOT_HEIGHT_DP)
    }
}
