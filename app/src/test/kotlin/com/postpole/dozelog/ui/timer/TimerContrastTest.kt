package com.postpole.dozelog.ui.timer

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import com.postpole.dozelog.ui.theme.DozelogDarkColors
import com.postpole.dozelog.ui.theme.DozelogLightColors
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

/** Every text and background pair the timer screens, Today cards, tiles and notification card add, light and dark. */
class TimerContrastTest {
    private val schemes = mapOf("light" to DozelogLightColors, "dark" to DozelogDarkColors)

    private class Pair(val name: String, val fg: (ColorScheme) -> Color, val bg: (ColorScheme) -> Color)

    @Test fun textPairs_meet_4_5_to_1() {
        check(
            listOf(
                Pair("hero onSurface/surface", { it.onSurface }, { it.surface }),
                Pair("per-side line onSurface/surface", { it.onSurface }, { it.surface }),
                Pair("still-running hint onSurfaceVariant/surface", { it.onSurfaceVariant }, { it.surface }),
                Pair("side circle and Pause onSurface/surfaceContainerHigh", { it.onSurface }, { it.surfaceContainerHigh }),
                Pair("running side, Today card and running tile onPrimaryContainer/primaryContainer", { it.onPrimaryContainer }, { it.primaryContainer }),
                Pair("Stop & save and Start onTertiaryContainer/tertiaryContainer", { it.onTertiaryContainer }, { it.tertiaryContainer }),
                Pair("card Stop button onPrimary/primary", { it.onPrimary }, { it.primary }),
                Pair("card Pause outlined button primary/primaryContainer", { it.primary }, { it.primaryContainer }),
                Pair("notification card text onSurface/surfaceContainerHigh", { it.onSurface }, { it.surfaceContainerHigh }),
                Pair("notification card button onSecondaryContainer/secondaryContainer", { it.onSecondaryContainer }, { it.secondaryContainer }),
            ),
            4.5,
        )
    }

    @Test fun nonTextPairs_meet_3_to_1() {
        check(
            listOf(
                Pair("running side ring primary/primaryContainer", { it.primary }, { it.primaryContainer }),
                Pair("running tile icon onPrimary/primary", { it.onPrimary }, { it.primary }),
                Pair("running tile chip primary/primaryContainer", { it.primary }, { it.primaryContainer }),
                Pair("Night dim icon (on) primary/surface", { it.primary }, { it.surface }),
                Pair("Night dim icon (off) onSurfaceVariant/surface", { it.onSurfaceVariant }, { it.surface }),
            ),
            3.0,
        )
    }

    private fun check(pairs: List<Pair>, minimum: Double) {
        val failures = mutableListOf<String>()
        for ((scheme, colors) in schemes) {
            for (p in pairs) {
                val ratio = contrast(p.fg(colors), p.bg(colors))
                println("$scheme ${p.name} = ${"%.2f".format(ratio)}:1")
                if (ratio < minimum) failures += "$scheme ${p.name} = ${"%.2f".format(ratio)}:1 (needs $minimum:1)"
            }
        }
        assertTrue("Contrast too low:\n" + failures.joinToString("\n"), failures.isEmpty())
    }

    private fun contrast(a: Color, b: Color): Double {
        val la = luminance(a)
        val lb = luminance(b)
        return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
    }

    private fun luminance(c: Color): Double {
        fun channel(v: Float): Double {
            val x = v.toDouble()
            return if (x <= 0.03928) x / 12.92 else ((x + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * channel(c.red) + 0.7152 * channel(c.green) + 0.0722 * channel(c.blue)
    }
}
