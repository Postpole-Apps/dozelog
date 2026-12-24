package com.postpole.dozelog.domain.backup

import java.time.LocalDate
import java.time.format.DateTimeParseException

/** File naming and trimming for the weekly automatic backup. Pure: no I/O. */
object AutoBackupRetention {
    /** How many automatic files stay in the folder. */
    const val KEEP = 4

    private val NAME = Regex("""^dozelog-backup-(\d{4}-\d{2}-\d{2})\.json$""")

    /** `dozelog-backup-YYYY-MM-DD.json`. The same day always gives the same name, so a repeat run overwrites. */
    fun fileName(date: LocalDate): String = "dozelog-backup-$date.json"

    /** True only for an exact automatic-backup name with a real calendar date. */
    fun isAutoBackupName(name: String): Boolean {
        val match = NAME.matchEntire(name) ?: return false
        return try {
            LocalDate.parse(match.groupValues[1])
            true
        } catch (_: DateTimeParseException) {
            false
        }
    }

    /**
     * Names to remove so that only the newest [keep] automatic files stay. Names that do not match the pattern
     * exactly are never returned. Duplicates are counted once.
     */
    fun toDelete(names: Collection<String>, keep: Int = KEEP): List<String> =
        names.filter(::isAutoBackupName).distinct().sortedDescending().drop(keep.coerceAtLeast(0))
}
