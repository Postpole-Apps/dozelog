package com.postpole.dozelog.domain.totals

import com.postpole.dozelog.data.db.BreastSegment
import com.postpole.dozelog.data.db.DiaperKind
import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.data.db.LogEntry
import com.postpole.dozelog.data.db.PumpMode
import com.postpole.dozelog.data.db.Side
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

class TotalsEngineTest {
    private val london = ZoneId.of("Europe/London")
    private val utc = ZoneId.of("UTC")
    private val min = 60_000L
    private val hour = 60 * min

    private fun ms(zone: ZoneId, y: Int, mo: Int, d: Int, h: Int, m: Int = 0): Long =
        LocalDateTime.of(y, mo, d, h, m).atZone(zone).toInstant().toEpochMilli()

    private fun entry(
        id: String,
        type: EntryType,
        start: Long,
        end: Long?,
        amountMl: Double? = null,
        pausedMs: Long = 0,
        left: Double? = null,
        right: Double? = null,
        mode: PumpMode? = null,
        diaper: DiaperKind? = null,
        deleted: Boolean = false,
    ) = LogEntry(
        id = id, babyId = "b", type = type, startAt = start, endAt = end, zoneOffsetMin = 0,
        bottleContent = null, amountMl = amountMl, pumpLeftMl = left, pumpRightMl = right, pumpMode = mode,
        diaperKind = diaper, sleepPlace = null, solidsText = null, solidsAmount = null, solidsUnit = null,
        note = null, pausedMs = pausedMs, createdAt = 0, updatedAt = 0, deviceId = "d", deleted = deleted,
    )

    private fun segment(id: String, entryId: String, side: Side, start: Long, end: Long?) =
        BreastSegment(id, entryId, side, start, end, 0, 0, "d")

    private fun engine(entries: List<LogEntry>, segments: List<BreastSegment> = emptyList(), zone: ZoneId = utc, now: Long = 0) =
        TotalsEngine(entries, segments, zone, Instant.ofEpochMilli(now))

    // --- sleep ---

    @Test
    fun sleepCrossingMidnightIsSplitAndTheLongestStretchIsUnsplit() {
        val sleep = entry("s", EntryType.SLEEP, ms(london, 2026, 1, 10, 22, 30), ms(london, 2026, 1, 11, 6, 10))
        val e = engine(listOf(sleep), zone = london)

        val day1 = e.dayTotals(LocalDate.of(2026, 1, 10))
        val day2 = e.dayTotals(LocalDate.of(2026, 1, 11))

        assertEquals(1 * hour + 30 * min, day1.sleepMs)
        assertEquals(6 * hour + 10 * min, day2.sleepMs)
        assertEquals(7 * hour + 40 * min, day1.longestSleepMs)
        assertEquals(7 * hour + 40 * min, day2.longestSleepMs)
        assertEquals(0L, e.dayTotals(LocalDate.of(2026, 1, 12)).sleepMs)
        assertEquals(0L, e.dayTotals(LocalDate.of(2026, 1, 9)).longestSleepMs)
    }

    @Test
    fun springForwardDayIs23HoursLong() {
        // 2026-03-29: Europe/London goes 01:00 GMT -> 02:00 BST.
        val sleep = entry("s", EntryType.SLEEP, ms(utc, 2026, 3, 28, 12), ms(utc, 2026, 3, 30, 12))
        val e = engine(listOf(sleep), zone = london)
        assertEquals(23 * hour, e.dayTotals(LocalDate.of(2026, 3, 29)).sleepMs)
        assertEquals(12 * hour, e.dayTotals(LocalDate.of(2026, 3, 28)).sleepMs) // 12:00Z to midnight
        assertEquals(13 * hour, e.dayTotals(LocalDate.of(2026, 3, 30)).sleepMs) // BST midnight is 23:00Z
    }

    @Test
    fun fallBackDayIs25HoursLong() {
        // 2026-10-25: Europe/London goes 02:00 BST -> 01:00 GMT.
        val sleep = entry("s", EntryType.SLEEP, ms(utc, 2026, 10, 24, 12), ms(utc, 2026, 10, 26, 12))
        val e = engine(listOf(sleep), zone = london)
        assertEquals(25 * hour, e.dayTotals(LocalDate.of(2026, 10, 25)).sleepMs)
    }

    @Test
    fun sleepAcrossTheDstChangeKeepsItsWallTimeSplitCorrect() {
        // 23:00 on the 28th (GMT) to 12:00 on the 29th (BST) is 12 h of real time.
        val sleep = entry("s", EntryType.SLEEP, ms(london, 2026, 3, 28, 23), ms(london, 2026, 3, 29, 12))
        val e = engine(listOf(sleep), zone = london)
        val d28 = e.dayTotals(LocalDate.of(2026, 3, 28)).sleepMs
        val d29 = e.dayTotals(LocalDate.of(2026, 3, 29)).sleepMs
        assertEquals(1 * hour, d28)
        assertEquals(11 * hour, d29)
        assertEquals(12 * hour, d28 + d29)
        assertEquals(12 * hour, e.dayTotals(LocalDate.of(2026, 3, 29)).longestSleepMs)
    }

