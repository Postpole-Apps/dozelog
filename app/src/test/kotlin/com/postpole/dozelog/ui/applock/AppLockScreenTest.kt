package com.postpole.dozelog.ui.applock

import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.postpole.dozelog.R
import com.postpole.dozelog.ui.theme.DozelogTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AppLockScreenTest {
    @get:Rule val rule = createComposeRule()

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    private fun show(fontScale: Float = 1f, onUnlock: () -> Unit = {}) {
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                DozelogTheme(darkTheme = false, dynamicColor = false) { AppLockScreen(onUnlock = onUnlock) }
            }
        }
    }

    @Test fun showsOnlyTheAppNameAndUnlock() {
        show()
        rule.onNodeWithText("Emma").assertDoesNotExist()
        rule.onNodeWithText(context.getString(R.string.app_name)).assertExists()
        rule.onNodeWithText(context.getString(R.string.app_lock_unlock)).assertExists()
    }

    @Test fun unlockIsAtLeast48dpAtFontScale2() {
        show(fontScale = 2f)
        rule.onNodeWithText(context.getString(R.string.app_lock_unlock)).assertHeightIsAtLeast(48.dp)
    }

    @Test fun promptsOnceWhenShownAndAgainOnEveryTap() {
        var calls = 0
        show(onUnlock = { calls++ })
        rule.waitForIdle()
        assertEquals(1, calls)
        rule.onNodeWithText(context.getString(R.string.app_lock_unlock)).performClick()
        assertEquals(2, calls)
    }
}
