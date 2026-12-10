package com.postpole.dozelog.ui.babies

import com.postpole.dozelog.data.DbEnv
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class BabyCapTest {
    @get:Rule val tmp = TemporaryFolder()

    private lateinit var env: DbEnv
    private lateinit var h: BabiesHarness

    @Before fun setUp() {
        env = DbEnv(tmp.newFolder())
        h = BabiesHarness(env)
    }

    @After fun tearDown() = env.close()

    private suspend fun activeCount() = env.babies.observeActive().first().size

    private suspend fun totalCount() = env.babies.observeAll().first().size

    @Test fun thirdActiveBabyOnFreeShowsTheSheetAndDoesNotInsert() = runBlocking {
        h.addActive("a", "b")
        assertEquals(SaveResult.LIMIT_HIT, h.controller.save(h.draft()))
        assertEquals(2, totalCount())
    }

    @Test fun limitHitIsLoggedOnceWithLimitBabies() = runBlocking {
        h.addActive("a", "b")
        h.controller.save(h.draft())
        assertEquals(1, h.limitEvents().size)
        assertEquals(mapOf<String, Any>("limit" to "babies"), h.limitEvents()[0].second)
    }

    @Test fun hardGateIsReported() = runBlocking {
        h.addActive("a", "b")
        h.controller.save(h.draft())
        assertEquals(1, (h.hooks as RecordingHooks).hardGates.get())
    }

    @Test fun oneBelowTheCapSavesWithoutTheSheet() = runBlocking {
        h.addActive("a")
        assertEquals(SaveResult.SAVED, h.controller.save(h.draft()))
        assertEquals(2, activeCount())
        assertEquals(0, h.limitEvents().size)
    }

    @Test fun unarchivingWithTwoActiveShowsTheSheet() = runBlocking {
        h.addActive("a", "b")
        h.addArchived("c")
        assertEquals(SaveResult.LIMIT_HIT, h.controller.save(h.draft(id = "c", archived = false)))
        assertEquals(2, activeCount())
        assertEquals(1, h.limitEvents().size)
    }

    @Test fun archivedBabiesDoNotCountTowardsTheCap() = runBlocking {
        h.addActive("a")
        h.addArchived("b")
        h.addArchived("c")
        assertEquals(SaveResult.SAVED, h.controller.save(h.draft()))
        assertEquals(2, activeCount())
    }

    @Test fun addingAnArchivedBabyIsNotCapped() = runBlocking {
        h.addActive("a", "b")
        assertEquals(SaveResult.SAVED, h.controller.save(h.draft(archived = true)))
        assertEquals(2, activeCount())
        assertEquals(3, totalCount())
    }

    @Test fun editingAnActiveBabyWithTwoActiveIsNotCapped() = runBlocking {
        h.addActive("a", "b")
        assertEquals(SaveResult.SAVED, h.controller.save(h.draft(id = "a", name = "Renamed")))
        assertEquals(0, h.limitEvents().size)
    }

    @Test fun proInsertsDirectly() = runBlocking {
        h.isPro = true
        h.addActive("a", "b")
        assertEquals(SaveResult.SAVED, h.controller.save(h.draft()))
        assertEquals(3, activeCount())
        assertEquals(0, h.limitEvents().size)
        assertEquals(0, (h.hooks as RecordingHooks).hardGates.get())
    }

    @Test fun archiveThenRetryInsertsAndLeavesTwoActive() = runBlocking {
        h.addActive("a", "b")
        assertEquals(SaveResult.LIMIT_HIT, h.controller.save(h.draft()))
        assertEquals(SaveResult.SAVED, h.controller.archiveThenSave("a", h.draft()))
        assertEquals(2, activeCount())
        assertEquals(3, totalCount())
    }

    @Test fun blankNameSavesAsBaby() = runBlocking {
        h.controller.save(h.draft(name = "  "))
        assertEquals(listOf("Baby"), env.babies.observeAll().first().map { it.name })
    }
}