    @Test
    fun feedsAreAssignedToTheLocalDayAcrossDst() {
        // Fall-back night: 00:30 BST on the 25th is 23:30Z on the 24th, still the 25th locally.
        val feed = entry("f", EntryType.BOTTLE, ms(london, 2026, 10, 25, 0, 30), null, amountMl = 100.0)
        val e = engine(listOf(feed), zone = london)
        assertEquals(1, e.dayTotals(LocalDate.of(2026, 10, 25)).feeds)
        assertEquals(0, e.dayTotals(LocalDate.of(2026, 10, 24)).feeds)
    }

    // --- breast ---

    @Test
    fun sideSwitchingWithAPauseCountsOnlyNursingTime() {
        val t0 = ms(utc, 2026, 1, 10, 9)
        val breast = entry("br", EntryType.BREAST, t0, t0 + 17 * min, pausedMs = 2 * min)
        val segs = listOf(
            segment("a", "br", Side.LEFT, t0, t0 + 5 * min),
            // 2 min paused here
            segment("b", "br", Side.RIGHT, t0 + 7 * min, t0 + 14 * min),
            segment("c", "br", Side.LEFT, t0 + 14 * min, t0 + 17 * min),
        )
        val e = engine(listOf(breast), segs)
        val totals = e.dayTotals(LocalDate.of(2026, 1, 10))

        assertEquals(8 * min, totals.breastLeftMs)
        assertEquals(7 * min, totals.breastRightMs)
        assertEquals(15 * min, totals.breastMs)
        assertEquals(15 * min, e.breastDurationMs(breast))
        assertEquals(8 * min, e.breastDurationMs(breast, Side.LEFT))
        assertEquals(7 * min, e.breastDurationMs(breast, Side.RIGHT))
        assertEquals(17 * min, e.breastWallClockSpanMs(breast)) // reported separately
        assertEquals(1, totals.feeds)
    }

    @Test
    fun aRunningSegmentIsIgnored() {
        val t0 = ms(utc, 2026, 1, 10, 9)
        val breast = entry("br", EntryType.BREAST, t0, t0 + 10 * min)
        val segs = listOf(segment("a", "br", Side.LEFT, t0, t0 + 5 * min), segment("b", "br", Side.RIGHT, t0 + 5 * min, null))
        assertEquals(5 * min, engine(listOf(breast), segs).dayTotals(LocalDate.of(2026, 1, 10)).breastMs)
    }

    // --- pump ---

    @Test
    fun dualPumpIsCountedOnce() {
        val t0 = ms(utc, 2026, 1, 10, 10)
        val pump = entry("p", EntryType.PUMP, t0, t0 + 20 * min, left = 50.0, right = 60.0, mode = PumpMode.BOTH)
        val totals = engine(listOf(pump)).dayTotals(LocalDate.of(2026, 1, 10))
        assertEquals(20 * min, totals.pumpMs)
        assertEquals(110.0, totals.pumpMl, 0.0)
        assertEquals(0, totals.feeds)
    }

    @Test
    fun pumpVolumeUsesTheTotalWhenEnteredAsATotalAndSubtractsPauses() {
        val t0 = ms(utc, 2026, 1, 10, 10)
        val pump = entry("p", EntryType.PUMP, t0, t0 + 20 * min, amountMl = 90.0, pausedMs = 5 * min, mode = PumpMode.BOTH)
        val totals = engine(listOf(pump)).dayTotals(LocalDate.of(2026, 1, 10))
        assertEquals(90.0, totals.pumpMl, 0.0)
        assertEquals(15 * min, totals.pumpMs)
    }

    // --- bottle, diapers ---

    @Test
    fun bottleVolumeAndDiapersAreSummedForTheLocalDay() {
        val d = LocalDate.of(2026, 1, 10)
        val list = listOf(
            entry("b1", EntryType.BOTTLE, ms(utc, 2026, 1, 10, 0, 0), null, amountMl = 100.0),
            entry("b2", EntryType.BOTTLE, ms(utc, 2026, 1, 10, 23, 59), null, amountMl = 50.5),
            entry("b3", EntryType.BOTTLE, ms(utc, 2026, 1, 11, 0, 0), null, amountMl = 999.0),
            entry("d1", EntryType.DIAPER, ms(utc, 2026, 1, 10, 8), null, diaper = DiaperKind.WET),
            entry("d2", EntryType.DIAPER, ms(utc, 2026, 1, 10, 9), null, diaper = DiaperKind.WET),
            entry("d3", EntryType.DIAPER, ms(utc, 2026, 1, 10, 10), null, diaper = DiaperKind.DIRTY),
        )
        val t = engine(list).dayTotals(d)
        assertEquals(150.5, t.bottleMl, 0.0)
        assertEquals(2, t.feeds)
        assertEquals(2, t.diapersByKind.getValue(DiaperKind.WET))
        assertEquals(1, t.diapersByKind.getValue(DiaperKind.DIRTY))
        assertEquals(0, t.diapersByKind.getValue(DiaperKind.MIXED))
    }

    // --- feed timing ---

