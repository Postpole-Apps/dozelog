package com.postpole.dozelog.ui.babies

import com.postpole.dozelog.data.baby
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class BabyCapTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var h: BabyHarness

    @Before fun setUp() { h = BabyHarness(tmp.root) }

    @After fun tearDown() = h.close()

    private suspend fun seedTwoActive() {
        h.env.babies.add(baby("a"))
        h.env.babies.add(baby("b"))
    }

    @Test
    fun thirdActiveBabyOnFreeShowsSheetAndDoesNotInsert() = runBlocking {
        seedTwoActive()
        val result = h.manager.save(h.draft("Third"))
        assertEquals(SaveResult.LimitReached, result)
        assertEquals(2, h.active().size)
    }

    @Test
    fun limitHitIsLoggedOnceWithOnlyTheLimitParam() = runBlocking {
        seedTwoActive()
        h.manager.save(h.draft("Third"))
        val events = h.limitEvents()
        assertEquals(1, events.size)
        assertEquals(mapOf<String, Any>("limit" to "babies"), events.single().second)
    }

    @Test
    fun hardGateIsReportedToTheCoordinator() = runBlocking {
        seedTwoActive()
        h.manager.save(h.draft("Third"))
        assertEquals(1, h.hooks.hardGates.get())
    }

    @Test
    fun secondBabyIsAllowedOnFree() = runBlocking {
        h.env.babies.add(baby("a"))
        assertEquals(SaveResult.Saved, h.manager.save(h.draft("Second")))
        assertEquals(2, h.active().size)
        assertTrue(h.limitEvents().isEmpty())
    }

    @Test
    fun unarchivingWithTwoActiveShowsSheet() = runBlocking {
        seedTwoActive()
        h.env.babies.add(baby("c", archived = true))
        val result = h.manager.save(h.draft("Test", id = "c", archived = false))
        assertEquals(SaveResult.LimitReached, result)
        assertEquals(listOf("c"), h.archivedBabies().map { it.id })
        assertEquals(1, h.limitEvents().size)
    }

    @Test
    fun archivedBabiesDoNotCountTowardsTheCap() = runBlocking {
        h.env.babies.add(baby("a"))
        h.env.babies.add(baby("b", archived = true))
        h.env.babies.add(baby("c", archived = true))
        assertEquals(SaveResult.Saved, h.manager.save(h.draft("Second")))
        assertEquals(2, h.active().size)
    }

    @Test
    fun proInsertsDirectlyWithNoSheetAndNoEvent() = runBlocking {
        h.pro = true
        seedTwoActive()
        assertEquals(SaveResult.Saved, h.manager.save(h.draft("Third")))
        assertEquals(3, h.active().size)
        assertTrue(h.limitEvents().isEmpty())
        assertEquals(0, h.hooks.hardGates.get())
    }

    @Test
    fun archiveABabyThenRetryInsertsWithTwoActiveAfterwards() = runBlocking {
        seedTwoActive()
        val draft = h.draft("Third")
        assertEquals(SaveResult.LimitReached, h.manager.save(draft))

        assertEquals(SaveResult.Saved, h.manager.archiveAndRetry("a", draft))

        val active = h.active()
        assertEquals(2, active.size)
        assertTrue(active.any { it.name == "Third" })
        assertEquals(listOf("a"), h.archivedBabies().map { it.id })
    }
}
