package com.postpole.dozelog.timers

import android.os.Build
import com.postpole.dozelog.data.MIN
import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.data.db.Side
import com.postpole.dozelog.ui.timer.TimerEvent
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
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
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class NotificationPermissionTest {
    @get:Rule val tmp = TemporaryFolder()

    private var harness: TimerHarness? = null

    private fun harness() = TimerHarness(tmp.newFolder()).also {
        harness = it
        it.addBaby()
    }

    @After fun tearDown() = harness?.close() ?: Unit

    private fun asked(h: TimerHarness) = runBlocking { h.settings.notifPermissionAsked.first() }

    @Test fun runsOnApi33() {
        assertEquals(33, Build.VERSION.SDK_INT)
    }

    @Test fun neverAskedAtLaunch() {
        val h = harness()
        assertFalse(asked(h)) // nothing in the app or the harness asks until a timer starts
        h.viewModel(EntryType.BREAST) // opening the screen is not a start
        assertFalse(asked(h))
    }

    @Test fun askedOnTheFirstTimerStartOnly() = runBlocking {
        val h = harness()
        assertTrue(h.permission.shouldRequestOnTimerStart(granted = false))
        assertTrue(asked(h))
        assertFalse(h.permission.shouldRequestOnTimerStart(granted = false)) // the second start: no request
    }

    @Test fun notAskedWhenAlreadyGranted() = runBlocking {
        val h = harness()
        assertFalse(h.permission.shouldRequestOnTimerStart(granted = true))
        assertFalse(asked(h))
    }

    @Test fun notAskedBeforeApi33() = runBlocking {
        val h = harness()
        assertFalse(h.permission.shouldRequestOnTimerStart(granted = false, sdkInt = 32))
        assertFalse(asked(h))
    }

    @Test fun theViewModelRequestsOnTheFirstStartAndNotTheSecond() {
        val h = harness()
        val vm = h.viewModel(EntryType.BREAST)
        vm.onNotificationsEnabled(false)

        vm.tapSide(Side.LEFT)
        h.await(vm) { it.timer != null }
        val first = runBlocking { withTimeout(BOUND_MS) { vm.events.first() } }
        assertEquals(TimerEvent.RequestNotificationPermission, first)

        // Stop it and start another: the permission is not asked twice.
        vm.requestStop()
        h.await(vm) { it.timer == null }
        runBlocking { withTimeout(BOUND_MS) { vm.events.first { it == TimerEvent.Saved } } }
        h.advance(MIN)
        vm.tapSide(Side.RIGHT)
        h.await(vm) { it.timer != null }
        assertTrue(asked(h))
        assertEquals(1, h.running().size)
        // No second request: the next event, if any, would arrive well inside this bound.
        assertEquals(null, runBlocking { kotlinx.coroutines.withTimeoutOrNull(500) { vm.events.first() } })
    }

    @Test fun denied_theTimerStillRuns_andTheCardShows() {
        val h = harness()
        val vm = h.viewModel(EntryType.SLEEP)
        vm.onNotificationsEnabled(false) // the user said no
        vm.start()
        val state = h.await(vm) { it.timer != null && it.notificationCard }
        assertNotNull(state.timer)
        assertTrue(state.notificationCard)
        assertEquals(1, h.running().size)
    }

    @Test fun grantedOrEnabled_noCard() {
        val h = harness()
        val vm = h.viewModel(EntryType.SLEEP)
        vm.onNotificationsEnabled(true)
        vm.start()
        val state = h.await(vm) { it.timer != null }
        assertFalse(state.notificationCard)
    }

    @Test fun theCardsDismissalIsRemembered_for30Days() {
        val h = harness()
        val vm = h.viewModel(EntryType.SLEEP)
        vm.onNotificationsEnabled(false)
        h.await(vm) { it.notificationCard }
        vm.dismissNotificationCard()
        h.await(vm) { !it.notificationCard }

        // A new process: new policy, same settings. Still dismissed.
        val later = NotificationPermissionPolicy(h.settings, h.env.clock)
        assertFalse(runBlocking { later.cardVisible(notificationsEnabled = false).first() })

        h.advance(NotificationPermissionPolicy.DISMISS_MS - 1)
        assertFalse(runBlocking { later.cardVisible(false).first() })
        h.advance(1)
        assertTrue(runBlocking { later.cardVisible(false).first() }) // 30 days later it may show again
    }
}
