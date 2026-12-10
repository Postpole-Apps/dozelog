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
