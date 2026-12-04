package com.postpole.dozelog.ads

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import com.postpole.dozelog.data.DAY
import com.postpole.dozelog.data.MIN
import com.postpole.dozelog.data.MutableClock
import com.postpole.dozelog.data.T0
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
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
            File(tmp.root, "session.preferences_pb")
        }

    private fun TestScope.tracker(store: DataStore<Preferences> = store()) = SessionTracker(
        store, clock, CoroutineScope(StandardTestDispatcher(testScheduler)),
    ) { ZoneOffset.UTC }

    @Test fun coldStart_isSessionOne() = runTest {
        val tracker = tracker()
        assertEquals(1, tracker.sessionNumber.value)
        tracker.onForeground()
        advanceUntilIdle()
        assertEquals(1, tracker.sessionNumber.value)
        assertTrue(tracker.isForeground)
        assertEquals(0, tracker.installDay)
    }

    @Test fun background_29m59s_isTheSameSession() = runTest {
        val tracker = tracker()
        tracker.onForeground()
        advanceUntilIdle()
        tracker.interstitialShownThisSession = true
        tracker.proPromptShownThisSession = true

        tracker.onBackground()
        assertFalse(tracker.isForeground)
        clock.nowMs += 30 * MIN - 1_000
        tracker.onForeground()
        advanceUntilIdle()

        assertEquals(1, tracker.sessionNumber.value)
        assertTrue(tracker.interstitialShownThisSession)
        assertTrue(tracker.proPromptShownThisSession)
    }

    @Test fun background_30m00s_startsSessionTwo_andResetsBothFlags() = runTest {
        val tracker = tracker()
        tracker.onForeground()
        advanceUntilIdle()
        tracker.interstitialShownThisSession = true
        tracker.proPromptShownThisSession = true

        tracker.onBackground()
        clock.nowMs += 30 * MIN
        tracker.onForeground()
        advanceUntilIdle()

        assertEquals(2, tracker.sessionNumber.value)
        assertFalse(tracker.interstitialShownThisSession)
        assertFalse(tracker.proPromptShownThisSession)
    }

    @Test fun background_30m01s_alsoStartsANewSession() = runTest {
        val tracker = tracker()
        tracker.onForeground()
        advanceUntilIdle()
        tracker.onBackground()
        clock.nowMs += 30 * MIN + 1_000
        tracker.onForeground()
        advanceUntilIdle()
        assertEquals(2, tracker.sessionNumber.value)
    }

    @Test fun counterIsPersisted_nextColdStartIsTheNextSession() = runTest {
        val store = store()
        val first = tracker(store)
        first.onForeground()
        advanceUntilIdle()
        assertEquals(1, first.sessionNumber.value)

        val second = tracker(store) // a new process
        second.onForeground()
        advanceUntilIdle()
        assertEquals(2, second.sessionNumber.value)
    }

    @Test fun installDay_countsLocalDaysSinceFirstLaunch() = runTest {
        val store = store()
        val tracker = tracker(store)
        tracker.onForeground()
        advanceUntilIdle()
        assertEquals(0, tracker.installDay)
        clock.nowMs += DAY
        assertEquals(1, tracker.installDay)
        clock.nowMs += 2 * DAY
        assertEquals(3, tracker.installDay)

        val later = tracker(store) // keeps the original install time across a restart
        later.onForeground()
        advanceUntilIdle()
        assertEquals(3, later.installDay)
    }
}
