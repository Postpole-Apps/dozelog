package com.postpole.dozelog.ui.quicklog

import com.postpole.dozelog.data.MIN
import com.postpole.dozelog.data.T0
import com.postpole.dozelog.data.db.DiaperKind
import com.postpole.dozelog.ui.today.TodayTestEnv
import com.postpole.dozelog.ui.today.firstMatching
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class UndoTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var env: TodayTestEnv

    @Before fun setUp() {
        Dispatchers.setMain(Dispatchers.Default)
        env = TodayTestEnv(tmp.root, coordinatorHooks = false)
        runBlocking { env.seedBaby("a") }
    }

    @After fun tearDown() {
        env.close()
        Dispatchers.resetMain()
    }

    private val at = Instant.ofEpochMilli(T0 - 10 * MIN)

    @Test
    fun undoSoftDeletesTheRowAndBumpsUpdatedAt() = runBlocking {
        val row = env.saver.save("a", QuickLogRequest.Diaper(DiaperKind.WET, at, null))
        val saved = env.db.db.logEntryDao().getById(row.id)!!
        assertFalse(saved.deleted)

        env.db.clock.nowMs += MIN // a later clock still has to move updatedAt forward
        env.saver.undo(row)

        val undone = env.db.db.logEntryDao().getById(row.id)!!
        assertTrue(undone.deleted)
        assertTrue("updatedAt ${undone.updatedAt} must be after ${saved.updatedAt}", undone.updatedAt > saved.updatedAt)
    }

    @Test
    fun undoWithAFrozenClockStillIncreasesUpdatedAt() = runBlocking {
        val row = env.saver.save("a", QuickLogRequest.Diaper(DiaperKind.DIRTY, at, null))
        val saved = env.db.db.logEntryDao().getById(row.id)!!

        env.saver.undo(row) // the clock did not move

        assertTrue(env.db.db.logEntryDao().getById(row.id)!!.updatedAt > saved.updatedAt)
    }

    @Test
    fun theRowLeavesTodaysTotalsAndTheActiveCount() = runBlocking {
        val vm = env.viewModel()
        val row = env.saver.save("a", QuickLogRequest.Diaper(DiaperKind.WET, at, null))
        assertEquals(1, env.db.entries.countAllActive().first())
        assertEquals(1, vm.state.firstMatching { it.diapers == 1 }.diapers)

        env.saver.undo(row)

        assertEquals(0, env.db.entries.countAllActive().first())
        assertEquals(0, vm.state.firstMatching { !it.loading && it.diapers == 0 }.diapers)
    }

    @Test
    fun undoOfAGrowthRowSoftDeletesTheGrowthRow() = runBlocking {
        val row = env.saver.save("a", QuickLogRequest.Growth(at, 4000.0, null, null, null))
        val saved = env.db.db.growthDao().getById(row.id)!!

        env.saver.undo(row)

        val undone = env.db.db.growthDao().getById(row.id)!!
        assertTrue(undone.deleted)
        assertTrue(undone.updatedAt > saved.updatedAt)
        assertEquals(0, env.db.growthRepo.observe("a").first().size)
    }
}
