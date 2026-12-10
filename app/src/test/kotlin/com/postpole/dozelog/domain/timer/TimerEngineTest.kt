package com.postpole.dozelog.domain.timer

import com.postpole.dozelog.data.MIN
import com.postpole.dozelog.data.StartResult
import com.postpole.dozelog.data.StopDetails
import com.postpole.dozelog.data.T0
import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.data.db.PumpMode
import com.postpole.dozelog.data.db.Side
import com.postpole.dozelog.timers.TimerHarness
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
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

@RunWith(RobolectricTestRunner::class)
class TimerEngineTest {
    @get:Rule val tmp = TemporaryFolder()

    private var harness: TimerHarness? = null

    private fun harness() = TimerHarness(tmp.newFolder()).also {
        harness = it
        it.addBaby()
    }

    @After fun tearDown() = harness?.close() ?: Unit

    private fun startedId(result: StartResult) = (result as StartResult.Started).entryId

    @Test fun breastfeed_leftPauseRightLeft_addsUpPerSide() = runBlocking {
        val h = harness()
        val id = startedId(h.timers.start("baby-1", EntryType.BREAST, side = Side.LEFT))
        h.advance(5 * MIN)
        h.timers.pause(id)
        h.advance(2 * MIN)
        h.timers.tapSide(id, Side.RIGHT) // while paused: opens the right side
        h.advance(7 * MIN)
        h.timers.tapSide(id, Side.LEFT)
        h.advance(3 * MIN)

        val snapshot = TimerEngine.snapshot(h.timer(id)!!, h.now)
        assertEquals(15 * MIN, snapshot.elapsedMs)
        assertEquals(8 * MIN, snapshot.leftMs)
        assertEquals(7 * MIN, snapshot.rightMs)
        assertEquals(Side.LEFT, snapshot.openSide)
        assertFalse(snapshot.paused)
        assertEquals(3, h.timer(id)!!.segments.size) // L and R closed, L open
    }

    @Test fun breastfeed_tappingTheRunningSideDoesNothing() = runBlocking {
        val h = harness()
        val id = startedId(h.timers.start("baby-1", EntryType.BREAST, side = Side.LEFT))
        h.advance(MIN)
        h.timers.tapSide(id, Side.LEFT)
        assertEquals(1, h.timer(id)!!.segments.size)
    }

    @Test fun breastfeed_switchSideTenTimes_makesTenSegments() = runBlocking {
        val h = harness()
        val id = startedId(h.timers.start("baby-1", EntryType.BREAST, side = Side.LEFT))
        repeat(10) {
            h.advance(MIN)
            h.timers.switchSide(id)
        }
        h.advance(MIN)
        val timer = h.timer(id)!!
        assertEquals(11, timer.segments.size) // the first run plus ten switches
        val snapshot = TimerEngine.snapshot(timer, h.now)
        assertEquals(11 * MIN, snapshot.elapsedMs)
        assertEquals(6 * MIN, snapshot.leftMs)
        assertEquals(5 * MIN, snapshot.rightMs)
    }

    @Test fun breastfeed_resumeOpensTheLastSide() = runBlocking {
        val h = harness()
        val id = startedId(h.timers.start("baby-1", EntryType.BREAST, side = Side.RIGHT))
        h.advance(4 * MIN)
        h.timers.pause(id)
        assertTrue(TimerEngine.snapshot(h.timer(id)!!, h.now).paused)
        h.advance(3 * MIN)
        h.timers.resume(id)
        h.advance(MIN)
        val snapshot = TimerEngine.snapshot(h.timer(id)!!, h.now)
        assertEquals(Side.RIGHT, snapshot.openSide)
        assertEquals(5 * MIN, snapshot.elapsedMs)
    }

    @Test fun recreatingTheEngineFromRoomMidRun_givesTheSameElapsed() = runBlocking {
        val h = harness()
        val id = startedId(h.timers.start("baby-1", EntryType.BREAST, side = Side.LEFT))
        h.advance(5 * MIN)
        h.timers.tapSide(id, Side.RIGHT)
        h.advance(6 * MIN)
        val before = TimerEngine.snapshot(h.timer(id)!!, h.now)

        val fresh = h.newTimers() // what a new process builds: nothing in memory, everything from Room
        val after = TimerEngine.snapshot(fresh.get(id)!!, h.now)
        assertEquals(before, after)
        assertEquals(11 * MIN, after.elapsedMs)
    }

