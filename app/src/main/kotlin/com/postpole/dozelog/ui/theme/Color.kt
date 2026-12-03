package com.postpole.dozelog.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/** Night Petrol light scheme. */
val DozelogLightColors: ColorScheme = lightColorScheme(
    primary = Color(0xFF21616F),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFC2E8F2),
    onPrimaryContainer = Color(0xFF001F26),
    secondary = Color(0xFF4B6268),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFCEE6EC),
    onSecondaryContainer = Color(0xFF061F24),
    tertiary = Color(0xFF7A5900),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFFDEA6),
    onTertiaryContainer = Color(0xFF271900),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    background = Color(0xFFF6F9FA),
    onBackground = Color(0xFF171D1E),
    surface = Color(0xFFF6F9FA),
    onSurface = Color(0xFF171D1E),
    surfaceVariant = Color(0xFFDBE4E6),
    onSurfaceVariant = Color(0xFF3F484B),
    surfaceDim = Color(0xFFD6DBDC),
    surfaceBright = Color(0xFFF6F9FA),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF0F3F4),
    surfaceContainer = Color(0xFFEAEEEF),
    surfaceContainerHigh = Color(0xFFE4E9EA),
    surfaceContainerHighest = Color(0xFFDEE3E4),
    outline = Color(0xFF6F797B),
    outlineVariant = Color(0xFFBFC8CB),
    inverseSurface = Color(0xFF2C3133),
    inverseOnSurface = Color(0xFFEEF1F2),
    inversePrimary = Color(0xFF8FCFDD),
    scrim = Color(0xFF000000),
)

/** Night Petrol dark scheme. */
val DozelogDarkColors: ColorScheme = darkColorScheme(
    primary = Color(0xFF8FCFDD),
    onPrimary = Color(0xFF00363F),
    primaryContainer = Color(0xFF0F4D5A),
    onPrimaryContainer = Color(0xFFC2E8F2),
    secondary = Color(0xFFB2CACF),
    onSecondary = Color(0xFF1D3439),
    secondaryContainer = Color(0xFF2F4549),
    onSecondaryContainer = Color(0xFFCEE6EC),
    tertiary = Color(0xFFE3BD74),
    onTertiary = Color(0xFF402D00),
    tertiaryContainer = Color(0xFF4F3A0B),
    onTertiaryContainer = Color(0xFFFBDDA3),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF0E1315),
    onBackground = Color(0xFFD6DCDD),
    surface = Color(0xFF0E1315),
    onSurface = Color(0xFFD6DCDD),
    surfaceVariant = Color(0xFF3A4447),
    onSurfaceVariant = Color(0xFFAEB8BB),
    surfaceDim = Color(0xFF0E1315),
    surfaceBright = Color(0xFF343A3C),
    surfaceContainerLowest = Color(0xFF090E10),
    surfaceContainerLow = Color(0xFF141A1C),
    surfaceContainer = Color(0xFF182022),
    surfaceContainerHigh = Color(0xFF212A2C),
    surfaceContainerHighest = Color(0xFF2B3437),
    outline = Color(0xFF87918F),
    outlineVariant = Color(0xFF3A4447),
    inverseSurface = Color(0xFFD6DCDD),
    inverseOnSurface = Color(0xFF2C3133),
    inversePrimary = Color(0xFF21616F),
    scrim = Color(0xFF000000),
)

@Immutable
data class DozelogExtendedColors(
    val babyTagSage: Color,
    val babyTagClay: Color,
    val babyTagSlate: Color,
    val babyTagSand: Color,
    val babyTagHeather: Color,
    val babyTagMoss: Color,
    val onBabyTag: Color,
    val adSlotContainer: Color,
    val adSlotOutline: Color,
    val liveIndicator: Color,
    val chartBar: Color,
    val chartBarPartial: Color,
    val nightDimScrim: Color,
)

val DozelogLightExtendedColors = DozelogExtendedColors(
    babyTagSage = Color(0xFFB9CFC4),
    babyTagClay = Color(0xFFE2C0AE),
    babyTagSlate = Color(0xFFBCC8D6),
    babyTagSand = Color(0xFFDCCFA8),
    babyTagHeather = Color(0xFFCDC0D4),
    babyTagMoss = Color(0xFFC3CBA6),
    onBabyTag = Color(0xFF16261E),
    adSlotContainer = Color(0xFFF0F3F4),
    adSlotOutline = Color(0xFFBFC8CB),
    liveIndicator = Color(0xFF7A5900),
    chartBar = Color(0xFF4B6268),
    chartBarPartial = Color(0xFFCEE6EC),
    nightDimScrim = Color(0x00000000),
)

val DozelogDarkExtendedColors = DozelogExtendedColors(
    babyTagSage = Color(0xFF4E6A5D),
    babyTagClay = Color(0xFF6E5446),
    babyTagSlate = Color(0xFF4C5A6B),
    babyTagSand = Color(0xFF665B3A),
    babyTagHeather = Color(0xFF5D5266),
    babyTagMoss = Color(0xFF55603C),
    onBabyTag = Color(0xFFE3E8E6),
    adSlotContainer = Color(0xFF141A1C),
    adSlotOutline = Color(0xFF3A4447),
    liveIndicator = Color(0xFFE3BD74),
    chartBar = Color(0xFF8FA9AF),
    chartBarPartial = Color(0xFF2F4549),
    nightDimScrim = Color(0xA6000000),
)

val LocalDozelogColors = staticCompositionLocalOf { DozelogLightExtendedColors }
