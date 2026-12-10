package com.postpole.dozelog.domain.quicklog

import com.postpole.dozelog.domain.units.LengthUnit
import com.postpole.dozelog.domain.units.cmToMm
import com.postpole.dozelog.domain.units.inchesToMm
import com.postpole.dozelog.domain.units.lbToGrams
import com.postpole.dozelog.domain.units.ozToGrams
import java.time.LocalDate
import kotlin.math.roundToLong

/** Parsing and validation of the Growth sheet. Each function returns canonical g or mm, or null when empty or invalid. */
object GrowthInput {
    private const val MAX_KG = 40.0
    private const val MAX_LB = 90.0
    private const val MAX_OZ = 15.9
    private const val MAX_CM = 150.0
    private const val MAX_INCHES = 60.0

    private fun number(text: String): Double? =
        text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 }

    private fun round(value: Double, decimals: Int): Double {
        var scale = 1.0
        repeat(decimals) { scale *= 10 }
        return (value * scale).roundToLong() / scale
    }

    /** kg with 2 decimals to grams. */
    fun weightGramsFromKg(text: String): Double? =
        number(text)?.takeIf { it <= MAX_KG }?.let { round(it, 2) * 1000.0 }

    /** Pounds and ounces (oz 0 to 15.9, one decimal) to grams. A blank oz counts as 0; both blank is empty. */
    fun weightGramsFromLbOz(lbText: String, ozText: String): Double? {
        if (lbText.isBlank() && ozText.isBlank()) return null
        val lb = if (lbText.isBlank()) 0.0 else lbText.trim().toIntOrNull()?.takeIf { it in 0..MAX_LB.toInt() }?.toDouble() ?: return null
        val oz = if (ozText.isBlank()) 0.0 else ozText.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it in 0.0..MAX_OZ } ?: return null
        val grams = lbToGrams(lb) + ozToGrams(round(oz, 1))
        return grams.takeIf { it > 0 }
    }

    /** Length or head circumference, 1 decimal in cm or in, to mm. */
    fun lengthMm(text: String, unit: LengthUnit): Double? = when (unit) {
        LengthUnit.CM -> number(text)?.takeIf { it <= MAX_CM }?.let { cmToMm(round(it, 1)) }
        LengthUnit.IN -> number(text)?.takeIf { it <= MAX_INCHES }?.let { inchesToMm(round(it, 1)) }
    }

    /** Save needs at least one valid measure. */
    fun canSave(weightG: Double?, lengthMm: Double?, headMm: Double?): Boolean =
        weightG != null || lengthMm != null || headMm != null

    /** A growth date can be today or earlier. [utcMillis] is the date picker's UTC-midnight value. */
    fun isSelectableDate(utcMillis: Long, today: LocalDate): Boolean =
        java.time.Instant.ofEpochMilli(utcMillis).atZone(java.time.ZoneOffset.UTC).toLocalDate() <= today
}
