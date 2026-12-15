package com.postpole.dozelog.domain.format

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The clock time of [at] in [zone]: "23:52" in 24 h, "11:52 PM" in 12 h. The AM/PM marker is joined
 * with a plain space so the result does not depend on the JDK's locale data.
 */
fun formatClockTime(at: Instant, zone: ZoneId, is24Hour: Boolean, locale: Locale = Locale.getDefault()): String {
    val local = at.atZone(zone)
    return if (is24Hour) {
        DateTimeFormatter.ofPattern("HH:mm", locale).format(local)
    } else {
        DateTimeFormatter.ofPattern("h:mm", locale).format(local) + " " + DateTimeFormatter.ofPattern("a", locale).format(local)
    }
}

/** A minute of the day (0..1439, clamped) as a clock time, e.g. 390 is "06:30" or "6:30 AM". */
fun formatMinuteOfDay(minute: Int, is24Hour: Boolean, locale: Locale = Locale.getDefault()): String =
    formatClockTime(Instant.ofEpochSecond(minute.coerceIn(0, 1439) * 60L), java.time.ZoneOffset.UTC, is24Hour, locale)
