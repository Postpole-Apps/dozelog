package com.postpole.dozelog.domain.reminder

/** When the optional feed reminder fires. Pure: no clock, no Android. */
object FeedReminderPolicy {
    const val FREE_INTERVAL_MIN = 180

    /** The intervals Pro can choose from, in minutes: 1.5, 2, 2.5, 3, 3.5 and 4 hours. */
    val PRO_INTERVALS_MIN: List<Int> = listOf(90, 120, 150, 180, 210, 240)

    /** Free is always 3 hours. Pro uses its choice, or 3 hours if none (or an unknown one) is stored. */
    fun intervalMinutes(isPro: Boolean, chosenMin: Int?): Int =
        if (isPro && chosenMin != null && chosenMin in PRO_INTERVALS_MIN) chosenMin else FREE_INTERVAL_MIN

    /**
     * When to remind for one baby, or null for no reminder: it is off, there is no feed, or the moment has
     * already passed. [lastFeedAt] is the latest logged feed's time, so a new feed moves the reminder and
     * deleting the latest one moves it back to the feed before (or removes it).
     */
    fun nextTriggerAt(enabled: Boolean, lastFeedAt: Long?, intervalMin: Int, now: Long): Long? {
        if (!enabled || lastFeedAt == null) return null
        val at = lastFeedAt + intervalMin * 60_000L
        return at.takeIf { it > now }
    }

    /** A fired alarm posts only if the setting is on, notifications are allowed and its baby still exists, unarchived. */
    fun shouldNotify(enabled: Boolean, permitted: Boolean, babyActive: Boolean): Boolean =
        enabled && permitted && babyActive

    /** The reminder time for every baby that should have one (babies without one are absent). */
    fun plan(
        enabled: Boolean,
        isPro: Boolean,
        chosenMin: Int?,
        lastFeedByBaby: Map<String, Long?>,
        now: Long,
    ): Map<String, Long> {
        val interval = intervalMinutes(isPro, chosenMin)
        val out = LinkedHashMap<String, Long>()
        for ((babyId, last) in lastFeedByBaby) {
            nextTriggerAt(enabled, last, interval, now)?.let { out[babyId] = it }
        }
        return out
    }
}
