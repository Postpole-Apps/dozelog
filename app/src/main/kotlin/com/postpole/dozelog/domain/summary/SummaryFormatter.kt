package com.postpole.dozelog.domain.summary

import com.postpole.dozelog.data.db.DiaperKind
import com.postpole.dozelog.domain.format.formatClockTime
import com.postpole.dozelog.domain.format.formatDuration
import com.postpole.dozelog.domain.totals.DayTotals
import com.postpole.dozelog.domain.units.VolumeUnit
import com.postpole.dozelog.domain.units.formatVolume
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** One local day of a summary: the `TotalsEngine` totals plus the last feed and diaper of that day. */
data class SummaryDay(
    val date: LocalDate,
    val totals: DayTotals,
    val lastFeedAt: Instant? = null,
    val lastDiaperAt: Instant? = null,
) {
    val diapers: Int get() = totals.diapersByKind.values.sum()

    /** Nothing a summary shows was logged on this day. */
    val isEmpty: Boolean get() = totals.feeds == 0 && diapers == 0 && totals.sleepMs == 0L
}

/**
 * Plain text for the share sheet. Pure: no clock, no Android types. Ends with the app name only, no link.
 * The baby's name is used only when given, and goes into the text and nowhere else.
 */
object SummaryFormatter {
    /** Today's summary, or null when nothing is logged. */
    fun today(
        day: SummaryDay,
        babyName: String?,
        volume: VolumeUnit,
        is24Hour: Boolean,
        zone: ZoneId,
        appName: String,
        locale: Locale = Locale.getDefault(),
    ): String? {
        if (day.isEmpty) return null
        val t = day.totals
        val lines = buildList {
            add(header("Today, " + dateLabel(day.date, locale), babyName))
            add("Feeds: " + t.feeds + bottle(t, volume, locale, open = " (bottle ", close = ")"))
            add("Diapers: " + day.diapers + diaperKinds(t))
            add("Sleep: " + formatDuration(Duration.ofMillis(t.sleepMs)))
            day.lastFeedAt?.let { add("Last feed: " + formatClockTime(it, zone, is24Hour, locale)) }
            day.lastDiaperAt?.let { add("Last diaper: " + formatClockTime(it, zone, is24Hour, locale)) }
        }
        return lines.joinToString("\n") + "\n\n" + appName
    }

    /** One line per day, in the order given, or null when no day has anything logged. */
    fun week(
        days: List<SummaryDay>,
        babyName: String?,
        volume: VolumeUnit,
        appName: String,
        locale: Locale = Locale.getDefault(),
    ): String? {
        if (days.all { it.isEmpty }) return null
        val lines = buildList {
            add(header("Last " + days.size + " days", babyName))
            for (d in days) {
                val t = d.totals
                val parts = buildList {
                    add(t.feeds.toString() + if (t.feeds == 1) " feed" else " feeds")
                    bottle(t, volume, locale, open = "", close = "").takeIf { it.isNotEmpty() }?.let(::add)
                    add(d.diapers.toString() + if (d.diapers == 1) " diaper" else " diapers")
                    add("sleep " + formatDuration(Duration.ofMillis(t.sleepMs)))
                }
                add(dateLabel(d.date, locale) + ": " + parts.joinToString(", "))
            }
        }
        return lines.joinToString("\n") + "\n\n" + appName
    }

    private fun header(title: String, babyName: String?): String =
        if (babyName.isNullOrBlank()) title else "$babyName - $title"

    private fun dateLabel(date: LocalDate, locale: Locale): String =
        DateTimeFormatter.ofPattern("EEE d MMM", locale).format(date)

    private fun bottle(t: DayTotals, volume: VolumeUnit, locale: Locale, open: String, close: String): String =
        if (t.bottleMl > 0.0) open + formatVolume(t.bottleMl, volume, locale) + close else ""

    private fun diaperKinds(t: DayTotals): String {
        val parts = DiaperKind.entries.mapNotNull { kind ->
            t.diapersByKind[kind]?.takeIf { it > 0 }?.let { it.toString() + " " + kind.name.lowercase(Locale.ROOT) }
        }
        return if (parts.isEmpty()) "" else " (" + parts.joinToString(", ") + ")"
    }
}
