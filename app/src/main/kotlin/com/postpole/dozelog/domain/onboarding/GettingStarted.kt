package com.postpole.dozelog.domain.onboarding

/** The steps of the Today "Getting started" card, in the order they are shown. The widget is last. */
enum class ChecklistStep { FIRST_FEED, SLEEP_TIMER, FEED_REMINDER, WIDGET }

/** Everything [GettingStarted.evaluate] needs. All of it is plain data, so the rules are testable on the JVM. */
data class ChecklistInputs(
    /** When the checklist window began (epoch ms), or null if it has not started. */
    val startedAtMs: Long?,
    val nowMs: Long,
    /** "Hide" was tapped. */
    val hidden: Boolean,
    val timerRunning: Boolean,
    /** Any non-deleted breast or bottle entry exists. */
    val feedLogged: Boolean,
    /** Any non-deleted sleep entry exists. */
    val sleepLogged: Boolean,
    val reminderOn: Boolean,
    /** A home-screen widget is placed. */
    val widgetPlaced: Boolean,
    val isPro: Boolean,
    /** Steps ticked on an earlier look; a step never un-ticks. */
    val storedDone: Set<ChecklistStep> = emptySet(),
)

data class StepStatus(val step: ChecklistStep, val done: Boolean)

/** The card as it is shown: every step with its state. */
data class Checklist(val steps: List<StepStatus>) {
    val doneCount: Int get() = steps.count { it.done }
}

object GettingStarted {
    const val WINDOW_DAYS = 7L
    private const val DAY_MS = 24L * 60 * 60 * 1000

    /** Steps that are done now, from real data and settings plus what was ticked before. */
    fun doneSteps(i: ChecklistInputs): Set<ChecklistStep> = buildSet {
        addAll(i.storedDone)
        if (i.feedLogged) add(ChecklistStep.FIRST_FEED)
        if (i.sleepLogged) add(ChecklistStep.SLEEP_TIMER)
        if (i.reminderOn) add(ChecklistStep.FEED_REMINDER)
        // The widget is a Pro feature: a placed widget only counts while it works.
        if (i.isPro && i.widgetPlaced) add(ChecklistStep.WIDGET)
    }

    /**
     * The card to show, or null when it must not show: before it started, hidden, after seven days, with a timer
     * running, or once every step is done.
     */
    fun evaluate(i: ChecklistInputs): Checklist? {
        val startedAt = i.startedAtMs ?: return null
        if (i.hidden || i.timerRunning) return null
        // A clock set back is day 0, never a negative day.
        val elapsed = (i.nowMs - startedAt).coerceAtLeast(0)
        if (elapsed >= WINDOW_DAYS * DAY_MS) return null
        val done = doneSteps(i)
        val checklist = Checklist(ChecklistStep.entries.map { StepStatus(it, it in done) })
        return checklist.takeUnless { it.doneCount == ChecklistStep.entries.size }
    }
}
