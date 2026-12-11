package com.postpole.dozelog.domain.report

import com.postpole.dozelog.data.db.Baby
import com.postpole.dozelog.data.db.BreastSegment
import com.postpole.dozelog.data.db.GrowthEntry
import com.postpole.dozelog.data.db.LogEntry
import com.postpole.dozelog.domain.totals.TimeRange
import com.postpole.dozelog.domain.totals.TotalsEngine
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** The ranges a report can cover, in days ending today. */
enum class ReportRange(val days: Int) { D7(7), D30(30), D90(90) }

/** One row of the per-day table. Every value comes from [TotalsEngine.dayTotals]. */
data class ReportDay(
    val date: LocalDate,
    val feeds: Int,
    val sleepMs: Long,
    val bottleMl: Double,
    val pumpMl: Double,
    val diapers: Int,
)

/** One growth measurement; a value that was not measured is null. */
data class ReportGrowthRow(val date: LocalDate, val weightG: Double?, val lengthMm: Double?, val headMm: Double?)

/** Everything the PDF shows, as plain data. No advice or interpretation. */
data class ReportData(
    val babyName: String,
    val birthDate: LocalDate?,
    val today: LocalDate,
    val range: ReportRange,
    /** Oldest day first; always [ReportRange.days] rows, including days with no entries. */
    val days: List<ReportDay>,
    /** Oldest first. */
    val growth: List<ReportGrowthRow>,
)

/** The window of local days covered by [range] ending on [today], as a half-open instant range for queries. */
fun reportWindow(range: ReportRange, today: LocalDate, zone: ZoneId): TimeRange {
    val first = today.minusDays(range.days - 1L)
    return TimeRange(TotalsEngine.dayRange(first, zone).start, TotalsEngine.dayRange(today, zone).end)
}

/**
 * Builds the report for [baby]. [entries] and [segments] must cover [reportWindow] plus any entry that began
 * earlier and runs into it (a sleep across midnight is split by [TotalsEngine]). Growth is the baby's whole
 * measurement log, since measurements are sparse; running timers are left out like everywhere else.
 */
fun buildReport(
    baby: Baby,
    entries: List<LogEntry>,
    segments: List<BreastSegment>,
    growth: List<GrowthEntry>,
    range: ReportRange,
    today: LocalDate,
    zone: ZoneId,
): ReportData {
    val days = List(range.days) { today.minusDays(range.days - 1L - it) }.map { day ->
        val t = TotalsEngine.dayTotals(entries, segments, day, zone)
        ReportDay(
            date = day,
            feeds = t.feeds,
            sleepMs = t.sleepMs,
            bottleMl = t.bottleMl,
            pumpMl = t.pumpMl,
            diapers = t.diapersByKind.values.sum(),
        )
    }
    val rows = growth.filter { !it.deleted }
        .sortedWith(compareBy({ it.measuredAt }, { it.id }))
        .map {
            ReportGrowthRow(
                date = Instant.ofEpochMilli(it.measuredAt).atZone(zone).toLocalDate(),
                weightG = it.weightG,
                lengthMm = it.lengthMm,
                headMm = it.headMm,
            )
        }
    return ReportData(baby.name, baby.birthDate, today, range, days, rows)
}

/** What tapping "PDF report" does: the report is Pro only, so a free user is sent to the Pro sheet. */
enum class ReportAccess {
    OPEN_OPTIONS, OPEN_PRO;

    companion object {
        fun forEntitlement(isPro: Boolean): ReportAccess = if (isPro) OPEN_OPTIONS else OPEN_PRO
    }
}
