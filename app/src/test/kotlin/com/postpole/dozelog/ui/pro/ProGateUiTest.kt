package com.postpole.dozelog.ui.pro

import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.postpole.dozelog.ui.babies.FreeLimitContent
import com.postpole.dozelog.ui.theme.DozelogTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** A Pro-gated action: free users get the prompt and never the action; Pro users get the action. */
@RunWith(RobolectricTestRunner::class)
class ProGateUiTest {
    @get:Rule val rule = createComposeRule()

    private var upgrades = 0
    private var actions = 0

    private fun show(isPro: Boolean) = rule.setContent {
        DozelogTheme(darkTheme = false) {
            ProGate(isPro = isPro, onUpgrade = { upgrades++ }) {
                Button(onClick = { actions++ }) { Text("Export PDF") }
            }
        }
    }

    @Test
    fun freeUserSeesThePromptAndNotTheAction() {
        show(isPro = false)
        rule.onNodeWithText("This feature is part of Pro.").assertIsDisplayed()
        rule.onNodeWithText("Export PDF").assertDoesNotExist()
    }

    @Test
    fun freeUserTappingUpgradeOpensProAndNeverRunsTheAction() {
        show(isPro = false)
        rule.onNodeWithText("Upgrade to Pro").performClick()
        assertEquals(1, upgrades)
        assertEquals(0, actions)
    }

    @Test
    fun proUserSeesTheActionAndNoPrompt() {
        show(isPro = true)
        rule.onNodeWithText("This feature is part of Pro.").assertDoesNotExist()
        rule.onNodeWithText("Upgrade to Pro").assertDoesNotExist()
        rule.onNodeWithText("Export PDF").performClick()
        assertEquals(1, actions)
        assertEquals(0, upgrades)
    }

    @Test
    fun freeLimitSheetButtonsEachFireTheirOwnCallback() {
        val calls = mutableListOf<String>()
        rule.setContent {
            DozelogTheme(darkTheme = false) {
                FreeLimitContent(
                    price = "TEST_PRICE",
                    onGetPro = { calls += "pro" },
                    onArchive = { calls += "archive" },
                    onNotNow = { calls += "notNow" },
                )
            }
        }
        rule.onNodeWithText("Get Pro · TEST_PRICE").performClick()
        rule.onNodeWithText("Archive a baby").performClick()
        rule.onNodeWithText("Not now").performClick()
        assertEquals(listOf("pro", "archive", "notNow"), calls)
    }
}