    @Test
    fun feedIntervalAcrossMidnightIs150Minutes() {
        val a = entry("a", EntryType.BOTTLE, ms(utc, 2026, 1, 10, 23, 10), null, amountMl = 90.0)
        val b = entry("b", EntryType.BREAST, ms(utc, 2026, 1, 11, 1, 40), ms(utc, 2026, 1, 11, 1, 55))
        assertEquals(listOf(150L), engine(listOf(b, a)).feedIntervalsMinutes())
    }

    @Test
    fun feedIntervalUsesAbsoluteTimeAcrossDst() {
        // 00:30 BST and 01:10 GMT (after the fall-back) are 1 h 40 m apart in real time.
        val a = entry("a", EntryType.BOTTLE, ms(utc, 2026, 10, 24, 23, 30), null)
        val b = entry("b", EntryType.BOTTLE, ms(utc, 2026, 10, 25, 1, 10), null)
        assertEquals(listOf(100L), engine(listOf(a, b), zone = london).feedIntervalsMinutes())
    }

    @Test
    fun pumpAndSolidsAreNotFeeds() {
        val t0 = ms(utc, 2026, 1, 10, 10)
        val list = listOf(
            entry("p", EntryType.PUMP, t0, t0 + 10 * min),
            entry("s", EntryType.SOLIDS, t0 + hour, null),
        )
        val e = engine(list, now = t0 + 2 * hour)
        assertNull(e.lastCompletedFeed())
        assertNull(e.sinceLastFeedMs())
        assertEquals(emptyList<Long>(), e.feedIntervalsMinutes())
    }

    @Test
    fun sinceLastFeedFromStartVersusFromEnd() {
        val start = ms(utc, 2026, 1, 10, 10)
        val feed = entry("f", EntryType.BREAST, start, start + 20 * min)
        val e = engine(listOf(feed), now = start + hour)
        assertEquals(60 * min, e.sinceLastFeedMs())
        assertEquals(60 * min, e.sinceLastFeedMs(fromEnd = false))
        assertEquals(40 * min, e.sinceLastFeedMs(fromEnd = true))
    }

    @Test
    fun sinceLastFeedFromEndFallsBackToStartForInstantBottles() {
        val start = ms(utc, 2026, 1, 10, 10)
        val bottle = entry("f", EntryType.BOTTLE, start, null)
        assertEquals(30 * min, engine(listOf(bottle), now = start + 30 * min).sinceLastFeedMs(fromEnd = true))
    }

    @Test
    fun previousFeedIgnoresTheRunningFeed() {
        val done = ms(utc, 2026, 1, 10, 8)
        val running = ms(utc, 2026, 1, 10, 10, 55)
        val list = listOf(
            entry("done", EntryType.BREAST, done, done + 15 * min),
            entry("run", EntryType.BREAST, running, null),
        )
        val e = engine(list, now = running + 5 * min)
        assertEquals("done", e.lastCompletedFeed()?.id)
        assertEquals(LocalTime.of(8, 0), e.previousFeedClockTime())
        assertEquals(running + 5 * min - done, e.sinceLastFeedMs())
    }

    @Test
    fun previousFeedClockTimeIsInTheDeviceZone() {
        val feed = entry("f", EntryType.BOTTLE, ms(utc, 2026, 7, 1, 8), null) // 09:00 BST
        assertEquals(LocalTime.of(9, 0), engine(listOf(feed), zone = london).previousFeedClockTime())
    }

    // --- running timers and deleted rows ---

    @Test
    fun runningTimersAreExcludedFromAllTotals() {
        val t0 = ms(utc, 2026, 1, 10, 9)
        val list = listOf(
            entry("sl", EntryType.SLEEP, t0, null),
            entry("pu", EntryType.PUMP, t0, null, amountMl = 80.0),
            entry("br", EntryType.BREAST, t0, null),
        )
        val segs = listOf(segment("s", "br", Side.LEFT, t0, t0 + 5 * min))
        val e = engine(list, segs, now = t0 + hour)
        val t = e.dayTotals(LocalDate.of(2026, 1, 10))
        assertEquals(
            DayTotals(0, 0, 0, 0.0, 0.0, 0, 0, 0, DiaperKind.entries.associateWith { 0 }),
            t,
        )
        assertNull(e.lastCompletedFeed())
        assertEquals(emptyList<Long>(), e.feedIntervalsMinutes())
    }

    @Test
    fun deletedRowsAreIgnored() {
        val t0 = ms(utc, 2026, 1, 10, 9)
        val gone = entry("g", EntryType.BOTTLE, t0, null, amountMl = 100.0, deleted = true)
        assertEquals(0.0, engine(listOf(gone)).dayTotals(LocalDate.of(2026, 1, 10)).bottleMl, 0.0)
        assertNull(engine(listOf(gone)).lastCompletedFeed())
    }

    @Test
    fun emptyDayIsAllZero() {
        val t = engine(emptyList()).dayTotals(LocalDate.of(2026, 1, 10))
        assertEquals(0, t.feeds)
        assertEquals(0L, t.sleepMs)
        assertEquals(0.0, t.bottleMl, 0.0)
    }
}
