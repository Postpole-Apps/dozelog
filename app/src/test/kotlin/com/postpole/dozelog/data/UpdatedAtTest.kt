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
    private lateinit var env: DbEnv

    @Before fun setUp() { env = DbEnv(tmp.root) }

    @After fun tearDown() = env.close()

    private suspend fun babyAt() = env.db.babyDao().getById("baby-1")!!.updatedAt

    @Test
    fun insertSetsItFromTheClock() = runBlocking {
        env.clock.nowMs = T0 + 5
        env.babies.add(baby(updatedAt = 1))
        assertEquals(T0 + 5, babyAt())
        assertEquals(env.deviceIds.get(), env.db.babyDao().getById("baby-1")!!.deviceId)
    }

    @Test
    fun editSoftDeleteAndUndoEachStrictlyIncrease() = runBlocking {
        env.babies.add(baby())
        var last = babyAt()
        suspend fun step(label: String, op: suspend () -> Unit) {
            op()
            val now = babyAt()
            assertTrue("$label: $now > $last", now > last)
            last = now
        }
        env.clock.nowMs += 1_000
        step("edit") { env.babies.update(baby().copy(name = "Renamed")) }
        env.clock.nowMs += 1_000
        step("archive") { env.babies.archive("baby-1") }
        env.clock.nowMs += 1_000
        step("soft delete") { env.babies.softDelete("baby-1") }
        env.clock.nowMs += 1_000
        step("undo") { env.babies.undoDelete("baby-1") }
    }

    @Test
    fun stillIncreasesWhenTheClockMovesBackOneHour() = runBlocking {
        env.babies.add(baby())
        var last = babyAt()
        env.clock.nowMs -= HOUR
        env.babies.update(baby().copy(name = "a"))
        assertEquals(last + 1, babyAt()).also { last = babyAt() }
        env.clock.nowMs -= HOUR
        env.babies.softDelete("baby-1")
        assertEquals(last + 1, babyAt()).also { last = babyAt() }
        env.clock.nowMs -= HOUR
        env.babies.undoDelete("baby-1")
        assertEquals(last + 1, babyAt())
    }

    @Test
    fun stillIncreasesForTwoWritesInTheSameMillisecond() = runBlocking {
        env.babies.add(baby())
        val values = mutableListOf(babyAt())
        repeat(5) {
            env.babies.update(baby().copy(name = "n$it")) // the clock never moves
            values += babyAt()
        }
        assertEquals(values.sorted().distinct(), values)
    }

    @Test
    fun entriesAndGrowthFollowTheSameRule() = runBlocking {
        env.babies.add(baby())
        env.entries.insert(logEntry("e1", type = EntryType.NOTE))
        env.growthRepo.insert(growth("g1"))
        val dao = env.db.logEntryDao()
        val g = env.db.growthDao()
        assertEquals(T0, dao.getById("e1")!!.updatedAt)
        assertEquals(T0, g.getById("g1")!!.updatedAt)

        env.clock.nowMs -= HOUR
        var e = dao.getById("e1")!!.updatedAt
        var gr = g.getById("g1")!!.updatedAt
        for (op in listOf("edit", "delete", "undo")) {
            when (op) {
                "edit" -> { env.entries.update(logEntry("e1", type = EntryType.NOTE)); env.growthRepo.update(growth("g1")) }
                "delete" -> { env.entries.softDelete("e1"); env.growthRepo.softDelete("g1") }
                else -> { env.entries.undoDelete("e1"); env.growthRepo.undoDelete("g1") }
            }
            assertEquals(op, e + 1, dao.getById("e1")!!.updatedAt)
            assertEquals(op, gr + 1, g.getById("g1")!!.updatedAt)
            e += 1
            gr += 1
        }
    }
}
