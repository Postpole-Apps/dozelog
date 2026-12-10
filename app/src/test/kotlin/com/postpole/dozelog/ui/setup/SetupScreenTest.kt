package com.postpole.dozelog.ui.setup

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import com.postpole.dozelog.ui.theme.DozelogTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
class SetupScreenTest {
    @get:Rule val rule = createComposeRule()

    private fun show() = rule.setContent {
        var state by remember { mutableStateOf(SetupUiState()) }
        DozelogTheme(darkTheme = false, dynamicColor = false) {
            SetupContent(
                state = state,
                today = LocalDate.of(2026, 12, 10),
                onName = { state = state.copy(name = it) },
                onBirthDate = { state = state.copy(birthDate = it) },
                onVolume = { state = state.copy(volume = it) },
                onWeight = { state = state.copy(weight = it) },
                onLength = { state = state.copy(length = it) },
                onAdultConfirmed = { state = state.copy(adultConfirmed = it) },
                onStart = {},
            )
        }
    }

    @Test fun tappingTheRowTextTogglesTheCheckbox() {
        show()
        val row = rule.onNodeWithTag(SETUP_ADULT_ROW_TAG)
        row.performScrollTo().assertIsOff()
        rule.onNodeWithText("I'm 18 or older and I look after this baby.").performScrollTo().performClick()
        row.assertIsOn()
        rule.onNodeWithText("I'm 18 or older and I look after this baby.").performClick()
        row.assertIsOff()
    }

    @Test fun rowAndButtonAreAtLeast56dp() {
        show()
        rule.onNodeWithTag(SETUP_ADULT_ROW_TAG).performScrollTo().assertHeightIsAtLeast(56.dp)
        rule.onNodeWithTag(SETUP_CTA_TAG).performScrollTo().assertHeightIsAtLeast(56.dp)
    }

    @Test fun startIsDisabledUntilTheRowIsChecked() {
        show()
        rule.onNodeWithTag(SETUP_CTA_TAG).performScrollTo().assertIsNotEnabled()
        rule.onNodeWithTag(SETUP_ADULT_ROW_TAG).performScrollTo().performClick()
        rule.onNodeWithTag(SETUP_CTA_TAG).assertIsEnabled()
    }

    @Test fun privacyLineAndDisclaimerAreShown() {
        show()
        rule.onNodeWithText("Your data is stored on your device.").assertExists()
        rule.onNodeWithText("record-keeping tool", substring = true).performScrollTo().assertExists()
    }

    @Test fun thereIsNoRestoreButton() {
        show()
        rule.onAllNodes(hasText("restore", substring = true, ignoreCase = true)).assertCountEquals(0)
    }
}
