package com.postpole.dozelog.ads

import com.postpole.dozelog.billing.Entitlements
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ProPromptCoordinatorTest {
    @get:Rule val tmp = TemporaryFolder()

    private lateinit var h: PromptHarness
    private val coordinator get() = h.coordinator

    @Before fun setUp() {
        h = PromptHarness(tmp.root)
    }

    @After fun tearDown() = h.close()

    private suspend fun today(signals: ScreenSignals = ScreenSignals()) =
        coordinator.currentPrompt(PromptScreen.TODAY, signals)

    @Test fun milestone_belowThresholdDoesNotFire() = runBlocking {
        h.reachSheetEligibility()
        h.stats.entryCount = 49
        coordinator.onEntrySaved()
        assertTrue(h.pending().isEmpty())
        assertNull(today())
    }

    @Test fun milestone_atThresholdFires_andIsShownAfterTheSave() = runBlocking {
        h.reachSheetEligibility()
        h.stats.entryCount = 50
        coordinator.onEntrySaved()
        assertEquals(listOf(ProTrigger.ENTRIES_MILESTONE), h.pending().map { it.trigger })
        assertEquals(ActivePrompt(ProTrigger.ENTRIES_MILESTONE, PromptScreen.TODAY), today())
    }

    @Test fun milestone_undoneBeforeShowing_isNotShown_andStaysUnfired() = runBlocking {
        h.reachSheetEligibility()
        h.stats.entryCount = 50
        coordinator.onEntrySaved()
        h.stats.entryCount = 49
        assertNull(today())
        until { h.pending().isEmpty() }
        assertFalse(h.store.state.first().entriesMilestoneDone)
        // The next save that reaches the threshold fires it again.
        h.stats.entryCount = 50
        coordinator.onEntrySaved()
        assertNotNull(today())
    }

    @Test fun milestone_waitsWhileTheUndoSnackbarIsVisible() = runBlocking {
        h.reachSheetEligibility()
        h.stats.entryCount = 50
        coordinator.onEntrySaved()
        assertNull(today(ScreenSignals(undoSnackbarVisible = true)))
        assertEquals(1, h.pending().size)
        assertNotNull(today(ScreenSignals(undoSnackbarVisible = false)))
    }

    @Test fun milestone_firesOnceEver() = runBlocking {
        h.reachSheetEligibility()
        h.stats.entryCount = 50
        coordinator.onEntrySaved()
        coordinator.onShown(today()!!)
        h.newSession(HOUR_24)
        h.stats.entryCount = 51
        coordinator.onEntrySaved()
        assertTrue(h.pending().isEmpty())
    }

    @Test fun secondBaby_doesNotShowInTheFiringSession_andShowsInTheNext() = runBlocking {
        h.newSession()
        h.newSession(DAY_MS)
        h.newSession(DAY_MS)
        h.newSession(DAY_MS)
        coordinator.registerCardSlot(PromptScreen.TODAY)
        assertEquals(4, h.session.sessionNumber.value)
        coordinator.onBabyCountChanged(old = 1, new = 2)
        coordinator.onEntrySaved()
        assertNull(today())
        h.newSession(DAY_MS)
        coordinator.onEntrySaved()
        assertEquals(ActivePrompt(ProTrigger.SECOND_BABY_ADDED, PromptScreen.TODAY), today())
    }

    @Test fun secondBaby_onlyFiresFromOneToTwo() = runBlocking {
        h.reachSheetEligibility()
        coordinator.onBabyCountChanged(0, 1)
        coordinator.onBabyCountChanged(2, 3)
        coordinator.onBabyCountChanged(2, 1)
        assertTrue(h.pending().isEmpty())
    }

    @Test fun secondBaby_withoutACardSlot_staysPending() = runBlocking {
        h.reachSheetEligibility()
        coordinator.onBabyCountChanged(1, 2)
        h.newSession(DAY_MS)
        coordinator.onEntrySaved()
        assertNull(today())
        assertEquals(1, h.pending().size)
        coordinator.registerCardSlot(PromptScreen.TODAY)
        assertNotNull(today())
    }

    @Test fun growth_13DaysDoesNotFire_14DaysFires() = runBlocking {
        h.reachSheetEligibility()
        h.stats.days = 13
        coordinator.onGrowthSaved(PromptScreen.TODAY)
        assertTrue(h.pending().isEmpty())
        h.stats.days = 14
        coordinator.onGrowthSaved(PromptScreen.TODAY)
        assertEquals(listOf(ProTrigger.GROWTH_LOGGED), h.pending().map { it.trigger })
        coordinator.registerCardSlot(PromptScreen.TODAY)
        assertEquals(ActivePrompt(ProTrigger.GROWTH_LOGGED, PromptScreen.TODAY), today())
    }

    @Test fun growth_showsOnTheScreenTheSaveReturnsTo() = runBlocking {
        h.reachSheetEligibility()
        h.stats.days = 20
        coordinator.registerCardSlot(PromptScreen.GROWTH)
        coordinator.onGrowthSaved(PromptScreen.GROWTH)
        assertNull(today())
        assertEquals(ActivePrompt(ProTrigger.GROWTH_LOGGED, PromptScreen.GROWTH), coordinator.currentPrompt(PromptScreen.GROWTH))
    }

    @Test fun growth_followsTheRemoteConfigMinimum() = runBlocking {
        h.reachSheetEligibility()
        h.config.config.value = ProPromptConfig(growthMinDays = 20)
        h.stats.days = 19
        coordinator.onGrowthSaved(PromptScreen.TODAY)
        assertTrue(h.pending().isEmpty())
        h.stats.days = 20
        coordinator.onGrowthSaved(PromptScreen.TODAY)
        assertEquals(1, h.pending().size)
    }

    @Test fun trendsCard_hidesWhileTheLockedCardIsVisible() = runBlocking {
        h.reachSheetEligibility()
        h.stats.days = 7
        coordinator.registerCardSlot(PromptScreen.TRENDS)
        coordinator.onTrendsOpened()
        assertNull(coordinator.currentPrompt(PromptScreen.TRENDS, ScreenSignals(hardGateLockedCardVisible = true)))
        assertEquals(
            ActivePrompt(ProTrigger.TRENDS_WEEK_FULL, PromptScreen.TRENDS),
            coordinator.currentPrompt(PromptScreen.TRENDS),
        )
    }

    @Test fun trends_sixDaysDoesNotFire() = runBlocking {
        h.reachSheetEligibility()
        h.stats.days = 6
        coordinator.onTrendsOpened()
        assertTrue(h.pending().isEmpty())
    }

    @Test fun coldStart_showsNothing_evenWithAPendingPrompt() = runBlocking {
        h.reachSheetEligibility()
        h.stats.entryCount = 50
        coordinator.onEntrySaved()
        h.newSession(DAY_MS)
        assertEquals(1, h.pending().size)
        assertNull(today())
    }

    @Test fun openingTodayWithoutASave_showsNothing() = runBlocking {
        h.reachSheetEligibility()
        h.stats.entryCount = 80
        assertNull(today())
        assertTrue(h.pending().isEmpty())
    }

    @Test fun returnAfterASave_withTheThresholdReached_isShown_andRecorded() = runBlocking {
        h.reachSheetEligibility()
        h.stats.entryCount = 50
        coordinator.onEntrySaved()
        val prompt = today()!!
        coordinator.onShown(prompt)
        val state = h.store.state.first()
        assertTrue(state.entriesMilestoneDone)
        assertTrue(state.pending.isEmpty())
        assertEquals(h.clock.instant(), state.lastSheetShown)
        // It stays up for the screen until the user acts on it, even though the caps now say no.
        assertEquals(prompt, today())
        assertNull(coordinator.currentPrompt(PromptScreen.TRENDS))
    }

    @Test fun killSwitch_keepsPending_butShowsNothing() = runBlocking {
        h.reachSheetEligibility()
        h.stats.entryCount = 50
        coordinator.onEntrySaved()
        h.config.config.value = ProPromptConfig(enabled = false)
        assertNull(today())
        assertEquals(1, h.pending().size)
        h.config.config.value = ProPromptConfig(enabled = true)
        assertNotNull(today())
    }

    @Test fun hardGate_blocksForFortyEightHours() = runBlocking {
        h.reachSheetEligibility()
        h.stats.entryCount = 50
        coordinator.onHardGateShown()
        coordinator.onEntrySaved()
        assertNull(today())
        h.clock.nowMs += 48 * HOUR_24
        assertNotNull(today())
    }

    @Test fun buyingRemoveAds_clearsPending_andPromptsStop() = runBlocking {
        h.reachSheetEligibility()
        h.stats.entryCount = 50
        coordinator.start()
        coordinator.onEntrySaved()
        assertEquals(1, h.pending().size)
        h.entitlements.value = Entitlements(ownsRemoveAds = true)
        until { h.pending().isEmpty() }
        assertNull(today())
        // Nothing new is queued either.
        coordinator.onEntrySaved()
        assertTrue(h.pending().isEmpty())
    }

    @Test fun buyingWhileTheSheetIsOpen_closesIt_withOnlyADismissedCloseEvent() = runBlocking {
        h.reachSheetEligibility()
        h.stats.entryCount = 50
        coordinator.start()
        coordinator.onEntrySaved()
        val prompt = today()!!
        coordinator.onShown(prompt)
        until { h.sink.events.size == 1 }
        h.entitlements.value = Entitlements(ownsPro = true)
        until { h.sink.events.size == 2 }
        assertEquals("pro_prompt_dismissed", h.sink.events[1].first)
        assertEquals("close", h.sink.events[1].second["method"])
        assertNull(today())
        assertEquals(2, h.sink.events.size)
    }

    @Test fun dismissals_areCounted_andCtaStartsTheCooldownWithoutADismissal() = runBlocking {
        h.reachSheetEligibility()
        h.stats.days = 20
        coordinator.registerCardSlot(PromptScreen.TODAY)
        coordinator.onGrowthSaved(PromptScreen.TODAY)
        val prompt = today()!!
        coordinator.onShown(prompt)
        coordinator.onCta(prompt)
        val afterCta = h.store.state.first()
        assertEquals(h.clock.instant(), afterCta.cardLastDismissed[ProTrigger.GROWTH_LOGGED])
        assertEquals(null, afterCta.cardDismissals[ProTrigger.GROWTH_LOGGED])
        assertEquals(0, afterCta.sheetDismissals)

        h.newSession(20 * DAY_MS)
        coordinator.onGrowthSaved(PromptScreen.TODAY)
        val again = today()!!
        coordinator.onShown(again)
        coordinator.onDismissed(again, DismissMethod.NOT_NOW)
        assertEquals(1, h.store.state.first().cardDismissals[ProTrigger.GROWTH_LOGGED])
        assertEquals(0, h.store.state.first().sheetDismissals)
    }

    @Test fun sheetDismissals_countTowardTheTotal() = runBlocking {
        h.reachSheetEligibility()
        h.stats.entryCount = 50
        coordinator.onEntrySaved()
        val prompt = today()!!
        coordinator.onShown(prompt)
        coordinator.onDismissed(prompt, DismissMethod.SWIPE)
        assertEquals(1, h.store.state.first().sheetDismissals)
    }

    private companion object {
        const val DAY_MS = 24 * 60 * 60 * 1000L
        const val HOUR_24 = 60 * 60 * 1000L
    }
}
