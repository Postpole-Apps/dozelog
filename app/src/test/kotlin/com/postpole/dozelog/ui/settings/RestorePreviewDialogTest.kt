package com.postpole.dozelog.ui.settings

import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.postpole.dozelog.R
import com.postpole.dozelog.data.BackupPreview
import com.postpole.dozelog.data.PreviewResult
import com.postpole.dozelog.data.RestoreFailure
import com.postpole.dozelog.ui.theme.DozelogTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
class RestorePreviewDialogTest {
    @get:Rule val rule = createComposeRule()

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private fun text(id: Int) = context.getString(id)

    private var restores = 0
    private var cancels = 0

    private val preview = BackupPreview(
        babyNames = listOf("Mia", "Leo"),
        entries = 120,
        growth = 4,
        firstEntryDay = LocalDate.of(2026, 1, 3),
        lastEntryDay = LocalDate.of(2026, 11, 20),
        latestChangeAt = 1_790_000_000_000L,
        activeBabiesNow = 0,
        activeBabiesAfter = 2,
    )

    private fun show(state: RestorePreviewState, fontScale: Float) {
        rule.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, fontScale)) {
                DozelogTheme(darkTheme = false, dynamicColor = false) {
                    RestorePreviewDialog(state, onRestore = { restores++ }, onCancel = { cancels++ })
                }
            }
        }
    }

    @Test fun readableWithBigButtonsAtFontScale2() {
        show(RestorePreviewState(PreviewResult.Ready(preview), overFreeLimit = true), 2.0f)
        rule.onNodeWithText("Mia").assertIsDisplayed()
        rule.onNodeWithText(text(R.string.restore_preview_title)).assertIsDisplayed()
        rule.onNodeWithText(text(R.string.restore_preview_restore))
            .assertIsDisplayed().assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
        rule.onNodeWithText(text(R.string.restore_preview_cancel))
            .assertIsDisplayed().assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
    }

    @Test fun restoreAndCancelCallBack() {
        show(RestorePreviewState(PreviewResult.Ready(preview), overFreeLimit = false), 1.0f)
        rule.onNodeWithText(text(R.string.restore_preview_explain)).assertIsDisplayed()
        rule.onNodeWithText(text(R.string.restore_preview_cancel)).performClick()
        assertEquals(1, cancels)
        assertEquals(0, restores)
        rule.onNodeWithText(text(R.string.restore_preview_restore)).performClick()
        assertEquals(1, restores)
    }

    @Test fun rejectedFileShowsItsMessageAndOnlyOk() {
        show(RestorePreviewState(PreviewResult.Failed(RestoreFailure.WRONG_APP), overFreeLimit = false), 2.0f)
        rule.onNodeWithText(text(R.string.restore_backup_wrong_app)).assertIsDisplayed()
        rule.onNodeWithText(text(R.string.restore_preview_ok))
            .assertIsDisplayed().assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(1, cancels)
        assertEquals(0, restores)
        rule.onNodeWithText(text(R.string.restore_preview_restore)).assertDoesNotExist()
    }
}
