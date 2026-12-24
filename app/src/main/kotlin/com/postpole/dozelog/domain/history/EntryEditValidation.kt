package com.postpole.dozelog.domain.history

/** Why an edit of a finished sleep, breast or pump entry cannot be saved. */
enum class EntryEditError { START_IN_FUTURE, END_NOT_AFTER_START, TOO_LONG, NEGATIVE_AMOUNT }

/** The rules every edit of a finished timer entry follows. Pure: the caller passes the clock. */
object EntryEditValidation {
    const val MAX_DURATION_MS = 24L * 60 * 60 * 1000

    /**
     * Null when the edit may be saved. Checked in this order: no start in the future, end after start,
     * at most 24 hours long, pump amounts finite and not negative (zero is fine, null means "not set").
     */
    fun validate(
        startAt: Long,
        endAt: Long,
        nowMs: Long,
        pumpLeftMl: Double? = null,
        pumpRightMl: Double? = null,
    ): EntryEditError? = when {
        startAt > nowMs -> EntryEditError.START_IN_FUTURE
        endAt <= startAt -> EntryEditError.END_NOT_AFTER_START
        endAt - startAt > MAX_DURATION_MS -> EntryEditError.TOO_LONG
        !validAmount(pumpLeftMl) || !validAmount(pumpRightMl) -> EntryEditError.NEGATIVE_AMOUNT
        else -> null
    }

    private fun validAmount(ml: Double?): Boolean = ml == null || (ml.isFinite() && ml >= 0.0)
}
