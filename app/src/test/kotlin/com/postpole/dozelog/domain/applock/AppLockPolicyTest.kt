package com.postpole.dozelog.domain.applock

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppLockPolicyTest {
    private val s = 1_000L
    private val backgroundedAt = 5_000_000L

    private fun lockedAfter(awayMs: Long, enabled: Boolean = true) =
        AppLockPolicy.shouldLock(enabled, backgroundedAt, backgroundedAt + awayMs)

    @Test fun coldStartLocks() = assertTrue(AppLockPolicy.shouldLock(true, null, 123L))

    @Test fun fiftyNineSecondsStaysOpen() = assertFalse(lockedAfter(59 * s))

    @Test fun exactlyOneMinuteStaysOpen() = assertFalse(lockedAfter(60 * s))

    @Test fun sixtyOneSecondsLocks() = assertTrue(lockedAfter(61 * s))

    @Test fun tenMinutesLocks() = assertTrue(lockedAfter(10 * 60 * s))

    @Test fun aClockThatMovedBackwardsLocks() =
        assertTrue(AppLockPolicy.shouldLock(true, backgroundedAt, backgroundedAt - 1))

    @Test fun settingOffNeverLocks() {
        assertFalse(AppLockPolicy.shouldLock(false, null, 0L))
        assertFalse(lockedAfter(10 * 60 * s, enabled = false))
        assertFalse(AppLockPolicy.shouldLock(false, backgroundedAt, backgroundedAt - 1))
    }
}
