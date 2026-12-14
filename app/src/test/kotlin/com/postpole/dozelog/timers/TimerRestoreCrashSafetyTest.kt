package com.postpole.dozelog.timers

import android.content.Intent
import com.postpole.dozelog.domain.timer.TimerEngine
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Restoring after a reboot must cope with nothing running and with a clock that moved back. */
@RunWith(RobolectricTestRunner::class)
class TimerRestoreCrashSafetyTest {
    @get:Rule val tmp = TemporaryFolder()
    private var n: NotifEnv? = null

    @After fun tearDown() = n?.close() ?: Unit

    @Test fun restoreWithNoRunningTimer_postsNothingAndDoesNotThrow() = runBlocking {
        val e = NotifEnv(tmp.newFolder()).also { n = it }
        e.restore.handle(Intent.ACTION_BOOT_COMPLETED)
        e.restore.handle(Intent.ACTION_MY_PACKAGE_REPLACED)
        e.restore.handle(null)
        assertEquals(0, e.posted().size)
    }

    @Test fun restoreWhenTheClockMovedBack_clampsElapsedToZero() = runBlocking {
        val e = NotifEnv(tmp.newFolder()).also { n = it }
        val id = e.timers.startSleep("baby-1").id
        e.clearAll()
        e.env.clock.nowMs -= 5 * 60 * 60 * 1000L // start is now five hours in the future

        e.restore.handle(Intent.ACTION_BOOT_COMPLETED)

        assertNotNull(e.postedFor(id))
        assertEquals(0L, TimerEngine.elapsedMs(e.timers.snapshot(id)!!, e.env.clock.nowMs))
    }
}
