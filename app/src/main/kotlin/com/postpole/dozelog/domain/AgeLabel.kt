package com.postpole.dozelog.domain

import java.time.LocalDate
import java.time.Period
import java.time.temporal.ChronoUnit

enum class AgeUnit { DAYS, WEEKS, MONTHS, YEARS }

/** A baby's age as a count of one unit; the UI picks the matching plural string. */
data class AgeLabel(val unit: AgeUnit, val count: Int)

private const val DAYS_IN_WEEK = 7L
private const val DAYS_BEFORE_WEEKS = 14L
private const val DAYS_BEFORE_MONTHS = 13 * DAYS_IN_WEEK
private const val MONTHS_BEFORE_YEARS = 24
private const val MIN_MONTHS = 3

/**
 * Under 14 days: days. Under 13 weeks: weeks. Under 24 months: months. Otherwise years.
 * Null birth date gives no label. A birth date after [today] counts as 0 days.
 */
fun ageLabel(birthDate: LocalDate?, today: LocalDate): AgeLabel? {
    if (birthDate == null) return null
    val days = ChronoUnit.DAYS.between(birthDate, today).coerceAtLeast(0)
    if (days < DAYS_BEFORE_WEEKS) return AgeLabel(AgeUnit.DAYS, days.toInt())
    if (days < DAYS_BEFORE_MONTHS) return AgeLabel(AgeUnit.WEEKS, (days / DAYS_IN_WEEK).toInt())
    val period = Period.between(birthDate, today)
    val months = period.toTotalMonths().toInt()
    if (months < MONTHS_BEFORE_YEARS) return AgeLabel(AgeUnit.MONTHS, maxOf(months, MIN_MONTHS))
    return AgeLabel(AgeUnit.YEARS, period.years)
}
