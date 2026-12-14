package com.postpole.dozelog.timers

import android.Manifest
import android.app.Application
import android.content.Intent
import com.postpole.dozelog.data.MIN
import com.postpole.dozelog.data.T0
import com.postpole.dozelog.data.db.Side
import com.postpole.dozelog.domain.timer.NotificationPermissionPolicy
import com.postpole.dozelog.telemetry.SanitizedThrowable
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** Receivers run with no UI: stale, double, orphaned and permission-denied cases end cleanly without a crash. */
@RunWith(RobolectricTestRunner::class)
class TimerCrashSafetyTest {
    @get:Rule val tmp = TemporaryFolder()
    private var n: NotifEnv? = null

    @After fun tearDown() = n?.close() ?: Unit

    private fun env() = NotifEnv(tmp.newFolder()).also { n = it }

    @Test fun twoStopTapsInARow_createOneEntry() = runBlocking {
        val e = env()
        val id = e.timers.startBreast("baby-1", Side.LEFT).id
        e.env.clock.nowMs = T0 + 5 * MIN
        e.actions.handle(TimerActionReceiver.ACTION_STOP, id)
        val firstEnd = e.env.db.logEntryDao().getById(id)!!.endAt
        e.env.clock.nowMs = T0 + 9 * MIN
        e.actions.handle(TimerActionReceiver.ACTION_STOP, id)
        assertEquals(T0 + 5 * MIN, firstEnd)
        assertEquals(firstEnd, e.env.db.logEntryDao().getById(id)!!.endAt)
        assertEquals(1, e.sink.events.count { it.first == "entry_saved" })
        assertTrue(e.sink.nonFatals.isEmpty())
    }

    @Test fun stopOrPauseForAnUnknownId_isIgnored() = runBlocking {
        val e = env()
        e.actions.handle(TimerActionReceiver.ACTION_STOP, "no-such-timer")
        e.actions.handle(TimerActionReceiver.ACTION_TOGGLE_PAUSE, "no-such-timer")
        e.actions.handle(TimerActionReceiver.ACTION_SWITCH, "no-such-timer")
        assertNull(e.env.db.logEntryDao().getById("no-such-timer"))
        assertTrue(e.sink.events.isEmpty())
        assertTrue(e.sink.nonFatals.isEmpty())
    }

    @Test fun actionForAnArchivedBaby_closesTheTimerWithoutAnEntry_andCancelsTheNotification() = runBlocking {
        val e = env()
        val id = e.timers.startSleep("baby-1").id
        e.notifier.refresh()
        assertNotNull(e.postedFor(id))
        e.env.babies.archive("baby-1")

        e.actions.handle(TimerActionReceiver.ACTION_STOP, id)

        assertNull(e.postedFor(id))
        assertNull(e.timers.snapshot(id))
        assertNull(e.env.db.logEntryDao().getById(id)!!.endAt)
        assertTrue(e.sink.events.none { it.first == "entry_saved" })
    }

    @Test fun restoreWithADeletedBaby_closesTheTimer_andKeepsOthers() = runBlocking {
        val e = NotifEnv(tmp.newFolder(), listOf("Zoe", "Max")).also { n = it }
        val gone = e.timers.startBreast("baby-1", Side.LEFT).id
        val kept = e.timers.startSleep("baby-2").id
        e.env.babies.softDelete("baby-1")
        e.clearAll()

        e.restore.handle(Intent.ACTION_BOOT_COMPLETED)

        assertNull(e.postedFor(gone))
        assertNotNull(e.postedFor(kept))
        assertNull(e.timers.snapshot(gone))
        assertNotNull(e.timers.snapshot(kept))
        assertTrue(e.sink.events.none { it.first == "entry_saved" })
        assertTrue(e.sink.nonFatals.isEmpty())
    }

    @Test fun restoreAfterReboot_withNothingRunning_isAQuietNoOp() = runBlocking {
        val e = env()
        e.restore.handle(Intent.ACTION_BOOT_COMPLETED)
        assertEquals(0, e.posted().size)
        assertTrue(e.sink.nonFatals.isEmpty())
    }

    @Test fun deniedNotificationPermission_timersKeepRunning_andNothingThrows() = runBlocking {
        val e = env()
        shadowOf(e.context as Application).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val id = e.timers.startBreast("baby-1", Side.LEFT).id

        e.notifier.refresh()
        e.restore.handle(Intent.ACTION_BOOT_COMPLETED)

        assertEquals(0, e.posted().size)
        assertNotNull(e.timers.snapshot(id)) // still running, so still shown on Today
        assertEquals(1, e.timers.running("baby-1").size)
        assertTrue(e.sink.nonFatals.isEmpty())
        // The permission policy asks in context, once, and only while not granted.
        assertTrue(NotificationPermissionPolicy.shouldRequestOnTimerStart(sdkInt = 34, alreadyAsked = false, granted = false))
        assertFalse(NotificationPermissionPolicy.shouldRequestOnTimerStart(sdkInt = 34, alreadyAsked = true, granted = false))
        assertTrue(NotificationPermissionPolicy.shouldShowDeniedCard(notificationsEnabled = false, dismissedAt = null, now = T0))
    }

    @Test fun reportedThrowables_carryNoFreeText() = runBlocking {
        val e = env()
        val secret = "Zoe 120 ml wet nappy at night"
        e.notifier.report(IllegalStateException(secret, RuntimeException("note: $secret")))

        val reported = e.sink.nonFatals.single()
        assertEquals(SanitizedThrowable::class.java, reported::class.java)
        assertEquals(IllegalStateException::class.java.name, reported.message)
        assertEquals(RuntimeException::class.java.name, reported.cause!!.message)
        assertFalse(generateSequence(reported) { it.cause }.any { it.message.orEmpty().contains("Zoe") })
    }
}
