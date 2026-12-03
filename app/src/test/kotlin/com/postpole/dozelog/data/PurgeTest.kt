package com.postpole.dozelog.data

import com.postpole.dozelog.data.db.EntryType
import kotlinx.coroutines.runBlocking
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
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
class PurgeTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var f: DbFixture
    private val now = DbFixture.START
    private fun days(n: Long) = TimeUnit.DAYS.toMillis(n)

    @Before fun setUp() { f = DbFixture(tmp.root) }
    @After fun tearDown() = f.close()

    private suspend fun tombstoneBabyAt(id: String, at: Long) {
        f.clock.millis = at
        f.babies.add(newBaby(id))
        f.entries.insert(newEntry("$id-e", id, EntryType.NOTE))
        f.growth.insert(newGrowth("$id-g", id))
        f.babies.softDelete(id)
    }

    private fun babyCount() = f.longs("SELECT COUNT(*) FROM baby").single()

    @Test
    fun keeps29DayTombstonesPurges31DayOnesAndLeavesLiveRows() = runBlocking {
        tombstoneBabyAt("old", now - days(31))
        tombstoneBabyAt("recent", now - days(29))
        f.clock.millis = now - days(40)
        f.babies.add(newBaby("live"))
        f.entries.insert(newEntry("live-e", "live", EntryType.NOTE))

        f.clock.millis = now
        assertTrue(f.purge.purgeIfDue(now))

        assertEquals(2, babyCount()) // recent + live
        assertEquals(0L, f.longs("SELECT COUNT(*) FROM baby WHERE id = 'old'").single())
        assertEquals(0L, f.longs("SELECT COUNT(*) FROM log_entry WHERE id = 'old-e'").single())
        assertEquals(0L, f.longs("SELECT COUNT(*) FROM growth_entry WHERE id = 'old-g'").single())
        assertEquals(1L, f.longs("SELECT COUNT(*) FROM log_entry WHERE id = 'recent-e'").single())
        assertEquals(1L, f.longs("SELECT COUNT(*) FROM log_entry WHERE id = 'live-e' AND deleted = 0").single())
    }

    @Test
    fun purgesAnExpiredEntryTombstoneAndItsSegmentsButNotTheBaby() = runBlocking {
        f.clock.millis = now - days(31)
        f.babies.add(newBaby("b"))
        f.entries.insert(newEntry("e", "b", EntryType.BREAST), listOf(newSegment("s", "e")))
        f.entries.softDelete("e")
        f.clock.millis = now
        f.purge.purgeIfDue(now)
        assertEquals(0L, f.longs("SELECT COUNT(*) FROM log_entry").single())
        assertEquals(0L, f.longs("SELECT COUNT(*) FROM breast_segment").single())
        assertEquals(1L, babyCount())
    }

    @Test
    fun exactlyThirtyDaysOldIsKeptAndOneMsOlderIsPurged() = runBlocking {
        // The cascade stamp is one ms after its rows were written, so this tombstone's updatedAt is
        // exactly the cutoff (now - 30 d). The rule is "<", so it is kept.
        tombstoneBabyAt("edge", now - days(30) - 1)
        assertEquals(now - days(30), f.longs("SELECT updatedAt FROM baby WHERE id = 'edge'").single())
        f.purge.purgeIfDue(now)
        assertEquals(1L, babyCount())

        tombstoneBabyAt("older", now - days(30) - 5) // updatedAt = cutoff - 4: purged
        f.clock.millis = now
        f.purge.purgeIfDue(now + days(2))
        assertEquals(0L, f.longs("SELECT COUNT(*) FROM baby WHERE id = 'older'").single())
    }

    @Test
    fun aSecondCallWithin24HoursDoesNothing() = runBlocking {
        assertTrue(f.purge.purgeIfDue(now))
        tombstoneBabyAt("old", now - days(31))

        assertFalse(f.purge.purgeIfDue(now + TimeUnit.HOURS.toMillis(23)))
        assertEquals(1L, babyCount())

        assertTrue(f.purge.purgeIfDue(now + TimeUnit.HOURS.toMillis(24)))
        assertEquals(0L, babyCount())
    }
}
