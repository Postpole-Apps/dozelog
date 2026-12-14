package com.postpole.dozelog.domain

import com.postpole.dozelog.data.DAY
import com.postpole.dozelog.data.HOUR
import com.postpole.dozelog.data.MIN
import com.postpole.dozelog.data.T0
import com.postpole.dozelog.data.baby
import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.data.db.Side
import com.postpole.dozelog.data.logEntry
import com.postpole.dozelog.data.segment
import com.postpole.dozelog.domain.format.formatDuration
import com.postpole.dozelog.domain.format.formatTimerClock
import com.postpole.dozelog.domain.timer.TimerEngine
import com.postpole.dozelog.domain.timer.TimerSnapshot
import com.postpole.dozelog.domain.totals.TotalsEngine
import com.postpole.dozelog.domain.units.LengthUnit
import com.postpole.dozelog.domain.units.UnitPrefs
import com.postpole.dozelog.domain.units.VolumeUnit
import com.postpole.dozelog.domain.units.WeightUnit
import com.postpole.dozelog.domain.units.formatLength
import com.postpole.dozelog.domain.units.formatLengthDelta
import com.postpole.dozelog.domain.units.formatVolume
import com.postpole.dozelog.domain.units.formatWeight
import com.postpole.dozelog.domain.units.formatWeightDelta
import com.postpole.dozelog.ui.history.buildHistoryDays
import com.postpole.dozelog.ui.today.buildTimeline
import com.postpole.dozelog.ui.today.buildTodayState
import com.postpole.dozelog.ui.trends.TrendsRange
import com.postpole.dozelog.ui.trends.buildTrends
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale

/** Corrupt or unexpected rows must never throw or produce negative / NaN numbers. */
class CrashSafetyBadDataTest {
    private val zone = ZoneOffset.UTC
    private val day = LocalDate.of(2027, 1, 15)
    private val now = Instant.ofEpochMilli(T0)
    private val prefs = UnitPrefs(VolumeUnit.ML, WeightUnit.KG, LengthUnit.CM)

    private fun entry(type: EntryType, start: Long, end: Long?, ml: Double? = null) =
        logEntry("e-$type-$start", type = type, startAt = start, endAt = end, amountMl = ml)

    // Timer whose start is in the future (clock or time zone change).

    @Test fun futureStart_clampsElapsedToZeroForEveryKind() {
        val future = T0 + 3 * HOUR
        for (type in listOf(EntryType.SLEEP, EntryType.PUMP, EntryType.BREAST)) {
            val seg = if (type == EntryType.BREAST) listOf(segment("s", "e", Side.LEFT, future, null)) else emptyList()
            val snap = TimerSnapshot(entry(type, future, null).copy(id = "e"), seg, pausedAt = if (type == EntryType.PUMP) future else null)
            assertEquals(0L, TimerEngine.elapsedMs(snap, T0))
            assertEquals(0L, TimerEngine.sideMs(snap, Side.LEFT, T0))
        }
    }

    @Test fun futureStart_isFlaggedAsForgottenAndNeverOffersAnEndTimeBeforeStart() {
        val snap = TimerSnapshot(entry(EntryType.SLEEP, T0 + HOUR, null))
        assertTrue(TimerEngine.isForgotten(snap, T0))
        assertEquals(com.postpole.dozelog.domain.timer.StopStep.SAVE_NOW, TimerEngine.stopStep(snap, T0))
        assertFalse(TimerEngine.isValidEnd(T0 + HOUR, T0, T0))
    }

    @Test fun timerWithNoSegments_doesNotThrow() {
        val snap = TimerSnapshot(entry(EntryType.BREAST, T0, null))
        assertEquals(0L, TimerEngine.elapsedMs(snap, T0 + MIN))
        assertTrue(TimerEngine.isPaused(snap))
    }

    // Entry with end < start.

    @Test fun endBeforeStart_countsAsZeroLength() {
        val sleep = entry(EntryType.SLEEP, T0, T0 - HOUR)
        val pump = entry(EntryType.PUMP, T0, T0 - HOUR)
        val t = TotalsEngine.dayTotals(listOf(sleep, pump), emptyList(), day, zone)
        assertEquals(0L, t.sleepMs)
        assertEquals(0L, t.longestSleepMs)
        assertEquals(0L, t.pumpMs)
        assertEquals(0L, TotalsEngine.pumpDurationMs(pump))
    }

    @Test fun breastSegmentEndBeforeStart_isZeroAndNeverNegative() {
        val e = entry(EntryType.BREAST, T0, T0 + 10 * MIN)
        val d = TotalsEngine.breastDuration(
            e,
            listOf(segment("a", e.id, Side.LEFT, T0 + 5 * MIN, T0), segment("b", e.id, Side.RIGHT, T0, T0 + 4 * MIN)),
        )
        assertEquals(4 * MIN, d.totalMs)
        assertEquals(0L, d.leftMs)
        assertEquals(4 * MIN, d.rightMs)
        assertTrue(d.wallClockMs >= 0)
    }

