package com.postpole.dozelog.domain.quicklog

import com.postpole.dozelog.domain.units.VolumeUnit
import com.postpole.dozelog.domain.units.roundToQuarter

/** The bottle amount rules. The amount is canonical ml; the stepper and the keypad work in the display unit. */
object BottleAmounts {
    const val DEFAULT_ML = 120.0
    const val DEFAULT_FL_OZ = 4.0
    const val MAX_ML = 999
    const val MAX_FL_OZ = 33.75

    /** This baby's last bottle, else 120 ml / 4 fl oz. */
    fun defaultMl(unit: VolumeUnit, lastMl: Double?): Double =
        lastMl ?: if (unit == VolumeUnit.ML) DEFAULT_ML else unit.toMl(DEFAULT_FL_OZ)

    /** One stepper press: [direction] is +1 or -1, in the unit's step (10 ml, 0.5 fl oz). Never below 0. */
    fun step(ml: Double, unit: VolumeUnit, direction: Int): Double {
        val next = (unit.fromMl(ml) + direction * unit.step).coerceAtLeast(0.0)
        return unit.toMl(next)
    }

    /** Parses what was typed. ml takes whole numbers to 999; fl oz takes decimals to 33.75, rounded to 0.25. Null if invalid. */
    fun parseTyped(text: String, unit: VolumeUnit): Double? {
        val clean = text.trim().replace(',', '.')
        if (clean.isEmpty()) return null
        return if (unit == VolumeUnit.ML) {
            clean.toIntOrNull()?.takeIf { it in 0..MAX_ML }?.let { unit.toMl(it.toDouble()) }
        } else {
            clean.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 }
                ?.let(::roundToQuarter)?.takeIf { it <= MAX_FL_OZ }?.let(unit::toMl)
        }
    }

    const val MAX_CHIPS = 3

    /**
     * The chips: up to [MAX_CHIPS] distinct amounts from [newestFirst] (ml), newest first. Two amounts are the
     * same when they show the same in [unit] (two decimals, as the stepper shows them). Non-positive and
     * non-finite values are skipped. Each chip keeps its canonical ml.
     */
    fun recentChips(newestFirst: List<Double>, unit: VolumeUnit): List<Double> {
        val seen = HashSet<Long>()
        val out = ArrayList<Double>(MAX_CHIPS)
        for (ml in newestFirst) {
            if (out.size == MAX_CHIPS) break
            if (!ml.isFinite() || ml <= 0.0) continue
            if (seen.add(Math.round(unit.fromMl(ml) * 100))) out += ml
        }
        return out
    }

    fun canSave(ml: Double): Boolean = ml > 0.0
}
