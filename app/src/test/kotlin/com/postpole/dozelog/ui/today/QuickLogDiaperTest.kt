package com.postpole.dozelog.ui.today

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.postpole.dozelog.data.T0
import com.postpole.dozelog.data.db.DiaperKind
import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.ui.theme.DozelogTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h1400dp")
class QuickLogDiaperTest {
    @get:Rule val rule = createComposeRule()

    @get:Rule val tmp = TemporaryFolder()

    private var harness: TodayHarness? = null

    @After fun tearDown() = harness?.close() ?: Unit

    @Test
    fun tileThenWetSavesOneDiaperRowAndShowsTheSnackbar() {
        val h = TodayHarness(tmp.newFolder(), unconfinedMain = false).also { harness = it }
        h.addBaby()
        rule.setContent {
            DozelogTheme(darkTheme = false) {
                TodayScreen(PaddingValues(), onOpenPro = {}, showProPrompts = false, viewModel = h.vm)
            }
        }
        rule.waitUntil(TIMEOUT_MS) { rule.onAllNodesWithText("Diaper").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Diaper").performClick() // tap 1: the tile
        rule.waitUntil(TIMEOUT_MS) { rule.onAllNodesWithText("Wet").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Wet").performClick() // tap 2: the kind; there is no Save button

        rule.waitUntil(TIMEOUT_MS) { rule.onAllNodesWithText("Diaper saved").fetchSemanticsNodes().isNotEmpty() }
        rule.waitUntil(TIMEOUT_MS) { rule.onAllNodesWithText("Wet").fetchSemanticsNodes().isEmpty() }
        rule.onNodeWithText("Undo").assertExistsCompat()

        val rows = h.allEntries()
        assertEquals(1, rows.size)
        assertEquals(EntryType.DIAPER, rows.single().type)
        assertEquals(DiaperKind.WET, rows.single().diaperKind)
        assertEquals(T0, rows.single().startAt)

        val saved = h.sink.events.filter { it.first == "entry_saved" }
        assertEquals(1, saved.size)
        assertEquals(emptyMap<String, Any>(), saved.single().second)
        assertEquals(1, h.triggers.entrySaves.get())
    }

    @Test
    fun undoFromTheSnackbarSoftDeletesTheRow() {
        val h = TodayHarness(tmp.newFolder(), unconfinedMain = false).also { harness = it }
        h.addBaby()
        rule.setContent {
            DozelogTheme(darkTheme = false) {
                TodayScreen(PaddingValues(), onOpenPro = {}, showProPrompts = false, viewModel = h.vm)
            }
        }
        rule.waitUntil(TIMEOUT_MS) { rule.onAllNodesWithText("Diaper").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Diaper").performClick()
        rule.waitUntil(TIMEOUT_MS) { rule.onAllNodesWithText("Dirty").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Dirty").performClick()
        rule.waitUntil(TIMEOUT_MS) { rule.onAllNodesWithText("Undo").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Undo").performClick()
        // Idle the UI between reads: the read blocks the main thread, which the undo's continuation needs.
        val deadline = System.currentTimeMillis() + TIMEOUT_MS
        while (h.allEntries().isNotEmpty()) {
            check(System.currentTimeMillis() < deadline) { "the row was never soft-deleted" }
            rule.waitForIdle()
            Thread.sleep(50)
        }
    }

    private fun androidx.compose.ui.test.SemanticsNodeInteraction.assertExistsCompat() = assertExists()

    private companion object {
        const val TIMEOUT_MS = 10_000L
    }
}
