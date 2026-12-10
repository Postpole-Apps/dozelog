package com.postpole.dozelog.ui.babies

import com.postpole.dozelog.data.T0
import com.postpole.dozelog.data.baby
import com.postpole.dozelog.data.growth
import com.postpole.dozelog.data.logEntry
import com.postpole.dozelog.data.segment
import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.data.db.Side
import com.postpole.dozelog.domain.deleteNameMatches
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class BabyDeleteTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var h: BabyHarness

    @Before fun setUp() { h = BabyHarness(tmp.root) }

    @After fun tearDown() = h.close()

    @Test
    fun deleteIsDisabledUntilTheTypedNameMatchesIgnoringCaseAndOuterSpaces() {
        assertFalse(deleteNameMatches("", "Mia"))
        assertFalse(deleteNameMatches("Mi", "Mia"))
        assertFalse(deleteNameMatches("Mias", "Mia"))
        assertTrue(deleteNameMatches("Mia", "Mia"))
        assertTrue(deleteNameMatches("  mIA ", "Mia"))
    }

    private suspend fun seed() {
        h.env.babies.add(baby("baby-1"))
        h.env.entries.insert(logEntry("feed", amountMl = 90.0))
        h.env.entries.insert(
            logEntry("breast", type = EntryType.BREAST, endAt = null),
            listOf(segment("seg", "breast", Side.LEFT, startAt = T0, endAt = null)),
        )
        h.env.growthRepo.insert(growth("g1"))
    }

    @Test
    fun softDeleteCascadesToEveryRowOfTheBaby() = runBlocking {
        seed()
        assertEquals(2, h.env.entries.countAllActive().first())

        val deleted = h.manager.delete("baby-1")

        assertEquals("Test", deleted?.name)
        assertTrue(h.env.babies.observeAll().first().isEmpty())
        assertEquals(0, h.env.entries.countAllActive().first())
        assertTrue(h.env.growthRepo.observe("baby-1").first().isEmpty())
    }

    @Test
    fun undoRestoresTheBabyAndAllRows() = runBlocking {
        seed()
        h.manager.delete("baby-1")

        h.manager.undoDelete("baby-1")

        assertEquals(listOf("baby-1"), h.env.babies.observeAll().first().map { it.id })
        assertEquals(2, h.env.entries.countAllActive().first())
        assertEquals(listOf("g1"), h.env.growthRepo.observe("baby-1").first().map { it.id })
    }

    @Test
    fun deletingAnUnknownBabyDoesNothing() = runBlocking {
        assertNull(h.manager.delete("missing"))
        assertTrue(h.hooks.countChanges.isEmpty())
    }
}
