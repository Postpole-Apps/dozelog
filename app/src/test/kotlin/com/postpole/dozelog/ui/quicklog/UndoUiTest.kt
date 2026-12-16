package com.postpole.dozelog.ui.quicklog

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.postpole.dozelog.ui.theme.DozelogTheme
import com.postpole.dozelog.ui.today.TodayHarness
import com.postpole.dozelog.ui.today.TodayScreen
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Tapping Undo on the snackbar after a save removes the entry, through the real Today screen. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h2000dp")
class UndoUiTest {
    @get:Rule val rule = createComposeRule()

    @get:Rule val tmp = TemporaryFolder()

    private var harness: TodayHarness? = null

    @After fun tearDown() = harness?.close() ?: Unit

    private fun showToday(configure: (TodayHarness) -> Unit = {}): TodayHarness {
        val h = TodayHarness(tmp.newFolder(), unconfinedMain = false).also { harness = it }
        h.addBaby()
        configure(h)
        rule.setContent {
            DozelogTheme(darkTheme = false) {
                TodayScreen(PaddingValues(), onOpenPro = {}, showProPrompts = false, viewModel = h.vm)
            }
        }
        waitFor("Formula · milk")
        return h
    }

    private fun waitFor(text: String) =
        rule.waitUntil(TIMEOUT_MS) { rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    /** Soft-deleted rows are excluded: this is what the user still has. */
    private fun active(h: TodayHarness) = runBlocking { h.env.entries.countAllActive().first() }

    private fun tapUndo() {
        waitFor("Undo")
        rule.onNodeWithText("Undo").performSemanticsAction(SemanticsActions.OnClick)
        // The snackbar result resumes a coroutine that calls undo; let a few frames deliver it.
        repeat(3) {
            rule.mainClock.advanceTimeByFrame()
            rule.waitForIdle()
        }
    }

    @Test
    fun undoAfterABottleSaveRemovesTheEntry() {
        val h = showToday()
        rule.onNodeWithText("Formula · milk").performClick()
        waitFor("Save")
        rule.onNodeWithText("Save").performClick()
        waitFor("Undo")
        assertEquals(1, active(h))
        tapUndo()
        rule.waitUntil(TIMEOUT_MS) { active(h) == 0 }
        waitFor("Nothing logged yet")
    }

    @Test
    fun undoAfterANoteSaveRemovesTheEntry() {
        val h = showToday()
        rule.onNodeWithText("Note").performClick()
        waitFor("Save")
        rule.onAllNodes(hasSetTextAction()).onFirst().performTextInput("Fussy")
        rule.onNodeWithText("Save").performClick()
        waitFor("Undo")
        assertEquals(1, active(h))
        tapUndo()
        rule.waitUntil(TIMEOUT_MS) { active(h) == 0 }
    }

    @Test
    fun todayWithEntriesHidesTheFirstRunCardAndKeepsTheTiles() {
        showToday {
            it.feed("f1", minutesAgo = 30)
            it.diaper("d1", minutesAgo = 10)
        }
        rule.waitUntil(TIMEOUT_MS) { rule.onAllNodesWithText("Nothing logged yet").fetchSemanticsNodes().isEmpty() }
        rule.onNodeWithText("Formula · milk").assertIsDisplayed()
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
    }
}
