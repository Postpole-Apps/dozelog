package com.postpole.dozelog.timers

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.postpole.dozelog.data.TimerRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton

/** What a notification button does. Kept apart from the receiver so it runs the same in a unit test. */
@Singleton
class TimerActions @Inject constructor(
    private val timers: TimerRepository,
    private val notifier: TimerNotifier,
) {
    /**
     * Switch side, Pause, Resume or Stop & save for [entryId]. A timer that is gone (deleted elsewhere)
     * is a no-op that cancels its notification. Stop & save of a pump saves without volumes.
     */
    suspend fun handle(action: String?, entryId: String?) {
        if (entryId == null) return
        if (timers.get(entryId) == null) {
            notifier.cancel(entryId)
            return
        }
        when (action) {
            TimerIntents.ACTION_SWITCH_SIDE -> timers.switchSide(entryId)
            TimerIntents.ACTION_PAUSE -> timers.pause(entryId)
            TimerIntents.ACTION_RESUME -> timers.resume(entryId)
            TimerIntents.ACTION_STOP_SAVE -> timers.stop(entryId)
        }
        notifier.refresh()
    }
}

/** Receives the notification buttons. Not exported; each press is bound to 10 s of `goAsync()` work. */
class TimerActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val entry = TimerReceiverEntryPoint.from(context)
        val actions = entry.actions()
        val telemetry = entry.telemetry()
        val pending = goAsync()
        val action = intent.action
        val entryId = intent.getStringExtra(TimerIntents.EXTRA_ENTRY_ID)
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            try {
                withTimeoutOrNull(BOUND_MS) { actions.handle(action, entryId) }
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
