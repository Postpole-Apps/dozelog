package com.postpole.dozelog.ui.timer

import com.postpole.dozelog.data.DbEnv
import com.postpole.dozelog.data.SettingsRepository
import com.postpole.dozelog.domain.timer.NotificationPermissionPolicy
import com.postpole.dozelog.domain.timer.TimerKind
import com.postpole.dozelog.domain.timer.TimerVmHarness
import com.postpole.dozelog.domain.timer.awaitUntil
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** What a refused notification prompt does: the timer keeps running, the card shows, the reminder stays off. */
@RunWith(RobolectricTestRunner::class)
class NotificationDeniedStateTest {
    @get:Rule val tmp = TemporaryFolder()
    private var harness: TimerVmHarness? = null
    private var env: DbEnv? = null

    @After fun tearDown() {
        harness?.close()
        env?.close()
    }

    private fun harness(kind: TimerKind) = TimerVmHarness(tmp.newFolder(), kind).also { harness = it }

    @Test fun timer_startsWithNoDenials_andAsksOnTheStart() {
        val h = harness(TimerKind.SLEEP)
        awaitUntil("the state to load") { h.vm.state.value.loaded }
        assertEquals(0, h.vm.state.value.notifDenialCount)
        val state = h.vm.state.value
        assertTrue(NotificationPermissionPolicy.shouldRequest(34, state.notifDenialCount, granted = false))
    }

    @Test fun timer_deniedTwice_stopsAsking_keepsRunning_andShowsTheCard() {
        val h = harness(TimerKind.SLEEP)
        awaitUntil("the state to load") { h.vm.state.value.loaded }

        h.vm.startSleep()
        awaitUntil("the running timer") { h.vm.state.value.snapshot != null }

        h.vm.onNotifDenied()
        awaitUntil("one denial") { h.vm.state.value.notifDenialCount == 1 }
        assertTrue(NotificationPermissionPolicy.shouldRequest(34, h.vm.state.value.notifDenialCount, granted = false))

        h.vm.onNotifDenied()
        awaitUntil("two denials") { h.vm.state.value.notifDenialCount == 2 }
        assertFalse(NotificationPermissionPolicy.shouldRequest(34, h.vm.state.value.notifDenialCount, granted = false))

        // The timer still runs in the app, and the "Notifications are off" card is there to recover from.
        assertNotNull(h.vm.state.value.snapshot)
        assertEquals(1, h.running().size)
        assertTrue(h.vm.showNotifCard(notificationsEnabled = false))
        assertFalse(h.vm.showNotifCard(notificationsEnabled = true))
    }

    @Test fun timer_dismissingTheCardHidesItUntilTheSnoozeEnds() {
        val h = harness(TimerKind.SLEEP)
        awaitUntil("the state to load") { h.vm.state.value.loaded }
        assertTrue(h.vm.showNotifCard(notificationsEnabled = false))

        h.vm.dismissNotifCard()
        awaitUntil("the dismissal") { h.vm.state.value.notifCardDismissedAt != null }
        assertFalse(h.vm.showNotifCard(notificationsEnabled = false))

        h.advance(NotificationPermissionPolicy.DENIED_CARD_SNOOZE_MS)
        assertTrue(h.vm.showNotifCard(notificationsEnabled = false))
    }

    @Test fun reminder_aDenialIsCounted_andLeavesTheReminderOff() = runBlocking {
        val e = DbEnv(tmp.newFolder()).also { env = it }
        val settings = SettingsRepository(e.settingsStore)
        assertFalse(settings.feedReminderEnabled.first())

        // What the Settings switch does on a refused prompt: count it, keep the reminder off.
        settings.recordNotifDenied()
        settings.setFeedReminderEnabled(false)

        assertEquals(1, settings.notifDenialCount.first())
        assertFalse(settings.feedReminderEnabled.first())
        assertTrue(NotificationPermissionPolicy.shouldRequest(34, settings.notifDenialCount.first(), granted = false))

        settings.recordNotifDenied()
        assertFalse(NotificationPermissionPolicy.shouldRequest(34, settings.notifDenialCount.first(), granted = false))
        assertFalse(settings.feedReminderEnabled.first())
    }
}
