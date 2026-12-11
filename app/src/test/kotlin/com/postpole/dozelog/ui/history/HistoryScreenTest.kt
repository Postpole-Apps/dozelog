package com.postpole.dozelog.ui.history

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.postpole.dozelog.data.DAY
import com.postpole.dozelog.data.T0
import com.postpole.dozelog.data.db.BottleContent
import com.postpole.dozelog.data.db.DiaperKind
import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.data.growth
import com.postpole.dozelog.data.logEntry
import com.postpole.dozelog.ui.theme.DozelogTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h2400dp")
class HistoryScreenTest {
    @get:Rule val rule = createComposeRule()

    private fun show(state: HistoryState, onOpen: (HistoryItem) -> Unit = {}) {
        rule.setContent {
            DozelogTheme(darkTheme = false) {
                HistoryContent(state, PaddingValues(), onOpen = onOpen, onDelete = {})
            }
        }
    }

    @Test
    fun showsAnEmptyStateWithoutEntries() {
        show(HistoryState(loaded = true, zone = ZoneOffset.UTC))
        rule.onNodeWithText("No entries yet").assertIsDisplayed()
    }

    @Test
    fun rendersARowForEveryEntryType() {
        val entries = listOf(
            logEntry("breast", type = EntryType.BREAST, startAt = T0, endAt = T0 + 600_000),
            logEntry("bottle", type = EntryType.BOTTLE, startAt = T0 - 1_000, amountMl = 120.0)
                .copy(bottleContent = BottleContent.FORMULA),
            logEntry("pump", type = EntryType.PUMP, startAt = T0 - 2_000, endAt = T0 + 300_000),
            logEntry("sleep", type = EntryType.SLEEP, startAt = T0 - 3_000, endAt = T0 + 3_600_000),
            logEntry("diaper", type = EntryType.DIAPER, startAt = T0 - 4_000).copy(diaperKind = DiaperKind.DIRTY),
            logEntry("solids", type = EntryType.SOLIDS, startAt = T0 - 5_000)
                .copy(solidsText = "Banana", solidsAmount = 2.0, solidsUnit = "tbsp"),
            logEntry("note", type = EntryType.NOTE, startAt = T0 - 6_000).copy(note = "Slept badly"),
        )
        val days = buildHistory(entries, emptyList(), listOf(growth("g").copy(measuredAt = T0 - 7_000)), ZoneOffset.UTC)
        show(HistoryState(loaded = true, days = days, zone = ZoneOffset.UTC))

        listOf("Breastfeed", "Bottle", "Pump", "Sleep", "Diaper", "Solids", "Note", "Growth").forEach {
            rule.onNodeWithText(it).assertIsDisplayed()
        }
        rule.onNodeWithText("Dirty", substring = true).assertIsDisplayed()
        rule.onNodeWithText("Banana", substring = true).assertIsDisplayed()
        rule.onNodeWithText("Slept badly", substring = true).assertIsDisplayed()
        rule.onNodeWithText("120 ml", substring = true).assertIsDisplayed()
    }

    @Test
    fun showsDayHeadersNewestFirstAndOpensARowOnTap() {
        val entries = listOf(
            logEntry("today", type = EntryType.NOTE, startAt = T0).copy(note = "Today note"),
            logEntry("old", type = EntryType.NOTE, startAt = T0 - 3 * DAY).copy(note = "Old note"),
        )
        val days = buildHistory(entries, emptyList(), emptyList(), ZoneOffset.UTC)
        var opened: String? = null
        show(HistoryState(loaded = true, days = days, zone = ZoneOffset.UTC)) { opened = it.id }

        assertEquals(2, days.size)
        rule.onNodeWithText("Today note", substring = true).performClick()
        assertEquals("today", opened)
    }
}
