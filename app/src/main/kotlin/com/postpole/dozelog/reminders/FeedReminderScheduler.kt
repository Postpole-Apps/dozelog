package com.postpole.dozelog.reminders

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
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
import com.postpole.dozelog.billing.BillingRepository
import com.postpole.dozelog.data.BabyRepository
import com.postpole.dozelog.data.EntryRepository
import com.postpole.dozelog.data.SettingsRepository
import com.postpole.dozelog.domain.reminder.FeedReminderPolicy
import com.postpole.dozelog.telemetry.Telemetry
import com.postpole.dozelog.telemetry.reportQuietly
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton

/** The alarms to set and the babies whose alarm must be cancelled. */
private data class Reconcile(val plan: Map<String, Long>, val allBabyIds: Set<String>)

/**
 * Keeps one inexact alarm (`setAndAllowWhileIdle`, no exact-alarm permission) per baby, [FeedReminderPolicy]
 * after that baby's latest feed. It reconciles whenever a feed, a baby, the setting or Pro changes, so logging
 * replaces the alarm and deleting recomputes it (or cancels it when no feed is left). Alarms are lost on reboot,
 * so [FeedReminderRestoreReceiver] and every app start reconcile again.
 */
@Singleton
class FeedReminderScheduler @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val settings: SettingsRepository,
    private val billing: BillingRepository,
    private val babies: BabyRepository,
    private val entries: EntryRepository,
    private val telemetry: Telemetry,
    private val clock: Clock,
) {
    /** Reconciles on every change. Call once from the Application. */
    fun start(scope: CoroutineScope) {
        scope.launch {
            try {
                reconcileFlow().collect { apply(it) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                report(e)
            }
        }
    }

    /** Re-arms from the current state (boot, app update). Never throws. */
    suspend fun reschedule() {
        try {
            apply(reconcileFlow().first())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            report(e)
        }
    }

    /** Cancels the pending alarm of every baby in [babyIds] (used after "Delete all data"). Never throws. */
    fun cancelAll(babyIds: Collection<String>) {
        try {
            val alarms = context.getSystemService(AlarmManager::class.java) ?: return
            babyIds.forEach { cancel(alarms, it) }
        } catch (e: Exception) {
            report(e)
        }
    }

    private fun reconcileFlow(): Flow<Reconcile> =
        combine(
            settings.feedReminderEnabled,
            settings.feedReminderIntervalMin,
            billing.isPro,
            lastFeeds(),
        ) { on, min, pro, feeds ->
            Reconcile(FeedReminderPolicy.plan(on, pro, min, feeds, clock.millis()), feeds.keys)
        }

    /** Latest feed time per baby (archived ones too, so their alarms get cancelled). */
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun lastFeeds(): Flow<Map<String, Long?>> = babies.observeAll().flatMapLatest { all ->
        if (all.isEmpty()) {
            flowOf(emptyMap())
        } else {
            combine(all.map { baby -> entries.latestFeed(baby.id).map { baby.id to it?.let { e -> e.endAt ?: e.startAt } } }) {
                it.toMap()
            }
        }
    }

    private fun apply(state: Reconcile) {
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return
        state.allBabyIds.filter { it !in state.plan }.forEach { cancel(alarms, it) }
        state.plan.forEach { (babyId, at) ->
            // Same PendingIntent identity per baby, so this replaces that baby's pending alarm.
            intent(babyId, PendingIntent.FLAG_UPDATE_CURRENT)?.let { alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, it) }
        }
    }

    private fun cancel(alarms: AlarmManager, babyId: String) {
        intent(babyId, PendingIntent.FLAG_NO_CREATE)?.let {
            alarms.cancel(it)
            it.cancel()
        }
    }

    private fun intent(babyId: String, flag: Int): PendingIntent? {
        val i = Intent(context, FeedReminderReceiver::class.java)
            .setAction(ACTION)
            .setData(Uri.Builder().scheme("dozelog-feed").authority(babyId).build())
        return PendingIntent.getBroadcast(context, babyId.hashCode(), i, flag or PendingIntent.FLAG_IMMUTABLE)
    }

    /** Posts the generic reminder if the setting is still on and notifications are allowed. Never throws. */
    suspend fun fire(babyId: String? = null) {
        try {
            val enabled = settings.feedReminderEnabled.first()
            // A baby deleted or archived after the alarm was set: no notification.
            val babyActive = babyId == null || babies.observeActive().first().any { it.id == babyId }
            if (!enabled || !babyActive || !firstRun(babyId)) return
            ensureChannel()
            val permitted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            val manager = NotificationManagerCompat.from(context)
            if (FeedReminderPolicy.shouldNotify(enabled, permitted && manager.areNotificationsEnabled(), babyActive)) {
                manager.notify(NOTIFICATION_ID, build(context))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            report(e)
        }
    }

    private val lastFired = HashMap<String, Long>()

    /** A duplicate run for the same baby within a few seconds ends quietly (there is one notification slot anyway). */
    private fun firstRun(babyId: String?): Boolean {
        val key = babyId ?: return true
        val now = clock.millis()
        synchronized(lastFired) {
            val prev = lastFired[key]
            if (prev != null && now - prev in 0 until DUPLICATE_WINDOW_MS) return false
            lastFired[key] = now
            return true
        }
    }

    private fun ensureChannel() {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, context.getString(R.string.channel_feed_reminder), NotificationManager.IMPORTANCE_DEFAULT),
        )
    }

    private fun report(e: Throwable) = telemetry.reportQuietly(e)

    companion object {
        private const val DUPLICATE_WINDOW_MS = 5_000L
        const val CHANNEL_ID = "feed_reminder"
        const val ACTION = "com.postpole.dozelog.FEED_REMINDER"
        private const val NOTIFICATION_ID = 0x0FEED

        /** Generic on purpose: no baby name, no amounts, no times. It takes no baby data at all. */
        fun build(context: Context) = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_timer)
            .setContentTitle(context.getString(R.string.feed_reminder_notification))
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(
                PendingIntent.getActivity(
                    context,
                    0,
                    Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            )
            .build()
    }
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface FeedReminderEntryPoint {
    fun scheduler(): FeedReminderScheduler
}

/** Fires when a reminder alarm goes off. Not exported: only our own PendingIntent reaches it. */
class FeedReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val babyId = intent.data?.authority
        runAsync(context) { fire(babyId) }
    }
}

/** `BOOT_COMPLETED` and `MY_PACKAGE_REPLACED`: alarms do not survive either, so re-arm them. */
class FeedReminderRestoreReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        runAsync(context) { reschedule() }
    }
}

private const val RECEIVER_BOUND_MS = 8_000L

private fun BroadcastReceiver.runAsync(context: Context, block: suspend FeedReminderScheduler.() -> Unit) {
    val pending = goAsync()
    try {
        val scheduler = EntryPointAccessors.fromApplication(context.applicationContext, FeedReminderEntryPoint::class.java).scheduler()
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            try {
                withTimeout(RECEIVER_BOUND_MS) { scheduler.block() }
            } catch (_: Exception) {
                // Timeout or anything uncaught: the next app start reconciles again.
            } finally {
                pending?.finish()
            }
        }
    } catch (_: Exception) {
        pending?.finish()
    }
}
