package com.postpole.dozelog.domain.totals

import com.postpole.dozelog.data.HOUR
import com.postpole.dozelog.data.MIN
import com.postpole.dozelog.data.db.DiaperKind
import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.data.db.PumpMode
import com.postpole.dozelog.data.db.Side
import com.postpole.dozelog.data.logEntry
import com.postpole.dozelog.data.segment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class TotalsEngineTest {
    private val utc = ZoneId.of("UTC")
    private val london = ZoneId.of("Europe/London")

    private fun at(zone: ZoneId, local: String): Long =
        LocalDateTime.parse(local).atZone(zone).toInstant().toEpochMilli()

    private fun sleep(id: String, start: Long, end: Long?) =
        logEntry(id, type = EntryType.SLEEP, startAt = start, endAt = end)

    private fun totals(
        entries: List<com.postpole.dozelog.data.db.LogEntry>,
        day: String,
        zone: ZoneId = utc,
        segments: List<com.postpole.dozelog.data.db.BreastSegment> = emptyList(),
    ) = TotalsEngine.dayTotals(entries, segments, LocalDate.parse(day), zone)

    // ---- sleep ----

    @Test
    fun sleepCrossingMidnightIsSplitAndTheLongestStretchIsUnsplit() {
        val s = sleep("s", at(utc, "2026-06-01T22:30"), at(utc, "2026-06-02T06:10"))
        val day1 = totals(listOf(s), "2026-06-01")
        val day2 = totals(listOf(s), "2026-06-02")
        assertEquals(90 * MIN, day1.sleepMs)
        assertEquals(6 * HOUR + 10 * MIN, day2.sleepMs)
        assertEquals(7 * HOUR + 40 * MIN, day1.longestSleepMs)
        assertEquals(7 * HOUR + 40 * MIN, day2.longestSleepMs)
        assertEquals(0L, totals(listOf(s), "2026-06-03").sleepMs)
        assertEquals(0L, totals(listOf(s), "2026-05-31").sleepMs)
    }

    @Test
    fun sleepEndingExactlyAtMidnightAddsNothingToTheNextDay() {
        val s = sleep("s", at(utc, "2026-06-01T22:00"), at(utc, "2026-06-02T00:00"))
        assertEquals(2 * HOUR, totals(listOf(s), "2026-06-01").sleepMs)
        assertEquals(0L, totals(listOf(s), "2026-06-02").sleepMs)
        assertEquals(0L, totals(listOf(s), "2026-06-02").longestSleepMs)
    }

    @Test
    fun severalSessionsAddUp() {
        val a = sleep("a", at(utc, "2026-06-01T01:00"), at(utc, "2026-06-01T03:00"))
        val b = sleep("b", at(utc, "2026-06-01T13:00"), at(utc, "2026-06-01T14:30"))
        val t = totals(listOf(a, b), "2026-06-01")
        assertEquals(3 * HOUR + 30 * MIN, t.sleepMs)
        assertEquals(2 * HOUR, t.longestSleepMs)
    }

    @Test
    fun springForwardDayIs23Hours() {
        val range = TotalsEngine.dayRange(LocalDate.parse("2026-03-29"), london)
        assertEquals(Duration.ofHours(23), Duration.between(range.start, range.end))
        // Asleep the whole of the 28th evening to the 30th lunchtime: the 29th counts 23 h, not 24.
        val s = sleep("s", at(london, "2026-03-28T12:00"), at(london, "2026-03-30T12:00"))
        assertEquals(23 * HOUR, totals(listOf(s), "2026-03-29", london).sleepMs)
        // 00:30 to 03:30 local crosses the missing hour, so it is 2 real hours.
        val gap = sleep("g", at(london, "2026-03-29T00:30"), at(london, "2026-03-29T03:30"))
        assertEquals(2 * HOUR, totals(listOf(gap), "2026-03-29", london).sleepMs)
        // 22:00 on the 28th (GMT) to 07:00 on the 29th (BST) is 8 real hours, split 2 h and 6 h.
        val night = sleep("n", at(london, "2026-03-28T22:00"), at(london, "2026-03-29T07:00"))
        assertEquals(2 * HOUR, totals(listOf(night), "2026-03-28", london).sleepMs)
        assertEquals(6 * HOUR, totals(listOf(night), "2026-03-29", london).sleepMs)
    }

    @Test
    fun fallBackDayIs25Hours() {
        val range = TotalsEngine.dayRange(LocalDate.parse("2026-10-25"), london)
        assertEquals(Duration.ofHours(25), Duration.between(range.start, range.end))
        val s = sleep("s", at(london, "2026-10-24T12:00"), at(london, "2026-10-26T12:00"))
        assertEquals(25 * HOUR, totals(listOf(s), "2026-10-25", london).sleepMs)
        // 22:00 on the 24th (BST) to 07:00 on the 25th (GMT) is 10 real hours: 2 h then 8 h.
        val night = sleep("n", at(london, "2026-10-24T22:00"), at(london, "2026-10-25T07:00"))
        assertEquals(2 * HOUR, totals(listOf(night), "2026-10-24", london).sleepMs)
        assertEquals(8 * HOUR, totals(listOf(night), "2026-10-25", london).sleepMs)
    }

    @Test
    fun feedsAreAttributedToTheLocalDayOfTheirStart() {
        val late = logEntry("f", type = EntryType.BOTTLE, startAt = at(london, "2026-03-29T23:30"), amountMl = 100.0)
        assertEquals(1, totals(listOf(late), "2026-03-29", london).feeds)
        assertEquals(0, totals(listOf(late), "2026-03-30", london).feeds)
        // The same instant is on a different local day in another zone.
        assertEquals(1, totals(listOf(late), "2026-03-30", ZoneId.of("Asia/Tokyo")).feeds)
    }

    // ---- breastfeeding ----

    @Test
    fun sideSwitchingWithAPauseCounts15MinutesLeft8RightIs7() {
        val start = at(utc, "2026-06-01T10:00")
        val entry = logEntry("b", type = EntryType.BREAST, startAt = start, endAt = start + 17 * MIN)
        val segs = listOf(
            segment("1", "b", Side.LEFT, start, start + 5 * MIN),
            // 2 minute pause: the clock is stopped between segments
            segment("2", "b", Side.RIGHT, start + 7 * MIN, start + 14 * MIN),
            segment("3", "b", Side.LEFT, start + 14 * MIN, start + 17 * MIN),
        )
        val d = TotalsEngine.breastDuration(entry, segs)
        assertEquals(15 * MIN, d.totalMs)
        assertEquals(8 * MIN, d.leftMs)
        assertEquals(7 * MIN, d.rightMs)
        assertEquals(17 * MIN, d.wallClockMs)

        val t = totals(listOf(entry), "2026-06-01", segments = segs)
        assertEquals(8 * MIN, t.breastLeftMs)
        assertEquals(7 * MIN, t.breastRightMs)
        assertEquals(1, t.feeds)
    }

    @Test
    fun pausedMsIsDeductedFromTheTotal() {
        val start = at(utc, "2026-06-01T10:00")
        val entry = logEntry("b", type = EntryType.BREAST, startAt = start, endAt = start + 9 * MIN).copy(pausedMs = 2 * MIN)
        val d = TotalsEngine.breastDuration(entry, listOf(segment("1", "b", Side.LEFT, start, start + 9 * MIN)))
        assertEquals(7 * MIN, d.totalMs)
        assertEquals(9 * MIN, d.wallClockMs)
    }

    @Test
    fun aRunningSegmentIsLeftOut() {
        val start = at(utc, "2026-06-01T10:00")
        val entry = logEntry("b", type = EntryType.BREAST, startAt = start, endAt = start + 5 * MIN)
        val d = TotalsEngine.breastDuration(
            entry,
            listOf(segment("1", "b", Side.LEFT, start, start + 5 * MIN), segment("2", "b", Side.RIGHT, start + 5 * MIN, null)),
        )
        assertEquals(5 * MIN, d.totalMs)
        assertEquals(0L, d.rightMs)
    }

    // ---- pump ----

    @Test
    fun dualPumpCountsTheTimeOnce() {
        val start = at(utc, "2026-06-01T09:00")
        val both = logEntry("p", type = EntryType.PUMP, startAt = start, endAt = start + 20 * MIN)
            .copy(pumpMode = PumpMode.BOTH, pumpLeftMl = 50.0, pumpRightMl = 60.0)
        val t = totals(listOf(both), "2026-06-01")
        assertEquals(20 * MIN, t.pumpMs)
        assertEquals(110.0, t.pumpMl, 0.0)
        assertEquals("pump is not a feed", 0, t.feeds)
    }

    @Test
    fun pumpVolumeIsTheTotalWhenNoSidesWereEntered() {
        val start = at(utc, "2026-06-01T09:00")
        val total = logEntry("p", type = EntryType.PUMP, startAt = start, endAt = start + 10 * MIN, amountMl = 90.0)
        assertEquals(90.0, TotalsEngine.pumpVolumeMl(total), 0.0)
        val oneSide = total.copy(pumpLeftMl = 40.0, amountMl = null)
        assertEquals(40.0, TotalsEngine.pumpVolumeMl(oneSide), 0.0)
        assertEquals(10 * MIN, TotalsEngine.pumpDurationMs(total))
        assertEquals(8 * MIN, TotalsEngine.pumpDurationMs(total.copy(pausedMs = 2 * MIN)))
    }

    // ---- feeds ----

    @Test
    fun feedIntervalAcrossMidnightIs150Minutes() {
        val a = logEntry("a", type = EntryType.BOTTLE, startAt = at(utc, "2026-06-01T23:10"), endAt = at(utc, "2026-06-01T23:25"))
        val b = logEntry("b", type = EntryType.BREAST, startAt = at(utc, "2026-06-02T01:40"), endAt = at(utc, "2026-06-02T01:55"))
        assertEquals(listOf(150L), TotalsEngine.feedIntervalsMinutes(listOf(b, a)))
    }

    @Test
    fun feedIntervalAcrossDstIsRealElapsedTime() {
        // 23:30 GMT on the 28th to 03:30 BST on the 29th: 4 clock hours, but only 3 real hours pass.
        val a = logEntry("a", type = EntryType.BOTTLE, startAt = at(london, "2026-03-28T23:30"), endAt = at(london, "2026-03-28T23:40"))
        val b = logEntry("b", type = EntryType.BOTTLE, startAt = at(london, "2026-03-29T03:30"), endAt = at(london, "2026-03-29T03:40"))
        assertEquals(listOf(180L), TotalsEngine.feedIntervalsMinutes(listOf(a, b)))
        // 00:30 BST to 03:30 GMT on 25 Oct: 3 clock hours, but 4 real hours pass.
        val c = logEntry("c", type = EntryType.BOTTLE, startAt = at(london, "2026-10-25T00:30"), endAt = at(london, "2026-10-25T00:40"))
        val d = logEntry("d", type = EntryType.BOTTLE, startAt = at(london, "2026-10-25T03:30"), endAt = at(london, "2026-10-25T03:40"))
        assertEquals(listOf(240L), TotalsEngine.feedIntervalsMinutes(listOf(c, d)))
    }

    @Test
    fun intervalsSkipPumpSolidsAndRunningFeeds() {
        val a = logEntry("a", type = EntryType.BOTTLE, startAt = 0, endAt = 1)
        val pump = logEntry("p", type = EntryType.PUMP, startAt = HOUR, endAt = HOUR + 1)
        val solids = logEntry("s", type = EntryType.SOLIDS, startAt = 2 * HOUR, endAt = 2 * HOUR)
        val b = logEntry("b", type = EntryType.BREAST, startAt = 3 * HOUR, endAt = 3 * HOUR + 1)
        val running = logEntry("r", type = EntryType.BREAST, startAt = 5 * HOUR, endAt = null)
        assertEquals(listOf(180L), TotalsEngine.feedIntervalsMinutes(listOf(a, pump, solids, b, running)))
        assertEquals(emptyList<Long>(), TotalsEngine.feedIntervalsMinutes(listOf(a)))
    }

    @Test
    fun sinceLastFeedFromStartVersusFromEnd() {
        val start = at(utc, "2026-06-01T10:00")
        val feed = logEntry("f", type = EntryType.BREAST, startAt = start, endAt = start + 20 * MIN)
        val now = Instant.ofEpochMilli(start + 90 * MIN)
        assertEquals(Duration.ofMinutes(90), TotalsEngine.sinceLastFeed(listOf(feed), now, FeedMeasure.FROM_START))
        assertEquals(Duration.ofMinutes(70), TotalsEngine.sinceLastFeed(listOf(feed), now, FeedMeasure.FROM_END))
        assertEquals(Duration.ofMinutes(90), TotalsEngine.sinceLastFeed(listOf(feed), now))
    }

    @Test
    fun sinceLastFeedIsNullWithoutAFeedAndNeverNegative() {
        val pump = logEntry("p", type = EntryType.PUMP, startAt = 0, endAt = 10)
        assertNull(TotalsEngine.sinceLastFeed(listOf(pump), Instant.ofEpochMilli(HOUR)))
        assertNull(TotalsEngine.sinceLastFeed(emptyList(), Instant.ofEpochMilli(HOUR)))
        val feed = logEntry("f", type = EntryType.BOTTLE, startAt = HOUR, endAt = HOUR + 1)
        assertEquals(Duration.ZERO, TotalsEngine.sinceLastFeed(listOf(feed), Instant.ofEpochMilli(0)))
    }

    @Test
    fun previousFeedIgnoresTheRunningFeedAndUsesTheLatestCompletedOne() {
        val old = logEntry("old", type = EntryType.BOTTLE, startAt = 1 * HOUR, endAt = 1 * HOUR + MIN)
        val last = logEntry("last", type = EntryType.BREAST, startAt = 4 * HOUR, endAt = 4 * HOUR + 10 * MIN)
        val running = logEntry("run", type = EntryType.BREAST, startAt = 7 * HOUR, endAt = null)
        val entries = listOf(old, running, last)
        assertEquals(Instant.ofEpochMilli(4 * HOUR), TotalsEngine.previousFeedAt(entries))
        assertEquals(Duration.ofHours(1), TotalsEngine.sinceLastFeed(entries, Instant.ofEpochMilli(5 * HOUR)))
        assertNull(TotalsEngine.previousFeedAt(listOf(running)))
    }

    // ---- running timers, bottles, diapers ----

    @Test
    fun runningTimersAreExcludedFromEveryTotal() {
        val day = at(utc, "2026-06-01T08:00")
        val entries = listOf(
            sleep("sl", day, null),
            logEntry("bt", type = EntryType.BOTTLE, startAt = day, endAt = null, amountMl = 120.0),
            logEntry("br", type = EntryType.BREAST, startAt = day, endAt = null),
            logEntry("pu", type = EntryType.PUMP, startAt = day, endAt = null, amountMl = 50.0),
        )
        val t = totals(entries, "2026-06-01")
        assertEquals(0, t.feeds)
        assertEquals(0L, t.sleepMs)
        assertEquals(0L, t.longestSleepMs)
        assertEquals(0.0, t.bottleMl, 0.0)
        assertEquals(0.0, t.pumpMl, 0.0)
        assertEquals(0L, t.pumpMs)
    }

    @Test
    fun bottleVolumeAndDiapersAreSummedForTheLocalDay() {
        val d = at(utc, "2026-06-01T08:00")
        val entries = listOf(
            logEntry("b1", type = EntryType.BOTTLE, startAt = d, endAt = d, amountMl = 100.0),
            logEntry("b2", type = EntryType.BOTTLE, startAt = d + HOUR, endAt = d + HOUR, amountMl = 80.5),
            logEntry("b3", type = EntryType.BOTTLE, startAt = d + DAY_MS, endAt = d + DAY_MS, amountMl = 999.0),
            logEntry("d1", type = EntryType.DIAPER, startAt = d, endAt = d).copy(diaperKind = DiaperKind.WET),
            logEntry("d2", type = EntryType.DIAPER, startAt = d, endAt = d).copy(diaperKind = DiaperKind.WET),
            logEntry("d3", type = EntryType.DIAPER, startAt = d, endAt = d).copy(diaperKind = DiaperKind.DIRTY),
            logEntry("so", type = EntryType.SOLIDS, startAt = d, endAt = d),
        )
        val t = totals(entries, "2026-06-01")
        assertEquals(180.5, t.bottleMl, 0.0)
        assertEquals(2, t.feeds)
        assertEquals(mapOf(DiaperKind.WET to 2, DiaperKind.DIRTY to 1), t.diapersByKind)
    }

    private companion object {
        const val DAY_MS = 24 * HOUR
    }
}
