package com.postpole.dozelog.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import com.postpole.dozelog.MainActivity
import com.postpole.dozelog.R
import com.postpole.dozelog.billing.BillingRepository
import com.postpole.dozelog.data.CurrentBabySource
import com.postpole.dozelog.data.EntryRepository
import com.postpole.dozelog.data.SettingsRepository
import com.postpole.dozelog.data.TimerRepository
import com.postpole.dozelog.domain.format.formatDuration
import com.postpole.dozelog.domain.totals.TotalsEngine
import com.postpole.dozelog.domain.widget.WidgetState
import com.postpole.dozelog.domain.widget.buildWidgetState
import com.postpole.dozelog.domain.widget.retryingOnFailure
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
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import java.time.Clock
import java.time.Duration
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Pushes [WidgetState] to every placed widget: whenever the baby, entries, timers or Pro change while the app
 * process is alive, and on the system's 30-minute `updatePeriodMillis` tick (no exact alarms). Nothing here is
 * sent to analytics.
 */
@Singleton
class WidgetUpdater @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val billing: BillingRepository,
    private val currentBaby: CurrentBabySource,
    private val entries: EntryRepository,
    private val timers: TimerRepository,
    private val telemetry: Telemetry,
    private val clock: Clock,
    private val zone: ZoneId,
    private val settings: SettingsRepository,
) {
    /** Re-renders on every data change. Call once from the Application. */
    fun start(scope: CoroutineScope) {
        scope.launch {
            try {
                stateFlow().distinctUntilChanged().collect { render(it) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                report(e)
            }
        }
    }

    /** One render from the current data (the periodic tick). Never throws. */
    suspend fun refresh() {
        try {
            render(stateFlow().first())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            report(e)
        }
    }

    private fun stateFlow(): Flow<WidgetState> = rawStateFlow().retryingOnFailure(onError = ::report)

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun rawStateFlow(): Flow<WidgetState> =
        combine(billing.isPro, currentBaby.selection, settings.appLockEnabled) { pro, selection, lock ->
            Triple(pro, selection.current, lock)
        }
            .flatMapLatest { (pro, baby, lock) ->
                if (lock || !pro || baby == null) {
                    flowOf(
                        buildWidgetState(pro, baby, emptyList(), emptyList(), emptyList(), clock.instant(), zone, appLockOn = lock),
                    )
                } else {
                    val day = clock.instant().atZone(zone).toLocalDate()
                    val from = day.minusDays(HISTORY_DAYS).atStartOfDay(zone).toInstant()
                    val to = TotalsEngine.dayRange(day, zone).end
                    combine(entries.observeRange(baby.id, from, to), timers.observeRunning(baby.id)) { slice, running ->
                        buildWidgetState(true, baby, slice.entries, slice.segments, running, clock.instant(), zone)
                    }
                }
            }

    /** A removed widget id or a failed update is reported and skipped; the next change, retry or tick renders again. */
    private fun render(state: WidgetState) {
        try {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, DozelogWidgetProvider::class.java))
            if (ids.isEmpty()) return
            manager.updateAppWidget(ids, remoteViews(context, state))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            report(e)
        }
    }

    private fun report(e: Throwable) = telemetry.reportQuietly(e)

    private companion object {
        const val HISTORY_DAYS = 7L
    }
}

internal fun remoteViews(context: Context, state: WidgetState): RemoteViews {
    val views = RemoteViews(context.packageName, R.layout.widget_dozelog)
    val locked = state is WidgetState.Locked
    val appLocked = state is WidgetState.AppLocked
    val data = state as? WidgetState.Data
    views.setViewVisibility(R.id.widget_locked, if (locked) View.VISIBLE else View.GONE)
    views.setViewVisibility(R.id.widget_app_locked, if (appLocked) View.VISIBLE else View.GONE)
    if (appLocked) {
        views.setTextViewText(
            R.id.widget_app_locked,
            context.getString(R.string.widget_app_locked, context.getString(R.string.app_name)),
        )
    }
    views.setViewVisibility(R.id.widget_empty, if (state is WidgetState.NoBaby) View.VISIBLE else View.GONE)
    views.setViewVisibility(R.id.widget_data, if (data != null) View.VISIBLE else View.GONE)
    if (data != null) {
        views.setTextViewText(R.id.widget_baby, data.babyName)
        views.setTextViewText(
            R.id.widget_since_feed,
            data.sinceLastFeed?.let { context.getString(R.string.widget_since_feed, formatDuration(it)) }
                ?: context.getString(R.string.widget_no_feed),
        )
        views.setTextViewText(R.id.widget_feeds, context.getString(R.string.widget_feeds_today, data.feedsToday))
        views.setTextViewText(
            R.id.widget_sleep,
            context.getString(R.string.widget_sleep_today, formatDuration(Duration.ofMillis(data.sleepTodayMs))),
        )
        views.setViewVisibility(R.id.widget_timer, if (data.timerRunning) View.VISIBLE else View.GONE)
    }
    val tap = Intent(context, MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        .putExtra(if (locked) MainActivity.EXTRA_OPEN_PRO else MainActivity.EXTRA_OPEN_TODAY, true)
    views.setOnClickPendingIntent(
        R.id.widget_root,
        PendingIntent.getActivity(context, 0, tap, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT),
    )
    return views
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface WidgetEntryPoint {
    fun updater(): WidgetUpdater
}

/** The home-screen widget. The system calls [onUpdate] when it is placed and every 30 minutes after. */
class DozelogWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val pending = goAsync()
        try {
            val updater = EntryPointAccessors.fromApplication(context.applicationContext, WidgetEntryPoint::class.java).updater()
            CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
                try {
                    withTimeout(BOUND_MS) { updater.refresh() }
                } catch (_: Exception) {
                    // Timeout or anything uncaught: the next data change or tick renders again.
                } finally {
                    pending?.finish()
                }
            }
        } catch (_: Exception) {
            pending?.finish()
        }
    }

    private companion object {
        const val BOUND_MS = 8_000L
    }
}
