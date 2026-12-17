package com.postpole.dozelog.domain.units

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import java.util.Locale

/** Boundaries of the unit conversions and their display: zero, very small, very large, rounding and carry. */
class UnitBoundaryTest {
    private val us = Locale.US

    @Test fun zeroConvertsToZeroInEveryUnit() {
        VolumeUnit.entries.forEach {
            assertEquals(0.0, it.toMl(0.0), 0.0)
            assertEquals(0.0, it.fromMl(0.0), 0.0)
        }
        assertEquals(0.0, gramsToLb(0.0), 0.0)
        assertEquals(0.0, lbToGrams(0.0), 0.0)
        assertEquals(0.0, gramsToOz(0.0), 0.0)
        assertEquals(0.0, mmToInches(0.0), 0.0)
        assertEquals(0.0, inchesToMm(0.0), 0.0)
        assertEquals(0.0, mmToCm(0.0), 0.0)
        assertEquals(0.0, cmToMm(0.0), 0.0)
        assertEquals(Pair(0L, 0L), gramsToLbOz(0.0))
    }

    @Test fun zeroIsShownAsZeroInEveryUnit() {
        assertEquals("0 ml", formatVolume(0.0, VolumeUnit.ML, us))
        assertEquals("0 fl oz (US)", formatVolume(0.0, VolumeUnit.US_FL_OZ, us))
        assertEquals("0 fl oz (UK)", formatVolume(0.0, VolumeUnit.UK_FL_OZ, us))
        assertEquals("0.00 kg", formatWeight(0.0, WeightUnit.KG, us))
        assertEquals("0 g", formatWeight(0.0, WeightUnit.G, us))
        assertEquals("0 lb 0 oz", formatWeight(0.0, WeightUnit.LB_OZ, us))
        assertEquals("0.0 cm", formatLength(0.0, LengthUnit.CM, us))
        assertEquals("0.0 in", formatLength(0.0, LengthUnit.IN, us))
        assertEquals("0 lb", formatDecimalLb(0.0, us))
    }

    @Test fun verySmallValuesRoundDownToZeroWithoutASign() {
        assertEquals("0 ml", formatVolume(0.001, VolumeUnit.ML, us))
        assertEquals("0 g", formatWeight(0.4, WeightUnit.G, us))
        assertEquals("0.00 kg", formatWeight(1.0, WeightUnit.KG, us))
        assertEquals("0.0 cm", formatLength(0.4, LengthUnit.CM, us))
        assertEquals("0 lb 0 oz", formatWeight(G_PER_OZ * 0.49, WeightUnit.LB_OZ, us))
    }

    @Test fun verySmallValuesSurviveARoundTrip() {
        val tiny = 1e-9
        assertEquals(tiny, VolumeUnit.US_FL_OZ.toMl(VolumeUnit.US_FL_OZ.fromMl(tiny)), 1e-18)
        assertEquals(tiny, lbToGrams(gramsToLb(tiny)), 1e-18)
        assertEquals(tiny, inchesToMm(mmToInches(tiny)), 1e-18)
        assertEquals(tiny, cmToMm(mmToCm(tiny)), 1e-18)
    }

    @Test fun veryLargeValuesRoundTripWithinRelativeError() {
        val ml = 1e9
        VolumeUnit.entries.forEach { assertEquals(ml, it.toMl(it.fromMl(ml)), ml * 1e-12) }
        val g = 1e9
        assertEquals(g, lbToGrams(gramsToLb(g)), g * 1e-12)
        assertEquals(g, ozToGrams(gramsToOz(g)), g * 1e-12)
        val mm = 1e9
        assertEquals(mm, inchesToMm(mmToInches(mm)), mm * 1e-12)
        assertEquals(mm, cmToMm(mmToCm(mm)), mm * 1e-12)
    }

    @Test fun veryLargeValuesAreFormattedInFull() {
        assertEquals("1,000,000,000 ml", formatVolume(1e9, VolumeUnit.ML, us))
        assertEquals("1,000,000.00 kg", formatWeight(1e9, WeightUnit.KG, us))
        assertEquals("1,000,000,000 g", formatWeight(1e9, WeightUnit.G, us))
        assertEquals("1,000,000.0 cm", formatLength(1e7, LengthUnit.CM, us))
    }

    @Test fun poundsAndOuncesCarryAtSixteenOunces() {
        assertEquals(Pair(0L, 15L), gramsToLbOz(G_PER_OZ * 15))
        assertEquals(Pair(1L, 0L), gramsToLbOz(G_PER_OZ * 16))
        assertEquals(Pair(1L, 0L), gramsToLbOz(G_PER_LB - 0.1)) // 15.996 oz rounds up and carries
        assertEquals(Pair(1L, 1L), gramsToLbOz(G_PER_LB + G_PER_OZ))
        assertEquals("1 lb 0 oz", formatWeight(G_PER_LB - 0.1, WeightUnit.LB_OZ, us))
    }

    @Test fun halfAnOunceRoundsUp() {
        assertEquals(Pair(0L, 0L), gramsToLbOz(G_PER_OZ * 0.49))
        assertEquals(Pair(0L, 1L), gramsToLbOz(G_PER_OZ * 0.5))
        assertEquals(Pair(0L, 1L), gramsToLbOz(G_PER_OZ * 1.49))
        assertEquals(Pair(0L, 2L), gramsToLbOz(G_PER_OZ * 1.5))
    }

    @Test fun aLargeWeightKeepsWholePoundsInLbOz() {
        val (lb, oz) = gramsToLbOz(G_PER_LB * 1000 + G_PER_OZ * 3)
        assertEquals(1000L, lb)
        assertEquals(3L, oz)
    }

