package com.postpole.dozelog.domain.format

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The clock time of [at] in [zone], in the user's 24 h ("23:52") or 12 h ("11:52 PM") format. */
fun formatClockTime(at: Instant, zone: ZoneId, is24Hour: Boolean, locale: Locale = Locale.getDefault()): String {
    val pattern = if (is24Hour) "HH:mm" else "h:mm a"
    return DateTimeFormatter.ofPattern(pattern, locale).format(at.atZone(zone))
}
