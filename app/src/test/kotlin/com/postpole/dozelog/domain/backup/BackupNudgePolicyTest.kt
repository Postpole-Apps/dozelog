package com.postpole.dozelog.domain.backup

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.TimeUnit

class BackupNudgePolicyTest {
    private val now = 1_800_000_000_000L
    private val installedLongAgo = now - days(100)

    private fun days(n: Long) = TimeUnit.DAYS.toMillis(n)

    private fun show(
        entries: Int = 20,
        installedAt: Long = installedLongAgo,
        lastBackup: Long? = null,
        dismissed: Long? = null,
    ) = BackupNudgePolicy.shouldShow(entries, installedAt, lastBackup, dismissed, now)

    @Test fun belowTwentyEntriesNeverShows() {
        assertFalse(show(entries = 0))
        assertFalse(show(entries = 19))
    }

    @Test fun exactlyTwentyEntriesShows() = assertTrue(show(entries = 20))

    @Test fun manyEntriesShow() = assertTrue(show(entries = 5_000))

    @Test fun backupNeverMadeShows() = assertTrue(show(lastBackup = null))

    @Test fun backup29DaysAgoHidesTheCard() = assertFalse(show(lastBackup = now - days(29)))

    @Test fun backup31DaysAgoShowsTheCard() = assertTrue(show(lastBackup = now - days(31)))

    @Test fun backupExactly30DaysAgoShowsTheCard() = assertTrue(show(lastBackup = now - days(30)))

    @Test fun dismissed13DaysAgoHidesTheCard() = assertFalse(show(dismissed = now - days(13)))

    @Test fun dismissed15DaysAgoShowsTheCard() = assertTrue(show(dismissed = now - days(15)))

    @Test fun dismissedExactly14DaysAgoShowsTheCard() = assertTrue(show(dismissed = now - days(14)))

    @Test fun firstThreeDaysAfterInstallNeverShow() {
        assertFalse(show(installedAt = now))
        assertFalse(show(installedAt = now - days(2)))
        assertFalse(show(installedAt = now - days(3) + 1))
    }

    @Test fun fromThreeDaysAfterInstallItShows() {
        assertTrue(show(installedAt = now - days(3)))
        assertTrue(show(installedAt = now - days(4)))
    }

    @Test fun clockMovedBackwardsPastInstallHidesTheCard() = assertFalse(show(installedAt = now + days(5)))

    @Test fun clockMovedBackwardsPastLastBackupHidesTheCard() = assertFalse(show(lastBackup = now + days(1)))

    @Test fun clockMovedBackwardsPastDismissalHidesTheCard() = assertFalse(show(dismissed = now + days(1)))

    @Test fun oldBackupAndOldDismissalTogetherShow() {
        assertTrue(show(lastBackup = now - days(60), dismissed = now - days(30)))
    }

    @Test fun recentDismissalWinsOverOldBackup() {
        assertFalse(show(lastBackup = now - days(60), dismissed = now - days(1)))
    }
}
