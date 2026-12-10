package com.postpole.dozelog.domain.units

import java.util.Locale

/** The three display units. Storage stays canonical (ml, g, mm). */
data class UnitPrefs(val volume: VolumeUnit, val weight: WeightUnit, val length: LengthUnit) {
    companion object {
        /** Country US gets US fl oz, lb oz and in. Everything else gets ml, kg and cm. UK fl oz is never prefilled. */
        fun forLocale(locale: Locale): UnitPrefs =
            if (locale.country == "US") {
                UnitPrefs(VolumeUnit.US_FL_OZ, WeightUnit.LB_OZ, LengthUnit.IN)
            } else {
                UnitPrefs(VolumeUnit.ML, WeightUnit.KG, LengthUnit.CM)
            }
    }
}
