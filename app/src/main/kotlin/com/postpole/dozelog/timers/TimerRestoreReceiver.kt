package com.postpole.dozelog.timers

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import javax.inject.Inject
import javax.inject.Singleton

/** Re-posts one notification per running timer after a reboot or an app update, and cancels stale ones. */
@Singleton
class TimerRestoreHandler @Inject constructor(private val notifier: TimerNotifier) {
    suspend fun handle(action: String?) {
        if (action == Intent.ACTION_BOOT_COMPLETED || action == Intent.ACTION_MY_PACKAGE_REPLACED) notifier.refresh()
    }
}

/** `BOOT_COMPLETED` and `MY_PACKAGE_REPLACED`. Not exported: only the system sends these. */
class TimerRestoreReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        try {
            val handler = EntryPointAccessors.fromApplication(context.applicationContext, TimerReceiverEntryPoint::class.java).restoreHandler()
            val action = intent.action
            CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
                try {
                    withTimeout(TimerActionReceiver.GO_ASYNC_BOUND_MS) { handler.handle(action) }
                } catch (_: Exception) {
                    // Timeout or anything uncaught: the notifier also re-posts as soon as the app process starts.
                } finally {
                    pending?.finish()
                }
            }
        } catch (_: Exception) {
            pending?.finish()
        }
    }
}
