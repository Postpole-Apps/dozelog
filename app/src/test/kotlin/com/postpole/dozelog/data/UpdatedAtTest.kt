package com.postpole.dozelog.data

import com.postpole.dozelog.data.db.EntryType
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
class UpdatedAtTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var f: DbFixture

    @Before fun setUp() { f = DbFixture(tmp.root) }
    @After fun tearDown() = f.close()

    @Test
    fun insertSetsUpdatedAtFromTheClock() = runBlocking {
        val baby = f.babies.add(newBaby("b1"))
        val entry = f.entries.insert(newEntry("e1", "b1"))
        val growth = f.growth.insert(newGrowth("g1", "b1"))
        assertEquals(DbFixture.START, baby.updatedAt)
        assertEquals(DbFixture.START, entry.updatedAt)
        assertEquals(DbFixture.START, growth.updatedAt)
        assertEquals(baby.updatedAt, baby.createdAt)
        assertTrue(baby.deviceId.isNotEmpty())
    }

    @Test
    fun editSoftDeleteAndUndoStrictlyIncreaseInTheSameMillisecond() = runBlocking {
        f.babies.add(newBaby("b1"))
        var entry = f.entries.insert(newEntry("e1", "b1")) // clock never moves from here
        val stamps = mutableListOf(entry.updatedAt)

        entry = f.entries.update(entry.copy(note = "a")); stamps += entry.updatedAt
        entry = f.entries.update(entry.copy(note = "b")); stamps += entry.updatedAt
        val tombstone = f.entries.softDelete("e1")!!; stamps += tombstone.updatedAt
        entry = f.entries.undoDelete(tombstone); stamps += entry.updatedAt

        assertEquals(stamps.sorted().distinct(), stamps)
        assertEquals(DbFixture.START + 4, stamps.last())
    }

    @Test
    fun strictlyIncreasesWhenTheClockMovesBackAnHour() = runBlocking {
        var baby = f.babies.add(newBaby("b1"))
        var entry = f.entries.insert(newEntry("e1", "b1"))
        var growth = f.growth.insert(newGrowth("g1", "b1"))
        f.clock.millis -= 3_600_000

        val babyBefore = baby.updatedAt
        baby = f.babies.update(baby.copy(name = "x"))
        assertEquals(babyBefore + 1, baby.updatedAt)

        val entryTomb = f.entries.softDelete("e1")!!
        assertEquals(entry.updatedAt + 1, entryTomb.updatedAt)
        entry = f.entries.undoDelete(entryTomb)
        assertEquals(entryTomb.updatedAt + 1, entry.updatedAt)

        val growthTomb = f.growth.softDelete("g1")!!
        assertEquals(growth.updatedAt + 1, growthTomb.updatedAt)
        growth = f.growth.undoDelete(growthTomb)
        assertEquals(growthTomb.updatedAt + 1, growth.updatedAt)

        val babyTomb = f.babies.softDelete("b1")!!
        assertTrue(babyTomb.updatedAt > baby.updatedAt)
        assertTrue(f.babies.undoDelete(babyTomb).updatedAt > babyTomb.updatedAt)
    }

    @Test
    fun aForwardClockWinsOverPreviousPlusOne() = runBlocking {
        val entry = f.entries.also { f.babies.add(newBaby("b1")) }.insert(newEntry("e1", "b1"))
        f.clock.millis += 10_000
        assertEquals(DbFixture.START + 10_000, f.entries.update(entry.copy(note = "n")).updatedAt)
    }

    @Test
    fun updatedAtIsPersistedNotJustReturned() = runBlocking {
        f.babies.add(newBaby("b1"))
        val entry = f.entries.insert(newEntry("e1", "b1", EntryType.NOTE))
        f.entries.update(entry.copy(note = "n"))
        assertEquals(listOf(DbFixture.START + 1), f.longs("SELECT updatedAt FROM log_entry"))
    }
}
