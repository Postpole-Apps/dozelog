package com.postpole.dozelog.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class AgeLabelTest {
    private val today = LocalDate.of(2026, 6, 15)

    private fun daysOld(days: Long) = ageLabel(today.minusDays(days), today)

    @Test fun zeroDays() = assertEquals(AgeLabel(AgeUnit.DAYS, 0), daysOld(0))

    @Test fun thirteenDays() = assertEquals(AgeLabel(AgeUnit.DAYS, 13), daysOld(13))

    @Test fun fourteenDaysIsTwoWeeks() = assertEquals(AgeLabel(AgeUnit.WEEKS, 2), daysOld(14))

    @Test fun twelveWeeksSixDays() = assertEquals(AgeLabel(AgeUnit.WEEKS, 12), daysOld(12 * 7 + 6))

    @Test fun thirteenWeeksIsThreeMonths() = assertEquals(AgeLabel(AgeUnit.MONTHS, 3), daysOld(13 * 7))

    @Test fun twentyThreeMonths() = assertEquals(AgeLabel(AgeUnit.MONTHS, 23), ageLabel(today.minusMonths(23), today))

    @Test fun twentyFourMonthsIsTwoYears() = assertEquals(AgeLabel(AgeUnit.YEARS, 2), ageLabel(today.minusMonths(24), today))

    @Test fun nullBirthDateHasNoLabel() = assertNull(ageLabel(null, today))

    @Test fun birthDateTodayIsZeroDays() = assertEquals(AgeLabel(AgeUnit.DAYS, 0), ageLabel(today, today))

    @Test fun thirteenWeeksIsThreeMonthsEvenWhenCalendarMonthsAreLonger() {
        // 91 days before 15 June is 16 March: two calendar months and 30 days.
        assertEquals(AgeLabel(AgeUnit.MONTHS, 3), ageLabel(LocalDate.of(2026, 3, 16), today))
    }
}
