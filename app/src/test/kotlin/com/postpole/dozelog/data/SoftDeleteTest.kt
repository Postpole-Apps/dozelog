package com.postpole.dozelog.data

import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.data.db.Side
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
class SoftDeleteTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var f: DbFixture
    private val zone = ZoneOffset.UTC
    private val day = LocalDate.of(2023, 11, 14) // START is 2023-11-14T22:13:20Z

    @Before fun setUp() { f = DbFixture(tmp.root) }
    @After fun tearDown() = f.close()

    private suspend fun seedBabyWithEverything() {
        f.babies.add(newBaby("b1"))
        f.entries.insert(newEntry("feed", "b1", EntryType.BOTTLE))
        f.entries.insert(
            newEntry("breast", "b1", EntryType.BREAST, DbFixture.START, DbFixture.START + 600_000),
            listOf(newSegment("s1", "breast", Side.LEFT, DbFixture.START, DbFixture.START + 300_000), newSegment("s2", "breast", Side.RIGHT, DbFixture.START + 300_000, DbFixture.START + 600_000)),
        )
        f.growth.insert(newGrowth("g1", "b1"))
    }

    @Test
    fun deletedEntryVanishesFromEveryEntryRead() = runBlocking {
        f.babies.add(newBaby("b1"))
        f.entries.insert(newEntry("e1", "b1", EntryType.BOTTLE))
        assertEquals(1, f.entries.observeDay("b1", day, zone).first().size)
        assertEquals(1, f.entries.countAllActive().first())

        f.entries.softDelete("e1")

        assertTrue(f.entries.observeDay("b1", day, zone).first().isEmpty())
        assertTrue(f.entries.observeRange("b1", 0, Long.MAX_VALUE).first().isEmpty())
        assertNull(f.entries.latestFeed("b1").first())
        assertEquals(0, f.entries.countAllActive().first())
        assertTrue(f.entries.distinctDaysWithEntries("b1", zone).first().isEmpty())
        assertEquals(listOf(1L), f.longs("SELECT deleted FROM log_entry"))
    }

    @Test
    fun deletedBabyVanishesFromCountActiveAndLists() = runBlocking {
        f.babies.add(newBaby("b1"))
        assertEquals(1, f.babies.countActive().first())
        f.babies.softDelete("b1")
        assertEquals(0, f.babies.countActive().first())
        assertTrue(f.babies.observeActive().first().isEmpty())
        assertTrue(f.babies.observeAll().first().isEmpty())
    }

    @Test
    fun archivedBabiesAreNotCountedActive() = runBlocking {
        f.babies.add(newBaby("b1"))
        f.babies.archive("b1")
        assertEquals(0, f.babies.countActive().first())
        assertEquals(1, f.babies.observeAll().first().size)
    }

    @Test
    fun babyDeleteCascadesWithTheSameUpdatedAtAndUndoRestoresAll() = runBlocking {
        seedBabyWithEverything()
        f.clock.millis += 5_000

        val tombstone = f.babies.softDelete("b1")!!

        assertEquals(0, f.entries.countAllActive().first())
        assertTrue(f.entries.observeRange("b1", 0, Long.MAX_VALUE).first().isEmpty())
        assertTrue(f.growth.observe("b1").first().isEmpty())
        assertTrue(f.entries.observeSegmentsRange("b1", 0, Long.MAX_VALUE).first().isEmpty())
        val stamps = listOf("baby", "log_entry", "breast_segment", "growth_entry")
            .flatMap { f.longs("SELECT updatedAt FROM $it") }
        assertEquals(setOf(tombstone.updatedAt), stamps.toSet())
        assertEquals(1 + 2 + 2 + 1, stamps.size)

        f.clock.millis += 5_000
        val restored = f.babies.undoDelete(tombstone)

        assertEquals(1, f.babies.countActive().first())
        assertEquals(2, f.entries.countAllActive().first())
        assertEquals(1, f.growth.observe("b1").first().size)
        assertEquals(2, f.entries.observeSegmentsRange("b1", 0, Long.MAX_VALUE).first().size)
        val after = listOf("baby", "log_entry", "breast_segment", "growth_entry")
            .flatMap { f.longs("SELECT updatedAt FROM $it") }
        assertEquals(setOf(restored.updatedAt), after.toSet())
        assertTrue(restored.updatedAt > tombstone.updatedAt)
        assertEquals(emptyList<Long>(), f.longs("SELECT deleted FROM log_entry WHERE deleted = 1"))
    }

    @Test
    fun entryDeleteCascadesToSegmentsAndUndoRestoresThem() = runBlocking {
        seedBabyWithEverything()
        val tombstone = f.entries.softDelete("breast")!!
        assertTrue(f.entries.observeSegmentsRange("b1", 0, Long.MAX_VALUE).first().isEmpty())
        assertEquals(setOf(tombstone.updatedAt), f.longs("SELECT updatedAt FROM breast_segment").toSet())

        f.entries.undoDelete(tombstone)
        assertEquals(2, f.entries.observeSegmentsRange("b1", 0, Long.MAX_VALUE).first().size)
    }

    @Test
    fun undoingABabyDoesNotResurrectAnEntryDeletedEarlier() = runBlocking {
        seedBabyWithEverything()
        f.clock.millis += 1_000
        f.entries.softDelete("feed")
        f.clock.millis += 1_000
        val tombstone = f.babies.softDelete("b1")!!
        f.babies.undoDelete(tombstone)

        assertEquals(listOf("breast"), f.entries.observeRange("b1", 0, Long.MAX_VALUE).first().map { it.id })
    }

    @Test
    fun deletingABabyWith500EntriesIsOneTransactionAndUndoRestoresAll() = runBlocking {
        f.babies.add(newBaby("b1"))
        repeat(500) { f.entries.insert(newEntry("e$it", "b1", EntryType.NOTE, DbFixture.START + it)) }
        assertEquals(500, f.entries.countAllActive().first())

        val tombstone = f.babies.softDelete("b1")!!
        assertEquals(0, f.entries.countAllActive().first())
        assertEquals(setOf(tombstone.updatedAt), f.longs("SELECT updatedAt FROM log_entry").toSet())

        f.babies.undoDelete(tombstone)
        assertEquals(500, f.entries.countAllActive().first())
    }

    @Test
    fun distinctDaysAreCountedInTheGivenZone() = runBlocking {
        f.babies.add(newBaby("b1"))
        f.entries.insert(newEntry("a", "b1", EntryType.NOTE, DbFixture.START))
        f.entries.insert(newEntry("b", "b1", EntryType.NOTE, DbFixture.START + 1_000))
        f.entries.insert(newEntry("c", "b1", EntryType.NOTE, DbFixture.START + 86_400_000))
        assertEquals(listOf(day, day.plusDays(1)), f.entries.distinctDaysWithEntries("b1", zone).first())
    }
}
