package com.postpole.dozelog.ui.today

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.postpole.dozelog.data.MIN
import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.data.db.Side
import com.postpole.dozelog.ui.theme.DozelogTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The Today timer card, driven through the real screen: pause, resume and stop, on a fixed clock. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h2000dp")
class TodayTimerCardUiTest {
    @get:Rule val rule = createComposeRule()

    @get:Rule val tmp = TemporaryFolder()

    private var harness: TodayHarness? = null

    @After fun tearDown() = harness?.close() ?: Unit

    private fun showToday(configure: (TodayHarness) -> Unit): TodayHarness {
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

    private fun waitGone(text: String) =
        rule.waitUntil(TIMEOUT_MS) { rule.onAllNodesWithText(text).fetchSemanticsNodes().isEmpty() }

    @Test
    fun noTimerCardWhileNothingRuns() {
        showToday { }
        rule.onNodeWithText("Stop").assertDoesNotExist()
        rule.onNodeWithText("Pause").assertDoesNotExist()
    }

    @Test
    fun aRunningBreastTimerCardPausesAndResumes() {
        showToday { runBlocking { it.env.timers.startBreast("baby-1", Side.LEFT) } }
        waitFor("Pause")
        rule.onNodeWithText("Stop").assertIsDisplayed()

        rule.onNodeWithText("Pause").performClick()
        waitFor("Resume")
        rule.onNodeWithText("Pause").assertDoesNotExist()

        rule.onNodeWithText("Resume").performClick()
        waitFor("Pause")
        rule.onNodeWithText("Resume").assertDoesNotExist()
    }

    @Test
    fun aSleepTimerCardHasStopButNoPause() {
        showToday { runBlocking { it.env.timers.startSleep("baby-1") } }
        waitFor("Stop")
        rule.onNodeWithText("Pause").assertDoesNotExist()
    }

    @Test
    fun stoppingASleepTimerSavesItAndShowsSavedWithUndo() {
        val h = showToday { runBlocking { it.env.timers.startSleep("baby-1") } }
        waitFor("Stop")
        h.advance(30 * MIN)
        rule.onNodeWithText("Stop").performClick()
        waitFor("Sleep saved")
        waitFor("Undo")
        waitGone("Stop")
        assertNotNull(h.allEntries().single { it.type == EntryType.SLEEP }.endAt)
    }

    @Test
    fun undoAfterStoppingATimerRemovesTheSavedEntry() {
        val h = showToday { runBlocking { it.env.timers.startSleep("baby-1") } }
        waitFor("Stop")
        h.advance(30 * MIN)
        rule.onNodeWithText("Stop").performClick()
        waitFor("Undo")
        assertNotNull(h.allEntries().singleOrNull { it.type == EntryType.SLEEP })
        rule.onNodeWithText("Undo").performSemanticsAction(SemanticsActions.OnClick)
        repeat(3) {
            rule.mainClock.advanceTimeByFrame()
            rule.waitForIdle()
        }
        rule.waitUntil(TIMEOUT_MS) { runBlocking { h.env.entries.countAllActive().first() } == 0 }
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
    }
}
