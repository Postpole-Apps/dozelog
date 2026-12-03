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
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
class SoftDeleteTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var env: DbEnv
    private val zone = ZoneOffset.UTC
    private val day: LocalDate = Instant.ofEpochMilli(T0).atZone(zone).toLocalDate()
    private val from: Instant = Instant.ofEpochMilli(T0 - 2 * DAY)
    private val to: Instant = Instant.ofEpochMilli(T0 + 2 * DAY)

    @Before fun setUp() { env = DbEnv(tmp.root) }

    @After fun tearDown() = env.close()

    private suspend fun seedBaby() = env.babies.add(baby())

    @Test
    fun deletedEntryVanishesFromEveryEntryRead() = runBlocking {
        seedBaby()
        env.entries.insert(logEntry("feed", type = EntryType.BOTTLE, startAt = T0, endAt = T0 + MIN, amountMl = 90.0))
        env.entries.insert(logEntry("timer", type = EntryType.SLEEP, startAt = T0 + HOUR, endAt = null))
        assertEquals(2, env.entries.countAllActive().first())
        assertEquals("feed", env.entries.latestFeed("baby-1").first()?.id)
        assertEquals(1, env.entries.running("baby-1").first().size)
        assertEquals(listOf(day), env.entries.distinctDaysWithEntries("baby-1", zone).first())

        env.entries.softDelete("feed")
        env.entries.softDelete("timer")

        assertEquals(0, env.entries.observeDay("baby-1", day, zone).first().entries.size)
        assertEquals(0, env.entries.observeRange("baby-1", from, to).first().entries.size)
        assertNull(env.entries.latestFeed("baby-1").first())
        assertEquals(0, env.entries.running("baby-1").first().size)
        assertEquals(0, env.entries.countAllActive().first())
        assertEquals(emptyList<LocalDate>(), env.entries.distinctDaysWithEntries("baby-1", zone).first())

        env.entries.undoDelete("feed")
        assertEquals(1, env.entries.observeDay("baby-1", day, zone).first().entries.size)
    }

    @Test
    fun deletedBabyIsNotCountedActiveAndNotListed() = runBlocking {
        seedBaby()
        env.babies.add(baby("baby-2"))
        assertEquals(2, env.babies.countActive().first())
        env.babies.archive("baby-2")
        assertEquals(1, env.babies.countActive().first())
        assertEquals(2, env.babies.observeAll().first().size)
        env.babies.softDelete("baby-1")
        assertEquals(0, env.babies.countActive().first())
        assertEquals(listOf("baby-2"), env.babies.observeAll().first().map { it.id })
        assertEquals(emptyList<String>(), env.babies.observeActive().first().map { it.id })
    }

    @Test
    fun babyDeleteCascadesWithOneUpdatedAtAndUndoRestoresAll() = runBlocking {
        seedBaby()
        env.entries.insert(
            logEntry("breast", type = EntryType.BREAST, startAt = T0, endAt = T0 + 10 * MIN),
            listOf(segment("s1", "breast", Side.LEFT, T0, T0 + 5 * MIN), segment("s2", "breast", Side.RIGHT, T0 + 5 * MIN, T0 + 10 * MIN)),
        )
        env.entries.insert(logEntry("bottle", startAt = T0 + HOUR, endAt = T0 + HOUR))
        env.growthRepo.insert(growth("g1"))
        env.clock.nowMs += 1_000

        env.babies.softDelete("baby-1")

        val stamps = buildList {
            add(env.db.babyDao().getById("baby-1")!!.let { it.deleted to it.updatedAt })
            add(env.db.logEntryDao().getById("breast")!!.let { it.deleted to it.updatedAt })
            add(env.db.logEntryDao().getById("bottle")!!.let { it.deleted to it.updatedAt })
            add(env.db.breastSegmentDao().getById("s1")!!.let { it.deleted to it.updatedAt })
            add(env.db.breastSegmentDao().getById("s2")!!.let { it.deleted to it.updatedAt })
            add(env.db.growthDao().getById("g1")!!.let { it.deleted to it.updatedAt })
        }
        assertTrue(stamps.all { it.first })
        assertEquals("one shared updatedAt", 1, stamps.map { it.second }.toSet().size)
        assertEquals(0, env.entries.observeRange("baby-1", from, to).first().segments.size)
        assertEquals(0, env.growthRepo.observe("baby-1").first().size)

        val deletedAt = stamps.first().second
        assertEquals(T0 + 1_000, deletedAt)
        env.clock.nowMs += 1_000
        env.babies.undoDelete("baby-1")

        val restored = buildList {
            add(env.db.babyDao().getById("baby-1")!!.let { it.deleted to it.updatedAt })
            add(env.db.logEntryDao().getById("breast")!!.let { it.deleted to it.updatedAt })
            add(env.db.logEntryDao().getById("bottle")!!.let { it.deleted to it.updatedAt })
            add(env.db.breastSegmentDao().getById("s1")!!.let { it.deleted to it.updatedAt })
            add(env.db.breastSegmentDao().getById("s2")!!.let { it.deleted to it.updatedAt })
            add(env.db.growthDao().getById("g1")!!.let { it.deleted to it.updatedAt })
        }
        assertTrue(restored.none { it.first })
        assertTrue(restored.all { it.second > deletedAt })
        val slice = env.entries.observeRange("baby-1", from, to).first()
        assertEquals(2, slice.entries.size)
        assertEquals(2, slice.segments.size)
        assertEquals(1, env.growthRepo.observe("baby-1").first().size)
    }

    @Test
    fun undoKeepsAnEntryThatWasDeletedOnItsOwnBeforeTheBaby() = runBlocking {
        seedBaby()
        env.entries.insert(logEntry("keep", startAt = T0))
        env.entries.insert(logEntry("gone", startAt = T0 + HOUR))
        env.clock.nowMs += 1_000
        env.entries.softDelete("gone")
        env.clock.nowMs += 1_000
        env.babies.softDelete("baby-1")
        env.clock.nowMs += 1_000
        env.babies.undoDelete("baby-1")
        assertEquals(listOf("keep"), env.entries.observeRange("baby-1", from, to).first().entries.map { it.id })
    }

    @Test
    fun entryDeleteCascadesToItsSegmentsOnly() = runBlocking {
        seedBaby()
        env.entries.insert(logEntry("a", type = EntryType.BREAST, startAt = T0, endAt = T0 + 5 * MIN), listOf(segment("sa", "a", Side.LEFT, T0, T0 + 5 * MIN)))
        env.entries.insert(logEntry("b", type = EntryType.BREAST, startAt = T0 + HOUR, endAt = T0 + HOUR + 5 * MIN), listOf(segment("sb", "b", Side.LEFT, T0 + HOUR, T0 + HOUR + 5 * MIN)))
        env.clock.nowMs += 1_000
        env.entries.softDelete("a")
        val entry = env.db.logEntryDao().getById("a")!!
        val seg = env.db.breastSegmentDao().getById("sa")!!
        assertTrue(entry.deleted && seg.deleted)
        assertEquals(entry.updatedAt, seg.updatedAt)
        assertEquals(false, env.db.breastSegmentDao().getById("sb")!!.deleted)
        env.clock.nowMs += 1_000
        env.entries.undoDelete("a")
        assertEquals(false, env.db.breastSegmentDao().getById("sa")!!.deleted)
    }

    @Test
    fun deletingABabyWith500EntriesIsOneTransactionAndUndoRestoresThemAll() = runBlocking {
        seedBaby()
        repeat(500) { i ->
            env.entries.insert(logEntry("e$i", startAt = T0 + i * MIN, endAt = T0 + i * MIN + 1))
        }
        assertEquals(500, env.entries.countAllActive().first())
        env.clock.nowMs += 1_000
        env.babies.softDelete("baby-1")
        assertEquals(0, env.entries.countAllActive().first())
        assertEquals(1, (0 until 500).map { env.db.logEntryDao().getById("e$it")!!.updatedAt }.toSet().size)
        env.clock.nowMs += 1_000
        env.babies.undoDelete("baby-1")
        assertEquals(500, env.entries.countAllActive().first())
    }
}
