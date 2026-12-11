package com.postpole.dozelog.timers

import android.content.Intent
import com.postpole.dozelog.data.MIN
import com.postpole.dozelog.data.T0
import com.postpole.dozelog.data.db.PumpMode
import com.postpole.dozelog.data.db.Side
import com.postpole.dozelog.domain.timer.NotificationPermissionPolicy
import com.postpole.dozelog.domain.timer.TimerEngine
import com.postpole.dozelog.domain.timer.awaitUntil
import com.postpole.dozelog.telemetry.SanitizedThrowable
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** Receivers and the notifier run with no UI: edge cases must end cleanly, never crash. */
@RunWith(RobolectricTestRunner::class)
class TimerCrashSafetyTest {
    @get:Rule val tmp = TemporaryFolder()
    private var n: NotifEnv? = null

    @After fun tearDown() = n?.close() ?: Unit

    private fun env() = NotifEnv(tmp.newFolder()).also { n = it }

    private fun savedCount(e: NotifEnv) = e.sink.events.count { it.first == "entry_saved" }

    @Test fun stopTwice_createsOneEntryOnly() = runBlocking {
        val e = env()
        val id = e.timers.startBreast("baby-1", Side.LEFT).id
        e.env.clock.nowMs = T0 + 5 * MIN
        e.actions.handle(TimerActionReceiver.ACTION_STOP, id)
        e.env.clock.nowMs = T0 + 9 * MIN
        e.actions.handle(TimerActionReceiver.ACTION_STOP, id)

        assertEquals(T0 + 5 * MIN, e.env.db.logEntryDao().getById(id)!!.endAt) // the second tap changed nothing
        awaitUntil("entry_saved") { savedCount(e) >= 1 }
        assertEquals(1, savedCount(e))
        assertTrue(e.sink.nonFatals.isEmpty())
    }

    @Test fun stopAndPause_ofAnUnknownId_areIgnored() = runBlocking {
        val e = env()
        e.actions.handle(TimerActionReceiver.ACTION_STOP, "no-such-timer")
        e.actions.handle(TimerActionReceiver.ACTION_TOGGLE_PAUSE, "no-such-timer")
        e.actions.handle(TimerActionReceiver.ACTION_SWITCH, "no-such-timer")
        assertNull(e.env.db.logEntryDao().getById("no-such-timer"))
        assertEquals(0, savedCount(e))
        assertTrue(e.sink.nonFatals.isEmpty())
    }

    @Test fun restore_withAnArchivedBaby_closesTheTimerWithoutAnEntry_andCancelsTheNotification() = runBlocking {
        val e = env()
        val id = e.timers.startSleep("baby-1").id
        e.notifier.refresh()
        assertNotNull(e.postedFor(id))

        e.env.babies.archive("baby-1")
        e.restore.handle(Intent.ACTION_BOOT_COMPLETED)

        assertNull(e.postedFor(id))
        assertNull(e.timers.snapshot(id))
        val row = e.env.db.logEntryDao().getById(id)!!
        assertNull(row.endAt) // no entry written
        assertTrue(row.deleted)
        assertEquals(0, savedCount(e))
    }

    @Test fun restore_withADeletedBaby_postsNothing() = runBlocking {
        val e = env()
        val id = e.timers.startPump("baby-1", PumpMode.BOTH).id
        e.notifier.refresh()
        e.env.babies.softDelete("baby-1")
        e.restore.handle(Intent.ACTION_MY_PACKAGE_REPLACED)
        assertNull(e.postedFor(id))
        assertEquals(0, e.posted().size)
        assertEquals(0, savedCount(e))
    }

    @Test fun actionForAnArchivedBabysTimer_closesItWithoutAnEntry() = runBlocking {
        val e = env()
        val id = e.timers.startSleep("baby-1").id
        e.env.babies.archive("baby-1")
        e.actions.handle(TimerActionReceiver.ACTION_STOP, id)
        assertNull(e.env.db.logEntryDao().getById(id)!!.endAt)
        assertEquals(0, savedCount(e))
        assertNull(e.postedFor(id))
    }

    @Test fun restoreAfterReboot_keepsTimersOfActiveBabies() = runBlocking {
        val e = env()
        val id = e.timers.startSleep("baby-1").id
        e.clearAll()
        e.env.clock.nowMs = T0 + 60 * MIN
        e.restore.handle(Intent.ACTION_BOOT_COMPLETED)
        assertNotNull(e.postedFor(id))
        assertEquals(60 * MIN, TimerEngine.elapsedMs(e.timers.snapshot(id)!!, e.env.clock.nowMs))
    }

    @Test fun permissionDenied_timersKeepRunning_andNothingThrows() = runBlocking {
        val e = env()
        shadowOf(e.context as android.app.Application).denyPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        val id = e.timers.startBreast("baby-1", Side.LEFT).id

        e.restore.handle(Intent.ACTION_BOOT_COMPLETED)
        e.actions.handle(TimerActionReceiver.ACTION_TOGGLE_PAUSE, id)

        assertEquals(0, e.posted().size) // no notification, no exception
        assertNotNull(e.timers.snapshot(id)) // still running, so Today still shows it
        assertEquals(1, e.timers.running("baby-1").size)
        assertTrue(e.sink.nonFatals.isEmpty())
        // With notifications off, the denied card shows (policy only; the timer itself is unaffected).
        assertTrue(NotificationPermissionPolicy.shouldShowDeniedCard(false, null, T0))
    }

    @Test fun reportedThrowables_carryNoFreeText() {
        val e = env()
        val secret = "Zoe 120 ml note: she hated it"
        e.notifier.report(IllegalStateException(secret, RuntimeException(secret)))
        val reported = e.sink.nonFatals.single()
        assertSanitized(reported)
        assertEquals(IllegalStateException::class.java.name, reported.message)
    }

    private fun assertSanitized(t: Throwable) {
        var cur: Throwable? = t
        while (cur != null) {
            assertTrue(cur is SanitizedThrowable)
            // The message is only a class name: no spaces, no digits-with-units, nothing typed by the user.
            assertTrue(cur.message!!.matches(Regex("[A-Za-z0-9_.$]+")))
            cur = cur.cause
        }
    }
}
