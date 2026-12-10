package com.postpole.dozelog.ui.quicklog

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.postpole.dozelog.data.T0
import com.postpole.dozelog.data.db.DiaperKind
import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.ui.theme.DozelogTheme
import com.postpole.dozelog.ui.today.TodayScreen
import com.postpole.dozelog.ui.today.TodayTestEnv
import com.postpole.dozelog.ui.today.await
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
// A tall screen, so the lazy Today list composes every tile.
@Config(qualifiers = "w400dp-h2000dp")
@RunWith(RobolectricTestRunner::class)
class QuickLogDiaperTest {
    @get:Rule val rule = createComposeRule()

    @get:Rule val tmp = TemporaryFolder()
    private lateinit var env: TodayTestEnv

    @Before fun setUp() {
        env = TodayTestEnv(tmp.root, coordinatorHooks = false)
        runBlocking { env.seedBaby("a") }
    }

    @After fun tearDown() = env.close()

    @Test
    fun tileThenWetSavesOneDiaperRowAtNowAndClosesTheSheet() {
        val vm = env.viewModel()
        val promptVm = env.promptViewModel()
        rule.setContent {
            DozelogTheme(darkTheme = false) {
                TodayScreen(PaddingValues(bottom = 112.dp), {}, {}, {}, viewModel = vm, promptViewModel = promptVm)
            }
        }
        val tile = "Diaper, Wet · Dirty"
        rule.await { rule.onAllNodesWithContentDescription(tile).fetchSemanticsNodes().isNotEmpty() }

        rule.onNodeWithContentDescription(tile).performClick() // tap 1: the tile
        rule.onNodeWithText("Wet").performClick() // tap 2: the kind

        rule.await { rows().isNotEmpty() }
        val row = rows().single()
        assertEquals(EntryType.DIAPER, row.type)
        assertEquals(DiaperKind.WET, row.diaperKind)
        assertEquals(T0, row.startAt)
        assertEquals(T0, row.endAt)

        rule.await { rule.onAllNodesWithText("Diaper saved").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Diaper saved").assertIsDisplayed()
        rule.onNodeWithText("Undo").assertIsDisplayed()
        assertEquals(0, rule.onAllNodesWithText("Add note").fetchSemanticsNodes().size) // the sheet is closed
        // entry_saved, with no params at all.
        assertEquals(listOf("entry_saved" to emptyMap<String, Any>()), env.savedEvents())
        assertEquals(1, env.hooks.entrySaved.get())
    }

    private fun rows() = runBlocking { env.db.entries.observeDay("a", java.time.LocalDate.ofEpochDay(T0 / 86_400_000L), env.zone).first().entries }
}
