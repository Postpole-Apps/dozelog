package com.postpole.dozelog.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

class ThemeContrastTest {
    private val schemes = mapOf("light" to DozelogLightColors, "dark" to DozelogDarkColors)

    @Test
    fun textPairs_meet_4_5_to_1_in_both_schemes() {
        val pairs: List<Triple<String, (ColorScheme) -> Color, (ColorScheme) -> Color>> = listOf(
            Triple("onSurface/surface", { s -> s.onSurface }, { s -> s.surface }),
            Triple("onSurfaceVariant/surface", { s -> s.onSurfaceVariant }, { s -> s.surface }),
            Triple("onSurfaceVariant/surfaceContainerHighest", { s -> s.onSurfaceVariant }, { s -> s.surfaceContainerHighest }),
            Triple("onPrimaryContainer/primaryContainer", { s -> s.onPrimaryContainer }, { s -> s.primaryContainer }),
            Triple("onSecondaryContainer/secondaryContainer", { s -> s.onSecondaryContainer }, { s -> s.secondaryContainer }),
            Triple("onTertiaryContainer/tertiaryContainer", { s -> s.onTertiaryContainer }, { s -> s.tertiaryContainer }),
            Triple("onPrimary/primary", { s -> s.onPrimary }, { s -> s.primary }),
            Triple("inverseOnSurface/inverseSurface", { s -> s.inverseOnSurface }, { s -> s.inverseSurface }),
        )
        assertAll(pairs, 4.5)
    }

    @Test
    fun nonTextPairs_meet_3_to_1_in_both_schemes() {
        val pairs: List<Triple<String, (ColorScheme) -> Color, (ColorScheme) -> Color>> = listOf(
            Triple("outline/surface", { s -> s.outline }, { s -> s.surface }),
            Triple("primary/surface", { s -> s.primary }, { s -> s.surface }),
        )
        assertAll(pairs, 3.0)
    }

    private fun assertAll(
        pairs: List<Triple<String, (ColorScheme) -> Color, (ColorScheme) -> Color>>,
        minimum: Double,
    ) {
        val failures = mutableListOf<String>()
        for ((schemeName, scheme) in schemes) {
            for ((name, fg, bg) in pairs) {
                val ratio = contrast(fg(scheme), bg(scheme))
                println("$schemeName $name = ${"%.2f".format(ratio)}:1")
                if (ratio < minimum) failures += "$schemeName $name = ${"%.2f".format(ratio)}:1 (needs $minimum:1)"
            }
        }
        assertTrue("Contrast too low:\n" + failures.joinToString("\n"), failures.isEmpty())
    }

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
