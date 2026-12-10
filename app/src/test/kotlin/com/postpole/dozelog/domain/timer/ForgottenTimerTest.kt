package com.postpole.dozelog.domain.timer

import com.postpole.dozelog.data.HOUR
import com.postpole.dozelog.data.MIN
import com.postpole.dozelog.data.T0
import com.postpole.dozelog.data.logEntry
import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.data.db.Side
import com.postpole.dozelog.ui.timer.TimerSheet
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
import java.time.LocalTime
import java.time.ZoneOffset

/** The "Still running?" hint at 4 h (feed, pump) and 14 h (sleep), and the end-time sheet it opens. */
@RunWith(RobolectricTestRunner::class)
class ForgottenTimerTest {
    @get:Rule val tmp = TemporaryFolder()
    private var harness: TimerVmHarness? = null

    @After fun tearDown() = harness?.close() ?: Unit

    private fun snapshot(type: EntryType) = TimerSnapshot(logEntry("t", type = type, startAt = T0, endAt = null))

    @Test fun feed_hintAppearsAtFourHoursExactly() {
        val s = snapshot(EntryType.BREAST)
        assertFalse(TimerEngine.isForgotten(s, T0 + 4 * HOUR - MIN)) // 3 h 59 m
        assertFalse(TimerEngine.isForgotten(s, T0 + 4 * HOUR - 1))
        assertTrue(TimerEngine.isForgotten(s, T0 + 4 * HOUR)) // 4 h 0 m
        assertTrue(TimerEngine.isForgotten(s, T0 + 4 * HOUR + MIN))
    }

    @Test fun pump_usesTheFeedThreshold() {
        val s = snapshot(EntryType.PUMP)
        assertFalse(TimerEngine.isForgotten(s, T0 + 4 * HOUR - MIN))
        assertTrue(TimerEngine.isForgotten(s, T0 + 4 * HOUR))
    }

    @Test fun sleep_hintAppearsAtFourteenHoursExactly() {
        val s = snapshot(EntryType.SLEEP)
        assertFalse(TimerEngine.isForgotten(s, T0 + 14 * HOUR - MIN)) // 13 h 59 m
        assertTrue(TimerEngine.isForgotten(s, T0 + 14 * HOUR))
        assertTrue(TimerEngine.isForgotten(s, T0 + 14 * HOUR + MIN))
        assertFalse(TimerEngine.isForgotten(s, T0 + 4 * HOUR)) // a sleep is not a feed
    }

    @Test fun aClockMovedBack_showsTheHint() {
        assertTrue(TimerEngine.isForgotten(snapshot(EntryType.SLEEP), T0 - 1))
        assertFalse(TimerEngine.isForgotten(snapshot(EntryType.SLEEP), T0))
    }

    @Test fun stopStep_asksForTheEndTimeOnlyWhenTheHintIsActive() {
        val feed = snapshot(EntryType.BREAST)
        assertEquals(StopStep.SAVE_NOW, TimerEngine.stopStep(feed, T0 + 4 * HOUR - MIN))
        assertEquals(StopStep.END_TIME_SHEET, TimerEngine.stopStep(feed, T0 + 4 * HOUR))
        val sleep = snapshot(EntryType.SLEEP)
        assertEquals(StopStep.SAVE_NOW, TimerEngine.stopStep(sleep, T0 + 14 * HOUR - MIN))
        assertEquals(StopStep.END_TIME_SHEET, TimerEngine.stopStep(sleep, T0 + 14 * HOUR))
        // A pump always opens the volume sheet.
        assertEquals(StopStep.PUMP_VOLUME_SHEET, TimerEngine.stopStep(snapshot(EntryType.PUMP), T0 + MIN))
    }

    @Test fun endTime_mustBeBetweenStartAndNow() {
        val start = T0
        val now = T0 + 5 * HOUR
        assertFalse(TimerEngine.isValidEnd(start, start - 1, now)) // before the start
        assertTrue(TimerEngine.isValidEnd(start, start, now))
        assertTrue(TimerEngine.isValidEnd(start, now, now))
        assertFalse(TimerEngine.isValidEnd(start, now + 1, now)) // after now
    }

    @Test fun aPickedTimeLaterThanNow_meansYesterday() {
        val now = java.time.LocalDate.of(2026, 3, 10).atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
        val earlier = TimerEngine.resolveEndAt(LocalTime.of(11, 30), now, ZoneOffset.UTC)
        assertEquals(now - 30 * MIN, earlier)
        val later = TimerEngine.resolveEndAt(LocalTime.of(12, 30), now, ZoneOffset.UTC)
        assertEquals(now - 23 * HOUR - 30 * MIN, later)
        assertEquals(now, TimerEngine.resolveEndAt(LocalTime.of(12, 0), now, ZoneOffset.UTC))
    }

    @Test fun stopAndSave_withTheHint_opensTheEndTimeSheet_whichRefusesAnInvalidEnd() = runBlocking {
        val h = TimerVmHarness(tmp.newFolder(), TimerKind.BREAST).also { harness = it }
        val entry = h.timers.startBreast(h.babyId, Side.LEFT)
        h.advance(4 * HOUR)
        awaitUntil("the running timer") { h.vm.state.value.snapshot != null }

        h.vm.onStop()
        awaitUntil("the end-time sheet") { h.vm.state.value.sheet == TimerSheet.END_TIME }
        assertNotNull(h.timers.snapshot(entry.id)) // still running: nothing saved yet

        assertFalse(h.vm.saveWithEnd(entry.startAt - 1)) // before the start
        assertFalse(h.vm.saveWithEnd(h.env.clock.nowMs + 1)) // after now
        assertNotNull(h.timers.snapshot(entry.id))

        val end = entry.startAt + 90 * MIN
        assertTrue(h.vm.saveWithEnd(end))
        awaitUntil("the save") { runBlocking { h.timers.snapshot(entry.id) } == null }
        val saved = h.env.db.logEntryDao().getById(entry.id)!!
        assertEquals(end, saved.endAt)
        assertEquals(end, h.env.db.breastSegmentDao().forEntry(entry.id).single().endAt)
    }

    @Test fun stopAndSave_withoutTheHint_savesAtOnce() = runBlocking {
        val h = TimerVmHarness(tmp.newFolder(), TimerKind.SLEEP).also { harness = it }
        val entry = h.timers.startSleep(h.babyId)
        h.advance(13 * HOUR + 59 * MIN)
        awaitUntil("the running timer") { h.vm.state.value.snapshot != null }
        h.vm.onStop()
        awaitUntil("the save") { runBlocking { h.timers.snapshot(entry.id) } == null }
        assertNull(h.vm.state.value.sheet)
        assertEquals(h.env.clock.nowMs, h.env.db.logEntryDao().getById(entry.id)!!.endAt)
    }
}
