package com.postpole.dozelog.domain.export

import com.postpole.dozelog.data.db.BottleContent
import com.postpole.dozelog.data.db.BreastSegment
import com.postpole.dozelog.data.db.DiaperKind
import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.data.db.LogEntry
import com.postpole.dozelog.data.db.PumpMode
import com.postpole.dozelog.data.db.Side
import com.postpole.dozelog.data.db.SleepPlace
import com.postpole.dozelog.domain.format.formatClockTime
import com.postpole.dozelog.domain.format.formatDuration
import com.postpole.dozelog.domain.totals.TimeRange
import com.postpole.dozelog.domain.totals.TotalsEngine
import com.postpole.dozelog.domain.units.VolumeUnit
import java.text.NumberFormat
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** The ranges an export can cover. [days] is null for everything ever logged. */
enum class ExportRange(val days: Int?) { D7(7), D30(30), ALL(null) }

/** The window of local days for [range] ending [today], or null for [ExportRange.ALL]. */
fun exportWindow(range: ExportRange, today: LocalDate, zone: ZoneId): TimeRange? {
    val days = range.days ?: return null
    val first = today.minusDays(days - 1L)
    return TimeRange(TotalsEngine.dayRange(first, zone).start, TotalsEngine.dayRange(today, zone).end)
}

/** Display text for the enum-valued columns; the app resolves these from string resources. */
class ExportLabels(
    val type: (EntryType) -> String,
    val bottle: (BottleContent) -> String,
    val side: (Side) -> String,
    val pumpMode: (PumpMode) -> String,
    val diaper: (DiaperKind) -> String,
    val sleepPlace: (SleepPlace) -> String,
)

/** How the user wants times, numbers and amounts shown. */
data class CsvFormat(
    val zone: ZoneId,
    val is24Hour: Boolean,
    val locale: Locale,
    val volume: VolumeUnit,
)

/** The CSV columns, in order. The header is fixed English so the file is the same for every locale. */
val CSV_HEADER = listOf("date", "time", "baby", "type", "detail", "amount", "unit", "note")

object CsvExport {
    private val BOM = 0xFEFF.toChar().toString()
    private const val EOL = "\r\n"
    private val FORMULA_STARTS = charArrayOf('=', '+', '-', '@', '\t', '\r')

    /**
     * One row per entry of [entries] that starts inside [window] (all of them when null), oldest first.
     * Soft-deleted entries are never included, whatever the caller passed.
     */
    fun rows(
        baby: String,
        entries: List<LogEntry>,
        segments: List<BreastSegment>,
        window: TimeRange?,
        format: CsvFormat,
        labels: ExportLabels,
    ): List<List<String>> {
        val from = window?.start?.toEpochMilli() ?: Long.MIN_VALUE
        val to = window?.end?.toEpochMilli() ?: Long.MAX_VALUE
        val segmentsByEntry = segments.filter { !it.deleted }.groupBy { it.entryId }
        val date = DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT).withLocale(format.locale)
        val numbers = NumberFormat.getNumberInstance(format.locale).apply {
            minimumFractionDigits = 0
            maximumFractionDigits = 2
            isGroupingUsed = false
        }
        return entries
            .filter { !it.deleted && it.startAt >= from && it.startAt < to }
            .sortedWith(compareBy({ it.startAt }, { it.id }))
            .map { e ->
                val start = Instant.ofEpochMilli(e.startAt)
                val (amount, unit) = amountAndUnit(e, format, numbers)
                listOf(
                    start.atZone(format.zone).toLocalDate().format(date),
                    formatClockTime(start, format.zone, format.is24Hour, format.locale),
                    baby,
                    labels.type(e.type),
                    detail(e, segmentsByEntry[e.id].orEmpty(), labels),
                    amount,
                    unit,
                    e.note.orEmpty(),
                )
            }
    }

    private fun detail(e: LogEntry, segments: List<BreastSegment>, labels: ExportLabels): String = when (e.type) {
        EntryType.BREAST -> segments.sortedWith(compareBy({ it.startAt }, { it.id })).joinToString("; ") { s ->
            val end = s.endAt
            if (end == null) labels.side(s.side) else "${labels.side(s.side)} ${duration(s.startAt, end, 0)}"
        }
        EntryType.BOTTLE -> e.bottleContent?.let(labels.bottle).orEmpty()
        EntryType.PUMP -> listOfNotNull(e.pumpMode?.let(labels.pumpMode), durationOf(e)).joinToString("; ")
        EntryType.SLEEP -> listOfNotNull(e.sleepPlace?.let(labels.sleepPlace), durationOf(e)).joinToString("; ")
        EntryType.DIAPER -> e.diaperKind?.let(labels.diaper).orEmpty()
        EntryType.SOLIDS -> e.solidsText.orEmpty()
        EntryType.NOTE -> ""
    }

    private fun durationOf(e: LogEntry): String? = e.endAt?.let { duration(e.startAt, it, e.pausedMs) }

    private fun duration(start: Long, end: Long, pausedMs: Long): String =
        formatDuration(Duration.ofMillis((end - start - pausedMs).coerceAtLeast(0L)))

    private fun amountAndUnit(e: LogEntry, format: CsvFormat, numbers: NumberFormat): Pair<String, String> {
        fun volume(ml: Double?): Pair<String, String> =
            if (ml == null || !ml.isFinite() || ml <= 0.0) {
                "" to ""
            } else {
                numbers.format(format.volume.fromMl(ml)) to format.volume.symbol
            }
        return when (e.type) {
            EntryType.BOTTLE -> volume(e.amountMl)
            EntryType.PUMP -> volume(TotalsEngine.pumpVolumeMl(e))
            EntryType.SOLIDS -> {
                val amount = e.solidsAmount?.takeIf { it.isFinite() }
                if (amount == null) "" to "" else numbers.format(amount) to e.solidsUnit.orEmpty()
            }
            else -> "" to ""
        }
    }

    /**
     * Neutralises a spreadsheet formula: a value starting with `=`, `+`, `-` or `@` (or a tab or carriage
     * return, which some spreadsheets also treat as a formula start) gets a leading `'`.
     */
    fun safe(value: String): String =
        if (value.isNotEmpty() && value[0] in FORMULA_STARTS) "'$value" else value

    /** RFC 4180 quoting: a field with a comma, quote or line break is wrapped in quotes, quotes doubled. */
    fun quote(field: String): String =
        if (field.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) {
            "\"" + field.replace("\"", "\"\"") + "\""
        } else {
            field
        }

    /** Writes the header and [rows] as text with a BOM (so spreadsheets read accents) and CRLF line ends. */
    fun write(rows: List<List<String>>, out: Appendable) {
        out.append(BOM)
        (listOf(CSV_HEADER) + rows).forEach { row ->
            out.append(row.joinToString(",") { quote(safe(it)) }).append(EOL)
        }
    }
}