    // Amounts: null, zero, very large, NaN.

    @Test fun amounts_nullZeroHugeAndNaNNeverGoNegativeOrNaN() {
        val entries = listOf(
            entry(EntryType.BOTTLE, T0, T0, null),
            entry(EntryType.BOTTLE, T0 + 1, T0 + 1, 0.0),
            entry(EntryType.BOTTLE, T0 + 2, T0 + 2, Double.NaN),
            entry(EntryType.BOTTLE, T0 + 3, T0 + 3, -50.0),
            entry(EntryType.BOTTLE, T0 + 4, T0 + 4, 1e12),
            entry(EntryType.PUMP, T0 + 5, T0 + 6, Double.POSITIVE_INFINITY),
        )
        val t = TotalsEngine.dayTotals(entries, emptyList(), day, zone)
        assertEquals(1e12, t.bottleMl, 0.0)
        assertEquals(0.0, t.pumpMl, 0.0)
        assertFalse(t.bottleMl.isNaN() || t.pumpMl.isNaN())
    }

    // A baby with no entries.

    @Test fun babyWithNoEntries_buildsEveryScreenState() {
        val t = TotalsEngine.dayTotals(emptyList(), emptyList(), day, zone)
        assertEquals(0, t.feeds)
        assertEquals(emptyList<Long>(), TotalsEngine.feedIntervalsMinutes(emptyList()))
        val today = buildTodayState(baby("b"), listOf(baby("b")), emptyList(), emptyList(), now, zone, true, 0, prefs, null)
        assertTrue(today.firstRun)
        assertEquals(emptyList<Any>(), buildHistoryDays(emptyList(), emptyList(), emptyList(), zone))
        assertEquals(7, buildTrends(emptyList(), emptyList(), TrendsRange.D7, day, zone).dayCount)
        assertEquals(1, buildTrends(emptyList(), emptyList(), TrendsRange.ALL, day, zone).dayCount)
    }

    // The screens' builders with bad rows.

    @Test fun screenBuilders_surviveBadRows() {
        val bad = listOf(
            entry(EntryType.SLEEP, T0, T0 - 2 * HOUR),
            entry(EntryType.BREAST, T0, T0 - HOUR),
            entry(EntryType.BOTTLE, T0 - DAY, T0 - DAY, Double.NaN),
            entry(EntryType.SLEEP, T0 + 5 * HOUR, null), // running timer started "in the future"
        )
        val timeline = buildTimeline(bad, day, zone)
        assertTrue(timeline.sleep.all { it.start <= it.endInclusive })
        val state = buildTodayState(baby("b"), emptyList(), bad, emptyList(), now, zone, true, bad.size, prefs, null)
        assertEquals("0m", state.chips.sleepText)
        assertTrue(buildHistoryDays(bad, emptyList(), emptyList(), zone).isNotEmpty())
        assertEquals(7, buildTrends(bad, emptyList(), TrendsRange.D7, day, zone).dayCount)
    }

    @Test fun sinceLastFeed_isNeverNegative() {
        val future = listOf(entry(EntryType.BOTTLE, T0 + HOUR, T0 + HOUR))
        assertEquals(Duration.ZERO, TotalsEngine.sinceLastFeed(future, now))
    }

    // Formatters never print negative or NaN values.

    @Test fun formatters_neverShowNegativeOrNaN() {
        val en = Locale.US
        assertEquals("0m", formatDuration(Duration.ofMinutes(-5)))
        assertEquals("0:00", formatTimerClock(-1234, en))
        assertEquals("0 ml", formatVolume(Double.NaN, VolumeUnit.ML, en))
        assertEquals("0 ml", formatVolume(-5.0, VolumeUnit.ML, en))
        assertEquals("0 ml", formatVolume(Double.POSITIVE_INFINITY, VolumeUnit.ML, en))
        for (unit in WeightUnit.entries) {
            val s = formatWeight(Double.NaN, unit, en) + formatWeight(-1.0, unit, en) + formatWeightDelta(Double.NaN, unit, en)
            assertFalse(s, s.contains("NaN") || s.contains("-") || s.contains("∞"))
        }
        for (unit in LengthUnit.entries) {
            val s = formatLength(Double.NaN, unit, en) + formatLength(-1.0, unit, en) + formatLengthDelta(Double.NaN, unit, en)
            assertFalse(s, s.contains("NaN") || s.contains("-") || s.contains("∞"))
        }
    }

    @Test fun deltas_stillShowARealShrink() {
        assertEquals("−100 g", formatWeightDelta(-100.0, WeightUnit.G, Locale.US))
    }
}
