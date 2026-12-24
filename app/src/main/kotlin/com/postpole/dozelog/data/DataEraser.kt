package com.postpole.dozelog.data

import com.postpole.dozelog.autobackup.AutoBackupManager
import com.postpole.dozelog.reminders.FeedReminderScheduler
import com.postpole.dozelog.timers.TimerNotifier
import javax.inject.Inject
import javax.inject.Singleton

/** Erases everything the app stores about babies. Throws, with nothing deleted, if it cannot. */
fun interface DataEraser {
    suspend fun eraseAll()
}

/**
 * Deletes the data in one transaction ([DataDeletionRepository]), then cancels what the data had scheduled:
 * running-timer notifications and feed reminder alarms. Those two run only after the delete succeeded, and
 * never throw.
 */
@Singleton
class AppDataEraser @Inject constructor(
    private val deletion: DataDeletionRepository,
    private val notifier: TimerNotifier,
    private val reminders: FeedReminderScheduler,
    private val autoBackup: AutoBackupManager,
) : DataEraser {
    override suspend fun eraseAll() {
        val babyIds = deletion.babyIds()
        deletion.deleteAll()
        // Stops the weekly job and lets go of the folder. Never throws.
        autoBackup.disable()
        reminders.cancelAll(babyIds)
        notifier.refresh()
    }
}
