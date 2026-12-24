package com.postpole.dozelog.domain.trends

import com.postpole.dozelog.data.db.DiaperKind
import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.data.db.LogEntry
import com.postpole.dozelog.data.logEntry
import com.postpole.dozelog.domain.units.VolumeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

class PeriodComparisonEngineTest {
    private val utc: ZoneId = ZoneOffset.UTC
    private val today = LocalDate.of(2027, 1, 15)

    private fun atNoon(day: LocalDate, zone: ZoneId = utc) = day.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()

    private var seq = 0

    private fun bottle(day: LocalDate, ml: Double = 100.0, deleted: Boolean = false, zone: ZoneId = utc) =
        logEntry("e${seq++}", type = EntryType.BOTTLE, startAt = atNoon(day, zone), amountMl = ml, deleted = deleted)

    private fun diaper(day: LocalDate, zone: ZoneId = utc) =
        logEntry("e${seq++}", type = EntryType.DIAPER, startAt = atNoon(day, zone)).copy(diaperKind = DiaperKind.WET)

    private fun sleep(start: Long, lengthMs: Long) =
        logEntry("e${seq++}", type = EntryType.SLEEP, startAt = start, endAt = start + lengthMs)

    /** Day [offset] before [today] (1 = yesterday). */
    private fun ago(offset: Int, from: LocalDate = today) = from.minusDays(offset.toLong())

    /** Offsets 1..7 are the current 7-day period, 8..14 the previous one. */
    private fun compare(
        entries: List<LogEntry>,
        period: Int = 7,
        unit: VolumeUnit = VolumeUnit.ML,
        day: LocalDate = today,
        zone: ZoneId = utc,
    ) = PeriodComparisonEngine.compare(entries, emptyList(), period, day, zone, unit)

    private fun PeriodComparison.rows() = (this as PeriodComparison.Ready).rows.associateBy { it.metric }

    private fun daily(offsets: IntRange, ml: Double = 100.0, feeds: Int = 1, diapers: Int = 1) =
        offsets.flatMap { o ->
            List(feeds) { bottle(ago(o), ml) } + List(diapers) { diaper(ago(o)) }
        }

    @Test
    fun identicalPeriodsShowNoChangeEverywhere() {
        val result = compare(daily(1..14, feeds = 2, diapers = 3))
        val rows = result.rows()
        assertEquals(4, rows.size)
        assertTrue(rows.values.all { it.isNoChange })
        assertEquals(2.0, rows.getValue(ComparisonMetric.FEEDS).current, 0.0)
        assertEquals(3.0, rows.getValue(ComparisonMetric.DIAPERS).current, 0.0)
    }

    @Test
    fun previousPeriodEmptyIsNotEnoughDays() {
        assertEquals(PeriodComparison.NotEnoughDays, compare(daily(1..7)))
    }

    @Test
    fun currentPeriodEmptyIsNotEnoughDays() {
        assertEquals(PeriodComparison.NotEnoughDays, compare(daily(8..14)))
    }

    @Test
    fun fewerThanThreeDaysInEitherPeriodIsNotEnoughDays() {
        assertEquals(PeriodComparison.NotEnoughDays, compare(daily(1..2) + daily(8..14)))
        assertEquals(PeriodComparison.NotEnoughDays, compare(daily(1..7) + daily(8..9)))
        assertTrue(compare(daily(1..3) + daily(8..10)) is PeriodComparison.Ready)
    }

    @Test
    fun todayIsNotCompleteSoItIsLeftOut() {
        // Entries today and only two earlier days: today does not make a third day.
        val entries = daily(0..2) + daily(8..14)
        assertEquals(PeriodComparison.NotEnoughDays, compare(entries))
    }

    @Test
    fun daysWithoutEntriesAreLeftOutOfBothAverages() {
        // Current: 3 logged days of 2 feeds (4 empty days). Previous: 7 days of 1 feed.
        val entries = daily(listOf(1, 3, 5), feeds = 2) + daily(8..14, feeds = 1)
        val feeds = compare(entries).rows().getValue(ComparisonMetric.FEEDS)
        assertEquals(2.0, feeds.current, 0.0)
        assertEquals(1.0, feeds.previous, 0.0)
        assertEquals(1.0, feeds.delta, 0.0)
    }

    private fun daily(offsets: List<Int>, feeds: Int) = offsets.flatMap { o -> List(feeds) { bottle(ago(o)) } }

    @Test
    fun differencesAreSignedCurrentMinusPrevious() {
        val entries = daily(1..7, feeds = 3, diapers = 4) + daily(8..14, feeds = 2, diapers = 6)
        val rows = compare(entries).rows()
        assertEquals(1.0, rows.getValue(ComparisonMetric.FEEDS).delta, 0.0)
        assertEquals(-2.0, rows.getValue(ComparisonMetric.DIAPERS).delta, 0.0)
    }

