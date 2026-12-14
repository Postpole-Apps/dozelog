package com.postpole.dozelog.domain.timer

/** When to ask for the notification permission and when to show the "notifications are off" card. */
object NotificationPermissionPolicy {
    const val DENIED_CARD_SNOOZE_MS = 30L * 24 * 60 * 60 * 1000
    private const val TIRAMISU = 33

    /**
     * Ask in context, when a timer has just started, once, on Android 13+ and only if it isn't granted yet.
     * Never at launch: this is called from the timer start path only.
     */
    fun shouldRequestOnTimerStart(sdkInt: Int, alreadyAsked: Boolean, granted: Boolean): Boolean =
        sdkInt >= TIRAMISU && !alreadyAsked && !granted

    /**
     * Turning the feed reminder on is an explicit action, so ask whenever the permission isn't granted yet,
     * on Android 13+. Below that there is no runtime permission to ask for.
     */
    fun shouldRequestForFeedReminder(sdkInt: Int, granted: Boolean): Boolean = sdkInt >= TIRAMISU && !granted

    /** The card shows while notifications are off, unless it was dismissed less than 30 days ago. */
    fun shouldShowDeniedCard(notificationsEnabled: Boolean, dismissedAt: Long?, now: Long): Boolean =
        !notificationsEnabled && (dismissedAt == null || now - dismissedAt >= DENIED_CARD_SNOOZE_MS || now < dismissedAt)
}
