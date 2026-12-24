package com.postpole.dozelog.domain.trends

import com.postpole.dozelog.data.db.BreastSegment
import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.data.db.LogEntry
import com.postpole.dozelog.domain.totals.TotalsEngine
import com.postpole.dozelog.domain.units.VolumeUnit
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.roundToLong

enum class ComparisonMetric { FEEDS, MILK, SLEEP, DIAPERS }

/**
 * One row of the comparison. [current] and [previous] are per-day averages; [delta] is
 * current − previous already rounded to the display step, so `delta == 0.0` means "No change".
 * Units: feeds and diapers per day; milk in the chosen volume unit; sleep in minutes.
 */
data class ComparisonRow(
    val metric: ComparisonMetric,
    val current: Double,
    val previous: Double,
    val delta: Double,
) {
    val isNoChange: Boolean get() = delta == 0.0
}

sealed interface PeriodComparison {
    /** Either period has fewer than [PeriodComparisonEngine.MIN_DAYS] days with entries. */
    data object NotEnoughDays : PeriodComparison

    data class Ready(val periodDays: Int, val rows: List<ComparisonRow>) : PeriodComparison
}

/**
 * Compares the last [periodDays] complete days with the [periodDays] before them. Pure Kotlin; every
 * day total comes from [TotalsEngine.dayTotals], so Trends and Today agree. Today is not complete, so
 * the current period ends yesterday. Windows are calendar days in [zone], so a DST day is simply a day.
 * A day with no entries at all is left out of both averages.
 *
 * "Milk" is bottle volume (what was fed). Soft-deleted entries are ignored.
 */
object PeriodComparisonEngine {
    const val MIN_DAYS = 3

    /** Rounding steps: counts to 0.1, sleep to a minute, volume to 1 ml or 0.1 fl oz. */
    private const val COUNT_STEP = 0.1
    private const val OZ_STEP = 0.1
    private const val ML_STEP_DISPLAY = 1.0
    private const val MS_PER_MINUTE = 60_000.0

    fun compare(
        entries: List<LogEntry>,
        segments: List<BreastSegment>,
        periodDays: Int,
        today: LocalDate,
        zone: ZoneId,
        unit: VolumeUnit,
    ): PeriodComparison {
        require(periodDays > 0) { "periodDays must be positive" }
        val live = entries.filter { !it.deleted }
        val liveIds = live.mapTo(HashSet()) { it.id }
        val liveSegments = segments.filter { it.entryId in liveIds }

        val currentEnd = today.minusDays(1)
        val currentDays = daysEndingOn(currentEnd, periodDays)
        val previousDays = daysEndingOn(currentEnd.minusDays(periodDays.toLong()), periodDays)

        val current = averages(live, liveSegments, currentDays, zone)
        val previous = averages(live, liveSegments, previousDays, zone)
        if (current == null || previous == null) return PeriodComparison.NotEnoughDays

        val rows = listOf(
            row(ComparisonMetric.FEEDS, current.feeds, previous.feeds, COUNT_STEP),
            row(ComparisonMetric.MILK, unit.fromMl(current.milkMl), unit.fromMl(previous.milkMl), milkStep(unit)),
            row(ComparisonMetric.SLEEP, current.sleepMs / MS_PER_MINUTE, previous.sleepMs / MS_PER_MINUTE, 1.0),
            row(ComparisonMetric.DIAPERS, current.diapers, previous.diapers, COUNT_STEP),
        )
        return PeriodComparison.Ready(periodDays, rows)
    }

    private fun milkStep(unit: VolumeUnit) = if (unit == VolumeUnit.ML) ML_STEP_DISPLAY else OZ_STEP

    private fun daysEndingOn(last: LocalDate, count: Int): List<LocalDate> =
        List(count) { last.minusDays((count - 1 - it).toLong()) }

    private class Averages(val feeds: Double, val milkMl: Double, val sleepMs: Double, val diapers: Double)

    /** Null when fewer than [MIN_DAYS] of [days] have an entry. */
    private fun averages(
        entries: List<LogEntry>,
        segments: List<BreastSegment>,
        days: List<LocalDate>,
        zone: ZoneId,
    ): Averages? {
        val counted = days.filter { hasEntries(entries, it, zone) }
        if (counted.size < MIN_DAYS) return null
        val totals = counted.map { TotalsEngine.dayTotals(entries, segments, it, zone) }
        val n = counted.size.toDouble()
        return Averages(
            feeds = totals.sumOf { it.feeds } / n,
            milkMl = totals.sumOf { it.bottleMl } / n,
            sleepMs = totals.sumOf { it.sleepMs } / n,
            diapers = totals.sumOf { t -> t.diapersByKind.values.sum() } / n,
        )
    }

    /** Any entry starting on [day], or a sleep running into it from the day before. */
    private fun hasEntries(entries: List<LogEntry>, day: LocalDate, zone: ZoneId): Boolean {
        val range = TotalsEngine.dayRange(day, zone)
        val from = range.start.toEpochMilli()
        val to = range.end.toEpochMilli()
        return entries.any { e ->
            e.startAt in from until to ||
                (e.type == EntryType.SLEEP && e.startAt < from && (e.endAt ?: Long.MIN_VALUE) > from)
        }
    }

    private fun row(metric: ComparisonMetric, current: Double, previous: Double, step: Double): ComparisonRow {
        val rounded = (current - previous).let { (it / step).roundToLong() * step }
        // Multiplying back by the step can leave 0.30000000000000004; trim to the step's precision.
        val clean = if (step < 1.0) (rounded * 10).roundToLong() / 10.0 else rounded
        return ComparisonRow(metric, current, previous, if (abs(clean) < step / 2) 0.0 else clean)
    }
}