    @Test fun pump_pauseFourMinutesInATwentyMinuteRun_is16Minutes_andBothCountsOnce() = runBlocking {
        val h = harness()
        val id = startedId(h.timers.start("baby-1", EntryType.PUMP, pumpMode = PumpMode.BOTH))
        h.advance(8 * MIN)
        h.timers.pause(id)
        assertNotNull(h.timer(id)!!.pausedAt)
        h.advance(4 * MIN)
        h.timers.resume(id)
        assertEquals(4 * MIN, h.timer(id)!!.entry.pausedMs)
        assertEquals(null, h.timer(id)!!.pausedAt)
        h.advance(8 * MIN)

        val snapshot = TimerEngine.snapshot(h.timer(id)!!, h.now)
        assertEquals(16 * MIN, snapshot.elapsedMs)
        assertEquals(PumpMode.BOTH, h.timer(id)!!.entry.pumpMode)

        assertTrue(h.timers.stop(id, StopDetails(pumpTotalMl = 90.0)))
        val saved = h.entry(id)!!
        assertEquals(T0 + 20 * MIN, saved.endAt)
        assertEquals(16 * MIN, saved.endAt!! - saved.startAt - saved.pausedMs) // both sides: one duration, not two
        assertEquals(90.0, saved.amountMl!!, 0.0)
    }

    @Test fun pump_whilePausedTheElapsedStandsStill() = runBlocking {
        val h = harness()
        val id = startedId(h.timers.start("baby-1", EntryType.PUMP, pumpMode = PumpMode.LEFT))
        h.advance(5 * MIN)
        h.timers.pause(id)
        h.advance(30 * MIN)
        val snapshot = TimerEngine.snapshot(h.timer(id)!!, h.now)
        assertEquals(5 * MIN, snapshot.elapsedMs)
        assertTrue(snapshot.paused)
    }

    @Test fun aPausedTimerIsRunningForObserveAnyRunning() = runBlocking {
        val h = harness()
        assertFalse(h.env.entries.observeAnyRunning().first())
        val breast = startedId(h.timers.start("baby-1", EntryType.BREAST, side = Side.LEFT))
        h.timers.pause(breast)
        assertTrue(h.env.entries.observeAnyRunning().first()) // paused breastfeed: endAt is still null
        h.timers.stop(breast)
        assertFalse(h.env.entries.observeAnyRunning().first())

        val pump = startedId(h.timers.start("baby-1", EntryType.PUMP))
        h.timers.pause(pump)
        assertTrue(h.env.entries.observeAnyRunning().first())
    }

    @Test fun clockSetBack_clampsElapsedToZero_andShowsTheHint() = runBlocking {
        val h = harness()
        val id = startedId(h.timers.start("baby-1", EntryType.SLEEP))
        val snapshot = TimerEngine.snapshot(h.timer(id)!!, h.now - 10 * MIN)
        assertEquals(0L, snapshot.elapsedMs)
        assertTrue(snapshot.hint)
    }

    @Test fun sleep_saveStoresPlaceAndNote_andTelemetryHasNoParams() = runBlocking {
        val h = harness()
        val id = startedId(h.timers.start("baby-1", EntryType.SLEEP))
        h.advance(90 * MIN)
        assertTrue(h.timers.stop(id, StopDetails(sleepPlace = com.postpole.dozelog.data.db.SleepPlace.CRIB, note = " warm ")))
        val saved = h.entry(id)!!
        assertEquals(T0 + 90 * MIN, saved.endAt)
        assertEquals(com.postpole.dozelog.data.db.SleepPlace.CRIB, saved.sleepPlace)
        assertEquals("warm", saved.note)
        assertEquals(listOf("entry_saved"), h.sink.events.map { it.first })
        assertEquals(emptyMap<String, Any>(), h.sink.events.single().second)
        assertEquals(listOf("timer_start", "timer_stop"), h.sink.breadcrumbs)
    }

    @Test fun discard_softDeletesTheEntryAndItsSegments() = runBlocking {
        val h = harness()
        val id = startedId(h.timers.start("baby-1", EntryType.BREAST, side = Side.LEFT))
        h.timers.discard(id)
        assertTrue(h.entry(id)!!.deleted)
        assertTrue(h.running().isEmpty())
        assertEquals(emptyList<Any>(), h.env.db.breastSegmentDao().forEntry(id))
    }
}
