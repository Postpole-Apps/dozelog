package com.postpole.dozelog.domain.units

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class UnitConversionTest {
    @Test
    fun constantsArePinnedExactly() {
        assertEquals(29.5735295625, UnitConstants.ML_PER_US_FL_OZ, 0.0)
        assertEquals(28.4130625, UnitConstants.ML_PER_UK_FL_OZ, 0.0)
        assertEquals(453.59237, UnitConstants.G_PER_LB, 0.0)
        assertEquals(28.349523125, UnitConstants.G_PER_OZ, 0.0)
        assertEquals(25.4, UnitConstants.MM_PER_IN, 0.0)
        assertEquals(0.5, UnitConstants.FL_OZ_STEP, 0.0)
        assertEquals(16, UnitConstants.OZ_PER_LB)
        // 16 oz is exactly 1 lb with these constants.
        assertEquals(UnitConstants.G_PER_LB, 16 * UnitConstants.G_PER_OZ, 1e-9)
    }

    @Test
    fun volumeRoundTrips() {
        listOf(0.0, 1.0, 59.0, 125.6875, 240.0, 1000.0).forEach { ml ->
            assertEquals(ml, usFlOzToMl(mlToUsFlOz(ml)), 1e-9)
            assertEquals(ml, ukFlOzToMl(mlToUkFlOz(ml)), 1e-9)
        }
        assertEquals(29.5735295625, usFlOzToMl(1.0), 0.0)
        assertEquals(28.4130625, ukFlOzToMl(1.0), 0.0)
        assertEquals(1.0, mlToUsFlOz(29.5735295625), 1e-12)
    }

    @Test
    fun labelsAndLocaleDefault() {
        assertEquals("fl oz (US)", VolumeUnit.US_FL_OZ.label)
        assertEquals("fl oz (UK)", VolumeUnit.UK_FL_OZ.label)
        assertEquals("ml", VolumeUnit.ML.label)
        assertEquals(VolumeUnit.US_FL_OZ, VolumeUnit.defaultFor(Locale.forLanguageTag("en-US")))
        assertEquals(VolumeUnit.ML, VolumeUnit.defaultFor(Locale.forLanguageTag("en-GB")))
        assertEquals(VolumeUnit.ML, VolumeUnit.defaultFor(Locale.forLanguageTag("de-DE")))
        assertEquals(VolumeUnit.ML, VolumeUnit.defaultFor(Locale.forLanguageTag("es-US")))
        assertEquals(VolumeUnit.ML, VolumeUnit.defaultFor(Locale.ROOT))
    }

    @Test
    fun usFlOzStepAndQuarterRounding() {
        assertEquals(0.5, VolumeUnit.US_FL_OZ.step, 0.0)
        assertEquals(4.25, roundToQuarter(4.30), 0.0)
        assertEquals(4.25, roundToQuarter(4.25), 0.0)
        assertEquals(4.5, roundToQuarter(4.38), 0.0)
        assertEquals(4.0, roundToQuarter(4.12), 0.0)
        assertEquals(0.0, roundToQuarter(0.0), 0.0)
    }

    @Test
    fun fourAndAQuarterUsFlOzIs125Point6875mlDisplayed125Point69() {
        val ml = usFlOzToMl(4.25)
        // The issue quotes 125.6875; the exact product is 125.687500640625, which displays the same.
        assertEquals(125.6875, ml, 1e-6)
        assertEquals(4.25 * 29.5735295625, ml, 0.0)
        assertEquals("125.69", formatVolume(ml, VolumeUnit.ML, Locale.US))
        assertEquals("125.69 ml", formatVolumeWithUnit(ml, VolumeUnit.ML, Locale.US))
        assertEquals("4.25 fl oz (US)", formatVolumeWithUnit(ml, VolumeUnit.US_FL_OZ, Locale.US))
    }

    @Test
    fun volumeUsesTheDeviceLocaleSeparators() {
        assertEquals("125,69", formatVolume(125.6875, VolumeUnit.ML, Locale.GERMANY))
        assertEquals("1,000", formatVolume(1000.0, VolumeUnit.ML, Locale.US))
    }

    @Test
    fun weightPoundAndOunceConversionAndCarry() {
        assertEquals("10 lb 0 oz", formatWeight(4535.9237, WeightUnit.LB_OZ, Locale.US))
        assertEquals("9 lb 9 oz", formatWeight(lbToG(9.0) + ozToG(9.0), WeightUnit.LB_OZ, Locale.US))
        // 15.6 oz rounds to 16 oz and carries into the next lb.
        assertEquals("10 lb 0 oz", formatWeight(lbToG(9.0) + ozToG(15.6), WeightUnit.LB_OZ, Locale.US))
        assertEquals("9 lb 15 oz", formatWeight(lbToG(9.0) + ozToG(15.4), WeightUnit.LB_OZ, Locale.US))
        assertEquals("0 lb 0 oz", formatWeight(0.0, WeightUnit.LB_OZ, Locale.US))
        assertEquals(10.0, gToLb(4535.9237), 1e-12)
        assertEquals(1.0, gToLb(453.59237), 0.0)
        assertEquals(453.59237, lbToG(1.0), 0.0)
        assertEquals(28.349523125, ozToG(1.0), 0.0)
    }

    @Test
    fun weightKgAndGramDisplay() {
        assertEquals("3.50 kg", formatWeight(3500.0, WeightUnit.KG, Locale.US))
        assertEquals("3.46 kg", formatWeight(3456.0, WeightUnit.KG, Locale.US))
        assertEquals("3,50 kg", formatWeight(3500.0, WeightUnit.KG, Locale.GERMANY))
        assertEquals("3,456 g", formatWeight(3456.0, WeightUnit.G, Locale.US))
        assertEquals("3,456 g", formatWeight(3455.6, WeightUnit.G, Locale.US))
    }

    @Test
    fun lengthInchesAndMillimetres() {
        assertEquals(25.4, inToMm(1.0), 0.0)
        assertEquals(1.0, mmToIn(25.4), 0.0)
        assertEquals(50.0, mmToIn(inToMm(50.0)), 1e-12)
        assertEquals("50.0 cm", formatLength(500.0, LengthUnit.CM, Locale.US))
        assertEquals("19.7 in", formatLength(500.0, LengthUnit.IN, Locale.US))
        assertEquals("34.5 cm", formatLength(345.0, LengthUnit.CM, Locale.US))
        assertEquals("1.0 in", formatLength(25.4, LengthUnit.IN, Locale.US))
    }
}
