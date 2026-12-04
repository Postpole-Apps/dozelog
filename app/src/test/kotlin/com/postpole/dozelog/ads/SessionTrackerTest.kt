package com.postpole.dozelog.ads

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import com.postpole.dozelog.data.HOUR
import com.postpole.dozelog.data.MIN
import com.postpole.dozelog.data.MutableClock
import com.postpole.dozelog.data.T0
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.ZoneOffset

@OptIn(ExperimentalCoroutinesApi::class)
class SessionTrackerTest {
    @get:Rule val tmp = TemporaryFolder()

    private val clock = MutableClock(T0, ZoneOffset.UTC)

    private fun TestScope.store(): DataStore<Preferences> =
        PreferenceDataStoreFactory.create(scope = CoroutineScope(StandardTestDispatcher(testScheduler))) {
            File(tmp.root, "sessions.preferences_pb")
        }

    private fun tracker(store: DataStore<Preferences>) = SessionTracker(store, clock) { ZoneOffset.UTC }

    private suspend fun SessionTracker.backgroundFor(ms: Long) {
        onBackgrounded()
        clock.nowMs += ms
        onForegrounded()
    }

    @Test fun coldStart_isSessionOne() = runTest {
        val tracker = tracker(store())
        assertEquals(0, tracker.sessionNumber.value)
        tracker.startSession()
        assertEquals(1, tracker.sessionNumber.value)
        assertEquals(0, tracker.installDay)
    }

    @Test fun nextColdStart_isTheNextSession() = runTest {
        val store = store()
        tracker(store).startSession()
        val second = tracker(store)
        second.startSession()
        assertEquals(2, second.sessionNumber.value)
    }

    @Test fun background29m59s_keepsTheSession() = runTest {
        val tracker = tracker(store())
        tracker.startSession()
        tracker.markInterstitialShown()
        tracker.markProPromptShown()
        tracker.backgroundFor(30 * MIN - 1_000)
        assertEquals(1, tracker.sessionNumber.value)
        assertTrue(tracker.interstitialShownThisSession)
        assertTrue(tracker.proPromptShownThisSession)
    }

    @Test fun background30m0s_startsANewSession_andResetsBothFlags() = runTest {
        val tracker = tracker(store())
        tracker.startSession()
        tracker.markInterstitialShown()
        tracker.markProPromptShown()
        tracker.backgroundFor(30 * MIN)
        assertEquals(2, tracker.sessionNumber.value)
        assertFalse(tracker.interstitialShownThisSession)
        assertFalse(tracker.proPromptShownThisSession)
    }

    @Test fun background30m1s_startsANewSession() = runTest {
        val tracker = tracker(store())
        tracker.startSession()
        tracker.backgroundFor(30 * MIN + 1_000)
        assertEquals(2, tracker.sessionNumber.value)
    }

    @Test fun foregroundWithoutAPriorBackground_doesNothing() = runTest {
        val tracker = tracker(store())
        tracker.startSession()
        clock.nowMs += 5 * HOUR
        tracker.onForegrounded()
        assertEquals(1, tracker.sessionNumber.value)
    }

    @Test fun shortBackgroundsDoNotAccumulate() = runTest {
        val tracker = tracker(store())
        tracker.startSession()
        repeat(3) { tracker.backgroundFor(20 * MIN) }
        assertEquals(1, tracker.sessionNumber.value)
    }

    @Test fun installDay_countsLocalDays_dayZeroIsInstallDay() = runTest {
        val tracker = tracker(store())
        clock.nowMs = T0
        tracker.startSession()
        assertEquals(0, tracker.installDay)
        clock.nowMs = T0 + 23 * HOUR
        // T0 is 2027-01-15 08:00 UTC; +23 h is the next UTC day.
        assertEquals(1, tracker.installDay)
        clock.nowMs = T0 + 2 * 24 * HOUR
        assertEquals(2, tracker.installDay)
        clock.nowMs = T0 + 3 * 24 * HOUR
        assertEquals(3, tracker.installDay)
    }
}
