package com.postpole.dozelog.ads

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Duration

class ProPromptPolicyTest {
    private val policy = proPolicy()
    private val d23h = Duration.ofHours(23)

    private fun days(n: Long) = Duration.ofDays(n)

    // region sessions

    @Test fun session0And1_areNone_session2Shows_forACard() {
        val card = ProTrigger.GROWTH_LOGGED
        assertEquals(PromptDecision.NONE, policy.decide(card, openContext(sessionNumber = 0)))
        assertEquals(PromptDecision.NONE, policy.decide(card, openContext(sessionNumber = 1)))
        assertEquals(PromptDecision.SHOW, policy.decide(card, openContext(sessionNumber = 2)))
        assertEquals(PromptDecision.SHOW, policy.decide(card, openContext(sessionNumber = 3)))
    }

    @Test fun sheet_inSession2Defers_session3Shows() {
        val sheet = ProTrigger.ENTRIES_MILESTONE
        assertEquals(PromptDecision.NONE, policy.decide(sheet, openContext(sessionNumber = 1)))
        assertEquals(PromptDecision.DEFER, policy.decide(sheet, openContext(sessionNumber = 2)))
        assertEquals(PromptDecision.SHOW, policy.decide(sheet, openContext(sessionNumber = 3)))
        assertEquals(PromptDecision.SHOW, policy.decide(sheet, openContext(sessionNumber = 4)))
    }

    @Test fun sheet_onTheInstallDate_defers_fromDay1Shows() {
        val sheet = ProTrigger.ENTRIES_MILESTONE
        assertEquals(PromptDecision.DEFER, policy.decide(sheet, openContext(sessionNumber = 5, installDay = 0)))
        assertEquals(PromptDecision.SHOW, policy.decide(sheet, openContext(sessionNumber = 5, installDay = 1)))
        assertEquals(PromptDecision.SHOW, policy.decide(sheet, openContext(sessionNumber = 5, installDay = 2)))
    }

    @Test fun cardOnTheInstallDate_inSession2_shows() {
        // The install-day rule is for sheets only.
        assertEquals(
            PromptDecision.SHOW,
            policy.decide(ProTrigger.GROWTH_LOGGED, openContext(sessionNumber = 2, installDay = 0)),
        )
    }

    @Test fun secondBaby_waitsForALaterSessionThanTheOneItFiredIn() {
        val state = stateWith(pendingOf(ProTrigger.SECOND_BABY_ADDED, firedInSession = 4))
        val trigger = ProTrigger.SECOND_BABY_ADDED
        assertEquals(PromptDecision.DEFER, policy.decide(trigger, openContext(sessionNumber = 4), state))
        assertEquals(PromptDecision.SHOW, policy.decide(trigger, openContext(sessionNumber = 5), state))
    }

    @Test fun secondPromptInTheSameSession_isNone() {
        val ctx = openContext().copy(proPromptShownThisSession = true)
        ProTrigger.entries.forEach { assertEquals(it.key, PromptDecision.NONE, policy.decide(it, ctx)) }
    }

    // endregion

    // region caps

    @Test fun sheet_6d23hAfterTheLastSheet_isNone_at7dShows() {
        val sheet = ProTrigger.ENTRIES_MILESTONE
        val justUnder = stateWith(pendingOf(sheet), base = ProPromptState(lastSheetShown = NOON - days(6) - d23h))
        val exactly = stateWith(pendingOf(sheet), base = ProPromptState(lastSheetShown = NOON - days(7)))
        val over = stateWith(pendingOf(sheet), base = ProPromptState(lastSheetShown = NOON - days(7) - Duration.ofMinutes(1)))
        assertEquals(PromptDecision.NONE, policy.decide(sheet, state = justUnder))
        assertEquals(PromptDecision.SHOW, policy.decide(sheet, state = exactly))
        assertEquals(PromptDecision.SHOW, policy.decide(sheet, state = over))
    }

    @Test fun card_2d23hAfterTheLastCard_isNone_at3dShows() {
        val card = ProTrigger.GROWTH_LOGGED
        fun at(age: Duration) = stateWith(pendingOf(card), base = ProPromptState(lastCardShown = NOON - age))
        assertEquals(PromptDecision.NONE, policy.decide(card, state = at(days(2) + d23h)))
        assertEquals(PromptDecision.SHOW, policy.decide(card, state = at(days(3))))
        assertEquals(PromptDecision.SHOW, policy.decide(card, state = at(days(3) + Duration.ofMinutes(1))))
    }

