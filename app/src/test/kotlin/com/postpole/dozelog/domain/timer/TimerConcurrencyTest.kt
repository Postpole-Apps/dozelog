package com.postpole.dozelog.domain.timer

import com.postpole.dozelog.data.db.PumpMode
import com.postpole.dozelog.data.db.Side
import kotlinx.coroutines.flow.first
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

/** One feed-or-pump timer and one sleep timer may run per baby. */
@RunWith(RobolectricTestRunner::class)
class TimerConcurrencyTest {
    @get:Rule val tmp = TemporaryFolder()
    private var harness: TimerVmHarness? = null

    @After fun tearDown() = harness?.close() ?: Unit

    private fun harness(kind: TimerKind) = TimerVmHarness(tmp.newFolder(), kind).also { harness = it }

    @Test fun aFeedAndASleepForOneBaby_areAllowed() = runBlocking {
        val h = harness(TimerKind.SLEEP)
        h.timers.startBreast(h.babyId, Side.LEFT)
        assertEquals(StartDecision.Start, TimerEngine.startDecision(TimerKind.SLEEP, h.running()))

        h.vm.startSleep()
        awaitUntil("the sleep timer to start") { h.running().size == 2 }
        assertEquals(setOf(TimerKind.BREAST, TimerKind.SLEEP), h.running().map { it.kind }.toSet())
    }

    @Test fun aSecondSleepForTheSameBaby_isNotStarted() = runBlocking {
        val h = harness(TimerKind.SLEEP)
        h.timers.startSleep(h.babyId)
        assertTrue(TimerEngine.startDecision(TimerKind.SLEEP, h.running()) is StartDecision.AlreadyRunning)
        h.vm.startSleep()
        Thread.sleep(200) // nothing to wait for: assert the count stays 1
        assertEquals(1, h.running().size)
    }

    @Test fun aPumpWhileABreastfeedRuns_asks_andStopAndSaveSavesTheFirstThenStartsTheSecond() = runBlocking {
        val h = harness(TimerKind.PUMP)
        val breast = h.timers.startBreast(h.babyId, Side.LEFT)
        h.vm.setPumpMode(PumpMode.LEFT)
        h.vm.startPump()

        awaitUntil("the replace dialog") { h.vm.state.value.replace != null }
        val request = h.vm.state.value.replace!!
        assertEquals(breast.id, request.running.id)
        assertEquals(listOf(TimerKind.BREAST), h.running().map { it.kind }) // nothing new started yet

        h.vm.confirmReplace()
        awaitUntil("the pump to start") { h.running().map { it.kind } == listOf(TimerKind.PUMP) }
        assertNull(h.vm.state.value.replace)
        val saved = h.env.db.logEntryDao().getById(breast.id)!!
        assertNotNull(saved.endAt) // the first was saved
        val pump = h.running().single()
        assertTrue(saved.endAt!! <= pump.entry.startAt)
        assertEquals(PumpMode.LEFT, pump.entry.pumpMode)
        awaitUntil("entry_saved") { h.sink.events.count { it.first == "entry_saved" } == 1 }
    }

    @Test fun aSecondFeedTimer_asks_whateverTheTypeOfTheRunningOne() = runBlocking {
        val h = harness(TimerKind.BREAST)
        h.timers.startPump(h.babyId, PumpMode.BOTH)
        h.vm.onSide(Side.RIGHT)
        awaitUntil("the replace dialog") { h.vm.state.value.replace != null }
        assertEquals(TimerKind.PUMP, h.vm.state.value.replace!!.running.kind)
    }

    @Test fun cancelKeepsTheFirstTimerRunning() = runBlocking {
        val h = harness(TimerKind.BREAST)
        h.timers.startPump(h.babyId, PumpMode.BOTH)
        h.vm.onSide(Side.LEFT)
        awaitUntil("the replace dialog") { h.vm.state.value.replace != null }
        h.vm.cancelReplace()
        awaitUntil("the dialog to close") { h.vm.state.value.replace == null }
        assertEquals(listOf(TimerKind.PUMP), h.running().map { it.kind })
    }

    @Test fun twoBabies_eachGetTheirOwnSleepTimer() = runBlocking {
        val h = harness(TimerKind.SLEEP)
        h.env.babies.add(com.postpole.dozelog.data.baby("baby-2"))
        h.timers.startSleep("baby-1")
        h.timers.startSleep("baby-2")
        val all = h.timers.observeRunning().first()
        assertEquals(2, all.size)
        // Each baby is decided on its own running timers.
        assertTrue(TimerEngine.startDecision(TimerKind.SLEEP, all.filter { it.babyId == "baby-1" }) is StartDecision.AlreadyRunning)
        assertEquals(StartDecision.Start, TimerEngine.startDecision(TimerKind.SLEEP, all.filter { it.babyId == "baby-3" }))
    }
}
