package com.postpole.dozelog.domain

import com.postpole.dozelog.data.HOUR
import com.postpole.dozelog.data.MIN
import com.postpole.dozelog.data.baby
import com.postpole.dozelog.data.db.DiaperKind
import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.data.db.LogEntry
import com.postpole.dozelog.data.logEntry
import com.postpole.dozelog.domain.export.CsvFormat
import com.postpole.dozelog.domain.export.ExportRange
import com.postpole.dozelog.domain.export.buildExportRows
import com.postpole.dozelog.domain.export.exportWindow
import com.postpole.dozelog.domain.patterns.PatternsEngine
import com.postpole.dozelog.domain.report.ReportRange
import com.postpole.dozelog.domain.report.buildReport
import com.postpole.dozelog.domain.report.reportWindow
import com.postpole.dozelog.domain.totals.TotalsEngine
import com.postpole.dozelog.domain.units.LengthUnit
import com.postpole.dozelog.domain.units.UnitPrefs
import com.postpole.dozelog.domain.units.VolumeUnit
import com.postpole.dozelog.domain.units.WeightUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/**
 * Shared time fixtures for TotalsEngine, ReportData, CsvExport and PatternsEngine, run in London, New York
 * and Auckland on ordinary and daylight-saving days, and across a zone change after logging. No clock, no sleeps.
 */
class TimeEdgeCasesTest {
    private val london = ZoneId.of("Europe/London")
    private val newYork = ZoneId.of("America/New_York")
    private val auckland = ZoneId.of("Pacific/Auckland")

    /** A zone with the local days to test: an ordinary one, a spring-forward one and a fall-back one. */
    private data class Case(val zone: ZoneId, val days: List<LocalDate>)

    private val cases = listOf(
        Case(london, listOf(LocalDate.of(2026, 6, 10), LocalDate.of(2026, 3, 29), LocalDate.of(2026, 10, 25))),
        Case(newYork, listOf(LocalDate.of(2026, 6, 10), LocalDate.of(2026, 3, 8), LocalDate.of(2026, 11, 1))),
        Case(auckland, listOf(LocalDate.of(2026, 6, 10), LocalDate.of(2026, 9, 27), LocalDate.of(2026, 4, 5))),
    )

