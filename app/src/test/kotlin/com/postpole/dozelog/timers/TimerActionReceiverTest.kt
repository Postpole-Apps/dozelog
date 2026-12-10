package com.postpole.dozelog.timers

import com.postpole.dozelog.data.MIN
import com.postpole.dozelog.data.T0
import com.postpole.dozelog.data.db.PumpMode
import com.postpole.dozelog.data.db.Side
import com.postpole.dozelog.domain.timer.TimerEngine
import com.postpole.dozelog.domain.timer.awaitUntil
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

/** The notification buttons, through the handler the receiver delegates to. */
@RunWith(RobolectricTestRunner::class)
class TimerActionReceiverTest {
    @get:Rule val tmp = TemporaryFolder()
    private var n: NotifEnv? = null

    @After fun tearDown() = n?.close() ?: Unit

    private fun env() = NotifEnv(tmp.newFolder()).also { n = it }

    private fun at(e: NotifEnv, minutes: Long) {
        e.env.clock.nowMs = T0 + minutes * MIN
    }

    @Test fun switchSide_closesTheOpenSegment_andOpensTheOtherSide() = runBlocking {
        val e = env()
        val id = e.timers.startBreast("baby-1", Side.LEFT).id
        at(e, 4)
        e.actions.handle(TimerActionReceiver.ACTION_SWITCH, id)
        val s = e.timers.snapshot(id)!!
        assertEquals(2, s.segments.size)
        assertEquals(T0 + 4 * MIN, s.segments[0].endAt)
        assertEquals(Side.RIGHT, s.segments[1].side)
        assertNull(s.segments[1].endAt)
    }

    @Test fun pauseThenResume_workForABreastfeed() = runBlocking {
        val e = env()
        val id = e.timers.startBreast("baby-1", Side.LEFT).id
        at(e, 3)
        e.actions.handle(TimerActionReceiver.ACTION_TOGGLE_PAUSE, id)
        assertEquals(true, TimerEngine.isPaused(e.timers.snapshot(id)!!))
        assertEquals("Paused · 3m", e.postedFor(id)!!.text())
        at(e, 8)
        e.actions.handle(TimerActionReceiver.ACTION_TOGGLE_PAUSE, id)
        val s = e.timers.snapshot(id)!!
        assertEquals(false, TimerEngine.isPaused(s))
        assertEquals(Side.LEFT, TimerEngine.runningSide(s))
        assertEquals("Left side", e.postedFor(id)!!.text())
    }

    @Test fun pauseThenResume_workForAPump() = runBlocking {
        val e = env()
        val id = e.timers.startPump("baby-1", PumpMode.BOTH).id
        at(e, 5)
        e.actions.handle(TimerActionReceiver.ACTION_TOGGLE_PAUSE, id)
        assertEquals(true, TimerEngine.isPaused(e.timers.snapshot(id)!!))
        at(e, 9)
        e.actions.handle(TimerActionReceiver.ACTION_TOGGLE_PAUSE, id)
        val s = e.timers.snapshot(id)!!
        assertEquals(4 * MIN, s.entry.pausedMs)
        assertEquals(5 * MIN, TimerEngine.elapsedMs(s, e.env.clock.nowMs))
    }

    @Test fun stopAndSave_setsEndAt_logsEntrySavedWithNoParams_andCancelsTheNotification() = runBlocking {
        val e = env()
        val id = e.timers.startBreast("baby-1", Side.LEFT).id
        e.notifier.refresh()
        assertNotNull(e.postedFor(id))
        at(e, 6)

        e.actions.handle(TimerActionReceiver.ACTION_STOP, id)

        assertEquals(T0 + 6 * MIN, e.env.db.logEntryDao().getById(id)!!.endAt)
        awaitUntil("entry_saved") { e.sink.events.any { it.first == "entry_saved" } }
        assertEquals(listOf("entry_saved" to emptyMap<String, Any>()), e.sink.events.toList())
        assertNull(e.postedFor(id))
        assertEquals(0, e.posted().size)
    }

    @Test fun stopAndSave_ofAPump_savesWithoutVolumes() = runBlocking {
        val e = env()
        val id = e.timers.startPump("baby-1", PumpMode.BOTH).id
        at(e, 10)
        e.actions.handle(TimerActionReceiver.ACTION_STOP, id)
        val saved = e.env.db.logEntryDao().getById(id)!!
        assertEquals(T0 + 10 * MIN, saved.endAt)
        assertNull(saved.pumpLeftMl)
        assertNull(saved.pumpRightMl)
    }

    @Test fun anEntryDeletedElsewhere_isANoOp_thatCancelsTheNotification() = runBlocking {
        val e = env()
        val id = e.timers.startBreast("baby-1", Side.LEFT).id
        e.notifier.refresh()
        assertNotNull(e.postedFor(id))

        e.env.entries.softDelete(id) // deleted from History, say
        e.actions.handle(TimerActionReceiver.ACTION_STOP, id)

        assertNull(e.postedFor(id))
        assertEquals(true, e.env.db.logEntryDao().getById(id)!!.deleted)
        assertNull(e.env.db.logEntryDao().getById(id)!!.endAt) // nothing was saved
        assertEquals(emptyList<Any>(), e.sink.events.toList())
    }

    @Test fun aMissingEntryId_orAnUnknownAction_doesNothing() = runBlocking {
        val e = env()
        val id = e.timers.startSleep("baby-1").id
        e.actions.handle(TimerActionReceiver.ACTION_STOP, null)
        e.actions.handle("nonsense", id)
        assertNotNull(e.timers.snapshot(id))
    }
}
