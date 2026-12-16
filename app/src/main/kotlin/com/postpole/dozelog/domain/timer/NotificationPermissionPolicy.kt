package com.postpole.dozelog.domain.timer

/** When to ask for the notification permission and when to show the "notifications are off" card. */
object NotificationPermissionPolicy {
    const val DENIED_CARD_SNOOZE_MS = 30L * 24 * 60 * 60 * 1000

    /** After this many refusals we stop asking; the person can still turn notifications on from system settings. */
    const val MAX_DENIALS = 2
    private const val TIRAMISU = 33

    /**
     * Ask in context only: when a timer has just started, or when the feed reminder is turned on. Never at launch.
     * Needs Android 13+ (below that there is no runtime permission), a permission that isn't granted yet, and fewer
     * than [MAX_DENIALS] refusals so far.
     */
    fun shouldRequest(sdkInt: Int, denialCount: Int, granted: Boolean): Boolean =
        sdkInt >= TIRAMISU && !granted && denialCount < MAX_DENIALS

    /** The card shows while notifications are off, unless it was dismissed less than 30 days ago. */
    fun shouldShowDeniedCard(notificationsEnabled: Boolean, dismissedAt: Long?, now: Long): Boolean =
        !notificationsEnabled && (dismissedAt == null || now - dismissedAt >= DENIED_CARD_SNOOZE_MS || now < dismissedAt)
}
