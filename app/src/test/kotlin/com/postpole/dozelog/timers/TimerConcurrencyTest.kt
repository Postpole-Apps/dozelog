package com.postpole.dozelog.timers

import com.postpole.dozelog.data.MIN
import com.postpole.dozelog.data.StartResult
import com.postpole.dozelog.data.T0
import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.data.db.Side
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

@RunWith(RobolectricTestRunner::class)
class TimerConcurrencyTest {
    @get:Rule val tmp = TemporaryFolder()

    private var harness: TimerHarness? = null

    private fun harness() = TimerHarness(tmp.newFolder()).also {
        harness = it
        it.addBaby()
    }

    @After fun tearDown() = harness?.close() ?: Unit

    @Test fun aFeedAndASleepForOneBaby_runTogether() = runBlocking {
        val h = harness()
        assertTrue(h.timers.start("baby-1", EntryType.BREAST, side = Side.LEFT) is StartResult.Started)
        assertTrue(h.timers.start("baby-1", EntryType.SLEEP) is StartResult.Started)
        assertEquals(setOf(EntryType.BREAST, EntryType.SLEEP), h.running().map { it.entry.type }.toSet())
    }

    @Test fun twoBabies_eachRunASleep() = runBlocking {
        val h = harness()
        h.addBaby("baby-2", "Other")
        assertTrue(h.timers.start("baby-1", EntryType.SLEEP) is StartResult.Started)
        assertTrue(h.timers.start("baby-2", EntryType.SLEEP) is StartResult.Started)
        assertEquals(2, h.running().size)
    }

    @Test fun aPumpWhileABreastfeedRuns_conflicts() = runBlocking {
        val h = harness()
        val breast = (h.timers.start("baby-1", EntryType.BREAST, side = Side.LEFT) as StartResult.Started).entryId
        val result = h.timers.start("baby-1", EntryType.PUMP)
        assertEquals(StartResult.Conflict(breast), result)
        assertEquals(1, h.running().size) // nothing was started
    }

    @Test fun theSecondFeedAsks_andStopAndSaveSavesTheFirstBeforeStartingTheSecond() {
        val h = harness()
        val vm = h.viewModel(EntryType.PUMP)
        val breast = runBlocking { (h.timers.start("baby-1", EntryType.BREAST, side = Side.LEFT) as StartResult.Started).entryId }
        h.advance(6 * MIN)

        vm.start() // a pump while the breastfeed runs: the dialog state
        val asked = h.await(vm) { it.replace != null }
        assertNotNull(asked.replace)
        assertNull(h.entry(breast)!!.endAt) // still running: nothing happens before the answer
        assertEquals(1, h.running().size)

        vm.confirmReplace()
        val state = h.await(vm) { it.timer != null }
        assertEquals(EntryType.PUMP, state.timer!!.entry.type)
        assertNull(state.replace)
        assertEquals(T0 + 6 * MIN, h.entry(breast)!!.endAt) // the first was saved, at the time of the answer
        assertEquals(listOf(EntryType.PUMP), h.running().map { it.entry.type })
        assertTrue(h.sink.events.count { it.first == "entry_saved" } == 1)
    }

    @Test fun cancelKeepsTheFirstTimerRunning() {
        val h = harness()
        val vm = h.viewModel(EntryType.PUMP)
        runBlocking { h.timers.start("baby-1", EntryType.BREAST, side = Side.LEFT) }
        vm.start()
        h.await(vm) { it.replace != null }
        vm.cancelReplace()
        h.await(vm) { it.replace == null }
        assertEquals(listOf(EntryType.BREAST), h.running().map { it.entry.type })
    }

    @Test fun aBreastfeedWhileAPumpRuns_alsoAsks() {
        val h = harness()
        runBlocking { h.timers.start("baby-1", EntryType.PUMP) }
        val vm = h.viewModel(EntryType.BREAST)
        vm.tapSide(Side.RIGHT)
        assertNotNull(h.await(vm) { it.replace != null }.replace)
    }
}
