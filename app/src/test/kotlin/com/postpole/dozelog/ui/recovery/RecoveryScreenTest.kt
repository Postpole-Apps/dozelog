package com.postpole.dozelog.ui.recovery

import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.test.core.app.ApplicationProvider
import android.content.Context
import com.postpole.dozelog.R
import com.postpole.dozelog.ui.theme.DozelogTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RecoveryScreenTest {
    @get:Rule val rule = createComposeRule()

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private fun text(id: Int) = when (id) {
        R.string.recovery_message -> context.getString(id, context.getString(R.string.app_name))
        else -> context.getString(id)
    }

    private var tryAgain = 0
    private var restore = 0
    private var fresh = 0

    private fun show(fontScale: Float) {
        rule.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, fontScale)) {
                DozelogTheme(darkTheme = false, dynamicColor = false) {
                    RecoveryScreen(
                        state = RecoveryUiState(),
                        onTryAgain = { tryAgain++ },
                        onRestore = { restore++ },
                        onStartFresh = { fresh++ },
                    )
                }
            }
        }
    }

    @Test fun threeActionsAreReachableAtFontScale2() {
        show(2.0f)
        rule.onNodeWithText(text(R.string.recovery_message)).assertIsDisplayed()
        rule.onNodeWithText(text(R.string.recovery_try_again)).performScrollTo().performClick()
        rule.onNodeWithText(text(R.string.recovery_restore)).performScrollTo().performClick()
        rule.onNodeWithText(text(R.string.recovery_start_fresh)).performScrollTo().assertIsDisplayed()
        assertEquals(1, tryAgain)
        assertEquals(1, restore)
    }

    @Test fun startFreshAsksFirstAndSaysNothingIsDeleted() {
        show(1.0f)
        rule.onNodeWithText(text(R.string.recovery_start_fresh)).performScrollTo().performClick()
        assertEquals(0, fresh)
        rule.onNodeWithText(text(R.string.recovery_confirm_message)).assertIsDisplayed()
        rule.onNodeWithText(text(R.string.recovery_confirm_cancel)).performClick()
        assertEquals(0, fresh)

        rule.onNodeWithText(text(R.string.recovery_start_fresh)).performScrollTo().performClick()
        rule.onNodeWithText(text(R.string.recovery_confirm_yes)).performClick()
        assertEquals(1, fresh)
    }
}
