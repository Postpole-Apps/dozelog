package com.postpole.dozelog.ui.quicklog

import com.postpole.dozelog.ads.until
import com.postpole.dozelog.data.db.DiaperKind
import com.postpole.dozelog.domain.quicklog.StartTime
import com.postpole.dozelog.ui.today.SavedType
import com.postpole.dozelog.ui.today.TodayEvent
import com.postpole.dozelog.ui.today.TodayHarness
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class UndoTest {
    @get:Rule val tmp = TemporaryFolder()

    private var harness: TodayHarness? = null

    @After fun tearDown() = harness?.close() ?: Unit

    @Test
    fun undoSoftDeletesTheRowAndRemovesItFromTotalsAndTheCount() {
        val h = TodayHarness(tmp.newFolder()).also { harness = it }
        h.addBaby()
        runBlocking { until { h.vm.state.value.baby != null } }

        h.vm.saveDiaper(DiaperKind.WET, StartTime.Now, null)
        val saved = runBlocking { h.vm.events.first() } as TodayEvent.Saved
        assertEquals(SavedType.DIAPER, saved.type)
        runBlocking { until { h.vm.state.value.totals.diapersByKind.values.sum() == 1 } }
        assertEquals(1, runBlocking { h.env.entries.countAllActive().first() })
        val before = runBlocking { h.env.db.logEntryDao().getById(saved.id)!! }
        assertEquals(false, before.deleted)

        h.vm.undo(saved)
        runBlocking { until { h.vm.state.value.totals.diapersByKind.values.sum() == 0 } }
        val after = runBlocking { h.env.db.logEntryDao().getById(saved.id)!! }
        assertTrue(after.deleted)
        assertTrue("updatedAt strictly increases", after.updatedAt > before.updatedAt)
        assertEquals(0, runBlocking { h.env.entries.countAllActive().first() })
    }

    @Test
    fun logAgainWritesOneCopyStartedNowAndUndoRemovesIt() {
        val h = TodayHarness(tmp.newFolder()).also { harness = it }
        h.addBaby()
        runBlocking { until { h.vm.state.value.baby != null } }
        h.feed("old", minutesAgo = 120)
        val source = h.allEntries().single()

        h.vm.logAgain(source)
        val saved = runBlocking { h.vm.events.first() } as TodayEvent.Saved
        assertEquals(SavedType.BOTTLE, saved.type)
        val all = h.allEntries()
        assertEquals(2, all.size)
        val copy = all.single { it.id == saved.id }
        assertEquals(source.type, copy.type)
        assertEquals(source.amountMl, copy.amountMl)
        assertEquals(source.babyId, copy.babyId)
        assertEquals(h.env.clock.nowMs, copy.startAt)
        assertEquals(copy.startAt, copy.endAt)
        assertEquals(false, copy.deleted)
        assertEquals(2, runBlocking { h.env.entries.countAllActive().first() })

        h.vm.undo(saved)
        runBlocking { until { runBlocking { h.env.entries.countAllActive().first() } == 1 } }
        assertTrue(runBlocking { h.env.db.logEntryDao().getById(saved.id)!! }.deleted)
        assertEquals(false, runBlocking { h.env.db.logEntryDao().getById("old")!! }.deleted)
    }

    @Test
    fun logAgainKeepsDiaperDetailsAndIgnoresTimerTypes() {
        val h = TodayHarness(tmp.newFolder()).also { harness = it }
        h.addBaby()
        runBlocking { until { h.vm.state.value.baby != null } }
        h.diaper("d1", minutesAgo = 30)
        h.vm.logAgain(h.allEntries().single())
        val saved = runBlocking { h.vm.events.first() } as TodayEvent.Saved
        assertEquals(DiaperKind.WET, h.allEntries().single { it.id == saved.id }.diaperKind)

        val sleep = h.allEntries().single { it.id == "d1" }.copy(type = com.postpole.dozelog.data.db.EntryType.SLEEP)
        h.vm.logAgain(sleep)
        assertEquals(2, h.allEntries().size)
    }
}
