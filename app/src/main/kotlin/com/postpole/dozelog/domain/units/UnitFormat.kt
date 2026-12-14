package com.postpole.dozelog.domain.units

import java.text.NumberFormat
import java.util.Locale

// Display only. Numbers use the device locale's formatting.

private fun number(locale: Locale, minFraction: Int, maxFraction: Int): NumberFormat =
    NumberFormat.getNumberInstance(locale).apply {
        minimumFractionDigits = minFraction
        maximumFractionDigits = maxFraction
    }

/** Up to 2 decimals, so 4.25 fl oz (US) shows as "125.69 ml". */
fun formatVolume(ml: Double, unit: VolumeUnit, locale: Locale = Locale.getDefault()): String =
    "${number(locale, 0, 2).format(unit.fromMl(ml.finiteOrZero()))} ${unit.symbol}"

/** NaN and infinity never reach a formatter. */
private fun Double.finiteOrZero(): Double = if (isFinite()) this else 0.0

/** kg with 2 decimals, whole grams, or "9 lb 9 oz". */
fun formatWeight(grams: Double, unit: WeightUnit, locale: Locale = Locale.getDefault()): String {
    val g = grams.finiteOrZero()
    return when (unit) {
    WeightUnit.KG -> "${number(locale, 2, 2).format(g / 1000.0)} kg"
    WeightUnit.G -> "${number(locale, 0, 0).format(g)} g"
    WeightUnit.LB_OZ -> {
        val (lb, oz) = gramsToLbOz(g)
        val ints = NumberFormat.getIntegerInstance(locale)
        "${ints.format(lb)} lb ${ints.format(oz)} oz"
    }
    }
}

/** The weight chart axis in decimal pounds. */
fun formatDecimalLb(g: Double, locale: Locale = Locale.getDefault()): String =
    "${number(locale, 0, 2).format(gramsToLb(g.finiteOrZero()))} lb"

/** Length or head circumference, 1 decimal in cm or in. */
fun formatLength(mm: Double, unit: LengthUnit, locale: Locale = Locale.getDefault()): String = when (unit) {
    LengthUnit.CM -> "${number(locale, 1, 1).format(mmToCm(mm.finiteOrZero()))} cm"
    LengthUnit.IN -> "${number(locale, 1, 1).format(mmToInches(mm.finiteOrZero()))} in"
}

private fun sign(delta: Double) = if (delta < 0) "−" else "+"

/** A change in weight with a sign, in the preferred unit: "+250 g", "−0.10 kg", "+0 lb 9 oz". */
fun formatWeightDelta(deltaG: Double, unit: WeightUnit, locale: Locale = Locale.getDefault()): String =
    sign(deltaG) + formatWeight(kotlin.math.abs(deltaG), unit, locale)

/** A change in length or head size with a sign, 1 decimal: "+1.5 cm", "−0.2 in". */
fun formatLengthDelta(deltaMm: Double, unit: LengthUnit, locale: Locale = Locale.getDefault()): String =
    sign(deltaMm) + formatLength(kotlin.math.abs(deltaMm), unit, locale)
