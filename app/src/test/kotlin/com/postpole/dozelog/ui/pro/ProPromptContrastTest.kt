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

/** Every text and background pair the Pro sheet and card use, in both themes. Ratios are printed. */
class ProPromptContrastTest {
    private class Theme(val name: String, val colors: ColorScheme, val extended: DozelogExtendedColors)

    private val themes = listOf(
        Theme("light", DozelogLightColors, DozelogLightExtendedColors),
        Theme("dark", DozelogDarkColors, DozelogDarkExtendedColors),
    )

    private class Pair(val name: String, val fg: (Theme) -> Color, val bg: (Theme) -> Color)

    private fun check(minimum: Double, pairs: List<Pair>) {
        val failures = mutableListOf<String>()
        for (theme in themes) {
            for (pair in pairs) {
                val ratio = contrast(pair.fg(theme), pair.bg(theme))
                println("${theme.name} ${pair.name} = ${"%.2f".format(ratio)}:1")
                if (ratio < minimum) failures += "${theme.name} ${pair.name} = ${"%.2f".format(ratio)}:1"
            }
        }
        assertTrue("Contrast too low (needs $minimum:1):\n" + failures.joinToString("\n"), failures.isEmpty())
    }

    @Test fun text_meets_4_5_to_1() = check(
        4.5,
        listOf(
            Pair("sheet title and benefits: onSurface on surfaceContainerLow", { it.colors.onSurface }, { it.colors.surfaceContainerLow }),
            Pair("sheet subtitle and preview label: onSurfaceVariant on surfaceContainerLow", { it.colors.onSurfaceVariant }, { it.colors.surfaceContainerLow }),
            Pair("sheet Get Pro: onPrimary on primary", { it.colors.onPrimary }, { it.colors.primary }),
            Pair("sheet Not now: primary on surfaceContainerLow", { it.colors.primary }, { it.colors.surfaceContainerLow }),
            Pair("card title and body: onSurface on surfaceContainerHigh", { it.colors.onSurface }, { it.colors.surfaceContainerHigh }),
            Pair("card preview label: onSurfaceVariant on surfaceContainerHigh", { it.colors.onSurfaceVariant }, { it.colors.surfaceContainerHigh }),
            Pair("card Get Pro (tonal): onSecondaryContainer on secondaryContainer", { it.colors.onSecondaryContainer }, { it.colors.secondaryContainer }),
            Pair("card Not now: primary on surfaceContainerHigh", { it.colors.primary }, { it.colors.surfaceContainerHigh }),
        ),
    )

    @Test fun graphics_meet_3_to_1() = check(
        3.0,
        listOf(
            Pair("benefit icon: onSecondaryContainer on secondaryContainer", { it.colors.onSecondaryContainer }, { it.colors.secondaryContainer }),
            Pair("close icon on sheet: onSurface on surfaceContainerLow", { it.colors.onSurface }, { it.colors.surfaceContainerLow }),
            Pair("close icon on card: onSurface on surfaceContainerHigh", { it.colors.onSurface }, { it.colors.surfaceContainerHigh }),
            Pair("sheet chart bars: chartBar on surfaceContainerLow", { it.extended.chartBar }, { it.colors.surfaceContainerLow }),
        ),
    )

    private fun contrast(a: Color, b: Color): Double {
        val la = luminance(a)
        val lb = luminance(b)
        return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
    }

    /** WCAG 2.x relative luminance of an sRGB colour. */
    private fun luminance(c: Color): Double {
        fun channel(v: Float): Double {
            val x = v.toDouble()
            return if (x <= 0.03928) x / 12.92 else ((x + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * channel(c.red) + 0.7152 * channel(c.green) + 0.0722 * channel(c.blue)
    }
}
