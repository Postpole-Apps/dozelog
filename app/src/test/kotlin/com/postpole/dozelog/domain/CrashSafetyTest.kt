package com.postpole.dozelog.domain

import com.postpole.dozelog.data.HOUR
import com.postpole.dozelog.data.MIN
import com.postpole.dozelog.data.db.DiaperKind
import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.data.db.Side
import com.postpole.dozelog.data.logEntry
import com.postpole.dozelog.data.segment
import com.postpole.dozelog.domain.format.formatDuration
import com.postpole.dozelog.domain.format.formatTimerClock
import com.postpole.dozelog.domain.timer.TimerEngine
import com.postpole.dozelog.domain.timer.TimerSnapshot
import com.postpole.dozelog.domain.totals.TotalsEngine
import com.postpole.dozelog.domain.units.VolumeUnit
import com.postpole.dozelog.domain.units.WeightUnit
import com.postpole.dozelog.domain.units.formatVolume
import com.postpole.dozelog.domain.units.formatWeight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale

/** Corrupt or unexpected rows and timers must never throw or produce negative / NaN numbers. */
class CrashSafetyTest {
    private val utc = ZoneId.of("UTC")
    private val day = LocalDate.of(2027, 1, 15)
    private val t0 = LocalDateTime.of(2027, 1, 15, 8, 0).atZone(utc).toInstant().toEpochMilli()

    private fun totals(
        entries: List<com.postpole.dozelog.data.db.LogEntry>,
        segments: List<com.postpole.dozelog.data.db.BreastSegment> = emptyList(),
    ) = TotalsEngine.dayTotals(entries, segments, day, utc)

    // ---- TotalsEngine ----

    @Test
    fun sleepEndingBeforeItStartsIsZeroLength() {
        val t = totals(listOf(logEntry("s", type = EntryType.SLEEP, startAt = t0, endAt = t0 - HOUR)))
        assertEquals(0L, t.sleepMs)
        assertEquals(0L, t.longestSleepMs)
    }

    @Test
    fun pumpEndingBeforeItStartsIsZeroLength() {
        val pump = logEntry("p", type = EntryType.PUMP, startAt = t0, endAt = t0 - HOUR)
        assertEquals(0L, TotalsEngine.pumpDurationMs(pump))
        assertEquals(0L, totals(listOf(pump)).pumpMs)
    }

    @Test
    fun breastSegmentEndingBeforeItStartsIsZeroLength() {
        val entry = logEntry("b", type = EntryType.BREAST, startAt = t0, endAt = t0 + 10 * MIN)
        val bad = segment("g1", entryId = "b", side = Side.LEFT, startAt = t0 + 10 * MIN, endAt = t0)
        val d = TotalsEngine.breastDuration(entry, listOf(bad))
        assertEquals(0L, d.totalMs)
        assertEquals(0L, d.leftMs)
        assertEquals(0L, d.wallClockMs)
    }

    @Test
    fun zeroNegativeNaNAndNullAmountsCountAsZero() {
        val entries = listOf(0.0, -50.0, Double.NaN, Double.POSITIVE_INFINITY, null, 120.0).mapIndexed { i, ml ->
            logEntry("b$i", type = EntryType.BOTTLE, startAt = t0, endAt = t0, amountMl = ml)
        }
        assertEquals(120.0, totals(entries).bottleMl, 0.0)
    }

    @Test
    fun veryLargeAmountsStayFinite() {
        val e = logEntry("b", type = EntryType.BOTTLE, startAt = t0, endAt = t0, amountMl = 1e12)
        assertEquals(1e12, totals(listOf(e)).bottleMl, 0.0)
        assertFalse(formatVolume(1e12, VolumeUnit.ML, Locale.US).contains("NaN"))
    }

    @Test
    fun pumpWithBadSideAmountsCountsAsZero() {
        val pump = logEntry("p", type = EntryType.PUMP, startAt = t0, endAt = t0 + MIN)
            .copy(pumpLeftMl = Double.NaN, pumpRightMl = -3.0)
        assertEquals(0.0, TotalsEngine.pumpVolumeMl(pump), 0.0)
    }

    @Test
    fun aBabyWithNoEntriesHasAllZeroTotals() {
        val t = totals(emptyList())
        assertEquals(0, t.feeds)
        assertEquals(0L, t.sleepMs)
        assertEquals(0L, t.longestSleepMs)
        assertEquals(0.0, t.bottleMl, 0.0)
        assertEquals(emptyMap<DiaperKind, Int>(), t.diapersByKind)
    }

    // ---- TimerEngine ----

    private fun running(type: EntryType, startAt: Long) = TimerSnapshot(logEntry("t", type = type, startAt = startAt, endAt = null))

    @Test
    fun aTimerStartingInTheFutureHasZeroElapsed() {
        val now = t0
        for (type in listOf(EntryType.SLEEP, EntryType.PUMP, EntryType.BREAST)) {
            val snap = running(type, startAt = now + 2 * HOUR)
            assertEquals(0L, TimerEngine.elapsedMs(snap, now))
        }
    }

    @Test
    fun aFutureStartTimerIsOfferedTheForgottenHintAndNeverAnEndTimeSheet() {
        val snap = running(EntryType.SLEEP, startAt = t0 + 2 * HOUR)
        assertEquals(true, TimerEngine.isForgotten(snap, t0))
        assertEquals(com.postpole.dozelog.domain.timer.StopStep.SAVE_NOW, TimerEngine.stopStep(snap, t0))
    }

    @Test
    fun aPausedPumpWhosePauseIsInTheFutureIgnoresThePause() {
        val snap = running(EntryType.PUMP, startAt = t0 - HOUR).copy(pausedAt = t0 + HOUR)
        assertEquals(HOUR, TimerEngine.elapsedMs(snap, t0))
    }

    @Test
    fun anEndBeforeTheStartIsNotValid() {
        assertFalse(TimerEngine.isValidEnd(startAt = t0, endAt = t0 - 1, now = t0 + HOUR))
    }

    // ---- formatters never see negative or NaN ----

    @Test
    fun formattersClampNegativeAndNonFiniteValues() {
        assertEquals("0m", formatDuration(Duration.ofMinutes(-5)))
        assertEquals("0:00", formatTimerClock(-5_000, Locale.US))
        assertEquals("0 ml", formatVolume(Double.NaN, VolumeUnit.ML, Locale.US))
        assertEquals("0 g", formatWeight(Double.NaN, WeightUnit.G, Locale.US))
        assertEquals("0 ml", formatVolume(Double.POSITIVE_INFINITY, VolumeUnit.ML, Locale.US))
    }
}
