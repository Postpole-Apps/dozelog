package com.postpole.dozelog.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** Material 3 default type scale on the platform Roboto. No font file is bundled. */
val DozelogTypography = Typography()

/** Tabular figures so timers and amounts don't jitter. */
object NumberStyles {
    val numberLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Medium,
        fontSize = 36.sp,
        lineHeight = 40.sp,
        fontFeatureSettings = "tnum",
    )
    val numberSmall = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
        fontFeatureSettings = "tnum",
    )
    val timerHero = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 76.sp,
        lineHeight = 80.sp,
        fontFeatureSettings = "tnum",
    )
}
