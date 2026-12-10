package com.postpole.dozelog.timers

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.postpole.dozelog.MainActivity
import com.postpole.dozelog.R
import com.postpole.dozelog.data.BabyRepository
import com.postpole.dozelog.data.TimerRepository
import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.data.db.PumpMode
import com.postpole.dozelog.data.db.Side
import com.postpole.dozelog.domain.format.formatDuration
import com.postpole.dozelog.domain.initialOf
import com.postpole.dozelog.domain.timer.RunningTimer
import com.postpole.dozelog.domain.timer.TimerEngine
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.Duration
import java.util.Objects
import javax.inject.Inject
import javax.inject.Singleton

/** The row the notification and the timer screen route need to find a timer again. */
object TimerIntents {
    const val ACTION_SWITCH_SIDE = "com.postpole.dozelog.timer.SWITCH_SIDE"
    const val ACTION_PAUSE = "com.postpole.dozelog.timer.PAUSE"
    const val ACTION_RESUME = "com.postpole.dozelog.timer.RESUME"
    const val ACTION_STOP_SAVE = "com.postpole.dozelog.timer.STOP_SAVE"
    const val EXTRA_ENTRY_ID = "timer_entry_id"
    const val EXTRA_TIMER_TYPE = "timer_type"
    const val EXTRA_BABY_ID = "timer_baby_id"
}

/**
 * One ongoing notification per running timer. No foreground service, no alarm, no WorkManager: the
 * chronometer is drawn by the system from `when = now - elapsed`, and the notification is re-posted on
 * every timer write, on app foreground, after a reboot and after an app update.
 *
 * The text is the type and the side or state, never the baby's name; with two or more active babies the
 * baby's initial is appended. The lock screen shows only "Timer running".
 */
@Singleton
class TimerNotifier @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val timers: TimerRepository,
    private val babies: BabyRepository,
    private val clock: Clock,
) {
    private val manager: NotificationManager get() = context.getSystemService(NotificationManager::class.java)

    fun ensureChannel() {
        val channel = NotificationChannel(CHANNEL_ID, context.getString(R.string.channel_timers), NotificationManager.IMPORTANCE_LOW).apply {
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    /** Re-posts one notification per running timer and cancels any that no longer has one. */
    suspend fun refresh() {
        render(timers.runningNow(), babies.observeActive().first().map { it.id to it.name })
    }

    /** Keeps the notifications in step with every timer write for as long as [scope] lives. */
    fun start(scope: CoroutineScope) {
        scope.launch {
            combine(timers.observeAll(), babies.observeActive()) { running, active ->
                running to active.map { it.id to it.name }
            }.collect { (running, active) -> render(running, active) }
        }
    }

    private fun render(running: List<RunningTimer>, babyNames: List<Pair<String, String>>) {
        ensureChannel()
        val live = running.map { notificationId(it.entry.id) }.toSet()
        manager.activeNotifications.filter { it.tag == TAG && it.id !in live }.forEach { manager.cancel(TAG, it.id) }
        val names = babyNames.toMap()
        val now = clock.millis()
        running.forEach { timer ->
            val initial = if (babyNames.size >= 2) names[timer.entry.babyId]?.let(::initialOf)?.takeIf { it.isNotEmpty() } else null
            manager.notify(TAG, notificationId(timer.entry.id), build(timer, initial, now))
        }
    }

    fun cancel(entryId: String) = manager.cancel(TAG, notificationId(entryId))

    /** [initial] is the baby's initial, passed only when two or more babies are active. */
    fun build(timer: RunningTimer, initial: String?, now: Long): Notification {
        val entry = timer.entry
        val snapshot = TimerEngine.snapshot(timer, now)
        val type = context.getString(typeLabel(entry.type))
        val title = if (initial != null) context.getString(R.string.timer_card_title, type, initial) else type
        val text: String? = when {
            snapshot.hint -> context.getString(R.string.timer_still_running)
            snapshot.paused -> context.getString(R.string.timer_paused, formatDuration(Duration.ofMillis(snapshot.elapsedMs)))
            entry.type == EntryType.BREAST -> snapshot.openSide?.let { context.getString(R.string.timer_side_text, sideLabel(it)) }
            entry.type == EntryType.PUMP -> entry.pumpMode?.let { context.getString(pumpModeLabel(it)) }
            else -> null
        }
        val public = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_timer)
            .setContentTitle(context.getString(R.string.timer_running_public))
            .build()
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_timer)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_STOPWATCH)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(public)
            .setContentIntent(openIntent(timer))
        if (snapshot.paused) {
            builder.setUsesChronometer(false).setShowWhen(false)
        } else {
            builder.setUsesChronometer(true).setShowWhen(true).setWhen(now - snapshot.elapsedMs)
        }
        actionsFor(timer, snapshot.paused).forEach { (label, action) ->
            builder.addAction(0, context.getString(label), actionIntent(entry.id, action))
        }
        return builder.build()
    }

    private fun actionsFor(timer: RunningTimer, paused: Boolean): List<Pair<Int, String>> {
        val pause = if (paused) R.string.timer_resume to TimerIntents.ACTION_RESUME else R.string.timer_pause to TimerIntents.ACTION_PAUSE
        val stop = R.string.timer_stop_save to TimerIntents.ACTION_STOP_SAVE
        return when (timer.entry.type) {
            EntryType.BREAST -> listOf(R.string.timer_switch_side to TimerIntents.ACTION_SWITCH_SIDE, pause, stop)
            EntryType.PUMP -> listOf(pause, stop)
            else -> listOf(stop)
        }
    }

    private fun actionIntent(entryId: String, action: String): PendingIntent {
        val intent = Intent(context, TimerActionReceiver::class.java).setAction(action).putExtra(TimerIntents.EXTRA_ENTRY_ID, entryId)
        return PendingIntent.getBroadcast(
            context, Objects.hash(entryId, action), intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    private fun openIntent(timer: RunningTimer): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .setAction(ACTION_OPEN)
            .putExtra(TimerIntents.EXTRA_TIMER_TYPE, timer.entry.type.name)
            .putExtra(TimerIntents.EXTRA_BABY_ID, timer.entry.babyId)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return PendingIntent.getActivity(
            context, Objects.hash(timer.entry.id, ACTION_OPEN), intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    private fun sideLabel(side: Side): String = context.getString(if (side == Side.LEFT) R.string.side_left else R.string.side_right)

    companion object {
        const val CHANNEL_ID = "timers"
        const val TAG = "timer"
        const val ACTION_OPEN = "com.postpole.dozelog.timer.OPEN"

        /** A stable id for an entry. It is never logged. */
        fun notificationId(entryId: String): Int = entryId.hashCode()

        fun typeLabel(type: EntryType): Int = when (type) {
            EntryType.BREAST -> R.string.entry_type_breast
            EntryType.PUMP -> R.string.entry_type_pump
            else -> R.string.entry_type_sleep
        }

        fun pumpModeLabel(mode: PumpMode): Int = when (mode) {
            PumpMode.LEFT -> R.string.side_left
            PumpMode.RIGHT -> R.string.side_right
            PumpMode.BOTH -> R.string.side_both
        }
    }
}