    @Test fun poundsRoundTripThroughGrams() {
        listOf(0.0, 0.0625, 1.0, 7.5, 9.5625, 100.0).forEach {
            assertEquals(it, gramsToLb(lbToGrams(it)), 1e-12)
        }
        listOf(0.0, 1.0, 16.0, 153.0).forEach {
            assertEquals(it, gramsToOz(ozToGrams(it)), 1e-12)
        }
        assertEquals(16.0, gramsToOz(G_PER_LB), 1e-12)
    }

    @Test fun inchesAndCentimetresRoundTripThroughMillimetres() {
        listOf(0.0, 0.1, 19.7, 20.0, 99.9).forEach {
            assertEquals(it, mmToInches(inchesToMm(it)), 1e-12)
            assertEquals(it, mmToCm(cmToMm(it)), 1e-12)
        }
        assertEquals(25.4, inchesToMm(1.0), 0.0)
        assertEquals(10.0, cmToMm(1.0), 0.0)
        assertEquals(2.54, mmToCm(inchesToMm(1.0)), 1e-12)
    }

    @Test fun oneUsAndOneUkFluidOunceAreNotTheSameVolume() {
        assertNotEquals(VolumeUnit.US_FL_OZ.toMl(1.0), VolumeUnit.UK_FL_OZ.toMl(1.0), 0.5)
        assertEquals("29.57 ml", formatVolume(VolumeUnit.US_FL_OZ.toMl(1.0), VolumeUnit.ML, us))
        assertEquals("28.41 ml", formatVolume(VolumeUnit.UK_FL_OZ.toMl(1.0), VolumeUnit.ML, us))
        assertEquals("1.04 fl oz (UK)", formatVolume(VolumeUnit.US_FL_OZ.toMl(1.0), VolumeUnit.UK_FL_OZ, us))
    }

    @Test fun volumeIsShownWithAtMostTwoDecimals() {
        assertEquals("125.69 ml", formatVolume(VolumeUnit.US_FL_OZ.toMl(4.25), VolumeUnit.ML, us))
        assertEquals("120 ml", formatVolume(120.0, VolumeUnit.ML, us))
        assertEquals("120.5 ml", formatVolume(120.5, VolumeUnit.ML, us))
        assertEquals("4.06 fl oz (US)", formatVolume(120.0, VolumeUnit.US_FL_OZ, us))
        assertEquals("4.25 fl oz (US)", formatVolume(VolumeUnit.US_FL_OZ.toMl(4.25), VolumeUnit.US_FL_OZ, us))
    }

    @Test fun typedFluidOunceInputRoundsToTheNearestQuarter() {
        assertEquals(0.0, roundToQuarter(0.0), 0.0)
        assertEquals(0.0, roundToQuarter(0.12), 0.0)
        assertEquals(0.25, roundToQuarter(0.125), 0.0)
        assertEquals(4.25, roundToQuarter(4.30), 0.0)
        assertEquals(4.5, roundToQuarter(4.4), 0.0)
        assertEquals(1_000_000.25, roundToQuarter(1_000_000.26), 0.0)
    }

    @Test fun roundToQuarterIsStableWhenRunTwice() {
        listOf(0.0, 0.3, 2.6, 4.3, 123.456).forEach {
            assertEquals(roundToQuarter(it), roundToQuarter(roundToQuarter(it)), 0.0)
        }
    }

    @Test fun kilogramsUseTwoDecimalsAndFollowTheLocale() {
        assertEquals("3.50 kg", formatWeight(3499.5, WeightUnit.KG, us))
        assertEquals("3,50 kg", formatWeight(3499.5, WeightUnit.KG, Locale.GERMANY))
        assertEquals("0.01 kg", formatWeight(10.0, WeightUnit.KG, us))
    }

    @Test fun wholeGramsRoundToTheNearestGram() {
        assertEquals("3,500 g", formatWeight(3500.4, WeightUnit.G, us))
        assertEquals("3,501 g", formatWeight(3500.6, WeightUnit.G, us))
    }

    @Test fun lengthsShowOneDecimalInBothUnits() {
        assertEquals("50.0 cm", formatLength(500.0, LengthUnit.CM, us))
        assertEquals("1.0 in", formatLength(MM_PER_INCH, LengthUnit.IN, us))
        assertEquals("19.7 in", formatLength(500.0, LengthUnit.IN, us))
        assertEquals("0.1 in", formatLength(2.0, LengthUnit.IN, us))
    }

    @Test fun nanAndInfinityNeverReachADisplay() {
        listOf(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY).forEach {
            assertEquals("0 ml", formatVolume(it, VolumeUnit.ML, us))
            assertEquals("0.00 kg", formatWeight(it, WeightUnit.KG, us))
            assertEquals("0 lb 0 oz", formatWeight(it, WeightUnit.LB_OZ, us))
            assertEquals("0.0 cm", formatLength(it, LengthUnit.CM, us))
            assertEquals("0 lb", formatDecimalLb(it, us))
        }
    }

    @Test fun deltasShowTheSignAndTheSizeOfTheChange() {
        assertEquals("+250 g", formatWeightDelta(250.0, WeightUnit.G, us))
        assertEquals("−250 g", formatWeightDelta(-250.0, WeightUnit.G, us))
        assertEquals("+0.00 kg", formatWeightDelta(0.0, WeightUnit.KG, us))
        assertEquals("+1.5 cm", formatLengthDelta(15.0, LengthUnit.CM, us))
        assertEquals("−0.2 in", formatLengthDelta(-5.08, LengthUnit.IN, us))
    }
}
