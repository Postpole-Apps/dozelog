package com.postpole.dozelog.ui.today

import androidx.compose.runtime.Composable
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createComposeRule
import com.postpole.dozelog.data.db.Baby
import com.postpole.dozelog.domain.units.LengthUnit
import com.postpole.dozelog.domain.units.UnitPrefs
import com.postpole.dozelog.domain.units.VolumeUnit
import com.postpole.dozelog.domain.units.WeightUnit
import com.postpole.dozelog.ui.quicklog.BottleSheet
import com.postpole.dozelog.ui.quicklog.DiaperSheet
import com.postpole.dozelog.ui.quicklog.GrowthEntrySheet
import com.postpole.dozelog.ui.quicklog.NoteSheet
import com.postpole.dozelog.ui.quicklog.QuickLogKind
import com.postpole.dozelog.ui.quicklog.SolidsSheet
import com.postpole.dozelog.ui.theme.DozelogTheme
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
class NoAdsOnTodayTest {
    @get:Rule val rule = createComposeRule()

    private val zone = ZoneOffset.UTC
    private val units = UnitPrefs(VolumeUnit.ML, WeightUnit.KG, LengthUnit.CM)
    private val babyA = Baby("a", "Mia", LocalDate.of(2026, 10, 1), 0, false, 1, 1, "d")
    private val state = TodayUiState(
        loading = false, babies = listOf(babyA, babyA.copy(id = "b", name = "Leo")), baby = babyA,
        now = Instant.parse("2027-01-15T08:00:00Z"), today = LocalDate.of(2027, 1, 15), units = units,
    )

    private fun hasAd() = SemanticsMatcher("has an ad description") { node ->
        node.config.getOrNull(SemanticsProperties.ContentDescription)?.any { it == "Advertisement" } == true
    }

    private fun assertNoAd() {
        assertEquals(0, rule.onAllNodes(hasAd()).fetchSemanticsNodes().size)
    }

    @Composable
    private fun Today(state: TodayUiState) = DozelogTheme(darkTheme = false) {
        TodayContent(
            state = state, zone = zone, is24Hour = true, bottomPadding = 112.dp,
            onOpenSettings = {}, onSelectBaby = {}, onManageBabies = {}, onOpenSheet = {}, cardSlot = {},
        )
    }

    @Test fun todayHasNoAd() {
        rule.setContent { Today(state) }
        rule.onNodeWithTagExists(TODAY_TOTALS_TAG)
        assertNoAd()
    }

    @Test fun firstRunTodayHasNoAd() {
        rule.setContent { Today(state.copy(firstRun = true)) }
        rule.onNodeWithTagExists(TODAY_FIRST_RUN_TAG)
        assertNoAd()
    }

    private fun assertSheetHasNoAd(kind: QuickLogKind) {
        rule.setContent {
            DozelogTheme(darkTheme = false) {
                when (kind) {
                    QuickLogKind.DIAPER -> DiaperSheet({ Instant.EPOCH }, zone, true, {}, {})
                    QuickLogKind.BOTTLE -> BottleSheet(VolumeUnit.ML, null, { Instant.EPOCH }, zone, true, {}, {})
                    QuickLogKind.SOLIDS -> SolidsSheet({ Instant.EPOCH }, zone, true, {}, {})
                    QuickLogKind.NOTE -> NoteSheet({ Instant.EPOCH }, zone, true, {}, {})
                    QuickLogKind.GROWTH -> GrowthEntrySheet(units, state.today, zone, {}, {})
                }
            }
        }
        // The sheet is really on screen, so the check below is not vacuous.
        assertTrue(rule.onAllNodes(androidx.compose.ui.test.hasText("Save").or(androidx.compose.ui.test.hasText("Wet"))).fetchSemanticsNodes().isNotEmpty())
        assertNoAd()
    }

    @Test fun diaperSheetHasNoAd() = assertSheetHasNoAd(QuickLogKind.DIAPER)

    @Test fun bottleSheetHasNoAd() = assertSheetHasNoAd(QuickLogKind.BOTTLE)

    @Test fun solidsSheetHasNoAd() = assertSheetHasNoAd(QuickLogKind.SOLIDS)

    @Test fun noteSheetHasNoAd() = assertSheetHasNoAd(QuickLogKind.NOTE)

    @Test fun growthSheetHasNoAd() = assertSheetHasNoAd(QuickLogKind.GROWTH)

    @Test fun todayAndTheSheetsNeverReferenceAnAdSlotOrAFab() {
        val roots = listOf("src/main/kotlin/com/postpole/dozelog/ui/today", "src/main/kotlin/com/postpole/dozelog/ui/quicklog")
        val banned = listOf("AdBannerSlot", "AdsController", "InterstitialController", "FloatingActionButton", "fab =")
        val hits = roots.flatMap { root ->
            File(root).walkTopDown().filter { it.extension == "kt" }.flatMap { file ->
                val text = file.readText()
                banned.filter { it in text }.map { "${file.name}: $it" }
            }.toList()
        }
        assertTrue("Ad or FAB references on Today or a sheet: $hits", hits.isEmpty())
    }

    private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.onNodeWithTagExists(tag: String) {
        assertEquals(1, onAllNodes(androidx.compose.ui.test.hasTestTag(tag)).fetchSemanticsNodes().size)
    }
}
