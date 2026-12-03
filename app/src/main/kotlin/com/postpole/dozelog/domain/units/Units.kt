package com.postpole.dozelog.domain.units

import java.math.RoundingMode
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.roundToLong

/** Exact conversion constants. Stored values are canonical ml, g and mm; round only for display. */
object UnitConstants {
    const val ML_PER_US_FL_OZ = 29.5735295625
    const val ML_PER_UK_FL_OZ = 28.4130625
    const val G_PER_LB = 453.59237
    const val G_PER_OZ = 28.349523125
    const val OZ_PER_LB = 16
    const val MM_PER_IN = 25.4
    const val MM_PER_CM = 10.0

    /** Stepper step for fl oz input. */
    const val FL_OZ_STEP = 0.5
    const val ML_STEP = 5.0
}

enum class VolumeUnit(val label: String, val mlPerUnit: Double, val step: Double) {
    ML("ml", 1.0, UnitConstants.ML_STEP),
    US_FL_OZ("fl oz (US)", UnitConstants.ML_PER_US_FL_OZ, UnitConstants.FL_OZ_STEP),
    UK_FL_OZ("fl oz (UK)", UnitConstants.ML_PER_UK_FL_OZ, UnitConstants.FL_OZ_STEP),
    ;

    fun fromMl(ml: Double): Double = ml / mlPerUnit
    fun toMl(value: Double): Double = value * mlPerUnit

    companion object {
        /** US fl oz for en-US, ml everywhere else. UK fl oz is opt-in only. */
        fun defaultFor(locale: Locale): VolumeUnit =
            if (locale.language == "en" && locale.country == "US") US_FL_OZ else ML
    }
}

/** Typed US fl oz input is accepted to the nearest 0.25. */
fun roundToQuarter(value: Double): Double = (value * 4).roundToLong() / 4.0

enum class WeightUnit { KG, G, LB_OZ }

enum class LengthUnit(val label: String) { CM("cm"), IN("in") }

fun mlToUsFlOz(ml: Double) = VolumeUnit.US_FL_OZ.fromMl(ml)
fun usFlOzToMl(flOz: Double) = VolumeUnit.US_FL_OZ.toMl(flOz)
fun mlToUkFlOz(ml: Double) = VolumeUnit.UK_FL_OZ.fromMl(ml)
fun ukFlOzToMl(flOz: Double) = VolumeUnit.UK_FL_OZ.toMl(flOz)

fun gToLb(g: Double): Double = g / UnitConstants.G_PER_LB
fun lbToG(lb: Double): Double = lb * UnitConstants.G_PER_LB
fun ozToG(oz: Double): Double = oz * UnitConstants.G_PER_OZ

fun mmToIn(mm: Double): Double = mm / UnitConstants.MM_PER_IN
fun inToMm(inches: Double): Double = inches * UnitConstants.MM_PER_IN
fun mmToCm(mm: Double): Double = mm / UnitConstants.MM_PER_CM

private fun number(locale: Locale, fractionDigits: Int, minFractionDigits: Int = 0): NumberFormat =
    NumberFormat.getNumberInstance(locale).apply {
        minimumFractionDigits = minFractionDigits
        maximumFractionDigits = fractionDigits
        roundingMode = RoundingMode.HALF_UP
    }

/** The number only, up to 2 decimals (4.25 fl oz (US) = 125.6875 ml displays as 125.69). */
fun formatVolume(ml: Double, unit: VolumeUnit, locale: Locale): String =
    number(locale, 2).format(unit.fromMl(ml))

fun formatVolumeWithUnit(ml: Double, unit: VolumeUnit, locale: Locale): String =
    formatVolume(ml, unit, locale) + " " + unit.label

fun formatWeight(g: Double, unit: WeightUnit, locale: Locale): String = when (unit) {
    WeightUnit.KG -> number(locale, 2, 2).format(g / 1000.0) + " kg"
    WeightUnit.G -> number(locale, 0).format(g) + " g"
    WeightUnit.LB_OZ -> {
        // Round the total to whole ounces first so 15.6 oz carries into the next lb.
        val totalOz = (g / UnitConstants.G_PER_OZ).roundToLong()
        val lb = totalOz / UnitConstants.OZ_PER_LB
        val oz = totalOz % UnitConstants.OZ_PER_LB
        val int = number(locale, 0)
        "${int.format(lb)} lb ${int.format(oz)} oz"
    }
}

/** Length and head circumference: cm or in, 1 decimal. */
fun formatLength(mm: Double, unit: LengthUnit, locale: Locale): String = when (unit) {
    LengthUnit.CM -> number(locale, 1, 1).format(mmToCm(mm)) + " cm"
    LengthUnit.IN -> number(locale, 1, 1).format(mmToIn(mm)) + " in"
}