    @Test
    fun feedsDifferenceRoundsToATenth() {
        // 30-day periods with 25 logged days each: one extra feed is 0.04 a day, two are 0.08.
        val base = daily(31..55, feeds = 1, diapers = 0) + daily(1..25, feeds = 1, diapers = 0)
        assertEquals(0.0, compare(base + bottle(ago(1)), period = 30).rows().getValue(ComparisonMetric.FEEDS).delta, 0.0)
        val twoExtra = base + bottle(ago(1)) + bottle(ago(2))
        assertEquals(0.1, compare(twoExtra, period = 30).rows().getValue(ComparisonMetric.FEEDS).delta, 0.0)
        val twoFewer = daily(31..55, feeds = 1, diapers = 0) + daily(3..25, feeds = 1, diapers = 0) +
            daily(1..2, feeds = 0, diapers = 1)
        assertEquals(-0.1, compare(twoFewer, period = 30).rows().getValue(ComparisonMetric.FEEDS).delta, 0.0)
    }

    @Test
    fun sleepDifferenceRoundsToAMinuteAtTheHalfMinute() {
        val previous = daily(8..10)
        fun delta(secondsPerDay: Long): Double {
            val sleeps = (1..3).map { sleep(atNoon(ago(it)), secondsPerDay * 1000) }
            return compare(sleeps + previous).rows().getValue(ComparisonMetric.SLEEP).delta
        }
        assertEquals(0.0, delta(29), 0.0)
        assertEquals(1.0, delta(30), 0.0)
        assertEquals(60.0, delta(3600), 0.0)
    }

    @Test
    fun milkVolumeInMillilitres() {
        val entries = daily(1..3, ml = 300.0, diapers = 0) + daily(8..10, ml = 200.0, diapers = 0)
        val milk = compare(entries).rows().getValue(ComparisonMetric.MILK)
        assertEquals(300.0, milk.current, 0.0)
        assertEquals(200.0, milk.previous, 0.0)
        assertEquals(100.0, milk.delta, 0.0)
    }

    @Test
    fun milkVolumeInOunces() {
        val entries = daily(1..3, ml = 300.0, diapers = 0) + daily(8..10, ml = 200.0, diapers = 0)
        val milk = compare(entries, unit = VolumeUnit.US_FL_OZ).rows().getValue(ComparisonMetric.MILK)
        assertEquals(VolumeUnit.US_FL_OZ.fromMl(300.0), milk.current, 1e-9)
        // 100 ml is 3.38 fl oz (US), shown to a tenth.
        assertEquals(3.4, milk.delta, 1e-9)
    }

    @Test
    fun smallMilkChangeIsNoChangeInOunces() {
        // 1 ml a day is 0.03 fl oz: under the 0.1 step.
        val entries = daily(1..3, ml = 101.0, diapers = 0) + daily(8..10, ml = 100.0, diapers = 0)
        assertTrue(compare(entries, unit = VolumeUnit.UK_FL_OZ).rows().getValue(ComparisonMetric.MILK).isNoChange)
        assertEquals(1.0, compare(entries).rows().getValue(ComparisonMetric.MILK).delta, 0.0)
    }

    @Test
    fun softDeletedEntriesAreIgnored() {
        val deleted = (11..14).map { bottle(ago(it), deleted = true) }
        // Only two live days in the previous period: the deleted entries must not make a third.
        assertEquals(PeriodComparison.NotEnoughDays, compare(daily(1..7) + daily(8..9) + deleted))
        // And a deleted entry on a live day changes nothing.
        val ghost = bottle(ago(1), ml = 5_000.0, deleted = true)
        val rows = compare(daily(1..7) + daily(8..14) + ghost).rows()
        assertTrue(rows.values.all { it.isNoChange })
    }

    @Test
    fun aDstChangeInsideAPeriodUsesLocalDays() {
        val ny = ZoneId.of("America/New_York")
        val day = LocalDate.of(2027, 3, 20)
        // US spring forward is 2027-03-14, so it sits in the current period (Mar 13..19).
        val night = LocalDate.of(2027, 3, 13).atTime(22, 0).atZone(ny).toInstant().toEpochMilli()
        val morning = LocalDate.of(2027, 3, 14).atTime(8, 0).atZone(ny).toInstant().toEpochMilli()
        val entries = listOf(
            sleep(night, morning - night),
            bottle(LocalDate.of(2027, 3, 15), zone = ny),
            bottle(LocalDate.of(2027, 3, 16), zone = ny),
        ) + (6..8).map { bottle(LocalDate.of(2027, 3, it), zone = ny) }
        val sleepRow = compare(entries, day = day, zone = ny).rows().getValue(ComparisonMetric.SLEEP)
        // Mar 13: 2 h, Mar 14: 7 real hours (02:00 does not exist), Mar 15 and 16: none => 9 h over 4 days.
        assertEquals(9 * 60.0 / 4, sleepRow.current, 1e-9)
        assertEquals(0.0, sleepRow.previous, 0.0)
        assertEquals(135.0, sleepRow.delta, 0.0)
    }
}
