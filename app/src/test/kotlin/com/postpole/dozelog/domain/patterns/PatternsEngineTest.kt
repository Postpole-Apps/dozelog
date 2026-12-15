package com.postpole.dozelog.domain.patterns

import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.data.db.LogEntry
import com.postpole.dozelog.data.logEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

class PatternsEngineTest {
    private val utc: ZoneId = ZoneOffset.UTC
    private val today = LocalDate.of(2027, 1, 15)
    private val now = Instant.parse("2027-01-15T12:00:00Z")
    private val hour = 3_600_000L

    private fun at(day: LocalDate, h: Int, m: Int = 0, zone: ZoneId = utc): Long =
        day.atTime(h, m).atZone(zone).toInstant().toEpochMilli()

    private fun sleep(id: String, start: Long, end: Long?): LogEntry =
        logEntry(id, type = EntryType.SLEEP, startAt = start, endAt = end)

    private fun feed(id: String, start: Long, type: EntryType = EntryType.BOTTLE, end: Long? = start): LogEntry =
        logEntry(id, type = type, startAt = start, endAt = end)

    private fun compute(entries: List<LogEntry>, zone: ZoneId = utc, day: LocalDate = today, at: Instant = now) =
        PatternsEngine.compute(entries, day, at, zone)

    @Test
    fun emptyDataGivesNothing() {
        assertNull(compute(emptyList()))
    }

    @Test
    fun twoDaysIsNotEnough() {
        val entries = (1..2).flatMap { d ->
            val day = today.minusDays(d.toLong())
            listOf(feed("f$d", at(day, 6)), sleep("s$d", at(day, 20), at(day.plusDays(1), 4)))
        }
        assertNull(compute(entries))
    }

    @Test
    fun fourteenDaysGivesTheAverages() {
        val entries = (1..14).flatMap { d ->
            val day = today.minusDays(d.toLong())
            listOf(
                feed("a$d", at(day, 6)),
                feed("b$d", at(day, 12), EntryType.BREAST, at(day, 12, 20)),
                sleep("s$d", at(day, 20), at(day.plusDays(1), 4)),
            )
        }
        val p = compute(entries)!!
        assertEquals(8 * hour, p.avgLongestSleepMs)
        // 6 h inside each day; the 18 h overnight gaps are logging breaks, not intervals.
        assertEquals(6 * hour, p.avgFeedIntervalMs)
        assertEquals(6 * 60, p.typicalFirstFeedMinute)
        assertEquals(20 * 60, p.typicalBedtimeMinute)
    }

    @Test
    fun entriesOlderThanTheWindowAreIgnored() {
        val old = (20..30).map { feed("old$it", at(today.minusDays(it.toLong()), 3)) }
        assertNull(compute(old))
    }

    @Test
    fun aDstChangeDayKeepsLocalTimesAndRealDurations() {
        val ny = ZoneId.of("America/New_York")
        val day = LocalDate.of(2027, 3, 20)
        val entries = (1..14).flatMap { d ->
            val night = day.minusDays(d.toLong())
            // 22:00 local to 06:00 local. The night of 13 March has a 02:00 hour that does not exist.
            listOf(
                sleep("s$d", at(night, 22, zone = ny), at(night.plusDays(1), 6, zone = ny)),
                feed("f$d", at(night, 7, zone = ny)),
            )
        }
        val p = PatternsEngine.compute(entries, day, Instant.parse("2027-03-20T18:00:00Z"), ny)!!
        assertEquals(22 * 60, p.typicalBedtimeMinute)
        assertEquals(7 * 60, p.typicalFirstFeedMinute)
        assertEquals((13 * 8 + 7) * hour / 14, p.avgLongestSleepMs)
        assertNull(p.avgFeedIntervalMs)
    }

    @Test
    fun overlappingAndTouchingSleepsAreMergedNotAdded() {
        val entries = (1..3).flatMap { d ->
            val day = today.minusDays(d.toLong())
            listOf(
                sleep("a$d", at(day, 20), at(day.plusDays(1), 2)),
                sleep("b$d", at(day, 23), at(day.plusDays(1), 5)),
                sleep("c$d", at(day.plusDays(1), 5), at(day.plusDays(1), 6)),
            )
        }
        val p = compute(entries)!!
        assertEquals(10 * hour, p.avgLongestSleepMs)
        assertEquals(20 * 60, p.typicalBedtimeMinute)
    }

    @Test
    fun aSleepAcrossMidnightBelongsToTheNightItStartedIn() {
        val entries = (1..3).map { d ->
            val day = today.minusDays(d.toLong())
            sleep("s$d", at(day, 23), at(day.plusDays(1), 7))
        }
        val p = compute(entries)!!
        assertEquals(8 * hour, p.avgLongestSleepMs)
        assertEquals(23 * 60, p.typicalBedtimeMinute)
        assertNull(p.typicalFirstFeedMinute)
        assertNull(p.avgFeedIntervalMs)
    }

    @Test
    fun zeroNegativeAndRunningEntriesAreIgnored() {
        val good = (1..3).map { d -> sleep("g$d", at(today.minusDays(d.toLong()), 21), at(today.minusDays(d.toLong()), 21).plus(7 * hour)) }
        val day = today.minusDays(4)
        val junk = listOf(
            sleep("zero", at(day, 21), at(day, 21)),
            sleep("neg", at(day, 22), at(day, 20)),
            sleep("running", at(day, 23), null),
            feed("badfeed", at(day, 8), end = at(day, 7)),
        )
        val p = compute(good + junk)!!
        assertEquals(7 * hour, p.avgLongestSleepMs)
        assertEquals(21 * 60, p.typicalBedtimeMinute)
        // Junk alone never counts as a day of data.
        assertNull(compute(good.take(2) + junk))
    }

    @Test
    fun valuesAreNeverNegative() {
        val entries = (1..5).flatMap { d ->
            val day = today.minusDays(d.toLong())
            listOf(feed("a$d", at(day, 9)), feed("b$d", at(day, 9)), sleep("s$d", at(day, 20), at(day, 21)))
        }
        val p = compute(entries)!!
        listOf(p.avgLongestSleepMs, p.avgFeedIntervalMs).forEach { v -> assertEquals(true, v == null || v > 0) }
        listOf(p.typicalFirstFeedMinute, p.typicalBedtimeMinute).forEach { v -> assertEquals(true, v == null || v in 0..1439) }
    }
}
