package com.postpole.dozelog.data

import com.postpole.dozelog.data.db.DiaperKind
import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.data.db.Side
import com.postpole.dozelog.domain.report.ReportRange
import com.postpole.dozelog.domain.report.buildReport
import com.postpole.dozelog.domain.report.reportWindow
import com.postpole.dozelog.domain.totals.TotalsEngine
import kotlinx.coroutines.flow.first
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
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/** Room DAO and repository edge cases: soft delete and undo, two babies kept apart, purge, and DB-to-totals. */
@RunWith(RobolectricTestRunner::class)
class DataLayerEdgeTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var env: DbEnv
    private val utc = ZoneOffset.UTC
    private val newYork = ZoneId.of("America/New_York")
    private val day: LocalDate = Instant.ofEpochMilli(T0).atZone(utc).toLocalDate()
    private val from: Instant = Instant.ofEpochMilli(T0 - 2 * DAY)
    private val to: Instant = Instant.ofEpochMilli(T0 + 2 * DAY)

    @Before fun setUp() { env = DbEnv(tmp.root) }

    @After fun tearDown() = env.close()

    private suspend fun seedTwoBabies() {
        env.babies.add(baby("a"))
        env.babies.add(baby("b"))
    }

    // --- two babies do not leak ------------------------------------------------------------------------------

    @Test fun twoBabiesDoNotShareTheDayOrRangeReads() = runBlocking {
        seedTwoBabies()
        env.entries.insert(logEntry("a1", babyId = "a", startAt = T0, amountMl = 100.0))
        env.entries.insert(logEntry("b1", babyId = "b", startAt = T0, amountMl = 50.0))
        assertEquals(listOf("a1"), env.entries.observeDay("a", day, utc).first().entries.map { it.id })
        assertEquals(listOf("b1"), env.entries.observeDay("b", day, utc).first().entries.map { it.id })
        assertEquals(listOf("a1"), env.entries.observeRange("a", from, to).first().entries.map { it.id })
        assertEquals(listOf("b1"), env.entries.observeRange("b", from, to).first().entries.map { it.id })
    }

    @Test fun twoBabiesDoNotShareSegments() = runBlocking {
        seedTwoBabies()
        env.entries.insert(
            logEntry("ea", babyId = "a", type = EntryType.BREAST, startAt = T0, endAt = T0 + 10 * MIN),
            listOf(segment("sa", "ea", Side.LEFT, T0, T0 + 10 * MIN)),
        )
        env.entries.insert(
            logEntry("eb", babyId = "b", type = EntryType.BREAST, startAt = T0, endAt = T0 + 5 * MIN),
            listOf(segment("sb", "eb", Side.RIGHT, T0, T0 + 5 * MIN)),
        )
        assertEquals(listOf("sa"), env.entries.observeRange("a", from, to).first().segments.map { it.id })
        assertEquals(listOf("sb"), env.entries.observeRange("b", from, to).first().segments.map { it.id })
    }

    @Test fun twoBabiesDoNotShareLatestFeedRunningOrLastBottle() = runBlocking {
        seedTwoBabies()
        env.entries.insert(logEntry("a-bottle", babyId = "a", startAt = T0, amountMl = 120.0))
        env.entries.insert(logEntry("b-bottle", babyId = "b", startAt = T0 + HOUR, amountMl = 60.0))
        env.entries.insert(logEntry("b-run", babyId = "b", type = EntryType.SLEEP, startAt = T0 + 2 * HOUR, endAt = null))
        assertEquals("a-bottle", env.entries.latestFeed("a").first()?.id)
        assertEquals("b-bottle", env.entries.latestFeed("b").first()?.id)
        assertEquals(120.0, env.entries.lastBottleMl("a").first()!!, 0.0)
        assertEquals(60.0, env.entries.lastBottleMl("b").first()!!, 0.0)
        assertEquals(0, env.entries.running("a").first().size)
        assertEquals(listOf("b-run"), env.entries.running("b").first().map { it.id })
        assertEquals(1, env.entries.countForBaby("a").first())
        assertEquals(2, env.entries.countForBaby("b").first())
    }

    @Test fun deletingAnEntryOfOneBabyLeavesTheOtherBabyUntouched() = runBlocking {
        seedTwoBabies()
        env.entries.insert(logEntry("same-time-a", babyId = "a", startAt = T0, amountMl = 1.0))
        env.entries.insert(logEntry("same-time-b", babyId = "b", startAt = T0, amountMl = 2.0))
        env.entries.softDelete("same-time-a")
        assertEquals(0, env.entries.observeDay("a", day, utc).first().entries.size)
        assertEquals(listOf("same-time-b"), env.entries.observeDay("b", day, utc).first().entries.map { it.id })
        assertEquals(1, env.entries.countAllActive().first())
    }

    @Test fun deletingABabyDoesNotTouchTheOtherBabysEntriesOrTotals() = runBlocking {
        seedTwoBabies()
        env.entries.insert(logEntry("a1", babyId = "a", startAt = T0, amountMl = 100.0))
        env.entries.insert(logEntry("b1", babyId = "b", startAt = T0, amountMl = 50.0))
        env.babies.softDelete("a")
        assertEquals(0, env.entries.observeDay("a", day, utc).first().entries.size)
        val b = TotalsEngine.dayTotals(env.entries.observeDay("b", day, utc).first().entries, emptyList(), day, utc)
        assertEquals(50.0, b.bottleMl, 0.0)
        assertFalse(env.db.logEntryDao().getById("b1")!!.deleted)
    }

    @Test fun distinctDaysAreCountedPerBaby() = runBlocking {
        seedTwoBabies()
        env.entries.insert(logEntry("a1", babyId = "a", startAt = T0))
        env.entries.insert(logEntry("b1", babyId = "b", startAt = T0 - 3 * DAY))
        assertEquals(listOf(day), env.entries.distinctDaysWithEntries("a", utc).first())
        assertEquals(listOf(day.minusDays(3)), env.entries.distinctDaysWithEntries("b", utc).first())
    }

    // --- soft delete and undo --------------------------------------------------------------------------------

    @Test fun softDeleteKeepsTheRowAsATombstoneAndUndoBringsItBack() = runBlocking {
        env.babies.add(baby("a"))
        env.entries.insert(logEntry("e", babyId = "a", startAt = T0, amountMl = 80.0))
        env.entries.softDelete("e")
        val gone = env.db.logEntryDao().getById("e")!!
        assertTrue(gone.deleted)
        assertEquals(80.0, gone.amountMl!!, 0.0)
        env.entries.undoDelete("e")
        val back = env.db.logEntryDao().getById("e")!!
        assertFalse(back.deleted)
        assertEquals(80.0, back.amountMl!!, 0.0)
        assertEquals(1, env.entries.observeDay("a", day, utc).first().entries.size)
    }

    @Test fun undoOfALiveEntryChangesNothing() = runBlocking {
        env.babies.add(baby("a"))
        env.entries.insert(logEntry("e", babyId = "a", startAt = T0, amountMl = 80.0))
        val before = env.db.logEntryDao().getById("e")!!
        env.clock.nowMs += HOUR
        env.entries.undoDelete("e")
        assertEquals(before, env.db.logEntryDao().getById("e"))
    }

    @Test fun deletingTwiceKeepsTheFirstDeleteTime() = runBlocking {
        env.babies.add(baby("a"))
        env.entries.insert(logEntry("e", babyId = "a", startAt = T0))
        env.entries.softDelete("e")
        val first = env.db.logEntryDao().getById("e")!!.updatedAt
        env.clock.nowMs += DAY
        env.entries.softDelete("e")
        assertEquals(first, env.db.logEntryDao().getById("e")!!.updatedAt)
    }

    @Test fun undoingAnEntryDoesNotRestoreASegmentDeletedEarlier() = runBlocking {
        env.babies.add(baby("a"))
        env.entries.insert(
            logEntry("e", babyId = "a", type = EntryType.BREAST, startAt = T0, endAt = T0 + 10 * MIN),
            listOf(
                segment("kept", "e", Side.LEFT, T0, T0 + 5 * MIN),
                segment("removed", "e", Side.RIGHT, T0 + 5 * MIN, T0 + 10 * MIN),
            ),
        )
        env.db.breastSegmentDao().update(env.db.breastSegmentDao().getById("removed")!!.copy(deleted = true, updatedAt = T0 - 5000))
        env.clock.nowMs += HOUR
        env.entries.softDelete("e")
        env.clock.nowMs += HOUR
        env.entries.undoDelete("e")
        assertEquals(listOf("kept"), env.entries.observeDay("a", day, utc).first().segments.map { it.id })
        assertTrue(env.db.breastSegmentDao().getById("removed")!!.deleted)
    }

    @Test fun aDeletedEntryIsLeftOutOfTotalsAndComesBackOnUndo() = runBlocking {
        env.babies.add(baby("a"))
        env.entries.insert(logEntry("e", babyId = "a", startAt = T0, amountMl = 80.0))
        suspend fun total() = TotalsEngine.dayTotals(env.entries.observeDay("a", day, utc).first().entries, emptyList(), day, utc)
        assertEquals(80.0, total().bottleMl, 0.0)
        env.entries.softDelete("e")
        assertEquals(0.0, total().bottleMl, 0.0)
        assertEquals(0, total().feeds)
        env.entries.undoDelete("e")
        assertEquals(80.0, total().bottleMl, 0.0)
    }

    // --- purge -----------------------------------------------------------------------------------------------

    @Test fun purgeRemovesOnlyTombstonesPastRetentionAndKeepsBothBabiesLiveRows() = runBlocking {
        seedTwoBabies()
        val old = T0 - 31 * DAY
        val recent = T0 - 29 * DAY
        val dao = env.db.logEntryDao()
        dao.insert(logEntry("a-old-dead", babyId = "a", updatedAt = old, deleted = true))
        dao.insert(logEntry("a-recent-dead", babyId = "a", updatedAt = recent, deleted = true))
        dao.insert(logEntry("a-old-live", babyId = "a", updatedAt = old))
        dao.insert(logEntry("b-old-dead", babyId = "b", updatedAt = old, deleted = true))
        dao.insert(logEntry("b-live", babyId = "b", updatedAt = T0))

        assertTrue(env.purge.purgeIfDue(Instant.ofEpochMilli(T0)))

        assertNull(dao.getById("a-old-dead"))
        assertNull(dao.getById("b-old-dead"))
        assertNotNull(dao.getById("a-recent-dead"))
        assertNotNull(dao.getById("a-old-live"))
        assertNotNull(dao.getById("b-live"))
        assertEquals(2, env.entries.countAllActive().first())
    }

    @Test fun aPurgedTombstoneCannotBeUndone() = runBlocking {
        env.babies.add(baby("a"))
        env.entries.insert(logEntry("e", babyId = "a", startAt = T0))
        env.entries.softDelete("e")
        env.clock.nowMs = T0 + 31 * DAY
        assertTrue(env.purge.purgeIfDue(Instant.ofEpochMilli(env.clock.nowMs)))
        env.entries.undoDelete("e")
        assertNull(env.db.logEntryDao().getById("e"))
    }

    @Test fun purgeDoesNotRemoveTheSegmentsOfALiveEntry() = runBlocking {
        env.babies.add(baby("a"))
        val old = T0 - 40 * DAY
        env.db.logEntryDao().insert(logEntry("live", babyId = "a", type = EntryType.BREAST, updatedAt = old))
        env.db.breastSegmentDao().insert(segment("s-live", "live", Side.LEFT, T0, T0 + MIN, updatedAt = old))
        env.db.breastSegmentDao().insert(segment("s-dead", "live", Side.RIGHT, T0, T0 + MIN, updatedAt = old, deleted = true))
        env.purge.purgeIfDue(Instant.ofEpochMilli(T0))
        assertNotNull(env.db.breastSegmentDao().getById("s-live"))
        assertNull(env.db.breastSegmentDao().getById("s-dead"))
    }

    // --- stored rows to totals, on a daylight-saving day ---------------------------------------------------

    private fun at(day: LocalDate, hour: Int, minute: Int = 0): Long =
        LocalDateTime.of(day, java.time.LocalTime.of(hour, minute)).atZone(newYork).toInstant().toEpochMilli()

    @Test fun storedRowsGiveTheSameTotalsOnTodayAndInTheReportOnAFallBackDay() = runBlocking {
        env.babies.add(baby("a"))
        val fallBack = LocalDate.of(2026, 11, 1)
        env.entries.insert(logEntry("n", babyId = "a", type = EntryType.SLEEP, startAt = at(fallBack.minusDays(1), 22), endAt = at(fallBack, 6)))
        env.entries.insert(logEntry("b1", babyId = "a", startAt = at(fallBack, 0, 30), amountMl = 70.0))
        env.entries.insert(logEntry("b2", babyId = "a", startAt = at(fallBack, 23, 30), amountMl = 80.0))
        env.entries.insert(logEntry("d", babyId = "a", type = EntryType.DIAPER, startAt = at(fallBack, 8)).copy(diaperKind = DiaperKind.WET))

        val today = fallBack.plusDays(1)
        val slice = env.entries.observeRange(
            "a", reportWindow(ReportRange.D7, today, newYork).start, reportWindow(ReportRange.D7, today, newYork).end,
        ).first()
        val report = buildReport(baby("a"), slice.entries, slice.segments, emptyList(), ReportRange.D7, today, newYork)
        val row = report.days.single { it.date == fallBack }
        val todayView = env.entries.observeDay("a", fallBack, newYork).first()
        val t = TotalsEngine.dayTotals(todayView.entries, todayView.segments, fallBack, newYork)

        assertEquals(2, t.feeds)
        assertEquals(150.0, t.bottleMl, 0.0)
        assertEquals(7 * HOUR, t.sleepMs) // 00:00 to 06:00 on the 25-hour day
        assertEquals(t.feeds, row.feeds)
        assertEquals(t.bottleMl, row.bottleMl, 0.0)
        assertEquals(t.sleepMs, row.sleepMs)
        assertEquals(t.diapersByKind.values.sum(), row.diapers)
    }

    @Test fun aSleepAcrossMidnightIsReadByBothDaysFromTheDatabase() = runBlocking {
        env.babies.add(baby("a"))
        val night = LocalDate.of(2026, 3, 7)
        env.entries.insert(logEntry("n", babyId = "a", type = EntryType.SLEEP, startAt = at(night, 22), endAt = at(night.plusDays(1), 6)))
        val first = env.entries.observeDay("a", night, newYork).first()
        val second = env.entries.observeDay("a", night.plusDays(1), newYork).first()
        assertEquals(listOf("n"), first.entries.map { it.id })
        assertEquals(listOf("n"), second.entries.map { it.id })
        val sleep = TotalsEngine.dayTotals(first.entries, emptyList(), night, newYork).sleepMs +
            TotalsEngine.dayTotals(second.entries, emptyList(), night.plusDays(1), newYork).sleepMs
        assertEquals(7 * HOUR, sleep) // spring-forward night
    }

    @Test fun aRunningTimerIsInNoStoredTotal() = runBlocking {
        env.babies.add(baby("a"))
        env.entries.insert(logEntry("run", babyId = "a", type = EntryType.SLEEP, startAt = T0 - HOUR, endAt = null))
        val slice = env.entries.observeDay("a", day, utc).first()
        assertEquals(0L, TotalsEngine.dayTotals(slice.entries, slice.segments, day, utc).sleepMs)
    }
}
