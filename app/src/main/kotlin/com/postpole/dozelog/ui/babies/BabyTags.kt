package com.postpole.dozelog.ui.babies

import androidx.compose.ui.graphics.Color
import com.postpole.dozelog.R
import com.postpole.dozelog.ui.theme.DozelogExtendedColors

/** The six colour tags, by stored index: Sage (0), Clay, Slate, Sand, Heather, Moss. */
object BabyTags {
    const val COUNT = 6

    private val names = intArrayOf(
        R.string.tag_sage, R.string.tag_clay, R.string.tag_slate,
        R.string.tag_sand, R.string.tag_heather, R.string.tag_moss,
    )

    fun nameRes(tag: Int): Int = names[tag.coerceIn(0, COUNT - 1)]

    fun color(tag: Int, colors: DozelogExtendedColors): Color = when (tag.coerceIn(0, COUNT - 1)) {
        0 -> colors.babyTagSage
        1 -> colors.babyTagClay
        2 -> colors.babyTagSlate
        3 -> colors.babyTagSand
        4 -> colors.babyTagHeather
        else -> colors.babyTagMoss
    }
}
