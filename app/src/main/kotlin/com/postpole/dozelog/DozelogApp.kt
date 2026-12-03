package com.postpole.dozelog

import android.app.Application
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.postpole.dozelog.analytics.Analytics
import com.postpole.dozelog.analytics.AnalyticsEvents
import com.postpole.dozelog.billing.BillingRepository
import com.postpole.dozelog.data.PurgeJob
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import java.time.Clock
import javax.inject.Inject

@HiltAndroidApp
class DozelogApp : Application() {
    @Inject lateinit var billing: BillingRepository
    @Inject lateinit var analytics: Analytics
    @Inject lateinit var dataStore: DataStore<Preferences>
    @Inject lateinit var purgeJob: PurgeJob
    @Inject lateinit var clock: Clock

    override fun onCreate() {
        super.onCreate()
        billing.start()
        logLaunch()
        purgeTombstones()
        ProcessLifecycleOwner.get().lifecycle.addObserver(
            object : DefaultLifecycleObserver {
                override fun onStart(owner: LifecycleOwner) = billing.onForeground()
            },
        )
    }

    private fun logLaunch() {
        analytics.logEvent(AnalyticsEvents.APP_OPEN)
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            var first = false
            dataStore.edit {
                if (it[LAUNCHED_BEFORE] != true) {
                    first = true
                    it[LAUNCHED_BEFORE] = true
                }
            }
            if (first) analytics.logEvent(AnalyticsEvents.FIRST_LAUNCH)
        }
    }

    /** Hard-deletes tombstones older than 30 days, at most once per 24 h. */
    private fun purgeTombstones() {
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                purgeJob.purgeIfDue(clock.instant())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The exception carries no row values; the purge just retries on the next launch.
                analytics.recordNonFatal(e)
            }
        }
    }

    private companion object {
        val LAUNCHED_BEFORE = booleanPreferencesKey("launched_before")
    }
}