    @Test fun aSheetDoesNotUseUpTheCardInterval_andViceVersa() {
        val card = ProTrigger.GROWTH_LOGGED
        val sheet = ProTrigger.ENTRIES_MILESTONE
        val sheetJustShown = ProPromptState(lastSheetShown = NOON - Duration.ofHours(1))
        val cardJustShown = ProPromptState(lastCardShown = NOON - Duration.ofHours(1))
        assertEquals(PromptDecision.SHOW, policy.decide(card, state = stateWith(pendingOf(card), base = sheetJustShown)))
        assertEquals(PromptDecision.SHOW, policy.decide(sheet, state = stateWith(pendingOf(sheet), base = cardJustShown)))
    }

    @Test fun dismissedCardTrigger_at13dIsNone_at14dShows() {
        val card = ProTrigger.GROWTH_LOGGED
        fun dismissedAgo(age: Duration) = stateWith(
            pendingOf(card),
            base = ProPromptState(
                lastCardShown = NOON - days(30),
                cardDismissals = mapOf(card to 1),
                cardLastDismissal = mapOf(card to NOON - age),
            ),
        )
        assertEquals(PromptDecision.NONE, policy.decide(card, state = dismissedAgo(days(13) + d23h)))
        assertEquals(PromptDecision.NONE, policy.decide(card, state = dismissedAgo(days(13))))
        assertEquals(PromptDecision.SHOW, policy.decide(card, state = dismissedAgo(days(14))))
    }

    @Test fun threeSheetDismissals_endAutomaticSheets_twoDoNot() {
        val sheet = ProTrigger.ENTRIES_MILESTONE
        fun withDismissals(n: Int) = stateWith(pendingOf(sheet), base = ProPromptState(sheetDismissals = n))
        assertEquals(PromptDecision.SHOW, policy.decide(sheet, state = withDismissals(2)))
        assertEquals(PromptDecision.NONE, policy.decide(sheet, state = withDismissals(3)))
        assertEquals(PromptDecision.NONE, policy.decide(sheet, state = withDismissals(4)))
    }

    @Test fun threeDismissalsOfOneCardTrigger_stopThatCard_otherCardsStillShow() {
        val growth = ProTrigger.GROWTH_LOGGED
        val trends = ProTrigger.TRENDS_WEEK_FULL
        val state = stateWith(
            pendingOf(growth),
            pendingOf(trends),
            base = ProPromptState(cardDismissals = mapOf(growth to 3, trends to 2)),
        )
        assertEquals(PromptDecision.NONE, policy.decide(growth, state = state))
        assertEquals(PromptDecision.SHOW, policy.decide(trends, state = state))
    }

    @Test fun cardDismissals_doNotCountTowardTheSheetTotal() {
        val sheet = ProTrigger.ENTRIES_MILESTONE
        val state = stateWith(
            pendingOf(sheet),
            base = ProPromptState(cardDismissals = ProTrigger.entries.associateWith { 3 }),
        )
        assertEquals(PromptDecision.SHOW, policy.decide(sheet, state = state))
    }

    @Test fun hardGate_47hAgoDefers_48hShows() {
        val card = ProTrigger.GROWTH_LOGGED
        fun gateAgo(age: Duration) = stateWith(pendingOf(card), base = ProPromptState(lastHardGate = NOON - age))
        assertEquals(PromptDecision.DEFER, policy.decide(card, state = gateAgo(Duration.ofHours(47))))
        assertEquals(PromptDecision.DEFER, policy.decide(card, state = gateAgo(Duration.ofHours(48).minusMinutes(1))))
        assertEquals(PromptDecision.SHOW, policy.decide(card, state = gateAgo(Duration.ofHours(48))))
    }

    // endregion

    // region who

    @Test fun removeAdsAndPro_getNothing_forEveryTrigger() {
        for (access in listOf(ProAccess.REMOVE_ADS, ProAccess.PRO)) {
            for (trigger in ProTrigger.entries) {
                val outcome = policy.evaluate(
                    hostScreen(trigger),
                    openContext().copy(access = access),
                    stateWith(pendingOf(trigger)),
                    ProPromptConfig.DEFAULTS,
                    NOON,
                )
                assertEquals("$access $trigger", ProPromptOutcome.NONE, outcome)
            }
        }
    }

