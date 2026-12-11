package com.postpole.dozelog.timers

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Re-posts one notification per running timer after a reboot or an app update, and cancels stale ones.
 * Timers whose baby is deleted or archived are closed without an entry. It never throws.
 */
@Singleton
class TimerRestoreHandler @Inject constructor(private val notifier: TimerNotifier) {
    suspend fun handle(action: String?) {
        if (action == Intent.ACTION_BOOT_COMPLETED || action == Intent.ACTION_MY_PACKAGE_REPLACED) notifier.refresh()
    }
}

/** `BOOT_COMPLETED` and `MY_PACKAGE_REPLACED`. Not exported: only the system sends these. */
class TimerRestoreReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        runGuarded(context) { it.restoreHandler().handle(action) }
    }
}
