package com.postpole.dozelog.ui.history

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import com.postpole.dozelog.data.HOUR
import com.postpole.dozelog.data.MIN
import com.postpole.dozelog.data.T0
import com.postpole.dozelog.data.db.DiaperKind
import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.data.growth
import com.postpole.dozelog.data.logEntry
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

/** T0 is 2027-01-15 08:00 UTC. Locale is en-US, 24 h clock. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h2000dp")
class HistoryScreenTest {
    @get:Rule val rule = createComposeRule()

    private val units = UnitPrefs(VolumeUnit.ML, WeightUnit.KG, LengthUnit.CM)

    private fun show(
        state: HistoryState,
        onEdit: (HistoryItem) -> Unit = {},
        onDelete: (HistoryItem) -> Unit = {},
        onLogAgain: (HistoryItem) -> Unit = {},
    ) = rule.setContent {
        DozelogTheme(darkTheme = false) {
            HistoryContent(state, ZoneOffset.UTC, PaddingValues(), onEdit, onDelete, onLogAgain = onLogAgain)
        }
    }

    private fun stateOf(vararg entries: com.postpole.dozelog.data.db.LogEntry, growth: List<com.postpole.dozelog.data.db.GrowthEntry> = emptyList()) =
        HistoryState(loaded = true, days = buildHistoryDays(entries.toList(), emptyList(), growth, ZoneOffset.UTC), units = units)

    @Test
    fun rowsRenderForEveryEntryType() {
        show(
            stateOf(
                logEntry("breast", type = EntryType.BREAST, startAt = T0 - HOUR, endAt = T0 - 40 * MIN),
                logEntry("bottle", type = EntryType.BOTTLE, startAt = T0, amountMl = 120.0),
                logEntry("pump", type = EntryType.PUMP, startAt = T0 - 2 * HOUR, endAt = T0 - 105 * MIN, amountMl = 90.0),
                logEntry("sleep", type = EntryType.SLEEP, startAt = T0 - 6 * HOUR, endAt = T0 - 3 * HOUR - 30 * MIN),
                logEntry("diaper", type = EntryType.DIAPER, startAt = T0 + 10 * MIN).copy(diaperKind = DiaperKind.WET),
                logEntry("solids", type = EntryType.SOLIDS, startAt = T0 + 20 * MIN).copy(solidsText = "Banana", solidsAmount = 2.0, solidsUnit = "g"),
                logEntry("note", type = EntryType.NOTE, startAt = T0 + 30 * MIN).copy(note = "Slept well"),
                growth = listOf(growth("g").copy(measuredAt = T0 + 40 * MIN)),
            ),
        )
        listOf(
            "07:00–07:20 · 20m",
            "08:00 · 120 ml",
            "06:00–06:15 · 15m · 90 ml",
            "02:00–04:30 · 2h 30m",
            "08:10 · Wet",
            "08:20 · Banana, 2 g",
            "08:30 · Slept well",
            "08:40 · 3.50 kg · Length 50.0 cm · Head size 35.0 cm",
        ).forEach { summary -> rule.onNodeWithText(summary).assertExists() }
        listOf("Breastfeed", "Bottle", "Pump", "Sleep", "Diaper", "Solids", "Note", "Growth").forEach { title ->
            assertEquals(title, 1, rule.onAllNodesWithText(title).fetchSemanticsNodes().size)
        }
        // Two feeds and 2h 30m of sleep that day.
        rule.onNodeWithText("Feeds 2 · Sleep 2h 30m").assertExists()
    }

    @Test
    fun rowsAreOneLabelledItemWithEditDeleteAndLogAgainActions() {
        show(stateOf(logEntry("bottle", type = EntryType.BOTTLE, startAt = T0, amountMl = 120.0)))
        val node = rule.onNodeWithContentDescription("Bottle, 08:00, 120 ml").assertExists().fetchSemanticsNode()
        val labels = node.config[androidx.compose.ui.semantics.SemanticsActions.CustomActions].map { it.label }
        assertEquals(listOf("Edit", "Log again", "Delete"), labels)
    }

    @Test
    fun emptyStateWhenThereAreNoEntries() {
        show(stateOf())
        rule.onNodeWithText("No entries yet").assertExists()
        rule.onNodeWithText("Log something on Today and it will show up here.").assertExists()
    }

    @Test
    fun tappingAnEditableRowAsksToEditItAndAMenuDeletes() {
        var edited: String? = null
        var deleted: String? = null
        show(
            stateOf(logEntry("bottle", type = EntryType.BOTTLE, startAt = T0, amountMl = 120.0)),
            onEdit = { edited = it.id },
            onDelete = { deleted = it.id },
        )
        rule.onNodeWithText("08:00 · 120 ml").performClick()
        assertEquals("bottle", edited)

        rule.onAllNodesWithContentDescription("More options").onFirst().performClick()
        rule.onNodeWithText("Delete").performClick()
        assertEquals("bottle", deleted)
    }

    @Test
    fun longPressingARepeatableRowLogsItAgainWithoutEditing() {
        var edited = false
        val logged = mutableListOf<String>()
        show(
            stateOf(
                logEntry("bottle", type = EntryType.BOTTLE, startAt = T0, amountMl = 120.0),
                logEntry("feed", type = EntryType.BREAST, startAt = T0 - HOUR, endAt = T0 - 40 * MIN),
            ),
            onEdit = { edited = true },
            onLogAgain = { logged += it.id },
        )
        rule.onNodeWithText("08:00 · 120 ml").performTouchInput { longClick() }
        assertEquals(listOf("bottle"), logged)
        assertEquals(false, edited)

        // Timer-type rows have no long-press action.
        rule.onNodeWithText("07:00–07:20 · 20m").performTouchInput { longClick() }
        assertEquals(listOf("bottle"), logged)
    }

    @Test
    fun aRunningTimerRowIsNeitherEditableNorDeletable() {
        var edited = false
        show(stateOf(logEntry("run", type = EntryType.BREAST, startAt = T0 - 5 * MIN, endAt = null)), onEdit = { edited = true })
        rule.onNodeWithText("07:55 – Running").performClick()
        assertEquals(false, edited)
        assertEquals(0, rule.onAllNodesWithContentDescription("More options").fetchSemanticsNodes().size)
    }

    @Test
    fun historySourcesNeverReferenceTheBannerSlot() {
        val offenders = java.io.File("src/main/kotlin/com/postpole/dozelog/ui/history").walkTopDown()
            .filter { it.extension == "kt" && it.readText().contains("AdBannerSlot") }.toList()
        assertEquals(emptyList<java.io.File>(), offenders)
    }

    @Test
    fun selectingAFilterChangesTheRowsAndTheEmptyStateClearsBack() {
        val entries = listOf(
            logEntry("diaper", type = EntryType.DIAPER, startAt = T0).copy(diaperKind = DiaperKind.WET),
            logEntry("bottle", type = EntryType.BOTTLE, startAt = T0 - HOUR, amountMl = 120.0),
        )
        rule.setContent {
            DozelogTheme(darkTheme = false) {
                var filter by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(com.postpole.dozelog.domain.history.HistoryFilter.ALL) }
                val shown = com.postpole.dozelog.domain.history.filterHistory(entries, emptyList(), filter, "", true, T0)
                val state = HistoryState(
                    loaded = true,
                    days = buildHistoryDays(shown.entries, emptyList(), shown.growth, ZoneOffset.UTC, entries),
                    units = units,
                    filter = filter,
                )
                androidx.compose.foundation.layout.Column {
                    HistoryFilterBar(filter, "", false, { filter = it }, {}, {})
                    HistoryContent(
                        state, ZoneOffset.UTC, PaddingValues(), {}, {},
                        onClearFilters = { filter = com.postpole.dozelog.domain.history.HistoryFilter.ALL },
                    )
                }
            }
        }
        rule.onNodeWithText("08:00 · Wet").assertExists()
        rule.onNodeWithText("07:00 · 120 ml").assertExists()

        rule.onNodeWithText("Diapers").performClick()
        rule.onNodeWithText("08:00 · Wet").assertExists()
        rule.onNodeWithText("07:00 · 120 ml").assertDoesNotExist()

        rule.onNodeWithText("Sleep").performClick()
        rule.onNodeWithText("No matching entries").assertExists()
        rule.onNodeWithText("Clear filters").performClick()
        rule.onNodeWithText("07:00 · 120 ml").assertExists()
    }
}
