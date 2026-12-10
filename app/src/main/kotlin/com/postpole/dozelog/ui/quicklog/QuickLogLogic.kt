package com.postpole.dozelog.ui.quicklog

import com.postpole.dozelog.domain.units.LengthUnit
import com.postpole.dozelog.domain.units.VolumeUnit
import com.postpole.dozelog.domain.units.WeightUnit
import com.postpole.dozelog.domain.units.cmToMm
import com.postpole.dozelog.domain.units.inchesToMm
import com.postpole.dozelog.domain.units.lbToGrams
import com.postpole.dozelog.domain.units.ozToGrams
import com.postpole.dozelog.domain.units.roundToQuarter
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

// Pure rules of the quick-log sheets, so they are tested without a screen.

/** Amount stepper and keypad rules for a bottle. Amounts are ml (Double) everywhere but the display. */
object BottleAmounts {
    const val DEFAULT_ML = 120.0
    const val DEFAULT_FL_OZ = 4.0
    const val ML_STEP = 10.0
    const val FL_OZ_STEP = 0.5
    const val ML_MAX = 999
    const val FL_OZ_MAX = 33.75

    /** The unit's own stepper step: 10 ml, or 0.5 fl oz (US and UK). */
    fun step(unit: VolumeUnit): Double = if (unit == VolumeUnit.ML) ML_STEP else FL_OZ_STEP

    /** This baby's last bottle amount, else 120 ml / 4 fl oz. */
    fun default(unit: VolumeUnit, lastMl: Double?): Double =
        lastMl?.takeIf { it > 0 } ?: if (unit == VolumeUnit.ML) DEFAULT_ML else unit.toMl(DEFAULT_FL_OZ)

    /** One stepper tap ([direction] is +1 or -1). The amount never goes below 0. */
    fun stepped(currentMl: Double, unit: VolumeUnit, direction: Int): Double {
        val next = (unit.fromMl(currentMl) + direction * step(unit)).coerceAtLeast(0.0)
        return unit.toMl(next)
    }

    /** Save needs an amount above 0. */
    fun canSave(ml: Double): Boolean = ml > 0.0

    /**
     * What the keypad accepts, as ml, or null when it is not valid. ml takes whole numbers 1 to 999.
     * fl oz takes a decimal, rounded to the nearest 0.25, from 0.25 to 33.75.
     */
    fun parseTyped(text: String, unit: VolumeUnit): Double? {
        val clean = text.trim().replace(',', '.')
        if (unit == VolumeUnit.ML) {
            if (clean.isEmpty() || !clean.all { it.isDigit() }) return null
            val value = clean.toIntOrNull() ?: return null
            return if (value in 1..ML_MAX) value.toDouble() else null
        }
        val rounded = roundToQuarter(clean.toDoubleOrNull() ?: return null)
        return if (rounded in 0.25..FL_OZ_MAX) unit.toMl(rounded) else null
    }
}

/** "Started earlier?" choices. The default is now. */
class TimeChoice(val minusMinutes: Int = 0, val customMinuteOfDay: Int? = null) {
    /** The entry's start, for a save at [now]. */
    fun resolve(now: Instant, zone: ZoneId): Instant {
        customMinuteOfDay?.let { return customStart(now, zone, it / MINUTES_PER_HOUR, it % MINUTES_PER_HOUR) }
        return now.minusSeconds(minusMinutes * SECONDS_PER_MINUTE)
    }

    companion object {
        const val MINUTES_PER_HOUR = 60
        private const val SECONDS_PER_MINUTE = 60L
        val MINUS_STEPS = listOf(5, 10, 15)

        /** [hour]:[minute] today in [zone], or yesterday when that is still ahead of [now]. */
        fun customStart(now: Instant, zone: ZoneId, hour: Int, minute: Int): Instant {
            var candidate = now.atZone(zone).toLocalDate().atTime(hour, minute).atZone(zone)
            if (candidate.toInstant().isAfter(now)) candidate = candidate.minusDays(1)
            return candidate.toInstant()
        }
    }
}

/** Typed growth values to canonical g and mm. Blank means "not entered" and gives null. */
object GrowthMath {
    private const val MAX_KG = 50.0
    private const val MAX_LB = 110.0
    private const val MAX_OZ = 15.9
    private const val MAX_CM = 200.0

    private fun number(text: String): Double? = text.trim().replace(',', '.').toDoubleOrNull()

    /** True when [text] is not blank but is not a usable number either. */
    fun invalid(value: Double?, text: String): Boolean = text.isNotBlank() && value == null

    fun weightGrams(unit: WeightUnit, kg: String, lb: String, oz: String): Double? {
        if (unit == WeightUnit.LB_OZ) {
            val pounds = if (lb.isBlank()) 0.0 else number(lb)
            val ounces = if (oz.isBlank()) 0.0 else number(oz)
            if (pounds == null || ounces == null || (lb.isBlank() && oz.isBlank())) return null
            if (pounds !in 0.0..MAX_LB || ounces !in 0.0..MAX_OZ) return null
            val grams = lbToGrams(pounds) + ozToGrams(ounces)
            return grams.takeIf { it > 0 }
        }
        val value = number(kg)?.takeIf { it > 0 && it <= MAX_KG } ?: return null
        return value * 1000.0
    }

    fun lengthMm(unit: LengthUnit, text: String, maxCm: Double = MAX_CM): Double? {
        val value = number(text)?.takeIf { it > 0 } ?: return null
        val mm = if (unit == LengthUnit.IN) inchesToMm(value) else cmToMm(value)
        return mm.takeIf { it <= cmToMm(maxCm) }
    }

    /** A growth date can be today or earlier. */
    fun isSelectable(date: LocalDate, today: LocalDate): Boolean = !date.isAfter(today)
}
