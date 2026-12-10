package com.postpole.dozelog.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class AdultGateTest {
    @Test fun neitherFlagStartsOnSetup() = assertEquals(Routes.SETUP, Routes.startDestination(false, false))

    @Test fun setupWithoutAdultConfirmationStartsOnSetup() = assertEquals(Routes.SETUP, Routes.startDestination(true, false))

    @Test fun adultConfirmationWithoutSetupStartsOnSetup() = assertEquals(Routes.SETUP, Routes.startDestination(false, true))

    @Test fun bothFlagsStartOnToday() = assertEquals(Routes.TODAY, Routes.startDestination(true, true))
}
