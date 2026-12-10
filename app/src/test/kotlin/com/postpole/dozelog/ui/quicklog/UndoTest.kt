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
}
