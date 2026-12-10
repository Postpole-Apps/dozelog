package com.postpole.dozelog.domain.units

import java.util.Locale
import kotlin.math.floor
import kotlin.math.roundToLong

// Canonical storage is ml, g and mm as Double. Convert and round only for display.

const val ML_PER_US_FL_OZ = 29.5735295625
const val ML_PER_UK_FL_OZ = 28.4130625
const val G_PER_LB = 453.59237
const val G_PER_OZ = 28.349523125
const val MM_PER_INCH = 25.4
const val OZ_PER_LB = 16

/** Stepper step for the fl oz units. Typed input is accepted to a quarter (see [roundToQuarter]). */
const val FL_OZ_STEP = 0.5

/** Stepper step for ml. */
const val ML_STEP = 10.0

enum class VolumeUnit(val symbol: String, val mlPerUnit: Double, val step: Double) {
    ML("ml", 1.0, ML_STEP),
    US_FL_OZ("fl oz (US)", ML_PER_US_FL_OZ, FL_OZ_STEP),
    UK_FL_OZ("fl oz (UK)", ML_PER_UK_FL_OZ, FL_OZ_STEP),
    ;

    fun toMl(value: Double): Double = value * mlPerUnit

    fun fromMl(ml: Double): Double = ml / mlPerUnit

    companion object {
        /** US fl oz for `en-US`, ml everywhere else. UK fl oz is opt-in only. */
        fun defaultFor(locale: Locale): VolumeUnit =
            if (locale.language == "en" && locale.country == "US") US_FL_OZ else ML
    }
}

/** Rounds to the nearest 0.25, the finest typed fl oz input. 4.30 becomes 4.25. */
fun roundToQuarter(value: Double): Double = (value * 4).roundToLong() / 4.0

enum class WeightUnit { KG, G, LB_OZ }

fun gramsToLb(g: Double): Double = g / G_PER_LB

fun lbToGrams(lb: Double): Double = lb * G_PER_LB

fun gramsToOz(g: Double): Double = g / G_PER_OZ

fun ozToGrams(oz: Double): Double = oz * G_PER_OZ

/** Whole pounds and ounces, rounded to the nearest ounce; 16 oz carries to the next pound. */
fun gramsToLbOz(g: Double): Pair<Long, Long> {
    val totalOz = gramsToOz(g).roundToLong()
    return Pair(floor(totalOz / OZ_PER_LB.toDouble()).toLong(), totalOz % OZ_PER_LB)
}

enum class LengthUnit { CM, IN }

fun mmToInches(mm: Double): Double = mm / MM_PER_INCH

fun inchesToMm(inches: Double): Double = inches * MM_PER_INCH

fun mmToCm(mm: Double): Double = mm / 10.0

fun cmToMm(cm: Double): Double = cm * 10.0
