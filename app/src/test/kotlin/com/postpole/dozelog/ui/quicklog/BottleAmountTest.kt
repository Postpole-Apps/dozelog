package com.postpole.dozelog.ui.quicklog

import com.postpole.dozelog.domain.units.VolumeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BottleAmountTest {
    private val delta = 1e-6

    @Test
    fun mlStepperMovesByTenAndStopsAtZero() {
        assertEquals(130.0, BottleAmounts.stepped(120.0, VolumeUnit.ML, +1), delta)
        assertEquals(110.0, BottleAmounts.stepped(120.0, VolumeUnit.ML, -1), delta)
        assertEquals(0.0, BottleAmounts.stepped(10.0, VolumeUnit.ML, -1), delta)
        assertEquals(0.0, BottleAmounts.stepped(0.0, VolumeUnit.ML, -1), delta)
        assertEquals(0.0, BottleAmounts.stepped(4.0, VolumeUnit.ML, -1), delta) // never negative
    }

    @Test
    fun usFlOzStepperMovesByHalfAnOunce() {
        val four = VolumeUnit.US_FL_OZ.toMl(4.0)
        assertEquals(4.5, VolumeUnit.US_FL_OZ.fromMl(BottleAmounts.stepped(four, VolumeUnit.US_FL_OZ, +1)), delta)
        assertEquals(3.5, VolumeUnit.US_FL_OZ.fromMl(BottleAmounts.stepped(four, VolumeUnit.US_FL_OZ, -1)), delta)
        assertEquals(0.0, BottleAmounts.stepped(VolumeUnit.US_FL_OZ.toMl(0.25), VolumeUnit.US_FL_OZ, -1), delta)
        assertEquals(0.5, BottleAmounts.step(VolumeUnit.UK_FL_OZ), delta)
        assertEquals(10.0, BottleAmounts.step(VolumeUnit.ML), delta)
    }

    @Test
    fun typedUsAmountsRoundToTheNearestQuarter() {
        assertEquals(125.6875, BottleAmounts.parseTyped("4.25", VolumeUnit.US_FL_OZ)!!, 0.001)
        assertEquals(125.6875, BottleAmounts.parseTyped("4.3", VolumeUnit.US_FL_OZ)!!, 0.001)
        assertEquals(VolumeUnit.US_FL_OZ.toMl(4.25), BottleAmounts.parseTyped("4,3", VolumeUnit.US_FL_OZ)!!, delta)
    }

    @Test
    fun typedUkAmountIsConvertedWithTheUkOunce() {
        assertEquals(113.65225, BottleAmounts.parseTyped("4.0", VolumeUnit.UK_FL_OZ)!!, 1e-5)
    }

    @Test
    fun typedLimits() {
        // ml: whole numbers 1 to 999.
        assertNull(BottleAmounts.parseTyped("0", VolumeUnit.ML))
        assertEquals(1.0, BottleAmounts.parseTyped("1", VolumeUnit.ML)!!, delta)
        assertEquals(999.0, BottleAmounts.parseTyped("999", VolumeUnit.ML)!!, delta)
        assertNull(BottleAmounts.parseTyped("1000", VolumeUnit.ML))
        assertNull(BottleAmounts.parseTyped("12.5", VolumeUnit.ML))
        assertNull(BottleAmounts.parseTyped("", VolumeUnit.ML))
        assertNull(BottleAmounts.parseTyped("abc", VolumeUnit.ML))
        // fl oz: 0.25 to 33.75, after rounding to a quarter.
        assertNull(BottleAmounts.parseTyped("0", VolumeUnit.US_FL_OZ))
        assertNull(BottleAmounts.parseTyped("0.1", VolumeUnit.US_FL_OZ))
        assertEquals(VolumeUnit.US_FL_OZ.toMl(0.25), BottleAmounts.parseTyped("0.2", VolumeUnit.US_FL_OZ)!!, delta)
        assertEquals(VolumeUnit.US_FL_OZ.toMl(33.75), BottleAmounts.parseTyped("33.75", VolumeUnit.US_FL_OZ)!!, delta)
        assertNull(BottleAmounts.parseTyped("34", VolumeUnit.US_FL_OZ))
    }

    @Test
    fun zeroMlCannotBeSaved() {
        assertNull(BottleAmounts.parseTyped("0", VolumeUnit.ML))
        assertFalse(BottleAmounts.canSave(0.0))
        assertFalse(BottleAmounts.canSave(BottleAmounts.stepped(10.0, VolumeUnit.ML, -1)))
        assertTrue(BottleAmounts.canSave(10.0))
    }

    @Test
    fun theDefaultIsTheLastAmountElseOneTwentyMlOrFourFlOz() {
        assertEquals(120.0, BottleAmounts.default(VolumeUnit.ML, null), delta)
        assertEquals(VolumeUnit.US_FL_OZ.toMl(4.0), BottleAmounts.default(VolumeUnit.US_FL_OZ, null), delta)
        assertEquals(VolumeUnit.UK_FL_OZ.toMl(4.0), BottleAmounts.default(VolumeUnit.UK_FL_OZ, null), delta)
        assertEquals(95.0, BottleAmounts.default(VolumeUnit.ML, 95.0), delta)
        assertEquals(95.0, BottleAmounts.default(VolumeUnit.US_FL_OZ, 95.0), delta)
        assertEquals(120.0, BottleAmounts.default(VolumeUnit.ML, 0.0), delta) // an empty last bottle is no default
    }
}
