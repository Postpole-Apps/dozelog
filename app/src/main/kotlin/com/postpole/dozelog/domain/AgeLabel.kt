package com.postpole.dozelog.domain

import androidx.annotation.PluralsRes
import com.postpole.dozelog.R
import java.time.LocalDate
import java.time.Period
import java.time.temporal.ChronoUnit

/** A baby's age as a plurals resource and the count to put in it. */
data class AgeLabel(@param:PluralsRes val plural: Int, val count: Int) {
    companion object {
        private const val DAYS_LIMIT = 14L
        private const val WEEKS_LIMIT = 13L * 7
        private const val MONTHS_LIMIT = 24L
        private const val MIN_MONTHS = 3L

        /**
         * Under 14 days: days. Under 13 weeks: weeks. Under 24 months: months. Otherwise years.
         * A null birth date has no label. A birth date after [today] counts as 0 days.
         */
        fun of(birthDate: LocalDate?, today: LocalDate): AgeLabel? {
            if (birthDate == null) return null
            val days = ChronoUnit.DAYS.between(birthDate, today).coerceAtLeast(0)
            if (days < DAYS_LIMIT) return AgeLabel(R.plurals.age_days, days.toInt())
            if (days < WEEKS_LIMIT) return AgeLabel(R.plurals.age_weeks, (days / 7).toInt())
            // 13 weeks can fall a day short of 3 calendar months, so never show fewer.
            val months = Period.between(birthDate, today).toTotalMonths().coerceAtLeast(MIN_MONTHS)
            if (months < MONTHS_LIMIT) return AgeLabel(R.plurals.age_months, months.toInt())
            return AgeLabel(R.plurals.age_years, (months / 12).toInt())
        }
    }
}
