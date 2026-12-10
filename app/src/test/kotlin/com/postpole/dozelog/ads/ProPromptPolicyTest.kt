package com.postpole.dozelog.ads

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Duration

class ProPromptPolicyTest {
    private val policy = promptPolicyAt()
    private val sheet = ProTrigger.ENTRIES_MILESTONE
    private val card = ProTrigger.GROWTH_LOGGED

    private fun decision(
        trigger: ProTrigger,
        ctx: PromptContext = openCtx(),
        state: ProPromptState = stateOf(pendingOf(trigger)),
        config: ProPromptConfig = ProPromptConfig.DEFAULTS,
    ) = policy.evaluateAt(trigger, ctx, state, config).decision

    private fun ago(d: Long = 0, h: Long = 0) = PROMPT_NOW.minus(Duration.ofDays(d).plusHours(h))

    private fun today(state: ProPromptState) =
        policy.evaluate(PromptScreen.TODAY, openCtx(), state, ProPromptConfig.DEFAULTS, PROMPT_NOW)

    @Test fun sessionOne_isNone() {
        assertEquals(PromptDecision.NONE, decision(card, openCtx(sessionNumber = 1)))
        assertEquals(PromptDecision.NONE, decision(sheet, openCtx(sessionNumber = 1)))
    }

    @Test fun cardInSessionTwo_shows() {
        assertEquals(PromptDecision.SHOW, decision(card, openCtx(sessionNumber = 2)))
    }

    @Test fun sheetInSessionTwo_defers_andSessionThreeShows() {
        assertEquals(PromptDecision.DEFER, decision(sheet, openCtx(sessionNumber = 2)))
        assertEquals(PromptDecision.SHOW, decision(sheet, openCtx(sessionNumber = 3, installDay = 1)))
    }

    @Test fun sheetOnInstallDate_defers_dayOneShows() {
        assertEquals(PromptDecision.DEFER, decision(sheet, openCtx(sessionNumber = 5, installDay = 0)))
        assertEquals(PromptDecision.SHOW, decision(sheet, openCtx(sessionNumber = 5, installDay = 1)))
    }

    @Test fun secondPromptInSameSession_isNone() {
        assertEquals(PromptDecision.NONE, decision(card, openCtx(proPromptShownThisSession = true)))
        assertEquals(PromptDecision.NONE, decision(sheet, openCtx(proPromptShownThisSession = true)))
    }

    @Test fun sheetInterval_sixDays23Hours_none_sevenDays_show() {
        fun state(last: java.time.Instant) = ProPromptState(lastSheetShown = last, pending = listOf(pendingOf(sheet)))
        assertEquals(PromptDecision.NONE, decision(sheet, state = state(ago(6, 23))))
        assertEquals(PromptDecision.SHOW, decision(sheet, state = state(ago(7))))
        assertEquals(PromptDecision.SHOW, decision(sheet, state = state(ago(8))))
    }

    @Test fun cardInterval_twoDays23Hours_none_threeDays_show() {
        fun state(last: java.time.Instant) = ProPromptState(lastCardShown = last, pending = listOf(pendingOf(card)))
        assertEquals(PromptDecision.NONE, decision(card, state = state(ago(2, 23))))
        assertEquals(PromptDecision.SHOW, decision(card, state = state(ago(3))))
    }

    @Test fun anyCardShownBlocksOtherCardTriggers() {
        val state = ProPromptState(
            lastCardShown = ago(1),
            pending = listOf(pendingOf(ProTrigger.SECOND_BABY_ADDED)),
        )
        assertEquals(PromptDecision.NONE, decision(ProTrigger.SECOND_BABY_ADDED, state = state))
    }

    @Test fun dismissedCardTrigger_thirteenDays_none_fourteenDays_show() {
        fun state(days: Long) = ProPromptState(
            cardDismissals = mapOf(card to 1),
            cardLastDismissed = mapOf(card to ago(days)),
            pending = listOf(pendingOf(card)),
        )
        assertEquals(PromptDecision.NONE, decision(card, state = state(13)))
        assertEquals(PromptDecision.SHOW, decision(card, state = state(14)))
        assertEquals(PromptDecision.SHOW, decision(card, state = state(15)))
    }

    @Test fun cardCooldownIsPerTrigger() {
        val state = ProPromptState(
            cardDismissals = mapOf(card to 1),
            cardLastDismissed = mapOf(card to ago(5)),
            pending = listOf(pendingOf(ProTrigger.SECOND_BABY_ADDED)),
        )
        assertEquals(PromptDecision.SHOW, decision(ProTrigger.SECOND_BABY_ADDED, state = state))
    }

    @Test fun threeSheetDismissals_noSheetEver() {
        fun state(n: Int) =
            ProPromptState(sheetDismissals = n, lastSheetShown = ago(400), pending = listOf(pendingOf(sheet)))
        assertEquals(PromptDecision.SHOW, decision(sheet, state = state(2)))
        assertEquals(PromptDecision.NONE, decision(sheet, state = state(3)))
        assertEquals(PromptDecision.NONE, decision(sheet, state = state(4)))
    }

