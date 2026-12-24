package com.postpole.dozelog.domain.history

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EntryEditValidationTest {
    private val now = 1_800_000_000_000L
    private val hour = 3_600_000L
    private val start = now - 10 * hour

    private fun check(end: Long, startAt: Long = start, left: Double? = null, right: Double? = null) =
        EntryEditValidation.validate(startAt, end, now, left, right)

    @Test fun aNormalEditPasses() = assertNull(check(start + hour))

    @Test fun equalTimesAreRefused() = assertEquals(EntryEditError.END_NOT_AFTER_START, check(start))

    @Test fun endBeforeStartIsRefused() = assertEquals(EntryEditError.END_NOT_AFTER_START, check(start - 1))

    @Test fun exactlyTwentyFourHoursPasses() =
        assertNull(EntryEditValidation.validate(now - 30 * hour, now - 6 * hour, now))

    @Test fun overTwentyFourHoursIsRefused() =
        assertEquals(EntryEditError.TOO_LONG, EntryEditValidation.validate(now - 30 * hour, now - 6 * hour + 1, now))

    @Test fun aStartInTheFutureIsRefused() =
        assertEquals(EntryEditError.START_IN_FUTURE, check(end = now + 2 * hour, startAt = now + hour))

    @Test fun aStartAtExactlyNowPasses() = assertNull(check(end = now + hour, startAt = now))

    @Test fun zeroPumpAmountsPass() = assertNull(check(start + hour, left = 0.0, right = 0.0))

    @Test fun negativePumpAmountsAreRefused() {
        assertEquals(EntryEditError.NEGATIVE_AMOUNT, check(start + hour, left = -0.1))
        assertEquals(EntryEditError.NEGATIVE_AMOUNT, check(start + hour, right = -30.0))
    }

    @Test fun nanAndInfinitePumpAmountsAreRefused() {
        assertEquals(EntryEditError.NEGATIVE_AMOUNT, check(start + hour, left = Double.NaN))
        assertEquals(EntryEditError.NEGATIVE_AMOUNT, check(start + hour, right = Double.POSITIVE_INFINITY))
    }
}
