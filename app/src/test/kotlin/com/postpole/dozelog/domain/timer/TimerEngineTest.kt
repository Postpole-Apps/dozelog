package com.postpole.dozelog.domain.timer

import com.postpole.dozelog.data.DbEnv
import com.postpole.dozelog.data.MIN
import com.postpole.dozelog.data.T0
import com.postpole.dozelog.data.TimerRepository
import com.postpole.dozelog.data.baby
import com.postpole.dozelog.data.db.PumpMode
import com.postpole.dozelog.data.db.Side
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Elapsed time is always computed from the stored start, segments and pause marker. */
@RunWith(RobolectricTestRunner::class)
class TimerEngineTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var env: DbEnv

    @Before fun setUp() {
        env = DbEnv(tmp.root)
        runBlocking { env.babies.add(baby()) }
    }

    @After fun tearDown() = env.close()

    private fun at(minutes: Long) {
        env.clock.nowMs = T0 + minutes * MIN
    }

    private fun now() = env.clock.nowMs

    @Test fun breastfeed_leftPausePumpRightLeft_addsUpPerSide() = runBlocking {
        val timers = env.timers
        val id = timers.startBreast("baby-1", Side.LEFT).id // L 0..5
        at(5)
        timers.pause(id)
        at(7) // 2 minutes paused
        timers.tapSide(id, Side.RIGHT) // R 7..14
        at(14)
        timers.tapSide(id, Side.LEFT) // L 14..17
        at(17)
        val s = timers.snapshot(id)!!
        assertEquals(15 * MIN, TimerEngine.elapsedMs(s, now()))
        assertEquals(8 * MIN, TimerEngine.sideMs(s, Side.LEFT, now()))
        assertEquals(7 * MIN, TimerEngine.sideMs(s, Side.RIGHT, now()))
    }

    @Test fun tappingTheRunningSide_doesNothing() = runBlocking {
        val id = env.timers.startBreast("baby-1", Side.LEFT).id
        at(2)
        env.timers.tapSide(id, Side.LEFT)
        assertEquals(1, env.timers.snapshot(id)!!.segments.size)
    }

    @Test fun switchingSideTenTimes_makesTenSegmentsWithCorrectTotals() = runBlocking {
        val timers = env.timers
        val id = timers.startBreast("baby-1", Side.LEFT).id
        repeat(9) { i ->
            at(i + 1L)
            timers.switchSide(id)
        }
        at(10)
        val s = timers.snapshot(id)!!
        assertEquals(10, s.segments.size)
        assertEquals(5 * MIN, TimerEngine.sideMs(s, Side.LEFT, now()))
        assertEquals(5 * MIN, TimerEngine.sideMs(s, Side.RIGHT, now()))
        assertEquals(10 * MIN, TimerEngine.elapsedMs(s, now()))
    }

    @Test fun resume_opensANewSegmentOnTheLastSide() = runBlocking {
        val timers = env.timers
        val id = timers.startBreast("baby-1", Side.RIGHT).id
        at(3)
        timers.pause(id)
        assertEquals(true, TimerEngine.isPaused(timers.snapshot(id)!!))
        at(5)
        timers.resume(id)
        val s = timers.snapshot(id)!!
        assertEquals(Side.RIGHT, TimerEngine.runningSide(s))
        at(9)
        assertEquals(7 * MIN, TimerEngine.elapsedMs(timers.snapshot(id)!!, now()))
    }

    @Test fun recreatingTheEngineFromRoomMidRun_givesTheSameElapsed() = runBlocking {
        val id = env.timers.startBreast("baby-1", Side.LEFT).id
        at(4)
        env.timers.tapSide(id, Side.RIGHT)
        at(9)
        val before = TimerEngine.elapsedMs(env.timers.snapshot(id)!!, now())
        val reborn = env.timerRepo(seed = 99) // a new process: nothing in memory
        assertEquals(before, TimerEngine.elapsedMs(reborn.snapshot(id)!!, now()))
        assertEquals(9 * MIN, before)
    }

    @Test fun pump_pausedFourMinutesInATwentyMinuteRun_is16Minutes_andBothCountsOnce() = runBlocking {
        val timers = env.timers
        val id = timers.startPump("baby-1", PumpMode.BOTH).id
        at(8)
        timers.pause(id)
        assertEquals(now(), env.settingsStore.data.first()[TimerRepository.pausedKey(id)])
        at(12) // 4 minutes paused
        assertEquals(8 * MIN, TimerEngine.elapsedMs(timers.snapshot(id)!!, now()))
        timers.resume(id)
        assertNull(env.settingsStore.data.first()[TimerRepository.pausedKey(id)])
        at(20)
        val s = timers.snapshot(id)!!
        assertEquals(4 * MIN, s.entry.pausedMs)
        assertEquals(16 * MIN, TimerEngine.elapsedMs(s, now()))

        val saved = timers.stop(id)!!
        assertEquals(PumpMode.BOTH, saved.pumpMode)
        assertEquals(16 * MIN, saved.endAt!! - saved.startAt - saved.pausedMs)
    }

    @Test fun stoppingAPausedPump_countsThePauseUpToTheEnd() = runBlocking {
        val timers = env.timers
        val id = timers.startPump("baby-1", PumpMode.LEFT).id
        at(10)
        timers.pause(id)
        at(15)
        val saved = timers.stop(id)!!
        assertEquals(5 * MIN, saved.pausedMs)
        assertEquals(10 * MIN, saved.endAt!! - saved.startAt - saved.pausedMs)
        assertNull(env.settingsStore.data.first()[TimerRepository.pausedKey(id)])
    }

    @Test fun sleep_isStartToNow() = runBlocking {
        val id = env.timers.startSleep("baby-1").id
        at(90)
        assertEquals(90 * MIN, TimerEngine.elapsedMs(env.timers.snapshot(id)!!, now()))
    }

    @Test fun aClockMovedBack_clampsElapsedToZero() = runBlocking {
        val id = env.timers.startSleep("baby-1").id
        val s = env.timers.snapshot(id)!!
        assertEquals(0L, TimerEngine.elapsedMs(s, T0 - 5 * MIN))
        assertEquals(true, TimerEngine.isForgotten(s, T0 - 5 * MIN))
    }

    @Test fun aPausedTimer_isRunningForObserveAnyRunning() = runBlocking {
        assertEquals(false, env.entries.observeAnyRunning().first())
        val breast = env.timers.startBreast("baby-1", Side.LEFT).id
        env.timers.pause(breast)
        assertEquals(true, TimerEngine.isPaused(env.timers.snapshot(breast)!!))
        assertEquals(true, env.entries.observeAnyRunning().first())

        env.timers.stop(breast)
        assertEquals(false, env.entries.observeAnyRunning().first())

        val pump = env.timers.startPump("baby-1", PumpMode.RIGHT).id
        env.timers.pause(pump)
        assertEquals(true, env.entries.observeAnyRunning().first())
        env.timers.discard(pump)
        assertEquals(false, env.entries.observeAnyRunning().first())
    }

    @Test fun stop_savesEndAtAndClosesTheOpenSegment() = runBlocking {
        val id = env.timers.startBreast("baby-1", Side.LEFT).id
        at(6)
        val saved = env.timers.stop(id)!!
        assertEquals(now(), saved.endAt)
        assertNull(env.timers.snapshot(id))
        assertNotNull(env.db.breastSegmentDao().forEntry(id).single().endAt)
    }

    @Test fun discard_softDeletesTheEntryAndItsSegments() = runBlocking {
        val id = env.timers.startBreast("baby-1", Side.LEFT).id
        env.timers.discard(id)
        assertNull(env.timers.snapshot(id))
        assertEquals(true, env.db.logEntryDao().getById(id)!!.deleted)
        assertEquals(emptyList<Any>(), env.db.breastSegmentDao().forEntry(id))
    }
}
