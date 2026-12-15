package com.postpole.dozelog.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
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
import com.postpole.dozelog.data.TimerRepository
import com.postpole.dozelog.data.db.Baby
import com.postpole.dozelog.domain.format.formatDuration
import com.postpole.dozelog.domain.totals.TotalsEngine
import com.postpole.dozelog.telemetry.Telemetry
import com.postpole.dozelog.ui.today.MinuteTicker
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.Duration
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Keeps the home-screen widget in step with the data: it re-renders whenever an entry, a timer, the current
 * baby or Pro changes, and [refresh] re-renders from the current state when Android runs the periodic update
 * (`updatePeriodMillis`, every 30 minutes; no exact alarms). It reads only the local database and sends
 * nothing to analytics.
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
    private val ticker: MinuteTicker,
) {
    /** Re-renders on every change. Call once from the Application. */
    fun start(scope: CoroutineScope) {
        scope.launch {
            try {
                states().collect { render(it) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                report(e)
            }
        }
    }

    /** Re-renders from the current state (periodic update, a new widget). Never throws. */
    suspend fun refresh() {
        try {
            render(states().first())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            report(e)
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun states(): Flow<WidgetState> =
        combine(billing.observeStoredEntitlements().map { it.isPro }.distinctUntilChanged(), currentBaby.selection) { pro, selection ->
            pro to selection.current
        }.flatMapLatest { (pro, baby) ->
            // A free user's data is never read for the widget.
            if (!pro || baby == null) flowOf(buildWidgetState(pro, baby, emptyList(), emptyList(), false, clock.instant(), zone)) else babyState(baby)
        }.distinctUntilChanged()

    /** Restarts at local midnight, so the entry window always covers today. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun babyState(baby: Baby): Flow<WidgetState> =
        ticker.ticks().map { it.atZone(zone).toLocalDate() }.distinctUntilChanged().flatMapLatest { day ->
            val from = day.minusDays(HISTORY_DAYS).atStartOfDay(zone).toInstant()
            val to = TotalsEngine.dayRange(day, zone).end
            combine(entries.observeRange(baby.id, from, to), timers.observeRunning(baby.id)) { slice, running ->
                buildWidgetState(true, baby, slice.entries, slice.segments, running.isNotEmpty(), clock.instant(), zone)
            }
        }

    private fun render(state: WidgetState) {
        val manager = AppWidgetManager.getInstance(context)
        val ids = manager.getAppWidgetIds(ComponentName(context, DozelogWidgetProvider::class.java))
        if (ids.isEmpty()) return
        manager.updateAppWidget(ids, views(state))
    }

    private fun views(state: WidgetState): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_dozelog)
        val timerVisible: Boolean
        when (state) {
            WidgetState.Locked -> {
                views.setTextViewText(R.id.widget_title, context.getString(R.string.app_name))
                views.setTextViewText(R.id.widget_primary, context.getString(R.string.nav_pro))
                views.setTextViewText(R.id.widget_secondary, context.getString(R.string.widget_locked_body))
                timerVisible = false
            }
            WidgetState.NoBaby -> {
                views.setTextViewText(R.id.widget_title, context.getString(R.string.app_name))
                views.setTextViewText(R.id.widget_primary, context.getString(R.string.cd_no_data_yet))
                views.setTextViewText(R.id.widget_secondary, context.getString(R.string.widget_no_baby))
                timerVisible = false
            }
            is WidgetState.Content -> {
                val since = state.sinceLastFeed
                views.setTextViewText(R.id.widget_title, state.babyName)
                views.setTextViewText(
                    R.id.widget_primary,
                    if (since == null) context.getString(R.string.cd_no_data_yet) else context.getString(R.string.ago_format, formatDuration(since)),
                )
                views.setTextViewText(
                    R.id.widget_secondary,
                    context.getString(
                        R.string.history_day_totals,
                        state.feedsToday,
                        formatDuration(Duration.ofMillis(state.sleepTodayMs)),
                    ),
                )
                timerVisible = state.timerRunning
            }
        }
        views.setViewVisibility(R.id.widget_timer, if (timerVisible) View.VISIBLE else View.GONE)
        views.setOnClickPendingIntent(R.id.widget_root, tapIntent(state))
        return views
    }

    /** A tap opens Today; the locked widget opens the Pro screen instead. */
    private fun tapIntent(state: WidgetState): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val locked = state == WidgetState.Locked
        intent.putExtra(if (locked) MainActivity.EXTRA_OPEN_PRO else MainActivity.EXTRA_OPEN_TODAY, true)
        return PendingIntent.getActivity(
            context,
            if (locked) REQUEST_PRO else REQUEST_TODAY,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    private fun report(e: Throwable) {
        try {
            telemetry.recordNonFatal(e)
        } catch (_: Exception) {
            // Reporting must never be the thing that crashes.
        }
    }

    private companion object {
        const val HISTORY_DAYS = 7L
        const val REQUEST_TODAY = 0x7D01
        const val REQUEST_PRO = 0x7D02
    }
}
