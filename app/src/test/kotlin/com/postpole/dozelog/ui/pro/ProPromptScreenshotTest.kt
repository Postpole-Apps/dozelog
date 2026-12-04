package com.postpole.dozelog.ui.pro

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.postpole.dozelog.ads.ProTrigger
import com.postpole.dozelog.ui.theme.DozelogTheme
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Renders the Pro sheet content and the growth card in light and dark and writes PNGs to
 * `app/build/screenshots/`. The activity's decor view is drawn into a bitmap directly,
 * because `captureToImage` times out under Robolectric.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w412dp-h915dp-xhdpi")
class ProPromptScreenshotTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val counts = List(30) { (it % 5) + 1 }

    private fun capture(name: String, content: @Composable () -> Unit) {
        compose.setContent { content() }
        compose.waitForIdle()
        val view: View = compose.activity.window.decorView
        val width = view.width.coerceAtLeast(1)
        val height = view.height.coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)
        view.draw(canvas)
        val dir = File("build/screenshots").apply { mkdirs() }
        val file = File(dir, "$name.png")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue("$name.png is empty", file.length() > 0)
    }

    @Test fun sheet_light() = capture("sheet_light") {
        DozelogTheme(darkTheme = false) {
            Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
                ProPromptSheetContent("TEST_PRICE", counts, onCta = {}, onDismiss = {})
            }
        }
    }

    @Test fun sheet_dark() = capture("sheet_dark") {
        DozelogTheme(darkTheme = true) {
            Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
                ProPromptSheetContent("TEST_PRICE", counts, onCta = {}, onDismiss = {})
            }
        }
    }

    @Test fun card_light() = capture("card_light") {
        DozelogTheme(darkTheme = false) {
            ProPromptCard(ProTrigger.GROWTH_LOGGED, "TEST_PRICE", onCta = {}, onDismiss = {}, trendsPreviewCounts = null)
        }
    }

    @Test fun card_dark() = capture("card_dark") {
        DozelogTheme(darkTheme = true) {
            ProPromptCard(ProTrigger.GROWTH_LOGGED, "TEST_PRICE", onCta = {}, onDismiss = {}, trendsPreviewCounts = null)
        }
    }
}