    @Test fun killSwitchOff_isNone_forEveryTrigger() {
        val off = ProPromptConfig(enabled = false)
        ProTrigger.entries.forEach {
            assertEquals(it.key, PromptDecision.NONE, policy.decide(it, config = off))
        }
    }

    @Test fun killSwitchOff_keepsPendingItems_evenWhenOld() {
        // Nothing is dropped while the switch is off: the outcome is NONE, not DROP.
        val old = stateWith(pendingOf(ProTrigger.GROWTH_LOGGED, firedAt = NOON - days(30)))
        val outcome = policy.evaluate(PromptScreen.GROWTH, openContext(), old, ProPromptConfig(enabled = false), NOON)
        assertEquals(PromptDecision.NONE, outcome.decision)
    }

    // endregion

    // region selection

    @Test fun nothingPending_isNone_andOtherScreensPromptsAreIgnored() {
        assertEquals(
            ProPromptOutcome.NONE,
            policy.evaluate(PromptScreen.TODAY, openContext(), ProPromptState(), ProPromptConfig.DEFAULTS, NOON),
        )
        val onGrowth = stateWith(pendingOf(ProTrigger.GROWTH_LOGGED))
        assertEquals(
            ProPromptOutcome.NONE,
            policy.evaluate(PromptScreen.TODAY, openContext(), onGrowth, ProPromptConfig.DEFAULTS, NOON),
        )
    }

    @Test fun aSheetBeatsACard() {
        val state = stateWith(
            pendingOf(ProTrigger.SECOND_BABY_ADDED, firedAt = NOON - Duration.ofDays(2)),
            pendingOf(ProTrigger.ENTRIES_MILESTONE),
        )
        val outcome = policy.evaluate(PromptScreen.TODAY, openContext(), state, ProPromptConfig.DEFAULTS, NOON)
        assertEquals(ProPromptOutcome(PromptDecision.SHOW, ProTrigger.ENTRIES_MILESTONE, PromptSurface.SHEET), outcome)
    }

    @Test fun amongCards_theOldestPendingWins() {
        val state = stateWith(
            pendingOf(ProTrigger.SECOND_BABY_ADDED, firedAt = NOON - Duration.ofHours(2)),
            pendingOf(ProTrigger.GROWTH_LOGGED, firedAt = NOON - Duration.ofHours(5), screen = PromptScreen.TODAY),
        )
        val outcome = policy.evaluate(PromptScreen.TODAY, openContext(), state, ProPromptConfig.DEFAULTS, NOON)
        assertEquals(ProPromptOutcome(PromptDecision.SHOW, ProTrigger.GROWTH_LOGGED, PromptSurface.CARD), outcome)
    }

    @Test fun aBlockedSheet_doesNotStopAnEligibleCard() {
        val state = stateWith(
            pendingOf(ProTrigger.ENTRIES_MILESTONE),
            pendingOf(ProTrigger.SECOND_BABY_ADDED),
            base = ProPromptState(lastSheetShown = NOON - Duration.ofDays(1)),
        )
        val outcome = policy.evaluate(PromptScreen.TODAY, openContext(), state, ProPromptConfig.DEFAULTS, NOON)
        assertEquals(ProPromptOutcome(PromptDecision.SHOW, ProTrigger.SECOND_BABY_ADDED, PromptSurface.CARD), outcome)
    }

    @Test fun guards_eachDeferTheirOwnReason() {
        val card = ProTrigger.GROWTH_LOGGED
        val base = openContext()
        assertEquals(PromptDecision.DEFER, policy.decide(card, base.copy(keyboardOpen = true)))
        assertEquals(PromptDecision.DEFER, policy.decide(card, base.copy(undoSnackbarVisible = true)))
        assertEquals(PromptDecision.DEFER, policy.decide(card, base.copy(anyTimerRunning = true)))
        assertEquals(PromptDecision.DEFER, policy.decide(card, base.copy(interstitialShownThisSession = true)))
        assertEquals(PromptDecision.SHOW, policy.decide(card, base))
    }

    @Test fun lockedCardVisible_onlyHidesTheTrendsWeekFullCard() {
        val locked = openContext().copy(hardGateLockedCardVisible = true)
        assertEquals(PromptDecision.DEFER, policy.decide(ProTrigger.TRENDS_WEEK_FULL, locked))
        assertEquals(PromptDecision.SHOW, policy.decide(ProTrigger.GROWTH_LOGGED, locked))
    }

    // endregion
}
