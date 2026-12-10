package com.postpole.dozelog.timers

import android.app.Notification
import android.app.NotificationManager
import com.postpole.dozelog.data.HOUR
import com.postpole.dozelog.data.MIN
import com.postpole.dozelog.data.T0
import com.postpole.dozelog.data.db.PumpMode
import com.postpole.dozelog.data.db.Side
import com.postpole.dozelog.domain.timer.TimerEngine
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

@RunWith(RobolectricTestRunner::class)
class TimerNotificationTest {
    @get:Rule val tmp = TemporaryFolder()
    private var n: NotifEnv? = null

    @After fun tearDown() = n?.close() ?: Unit

    private fun env(names: List<String> = listOf("Zoe")) = NotifEnv(tmp.newFolder(), names).also { n = it }

    @Test fun channel_isLow_silent_andWithoutBadge() {
        val e = env()
        e.notifier.ensureChannel()
        val channel = e.manager.getNotificationChannel("timers")
        assertNotNull(channel)
        assertEquals(NotificationManager.IMPORTANCE_LOW, channel.importance)
        assertNull(channel.sound)
        assertFalse(channel.shouldVibrate())
        assertFalse(channel.canShowBadge())
        assertEquals("Timers", channel.name.toString())
    }

    @Test fun runningNotification_isOngoing_withTheChronometerSetToNowMinusElapsed() = runBlocking {
        val e = env()
        val entry = e.timers.startBreast("baby-1", Side.LEFT)
        e.env.clock.nowMs = T0 + 7 * MIN
        val s = e.timers.snapshot(entry.id)!!
        val notification = e.notifier.build(s, e.env.clock.nowMs, initial = null)

        assertTrue(notification.flags and Notification.FLAG_ONGOING_EVENT != 0)
        assertTrue(notification.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0)
        assertTrue(notification.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER))
        assertEquals(e.env.clock.nowMs - 7 * MIN, notification.`when`)
        assertEquals(Notification.CATEGORY_STOPWATCH, notification.category)
        assertEquals("Breastfeed", notification.title())
        assertEquals("Left side", notification.text())
        assertEquals(Notification.VISIBILITY_PRIVATE, notification.visibility)
        assertNotNull(notification.contentIntent)
    }

    @Test fun whenIsElapsed_notStart_afterAPause() = runBlocking {
        val e = env()
        val entry = e.timers.startBreast("baby-1", Side.LEFT)
        e.env.clock.nowMs = T0 + 5 * MIN
        e.timers.pause(entry.id)
        e.env.clock.nowMs = T0 + 9 * MIN
        e.timers.resume(entry.id)
        e.env.clock.nowMs = T0 + 11 * MIN
        val s = e.timers.snapshot(entry.id)!!
        val notification = e.notifier.build(s, e.env.clock.nowMs, null)
        assertEquals(e.env.clock.nowMs - TimerEngine.elapsedMs(s, e.env.clock.nowMs), notification.`when`)
        assertEquals(7 * MIN, TimerEngine.elapsedMs(s, e.env.clock.nowMs))
    }

    @Test fun pausedNotification_hasNoChronometer_andTheElapsedInTheText() = runBlocking {
        val e = env()
        val entry = e.timers.startBreast("baby-1", Side.RIGHT)
        e.env.clock.nowMs = T0 + 12 * MIN
        e.timers.pause(entry.id)
        val notification = e.notifier.build(e.timers.snapshot(entry.id)!!, e.env.clock.nowMs, null)
        assertFalse(notification.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER))
        assertEquals("Paused · 12m", notification.text())
        assertTrue(notification.flags and Notification.FLAG_ONGOING_EVENT != 0)
    }

    @Test fun lockScreenVersion_isTimerRunning_withNoTextInitialOrActions() = runBlocking {
        val e = env(listOf("Zoe", "Max"))
        val entry = e.timers.startBreast("baby-1", Side.LEFT)
        val notification = e.notifier.build(e.timers.snapshot(entry.id)!!, e.env.clock.nowMs, initial = "Z")
        val public = notification.publicVersion
        assertNotNull(public)
        assertEquals("Timer running", public.title())
        assertNull(public.text())
        assertTrue(public.actions.isNullOrEmpty())
        assertFalse(public.title().orEmpty().contains("Z"))
    }

    @Test fun text_neverContainsTheBabyName_andTwoBabiesAddTheInitial() = runBlocking {
        val e = env(listOf("Zoe", "Max"))
        val first = e.timers.startBreast("baby-1", Side.LEFT)
        val second = e.timers.startSleep("baby-2")
        e.notifier.refresh()

        val one = e.postedFor(first.id)!!
        val two = e.postedFor(second.id)!!
        assertEquals("Breastfeed · Z", one.title())
        assertEquals("Sleep · M", two.title())
        for (notification in listOf(one, two)) {
            val everything = listOf(notification.title(), notification.text(), notification.publicVersion.title()).joinToString(" ")
            assertFalse(everything.contains("Zoe"))
            assertFalse(everything.contains("Max"))
        }
    }

    @Test fun oneBaby_hasNoInitial() = runBlocking {
        val e = env()
        val entry = e.timers.startBreast("baby-1", Side.LEFT)
        e.notifier.refresh()
        assertEquals("Breastfeed", e.postedFor(entry.id)!!.title())
    }

    @Test fun actionsMatchTheType() = runBlocking {
        val e = env()
        val breast = e.timers.startBreast("baby-1", Side.LEFT)
        val pump = e.timers.startPump("baby-1", PumpMode.BOTH)
        val sleep = e.timers.startSleep("baby-1")
        fun actions(id: String) = e.notifier.build(runBlocking { e.timers.snapshot(id)!! }, e.env.clock.nowMs, null).actionTitles()

        assertEquals(listOf("Switch side", "Pause", "Stop & save"), actions(breast.id))
        assertEquals(listOf("Pause", "Stop & save"), actions(pump.id))
        assertEquals(listOf("Stop & save"), actions(sleep.id))

        e.timers.pause(breast.id)
        assertEquals(listOf("Switch side", "Resume", "Stop & save"), actions(breast.id))
    }

    @Test fun forgottenTimer_showsTheHintInTheText() = runBlocking {
        val e = env()
        val entry = e.timers.startBreast("baby-1", Side.LEFT)
        e.env.clock.nowMs = T0 + 4 * HOUR
        val notification = e.notifier.build(e.timers.snapshot(entry.id)!!, e.env.clock.nowMs, null)
        assertEquals("Still running?", notification.text())
    }

    @Test fun render_postsOnePerRunningTimer_andCancelsTheOnesThatStopped() = runBlocking {
        val e = env()
        val a = e.timers.startBreast("baby-1", Side.LEFT)
        val b = e.timers.startSleep("baby-1")
        e.notifier.refresh()
        assertEquals(2, e.posted().size)

        e.timers.stop(a.id)
        e.notifier.refresh()
        assertEquals(1, e.posted().size)
        assertNull(e.postedFor(a.id))
        assertNotNull(e.postedFor(b.id))
    }

    @Test fun render_setsTheTimerRunningCrashKey() = runBlocking {
        val e = env()
        e.notifier.refresh()
        e.timers.startSleep("baby-1")
        e.notifier.refresh()
        assertEquals(listOf("timer_running" to false, "timer_running" to true), e.sink.crashKeys.toList())
    }
}
