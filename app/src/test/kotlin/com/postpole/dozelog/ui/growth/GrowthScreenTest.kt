package com.postpole.dozelog.ui.growth

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.postpole.dozelog.data.DAY
import com.postpole.dozelog.data.T0
import com.postpole.dozelog.data.growth
import com.postpole.dozelog.domain.units.LengthUnit
import com.postpole.dozelog.domain.units.UnitPrefs
import com.postpole.dozelog.domain.units.VolumeUnit
import com.postpole.dozelog.domain.units.WeightUnit
import com.postpole.dozelog.ui.theme.DozelogTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.ZoneOffset

/** T0 is 2027-01-15 08:00 UTC. Locale is en-US. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h2000dp")
class GrowthScreenTest {
    @get:Rule val rule = createComposeRule()

    private fun show(
        state: GrowthState,
        onAdd: () -> Unit = {},
        onEdit: (GrowthRow) -> Unit = {},
        onDelete: (GrowthRow) -> Unit = {},
    ) = rule.setContent {
        DozelogTheme(darkTheme = false) {
            GrowthContent(state, ZoneOffset.UTC, PaddingValues(), onAdd, onEdit, onDelete)
        }
    }

    private fun stateOf(weight: WeightUnit = WeightUnit.KG, length: LengthUnit = LengthUnit.CM) = GrowthState(
        loaded = true,
        rows = buildGrowthRows(
            listOf(
                growth("old").copy(measuredAt = T0 - DAY, weightG = 3250.0, lengthMm = 500.0, headMm = null),
                growth("new").copy(measuredAt = T0, weightG = 3500.0, lengthMm = 520.0, headMm = 350.0, note = "Checkup"),
            ),
        ),
        units = UnitPrefs(VolumeUnit.ML, weight, length),
    )

    @Test
    fun emptyStateShowsTheExistingCopyAndTheAddButton() {
        var added = false
        show(GrowthState(loaded = true), onAdd = { added = true })
        rule.onNodeWithText("No measurements yet").assertExists()
        rule.onNodeWithText("Add weight, length or head size after a checkup.").assertExists()
        rule.onNodeWithText("Add measurement", useUnmergedTree = true).performClick()
        assertEquals(true, added)
    }

    @Test
    fun rowsShowDateValuesDeltasAndNoteInPreferredUnits() {
        show(stateOf())
        rule.onNodeWithText("Jan 15, 2027").assertExists()
        rule.onNodeWithText("Weight 3.50 kg (+0.25 kg)").assertExists()
        rule.onNodeWithText("Length 52.0 cm (+2.0 cm)").assertExists()
        // No earlier head size, so no delta.
        rule.onNodeWithText("Head size 35.0 cm").assertExists()
        rule.onNodeWithText("Checkup").assertExists()
        // The oldest row has nothing before it.
        rule.onNodeWithText("Weight 3.25 kg").assertExists()
    }

    @Test
    fun unitsFollowSettings() {
        show(stateOf(WeightUnit.G, LengthUnit.IN))
        rule.onNodeWithText("Weight 3,500 g (+250 g)").assertExists()
        rule.onNodeWithText("Length 20.5 in (+0.8 in)").assertExists()
    }

    @Test
    fun tappingARowEditsItAndTheMenuDeletes() {
        var edited: String? = null
        var deleted: String? = null
        show(stateOf(), onEdit = { edited = it.entry.id }, onDelete = { deleted = it.entry.id })
        rule.onNodeWithText("Weight 3.50 kg (+0.25 kg)").performClick()
        assertEquals("new", edited)

        rule.onAllNodesWithContentDescription("More options").onFirst().performClick()
        rule.onNodeWithText("Delete").performClick()
        assertEquals("new", deleted)
    }

    @Test
    fun rowsAreOneLabelledItemWithEditAndDeleteActions() {
        var edited: String? = null
        var deleted: String? = null
        show(stateOf(), onEdit = { edited = it.entry.id }, onDelete = { deleted = it.entry.id })
        val description = "Jan 15, 2027, Weight 3.50 kg (+0.25 kg), Length 52.0 cm (+2.0 cm), Head size 35.0 cm, Checkup"
        val node = rule.onNodeWithContentDescription(description).assertExists().fetchSemanticsNode()
        val actions = node.config[SemanticsActions.CustomActions]
        assertEquals(listOf("Edit", "Delete"), actions.map { it.label })
        rule.runOnUiThread { actions.first { it.label == "Edit" }.action() }
        rule.runOnUiThread { actions.first { it.label == "Delete" }.action() }
        assertEquals("new", edited)
        assertEquals("new", deleted)
    }

    @Test
    fun rowDescriptionFollowsTheUserUnits() {
        show(stateOf(WeightUnit.G, LengthUnit.IN))
        rule.onNodeWithContentDescription("Jan 15, 2027, Weight 3,500 g (+250 g), Length 20.5 in (+0.8 in), Head size 13.8 in, Checkup")
            .assertExists()
    }
}
