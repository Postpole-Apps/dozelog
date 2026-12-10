package com.postpole.dozelog.ui.setup

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import android.content.Context
import com.postpole.dozelog.R
import com.postpole.dozelog.domain.units.UnitPrefs
import com.postpole.dozelog.ui.theme.DozelogTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
class SetupScreenTest {
    @get:Rule val rule = createComposeRule()

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    private fun text(id: Int, vararg args: Any) = context.getString(id, *args)

    private fun show() {
        rule.setContent {
            var state by remember { mutableStateOf(SetupUiState(units = UnitPrefs.forLocale(Locale.US))) }
            DozelogTheme(darkTheme = false, dynamicColor = false) {
                SetupContent(
                    state = state,
                    today = LocalDate.of(2026, 6, 15),
                    is24Hour = true,
                    onName = { state = state.copy(name = it) },
                    onBirthDate = { state = state.copy(birthDate = it) },
                    onVolume = { state = state.copy(units = state.units.copy(volume = it)) },
                    onWeight = { state = state.copy(units = state.units.copy(weight = it)) },
                    onLength = { state = state.copy(units = state.units.copy(length = it)) },
                    onAdultConfirmed = { state = state.copy(adultConfirmed = it) },
                    onStart = {},
                )
            }
        }
    }

    @Test
    fun tappingTheRowTextTogglesTheCheckbox() {
        show()
        rule.onNode(isToggleable()).performScrollTo().assertIsOff()
        rule.onNodeWithText(text(R.string.setup_adult_confirm)).performScrollTo().performClick()
        rule.onNode(isToggleable()).assertIsOn()
        rule.onNodeWithText(text(R.string.setup_adult_hint)).performClick()
        rule.onNode(isToggleable()).assertIsOff()
    }

    @Test
    fun adultRowAndStartButtonAreAtLeast56dp() {
        show()
        rule.onNode(isToggleable()).performScrollTo().assertHeightIsAtLeast(56.dp)
        rule.onNodeWithText(text(R.string.setup_start)).performScrollTo().assertHeightIsAtLeast(56.dp)
    }

    @Test
    fun startIsDisabledUntilTheAdultRowIsChecked() {
        show()
        rule.onNodeWithText(text(R.string.setup_start)).performScrollTo().assertIsNotEnabled()
        rule.onNodeWithText(text(R.string.setup_adult_confirm)).performScrollTo().performClick()
        rule.onNodeWithText(text(R.string.setup_start)).assertIsEnabled()
    }

    @Test
    fun privacyLineAndDisclaimerAreShown() {
        show()
        rule.onNodeWithText("Your data is stored on your device.").assertExists()
        rule.onNodeWithText(text(R.string.disclaimer, text(R.string.app_name))).performScrollTo().assertExists()
    }

    @Test
    fun thereIsNoRestoreButton() {
        show()
        assertEquals(0, rule.onAllNodesWithText("Restore", substring = true, ignoreCase = true).fetchSemanticsNodes().size)
    }
}
