package com.postpole.dozelog.timers

import com.postpole.dozelog.data.MIN
import com.postpole.dozelog.data.StartResult
import com.postpole.dozelog.data.T0
import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.data.db.Side
import com.postpole.dozelog.domain.timer.TimerEngine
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

/** The notification buttons, through the same [TimerActions] the receiver calls. */
@RunWith(RobolectricTestRunner::class)
class TimerActionReceiverTest {
    @get:Rule val tmp = TemporaryFolder()

    private var harness: TimerHarness? = null

    private fun harness() = TimerHarness(tmp.newFolder()).also {
        harness = it
        it.addBaby()
    }

    @After fun tearDown() = harness?.close() ?: Unit

    private fun actions(h: TimerHarness) = TimerActions(h.timers, h.notifier)

    private fun posted(h: TimerHarness) = shadowOf(h.manager()).size()

    @Test fun switchSide_closesTheOpenSegmentAndOpensTheOtherSide() = runBlocking {
        val h = harness()
        val id = (h.timers.start("baby-1", EntryType.BREAST, side = Side.LEFT) as StartResult.Started).entryId
        h.advance(5 * MIN)
        actions(h).handle(TimerIntents.ACTION_SWITCH_SIDE, id)
        val segments = h.timer(id)!!.segments
        assertEquals(2, segments.size)
        assertEquals(T0 + 5 * MIN, segments[0].endAt)
        assertEquals(Side.RIGHT, segments[1].side)
        assertNull(segments[1].endAt)
    }

    @Test fun pauseThenResume_areCorrect_andTheNotificationFollows() = runBlocking {
        val h = harness()
        val id = (h.timers.start("baby-1", EntryType.BREAST, side = Side.LEFT) as StartResult.Started).entryId
        val actions = actions(h)
        h.advance(3 * MIN)
        actions.handle(TimerIntents.ACTION_PAUSE, id)
        assertTrue(TimerEngine.snapshot(h.timer(id)!!, h.now).paused)
        assertEquals(1, posted(h))
        h.advance(2 * MIN)
        actions.handle(TimerIntents.ACTION_RESUME, id)
        val snapshot = TimerEngine.snapshot(h.timer(id)!!, h.now)
        assertFalse(snapshot.paused)
        assertEquals(Side.LEFT, snapshot.openSide)
        assertEquals(3 * MIN, snapshot.elapsedMs)
    }

    @Test fun pumpPauseAndResume() = runBlocking {
        val h = harness()
        val id = (h.timers.start("baby-1", EntryType.PUMP) as StartResult.Started).entryId
        val actions = actions(h)
        h.advance(4 * MIN)
        actions.handle(TimerIntents.ACTION_PAUSE, id)
        h.advance(6 * MIN)
        actions.handle(TimerIntents.ACTION_RESUME, id)
        h.advance(2 * MIN)
        assertEquals(6 * MIN, TimerEngine.snapshot(h.timer(id)!!, h.now).elapsedMs)
    }

    @Test fun stopAndSave_setsEndAt_logsEntrySavedWithNoParams_andCancelsTheNotification() = runBlocking {
        val h = harness()
        val id = (h.timers.start("baby-1", EntryType.PUMP) as StartResult.Started).entryId
        h.notifier.refresh()
        assertEquals(1, posted(h))
        h.advance(10 * MIN)

        actions(h).handle(TimerIntents.ACTION_STOP_SAVE, id)

        val saved = h.entry(id)!!
        assertEquals(T0 + 10 * MIN, saved.endAt)
        assertNull(saved.pumpLeftMl) // a pump saved from the notification has no volumes
        val savedEvents = h.sink.events.filter { it.first == "entry_saved" }
        assertEquals(1, savedEvents.size)
        assertEquals(emptyMap<String, Any>(), savedEvents.single().second)
        assertEquals(0, posted(h))
    }

    @Test fun anEntryDeletedElsewhere_isANoOp_andCancelsTheNotification() = runBlocking {
        val h = harness()
        val id = (h.timers.start("baby-1", EntryType.SLEEP) as StartResult.Started).entryId
        h.notifier.refresh()
        assertEquals(1, posted(h))
        h.env.entries.softDelete(id)

        actions(h).handle(TimerIntents.ACTION_STOP_SAVE, id)

        assertEquals(0, posted(h))
        assertNull(h.entry(id)!!.endAt) // not saved
        assertTrue(h.sink.events.none { it.first == "entry_saved" })
    }

    @Test fun anUnknownEntryId_isANoOp() = runBlocking {
        val h = harness()
        actions(h).handle(TimerIntents.ACTION_STOP_SAVE, "missing")
        assertTrue(h.sink.events.isEmpty())
    }
}
