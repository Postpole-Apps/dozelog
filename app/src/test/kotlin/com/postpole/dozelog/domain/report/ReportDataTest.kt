package com.postpole.dozelog.domain.report

import com.postpole.dozelog.data.HOUR
import com.postpole.dozelog.data.MIN
import com.postpole.dozelog.data.baby
import com.postpole.dozelog.data.db.DiaperKind
import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.data.growth
import com.postpole.dozelog.data.logEntry
import com.postpole.dozelog.domain.totals.TotalsEngine
import com.postpole.dozelog.domain.units.LengthUnit
import com.postpole.dozelog.domain.units.UnitPrefs
import com.postpole.dozelog.domain.units.VolumeUnit
import com.postpole.dozelog.domain.units.WeightUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale

class ReportDataTest {
    private val utc = ZoneId.of("UTC")
    private val today = LocalDate.parse("2026-06-10")
    private val baby = baby().copy(name = "Robin")

    private fun at(local: String, zone: ZoneId = utc): Long = LocalDateTime.parse(local).atZone(zone).toInstant().toEpochMilli()

    private fun build(
        entries: List<com.postpole.dozelog.data.db.LogEntry> = emptyList(),
        range: ReportRange = ReportRange.D7,
        growth: List<com.postpole.dozelog.data.db.GrowthEntry> = emptyList(),
        zone: ZoneId = utc,
    ) = buildReport(baby, entries, emptyList(), growth, range, today, zone)

    @Test
    fun everyRangeHasOneRowPerDayEndingTodayOldestFirst() {
        ReportRange.entries.forEach { range ->
            val days = build(range = range).days.map { it.date }
            assertEquals(range.days, days.size)
            assertEquals(today, days.last())
            assertEquals(today.minusDays(range.days - 1L), days.first())
            assertEquals(days.sorted(), days)
        }
        assertEquals(listOf(7, 30, 90), ReportRange.entries.map { it.days })
    }

    @Test
    fun emptyDaysAreZeroRowsNotMissing() {
        val report = build(range = ReportRange.D30)
        assertEquals(30, report.days.size)
        assertTrue(report.days.all { it.feeds == 0 && it.sleepMs == 0L && it.bottleMl == 0.0 && it.pumpMl == 0.0 && it.diapers == 0 })
        assertTrue(report.growth.isEmpty())
    }

    @Test
    fun sleepAcrossMidnightIsSplitBetweenTheTwoDays() {
        val sleep = logEntry("s", type = EntryType.SLEEP, startAt = at("2026-06-08T22:30"), endAt = at("2026-06-09T06:10"))
        val report = build(listOf(sleep))
        fun sleepOn(day: String) = report.days.first { it.date == LocalDate.parse(day) }.sleepMs
        assertEquals(90 * MIN, sleepOn("2026-06-08"))
        assertEquals(6 * HOUR + 10 * MIN, sleepOn("2026-06-09"))
        assertEquals(0L, sleepOn("2026-06-10"))
    }

    @Test
    fun valuesMatchTotalsEngineForEveryDay() {
        val entries = listOf(
            logEntry("b1", type = EntryType.BOTTLE, startAt = at("2026-06-09T08:00"), endAt = at("2026-06-09T08:15"), amountMl = 120.0),
            logEntry("b2", type = EntryType.BOTTLE, startAt = at("2026-06-09T12:00"), endAt = at("2026-06-09T12:15"), amountMl = 90.0),
            logEntry("p", type = EntryType.PUMP, startAt = at("2026-06-09T10:00"), endAt = at("2026-06-09T10:20"), amountMl = 60.0),
            logEntry("d1", type = EntryType.DIAPER, startAt = at("2026-06-09T09:00")).copy(diaperKind = DiaperKind.WET),
            logEntry("d2", type = EntryType.DIAPER, startAt = at("2026-06-09T11:00")).copy(diaperKind = DiaperKind.MIXED),
            logEntry("s", type = EntryType.SLEEP, startAt = at("2026-06-09T13:00"), endAt = at("2026-06-09T15:30")),
            logEntry("running", type = EntryType.SLEEP, startAt = at("2026-06-10T01:00"), endAt = null),
        )
        val report = build(entries, ReportRange.D7)
        report.days.forEach { day ->
            val t = TotalsEngine.dayTotals(entries, emptyList(), day.date, utc)
            assertEquals(t.feeds, day.feeds)
            assertEquals(t.sleepMs, day.sleepMs)
            assertEquals(t.bottleMl, day.bottleMl, 0.0)
            assertEquals(t.pumpMl, day.pumpMl, 0.0)
            assertEquals(t.diapersByKind.values.sum(), day.diapers)
        }
        val day = report.days.first { it.date == LocalDate.parse("2026-06-09") }
        assertEquals(2, day.feeds)
        assertEquals(210.0, day.bottleMl, 0.0)
        assertEquals(60.0, day.pumpMl, 0.0)
        assertEquals(2, day.diapers)
        assertEquals(150 * MIN, day.sleepMs)
        // The running timer is excluded from every total.
        assertEquals(0L, report.days.first { it.date == today }.sleepMs)
    }

