package com.postpole.dozelog

import android.app.Application
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.postpole.dozelog.ads.AdsConfigSource
import com.postpole.dozelog.ads.AdsController
import com.postpole.dozelog.ads.InterstitialController
import com.postpole.dozelog.ads.ProPromptCoordinator
import com.postpole.dozelog.ads.SessionTracker
import com.postpole.dozelog.billing.BillingRepository
import com.postpole.dozelog.data.PurgeJob
import com.postpole.dozelog.reminders.FeedReminderScheduler
import com.postpole.dozelog.telemetry.AllowedEvent
import com.postpole.dozelog.telemetry.Breadcrumb
import com.postpole.dozelog.telemetry.FatalCrashSanitizer
import com.postpole.dozelog.telemetry.Telemetry
import com.postpole.dozelog.telemetry.runGuarded
import com.postpole.dozelog.telemetry.runInitSteps
import com.postpole.dozelog.timers.TimerNotifier
import com.postpole.dozelog.widget.WidgetUpdater
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.Clock
import javax.inject.Inject

@HiltAndroidApp
class DozelogApp : Application() {
    @Inject lateinit var billing: BillingRepository
    @Inject lateinit var telemetry: Telemetry
    @Inject lateinit var dataStore: DataStore<Preferences>
    @Inject lateinit var purgeJob: PurgeJob
    @Inject lateinit var clock: Clock
    @Inject lateinit var sessionTracker: SessionTracker
    @Inject lateinit var adsConfig: AdsConfigSource
    @Inject lateinit var adsController: AdsController
    @Inject lateinit var interstitials: InterstitialController
    @Inject lateinit var proPrompts: ProPromptCoordinator
    @Inject lateinit var timerNotifier: TimerNotifier
    @Inject lateinit var feedReminders: FeedReminderScheduler
    @Inject lateinit var widgetUpdater: WidgetUpdater
    @Inject lateinit var autoBackup: com.postpole.dozelog.autobackup.AutoBackupManager

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        // First, so fatal crashes are sanitised before Crashlytics' handler (already installed) sees them.
        FatalCrashSanitizer.install()
        // Each init step is isolated: one failing (billing connect, ads consent, Remote Config) is reported once
        // and never blocks onCreate or the steps after it.
        telemetry.runInitSteps(
            { billing.start() },
            { adsConfig.start() },
            { adsController.start() },
            { interstitials.start() },
            { proPrompts.start() },
            // Re-posts the timer notifications on every timer write, and once now (process restart).
            { timerNotifier.start(appScope) },
            // Keeps the feed reminder alarms in step with the feeds, the setting and Pro.
            { feedReminders.start(appScope) },
            // Keeps the home-screen widget in step with the data and Pro.
            { widgetUpdater.start(appScope) },
            // Keeps the weekly automatic backup job in step with Pro and the chosen folder.
            { autoBackup.start(appScope) },
        )
        appScope.launch { telemetry.runGuarded { sessionTracker.startSession() } }
        telemetry.runGuarded { logLaunch() }
        purgeTombstones()
        telemetry.runGuarded {
            ProcessLifecycleOwner.get().lifecycle.addObserver(
                object : DefaultLifecycleObserver {
                    override fun onStart(owner: LifecycleOwner) {
                        telemetry.runGuarded { billing.onForeground() }
                        appScope.launch { telemetry.runGuarded { sessionTracker.onForegrounded() } }
                        appScope.launch { telemetry.runGuarded { timerNotifier.refresh() } }
                    }

                    override fun onStop(owner: LifecycleOwner) {
                        telemetry.runGuarded { sessionTracker.onBackgrounded() }
                    }
                },
            )
        }
    }

    private fun logLaunch() {
        telemetry.breadcrumb(Breadcrumb.APP_START)
        telemetry.log(AllowedEvent.APP_OPEN)
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            telemetry.runGuarded {
                var first = false
                dataStore.edit {
                    if (it[LAUNCHED_BEFORE] != true) {
                        first = true
                        it[LAUNCHED_BEFORE] = true
                    }
                }
                if (first) telemetry.log(AllowedEvent.FIRST_LAUNCH)
            }
        }
    }

    /** Hard-deletes tombstones older than 30 days, at most once per 24 h. */
    private fun purgeTombstones() {
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            // Never throws: a failure is reported once and the purge retries on the next launch.
            purgeJob.runSafely(clock.instant(), telemetry)
        }
    }

    private companion object {
        val LAUNCHED_BEFORE = booleanPreferencesKey("launched_before")
    }
}
