package com.postpole.dozelog.domain.summary

import com.postpole.dozelog.data.HOUR
import com.postpole.dozelog.data.db.DiaperKind
import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.data.logEntry
import com.postpole.dozelog.domain.totals.DayTotals
import com.postpole.dozelog.domain.totals.TotalsEngine
import com.postpole.dozelog.domain.units.VolumeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale

class SummaryFormatterTest {
    private val zone = ZoneOffset.UTC
    private val day = LocalDate.of(2027, 1, 15)
    private val midnight = day.atStartOfDay(zone).toInstant().toEpochMilli()
    private val en = Locale.US

    private fun at(hour: Int, minute: Int = 0) = Instant.ofEpochMilli(midnight + hour * HOUR + minute * 60_000L)

    private fun totals(
        feeds: Int = 0,
        bottleMl: Double = 0.0,
        sleepMs: Long = 0L,
        diapers: Map<DiaperKind, Int> = emptyMap(),
    ) = DayTotals(feeds, 0L, 0L, bottleMl, 0.0, 0L, sleepMs, sleepMs, diapers)

    private fun today(
        d: SummaryDay,
        name: String? = "Mia",
        volume: VolumeUnit = VolumeUnit.ML,
        is24Hour: Boolean = true,
    ) = SummaryFormatter.today(d, name, volume, is24Hour, zone, "Dozelog", en)

    @Test
    fun emptyDayGivesNoText() {
        assertNull(today(SummaryDay(day, totals())))
        assertNull(SummaryFormatter.week(listOf(SummaryDay(day, totals())), "Mia", VolumeUnit.ML, "Dozelog", en))
    }

    @Test
    fun todayListsTotalsLastTimesAndEndsWithTheAppNameOnly() {
        val d = SummaryDay(
            day,
            totals(6, 420.0, 11 * HOUR + 20 * 60_000L, mapOf(DiaperKind.WET to 3, DiaperKind.DIRTY to 1)),
            lastFeedAt = at(14, 30),
            lastDiaperAt = at(15, 10),
        )
        assertEquals(
            "Mia - Today, Fri 15 Jan\nFeeds: 6 (bottle 420 ml)\nDiapers: 4 (3 wet, 1 dirty)\nSleep: 11h 20m\n" +
                "Last feed: 14:30\nLast diaper: 15:10\n\nDozelog",
            today(d),
        )
    }

    @Test
    fun mixedUnitsFollowThePreference() {
        val d = SummaryDay(day, totals(feeds = 1, bottleMl = 120.0))
        assertTrue(today(d, volume = VolumeUnit.ML)!!.contains("bottle 120 ml"))
        assertTrue(today(d, volume = VolumeUnit.US_FL_OZ)!!.contains("bottle 4.06 fl oz (US)"))
    }

    @Test
    fun twelveAndTwentyFourHourClocks() {
        val d = SummaryDay(day, totals(feeds = 1), lastFeedAt = at(23, 52))
        assertTrue(today(d, is24Hour = true)!!.contains("Last feed: 23:52"))
        assertTrue(today(d, is24Hour = false)!!.contains("Last feed: 11:52 PM"))
    }

    @Test
    fun sleepCrossingMidnightCountsOnlyTheTimeInsideTheDay() {
        val sleep = logEntry("s", type = EntryType.SLEEP, startAt = midnight - 2 * HOUR, endAt = midnight + 3 * HOUR)
        val d = SummaryDay(day, TotalsEngine.dayTotals(listOf(sleep), emptyList(), day, zone))
        assertTrue(today(d)!!.contains("Sleep: 3h 0m"))
        val prev = day.minusDays(1)
        val prevDay = SummaryDay(prev, TotalsEngine.dayTotals(listOf(sleep), emptyList(), prev, zone))
        val week = SummaryFormatter.week(listOf(prevDay, d), "Mia", VolumeUnit.ML, "Dozelog", en)!!
        assertTrue(week.contains("Thu 14 Jan: 0 feeds, 0 diapers, sleep 2h 0m"))
        assertTrue(week.contains("Fri 15 Jan: 0 feeds, 0 diapers, sleep 3h 0m"))
    }

    @Test
    fun noNameLeavesOutTheNameAndTheDash() {
        val d = SummaryDay(day, totals(feeds = 1))
        val text = today(d, name = null)!!
        assertTrue(text.startsWith("Today, Fri 15 Jan\n"))
        assertFalse(text.contains(" - "))
        assertFalse(today(d, name = " ")!!.contains(" - "))
    }

    @Test
    fun weekHasOneLinePerDayAndAHeader() {
        val days = (0 until 7).map { SummaryDay(day.minusDays(6L - it), totals(feeds = it, bottleMl = if (it == 1) 90.0 else 0.0)) }
        val text = SummaryFormatter.week(days, "Mia", VolumeUnit.ML, "Dozelog", en)!!
        val lines = text.lines()
        assertEquals("Mia - Last 7 days", lines.first())
        assertEquals(7, lines.count { it.contains(": ") })
        assertTrue(text.contains("Sat 9 Jan: 0 feeds, 0 diapers, sleep 0m"))
        assertTrue(text.contains("Sun 10 Jan: 1 feed, 90 ml, 0 diapers, sleep 0m"))
        assertTrue(text.endsWith("\n\nDozelog"))
    }
}