    @Test fun threeCardDismissals_thatCardNever_anotherCardStillShows() {
        val base = ProPromptState(
            cardDismissals = mapOf(card to 3),
            cardLastDismissed = mapOf(card to ago(400)),
        )
        assertEquals(PromptDecision.NONE, today(base.copy(pending = listOf(pendingOf(card)))).decision)
        val both = today(base.copy(pending = listOf(pendingOf(card), pendingOf(ProTrigger.SECOND_BABY_ADDED))))
        assertEquals(PromptDecision.SHOW, both.decision)
        assertEquals(ProTrigger.SECOND_BABY_ADDED, both.trigger)
    }

    @Test fun twoCardDismissals_stillShow() {
        val state = ProPromptState(
            cardDismissals = mapOf(card to 2),
            cardLastDismissed = mapOf(card to ago(400)),
            pending = listOf(pendingOf(card)),
        )
        assertEquals(PromptDecision.SHOW, decision(card, state = state))
    }

    @Test fun cardDismissalsDoNotCountTowardSheets() {
        val state = ProPromptState(cardDismissals = mapOf(card to 3), pending = listOf(pendingOf(sheet)))
        assertEquals(PromptDecision.SHOW, decision(sheet, state = state))
    }

    @Test fun hardGate_47Hours_defers_48Hours_shows() {
        fun state(hours: Long) = ProPromptState(lastHardGate = ago(h = hours), pending = listOf(pendingOf(card)))
        assertEquals(PromptDecision.DEFER, decision(card, state = state(47)))
        assertEquals(PromptDecision.SHOW, decision(card, state = state(48)))
    }

    @Test fun removeAdsAndPro_getNothing_forEveryTrigger() {
        for (access in listOf(AccessLevel.REMOVE_ADS, AccessLevel.PRO)) {
            for (trigger in ProTrigger.entries) {
                assertEquals("$access $trigger", PromptDecision.NONE, decision(trigger, openCtx(access = access)))
            }
        }
    }

    @Test fun killSwitch_returnsNone_forEveryTrigger() {
        for (trigger in ProTrigger.entries) {
            assertEquals(PromptDecision.NONE, decision(trigger, config = ProPromptConfig(enabled = false)))
        }
    }

    @Test fun everyTriggerShowsWhenAllRulesAreSatisfied() {
        for (trigger in ProTrigger.entries) {
            assertEquals(trigger.name, PromptDecision.SHOW, decision(trigger))
        }
    }

    @Test fun sheetBeatsCard_andOldestCardWins() {
        val state = stateOf(
            pendingOf(ProTrigger.SECOND_BABY_ADDED, firedAt = ago(2)),
            pendingOf(card, firedAt = ago(3)),
            pendingOf(sheet, firedAt = ago(1)),
        )
        assertEquals(sheet, today(state).trigger)
        assertEquals(card, today(state.copy(pending = state.pending.filter { it.trigger != sheet })).trigger)
    }

    @Test fun keyboardAndUndoSnackbar_defer() {
        assertEquals(PromptDecision.DEFER, decision(card, openCtx(keyboardOpen = true)))
        assertEquals(PromptDecision.DEFER, decision(sheet, openCtx(undoSnackbarVisible = true)))
    }

    @Test fun trendsCard_hidesWhileLockedCardVisible() {
        val trigger = ProTrigger.TRENDS_WEEK_FULL
        assertEquals(PromptDecision.NONE, decision(trigger, openCtx(hardGateLockedCardVisible = true)))
        assertEquals(PromptDecision.SHOW, decision(trigger, openCtx(hardGateLockedCardVisible = false)))
    }

    @Test fun secondBaby_waitsForALaterSession() {
        val state = stateOf(pendingOf(ProTrigger.SECOND_BABY_ADDED, firedInSession = 4))
        fun at(session: Int) = policy.evaluate(
            PromptScreen.TODAY, openCtx(sessionNumber = session), state, ProPromptConfig.DEFAULTS, PROMPT_NOW,
        ).decision
        assertEquals(PromptDecision.DEFER, at(4))
        assertEquals(PromptDecision.SHOW, at(5))
    }

    @Test fun noPendingForScreen_isNone() {
        val state = stateOf(pendingOf(ProTrigger.TRENDS_WEEK_FULL))
        assertEquals(PromptDecision.NONE, today(state).decision)
    }

    @Test fun minSessionConfig_makesSheetsStricter() {
        val cfg = ProPromptConfig(minSession = 6)
        assertEquals(PromptDecision.DEFER, decision(sheet, openCtx(sessionNumber = 5), config = cfg))
        assertEquals(PromptDecision.SHOW, decision(sheet, openCtx(sessionNumber = 6), config = cfg))
    }
}
