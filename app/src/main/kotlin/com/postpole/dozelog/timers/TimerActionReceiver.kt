package com.postpole.dozelog.timers

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.postpole.dozelog.data.TimerRepository
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import javax.inject.Inject
import javax.inject.Singleton

/**
 * What a notification button does. Kept apart from the receiver so it runs without Android's broadcast
 * machinery. An entry that was deleted elsewhere, already stopped, or whose baby is deleted or archived is a
 * no-op that writes nothing and clears its notification. It never throws.
 */
@Singleton
class TimerActionHandler @Inject constructor(
    private val timers: TimerRepository,
    private val notifier: TimerNotifier,
) {
    suspend fun handle(action: String?, entryId: String?) {
        try {
            handleUnsafe(action, entryId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            notifier.report(e)
        }
    }

    private suspend fun handleUnsafe(action: String?, entryId: String?) {
        if (entryId == null) return
        val snapshot = timers.snapshot(entryId)
        if (snapshot == null) {
            // A stale or double-tapped action: nothing runs any more, so nothing is written.
            notifier.cancel(entryId)
            return
        }
        if (notifier.closeIfOrphaned(snapshot)) return
        when (action) {
            TimerActionReceiver.ACTION_SWITCH -> timers.switchSide(entryId)
            TimerActionReceiver.ACTION_TOGGLE_PAUSE -> timers.togglePause(entryId)
            // A pump saved from the notification has no volumes; they can be added later in History.
            TimerActionReceiver.ACTION_STOP -> {
                timers.stop(entryId)
                notifier.cancel(entryId)
            }
            else -> return
        }
        notifier.refresh()
    }
}

/**
 * What the receivers need from Hilt. `BroadcastReceiver.onReceive` is abstract, so Kotlin cannot call the
 * `super.onReceive` that `@AndroidEntryPoint` requires; an entry point on the application component does the same job.
 */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface TimerReceiverEntryPoint {
    fun actionHandler(): TimerActionHandler

    fun restoreHandler(): TimerRestoreHandler

    fun notifier(): TimerNotifier
}

/** Notification buttons: Switch side, Pause/Resume and Stop & save. Not exported; the intents are explicit and immutable. */
class TimerActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        val entryId = intent.getStringExtra(EXTRA_ENTRY_ID)
        runGuarded(context) { it.actionHandler().handle(action, entryId) }
    }

    companion object {
        const val ACTION_SWITCH = "com.postpole.dozelog.timer.SWITCH_SIDE"
        const val ACTION_TOGGLE_PAUSE = "com.postpole.dozelog.timer.TOGGLE_PAUSE"
        const val ACTION_STOP = "com.postpole.dozelog.timer.STOP_SAVE"
        const val EXTRA_ENTRY_ID = "entry_id"
        const val GO_ASYNC_BOUND_MS = 10_000L
    }
}

/**
 * Runs [block] off the main thread inside `goAsync`, bounded in time. Nothing escapes: a failure is reported
 * as a sanitized non-fatal (when telemetry can be reached) and `finish()` always runs.
 */
internal fun BroadcastReceiver.runGuarded(context: Context, block: suspend (TimerReceiverEntryPoint) -> Unit) {
    val entry = try {
        EntryPointAccessors.fromApplication(context.applicationContext, TimerReceiverEntryPoint::class.java)
    } catch (_: Exception) {
        return
    }
    val pending = try {
        goAsync()
    } catch (_: Exception) {
        null
    }
    CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
        try {
            withTimeout(TimerActionReceiver.GO_ASYNC_BOUND_MS) { block(entry) }
        } catch (_: TimeoutCancellationException) {
            // The broadcast must finish inside its window; the next timer write re-posts the notification.
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            reportQuietly(entry, e)
        } finally {
            try {
                pending?.finish()
            } catch (_: Exception) {
                // Already finished.
            }
        }
    }
}

private fun reportQuietly(entry: TimerReceiverEntryPoint, t: Throwable) {
    try {
        entry.notifier().report(t)
    } catch (_: Exception) {
        // Nothing left to do.
    }
}
