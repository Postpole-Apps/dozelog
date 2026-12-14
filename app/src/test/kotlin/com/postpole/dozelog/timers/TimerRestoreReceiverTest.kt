package com.postpole.dozelog.timers

import android.content.Intent
import com.postpole.dozelog.data.db.PumpMode
import com.postpole.dozelog.data.db.Side
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** After a reboot or an app update the notifications come back: one per running timer, none for stopped ones. */
@RunWith(RobolectricTestRunner::class)
class TimerRestoreReceiverTest {
    @get:Rule val tmp = TemporaryFolder()
    private var n: NotifEnv? = null

    @After fun tearDown() = n?.close() ?: Unit

    private fun restoreAfter(action: String) = runBlocking {
        val e = NotifEnv(tmp.newFolder()).also { n = it }
        val breast = e.timers.startBreast("baby-1", Side.LEFT).id
        val sleep = e.timers.startSleep("baby-1").id
        val stopped = e.timers.startPump("baby-1", PumpMode.BOTH).id
        e.timers.stop(stopped)
        e.clearAll() // the reboot wiped them

        e.restore.handle(action)

        assertEquals(2, e.posted().size)
        assertNotNull(e.postedFor(breast))
        assertNotNull(e.postedFor(sleep))
        assertNull(e.postedFor(stopped))
    }

    @Test fun bootCompleted_repostsOnePerRunningTimer() = restoreAfter(Intent.ACTION_BOOT_COMPLETED)

    @Test fun myPackageReplaced_repostsOnePerRunningTimer() = restoreAfter(Intent.ACTION_MY_PACKAGE_REPLACED)

    @Test fun elapsedIncludesTheTimeThePhoneWasOff() = runBlocking {
        val e = NotifEnv(tmp.newFolder()).also { n = it }
        val id = e.timers.startSleep("baby-1").id
        val start = e.env.clock.nowMs
        e.clearAll()
        e.env.clock.nowMs = start + 3 * 60 * 60 * 1000L // three hours off
        e.restore.handle(Intent.ACTION_BOOT_COMPLETED)
        // The chronometer base is wall time now minus elapsed, so it equals the original start.
        assertEquals(start, e.postedFor(id)!!.`when`)
    }

    @Test fun restoreWithNoRunningTimer_postsNothingAndDoesNotThrow() = runBlocking {
        val e = NotifEnv(tmp.newFolder()).also { n = it }
        e.restore.handle(Intent.ACTION_BOOT_COMPLETED)
        assertEquals(0, e.posted().size)
    }

    @Test fun restoreAfterTheClockMovedBack_doesNotThrow() = runBlocking {
        val e = NotifEnv(tmp.newFolder()).also { n = it }
        val id = e.timers.startSleep("baby-1").id
        val start = e.env.clock.nowMs
        e.clearAll()
        e.env.clock.nowMs = start - 5 * 60 * 60 * 1000L // the clock now sits before the timer's start
        e.restore.handle(Intent.ACTION_BOOT_COMPLETED)
        assertNotNull(e.postedFor(id))
    }

    @Test fun otherActions_doNothing() = runBlocking {
        val e = NotifEnv(tmp.newFolder()).also { n = it }
        e.timers.startSleep("baby-1")
        e.restore.handle(Intent.ACTION_TIME_CHANGED)
        e.restore.handle(null)
        assertEquals(0, e.posted().size)
    }

    @Test fun staleNotificationsOfStoppedTimers_areCancelled() = runBlocking {
        val e = NotifEnv(tmp.newFolder()).also { n = it }
        val id = e.timers.startSleep("baby-1").id
        e.notifier.refresh()
        assertNotNull(e.postedFor(id))
        e.timers.stop(id)
        e.restore.handle(Intent.ACTION_MY_PACKAGE_REPLACED)
        assertEquals(0, e.posted().size)
    }
}
