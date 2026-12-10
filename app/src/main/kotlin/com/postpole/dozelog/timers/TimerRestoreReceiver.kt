package com.postpole.dozelog.timers

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton

/** Re-posts the timer notifications after a reboot or an app update. */
@Singleton
class TimerRestore @Inject constructor(private val notifier: TimerNotifier) {
    /** Returns true when [action] is one this handles. Elapsed time includes the time the phone was off. */
    suspend fun onBroadcast(action: String?): Boolean {
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) return false
        notifier.refresh()
        return true
    }
}

class TimerRestoreReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val entry = TimerReceiverEntryPoint.from(context)
        val restore = entry.restore()
        val telemetry = entry.telemetry()
        val pending = goAsync()
        val action = intent.action
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            try {
                withTimeoutOrNull(BOUND_MS) { restore.onBroadcast(action) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                telemetry.recordNonFatal(e)
            } finally {
                pending.finish()
            }
        }
    }

    private companion object {
        const val BOUND_MS = 10_000L
    }
}
