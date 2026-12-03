package com.postpole.dozelog.domain.units

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class UnitConversionTest {
    private val us = Locale.US

    @Test
    fun constantsArePinnedExactly() {
        assertEquals(29.5735295625, ML_PER_US_FL_OZ, 0.0)
        assertEquals(28.4130625, ML_PER_UK_FL_OZ, 0.0)
        assertEquals(453.59237, G_PER_LB, 0.0)
        assertEquals(28.349523125, G_PER_OZ, 0.0)
        assertEquals(25.4, MM_PER_INCH, 0.0)
        assertEquals(16, OZ_PER_LB)
        assertEquals(0.5, FL_OZ_STEP, 0.0)
        assertEquals(29.5735295625, VolumeUnit.US_FL_OZ.mlPerUnit, 0.0)
        assertEquals(28.4130625, VolumeUnit.UK_FL_OZ.mlPerUnit, 0.0)
    }

    @Test
    fun volumeRoundTrips() {
        listOf(0.0, 1.0, 4.25, 8.0, 123.456).forEach { v ->
            assertEquals(v, VolumeUnit.US_FL_OZ.fromMl(VolumeUnit.US_FL_OZ.toMl(v)), 1e-9)
            assertEquals(v, VolumeUnit.UK_FL_OZ.fromMl(VolumeUnit.UK_FL_OZ.toMl(v)), 1e-9)
        }
        listOf(0.0, 30.0, 125.6875, 240.0).forEach { ml ->
            assertEquals(ml, VolumeUnit.US_FL_OZ.toMl(VolumeUnit.US_FL_OZ.fromMl(ml)), 1e-9)
            assertEquals(ml, VolumeUnit.UK_FL_OZ.toMl(VolumeUnit.UK_FL_OZ.fromMl(ml)), 1e-9)
        }
        assertEquals(29.5735295625, VolumeUnit.US_FL_OZ.toMl(1.0), 0.0)
        assertEquals(28.4130625, VolumeUnit.UK_FL_OZ.toMl(1.0), 0.0)
        assertEquals(120.0, VolumeUnit.ML.toMl(120.0), 0.0)
    }

    @Test
    fun defaultVolumeUnitFollowsTheLocale() {
        assertEquals(VolumeUnit.US_FL_OZ, VolumeUnit.defaultFor(Locale.forLanguageTag("en-US")))
        assertEquals(VolumeUnit.ML, VolumeUnit.defaultFor(Locale.forLanguageTag("en-GB")))
        assertEquals(VolumeUnit.ML, VolumeUnit.defaultFor(Locale.forLanguageTag("en-CA")))
        assertEquals(VolumeUnit.ML, VolumeUnit.defaultFor(Locale.forLanguageTag("de-DE")))
        assertEquals(VolumeUnit.ML, VolumeUnit.defaultFor(Locale.forLanguageTag("es-US")))
    }

    @Test
    fun labels() {
        assertEquals("ml", VolumeUnit.ML.symbol)
        assertEquals("fl oz (US)", VolumeUnit.US_FL_OZ.symbol)
        assertEquals("fl oz (UK)", VolumeUnit.UK_FL_OZ.symbol)
    }

    @Test
    fun usFlOzStepAndQuarterInput() {
        assertEquals(0.5, VolumeUnit.US_FL_OZ.step, 0.0)
        assertEquals(4.25, roundToQuarter(4.30), 0.0)
        assertEquals(4.25, roundToQuarter(4.37), 0.0)
        assertEquals(4.5, roundToQuarter(4.38), 0.0)
        assertEquals(0.0, roundToQuarter(0.10), 0.0)
        assertEquals(0.25, roundToQuarter(0.13), 0.0)
    }

    @Test
    fun fourAndAQuarterUsFlOzIs125Point69MlDisplayed() {
        val ml = VolumeUnit.US_FL_OZ.toMl(4.25)
        assertEquals(125.6875, ml, 1e-3) // exactly 125.687500640625; the issue's 125.6875 is rounded
        assertEquals("125.69 ml", formatVolume(ml, VolumeUnit.ML, us))
        assertEquals("4.25 fl oz (US)", formatVolume(ml, VolumeUnit.US_FL_OZ, us))
        assertEquals("120 ml", formatVolume(120.0, VolumeUnit.ML, us))
    }

    @Test
    fun weightConversionsAndDisplay() {
        assertEquals(4535.9237, lbToGrams(10.0), 1e-9)
        assertEquals(10.0, gramsToLb(4535.9237), 1e-12)
        assertEquals(28.349523125, ozToGrams(1.0), 0.0)
        assertEquals(1.0, gramsToOz(28.349523125), 0.0)
        assertEquals("3.50 kg", formatWeight(3500.0, WeightUnit.KG, us))
        assertEquals("3.46 kg", formatWeight(3456.0, WeightUnit.KG, us))
        assertEquals("3,456 g", formatWeight(3456.0, WeightUnit.G, us))
        assertEquals("10 lb", formatDecimalLb(4535.9237, us))
        assertEquals("9.6 lb", formatDecimalLb(lbToGrams(9.6), us))
    }

    @Test
    fun poundsAndOuncesCarry() {
        assertEquals("10 lb 0 oz", formatWeight(4535.9237, WeightUnit.LB_OZ, us))
        assertEquals("9 lb 9 oz", formatWeight(ozToGrams(9 * 16 + 9.0), WeightUnit.LB_OZ, us))
        assertEquals("1 lb 0 oz", formatWeight(ozToGrams(15.6), WeightUnit.LB_OZ, us)) // 16 oz carries
        assertEquals("0 lb 15 oz", formatWeight(ozToGrams(15.4), WeightUnit.LB_OZ, us))
        assertEquals(Pair(7L, 3L), gramsToLbOz(ozToGrams(7 * 16 + 3.0)))
    }

    @Test
    fun lengthAndInches() {
        assertEquals(25.4, inchesToMm(1.0), 0.0)
        assertEquals(1.0, mmToInches(25.4), 0.0)
        assertEquals(50.0, mmToCm(500.0), 0.0)
        assertEquals(500.0, cmToMm(50.0), 0.0)
        assertEquals("50.0 cm", formatLength(500.0, LengthUnit.CM, us))
        assertEquals("19.7 in", formatLength(500.0, LengthUnit.IN, us))
        assertEquals("1.0 in", formatLength(25.4, LengthUnit.IN, us))
        listOf(0.0, 350.0, 612.5).forEach { assertEquals(it, inchesToMm(mmToInches(it)), 1e-9) }
    }

    @Test
    fun numbersUseTheLocale() {
        assertEquals("3,50 kg", formatWeight(3500.0, WeightUnit.KG, Locale.GERMANY))
        assertEquals("125,69 ml", formatVolume(125.6875, VolumeUnit.ML, Locale.GERMANY))
    }
}
