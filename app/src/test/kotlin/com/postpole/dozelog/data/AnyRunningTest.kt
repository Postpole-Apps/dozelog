package com.postpole.dozelog.data

import com.postpole.dozelog.data.db.EntryType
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

/** `observeAnyRunning` backs the "no interstitial while a timer runs (paused counts)" rule. */
@RunWith(RobolectricTestRunner::class)
class AnyRunningTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var env: DbEnv

    @Before fun setUp() { env = DbEnv(tmp.root) }

    @After fun tearDown() = env.close()

    private suspend fun anyRunning() = env.entries.observeAnyRunning().first()

    @Test fun noEntries_isFalse() = runBlocking {
        env.babies.add(baby())
        assertEquals(false, anyRunning())
    }

    @Test fun completedEntry_isFalse() = runBlocking {
        env.babies.add(baby())
        env.entries.insert(logEntry("done", type = EntryType.SLEEP, startAt = T0, endAt = T0 + HOUR))
        assertEquals(false, anyRunning())
    }

    @Test fun runningTimer_isTrue_andStopsWhenDeleted() = runBlocking {
        env.babies.add(baby())
        env.entries.insert(logEntry("timer", type = EntryType.SLEEP, startAt = T0, endAt = null))
        assertEquals(true, anyRunning())
        env.entries.softDelete("timer")
        assertEquals(false, anyRunning())
    }

    @Test fun pausedTimer_countsAsRunning() = runBlocking {
        env.babies.add(baby())
        env.entries.insert(logEntry("paused", type = EntryType.SLEEP, startAt = T0, endAt = null).copy(pausedMs = 5 * MIN))
        assertEquals(true, anyRunning())
    }

    @Test fun anyBaby_counts() = runBlocking {
        env.babies.add(baby("a"))
        env.babies.add(baby("b"))
        env.entries.insert(logEntry("timer", babyId = "b", type = EntryType.SLEEP, startAt = T0, endAt = null))
        assertEquals(true, anyRunning())
    }
}
