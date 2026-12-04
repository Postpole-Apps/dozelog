package com.postpole.dozelog.data

import com.postpole.dozelog.data.db.EntryType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AnyRunningTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var env: DbEnv

    @Before fun setUp() {
        env = DbEnv(tmp.root)
        runBlocking { env.babies.add(baby()) }
    }

    @After fun tearDown() = env.close()

    private suspend fun anyRunning() = env.entries.observeAnyRunning().first()

    @Test fun noEntries_isFalse() = runBlocking { assertFalse(anyRunning()) }

    @Test fun finishedEntry_isFalse() = runBlocking {
        env.entries.insert(logEntry("e1", type = EntryType.SLEEP, startAt = T0, endAt = T0 + HOUR))
        assertFalse(anyRunning())
    }

    @Test fun openEntry_isTrue() = runBlocking {
        env.entries.insert(logEntry("e1", type = EntryType.SLEEP, startAt = T0, endAt = null))
        assertTrue(anyRunning())
    }

    @Test fun pausedTimer_countsAsRunning() = runBlocking {
        // A paused timer has accumulated pausedMs but still has no endAt.
        env.entries.insert(logEntry("e1", type = EntryType.BREAST, startAt = T0, endAt = null).copy(pausedMs = 5 * MIN))
        assertTrue(anyRunning())
    }

    @Test fun deletedRunningEntry_isIgnored() = runBlocking {
        env.entries.insert(logEntry("e1", type = EntryType.SLEEP, startAt = T0, endAt = null, deleted = true))
        assertFalse(anyRunning())
    }

    @Test fun anyBabysTimerCounts() = runBlocking {
        env.babies.add(baby(id = "baby-2"))
        env.entries.insert(logEntry("e1", babyId = "baby-2", type = EntryType.SLEEP, startAt = T0, endAt = null))
        assertTrue(anyRunning())
    }
}
