package com.postpole.dozelog.ui.today

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import com.postpole.dozelog.ui.theme.DozelogTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** No `cd_ad` ("Advertisement") node on Today or on any sheet, and no AdBannerSlot in their sources. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h1400dp")
class NoAdsOnTodayTest {
    @get:Rule val rule = createComposeRule()

    @get:Rule val tmp = TemporaryFolder()

    private var harness: TodayHarness? = null

    @After fun tearDown() = harness?.close() ?: Unit

    private fun noAd() =
        assertEquals(0, rule.onAllNodesWithContentDescription("Advertisement").fetchSemanticsNodes().size)

    /** Shows Today, checks it, opens the sheet of [tile], waits for [marker] and checks again. */
    private fun checkSheet(tile: String?, marker: String?) {
        val h = TodayHarness(tmp.newFolder(), unconfinedMain = false).also { harness = it }
        h.addBaby()
        rule.setContent {
            DozelogTheme(darkTheme = false) {
                TodayScreen(PaddingValues(), onOpenPro = {}, showProPrompts = false, viewModel = h.vm)
            }
        }
        rule.waitUntil(TIMEOUT_MS) { rule.onAllNodesWithText("Quick log".uppercase()).fetchSemanticsNodes().isNotEmpty() }
        noAd()
        if (tile != null && marker != null) {
            rule.onNode(hasClickAction() and hasText(tile)).performClick()
            rule.waitUntil(TIMEOUT_MS) { rule.onAllNodesWithText(marker).fetchSemanticsNodes().isNotEmpty() }
            noAd()
        }
    }

    @Test fun today() = checkSheet(null, null)

    @Test fun bottleSheet() = checkSheet("Bottle", "Save")

    @Test fun diaperSheet() = checkSheet("Diaper", "Wet")

    @Test fun solidsSheet() = checkSheet("Solids", "Save")

    @Test fun noteSheet() = checkSheet("Note", "Save")

    @Test fun growthSheet() = checkSheet("Growth", "Save")

    @Test
    fun todaySourcesNeverReferenceTheBannerSlot() {
        val root = File("src/main/kotlin/com/postpole/dozelog/ui")
        val offenders = listOf("today", "quicklog").flatMap { dir ->
            File(root, dir).walkTopDown().filter { it.extension == "kt" && it.readText().contains("AdBannerSlot") }.toList()
        }
        assertTrue("AdBannerSlot used in: $offenders", offenders.isEmpty())
    }

    private companion object {
        const val TIMEOUT_MS = 15_000L
    }
}
