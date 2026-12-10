package com.postpole.dozelog.ui.today

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import com.postpole.dozelog.ads.PromptScreen
import com.postpole.dozelog.ui.theme.DozelogTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The Pro prompt only gets asked at a rest point: a save is done, the sheet is closed, the Undo
 * snackbar is gone and the keyboard is hidden. Opening Today never asks.
 */
// A tall screen, so the lazy Today list composes every tile.
@Config(qualifiers = "w400dp-h2000dp")
@RunWith(RobolectricTestRunner::class)
class TodayRestPointTest {
    @get:Rule val rule = createComposeRule()

    @get:Rule val tmp = TemporaryFolder()
    private lateinit var env: TodayTestEnv

    private val diaperTile = "Diaper, Wet · Dirty"
    private val noteTile = "Note, Free text"
    private val proSheetTitle = "30-day trends, a PDF report and widgets"
    private val growthCardTitle = "A PDF report for a doctor visit"

    @Before fun setUp() {
        env = TodayTestEnv(tmp.root)
        runBlocking {
            env.seedBaby("a")
            env.prompts.reachSheetEligibility() // session 3 on install day 2: a sheet may show
        }
    }

    @After fun tearDown() = env.close()

    private fun show() {
        val vm = env.viewModel()
        val promptVm = env.promptViewModel()
        rule.setContent {
            DozelogTheme(darkTheme = false) {
                TodayScreen(PaddingValues(bottom = 112.dp), {}, {}, {}, viewModel = vm, promptViewModel = promptVm)
            }
        }
        rule.await { rule.onAllNodesWithContentDescription(diaperTile).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun waitForText(text: String) =
        rule.await { rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    private fun logWetDiaper() {
        rule.onNodeWithContentDescription(diaperTile).performClick()
        rule.onNodeWithText("Wet").performClick()
        waitForText("Diaper saved")
    }

    private fun shownEvents() = env.prompts.sink.events.filter { it.first == "pro_prompt_shown" }

    /** The shown event is logged a moment after the prompt appears; wait for it, then check for a duplicate. */
    private fun assertShownOnce() {
        rule.await { shownEvents().isNotEmpty() }
        Thread.sleep(300)
        rule.waitForIdle()
        assertEquals(1, shownEvents().size)
    }

    private fun assertNoProSheet() {
        assertEquals(0, rule.onAllNodesWithText(proSheetTitle).fetchSemanticsNodes().size)
        assertTrue(shownEvents().isEmpty())
    }

    @Test
    fun coldStartWithTheThresholdAlreadyReachedShowsNothing() {
        env.prompts.stats.entryCount = 50
        runBlocking { env.prompts.coordinator.onEntrySaved() } // a pending sheet and a rest point exist already

        show()
        rule.mainClock.advanceTimeBy(5_000)
        rule.waitForIdle()

        // Today never collected promptFor: nothing was asked, nothing was shown.
        assertNoProSheet()
        assertEquals(0, rule.onAllNodesWithText(growthCardTitle).fetchSemanticsNodes().size)
    }

    @Test
    fun theSheetWaitsForTheSheetToCloseAndTheSnackbarToGoAndIsAskedOnce() {
        env.prompts.stats.entryCount = 50
        show()

        logWetDiaper()
        // The sheet is closed but the snackbar is up: nothing yet.
        assertNoProSheet()

        // A second sheet opens while the snackbar runs out: still nothing while it is open.
        rule.onNodeWithContentDescription(noteTile).performClick()
        rule.mainClock.advanceTimeBy(5_000)
        rule.waitForIdle()
        assertEquals(0, rule.onAllNodesWithText("Diaper saved").fetchSemanticsNodes().size)
        rule.onNode(androidx.compose.ui.test.hasSetTextAction()).assertIsDisplayed() // the Note sheet is open
        assertNoProSheet()

        // Saving closes that sheet and shows a new snackbar: still nothing.
        rule.onNode(androidx.compose.ui.test.hasSetTextAction()).performTextInput("Slept well")
        rule.onNodeWithText("Save").performClick()
        waitForText("Note saved")
        assertNoProSheet()

        // The snackbar times out: now, and only now, the coordinator is asked, once.
        rule.mainClock.advanceTimeBy(5_000)
        waitForText(proSheetTitle)
        rule.onNodeWithText(proSheetTitle).assertIsDisplayed()
        assertShownOnce()
    }

    @Test
    fun anUndoneEntryThatDropsBelowTheThresholdShowsNoPrompt() {
        env.prompts.stats.entryCount = 50
        show()

        logWetDiaper()
        env.prompts.stats.entryCount = 49 // Undo takes the count back under the threshold
        rule.onNodeWithText("Undo").performClick()
        rule.mainClock.advanceTimeBy(5_000)
        rule.await { rule.onAllNodesWithText("Diaper saved").fetchSemanticsNodes().isEmpty() }
        Thread.sleep(300) // a wrongly shown prompt would have appeared by now
        rule.waitForIdle()

        assertNoProSheet()
    }

    @Test
    fun theCardSitsBelowTheTotalsAndAboveTheFirstTile() {
        env.prompts.stats.days = 14
        runBlocking { env.prompts.coordinator.onGrowthSaved(PromptScreen.TODAY) } // a pending Growth card
        show()
        logWetDiaper()
        assertEquals(0, rule.onAllNodesWithText(growthCardTitle).fetchSemanticsNodes().size) // snackbar still up

        rule.mainClock.advanceTimeBy(5_000)
        waitForText(growthCardTitle)

        val totals = rule.onNodeWithTag(TODAY_TOTALS_TAG).getUnclippedBoundsInRoot()
        val card = rule.onNodeWithTag(TODAY_CARD_SLOT_TAG).getUnclippedBoundsInRoot()
        val tile = rule.onNodeWithContentDescription("Bottle, Formula · milk").getUnclippedBoundsInRoot()
        assertTrue("card ${card.top} must start below totals ${totals.bottom}", card.top >= totals.bottom)
        assertTrue("card ${card.bottom} must end above the first tile ${tile.top}", card.bottom <= tile.top)
        assertShownOnce()
    }
}
