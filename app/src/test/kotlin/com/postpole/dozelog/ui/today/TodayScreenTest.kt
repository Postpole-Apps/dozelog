package com.postpole.dozelog.ui.today

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.postpole.dozelog.data.baby
import com.postpole.dozelog.data.db.Baby
import com.postpole.dozelog.ui.theme.DozelogTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

/** Screen-level checks of Today over in-memory Room and a fixed clock. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h2000dp")
class TodayScreenTest {
    @get:Rule val rule = createComposeRule()

    @get:Rule val tmp = TemporaryFolder()

    private var harness: TodayHarness? = null

    @After fun tearDown() = harness?.close() ?: Unit

    private fun showToday(configure: (TodayHarness) -> Unit): TodayHarness {
        val h = TodayHarness(tmp.newFolder(), unconfinedMain = false).also { harness = it }
        configure(h)
        rule.setContent {
            DozelogTheme(darkTheme = false) {
                TodayScreen(PaddingValues(), onOpenPro = {}, showProPrompts = false, viewModel = h.vm)
            }
        }
        waitForText("Formula · milk")
        return h
    }

    private fun waitForText(text: String) =
        rule.waitUntil(TIMEOUT_MS) { rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    @Test
    fun emptyStateShowsTheFirstRunCardAndAllTiles() {
        showToday { it.addBaby() }
        waitForText("Nothing logged yet")
        rule.onNodeWithText("Your first entry will show up here.").assertIsDisplayed()
        // Tiles are found by subtitle: "Bottle" and "Sleep" also label the totals card.
        listOf(
            "L / R timer", "Formula · milk", "L / R / Both", "Timer",
            "Wet · Dirty", "Food", "Free text", "Measure",
        ).forEach { rule.onNodeWithText(it).assertIsDisplayed() }
    }

    @Test
    fun withEntriesTheFirstRunCardIsGone() {
        showToday {
            it.addBaby()
            it.feed("f1", minutesAgo = 30)
            it.diaper("d1", minutesAgo = 10)
        }
        rule.waitUntil(TIMEOUT_MS) { rule.onAllNodesWithText("Nothing logged yet").fetchSemanticsNodes().isEmpty() }
        rule.onNodeWithText("Formula · milk").assertIsDisplayed()
    }

    @Test
    fun aRunningTimerShowsACardWithStopAndARunningTile() {
        showToday {
            it.addBaby()
            runBlocking { it.env.timers.startSleep("baby-1") }
        }
        waitForText("Stop")
        rule.onNodeWithText("Stop").assertIsDisplayed()
        // The Sleep tile swaps its "Timer" subtitle for "Running · …".
        assertTrue(rule.onAllNodes(hasText("Running ·", substring = true)).fetchSemanticsNodes().isNotEmpty())
        rule.onNodeWithText("Timer").assertDoesNotExist()
    }

    @Test
    fun babySwitcherWithTwoBabiesListsThemAndManageBabies() {
        val babies = listOf(
            baby("a").copy(name = "Ana", colorTag = 0),
            baby("b").copy(name = "Ben", colorTag = 1),
        )
        val selected = mutableListOf<String>()
        var managed = 0
        rule.setContent {
            DozelogTheme(darkTheme = false) {
                BabySwitcher(
                    current = babies[0], active = babies, today = LocalDate.of(2027, 1, 15),
                    onSelect = selected::add, onManageBabies = { managed++ },
                )
            }
        }
        rule.onNodeWithText("Ana").assertIsDisplayed()
        rule.onNodeWithText("Ben").assertDoesNotExist()
        rule.onNodeWithText("Ana").performClick()
        rule.onNodeWithText("Ben").assertIsDisplayed()
        rule.onNodeWithText("Manage babies").assertIsDisplayed()
        rule.onNodeWithText("Ben").performClick()
        assertEquals(listOf("b"), selected)
        assertEquals(0, managed)
    }

    @Test
    fun babySwitcherWithOneBabyDoesNothingOnTap() {
        val only: Baby = baby("a").copy(name = "Ana")
        rule.setContent {
            DozelogTheme(darkTheme = false) {
                BabySwitcher(only, listOf(only), LocalDate.of(2027, 1, 15), onSelect = {}, onManageBabies = {})
            }
        }
        rule.onNodeWithText("Ana").performClick()
        rule.onNodeWithText("Manage babies").assertDoesNotExist()
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
    }
}
