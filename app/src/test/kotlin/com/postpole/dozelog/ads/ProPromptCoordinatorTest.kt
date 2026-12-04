package com.postpole.dozelog.ads

import com.postpole.dozelog.billing.Entitlements
import com.postpole.dozelog.data.DAY
import com.postpole.dozelog.data.MIN
import com.postpole.dozelog.telemetry.MethodParam
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ProPromptCoordinatorTest {
    private val milestone = ActivePrompt(ProTrigger.ENTRIES_MILESTONE, PromptScreen.TODAY)

    // region entries_milestone

    @Test fun milestone_atThresholdMinus1_doesNotFire_atThresholdItFires() = runTest {
        val h = ProPromptHarness(this)
        h.start()
        h.reachEligibility()
        val today = h.watch(PromptScreen.TODAY)

        h.facts.count.value = 49
        h.coordinator.onEntrySaved()
        h.settle()
        assertNull(today.value)
        assertTrue(h.state().pending.isEmpty())

        h.facts.count.value = 50
        h.coordinator.onEntrySaved()
        h.settle()
        assertEquals(milestone, today.value)
    }

    @Test fun milestone_atThresholdPlus1_alsoFires() = runTest {
        val h = ProPromptHarness(this)
        h.start()
        h.reachEligibility()
        val today = h.watch(PromptScreen.TODAY)
        h.facts.count.value = 51
        h.coordinator.onEntrySaved()
        h.settle()
        assertEquals(milestone, today.value)
    }

    @Test fun milestone_followsTheRcThreshold() = runTest {
        val h = ProPromptHarness(this)
        h.config.value = ProPromptConfig(entriesThreshold = 30)
        h.start()
        h.reachEligibility()
        val today = h.watch(PromptScreen.TODAY)
        h.facts.count.value = 30
        h.coordinator.onEntrySaved()
        h.settle()
        assertEquals(milestone, today.value)
    }

    @Test fun milestone_thenUndo_isNotShown_andStaysUnfired() = runTest {
        val h = ProPromptHarness(this)
        h.start()
        h.reachEligibility()
        val today = h.watch(PromptScreen.TODAY)
        // The Undo snackbar is up after the save that reached 50.
        h.signals.value = ScreenSignals(undoSnackbarVisible = true)
        h.facts.count.value = 50
        h.coordinator.onEntrySaved()
        h.settle()
        assertEquals(1, h.state().pending.size)
        assertNull(today.value)

        // Undo: the count drops below the threshold before the snackbar goes.
        h.facts.count.value = 49
        h.settle()
        h.signals.value = ScreenSignals()
        h.settle()

        assertNull(today.value)
        assertTrue(h.state().pending.isEmpty())
        assertFalse(h.state().entriesMilestoneDone)
        assertFalse(h.eventNames().contains("pro_prompt_shown"))

        // It was never used up: reaching 50 again fires it.
        h.facts.count.value = 50
        h.coordinator.onEntrySaved()
        h.settle()
        assertEquals(milestone, today.value)
    }

    @Test fun milestone_waitsWhileTheUndoSnackbarIsVisible() = runTest {
        val h = ProPromptHarness(this)
        h.start()
        h.reachEligibility()
        val today = h.watch(PromptScreen.TODAY)
        h.signals.value = ScreenSignals(undoSnackbarVisible = true)
        h.facts.count.value = 50
        h.coordinator.onEntrySaved()
        h.settle()
        assertNull(today.value)

        h.signals.value = ScreenSignals(undoSnackbarVisible = false)
        h.settle()
        assertEquals(milestone, today.value)
    }

    @Test fun milestone_waitsWhileTheKeyboardIsOpen() = runTest {
        val h = ProPromptHarness(this)
        h.start()
        h.reachEligibility()
        val today = h.watch(PromptScreen.TODAY)
        h.signals.value = ScreenSignals(keyboardOpen = true)
        h.facts.count.value = 50
        h.coordinator.onEntrySaved()
        h.settle()
        assertNull(today.value)
        h.signals.value = ScreenSignals()
        h.settle()
        assertEquals(milestone, today.value)
    }

    @Test fun milestone_isOnceEver_afterItWasShown() = runTest {
        val h = ProPromptHarness(this)
        h.start()
        h.reachEligibility()
        val today = h.watch(PromptScreen.TODAY)
        h.facts.count.value = 50
        h.coordinator.onEntrySaved()
        h.settle()
        h.coordinator.onShown(milestone)
        h.coordinator.onDismissed(milestone, MethodParam.NOT_NOW)
        h.settle()
        assertNull(today.value)

        // Long after every interval, with plenty more entries: it does not fire again.
        h.clock.nowMs += 30 * DAY
        h.nextSession()
        h.facts.count.value = 80
        h.coordinator.onEntrySaved()
        h.settle()
        assertNull(today.value)
        assertTrue(h.state().entriesMilestoneDone)
        assertTrue(h.state().pending.isEmpty())
    }

    @Test fun milestone_savedAt2105_isPending_andShownAtTheNextRestPointAfter0700() = runTest {
        val h = ProPromptHarness(this)
        h.start()
        h.reachEligibility()
        val today = h.watch(PromptScreen.TODAY)
        // T0 is 08:00 UTC: move to 21:05 the same day.
        h.clock.nowMs += 13 * 60 * MIN + 5 * MIN
        h.facts.count.value = 50
        h.coordinator.onEntrySaved()
        h.settle()
        assertNull(today.value)
        assertEquals(1, h.state().pending.size)

        // Next morning, a later save: the next rest point.
        h.clock.nowMs += 10 * 60 * MIN
        h.coordinator.onEntrySaved()
        h.settle()
        assertEquals(milestone, today.value)
    }

    @Test fun milestone_whileATimerRuns_isDeferredUntilItStopsAndTheNextRestPoint() = runTest {
        val h = ProPromptHarness(this)
        h.start()
        h.reachEligibility()
        val today = h.watch(PromptScreen.TODAY)
        h.running.value = true
        h.facts.count.value = 50
        h.coordinator.onEntrySaved()
        h.settle()
        assertNull(today.value)
        h.running.value = false
        h.settle()
        // The save's rest point is still open, so stopping the timer there releases it.
        assertEquals(milestone, today.value)
    }

    @Test fun pending_isDroppedAfterSevenDays_withNoEvent() = runTest {
        val h = ProPromptHarness(this)
        h.start()
        h.reachEligibility()
        val today = h.watch(PromptScreen.TODAY)
        h.running.value = true
        h.facts.count.value = 50
        h.coordinator.onEntrySaved()
        h.settle()
        assertEquals(1, h.state().pending.size)

        // 7 days + 1 minute later the next evaluation (any input change) drops it, silently.
        h.clock.nowMs += 7 * DAY + MIN
        h.facts.count.value = 51
        h.settle()
        assertTrue(h.state().pending.isEmpty())
        assertTrue(h.sink.events.isEmpty())
        assertNull(today.value)
        assertFalse(h.state().entriesMilestoneDone)
    }

    @Test fun pending_justInsideSevenDays_isKept() = runTest {
        val h = ProPromptHarness(this)
        h.start()
        h.reachEligibility()
        h.watch(PromptScreen.TODAY)
        h.running.value = true
        h.facts.count.value = 50
        h.coordinator.onEntrySaved()
        h.settle()
        h.clock.nowMs += 7 * DAY
        h.facts.count.value = 51
        h.settle()
        assertEquals(1, h.state().pending.size)
    }

    // endregion

    // region second_baby_added

    @Test fun secondBaby_doesNotShowInTheFiringSession_showsInTheNext() = runTest {
        val h = ProPromptHarness(this)
        h.start()
        h.reachEligibility() // session 3
        val today = h.watch(PromptScreen.TODAY)
        h.coordinator.onBabyCountChanged(old = 1, new = 2)
        h.settle()
        assertNull(today.value)
        h.coordinator.onEntrySaved()
        h.settle()
        assertNull(today.value)
        assertEquals(1, h.state().pending.size)

        h.nextSession() // session 4
        h.coordinator.onEntrySaved()
        h.settle()
        assertEquals(ActivePrompt(ProTrigger.SECOND_BABY_ADDED, PromptScreen.TODAY), today.value)
    }

    @Test fun secondBaby_firesOnlyOnTheStepFrom1To2() = runTest {
        val h = ProPromptHarness(this)
        h.start()
        h.reachEligibility()
        listOf(0 to 1, 2 to 3, 2 to 1, 3 to 2, 1 to 1).forEach { (old, new) ->
            h.coordinator.onBabyCountChanged(old, new)
        }
        h.settle()
        assertTrue(h.state().pending.isEmpty())
        h.coordinator.onBabyCountChanged(1, 2)
        h.settle()
        assertEquals(listOf(ProTrigger.SECOND_BABY_ADDED), h.state().pending.map { it.trigger })
    }

    // endregion

    // region growth_logged

    @Test fun growth_with13Days_doesNotFire_with14Fires() = runTest {
        val h = ProPromptHarness(this)
        h.start()
        h.reachEligibility()
        val today = h.watch(PromptScreen.TODAY)
        h.facts.days = 13
        h.coordinator.onGrowthSaved(PromptScreen.TODAY)
        h.settle()
        assertNull(today.value)
        assertTrue(h.state().pending.isEmpty())

        h.facts.days = 14
        h.coordinator.onGrowthSaved(PromptScreen.TODAY)
        h.settle()
        assertEquals(ActivePrompt(ProTrigger.GROWTH_LOGGED, PromptScreen.TODAY), today.value)
    }

    @Test fun growth_followsTheRcMinimum() = runTest {
        val h = ProPromptHarness(this)
        h.config.value = ProPromptConfig(growthMinDays = 20)
        h.start()
        h.reachEligibility()
        val today = h.watch(PromptScreen.TODAY)
        h.facts.days = 19
        h.coordinator.onGrowthSaved(PromptScreen.TODAY)
        h.settle()
        assertNull(today.value)
        h.facts.days = 20
        h.coordinator.onGrowthSaved(PromptScreen.TODAY)
        h.settle()
        assertEquals(ActivePrompt(ProTrigger.GROWTH_LOGGED, PromptScreen.TODAY), today.value)
    }

    @Test fun growth_showsOnTheScreenTheSaveReturnedTo() = runTest {
        val h = ProPromptHarness(this)
        h.start()
        h.reachEligibility()
        val today = h.watch(PromptScreen.TODAY)
        val growth = h.watch(PromptScreen.GROWTH)
        h.facts.days = 20
        h.coordinator.onGrowthSaved(PromptScreen.GROWTH)
        h.settle()
        assertNull(today.value)
        assertEquals(ActivePrompt(ProTrigger.GROWTH_LOGGED, PromptScreen.GROWTH), growth.value)
    }

    // endregion

    // region trends_week_full

    @Test fun trendsWeekFull_needs7DaysOfEntries() = runTest {
        val h = ProPromptHarness(this)
        h.start()
        h.reachEligibility()
        val trends = h.watch(PromptScreen.TRENDS)
        h.facts.days = 6
        h.coordinator.onTrendsOpened()
        h.settle()
        assertNull(trends.value)
        h.facts.days = 7
        h.coordinator.onTrendsOpened()
        h.settle()
        assertEquals(ActivePrompt(ProTrigger.TRENDS_WEEK_FULL, PromptScreen.TRENDS), trends.value)
    }

    @Test fun trendsWeekFull_hidesWhileTheLockedCardIsVisible() = runTest {
        val h = ProPromptHarness(this)
        h.start()
        h.reachEligibility()
        val trends = h.watch(PromptScreen.TRENDS)
        h.facts.days = 9
        h.signals.value = ScreenSignals(hardGateLockedCardVisible = true)
        h.coordinator.onTrendsOpened()
        h.settle()
        assertNull(trends.value)

        h.signals.value = ScreenSignals(hardGateLockedCardVisible = false)
        h.settle()
        assertEquals(ActivePrompt(ProTrigger.TRENDS_WEEK_FULL, PromptScreen.TRENDS), trends.value)
    }

    // endregion

    // region rest points

    @Test fun coldStart_showsNothing_evenWithAPendingPrompt() = runTest {
        val h = ProPromptHarness(this)
        h.start()
        h.reachEligibility()
        h.store.update { it.copy(pending = listOf(pendingOf(ProTrigger.ENTRIES_MILESTONE, firedAt = h.clock.instant()))) }
        h.facts.count.value = 60

        // A process restart: a new coordinator over the same store has no rest point.
        val restarted = h.newCoordinator()
        val today = h.watch(PromptScreen.TODAY, restarted)
        assertNull(today.value)
    }

    @Test fun openingToday_withoutASave_showsNothing() = runTest {
        val h = ProPromptHarness(this)
        h.start()
        h.reachEligibility()
        h.facts.count.value = 60
        h.store.update { it.copy(pending = listOf(pendingOf(ProTrigger.ENTRIES_MILESTONE, firedAt = h.clock.instant()))) }
        val today = h.watch(PromptScreen.TODAY)
        h.settle()
        assertNull(today.value)
        assertEquals(1, h.state().pending.size)
    }

    @Test fun returningAfterASave_withTheThresholdReached_shows() = runTest {
        val h = ProPromptHarness(this)
        h.start()
        h.reachEligibility()
        h.facts.count.value = 50
        h.coordinator.onEntrySaved()
        h.settle()
        // The user was on a form: Today starts collecting only now that it is back.
        val today = h.watch(PromptScreen.TODAY)
        assertEquals(milestone, today.value)
    }

    @Test fun theRestPointCloses_after5Minutes() = runTest {
        val h = ProPromptHarness(this)
        h.start()
        h.reachEligibility()
        h.facts.count.value = 50
        h.coordinator.onEntrySaved()
        h.clock.nowMs += ProPromptCoordinator.REST_POINT_WINDOW.toMillis() + 1
        val today = h.watch(PromptScreen.TODAY)
        assertNull(today.value)
        assertEquals(1, h.state().pending.size)
    }

    @Test fun session1_showsNothing() = runTest {
        val h = ProPromptHarness(this)
        h.start()
        val today = h.watch(PromptScreen.TODAY)
        h.facts.count.value = 50
        h.coordinator.onEntrySaved()
        h.settle()
        assertNull(today.value)
    }

    // endregion

    // region caps and state

    @Test fun onlyOnePromptPerSession() = runTest {
        val h = ProPromptHarness(this)
        h.start()
        h.reachEligibility()
        val today = h.watch(PromptScreen.TODAY)
        h.facts.count.value = 50
        h.coordinator.onEntrySaved()
        h.settle()
        h.coordinator.onShown(milestone)
        h.coordinator.onDismissed(milestone, MethodParam.CLOSE)
        h.settle()

        h.coordinator.onBabyCountChanged(1, 2)
        h.facts.days = 30
        h.coordinator.onGrowthSaved(PromptScreen.TODAY)
        h.settle()
        assertNull(today.value)
        assertEquals(2, h.state().pending.size)
    }

    @Test fun shown_recordsTheSurfaceTimestampAndClearsPending() = runTest {
        val h = ProPromptHarness(this)
        h.start()
        h.reachEligibility()
        h.facts.count.value = 50
        h.coordinator.onEntrySaved()
        h.settle()
        h.coordinator.onShown(milestone)
        h.settle()
        val s = h.state()
        assertEquals(h.clock.instant(), s.lastSheetShown)
        assertNull(s.lastCardShown)
        assertTrue(s.pending.isEmpty())
        assertTrue(s.entriesMilestoneDone)
        assertTrue(h.session.proPromptShownThisSession)
    }

    @Test fun anOpenPrompt_staysActiveAfterItsOwnShownRecordIsWritten() = runTest {
        val h = ProPromptHarness(this)
        h.start()
        h.reachEligibility()
        val today = h.watch(PromptScreen.TODAY)
        h.facts.count.value = 50
        h.coordinator.onEntrySaved()
        h.settle()
        h.coordinator.onShown(milestone)
        h.settle()
        // The caps now say "no" (shown this session) but the visible sheet must not vanish.
        assertEquals(milestone, today.value)
        h.coordinator.onDismissed(milestone, MethodParam.SWIPE)
        h.settle()
        assertNull(today.value)
    }

    @Test fun sheetDismissals_accumulate_cardDismissalsDoNotCountTowardThem() = runTest {
        val h = ProPromptHarness(this)
        h.start()
        h.reachEligibility()
        val card = ActivePrompt(ProTrigger.GROWTH_LOGGED, PromptScreen.GROWTH)
        h.coordinator.onDismissed(milestone, MethodParam.CLOSE)
        h.coordinator.onDismissed(milestone, MethodParam.NOT_NOW)
        h.coordinator.onDismissed(card, MethodParam.NOT_NOW)
        h.settle()
        val s = h.state()
        assertEquals(2, s.sheetDismissals)
        assertEquals(mapOf(ProTrigger.GROWTH_LOGGED to 1), s.cardDismissals)
        assertEquals(h.clock.instant(), s.cardLastDismissal[ProTrigger.GROWTH_LOGGED])
    }

    @Test fun cta_startsTheCardWindow_withoutAddingADismissal() = runTest {
        val h = ProPromptHarness(this)
        h.start()
        h.reachEligibility()
        val card = ActivePrompt(ProTrigger.SECOND_BABY_ADDED, PromptScreen.TODAY)
        h.coordinator.onCta(card)
        h.settle()
        val s = h.state()
        assertTrue(s.cardDismissals.isEmpty())
        assertEquals(h.clock.instant(), s.cardLastDismissal[ProTrigger.SECOND_BABY_ADDED])
        assertEquals(0, s.sheetDismissals)
    }

    @Test fun cta_onASheet_addsNoDismissal() = runTest {
        val h = ProPromptHarness(this)
        h.start()
        h.reachEligibility()
        h.coordinator.onCta(milestone)
        h.settle()
        assertEquals(0, h.state().sheetDismissals)
    }

    @Test fun hardGate_isRecorded_andDefersAutomaticPromptsFor48h() = runTest {
        val h = ProPromptHarness(this)
        h.start()
        h.reachEligibility()
        val today = h.watch(PromptScreen.TODAY)
        h.coordinator.onHardGateShown()
        h.settle()
        assertEquals(h.clock.instant(), h.state().lastHardGate)

        h.facts.count.value = 50
        h.coordinator.onEntrySaved()
        h.settle()
        assertNull(today.value)

        h.clock.nowMs += 48 * 60 * MIN
        h.coordinator.onEntrySaved()
        h.settle()
        assertEquals(milestone, today.value)
    }

    @Test fun killSwitch_keepsPendingButShowsNothing_thenShowsWhenBackOn() = runTest {
        val h = ProPromptHarness(this)
        h.start()
        h.reachEligibility()
        val today = h.watch(PromptScreen.TODAY)
        h.config.value = ProPromptConfig(enabled = false)
        h.facts.count.value = 50
        h.coordinator.onEntrySaved()
        h.settle()
        assertNull(today.value)
        assertEquals(1, h.state().pending.size)

        h.config.value = ProPromptConfig(enabled = true)
        h.settle()
        assertEquals(milestone, today.value)
    }

    // endregion

    // region entitlements

    @Test fun buyingAnEntitlement_clearsEveryPendingPrompt() = runTest {
        val h = ProPromptHarness(this)
        h.start()
        h.reachEligibility()
        h.running.value = true
        h.facts.count.value = 50
        h.facts.days = 20
        h.coordinator.onEntrySaved()
        h.coordinator.onGrowthSaved(PromptScreen.TODAY)
        h.coordinator.onBabyCountChanged(1, 2)
        h.settle()
        assertEquals(3, h.state().pending.size)

        h.entitlements.value = Entitlements(ownsRemoveAds = true)
        h.settle()
        assertTrue(h.state().pending.isEmpty())
    }

    @Test fun removeAdsOwners_neverGetAPrompt_andNothingFires() = runTest {
        val h = ProPromptHarness(this)
        h.entitlements.value = Entitlements(ownsRemoveAds = true)
        h.start()
        h.reachEligibility()
        val today = h.watch(PromptScreen.TODAY)
        h.facts.count.value = 99
        h.facts.days = 99
        h.coordinator.onEntrySaved()
        h.coordinator.onGrowthSaved(PromptScreen.TODAY)
        h.coordinator.onBabyCountChanged(1, 2)
        h.coordinator.onTrendsOpened()
        h.settle()
        assertNull(today.value)
        assertTrue(h.state().pending.isEmpty())
    }

    @Test fun removeAdsBoughtWhileASheetIsOpen_closesIt_withOnlyADismissedCloseEvent() = runTest {
        val h = ProPromptHarness(this)
        h.start()
        h.reachEligibility()
        val today = h.watch(PromptScreen.TODAY)
        h.facts.count.value = 50
        h.coordinator.onEntrySaved()
        h.settle()
        h.coordinator.onShown(milestone)
        h.settle()
        assertEquals(milestone, today.value)
        val before = h.sink.events.size

        h.entitlements.value = Entitlements(ownsRemoveAds = true)
        h.settle()

        assertNull(today.value)
        val after = h.sink.events.drop(before)
        assertEquals(1, after.size)
        assertEquals("pro_prompt_dismissed", after.single().first)
        assertEquals(
            mapOf("trigger" to "entries_milestone", "surface" to "sheet", "method" to "close"),
            after.single().second,
        )
        assertTrue(h.state().pending.isEmpty())
        // A forced close is not a dismissal by the user.
        assertEquals(0, h.state().sheetDismissals)
    }

    // endregion
}
