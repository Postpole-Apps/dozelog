package com.postpole.dozelog.domain.onboarding

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GettingStartedTest {
    private val day = 24L * 60 * 60 * 1000
    private val start = 1_800_000_000_000L

    private fun inputs(
        daysIn: Double = 0.0,
        hidden: Boolean = false,
        timerRunning: Boolean = false,
        feed: Boolean = false,
        sleep: Boolean = false,
        reminder: Boolean = false,
        widget: Boolean = false,
        pro: Boolean = false,
        stored: Set<ChecklistStep> = emptySet(),
        startedAt: Long? = start,
    ) = ChecklistInputs(
        startedAtMs = startedAt, nowMs = start + (daysIn * day).toLong(), hidden = hidden, timerRunning = timerRunning,
        feedLogged = feed, sleepLogged = sleep, reminderOn = reminder, widgetPlaced = widget, isPro = pro,
        storedDone = stored,
    )

    private fun Checklist.done() = steps.filter { it.done }.map { it.step }

    @Test fun dayZeroShowsFourStepsNoneDoneWidgetLast() {
        val c = GettingStarted.evaluate(inputs())!!
        assertEquals(
            listOf(ChecklistStep.FIRST_FEED, ChecklistStep.SLEEP_TIMER, ChecklistStep.FEED_REMINDER, ChecklistStep.WIDGET),
            c.steps.map { it.step },
        )
        assertEquals(0, c.doneCount)
    }

    @Test fun daySixStillShows() {
        assertNotNull(GettingStarted.evaluate(inputs(daysIn = 6.9)))
    }

    @Test fun dayEightAndTheSevenDayMarkHideIt() {
        assertNull(GettingStarted.evaluate(inputs(daysIn = 7.0)))
        assertNull(GettingStarted.evaluate(inputs(daysIn = 8.0)))
    }

    @Test fun neverStartedShowsNothing() {
        assertNull(GettingStarted.evaluate(inputs(startedAt = null)))
    }

    @Test fun aClockSetBackIsDayZero() {
        assertNotNull(GettingStarted.evaluate(inputs(daysIn = -3.0)))
    }

    @Test fun stepsTickFromRealData() {
        val c = GettingStarted.evaluate(inputs(feed = true, reminder = true))!!
        assertEquals(listOf(ChecklistStep.FIRST_FEED, ChecklistStep.FEED_REMINDER), c.done())
        assertEquals(2, c.doneCount)
    }

    @Test fun allStepsDoneHidesTheCard() {
        assertNull(GettingStarted.evaluate(inputs(feed = true, sleep = true, reminder = true, widget = true, pro = true)))
    }

    @Test fun hiddenHidesTheCard() {
        assertNull(GettingStarted.evaluate(inputs(hidden = true)))
    }

    @Test fun aRunningTimerHidesTheCard() {
        assertNull(GettingStarted.evaluate(inputs(timerRunning = true)))
    }

    @Test fun existingUserAfterUpgradeWithDataStartsWithTheRightStepsTicked() {
        val c = GettingStarted.evaluate(inputs(feed = true, sleep = true))!!
        assertEquals(listOf(ChecklistStep.FIRST_FEED, ChecklistStep.SLEEP_TIMER), c.done())
    }

    @Test fun widgetStepNeedsProAndAPlacedWidget() {
        assertFalse(ChecklistStep.WIDGET in GettingStarted.doneSteps(inputs(widget = true, pro = false)))
        assertFalse(ChecklistStep.WIDGET in GettingStarted.doneSteps(inputs(widget = false, pro = true)))
        assertTrue(ChecklistStep.WIDGET in GettingStarted.doneSteps(inputs(widget = true, pro = true)))
    }

    @Test fun freeUserCanNeverFinishSoTheCardEndsAfterSevenDays() {
        val allElse = inputs(feed = true, sleep = true, reminder = true, widget = true, pro = false)
        assertEquals(3, GettingStarted.evaluate(allElse)!!.doneCount)
        assertNull(GettingStarted.evaluate(allElse.copy(nowMs = start + 8 * day)))
    }

    @Test fun aTickedStepStaysTickedWhenItsDataGoesAway() {
        val c = GettingStarted.evaluate(inputs(stored = setOf(ChecklistStep.FIRST_FEED)))!!
        assertEquals(listOf(ChecklistStep.FIRST_FEED), c.done())
    }
}
