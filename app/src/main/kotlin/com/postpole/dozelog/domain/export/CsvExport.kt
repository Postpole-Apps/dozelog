package com.postpole.dozelog.domain.export

import com.postpole.dozelog.data.db.BreastSegment
import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.data.db.LogEntry
import com.postpole.dozelog.data.db.Side
import com.postpole.dozelog.domain.format.formatClockTime
import com.postpole.dozelog.domain.totals.TimeRange
import com.postpole.dozelog.domain.totals.TotalsEngine
import com.postpole.dozelog.domain.units.UnitPrefs
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** The ranges the CSV export offers. [days] is null for everything ever logged. */
enum class ExportRange(val days: Int?) { D7(7), D30(30), ALL(null) }

/** The window of local days covered by [range] ending on [today], half-open, for filtering and queries. */
fun exportWindow(range: ExportRange, today: LocalDate, zone: ZoneId): TimeRange {
    val end = TotalsEngine.dayRange(today, zone).end
    val days = range.days ?: return TimeRange(Instant.ofEpochMilli(Long.MIN_VALUE), end)
    return TimeRange(TotalsEngine.dayRange(today.minusDays(days - 1L), zone).start, end)
}

/** How values are shown: device locale, 12/24 h setting, the user's preferred units. */
data class CsvFormat(val locale: Locale, val zone: ZoneId, val is24Hour: Boolean, val units: UnitPrefs)

val CSV_HEADER = listOf("date", "time", "baby", "type", "detail", "amount", "unit", "note")

/**
 * One row per non-deleted entry that starts inside [window], oldest first. [segments] are only read for
 * the sides of a breast feed; deleted ones are ignored.
 */
fun buildExportRows(
    babyName: String,
    entries: List<LogEntry>,
    segments: List<BreastSegment>,
    window: TimeRange,
    format: CsvFormat,
): List<List<String>> {
    val startMs = window.start.toEpochMilli()
    val endMs = window.end.toEpochMilli()
    val sidesByEntry = segments.filter { !it.deleted }.groupBy { it.entryId }
    val dateFmt = DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT).withLocale(format.locale)
    val number = NumberFormat.getNumberInstance(format.locale).apply {
        minimumFractionDigits = 0
        maximumFractionDigits = 2
        isGroupingUsed = false
    }
    return entries
        .filter { !it.deleted && it.startAt >= startMs && it.startAt < endMs }
        .sortedWith(compareBy({ it.startAt }, { it.id }))
        .map { e ->
            val start = Instant.ofEpochMilli(e.startAt)
            val cells = detailCells(e, sidesByEntry[e.id].orEmpty(), format, number)
            listOf(
                start.atZone(format.zone).toLocalDate().format(dateFmt),
                formatClockTime(start, format.zone, format.is24Hour, format.locale),
                babyName,
                typeLabel(e.type),
            ) + cells + listOf(e.note.orEmpty())
        }
}

/** detail, amount, unit */
private fun detailCells(e: LogEntry, segs: List<BreastSegment>, f: CsvFormat, number: NumberFormat): List<String> {
    fun volume(ml: Double?) = ml?.takeIf { it.isFinite() }?.let { number.format(f.units.volume.fromMl(it)) }.orEmpty()
    val volumeUnit = f.units.volume.symbol
    return when (e.type) {
        EntryType.BREAST -> {
            val sides = segs.sortedBy { it.startAt }.map { it.side }.distinct().joinToString(", ") { sideLabel(it) }
            listOf(sides) + minutes(e, number)
        }
        EntryType.BOTTLE -> listOf(e.bottleContent?.let(::label).orEmpty(), volume(e.amountMl), if (e.amountMl != null) volumeUnit else "")
        EntryType.PUMP -> {
            val total = if (e.pumpLeftMl == null && e.pumpRightMl == null) null else (e.pumpLeftMl ?: 0.0) + (e.pumpRightMl ?: 0.0)
            listOf(e.pumpMode?.let(::label).orEmpty(), volume(total), if (total != null) volumeUnit else "")
        }
        EntryType.SLEEP -> listOf(e.sleepPlace?.let(::label).orEmpty()) + minutes(e, number)
        EntryType.DIAPER -> listOf(e.diaperKind?.let(::label).orEmpty(), "", "")
        EntryType.SOLIDS -> listOf(
            e.solidsText.orEmpty(),
            e.solidsAmount?.takeIf { it.isFinite() }?.let { number.format(it) }.orEmpty(),
            e.solidsUnit.orEmpty(),
        )
        EntryType.NOTE -> listOf("", "", "")
    }
}

/** amount, unit for a timed entry: whole minutes, paused time removed; blank while the timer still runs. */
private fun minutes(e: LogEntry, number: NumberFormat): List<String> {
    val end = e.endAt ?: return listOf("", "")
    val ms = (end - e.startAt - e.pausedMs).coerceAtLeast(0)
    return listOf(number.format(ms / 60_000), "min")
}

private fun typeLabel(type: EntryType): String = label(type)

private fun sideLabel(side: Side): String = label(side)

private fun label(value: Enum<*>): String =
    value.name.lowercase(Locale.ROOT).replace('_', ' ').replaceFirstChar { it.titlecase(Locale.ROOT) }

/** RFC 4180 CSV for a spreadsheet. */
object CsvWriter {
    private const val NEWLINE = "\r\n"
    private val FORMULA_STARTS = charArrayOf('=', '+', '-', '@')

    /** Neutralises a value a spreadsheet would run as a formula by prefixing `'`. */
    fun guardFormula(value: String): String =
        if (value.isNotEmpty() && value[0] in FORMULA_STARTS) "'$value" else value

    fun cell(value: String): String {
        val safe = guardFormula(value)
        return if (safe.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) {
            "\"" + safe.replace("\"", "\"\"") + "\""
        } else {
            safe
        }
    }

    fun write(header: List<String>, rows: List<List<String>>): String =
        (listOf(header) + rows).joinToString(separator = "") { row -> row.joinToString(",") { cell(it) } + NEWLINE }

    /** Streams the CSV to [out] one row at a time, so the whole text is never held in memory. */
    fun writeTo(out: Appendable, header: List<String>, rows: Iterable<List<String>>) {
        writeRow(out, header)
        for (row in rows) writeRow(out, row)
    }

    private fun writeRow(out: Appendable, row: List<String>) {
        row.forEachIndexed { i, value ->
            if (i > 0) out.append(',')
            out.append(cell(value))
        }
        out.append(NEWLINE)
    }
}
