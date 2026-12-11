package com.postpole.dozelog.timers

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.postpole.dozelog.data.BabyRepository
import com.postpole.dozelog.data.TimerRepository
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import javax.inject.Inject
import javax.inject.Singleton

/**
 * What a notification button does. Kept apart from the receiver so it runs without Android's broadcast
 * machinery. An entry that was deleted elsewhere is a no-op that also clears its notification.
 */
@Singleton
class TimerActionHandler @Inject constructor(
    private val timers: TimerRepository,
    private val notifier: TimerNotifier,
    private val babies: BabyRepository,
) {
    /** Never throws (except cancellation): a failure is reported as a sanitized non-fatal and the broadcast ends cleanly. */
    suspend fun handle(action: String?, entryId: String?) {
        try {
            run(action, entryId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            notifier.report(e)
        }
    }

    private suspend fun run(action: String?, entryId: String?) {
        if (entryId == null) return
        val snapshot = timers.snapshot(entryId)
        if (snapshot == null) {
            notifier.cancel(entryId)
            return
        }
        if (action !in HANDLED_ACTIONS) return
        if (babies.observeActive().first().none { it.id == snapshot.babyId }) {
            // Deleted or archived baby: close the timer without an entry.
            timers.discard(entryId)
            notifier.cancel(entryId)
            return
        }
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

    private companion object {
        val HANDLED_ACTIONS = setOf(
            TimerActionReceiver.ACTION_SWITCH,
            TimerActionReceiver.ACTION_TOGGLE_PAUSE,
            TimerActionReceiver.ACTION_STOP,
        )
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
}

/** Notification buttons: Switch side, Pause/Resume and Stop & save. Not exported; the intents are explicit and immutable. */
class TimerActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        try {
            val handler = EntryPointAccessors.fromApplication(context.applicationContext, TimerReceiverEntryPoint::class.java).actionHandler()
            val action = intent.action
            val entryId = intent.getStringExtra(EXTRA_ENTRY_ID)
            CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
                try {
                    withTimeout(GO_ASYNC_BOUND_MS) { handler.handle(action, entryId) }
                } catch (_: Exception) {
                    // Timeout or anything the handler did not catch: end cleanly; the next timer write re-posts.
                } finally {
                    pending?.finish()
                }
            }
        } catch (_: Exception) {
            pending?.finish()
        }
    }

    companion object {
        const val ACTION_SWITCH = "com.postpole.dozelog.timer.SWITCH_SIDE"
        const val ACTION_TOGGLE_PAUSE = "com.postpole.dozelog.timer.TOGGLE_PAUSE"
        const val ACTION_STOP = "com.postpole.dozelog.timer.STOP_SAVE"
        const val EXTRA_ENTRY_ID = "entry_id"
        const val GO_ASYNC_BOUND_MS = 10_000L
    }
}
