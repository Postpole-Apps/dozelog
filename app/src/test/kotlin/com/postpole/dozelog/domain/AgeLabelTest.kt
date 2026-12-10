package com.postpole.dozelog.domain

import com.postpole.dozelog.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class AgeLabelTest {
    private val birth = LocalDate.of(2025, 1, 1)

    private fun at(today: LocalDate) = AgeLabel.of(birth, today)

    @Test fun zeroDays() = assertEquals(AgeLabel(R.plurals.age_days, 0), at(birth))

    @Test fun thirteenDays() = assertEquals(AgeLabel(R.plurals.age_days, 13), at(birth.plusDays(13)))

    @Test fun fourteenDaysIsTwoWeeks() = assertEquals(AgeLabel(R.plurals.age_weeks, 2), at(birth.plusDays(14)))

    @Test fun twelveWeeksSixDays() = assertEquals(AgeLabel(R.plurals.age_weeks, 12), at(birth.plusDays(12 * 7 + 6)))

    @Test fun thirteenWeeksIsThreeMonths() = assertEquals(AgeLabel(R.plurals.age_months, 3), at(birth.plusWeeks(13)))

    @Test fun twentyThreeMonths() = assertEquals(AgeLabel(R.plurals.age_months, 23), at(birth.plusMonths(23)))

    @Test fun twentyFourMonthsIsTwoYears() = assertEquals(AgeLabel(R.plurals.age_years, 2), at(birth.plusMonths(24)))

    @Test fun nullBirthDateHasNoLabel() = assertNull(AgeLabel.of(null, birth))

    @Test fun thirteenWeeksNeverShowsFewerThanThreeMonths() {
        // 1 Jul to 30 Sep is 91 days but only 2 months 29 days by the calendar.
        val b = LocalDate.of(2025, 7, 1)
        assertEquals(AgeLabel(R.plurals.age_months, 3), AgeLabel.of(b, b.plusDays(91)))
    }
}
