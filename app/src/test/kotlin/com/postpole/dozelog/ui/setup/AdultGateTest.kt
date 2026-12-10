package com.postpole.dozelog.ui.setup

import com.postpole.dozelog.data.StartGate
import org.junit.Assert.assertEquals
import org.junit.Test

class AdultGateTest {
    @Test fun setupUnlessBothFlagsAreTrue() {
        assertEquals("setup", StartGate.startDestination(setupComplete = false, adultConfirmed = false))
        assertEquals("setup", StartGate.startDestination(setupComplete = true, adultConfirmed = false))
        assertEquals("setup", StartGate.startDestination(setupComplete = false, adultConfirmed = true))
        assertEquals("today", StartGate.startDestination(setupComplete = true, adultConfirmed = true))
    }
}
