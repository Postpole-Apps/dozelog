package com.postpole.dozelog.ui.today

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.postpole.dozelog.ads.ScreenSignals
import com.postpole.dozelog.ui.theme.DozelogTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CopyOnWriteArrayList

/**
 * The Pro prompt slots are composed only at the rest point, so "the coordinator is asked" means
 * "a slot was composed and collected promptFor". The fakes record every ask.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h1400dp")
class TodayRestPointTest {
    @get:Rule val rule = createComposeRule()

    @get:Rule val tmp = TemporaryFolder()

    private var harness: TodayHarness? = null

    @After fun tearDown() = harness?.close() ?: Unit

    private val asks = CopyOnWriteArrayList<ScreenSignals>()

    private val slots = TodayPromptSlots(
        card = { modifier, _ -> Text("PRO_CARD", modifier) },
        sheet = { signals -> Ask(signals) },
    )

    @Composable
    private fun Ask(signals: ScreenSignals) {
        LaunchedEffect(Unit) { asks += signals }
    }

    private fun start(): TodayHarness {
        val h = TodayHarness(tmp.newFolder(), unconfinedMain = false).also { harness = it }
        h.addBaby()
        rule.setContent {
            DozelogTheme(darkTheme = false) {
                TodayScreen(PaddingValues(), onOpenPro = {}, viewModel = h.vm, slots = slots)
            }
        }
        rule.waitUntil(TIMEOUT_MS) { rule.onAllNodesWithText("Diaper").fetchSemanticsNodes().isNotEmpty() }
        return h
    }

    private fun saveDiaper() {
        rule.onNodeWithText("Diaper").performClick()
        rule.waitUntil(TIMEOUT_MS) { rule.onAllNodesWithText("Wet").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Wet").performClick()
    }

    @Test
    fun coldStartNeverAsksForAPrompt() {
        start()
        rule.mainClock.advanceTimeBy(5_000)
        rule.waitForIdle()
        assertTrue("no slot is composed at cold start", asks.isEmpty())
        rule.onAllNodesWithText("PRO_CARD").assertCountIsZero()
    }

    @Test
    fun openingASheetWithoutSavingNeverAsks() {
        start()
        rule.onNodeWithText("Diaper").performClick()
        rule.waitUntil(TIMEOUT_MS) { rule.onAllNodesWithText("Wet").fetchSemanticsNodes().isNotEmpty() }
        rule.waitForIdle()
        assertTrue(asks.isEmpty())
    }

    @Test
    fun nothingWhileTheSheetIsOpenOrTheSnackbarIsVisibleThenOneAskAfterwards() {
        start()
        saveDiaper()
        rule.waitUntil(TIMEOUT_MS) { rule.onAllNodesWithText("Diaper saved").fetchSemanticsNodes().isNotEmpty() }
        // The sheet is closed (or closing) and the snackbar shows: still nothing.
        assertTrue("asked while the snackbar was visible: $asks", asks.isEmpty())

        // The snackbar times out after 4 s; then the coordinator is asked exactly once, with no Undo showing.
        rule.waitUntil(TIMEOUT_MS) { asks.isNotEmpty() }
        rule.waitForIdle()
        assertEquals(1, asks.size)
        assertEquals(false, asks.single().undoSnackbarVisible)
        assertEquals(false, asks.single().keyboardOpen)
        rule.onAllNodesWithText("Diaper saved").assertCountIsZero()
    }

    @Test
    fun theCardSitsBelowTheTotalsAndAboveTheFirstTile() {
        start()
        saveDiaper()
        rule.waitUntil(TIMEOUT_MS) { rule.onAllNodesWithText("PRO_CARD").fetchSemanticsNodes().isNotEmpty() }
        val totalsTop = rule.onNodeWithText("Feeds").boundsTop()
        val cardTop = rule.onNodeWithText("PRO_CARD").boundsTop()
        val tileTop = rule.onNode(hasClickAction() and hasText("Bottle")).boundsTop()
        assertTrue("card below totals", cardTop > totalsTop)
        assertTrue("card above the first tile", cardTop < tileTop)
    }

    @Test
    fun noPromptSlotsWhenPromptsAreOff() {
        val h = TodayHarness(tmp.newFolder(), unconfinedMain = false).also { harness = it }
        h.addBaby()
        rule.setContent {
            DozelogTheme(darkTheme = false) {
                TodayScreen(PaddingValues(), onOpenPro = {}, showProPrompts = false, viewModel = h.vm, slots = slots)
            }
        }
        rule.waitUntil(TIMEOUT_MS) { rule.onAllNodesWithText("Diaper").fetchSemanticsNodes().isNotEmpty() }
        saveDiaper()
        rule.waitUntil(TIMEOUT_MS) { rule.onAllNodesWithText("Diaper saved").fetchSemanticsNodes().isNotEmpty() }
        rule.waitUntil(TIMEOUT_MS) { rule.onAllNodesWithText("Diaper saved").fetchSemanticsNodes().isEmpty() }
        assertTrue(asks.isEmpty())
    }

    private fun androidx.compose.ui.test.SemanticsNodeInteraction.boundsTop(): Float =
        fetchSemanticsNode().boundsInRoot.top

    private fun androidx.compose.ui.test.SemanticsNodeInteractionCollection.assertCountIsZero() {
        assertEquals(0, fetchSemanticsNodes().size)
    }

    private companion object {
        const val TIMEOUT_MS = 15_000L
    }
}
