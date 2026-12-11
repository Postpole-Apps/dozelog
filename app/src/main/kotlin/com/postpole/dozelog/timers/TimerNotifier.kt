package com.postpole.dozelog.timers

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.postpole.dozelog.MainActivity
import com.postpole.dozelog.R
import com.postpole.dozelog.data.BabyRepository
import com.postpole.dozelog.data.TimerRepository
import com.postpole.dozelog.data.db.Baby
import com.postpole.dozelog.data.db.PumpMode
import com.postpole.dozelog.data.db.Side
import com.postpole.dozelog.domain.format.formatDuration
import com.postpole.dozelog.domain.initialOf
import com.postpole.dozelog.domain.timer.TimerEngine
import com.postpole.dozelog.domain.timer.TimerKind
import com.postpole.dozelog.domain.timer.TimerSnapshot
import com.postpole.dozelog.telemetry.CrashKey
import com.postpole.dozelog.telemetry.Telemetry
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.Duration
import javax.inject.Inject
import javax.inject.Singleton

/**
 * One ongoing, silent notification per running timer: a chronometer set to `now - elapsed`, so the system
 * counts up without any service or alarm. It never shows a baby's name; with two or more active babies the
 * title gets the baby's initial. On the lock screen only "Timer running" shows (no text, no initial, no actions).
 *
 * It re-posts on every timer write ([start] collects Room), on app foreground, on boot and after an app
 * update (see [TimerRestoreReceiver]).
 */