    private val csvDate = { d: LocalDate ->
        d.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT).withLocale(Locale.US))
    }

    private fun at(zone: ZoneId, day: LocalDate, hour: Int, minute: Int = 0): Long =
        LocalDateTime.of(day, java.time.LocalTime.of(hour, minute)).atZone(zone).toInstant().toEpochMilli()

    private fun startOf(zone: ZoneId, day: LocalDate): Long = day.atStartOfDay(zone).toInstant().toEpochMilli()

    /**
     * One day of logging: three bottles (00:00, 12:00, 23:59), two diapers, one pump, a nap, and a night sleep
     * 22:00 to 06:00 the next day (so it crosses midnight).
     */
    private fun dayEntries(zone: ZoneId, day: LocalDate): List<LogEntry> {
        val k = day.toString()
        fun bottle(id: String, h: Int, m: Int, ml: Double) =
            logEntry("$k-$id", startAt = at(zone, day, h, m), endAt = at(zone, day, h, m), amountMl = ml)
        fun diaper(id: String, h: Int, kind: DiaperKind) =
            logEntry("$k-$id", type = EntryType.DIAPER, startAt = at(zone, day, h), endAt = at(zone, day, h))
                .copy(diaperKind = kind)
        return listOf(
            bottle("b1", 0, 0, 60.0),
            bottle("b2", 12, 0, 90.0),
            bottle("b3", 23, 59, 30.0),
            diaper("d1", 6, DiaperKind.WET),
            diaper("d2", 18, DiaperKind.DIRTY),
            logEntry("$k-p", type = EntryType.PUMP, startAt = at(zone, day, 9), endAt = at(zone, day, 9, 20))
                .copy(pumpLeftMl = 40.0, pumpRightMl = 50.0),
            logEntry("$k-nap", type = EntryType.SLEEP, startAt = at(zone, day, 13), endAt = at(zone, day, 14, 30)),
            logEntry(
                "$k-night", type = EntryType.SLEEP,
                startAt = at(zone, day, 22), endAt = at(zone, day.plusDays(1), 6),
            ),
        )
    }

    /** Fixture for [day] and the days on either side of it. */
    private fun fixture(zone: ZoneId, day: LocalDate): List<LogEntry> =
        listOf(day.minusDays(1), day, day.plusDays(1)).flatMap { dayEntries(zone, it) }

    private fun ms(from: Long, to: Long) = to - from

    /** The expected sleep on [day] for the fixture, worked out from absolute time and not by the engine. */
    private fun expectedSleepMs(zone: ZoneId, day: LocalDate): Long {
        val morning = ms(startOf(zone, day), at(zone, day, 6)) // last night, after midnight
        val nap = 90 * MIN
        val evening = ms(at(zone, day, 22), startOf(zone, day.plusDays(1))) // tonight, before midnight
        return morning + nap + evening
    }

    private fun csv(entries: List<LogEntry>, zone: ZoneId, today: LocalDate, units: VolumeUnit = VolumeUnit.ML) =
        buildExportRows(
            "Test", entries, emptyList(), exportWindow(ExportRange.ALL, today, zone),
            CsvFormat(Locale.US, zone, true, UnitPrefs(units, WeightUnit.KG, LengthUnit.CM)),
        )

    // --- day boundaries ---------------------------------------------------------------------------------------

    @Test fun newYorkSpringForwardDayIs23Hours() {
        val r = TotalsEngine.dayRange(LocalDate.of(2026, 3, 8), newYork)
        assertEquals(Duration.ofHours(23), Duration.between(r.start, r.end))
    }

    @Test fun newYorkFallBackDayIs25Hours() {
        val r = TotalsEngine.dayRange(LocalDate.of(2026, 11, 1), newYork)
        assertEquals(Duration.ofHours(25), Duration.between(r.start, r.end))
    }

    @Test fun londonDstDaysAre23And25Hours() {
        val spring = TotalsEngine.dayRange(LocalDate.of(2026, 3, 29), london)
        val fall = TotalsEngine.dayRange(LocalDate.of(2026, 10, 25), london)
        assertEquals(Duration.ofHours(23), Duration.between(spring.start, spring.end))
        assertEquals(Duration.ofHours(25), Duration.between(fall.start, fall.end))
    }

    @Test fun aucklandDstDaysAre23And25Hours() {
        val spring = TotalsEngine.dayRange(LocalDate.of(2026, 9, 27), auckland)
        val fall = TotalsEngine.dayRange(LocalDate.of(2026, 4, 5), auckland)
        assertEquals(Duration.ofHours(23), Duration.between(spring.start, spring.end))
        assertEquals(Duration.ofHours(25), Duration.between(fall.start, fall.end))
    }

    @Test fun anEntryAtLocalMidnightBelongsToTheNewDayInEveryZone() {
        cases.forEach { (zone, days) ->
            days.forEach { day ->
                val atMidnight = logEntry("m", startAt = startOf(zone, day), amountMl = 10.0)
                val justBefore = logEntry("j", startAt = startOf(zone, day) - 1, amountMl = 20.0)
                val entries = listOf(atMidnight, justBefore)
                assertEquals("$zone $day", 10.0, TotalsEngine.dayTotals(entries, emptyList(), day, zone).bottleMl, 0.0)
                assertEquals("$zone $day", 20.0, TotalsEngine.dayTotals(entries, emptyList(), day.minusDays(1), zone).bottleMl, 0.0)
            }
        }
    }

    @Test fun everyHourOfAFallBackDayCountsOnceOn25HourDay() {
        val day = LocalDate.of(2026, 11, 1)
        val start = startOf(newYork, day)
        val feeds = (0 until 25).map { logEntry("f$it", startAt = start + it * HOUR, amountMl = 1.0) }
        val before = logEntry("before", startAt = start - HOUR, amountMl = 1.0)
        val after = logEntry("after", startAt = start + 25 * HOUR, amountMl = 1.0)
        val all = feeds + before + after
        assertEquals(25, TotalsEngine.dayTotals(all, emptyList(), day, newYork).feeds)
        assertEquals(1, TotalsEngine.dayTotals(all, emptyList(), day.minusDays(1), newYork).feeds)
        assertEquals(1, TotalsEngine.dayTotals(all, emptyList(), day.plusDays(1), newYork).feeds)
    }

    @Test fun everyHourOfASpringForwardDayCountsOnceOn23HourDay() {
        val day = LocalDate.of(2026, 3, 8)
        val start = startOf(newYork, day)
        val feeds = (0 until 23).map { logEntry("f$it", startAt = start + it * HOUR, amountMl = 1.0) }
        val next = logEntry("next", startAt = start + 23 * HOUR, amountMl = 1.0)
        assertEquals(23, TotalsEngine.dayTotals(feeds + next, emptyList(), day, newYork).feeds)
    }

    // --- sleep across midnight -----------------------------------------------------------------------------------

    @Test fun nightSleepIsSplitAtMidnightOnTheSpringForwardNight() {
        val day = LocalDate.of(2026, 3, 7)
        val sleep = logEntry(
            "s", type = EntryType.SLEEP, startAt = at(newYork, day, 22), endAt = at(newYork, day.plusDays(1), 6),
        )
        val sat = TotalsEngine.dayTotals(listOf(sleep), emptyList(), day, newYork)
        val sun = TotalsEngine.dayTotals(listOf(sleep), emptyList(), day.plusDays(1), newYork)
        assertEquals(2 * HOUR, sat.sleepMs)
        assertEquals(5 * HOUR, sun.sleepMs) // 00:00 to 06:00 with 02:00 to 03:00 missing
        assertEquals(7 * HOUR, sat.sleepMs + sun.sleepMs)
    }

    @Test fun nightSleepIsSplitAtMidnightOnTheFallBackNight() {
        val day = LocalDate.of(2026, 10, 31)
        val sleep = logEntry(
            "s", type = EntryType.SLEEP, startAt = at(newYork, day, 22), endAt = at(newYork, day.plusDays(1), 6),
        )
        val sat = TotalsEngine.dayTotals(listOf(sleep), emptyList(), day, newYork)
        val sun = TotalsEngine.dayTotals(listOf(sleep), emptyList(), day.plusDays(1), newYork)
        assertEquals(2 * HOUR, sat.sleepMs)
        assertEquals(7 * HOUR, sun.sleepMs) // 01:00 to 02:00 happens twice
        assertEquals(9 * HOUR, sat.sleepMs + sun.sleepMs)
    }

    @Test fun aSleepIsNeverCountedTwiceOrLostInAnyZone() {
        cases.forEach { (zone, days) ->
            days.forEach { day ->
                val start = at(zone, day, 22)
                val end = at(zone, day.plusDays(1), 6)
                val sleep = logEntry("s", type = EntryType.SLEEP, startAt = start, endAt = end)
                val parts = (-1L..2L).sumOf {
                    TotalsEngine.dayTotals(listOf(sleep), emptyList(), day.plusDays(it), zone).sleepMs
                }
                assertEquals("$zone $day", end - start, parts)
            }
        }
    }

    @Test fun aSleepLongerThanADaySpreadsOverEveryDayItTouches() {
        val day = LocalDate.of(2026, 11, 1)
        val sleep = logEntry(
            "s", type = EntryType.SLEEP, startAt = at(newYork, day.minusDays(1), 12), endAt = at(newYork, day.plusDays(1), 12),
        )
        val mid = TotalsEngine.dayTotals(listOf(sleep), emptyList(), day, newYork)
        assertEquals(25 * HOUR, mid.sleepMs)
        assertEquals(12 * HOUR, TotalsEngine.dayTotals(listOf(sleep), emptyList(), day.minusDays(1), newYork).sleepMs)
        assertEquals(12 * HOUR, TotalsEngine.dayTotals(listOf(sleep), emptyList(), day.plusDays(1), newYork).sleepMs)
    }

    @Test fun aRunningSleepIsInNoDayTotal() {
        cases.forEach { (zone, days) ->
            val day = days.first()
            val running = logEntry("r", type = EntryType.SLEEP, startAt = at(zone, day, 22), endAt = null)
            (-1L..1L).forEach {
                assertEquals(0L, TotalsEngine.dayTotals(listOf(running), emptyList(), day.plusDays(it), zone).sleepMs)
            }
        }
    }

    // --- cross-check: Today totals, report totals, CSV row sums -----------------------------------------------

    @Test fun reportRowsEqualTheTodayTotalsForEachDayInEveryZone() {
        cases.forEach { (zone, days) ->
            days.forEach { day ->
                val entries = fixture(zone, day)
                val report = buildReport(baby(), entries, emptyList(), emptyList(), ReportRange.D7, day.plusDays(1), zone)
                report.days.forEach { row ->
                    val t = TotalsEngine.dayTotals(entries, emptyList(), row.date, zone)
                    assertEquals("$zone ${row.date} feeds", t.feeds, row.feeds)
                    assertEquals("$zone ${row.date} sleep", t.sleepMs, row.sleepMs)
                    assertEquals("$zone ${row.date} bottle", t.bottleMl, row.bottleMl, 0.0)
                    assertEquals("$zone ${row.date} pump", t.pumpMl, row.pumpMl, 0.0)
                    assertEquals("$zone ${row.date} diapers", t.diapersByKind.values.sum(), row.diapers)
                }
            }
        }
    }

    @Test fun todayTotalsMatchTheHandWorkedFixtureOnEveryDay() {
        cases.forEach { (zone, days) ->
            days.forEach { day ->
                val t = TotalsEngine.dayTotals(fixture(zone, day), emptyList(), day, zone)
                assertEquals("$zone $day", 3, t.feeds)
                assertEquals("$zone $day", 180.0, t.bottleMl, 0.0)
                assertEquals("$zone $day", 90.0, t.pumpMl, 0.0)
                assertEquals("$zone $day", 2, t.diapersByKind.values.sum())
                assertEquals("$zone $day", expectedSleepMs(zone, day), t.sleepMs)
            }
        }
    }

    @Test fun csvRowSumsEqualTheTodayTotalsForEachDayInEveryZone() {
        cases.forEach { (zone, days) ->
            days.forEach { day ->
                val entries = fixture(zone, day)
                val rows = csv(entries, zone, day.plusDays(1))
                listOf(day.minusDays(1), day, day.plusDays(1)).forEach { d ->
                    val t = TotalsEngine.dayTotals(entries, emptyList(), d, zone)
                    val dayRows = rows.filter { it[0] == csvDate(d) }
                    val bottles = dayRows.filter { it[3] == "Bottle" }
                    assertEquals("$zone $d feeds", t.feeds, bottles.size)
                    assertEquals("$zone $d bottle", t.bottleMl, bottles.sumOf { it[5].toDouble() }, 0.0)
                    assertEquals("$zone $d pump", t.pumpMl, dayRows.filter { it[3] == "Pump" }.sumOf { it[5].toDouble() }, 0.0)
                    assertEquals("$zone $d diapers", t.diapersByKind.values.sum(), dayRows.count { it[3] == "Diaper" })
                }
            }
        }
    }

    @Test fun csvSleepMinutesEqualTheReportSleepOverTheWholeRange() {
        // The CSV lists a sleep once, on its start day; the report splits it at midnight. Over the whole range
        // the two must give the same total.
        cases.forEach { (zone, days) ->
            days.forEach { day ->
                val entries = fixture(zone, day)
                val today = day.plusDays(3)
                val report = buildReport(baby(), entries, emptyList(), emptyList(), ReportRange.D7, today, zone)
                val csvMinutes = csv(entries, zone, today).filter { it[3] == "Sleep" }.sumOf { it[5].toLong() }
                assertEquals("$zone $day", csvMinutes * MIN, report.days.sumOf { it.sleepMs })
            }
        }
    }

    @Test fun csvPutsANightSleepOnItsStartDayWithTheFullLength() {
        val day = LocalDate.of(2026, 3, 7)
        val sleep = logEntry(
            "s", type = EntryType.SLEEP, startAt = at(newYork, day, 22), endAt = at(newYork, day.plusDays(1), 6),
        )
        val row = csv(listOf(sleep), newYork, day.plusDays(1)).single()
        assertEquals(csvDate(day), row[0])
        assertEquals("22:00", row[1])
        assertEquals(listOf("420", "min"), row.subList(5, 7)) // 7 real hours on the spring-forward night
    }

    @Test fun csvShowsLocalTimesOnTheRepeatedFallBackHour() {
        val day = LocalDate.of(2026, 11, 1)
        val first = startOf(newYork, day) + 1 * HOUR + 30 * MIN // 01:30 EDT
        val second = first + HOUR // 01:30 EST
        val rows = csv(
            listOf(logEntry("b", startAt = second, amountMl = 2.0), logEntry("a", startAt = first, amountMl = 1.0)),
            newYork, day,
        )
        assertEquals(listOf("01:30", "01:30"), rows.map { it[1] })
        assertEquals(listOf("1", "2"), rows.map { it[5] }) // oldest first, by absolute time
    }

    @Test fun csvSevenDayWindowStartsAtLocalMidnightAcrossFallBack() {
        val today = LocalDate.of(2026, 11, 3)
        val first = today.minusDays(6) // 2026-10-28, before the change on 11-01
        val inside = logEntry("in", startAt = startOf(newYork, first), amountMl = 1.0)
        val outside = logEntry("out", startAt = startOf(newYork, first) - 1, amountMl = 2.0)
        val rows = csv(listOf(inside, outside), newYork, today)
        val d7 = buildExportRows(
            "Test", listOf(inside, outside), emptyList(), exportWindow(ExportRange.D7, today, newYork),
            CsvFormat(Locale.US, newYork, true, UnitPrefs(VolumeUnit.ML, WeightUnit.KG, LengthUnit.CM)),
        )
        assertEquals(2, rows.size)
        assertEquals(listOf("1"), d7.map { it[5] })
    }

    @Test fun reportWindowCoversSevenCalendarDaysAcrossFallBack() {
        val today = LocalDate.of(2026, 11, 3)
        val w = reportWindow(ReportRange.D7, today, newYork)
        assertEquals(7 * 24 + 1L, Duration.between(w.start, w.end).toHours())
        assertEquals(startOf(newYork, today.minusDays(6)), w.start.toEpochMilli())
    }

    @Test fun reportKeepsOneRowPerCalendarDayAcrossSpringForward() {
        val today = LocalDate.of(2026, 3, 10)
        val report = buildReport(baby(), emptyList(), emptyList(), emptyList(), ReportRange.D7, today, newYork)
        assertEquals((4L..10L).map { LocalDate.of(2026, 3, it.toInt()) }, report.days.map { it.date })
    }

    // --- a zone offset change after logging ---------------------------------------------------------------------

    @Test fun anEntryMovesToAnotherDayWhenTheZoneChangesAfterLogging() {
        // 00:30 BST on 10 June is 19:30 EDT on 9 June.
        val day = LocalDate.of(2026, 6, 10)
        val entry = logEntry("late", startAt = at(london, day, 0, 30), amountMl = 100.0)
        assertEquals(1, TotalsEngine.dayTotals(listOf(entry), emptyList(), day, london).feeds)
        assertEquals(0, TotalsEngine.dayTotals(listOf(entry), emptyList(), day, newYork).feeds)
        assertEquals(1, TotalsEngine.dayTotals(listOf(entry), emptyList(), day.minusDays(1), newYork).feeds)
    }

    @Test fun aZoneChangeKeepsTheTotalOverTheWholeRange() {
        val day = LocalDate.of(2026, 6, 10)
        val entries = fixture(london, day)
        val today = day.plusDays(3)
        listOf(london, newYork, auckland).forEach { zone ->
            val report = buildReport(baby(), entries, emptyList(), emptyList(), ReportRange.D7, today, zone)
            assertEquals("$zone feeds", 9, report.days.sumOf { it.feeds })
            assertEquals("$zone bottle", 540.0, report.days.sumOf { it.bottleMl }, 0.0)
            assertEquals("$zone pump", 270.0, report.days.sumOf { it.pumpMl }, 0.0)
            assertEquals("$zone diapers", 6, report.days.sumOf { it.diapers })
            assertEquals("$zone sleep", 3 * (90 + 480) * MIN, report.days.sumOf { it.sleepMs })
        }
    }

    @Test fun csvDateFollowsTheZoneItIsExportedIn() {
        val day = LocalDate.of(2026, 6, 10)
        val entry = logEntry("late", startAt = at(london, day, 0, 30), amountMl = 100.0)
        val inLondon = csv(listOf(entry), london, day).single()
        val inNewYork = csv(listOf(entry), newYork, day).single() // 19:30 on 9 June, before the day asked for
        assertEquals(listOf(csvDate(day), "00:30"), inLondon.subList(0, 2))
        assertEquals(listOf(csvDate(day.minusDays(1)), "19:30"), inNewYork.subList(0, 2))
    }

    @Test fun aSleepKeepsItsLengthWhenTheZoneChanges() {
        val day = LocalDate.of(2026, 6, 10)
        val sleep = logEntry("s", type = EntryType.SLEEP, startAt = at(london, day, 22), endAt = at(london, day.plusDays(1), 6))
        listOf(london, newYork, auckland).forEach { zone ->
            val total = (-2L..3L).sumOf { TotalsEngine.dayTotals(listOf(sleep), emptyList(), day.plusDays(it), zone).sleepMs }
            assertEquals("$zone", 8 * HOUR, total)
        }
    }

    // --- patterns ----------------------------------------------------------------------------------------------

    /** Evening sleeps 20:00 to 06:00 and a 07:00 bottle on each of the 14 days before [today]. */
    private fun patternDays(zone: ZoneId, today: LocalDate): List<LogEntry> =
        (1L..14L).map { today.minusDays(it) }.flatMap { d ->
            listOf(
                logEntry("sleep-$d", type = EntryType.SLEEP, startAt = at(zone, d, 20), endAt = at(zone, d.plusDays(1), 6)),
                logEntry("feed-$d", startAt = at(zone, d, 7), amountMl = 100.0),
            )
        }

    private val patternWindows = listOf(
        london to LocalDate.of(2026, 4, 2), // spring forward on 29 March
        newYork to LocalDate.of(2026, 3, 12), // spring forward on 8 March
        auckland to LocalDate.of(2026, 10, 1), // spring forward on 27 September
        newYork to LocalDate.of(2026, 11, 12), // fall back on 1 November
    )

    @Test fun patternsUseLocalClockMinutesAcrossADstChangeInEveryZone() {
        patternWindows.forEach { (zone, today) ->
            val p = PatternsEngine.compute(patternDays(zone, today), today, Instant.ofEpochMilli(at(zone, today, 12)), zone)
            assertNotNull("$zone $today", p)
            assertEquals("$zone $today bedtime", 20 * 60, p!!.typicalBedtimeMinute)
            assertEquals("$zone $today first feed", 7 * 60, p.typicalFirstFeedMinute)
        }
    }

    @Test fun patternsLongestSleepStaysWithinTheRealRangeAcrossADstChange() {
        patternWindows.forEach { (zone, today) ->
            val p = PatternsEngine.compute(patternDays(zone, today), today, Instant.ofEpochMilli(at(zone, today, 12)), zone)!!
            // 10 h on a normal night, 9 h or 11 h on the night of the change.
            assertTrue("$zone $today ${p.avgLongestSleepMs}", p.avgLongestSleepMs!! in 9 * HOUR..11 * HOUR)
        }
    }

    @Test fun patternsFeedIntervalIsAbsoluteTimeAcrossFallBack() {
        val today = LocalDate.of(2026, 11, 5)
        val start = startOf(newYork, LocalDate.of(2026, 10, 30))
        val feeds = (0 until 48).map { logEntry("f$it", startAt = start + it * 3 * HOUR, amountMl = 1.0) }
        val p = PatternsEngine.compute(feeds, today, Instant.ofEpochMilli(at(newYork, today, 12)), newYork)!!
        assertEquals(3 * HOUR, p.avgFeedIntervalMs)
    }

    @Test fun patternsFirstFeedFollowsTheZoneItIsReadIn() {
        val today = LocalDate.of(2026, 6, 20)
        val feeds = (1L..4L).map { logEntry("f$it", startAt = at(london, today.minusDays(it), 7), amountMl = 1.0) }
        val now = Instant.ofEpochMilli(at(london, today, 12))
        assertEquals(7 * 60, PatternsEngine.compute(feeds, today, now, london)!!.typicalFirstFeedMinute)
        assertEquals(2 * 60, PatternsEngine.compute(feeds, today, now, newYork)!!.typicalFirstFeedMinute) // 07:00 BST is 02:00 EDT
    }

    @Test fun patternsNeedThreeDaysOfDataInEveryZone() {
        patternWindows.forEach { (zone, today) ->
            val two = (1L..2L).map { logEntry("f$it", startAt = at(zone, today.minusDays(it), 7), amountMl = 1.0) }
            val now = Instant.ofEpochMilli(at(zone, today, 12))
            assertNull("$zone $today", PatternsEngine.compute(two, today, now, zone))
            val three = two + logEntry("f3", startAt = at(zone, today.minusDays(3), 7), amountMl = 1.0)
            assertNotNull("$zone $today", PatternsEngine.compute(three, today, now, zone))
        }
    }
}
