package com.postpole.dozelog.ui.pro

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import com.postpole.dozelog.ui.theme.DozelogDarkColors
import com.postpole.dozelog.ui.theme.DozelogDarkExtendedColors
import com.postpole.dozelog.ui.theme.DozelogExtendedColors
import com.postpole.dozelog.ui.theme.DozelogLightColors
import com.postpole.dozelog.ui.theme.DozelogLightExtendedColors
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

/** WCAG contrast of every text, icon and chart colour pair the Pro sheet and card draw, in both themes. */
class ProPromptContrastTest {
    private class Pair(
        val name: String,
        val fg: (ColorScheme, DozelogExtendedColors) -> Color,
        val bg: (ColorScheme, DozelogExtendedColors) -> Color,
    )

    private val text = listOf(
        Pair("sheet title/body: onSurface on surfaceContainerLow", { s, _ -> s.onSurface }, { s, _ -> s.surfaceContainerLow }),
        Pair("sheet subtitle: onSurfaceVariant on surfaceContainerLow", { s, _ -> s.onSurfaceVariant }, { s, _ -> s.surfaceContainerLow }),
        Pair("card title: onSurface on surfaceContainerHigh", { s, _ -> s.onSurface }, { s, _ -> s.surfaceContainerHigh }),
        Pair("card body: onSurfaceVariant on surfaceContainerHigh", { s, _ -> s.onSurfaceVariant }, { s, _ -> s.surfaceContainerHigh }),
        Pair("filled CTA: onPrimary on primary", { s, _ -> s.onPrimary }, { s, _ -> s.primary }),
        Pair("tonal CTA: onSecondaryContainer on secondaryContainer", { s, _ -> s.onSecondaryContainer }, { s, _ -> s.secondaryContainer }),
        Pair("Not now (sheet): primary on surfaceContainerLow", { s, _ -> s.primary }, { s, _ -> s.surfaceContainerLow }),
        Pair("Not now (card): primary on surfaceContainerHigh", { s, _ -> s.primary }, { s, _ -> s.surfaceContainerHigh }),
    )

    private val nonText = listOf(
        Pair("benefit icon: onSecondaryContainer on secondaryContainer", { s, _ -> s.onSecondaryContainer }, { s, _ -> s.secondaryContainer }),
        Pair("close icon: onSurface on surfaceContainerHigh", { s, _ -> s.onSurface }, { s, _ -> s.surfaceContainerHigh }),
        Pair("close icon: onSurface on surfaceContainerLow", { s, _ -> s.onSurface }, { s, _ -> s.surfaceContainerLow }),
        Pair("preview bars: chartBar on surfaceContainerLow", { _, e -> e.chartBar }, { s, _ -> s.surfaceContainerLow }),
        Pair("drag handle: onSurfaceVariant on surfaceContainerLow", { s, _ -> s.onSurfaceVariant }, { s, _ -> s.surfaceContainerLow }),
    )

    private val themes = mapOf(
        "light" to (DozelogLightColors to DozelogLightExtendedColors),
        "dark" to (DozelogDarkColors to DozelogDarkExtendedColors),
    )

    private fun check(pairs: List<Pair>, minimum: Double) {
        val failures = mutableListOf<String>()
        for ((theme, schemes) in themes) {
            for (p in pairs) {
                val ratio = contrast(p.fg(schemes.first, schemes.second), p.bg(schemes.first, schemes.second))
                println("CONTRAST $theme | ${p.name} | ${"%.2f".format(ratio)}:1")
                if (ratio < minimum) failures += "$theme ${p.name} = ${"%.2f".format(ratio)}:1 (needs $minimum:1)"
            }
        }
        assertTrue("Contrast too low:\n" + failures.joinToString("\n"), failures.isEmpty())
    }

    @Test fun text_meets_4_5_to_1() = check(text, 4.5)

    @Test fun iconsAndChart_meet_3_to_1() = check(nonText, 3.0)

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