@Singleton
class TimerNotifier @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val timers: TimerRepository,
    private val babies: BabyRepository,
    private val telemetry: Telemetry,
    private val clock: Clock,
) {
    private val lock = Any()

    /** Re-posts whenever a timer or the set of active babies changes. Call once from the Application. */
    fun start(scope: CoroutineScope) {
        scope.launch {
            try {
                combine(timers.observeRunning(), babies.observeActive()) { running, active -> running to active }
                    .collect { (running, active) -> safely { render(running, active) } }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                report(e)
            }
        }
    }

    /**
     * Re-posts from the current database state (foreground, boot, app update). Never throws. A timer whose baby
     * was deleted or archived is closed without writing an entry, and its notification is cancelled.
     */
    suspend fun refresh() {
        try {
            val active = babies.observeActive().first()
            val activeIds = active.mapTo(HashSet()) { it.id }
            val (live, orphaned) = timers.observeRunning().first().partition { it.babyId in activeIds }
            orphaned.forEach { closeOrphan(it.id) }
            render(live, active)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            report(e)
        }
    }

    private suspend fun closeOrphan(entryId: String) {
        try {
            timers.discard(entryId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            report(e)
        }
        cancel(entryId)
    }

    /** Never throws: a blocked cancel must not crash a broadcast. */
    fun cancel(entryId: String) {
        safely { NotificationManagerCompat.from(context).cancel(notificationId(entryId)) }
    }

    /** Reports a sanitized non-fatal (class name and stack only; the message is never sent). */
    fun report(e: Throwable) {
        try {
            telemetry.recordNonFatal(e)
        } catch (_: Exception) {
            // Reporting must never be the thing that crashes.
        }
    }

    private inline fun safely(block: () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            report(e)
        }
    }

    fun render(running: List<TimerSnapshot>, activeBabies: List<Baby>) = synchronized(lock) {
        ensureChannel()
        telemetry.crashKey(CrashKey.TIMER_RUNNING, running.isNotEmpty())
        val manager = NotificationManagerCompat.from(context)
        val live = running.mapTo(HashSet()) { notificationId(it.id) }
        manager.activeNotifications
            .filter { it.notification.channelId == CHANNEL_ID && it.id !in live }
            .forEach { manager.cancel(it.id) }
        val now = clock.millis()
        running.forEach { snapshot ->
            val initial = if (activeBabies.size >= 2) {
                activeBabies.firstOrNull { it.id == snapshot.babyId }?.let { initialOf(it.name) }?.takeIf { it.isNotEmpty() }
            } else {
                null
            }
            post(manager, notificationId(snapshot.id), build(snapshot, now, initial))
        }
    }

    private fun post(manager: NotificationManagerCompat, id: Int, notification: Notification) {
        val permitted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        // Denied permission is not an error: the timer keeps running and shows on Today.
        if (permitted && manager.areNotificationsEnabled()) {
            try {
                manager.notify(id, notification)
            } catch (e: SecurityException) {
                report(e)
            }
        }
    }

    fun ensureChannel() {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(CHANNEL_ID, context.getString(R.string.channel_timers), NotificationManager.IMPORTANCE_LOW)
            .apply {
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
            }
        manager.createNotificationChannel(channel)
    }

    /** The notification for one timer. [initial] is non-null only with two or more active babies. */
    fun build(s: TimerSnapshot, now: Long, initial: String?): Notification {
        val elapsed = TimerEngine.elapsedMs(s, now)
        val paused = TimerEngine.isPaused(s)
        val typeLabel = context.getString(typeLabelRes(s.kind))
        val title = if (initial != null) context.getString(R.string.timer_card_title, typeLabel, initial) else typeLabel

        val text: String? = when {
            TimerEngine.isForgotten(s, now) -> context.getString(R.string.timer_still_running)
            paused -> context.getString(R.string.timer_paused, formatDuration(Duration.ofMillis(elapsed)))
            else -> runningText(s)
        }

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_timer)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_STOPWATCH)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion())
            .setContentIntent(contentIntent(s))
        if (paused) {
            builder.setUsesChronometer(false).setShowWhen(false)
        } else {
            builder.setUsesChronometer(true).setShowWhen(true).setWhen(now - elapsed)
        }
        actionsFor(s, paused).forEach { (action, label) -> builder.addAction(0, label, actionIntent(s.id, action)) }
        return builder.build()
    }

    private fun publicVersion(): Notification =
        NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_timer)
            .setContentTitle(context.getString(R.string.timer_running_public))
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setSilent(true)
            .build()

    private fun runningText(s: TimerSnapshot): String? = when (s.kind) {
        TimerKind.BREAST -> TimerEngine.runningSide(s)?.let { context.getString(R.string.timer_side_text, sideLabel(it)) }
        TimerKind.PUMP -> when (s.entry.pumpMode) {
            PumpMode.LEFT -> context.getString(R.string.timer_side_text, sideLabel(Side.LEFT))
            PumpMode.RIGHT -> context.getString(R.string.timer_side_text, sideLabel(Side.RIGHT))
            PumpMode.BOTH -> context.getString(R.string.side_both)
            null -> null
        }
        TimerKind.SLEEP -> null
    }

    private fun sideLabel(side: Side) =
        context.getString(if (side == Side.LEFT) R.string.side_left else R.string.side_right)

    /** The actions this timer type offers: Breastfeed three, Pump two, Sleep one. */
    private fun actionsFor(s: TimerSnapshot, paused: Boolean): List<Pair<String, String>> {
        val pauseLabel = context.getString(if (paused) R.string.timer_resume else R.string.timer_pause)
        val stop = TimerActionReceiver.ACTION_STOP to context.getString(R.string.timer_stop_save)
        return when (s.kind) {
            TimerKind.BREAST -> listOf(
                TimerActionReceiver.ACTION_SWITCH to context.getString(R.string.timer_switch_side),
                TimerActionReceiver.ACTION_TOGGLE_PAUSE to pauseLabel,
                stop,
            )
            TimerKind.PUMP -> listOf(TimerActionReceiver.ACTION_TOGGLE_PAUSE to pauseLabel, stop)
            TimerKind.SLEEP -> listOf(stop)
        }
    }

    private fun contentIntent(s: TimerSnapshot): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(MainActivity.EXTRA_TIMER_KIND, s.kind.name)
            .putExtra(MainActivity.EXTRA_TIMER_BABY_ID, s.babyId)
        return PendingIntent.getActivity(
            context, notificationId(s.id), intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    private fun actionIntent(entryId: String, action: String): PendingIntent {
        val intent = Intent(context, TimerActionReceiver::class.java)
            .setAction(action)
            .setData(Uri.Builder().scheme("dozelog-timer").authority(entryId).path(action).build())
            .putExtra(TimerActionReceiver.EXTRA_ENTRY_ID, entryId)
        return PendingIntent.getBroadcast(
            context, (entryId + action).hashCode(), intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    private fun typeLabelRes(kind: TimerKind) = when (kind) {
        TimerKind.BREAST -> R.string.entry_type_breast
        TimerKind.PUMP -> R.string.entry_type_pump
        TimerKind.SLEEP -> R.string.entry_type_sleep
    }

    companion object {
        const val CHANNEL_ID = "timers"

        /** A stable id per entry. It is never logged. */
        fun notificationId(entryId: String): Int = entryId.hashCode()
    }
}
