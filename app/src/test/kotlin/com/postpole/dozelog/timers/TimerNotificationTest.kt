package com.postpole.dozelog.timers

import android.app.Notification
import android.app.NotificationManager
import com.postpole.dozelog.data.MIN
import com.postpole.dozelog.data.StartResult
import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.data.db.PumpMode
import com.postpole.dozelog.data.db.Side
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class TimerNotificationTest {
    @get:Rule val tmp = TemporaryFolder()

    private var harness: TimerHarness? = null

    private fun harness(name: String = "Zelda") = TimerHarness(tmp.newFolder()).also {
        harness = it
        it.addBaby(name = name)
    }

    @After fun tearDown() = harness?.close() ?: Unit

    private fun start(h: TimerHarness, type: EntryType, side: Side? = null, mode: PumpMode? = null, baby: String = "baby-1") =
        runBlocking { (h.timers.start(baby, type, side, mode) as StartResult.Started).entryId }

    private fun Notification.title() = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()

    private fun Notification.text() = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()

    private fun Notification.actionTitles() = actions.orEmpty().map { it.title.toString() }

    @Test fun channel_isLowImportance_silent_andWithoutBadge() {
        val h = harness()
        h.notifier.ensureChannel()
        val channel = h.manager().getNotificationChannel(TimerNotifier.CHANNEL_ID)
        assertEquals("timers", channel.id)
        assertEquals(NotificationManager.IMPORTANCE_LOW, channel.importance)
        assertNull(channel.sound)
        assertFalse(channel.shouldVibrate())
        assertFalse(channel.canShowBadge())
        assertEquals("Timers", channel.name.toString())
    }

    @Test fun runningTimer_isOngoing_withTheChronometerOnAtNowMinusElapsed() {
        val h = harness()
        val id = start(h, EntryType.BREAST, Side.LEFT)
        h.advance(12 * MIN)
        val n = h.notifier.build(h.timer(id)!!, initial = null, now = h.now)
        assertTrue(n.flags and Notification.FLAG_ONGOING_EVENT != 0)
        assertTrue(n.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0)
        assertTrue(n.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER))
        assertEquals(h.now - 12 * MIN, n.`when`)
        assertEquals(Notification.CATEGORY_STOPWATCH, n.category)
        assertEquals(Notification.VISIBILITY_PRIVATE, n.visibility)
        assertEquals("Breastfeed", n.title())
        assertEquals("Left side", n.text())
    }

    @Test fun pausedTimer_turnsTheChronometerOff_andShowsThePausedText() {
        val h = harness()
        val id = start(h, EntryType.BREAST, Side.LEFT)
        h.advance(12 * MIN)
        runBlocking { h.timers.pause(id) }
        h.advance(5 * MIN)
        val n = h.notifier.build(h.timer(id)!!, initial = null, now = h.now)
        assertFalse(n.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER))
        assertEquals("Paused · 12m", n.text())
    }

    @Test fun pumpPaused_alsoShowsThePausedText() {
        val h = harness()
        val id = start(h, EntryType.PUMP, mode = PumpMode.BOTH)
        h.advance(8 * MIN)
        runBlocking { h.timers.pause(id) }
        val n = h.notifier.build(h.timer(id)!!, null, h.now)
        assertFalse(n.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER))
        assertEquals("Paused · 8m", n.text())
    }

    @Test fun theLockScreenVersion_saysTimerRunning_withNoTextNoInitialNoActions() {
        val h = harness()
        val id = start(h, EntryType.BREAST, Side.RIGHT)
        val n = h.notifier.build(h.timer(id)!!, initial = "Z", now = h.now)
        val public = n.publicVersion!!
        assertEquals("Timer running", public.title())
        assertNull(public.text())
        assertTrue(public.actions.orEmpty().isEmpty())
        assertFalse(public.title()!!.contains("Z"))
    }

    @Test fun theText_neverContainsTheBabysName() {
        val h = harness(name = "Zelda")
        val id = start(h, EntryType.BREAST, Side.LEFT)
        val n = h.notifier.build(h.timer(id)!!, initial = null, now = h.now)
        val all = listOfNotNull(n.title(), n.text(), n.publicVersion!!.title(), n.publicVersion!!.text()) + n.actionTitles()
        assertTrue(all.none { it.contains("Zelda", ignoreCase = true) })
    }

    @Test fun withTwoBabies_theTitleCarriesTheInitial_neverTheName() {
        val h = harness(name = "Zelda")
        h.addBaby("baby-2", "Nova")
        start(h, EntryType.BREAST, Side.LEFT, baby = "baby-1")
        start(h, EntryType.SLEEP, baby = "baby-2")
        runBlocking { h.notifier.refresh() }
        val posted = shadowOf(h.manager()).allNotifications.map { it.title() }
        assertEquals(setOf("Breastfeed · Z", "Sleep · N"), posted.toSet())
        assertTrue(shadowOf(h.manager()).allNotifications.none { n -> listOfNotNull(n.title(), n.text()).any { "Zelda" in it || "Nova" in it } })
    }

    @Test fun withOneBaby_thereIsNoInitial() {
        val h = harness(name = "Zelda")
        start(h, EntryType.BREAST, Side.LEFT)
        runBlocking { h.notifier.refresh() }
        assertEquals(listOf("Breastfeed"), shadowOf(h.manager()).allNotifications.map { it.title() })
    }

    @Test fun theActionsMatchTheType() {
        val h = harness()
        val breast = start(h, EntryType.BREAST, Side.LEFT)
        assertEquals(
            listOf("Switch side", "Pause", "Stop & save"),
            h.notifier.build(h.timer(breast)!!, null, h.now).actionTitles(),
        )
        runBlocking { h.timers.pause(breast) }
        assertEquals(
            listOf("Switch side", "Resume", "Stop & save"),
            h.notifier.build(h.timer(breast)!!, null, h.now).actionTitles(),
        )
    }

    @Test fun pumpAndSleepActions() {
        val h = harness()
        val pump = start(h, EntryType.PUMP)
        val sleep = start(h, EntryType.SLEEP)
        assertEquals(listOf("Pause", "Stop & save"), h.notifier.build(h.timer(pump)!!, null, h.now).actionTitles())
        assertEquals(listOf("Stop & save"), h.notifier.build(h.timer(sleep)!!, null, h.now).actionTitles())
    }

    @Test fun theForgottenHint_replacesTheText() {
        val h = harness()
        val id = start(h, EntryType.SLEEP)
        h.advance(14 * 60 * MIN)
        assertEquals("Still running?", h.notifier.build(h.timer(id)!!, null, h.now).text())
    }
}
