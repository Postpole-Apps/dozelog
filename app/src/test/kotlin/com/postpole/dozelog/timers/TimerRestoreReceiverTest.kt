package com.postpole.dozelog.timers

import android.content.Intent
import com.postpole.dozelog.data.MIN
import com.postpole.dozelog.data.StartResult
import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.data.db.Side
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** Reboot and app update, through the [TimerRestore] the receiver calls. */
@RunWith(RobolectricTestRunner::class)
class TimerRestoreReceiverTest {
    @get:Rule val tmp = TemporaryFolder()

    private var harness: TimerHarness? = null

    private fun harness() = TimerHarness(tmp.newFolder()).also {
        harness = it
        it.addBaby()
    }

    @After fun tearDown() = harness?.close() ?: Unit

    private fun titles(h: TimerHarness) = shadowOf(h.manager()).allNotifications.map {
        it.extras.getCharSequence(android.app.Notification.EXTRA_TITLE).toString()
    }

    @Test fun bootCompleted_repostsOneNotificationPerRunningTimer_andNoneForStoppedOnes() = runBlocking {
        val h = harness()
        h.timers.start("baby-1", EntryType.BREAST, Side.LEFT)
        h.timers.start("baby-1", EntryType.SLEEP).let { (it as StartResult.Started).entryId }.also { h.timers.stop(it) }
        h.manager().cancelAll()
        h.advance(60 * MIN) // the phone was off for an hour

        assertTrue(TimerRestore(h.notifier).onBroadcast(Intent.ACTION_BOOT_COMPLETED))

        assertEquals(listOf("Breastfeed"), titles(h))
        val n = shadowOf(h.manager()).allNotifications.single()
        assertEquals(h.now - 60 * MIN, n.`when`) // elapsed includes the time the phone was off
    }

    @Test fun myPackageReplaced_repostsToo() = runBlocking {
        val h = harness()
        h.timers.start("baby-1", EntryType.BREAST, Side.LEFT)
        h.timers.start("baby-1", EntryType.SLEEP)
        h.manager().cancelAll()

        assertTrue(TimerRestore(h.notifier).onBroadcast(Intent.ACTION_MY_PACKAGE_REPLACED))

        assertEquals(setOf("Breastfeed", "Sleep"), titles(h).toSet())
        assertEquals(2, shadowOf(h.manager()).size())
    }

    @Test fun otherBroadcasts_areIgnored() = runBlocking {
        val h = harness()
        h.timers.start("baby-1", EntryType.SLEEP)
        h.manager().cancelAll()
        assertFalse(TimerRestore(h.notifier).onBroadcast(Intent.ACTION_USER_PRESENT))
        assertEquals(0, shadowOf(h.manager()).size())
    }

    @Test fun nothingRunning_postsNothing() = runBlocking {
        val h = harness()
        assertTrue(TimerRestore(h.notifier).onBroadcast(Intent.ACTION_BOOT_COMPLETED))
        assertEquals(0, shadowOf(h.manager()).size())
    }
}
