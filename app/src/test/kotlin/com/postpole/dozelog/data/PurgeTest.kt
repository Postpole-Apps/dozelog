package com.postpole.dozelog.data

import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.data.db.Side
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
class PurgeTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var env: DbEnv
    private val now = T0
    private val d30 = 30 * DAY

    @Before fun setUp() { env = DbEnv(tmp.root) }

    @After fun tearDown() = env.close()

    private suspend fun seedTombstone(id: String, updatedAt: Long) {
        env.db.babyDao().insert(baby(id, updatedAt = updatedAt, deleted = true))
    }

    @Test
    fun keeps29DayTombstonesPurges31DayOnesAndLeavesLiveRows() = runBlocking {
        seedTombstone("old", now - 31 * DAY)
        seedTombstone("recent", now - 29 * DAY)
        env.db.babyDao().insert(baby("live", updatedAt = now - 90 * DAY)) // old but not deleted

        assertTrue(env.purge.purgeIfDue(Instant.ofEpochMilli(now)))

        assertNull(env.db.babyDao().getById("old"))
        assertNotNull(env.db.babyDao().getById("recent"))
        assertNotNull(env.db.babyDao().getById("live"))
    }

    @Test
    fun thirtyDayBoundary() = runBlocking {
        seedTombstone("n-1", now - d30 + 1)
        seedTombstone("n", now - d30)
        seedTombstone("n+1", now - d30 - 1)
        env.purge.purgeIfDue(Instant.ofEpochMilli(now))
        assertNotNull(env.db.babyDao().getById("n-1"))
        assertNotNull("exactly 30 days is kept", env.db.babyDao().getById("n"))
        assertNull(env.db.babyDao().getById("n+1"))
    }

    @Test
    fun purgesEveryTableWithTheSameRule() = runBlocking {
        env.db.babyDao().insert(baby())
        val old = now - 31 * DAY
        val recent = now - 29 * DAY
        env.db.logEntryDao().insert(logEntry("e-old", type = EntryType.BREAST, updatedAt = old, deleted = true))
        env.db.logEntryDao().insert(logEntry("e-recent", type = EntryType.BREAST, updatedAt = recent, deleted = true))
        env.db.logEntryDao().insert(logEntry("e-live", type = EntryType.BREAST, updatedAt = old))
        env.db.breastSegmentDao().insert(segment("s-old", "e-live", Side.LEFT, T0, T0 + MIN, updatedAt = old, deleted = true))
        env.db.breastSegmentDao().insert(segment("s-recent", "e-live", Side.LEFT, T0, T0 + MIN, updatedAt = recent, deleted = true))
        env.db.growthDao().insert(growth("g-old", updatedAt = old, deleted = true))
        env.db.growthDao().insert(growth("g-recent", updatedAt = recent, deleted = true))

        env.purge.purgeIfDue(Instant.ofEpochMilli(now))

        assertNull(env.db.logEntryDao().getById("e-old"))
        assertNotNull(env.db.logEntryDao().getById("e-recent"))
        assertNotNull(env.db.logEntryDao().getById("e-live"))
        assertNull(env.db.breastSegmentDao().getById("s-old"))
        assertNotNull(env.db.breastSegmentDao().getById("s-recent"))
        assertNull(env.db.growthDao().getById("g-old"))
        assertNotNull(env.db.growthDao().getById("g-recent"))
    }

    @Test
    fun runsAtMostOncePer24Hours() = runBlocking {
        assertTrue(env.purge.purgeIfDue(Instant.ofEpochMilli(now)))

        seedTombstone("late", now - 40 * DAY)
        assertFalse("same instant", env.purge.purgeIfDue(Instant.ofEpochMilli(now)))
        assertFalse("24 h minus 1 ms", env.purge.purgeIfDue(Instant.ofEpochMilli(now + DAY - 1)))
        assertNotNull("second call did nothing", env.db.babyDao().getById("late"))

        assertTrue("exactly 24 h", env.purge.purgeIfDue(Instant.ofEpochMilli(now + DAY)))
        assertNull(env.db.babyDao().getById("late"))
    }

    @Test
    fun aLastRunInTheFutureCountsAsDue() = runBlocking {
        assertTrue(env.purge.purgeIfDue(Instant.ofEpochMilli(now + 10 * DAY)))
        assertTrue(env.purge.purgeIfDue(Instant.ofEpochMilli(now)))
    }
}
