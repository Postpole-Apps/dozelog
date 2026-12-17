package com.postpole.dozelog.domain.backup

import java.util.concurrent.TimeUnit

/**
 * Whether Today shows the "save a backup file" card. Pure: every input is a parameter, including the clock.
 *
 * The card shows only when all of these hold:
 * - at least [MIN_ENTRIES] non-deleted entries exist;
 * - the app was installed at least [INSTALL_GRACE_DAYS] days ago;
 * - no backup (or restore) in the last [BACKUP_WINDOW_DAYS] days, or none ever;
 * - the card was not dismissed in the last [DISMISS_WINDOW_DAYS] days.
 *
 * A timestamp in the future means the clock moved backwards. Then the time since it is negative, which counts as
 * "recent", so the card stays hidden rather than nagging on an unreliable clock.
 */
object BackupNudgePolicy {
    const val MIN_ENTRIES = 20
    const val INSTALL_GRACE_DAYS = 3L
    const val BACKUP_WINDOW_DAYS = 30L
    const val DISMISS_WINDOW_DAYS = 14L

    fun shouldShow(
        entryCount: Int,
        installedAtMs: Long,
        lastBackupAtMs: Long?,
        lastDismissedAtMs: Long?,
        nowMs: Long,
    ): Boolean {
        if (entryCount < MIN_ENTRIES) return false
        if (nowMs - installedAtMs < days(INSTALL_GRACE_DAYS)) return false
        if (lastBackupAtMs != null && nowMs - lastBackupAtMs < days(BACKUP_WINDOW_DAYS)) return false
        if (lastDismissedAtMs != null && nowMs - lastDismissedAtMs < days(DISMISS_WINDOW_DAYS)) return false
        return true
    }

    private fun days(n: Long) = TimeUnit.DAYS.toMillis(n)
}
