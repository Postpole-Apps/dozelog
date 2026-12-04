package com.postpole.dozelog.ads

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdSlotStateTest {
    private var requests = 0
    private val slot = AdSlotMachine { requests++ }

    @Test fun notAllowed_isHidden_withNoRequestAndNoHeight() {
        slot.setAllowed(false)
        assertEquals(AdSlotState.HIDDEN, slot.state)
        assertEquals(0.dp, slot.state.height)
        assertFalse(slot.state.reservesSpace)
        assertEquals(0, requests)
    }

    @Test fun allowed_reservesThenShows() {
        slot.setAllowed(true)
        assertEquals(AdSlotState.LOADING, slot.state)
        assertEquals(51.dp, slot.state.height)
        assertTrue(slot.state.reservesSpace)
        assertEquals(1, requests)

        slot.onLoaded()
        assertEquals(AdSlotState.LOADED, slot.state)
        assertEquals(51.dp, slot.state.height)
        assertEquals("one request per slot", 1, requests)
    }

    @Test fun repeatedAllowed_doesNotRequestAgain() {
        slot.setAllowed(true)
        slot.setAllowed(true)
        slot.onLoaded()
        slot.setAllowed(true)
        assertEquals(1, requests)
    }

    @Test fun failure_collapsesToZero() {
        slot.setAllowed(true)
        slot.onFailed()
        assertEquals(AdSlotState.COLLAPSED, slot.state)
        assertEquals(0.dp, slot.state.height)
        assertFalse(slot.state.reservesSpace)
        slot.setAllowed(true) // stays collapsed: no retry loop and no empty strip
        assertEquals(AdSlotState.COLLAPSED, slot.state)
        assertEquals(1, requests)
    }

    @Test fun becomingHiddenMidLoad_isHidden_andLateCallbacksAreIgnored() {
        slot.setAllowed(true)
        assertEquals(AdSlotState.LOADING, slot.state)
        slot.setAllowed(false)
        assertEquals(AdSlotState.HIDDEN, slot.state)
        assertEquals(0.dp, slot.state.height)
        slot.onLoaded()
        assertEquals(AdSlotState.HIDDEN, slot.state)
        slot.onFailed()
        assertEquals(AdSlotState.HIDDEN, slot.state)
    }

    @Test fun becomingHiddenWhileLoaded_isHidden() {
        slot.setAllowed(true)
        slot.onLoaded()
        slot.setAllowed(false)
        assertEquals(AdSlotState.HIDDEN, slot.state)
    }

    @Test fun allowedAgainAfterHidden_requestsAgain() {
        slot.setAllowed(true)
        slot.setAllowed(false)
        slot.setAllowed(true)
        assertEquals(AdSlotState.LOADING, slot.state)
        assertEquals(2, requests)
    }
}
