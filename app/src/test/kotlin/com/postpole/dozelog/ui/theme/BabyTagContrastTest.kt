package com.postpole.dozelog.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

/** Text and ring pairs used by Setup, Babies, the baby sheet and the free-limit sheet. */
class BabyTagContrastTest {
    private val modes = listOf(
        Triple("light", DozelogLightColors, DozelogLightExtendedColors),
        Triple("dark", DozelogDarkColors, DozelogDarkExtendedColors),
    )

    private fun tags(c: DozelogExtendedColors) = mapOf(
        "sage" to c.babyTagSage, "clay" to c.babyTagClay, "slate" to c.babyTagSlate,
        "sand" to c.babyTagSand, "heather" to c.babyTagHeather, "moss" to c.babyTagMoss,
    )

    @Test
    fun initialOnEveryBabyTagIsAtLeast4_5() {
        val failures = mutableListOf<String>()
        for ((mode, _, ext) in modes) {
            for ((name, bg) in tags(ext)) {
                val r = contrast(ext.onBabyTag, bg)
                println("$mode onBabyTag/$name = ${"%.2f".format(r)}:1")
                if (r < 4.5) failures += "$mode $name ${"%.2f".format(r)}"
            }
        }
        assertTrue("Too low: $failures", failures.isEmpty())
    }

    @Test
    fun sheetTextOnSurfaceContainerLowIsAtLeast4_5() {
        val failures = mutableListOf<String>()
        for ((mode, s, _) in modes) {
            val pairs: Map<String, Pair<Color, Color>> = mapOf(
                "onSurface/surfaceContainerLow" to (s.onSurface to s.surfaceContainerLow),
                "onSurfaceVariant/surfaceContainerLow" to (s.onSurfaceVariant to s.surfaceContainerLow),
                "error/surfaceContainerLow (Delete baby)" to (s.error to s.surfaceContainerLow),
                "primary/surfaceContainerLow (buttons)" to (s.primary to s.surfaceContainerLow),
                "primary/surface (section label)" to (s.primary to s.surface),
                "onSurfaceVariant/surface" to (s.onSurfaceVariant to s.surface),
                "onPrimary/primary (CTA)" to (s.onPrimary to s.primary),
            )
            for ((name, p) in pairs) {
                val r = contrast(p.first, p.second)
                println("$mode $name = ${"%.2f".format(r)}:1")
                if (r < 4.5) failures += "$mode $name ${"%.2f".format(r)}"
            }
        }
        assertTrue("Too low: $failures", failures.isEmpty())
    }

    @Test
    fun selectedSwatchRingIsAtLeast3To1AgainstTheSheetAndTheSwatch() {
        val failures = mutableListOf<String>()
        for ((mode, s: ColorScheme, ext) in modes) {
            val r = contrast(s.primary, s.surfaceContainerLow)
            println("$mode ring primary/surfaceContainerLow = ${"%.2f".format(r)}:1")
            if (r < 3.0) failures += "$mode ring/sheet ${"%.2f".format(r)}"
            for ((name, bg) in tags(ext)) {
                val rs = contrast(s.primary, bg)
                println("$mode ring primary/$name = ${"%.2f".format(rs)}:1")
                if (rs < 3.0) failures += "$mode ring/$name ${"%.2f".format(rs)}"
            }
        }
        assertTrue("Too low: $failures", failures.isEmpty())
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
