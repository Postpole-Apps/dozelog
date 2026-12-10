package com.postpole.dozelog.domain.timer

import com.postpole.dozelog.data.HOUR
import com.postpole.dozelog.data.MIN
import com.postpole.dozelog.data.StartResult
import com.postpole.dozelog.data.T0
import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.data.db.Side
import com.postpole.dozelog.timers.TimerHarness
import com.postpole.dozelog.ui.timer.StopSheet
import kotlinx.coroutines.flow.first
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
import java.time.LocalTime
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
class ForgottenTimerTest {
    @get:Rule val tmp = TemporaryFolder()

    private var harness: TimerHarness? = null

    private fun harness() = TimerHarness(tmp.newFolder()).also {
        harness = it
        it.addBaby()
    }

    @After fun tearDown() = harness?.close() ?: Unit

    @Test fun feedHint_startsAtExactlyFourHours() {
        assertFalse(TimerEngine.hint(EntryType.BREAST, T0, T0 + 4 * HOUR - MIN)) // 3 h 59 m
        assertTrue(TimerEngine.hint(EntryType.BREAST, T0, T0 + 4 * HOUR)) // 4 h 0 m
        assertTrue(TimerEngine.hint(EntryType.PUMP, T0, T0 + 4 * HOUR + MIN))
        assertFalse(TimerEngine.hint(EntryType.PUMP, T0, T0 + 4 * HOUR - 1))
    }

    @Test fun sleepHint_startsAtExactlyFourteenHours() {
        assertFalse(TimerEngine.hint(EntryType.SLEEP, T0, T0 + 14 * HOUR - MIN)) // 13 h 59 m
        assertTrue(TimerEngine.hint(EntryType.SLEEP, T0, T0 + 14 * HOUR)) // 14 h 0 m
        assertFalse(TimerEngine.hint(EntryType.SLEEP, T0, T0 + 4 * HOUR)) // a sleep is not a feed
    }

    @Test fun endTime_rejectsBeforeStartAndAfterNow() {
        val start = T0
        val now = T0 + 5 * HOUR
        assertEquals(EndTimeCheck.BEFORE_START, EndTime.validate(start - 1, start, now))
        assertEquals(EndTimeCheck.OK, EndTime.validate(start, start, now))
        assertEquals(EndTimeCheck.OK, EndTime.validate(now, start, now))
        assertEquals(EndTimeCheck.AFTER_NOW, EndTime.validate(now + 1, start, now))
    }

    @Test fun endTimePicker_resolvesToTheLatestTimeThatIsNotAfterNow() {
        val now = T0 // 2027-01-15 08:00 UTC
        val at = java.time.Instant.ofEpochMilli(now).atZone(ZoneOffset.UTC)
        val sameDay = EndTime.resolve(at.toLocalTime().minusHours(1), now, ZoneOffset.UTC)
        assertEquals(now - HOUR, sameDay)
        val later = EndTime.resolve(at.toLocalTime().plusHours(1), now, ZoneOffset.UTC) // after now: yesterday
        assertEquals(now + HOUR - 24 * HOUR, later)
        assertEquals(EndTimeCheck.OK, EndTime.validate(EndTime.resolve(LocalTime.from(at), now, ZoneOffset.UTC), now - 2 * HOUR, now))
    }

    @Test fun stopAndSaveWithTheHint_opensTheEndTimeSheetFirst() {
        val h = harness()
        val vm = h.viewModel(EntryType.BREAST)
        vm.tapSide(Side.LEFT)
        h.await(vm) { it.timer != null }
        h.advance(4 * HOUR)

        vm.requestStop()
        val state = h.await(vm) { it.sheet != null }
        assertEquals(StopSheet.EndTime, state.sheet)
        assertNull(h.running().single().entry.endAt) // nothing saved yet

        // The sheet's Save sends an end inside start..now: it saves at that time.
        val end = T0 + 3 * HOUR + 30 * MIN
        vm.confirmEndTime(end)
        h.await(vm) { it.timer == null }
        val saved = h.env.db.logEntryDao().let { runBlocking { it.getById(h.savedEntryId()) } }!!
        assertEquals(end, saved.endAt)
    }

    @Test fun stopAndSaveWithoutTheHint_savesAtOnce() {
        val h = harness()
        val vm = h.viewModel(EntryType.SLEEP)
        vm.start()
        h.await(vm) { it.timer != null }
        h.advance(13 * HOUR + 59 * MIN)

        vm.requestStop()
        val state = h.await(vm) { it.timer == null }
        assertNull(state.sheet)
        assertEquals(T0 + 13 * HOUR + 59 * MIN, h.env.db.logEntryDao().let { runBlocking { it.getById(h.savedEntryId()) } }!!.endAt)
    }

    @Test fun anEndAfterNowIsClampedByTheRepositoryToNow() = runBlocking {
        val h = harness()
        val id = (h.timers.start("baby-1", EntryType.SLEEP) as StartResult.Started).entryId
        h.advance(15 * HOUR)
        assertTrue(h.timers.stop(id, com.postpole.dozelog.data.StopDetails(endAt = h.now + HOUR)))
        assertEquals(h.now, h.entry(id)!!.endAt)
    }

    @Test fun anEndBeforeTheStartIsClampedByTheRepositoryToTheStart() = runBlocking {
        val h = harness()
        val id = (h.timers.start("baby-1", EntryType.SLEEP) as StartResult.Started).entryId
        h.advance(15 * HOUR)
        assertTrue(h.timers.stop(id, com.postpole.dozelog.data.StopDetails(endAt = T0 - HOUR)))
        assertEquals(T0, h.entry(id)!!.endAt)
    }

    private fun TimerHarness.savedEntryId(): String = runBlocking {
        env.db.logEntryDao().observeOverlapping("baby-1", 0, Long.MAX_VALUE).first().single().id
    }
}