    @Test
    fun theLocalDayFollowsTheZone() {
        val tokyo = ZoneId.of("Asia/Tokyo")
        val feed = logEntry("f", type = EntryType.BOTTLE, startAt = at("2026-06-09T23:30", tokyo), amountMl = 100.0)
        val report = build(listOf(feed), zone = tokyo)
        assertEquals(1, report.days.first { it.date == LocalDate.parse("2026-06-09") }.feeds)
        assertEquals(0, report.days.first { it.date == LocalDate.parse("2026-06-10") }.feeds)
    }

    @Test
    fun reportWindowCoversWholeFirstToLastLocalDay() {
        val window = reportWindow(ReportRange.D7, today, utc)
        assertEquals(at("2026-06-04T00:00"), window.start.toEpochMilli())
        assertEquals(at("2026-06-11T00:00"), window.end.toEpochMilli())
    }

    @Test
    fun growthIsTheWholeLogOldestFirstWithoutDeletedRows() {
        val later = growth("b").copy(measuredAt = at("2026-06-05T10:00"), weightG = 4200.0, lengthMm = null, headMm = 360.0)
        val earlier = growth("a").copy(measuredAt = at("2026-01-02T10:00"), weightG = 3500.0)
        val gone = growth("c", deleted = true).copy(measuredAt = at("2026-06-06T10:00"))
        val report = build(growth = listOf(later, gone, earlier))
        assertEquals(listOf(LocalDate.parse("2026-01-02"), LocalDate.parse("2026-06-05")), report.growth.map { it.date })
        assertEquals(3500.0, report.growth[0].weightG!!, 0.0)
        assertEquals(null, report.growth[1].lengthMm)
        assertEquals(360.0, report.growth[1].headMm!!, 0.0)
    }

    @Test
    fun emptyRangeHasNoActivityEvenWithGrowthLogged() {
        assertFalse(build(range = ReportRange.D30).hasActivity)
        val onlyGrowth = build(growth = listOf(growth("g").copy(measuredAt = at("2026-06-05T10:00"), weightG = 4000.0)))
        assertFalse(onlyGrowth.hasActivity)
    }

    @Test
    fun oneDayWithAnEntryHasActivityAndOneBusyRow() {
        val feed = logEntry("f", type = EntryType.BOTTLE, startAt = at("2026-06-09T08:00"), endAt = at("2026-06-09T08:10"), amountMl = 100.0)
        val report = build(listOf(feed))
        assertTrue(report.hasActivity)
        assertEquals(1, report.days.count { it.feeds > 0 })
    }

    @Test
    fun dstChangeDayKeepsItsRealLength() {
        val ny = ZoneId.of("America/New_York")
        val springToday = LocalDate.parse("2026-03-10")
        // Clocks jump 02:00 -> 03:00 on 8 March, so that local day is 23 hours long.
        val sleep = logEntry("s", type = EntryType.SLEEP, startAt = at("2026-03-08T00:00", ny), endAt = at("2026-03-09T00:00", ny))
        val report = buildReport(baby, listOf(sleep), emptyList(), emptyList(), ReportRange.D7, springToday, ny)
        assertEquals(7, report.days.size)
        assertEquals(23 * HOUR, report.days.first { it.date == LocalDate.parse("2026-03-08") }.sleepMs)
        assertEquals(0L, report.days.first { it.date == LocalDate.parse("2026-03-09") }.sleepMs)
        val window = reportWindow(ReportRange.D7, springToday, ny)
        assertEquals(at("2026-03-04T00:00", ny), window.start.toEpochMilli())
        assertEquals(at("2026-03-11T00:00", ny), window.end.toEpochMilli())
    }

    @Test
    fun growthCellsFollowTheUnitPreference() {
        val row = ReportGrowthRow(LocalDate.parse("2026-06-05"), weightG = 3500.0, lengthMm = 500.0, headMm = null)
        val metric = row.cells(UnitPrefs(VolumeUnit.ML, WeightUnit.KG, LengthUnit.CM), "-", Locale.US)
        assertEquals(listOf("3.50 kg", "50.0 cm", "-"), metric)
        val imperial = row.cells(UnitPrefs(VolumeUnit.US_FL_OZ, WeightUnit.LB_OZ, LengthUnit.IN), "-", Locale.US)
        assertEquals(listOf("7 lb 11 oz", "19.7 in", "-"), imperial)
    }

    @Test
    fun headerCarriesNameAndBirthDate() {
        val report = buildReport(baby.copy(birthDate = LocalDate.parse("2026-03-10")), emptyList(), emptyList(), emptyList(), ReportRange.D7, today, utc)
        assertEquals("Robin", report.babyName)
        assertEquals(LocalDate.parse("2026-03-10"), report.birthDate)
    }
}
