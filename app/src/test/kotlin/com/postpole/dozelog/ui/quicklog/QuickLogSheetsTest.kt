package com.postpole.dozelog.ui.quicklog

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.postpole.dozelog.data.db.DiaperKind
import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.domain.quicklog.StartTime
import com.postpole.dozelog.domain.units.VolumeUnit
import com.postpole.dozelog.ui.theme.DozelogTheme
import com.postpole.dozelog.ui.today.TodayHarness
import com.postpole.dozelog.ui.today.TodayScreen
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset

/** Save is disabled until a quick-log sheet is valid, and Undo shows after a save. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h2000dp")
class QuickLogSheetsTest {
    @get:Rule val rule = createComposeRule()

    @get:Rule val tmp = TemporaryFolder()

    private var harness: TodayHarness? = null

    @After fun tearDown() = harness?.close() ?: Unit

    private val env = QuickLogEnv(true, LocalTime.NOON, LocalDate.of(2027, 1, 15), ZoneOffset.UTC)

    // ---- Save enablement, one sheet at a time ----

    @Test
    fun bottleSaveIsDisabledAtZeroAndEnabledAgain() {
        rule.setContent {
            DozelogTheme(darkTheme = false) {
                BottleSheet(env, VolumeUnit.ML, lastBottleMl = 10.0, onDismiss = {}, onSave = { _, _, _, _ -> })
            }
        }
        rule.onNodeWithText("Save").assertIsEnabled()
        rule.onNodeWithContentDescription("Less").performClick()
        rule.onNodeWithText("Save").assertIsNotEnabled()
        rule.onNodeWithContentDescription("More").performClick()
        rule.onNodeWithText("Save").assertIsEnabled()
    }

    @Test
    fun atFontScale2_bottleSheetKeepsItsControlsAtLeast48dp() {
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                DozelogTheme(darkTheme = false) {
                    BottleSheet(env, VolumeUnit.ML, lastBottleMl = 10.0, onDismiss = {}, onSave = { _, _, _, _ -> })
                }
            }
        }
        rule.onNodeWithText("Save").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        rule.onNodeWithContentDescription("Less").assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
        rule.onNodeWithContentDescription("More").assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
    }

    @Test
    fun atFontScale2_solidsSheetKeepsSaveReachable() {
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                DozelogTheme(darkTheme = false) {
                    SolidsSheet(env, onDismiss = {}, onSave = { _, _, _, _, _ -> })
                }
            }
        }
        rule.onNodeWithText("Save").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
    }

    @Test
    fun solidsSaveNeedsAFood() {
        var saved: String? = null
        rule.setContent {
            DozelogTheme(darkTheme = false) {
                SolidsSheet(env, onDismiss = {}, onSave = { food, _, _, _, _ -> saved = food })
            }
        }
        rule.onNodeWithText("Save").assertIsNotEnabled()
        rule.onAllNodes(hasSetTextAction()).onFirst().performTextInput("   ")
        rule.onNodeWithText("Save").assertIsNotEnabled()
        rule.onAllNodes(hasSetTextAction()).onFirst().performTextInput("Pear")
        rule.onNodeWithText("Save").assertIsEnabled().performClick()
        rule.waitForIdle()
        assertEquals("   Pear", saved)
    }

    @Test
    fun noteSaveNeedsText() {
        var saved: String? = null
        var start: StartTime? = null
        rule.setContent {
            DozelogTheme(darkTheme = false) {
                NoteSheet(env, onDismiss = {}, onSave = { text, s -> saved = text; start = s })
            }
        }
        rule.onNodeWithText("Save").assertIsNotEnabled()
        assertNull(saved)
        rule.onAllNodes(hasSetTextAction()).onFirst().performTextInput("Slept well")
        rule.onNodeWithText("Save").assertIsEnabled().performClick()
        rule.waitForIdle()
        assertEquals("Slept well", saved)
        assertEquals(StartTime.Now, start)
    }

    @Test
    fun diaperHasNoSaveButtonAndSavesOnTheKindTap() {
        var kind: DiaperKind? = null
        rule.setContent {
            DozelogTheme(darkTheme = false) {
                DiaperSheet(env, onDismiss = {}, onSave = { k, _, _ -> kind = k })
            }
        }
        rule.onNodeWithText("Save").assertDoesNotExist()
        rule.onNodeWithText("Wet").performClick()
        rule.waitForIdle()
        assertEquals(DiaperKind.WET, kind)
    }

    // ---- Undo after a save, through the real Today screen ----

    private fun showToday(): TodayHarness {
        val h = TodayHarness(tmp.newFolder(), unconfinedMain = false).also { harness = it }
        h.addBaby()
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

    @Test
    fun bottleSaveShowsSavedAndUndo() {
        val h = showToday()
        rule.onNodeWithText("Formula · milk").performClick()
        waitFor("Save")
        rule.onNodeWithText("Save").assertIsEnabled().performClick()
        waitFor("Undo")
        waitFor("Bottle saved")
        assertEquals(EntryType.BOTTLE, h.allEntries().single().type)
    }

    /** Undo is a snackbar action: a focusable button that TalkBack announces with "<type> saved", so it needs no custom action. */
    @Test
    fun undoIsAClickableButtonNodeForTalkBack() {
        showToday()
        rule.onNodeWithText("Formula · milk").performClick()
        waitFor("Save")
        rule.onNodeWithText("Save").performClick()
        waitFor("Undo")
        rule.onNodeWithText("Undo").assertHasClickAction().assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
    }

    @Test
    fun solidsSaveShowsSavedAndUndo() {
        val h = showToday()
        rule.onNodeWithText("Solids").performClick()
        waitFor("Save")
        rule.onNodeWithText("Save").assertIsNotEnabled()
        rule.onAllNodes(hasSetTextAction()).onFirst().performTextInput("Banana")
        rule.onNodeWithText("Save").assertIsEnabled().performClick()
        waitFor("Undo")
        waitFor("Solids saved")
        assertEquals("Banana", h.allEntries().single().solidsText)
    }

    @Test
    fun noteSaveShowsSavedAndUndo() {
        val h = showToday()
        rule.onNodeWithText("Note").performClick()
        waitFor("Save")
        rule.onNodeWithText("Save").assertIsNotEnabled()
        rule.onAllNodes(hasSetTextAction()).onFirst().performTextInput("Fussy")
        rule.onNodeWithText("Save").assertIsEnabled().performClick()
        waitFor("Undo")
        waitFor("Note saved")
        assertEquals("Fussy", h.allEntries().single().note)
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
    }
}
